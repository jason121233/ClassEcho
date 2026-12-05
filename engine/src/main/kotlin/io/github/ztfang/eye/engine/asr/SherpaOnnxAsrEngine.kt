package io.github.ztfang.eye.engine.asr

import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineFireRedAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import io.github.ztfang.eye.domain.engine.asr.AsrEngine
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.engine.isCoroutineCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Sherpa-ONNX ASR 引擎，同时支持两类模型：
 *  - **流式**（OnlineRecognizer）：X-ASR / BN / Nemotron 3.5，逐帧解码、边说边出字；
 *  - **离线**（OfflineRecognizer）：FireRedASR2-CTC，累积一句音频后整句解码，
 *    用 0.8s 静音端点切句，句末定稿；句内每 1.2s 左右用增长音频重解码一次做"模拟流式"。
 *
 * 离线解码放在独立单线程执行器，feed/decode 调用永不阻塞音频采集线程。
 * native 调用均加锁保护。
 */
@Singleton
class SherpaOnnxAsrEngine
    @Inject
    constructor() : AsrEngine {
        private val lock = Any()

        @Volatile
        private var recognizer: OnlineRecognizer? = null

        @Volatile
        private var stream: OnlineStream? = null

        @Volatile
        private var offlineRecognizer: OfflineRecognizer? = null

        /** 离线解码执行器（单线程，保证 native recognizer 串行访问） */
        private var offlineExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "sherpa-offline-asr").apply { isDaemon = true }
        }

        /** 离线音频缓冲（float32，16k） */
        private var offlineBuffer = FloatArray(OFFLINE_INITIAL_CAPACITY)
        private var offlineSize = 0

        /** 当前缓冲中最后一个"有声"样本位置（相对缓冲起点） */
        private var lastVoiceSample = 0

        /** 噪声底（RMS），自适应教室底噪 */
        private var noiseFloor = 0.004f

        /** 上次提交解码时的缓冲长度，用于控制重解码频率 */
        private var lastKickSample = -1
        private var lastKickAtMs = 0L

        /** 离线模式下当前未定稿文本（供 decodeAndGetResult 返回 / 发 partial） */
        @Volatile
        private var offlinePartial: String = ""

        /** 是否有解码任务在跑（避免堆积） */
        private val offlineDecoding = AtomicBoolean(false)

        /**
         * 句末 final 发射后，SubtitleManager 会立刻 resetStream()。
         * 但那一刻缓冲里可能已有解码期间新到的音频（下一句句首），
         * 因此 final 后 1s 内的第一次 reset 只清文本、保留缓冲。
         */
        @Volatile
        private var finalResetDeadlineMs = 0L

        @Volatile
        private var offlineEndpointRequested = false

        /** 当前已加载的模型路径，防止相同模型重复 init */
        @Volatile
        var loadedModelPath: String? = null
            private set

        /** 当前加载的模型 ID（用于判断引擎类型 / 模型是否需要切换） */
        @Volatile
        var loadedModelId: String? = null
            private set

        @Volatile
        private var isInitializing: Boolean = false

        /** 最近一次 partial 结果，用于去重 */
        @Volatile
        private var lastPartial: String = ""

        /** Nemotron per-stream language（仅 Nemotron 生效，其余模型忽略） */
        @Volatile
        private var currentLanguage: String = "auto"

        /**
         * PCM16 → float32 归一化缓冲（复用，避免每帧分配）。
         *
         * 长度必须与传入帧严格一致：JNI 的 acceptWaveform 按数组长度取样本，
         * 复用比帧更长的数组会把上一帧的尾巴当成新音频送进去。
         * 帧长恒为 480（30ms）时只分配一次。
         */
        private var floatBuffer = FloatArray(0)

        /** partial/final 结果流，供外部收集 */
        val partialResultFlow =
            MutableSharedFlow<String>(
                extraBufferCapacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val finalResultFlow =
            MutableSharedFlow<String>(
                extraBufferCapacity = 16,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )

        override fun isReady(): Boolean = recognizer != null || offlineRecognizer != null

        /** 加载模型目录（流式三件套，或离线单文件 + tokens.txt） */
        override suspend fun init(modelPath: String): Result<Unit> =
            withContext(Dispatchers.IO) {
                if (isInitializing) {
                    return@withContext Result.success(Unit)
                }
                if (isReady() && loadedModelPath == modelPath) {
                    return@withContext Result.success(Unit)
                }
                isInitializing = true
                synchronized(lock) {
                    try {
                        releaseInternal()
                        Log.i(TAG, "init: loading Sherpa-ONNX model from $modelPath")

                        val modelDir = File(modelPath)
                        // modelPath 末段目录名即 modelId（.../models/sherpa-onnx/<modelId>/）
                        val modelId = modelDir.name
                        val model = SherpaOnnxModel.fromModelId(modelId) ?: SherpaOnnxModel.DEFAULT_ZH
                        Log.i(TAG, "init: resolved model=$modelId -> ${model.name}, offline=${model.offline}")

                        if (model.offline) {
                            initOffline(modelDir, model)
                        } else {
                            initOnline(modelDir, model)
                        }

                        loadedModelPath = modelPath
                        loadedModelId = modelId
                        lastPartial = ""
                        offlinePartial = ""
                        Log.i(
                            TAG,
                            "init: Sherpa-ONNX ready, model=$modelPath, type=${model.modelType}, offline=${model.offline}",
                        )
                        Result.success(Unit)
                    } catch (e: Throwable) {
                        // Throwable 而非 Exception：构造 recognizer 会触发
                        // System.loadLibrary("sherpa-onnx-jni")，native 库缺失时抛的是
                        // UnsatisfiedLinkError（属 Error），catch(Exception) 捕不到 → 崩溃。
                        if (e.isCoroutineCancellation()) throw e
                        Log.e(TAG, "init failed: ${e.message}", e)
                        releaseInternal()
                        // 高精度离线模型文件大（740MB）、内存峰值高：加载失败（OOM/文件损坏）
                        // 时回退到同目录下的 X-ASR 流式模型，避免整节课无法转写。
                        val failedModel = SherpaOnnxModel.fromModelId(File(modelPath).name)
                        if (failedModel?.offline == true) {
                            val fallback = SherpaOnnxModel.X_ASR_ZH_EN_960MS
                            val fallbackDir = File(File(modelPath).parentFile, fallback.modelId)
                            if (fallbackDir.isDirectory) {
                                try {
                                    Log.w(TAG, "init: falling back to ${fallback.modelId}")
                                    initOnline(fallbackDir, fallback)
                                    loadedModelPath = fallbackDir.absolutePath
                                    loadedModelId = fallback.modelId
                                    lastPartial = ""
                                    offlinePartial = ""
                                    Log.w(TAG, "init: fallback ready, model=${fallback.modelId}")
                                    return@withContext Result.success(Unit)
                                } catch (fe: Throwable) {
                                    if (fe.isCoroutineCancellation()) throw fe
                                    Log.e(TAG, "init: fallback failed too", fe)
                                    releaseInternal()
                                }
                            }
                        }
                        Result.failure(e)
                    } finally {
                        isInitializing = false
                    }
                }
            }

        private fun initOnline(
            modelDir: File,
            model: SherpaOnnxModel,
        ) {
            val modelConfig =
                OnlineModelConfig(
                    transducer =
                        OnlineTransducerModelConfig(
                            encoder = File(modelDir, model.encoderFile).absolutePath,
                            decoder = File(modelDir, model.decoderFile).absolutePath,
                            joiner = File(modelDir, model.joinerFile).absolutePath,
                        ),
                    tokens = File(modelDir, model.tokensFile).absolutePath,
                    numThreads = 2,
                    modelType = model.modelType,
                    provider = "cpu",
                    debug = false,
                )

            val recognizerConfig =
                OnlineRecognizerConfig(
                    modelConfig = modelConfig,
                    enableEndpoint = true,
                    decodingMethod = "greedy_search",
                    endpointConfig = com.k2fsa.sherpa.onnx.getEndpointConfig(),
                    // 连读短停顿切句（rule2=0.6s）
                )

            recognizer = OnlineRecognizer(config = recognizerConfig)
            stream = recognizer!!.createStream()

            // Nemotron 需 setOption("language", ...) 指定语种，否则 auto
            if (model == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8) {
                val lang = currentLanguage.ifEmpty { "auto" }
                try {
                    stream!!.setOption("language", lang)
                    Log.i(TAG, "init: Nemotron language set to $lang")
                } catch (e: Exception) {
                    // sherpa-onnx 版本不支持 setOption 时仅告警，不阻断初始化
                    Log.w(
                        TAG,
                        "init: setOption(language) failed, need sherpa-onnx v1.13.3+: ${e.message}",
                    )
                }
            }
        }

        private fun initOffline(
            modelDir: File,
            model: SherpaOnnxModel,
        ) {
            val modelConfig =
                OfflineModelConfig(
                    fireRedAsrCtc =
                        OfflineFireRedAsrCtcModelConfig(
                            model = File(modelDir, model.encoderFile).absolutePath,
                        ),
                    tokens = File(modelDir, model.tokensFile).absolutePath,
                    numThreads = 4,
                    provider = "cpu",
                    debug = false,
                    modelType = "",
                )
            val recognizerConfig =
                OfflineRecognizerConfig(
                    modelConfig = modelConfig,
                    decodingMethod = "greedy_search",
                )
            offlineRecognizer = OfflineRecognizer(config = recognizerConfig)
            resetOfflineBuffer()
            ensureOfflineExecutor()
            // 预热一次 ORT 图，避免第一句真实语音额外背 1-3s 初始化耗时
            runCatching { recognizeOffline(FloatArray(SAMPLE_RATE / 2)) }
                .onFailure { Log.w(TAG, "initOffline: warmup failed: ${it.message}") }
            Log.i(TAG, "initOffline: FireRed recognizer ready, threads=4")
        }

        override suspend fun release() {
            synchronized(lock) {
                releaseInternal()
            }
        }

        private fun releaseInternal() {
            val offlineStopped = stopOfflineExecutor()
            try {
                stream?.release()
                stream = null
            } catch (_: Exception) {
            }
            try {
                recognizer?.release()
                recognizer = null
            } catch (_: Exception) {
            }
            if (offlineStopped) {
                try {
                    offlineRecognizer?.release()
                } catch (_: Exception) {
                }
            } else {
                // 解码线程未在 3s 内退出：此时 release 会造成 native use-after-free，
                // 宁可泄漏这一份 recognizer（进程重启即回收）
                Log.w(TAG, "releaseInternal: offline decode still running, skip native release")
            }
            offlineRecognizer = null
            resetOfflineBuffer()
            loadedModelPath = null
            loadedModelId = null
            lastPartial = ""
            offlinePartial = ""
        }

        private fun ensureOfflineExecutor() {
            if (offlineExecutor.isShutdown) {
                offlineExecutor =
                    Executors.newSingleThreadExecutor { r ->
                        Thread(r, "sherpa-offline-asr").apply { isDaemon = true }
                    }
            }
        }

        private fun stopOfflineExecutor(): Boolean {
            offlineDecoding.set(false)
            offlineExecutor.shutdownNow()
            val stopped =
                runCatching { offlineExecutor.awaitTermination(3000, TimeUnit.MILLISECONDS) }
                    .getOrDefault(false)
            if (!stopped) {
                // 单句解码最长可能几秒；没停住也不能崩，交给 GC/进程回收
                Log.w(TAG, "stopOfflineExecutor: decode still running after 3s")
            }
            return stopped
        }

        /**
         * 切换 Nemotron 识别语种（仅 Nemotron 生效，无需重载模型）；
         * stream 未创建时缓存，init 后生效。"auto" = 自动检测。
         */
        fun setLanguage(language: String) {
            val lang = language.ifEmpty { "auto" }
            currentLanguage = lang
            synchronized(lock) {
                val s = stream ?: return
                if (loadedModelId == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId) {
                    try {
                        s.setOption("language", lang)
                        Log.i(TAG, "setLanguage: Nemotron language -> $lang")
                    } catch (e: Exception) {
                        Log.e(TAG, "setLanguage failed: ${e.message}", e)
                    }
                } else {
                    Log.d(
                        TAG,
                        "setLanguage: current model($loadedModelId) ignores language option, lang=$lang skipped",
                    )
                }
            }
        }

        override fun feedAudio(samples: ShortArray) {
            if (offlineRecognizer != null) {
                appendOfflineSamples(samples)
                return
            }
            synchronized(lock) {
                val s = stream ?: return
                try {
                    // 复用归一化缓冲：帧长不变时零分配（旧实现每帧 new FloatArray，33 次/秒）
                    if (floatBuffer.size != samples.size) floatBuffer = FloatArray(samples.size)
                    for (i in samples.indices) {
                        floatBuffer[i] = samples[i] / 32768.0f
                    }
                    s.acceptWaveform(floatBuffer, SAMPLE_RATE)
                } catch (e: Exception) {
                    Log.e(TAG, "feedAudio failed: ${e.message}", e)
                }
            }
        }

        /** 解码并返回当前文本；到句尾时发 final 并重置 */
        override fun decodeAndGetResult(): String {
            if (offlineRecognizer != null) {
                maybeKickOfflineDecode()
                return offlinePartial
            }
            synchronized(lock) {
                val rec = recognizer ?: return ""
                val s = stream ?: return ""
                try {
                    // 循环上限防死循环
                    var count = 0
                    while (rec.isReady(s) && count < 100) {
                        rec.decode(s)
                        count++
                    }

                    val result = rec.getResult(s)
                    val text = result.text.trim()

                    if (rec.isEndpoint(s) && text.isNotEmpty()) {
                        finalResultFlow.tryEmit(text)
                        rec.reset(s)
                        lastPartial = ""
                        return text
                    }

                    if (text.isNotEmpty() && text != lastPartial) {
                        lastPartial = text
                        partialResultFlow.tryEmit(text)
                    }
                    return text
                } catch (e: Exception) {
                    Log.e(TAG, "decodeAndGetResult failed: ${e.message}", e)
                    return ""
                }
            }
        }

        override fun resetStream() {
            if (offlineRecognizer != null) {
                synchronized(offlineBufferLock) {
                    val now = System.currentTimeMillis()
                    if (now <= finalResetDeadlineMs) {
                        // final 后的配套 reset：只清当前句文本，保留解码期间新到的音频
                        finalResetDeadlineMs = 0L
                        offlinePartial = ""
                        return
                    }
                    finalResetDeadlineMs = 0L
                    resetOfflineBuffer()
                }
                offlinePartial = ""
                return
            }
            synchronized(lock) {
                val rec = recognizer ?: return
                val s = stream ?: return
                try {
                    rec.reset(s)
                    lastPartial = ""
                } catch (e: Exception) {
                    Log.e(TAG, "resetStream failed: ${e.message}", e)
                }
            }
        }

        // ==================== 离线（FireRed）实现 ====================

        private val offlineBufferLock = Any()

        private fun appendOfflineSamples(samples: ShortArray) {
            synchronized(offlineBufferLock) {
                if (offlineSize + samples.size > offlineBuffer.size) {
                    var newCap = offlineBuffer.size * 2
                    while (newCap < offlineSize + samples.size) newCap *= 2
                    offlineBuffer = offlineBuffer.copyOf(newCap)
                }
                var sumSq = 0.0
                for (i in samples.indices) {
                    val f = samples[i] / 32768.0f
                    offlineBuffer[offlineSize + i] = f
                    sumSq += (f * f).toDouble()
                }
                val rms = sqrt(sumSq / samples.size).toFloat()
                // 自适应噪声底：低能量时缓慢跟随，高能量判定为语音
                if (rms < noiseFloor * 1.8f) {
                    noiseFloor = noiseFloor * 0.95f + rms * 0.05f
                }
                val isVoice = rms > max(MIN_SPEECH_RMS, noiseFloor * 2.0f)
                offlineSize += samples.size
                if (isVoice) lastVoiceSample = offlineSize

                // 超长句强制切段，避免单次推理随长度膨胀
                if (offlineSize >= MAX_SEGMENT_SAMPLES) {
                    offlineEndpointRequested = true
                }
            }
        }

        private fun maybeKickOfflineDecode() {
            val snapshot: FloatArray
            val endpoint: Boolean
            val now = System.currentTimeMillis()
            synchronized(offlineBufferLock) {
                if (offlineSize < MIN_DECODE_SAMPLES) return
                val silence = offlineSize - lastVoiceSample
                // 只有确实检测到过语音才允许按静音收句；否则安静教室会被切成 0.8s 碎片
                endpoint =
                    offlineEndpointRequested ||
                        (lastVoiceSample > 0 && silence >= ENDPOINT_SILENCE_SAMPLES)
                val grewEnough = offlineSize - lastKickSample >= minDecodeStepSamples(offlineSize)
                if (!endpoint && !grewEnough && lastKickSample >= 0) return
                if (!endpoint && now - lastKickAtMs < MIN_PARTIAL_INTERVAL_MS && lastKickSample >= 0) return
                if (offlineDecoding.get()) return
                snapshot = offlineBuffer.copyOf(offlineSize)
                lastKickSample = offlineSize
                lastKickAtMs = now
                offlineEndpointRequested = false
            }
            offlineDecoding.set(true)
            val isEndpoint = endpoint
            try {
                offlineExecutor.execute {
                    try {
                        val text = recognizeOffline(snapshot)
                        if (isEndpoint) {
                            if (text.isNotEmpty()) {
                                offlinePartial = text
                                // 先立 deadline，再 emit：收集器可能在 emit 返回前就调用 resetStream
                                finalResetDeadlineMs = System.currentTimeMillis() + FINAL_RESET_GRACE_MS
                                finalResultFlow.tryEmit(text)
                            }
                            synchronized(offlineBufferLock) {
                                // 丢弃已解码部分，保留解码期间新到的音频
                                val remain = offlineSize - snapshot.size
                                if (remain > 0) {
                                    System.arraycopy(offlineBuffer, snapshot.size, offlineBuffer, 0, remain)
                                }
                                offlineSize = max(0, remain)
                                lastVoiceSample = max(0, lastVoiceSample - snapshot.size)
                                lastKickSample = -1
                            }
                            offlinePartial = ""
                        } else if (text.isNotEmpty() && text != offlinePartial) {
                            offlinePartial = text
                            partialResultFlow.tryEmit(text)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "offline decode failed: ${e.message}", e)
                    } finally {
                        offlineDecoding.set(false)
                    }
                }
            } catch (e: java.util.concurrent.RejectedExecutionException) {
                // 引擎正在 release，丢弃本次解码
                offlineDecoding.set(false)
                Log.w(TAG, "offline decode rejected: engine released")
            }
        }

        /** 每段音频的最小重解码增量：1.2s 起步，长音频按 0.7 比例放大 */
        private fun minDecodeStepSamples(decodedSamples: Int): Int =
            max(MIN_DECODE_STEP_SAMPLES, (decodedSamples * 0.7f).toInt())

        private fun recognizeOffline(samples: FloatArray): String {
            val rec = offlineRecognizer ?: return ""
            synchronized(offlineNativeLock) {
                val s = rec.createStream()
                return try {
                    s.acceptWaveform(samples, SAMPLE_RATE)
                    rec.decode(s)
                    rec.getResult(s).text.trim()
                } finally {
                    s.release()
                }
            }
        }

        private val offlineNativeLock = Any()

        private fun resetOfflineBuffer() {
            offlineSize = 0
            lastVoiceSample = 0
            lastKickSample = -1
            lastKickAtMs = 0L
            offlineEndpointRequested = false
            finalResetDeadlineMs = 0L
            noiseFloor = 0.004f
        }

        companion object {
            private const val TAG = "SherpaOnnxAsrEngine"
            private const val SAMPLE_RATE = 16000

            /** 16k * 0.03s = 480 样本/帧 */
            private const val OFFLINE_INITIAL_CAPACITY = SAMPLE_RATE * 8

            /** 至少 0.8s 才解码，避免碎片推理 */
            private const val MIN_DECODE_SAMPLES = SAMPLE_RATE * 8 / 10

            /** 0.8s 静音视为一句结束 */
            private const val ENDPOINT_SILENCE_SAMPLES = SAMPLE_RATE * 8 / 10

            /** 8s 强制切段：再长单次推理会拖慢句末定稿 */
            private const val MAX_SEGMENT_SAMPLES = SAMPLE_RATE * 8

            private const val MIN_DECODE_STEP_SAMPLES = SAMPLE_RATE * 12 / 10
            private const val MIN_PARTIAL_INTERVAL_MS = 900L

            /** final 后保留缓冲的时间窗，用于接住解码期间新到的下一句句首 */
            private const val FINAL_RESET_GRACE_MS = 1000L

            /** 绝对语音阈值（约 -48 dBFS），低于此视为静音；教室远场语音通常在 0.01 以上 */
            private const val MIN_SPEECH_RMS = 0.004f
        }
    }
