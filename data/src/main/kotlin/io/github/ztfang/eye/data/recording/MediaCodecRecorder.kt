package io.github.ztfang.eye.data.recording

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ztfang.eye.domain.model.RecordingResult
import io.github.ztfang.eye.domain.recording.RecordingWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课堂录音旁路（v1.3 §5.2）。
 *
 * 与识别共用同一个 16 kHz AudioRecord：SubtitleManager 每读一帧就调用 [write]，
 * 这里只做 AAC 编码 + 落盘，**不碰麦克风**。
 *
 * 分片：每 10 分钟切一个 m4a，停止时用 [M4aMerger] 无损拼成一个文件。
 * 进程被杀时，已完成分片保留在 files/recordings/<sessionId>/ 下。
 */
@Singleton
class MediaCodecRecorder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : RecordingWriter {
        private val queue = LinkedBlockingQueue<ShortArray>(QUEUE_CAPACITY)
        private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

        @Volatile private var running = false
        private var encodeJob: Job? = null
        private var sessionId: Long = -1
        private var sampleRate: Int = 16_000
        private var bitRate: Int = 64_000

        private val samplesWritten = AtomicLong(0)
        private val framesDropped = AtomicLong(0)
        private val shardFiles = mutableListOf<File>()
        private var sessionDir: File? = null
        private var startedAtMs = 0L

        override suspend fun start(
            sessionId: Long,
            sampleRate: Int,
            bitRate: Int,
        ): Result<Unit> =
            withContext(Dispatchers.IO) {
                try {
                    reset()
                    this@MediaCodecRecorder.sessionId = sessionId
                    this@MediaCodecRecorder.sampleRate = sampleRate
                    this@MediaCodecRecorder.bitRate = bitRate
                    startedAtMs = System.currentTimeMillis()
                    val dir = File(context.filesDir, "recordings/$sessionId").apply { mkdirs() }
                    sessionDir = dir
                    running = true
                    encodeJob = scope.launch { encodeLoop() }
                    Result.success(Unit)
                } catch (e: Exception) {
                    running = false
                    Result.failure(e)
                }
            }

        override fun write(frame: ShortArray) {
            if (!running) return
            val copy = frame.copyOf()
            if (!queue.offer(copy)) {
                // 队列满：丢最旧帧，保证实时链路不被录音拖死；计数供 UI 告警。
                queue.poll()
                queue.offer(copy)
                framesDropped.incrementAndGet()
            }
        }

