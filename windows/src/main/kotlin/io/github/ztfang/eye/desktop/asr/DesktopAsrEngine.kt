package io.github.ztfang.eye.desktop.asr

import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.getEndpointConfig
import io.github.ztfang.eye.domain.engine.asr.AsrEngine
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Windows 版 Sherpa-ONNX 流式 ASR（X-ASR / Nemotron 共用）。
 *
 * 与安卓版保持同一套端点规则：rule1 2.5s、rule2 1.8s、rule3 30s，
 * 避免老师换气就被切句。
 */
class DesktopAsrEngine : AsrEngine {
    private val lock = Any()
    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null

    @Volatile
    var loadedModelPath: String? = null
        private set

    @Volatile
    var loadedModelId: String? = null
        private set

    private var lastPartial = ""
    private var floatBuffer = FloatArray(0)

    val partialResultFlow =
        MutableSharedFlow<String>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val finalResultFlow =
        MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun isReady(): Boolean = recognizer != null

    override suspend fun init(modelPath: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (isReady() && loadedModelPath == modelPath) return@withContext Result.success(Unit)
            synchronized(lock) {
                try {
                    releaseInternal()
                    val modelDir = File(modelPath)
                    require(modelDir.isDirectory) { "模型目录不存在: $modelPath" }
                    val modelId = modelDir.name
                    val model = SherpaOnnxModel.fromModelId(modelId) ?: SherpaOnnxModel.DEFAULT_ZH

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
                            endpointConfig = getEndpointConfig(),
                        )
                    recognizer = OnlineRecognizer(recognizerConfig)
                    stream = recognizer!!.createStream()
                    loadedModelPath = modelPath
                    loadedModelId = modelId
                    lastPartial = ""
                    if (model == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8) {
                        runCatching { stream!!.setOption("language", "auto") }
                    }
                    println("DesktopAsrEngine: loaded $modelId")
                    Result.success(Unit)
                } catch (e: Throwable) {
                    releaseInternal()
                    Result.failure(e)
                }
            }
        }

    override suspend fun release() {
        synchronized(lock) { releaseInternal() }
    }

    private fun releaseInternal() {
        runCatching { stream?.release() }
        runCatching { recognizer?.release() }
        stream = null
        recognizer = null
        loadedModelPath = null
        loadedModelId = null
        lastPartial = ""
    }

    fun setLanguage(language: String) {
        val s = stream ?: return
        if (loadedModelId != SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId) return
        runCatching { s.setOption("language", language.ifBlank { "auto" }) }
    }

    override fun feedAudio(samples: ShortArray) {
        synchronized(lock) {
            val s = stream ?: return
            try {
                if (floatBuffer.size != samples.size) floatBuffer = FloatArray(samples.size)
                for (i in samples.indices) floatBuffer[i] = samples[i] / 32768.0f
                s.acceptWaveform(floatBuffer, SAMPLE_RATE)
            } catch (e: Exception) {
                println("feedAudio failed: ${e.message}")
            }
        }
    }

    override fun decodeAndGetResult(): String {
        synchronized(lock) {
            val rec = recognizer ?: return ""
            val s = stream ?: return ""
            return try {
                var count = 0
                while (rec.isReady(s) && count < 100) {
                    rec.decode(s)
                    count++
                }
                val text = rec.getResult(s).text.trim()
                if (rec.isEndpoint(s) && text.isNotEmpty()) {
                    finalResultFlow.tryEmit(text)
                    rec.reset(s)
                    lastPartial = ""
                    text
                } else {
                    if (text.isNotEmpty() && text != lastPartial) {
                        lastPartial = text
                        partialResultFlow.tryEmit(text)
                    }
                    text
                }
            } catch (e: Exception) {
                println("decode failed: ${e.message}")
                ""
            }
        }
    }

    override fun resetStream() {
        synchronized(lock) {
            val rec = recognizer ?: return
            val s = stream ?: return
            runCatching {
                rec.reset(s)
                lastPartial = ""
            }
        }
    }

    private companion object {
        const val SAMPLE_RATE = 16000
    }
}