        override suspend fun finish(): Result<RecordingResult> =
            withContext(Dispatchers.IO) {
                try {
                    running = false
                    encodeJob?.join()
                    encodeJob = null
                    val dir = sessionDir ?: error("录音尚未开始")
                    if (shardFiles.isEmpty()) {
                        // 极短录音：队列里可能还有帧，但编码器没来得及产出分片
                        return@withContext Result.failure(IllegalStateException("录音时间太短，没有生成音频"))
                    }
                    val merged = File(dir, "lecture.m4a")
                    val mergedOk = M4aMerger.merge(shardFiles.toList(), merged)
                    // 合并失败时 MediaMuxer 可能留下 0 字节/不完整的 lecture.m4a；
                    // 不清掉会一直占着空间，还可能在下次恢复时被误当成有效音频。
                    if (!mergedOk || !merged.exists() || merged.length() == 0L) {
                        runCatching { merged.delete() }
                    }
                    val output =
                        if (mergedOk && merged.exists() && merged.length() > 0L) merged else shardFiles.last()
                    val durationMs = if (sampleRate > 0) samplesWritten.get() * 1000 / sampleRate else 0
                    Result.success(
                        RecordingResult(
                            filePath = output.absolutePath,
                            durationMs = durationMs,
                            sizeBytes = output.length(),
                            sampleRate = sampleRate,
                            shardPaths = shardFiles.toList().map { it.absolutePath },
                        ),
                    )
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        override suspend fun abort() {
            running = false
            encodeJob?.cancel()
            encodeJob = null
            queue.clear()
        }

        override fun droppedFrames(): Long = framesDropped.get()

        override fun writtenSamples(): Long = samplesWritten.get()

        private fun reset() {
            queue.clear()
            samplesWritten.set(0)
            framesDropped.set(0)
            shardFiles.clear()
            sessionDir = null
        }

        private fun encodeLoop() {
            var codec: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var trackIndex = -1
            var outputFormat: MediaFormat? = null
            var shardStartUs = 0L
            var shardIndex = 0
            var inputDone = false

            try {
                codec =
                    MediaCodec.createEncoderByType(MIME).apply {
                        val format =
                            MediaFormat.createAudioFormat(MIME, sampleRate, 1).apply {
                                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                            }
                        configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        start()
                    }

                val bufferInfo = MediaCodec.BufferInfo()
                while (true) {
                    if (!inputDone) {
                        val frame = queue.poll(80, TimeUnit.MILLISECONDS)
                        if (frame != null) {
                            feedEncoder(codec, frame)
                        } else if (!running) {
                            inputDone = true
                            queueEndOfStream(codec)
                        }
                    }

                    while (true) {
                        val outIndex = codec.dequeueOutputBuffer(bufferInfo, 0)
                        when {
                            outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                outputFormat = codec.outputFormat
                            }
                            outIndex >= 0 -> {
                                val encoded = codec.getOutputBuffer(outIndex)
                                if (encoded != null && bufferInfo.size > 0 &&
                                    (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                                ) {
                                    if (muxer == null && outputFormat != null) {
                                        val dir = sessionDir ?: error("sessionDir 为空")
                                        val shard = File(dir, "shard_${"%03d".format(shardIndex)}.m4a")
                                        muxer =
                                            MediaMuxer(shard.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                                                trackIndex = addTrack(outputFormat)
                                                start()
                                            }
                                        shardFiles += shard
                                        shardStartUs = bufferInfo.presentationTimeUs
                                        shardIndex++
                                    }
                                    muxer?.let { m ->
                                        encoded.position(bufferInfo.offset)
                                        encoded.limit(bufferInfo.offset + bufferInfo.size)
                                        val local =
                                            MediaCodec.BufferInfo().apply {
                                                set(
                                                    bufferInfo.offset,
                                                    bufferInfo.size,
                                                    (bufferInfo.presentationTimeUs - shardStartUs).coerceAtLeast(0),
                                                    bufferInfo.flags,
                                                )
                                            }
                                        m.writeSampleData(trackIndex, encoded, local)
                                    }
                                }
                                codec.releaseOutputBuffer(outIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    inputDone = true
                                }
                                // 10 分钟换一片：先把当前 muxer 收尾，下一个样本自动开新片
                                if (muxer != null &&
                                    bufferInfo.presentationTimeUs - shardStartUs >= SHARD_DURATION_US
                                ) {
                                    runCatching { muxer?.stop() }
                                    runCatching { muxer?.release() }
                                    muxer = null
                                    trackIndex = -1
                                }
                            }
                            else -> break
                        }
                        if (inputDone && outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) break
                    }

                    if (inputDone && queue.isEmpty()) {
                        // 再排水一次，确保 EOS 之后的编码帧全部落盘
                        var drained = false
                        while (true) {
                            val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                            if (outIndex >= 0) {
                                drained = true
                                val encoded = codec.getOutputBuffer(outIndex)
                                if (encoded != null && bufferInfo.size > 0 && muxer != null) {
                                    encoded.position(bufferInfo.offset)
                                    encoded.limit(bufferInfo.offset + bufferInfo.size)
                                    val local =
                                        MediaCodec.BufferInfo().apply {
                                            set(
                                                bufferInfo.offset,
                                                bufferInfo.size,
                                                (bufferInfo.presentationTimeUs - shardStartUs).coerceAtLeast(0),
                                                bufferInfo.flags,
                                            )
                                        }
                                    runCatching { muxer?.writeSampleData(trackIndex, encoded, local) }
                                }
                                codec.releaseOutputBuffer(outIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                            } else {
                                break
                            }
                        }
                        if (!drained || !running) break
                    }
                }
            } catch (_: Exception) {
                // 编码失败只影响录音文件，不能反向杀死字幕；错误通过 droppedFrames / 空分片暴露。
            } finally {
                runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
            }
        }

        private fun feedEncoder(
            codec: MediaCodec,
            frame: ShortArray,
        ) {
            val inputIndex = codec.dequeueInputBuffer(10_000)
            if (inputIndex < 0) {
                framesDropped.incrementAndGet()
                return
            }
            val buffer = codec.getInputBuffer(inputIndex) ?: return
            buffer.clear()
            buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val shortBuffer = buffer.asShortBuffer()
            val count = minOf(shortBuffer.remaining(), frame.size)
            shortBuffer.put(frame, 0, count)
            val bytes = count * 2
            val pts = samplesWritten.get() * 1_000_000L / sampleRate
            codec.queueInputBuffer(inputIndex, 0, bytes, pts, 0)
            samplesWritten.addAndGet(count.toLong())
        }

        private fun queueEndOfStream(codec: MediaCodec) {
            val inputIndex = codec.dequeueInputBuffer(10_000)
            if (inputIndex >= 0) {
                codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
        }

        companion object {
            private const val MIME = MediaFormat.MIMETYPE_AUDIO_AAC
            private const val QUEUE_CAPACITY = 200
            private const val SHARD_DURATION_US = 10L * 60 * 1_000_000
        }
    }
