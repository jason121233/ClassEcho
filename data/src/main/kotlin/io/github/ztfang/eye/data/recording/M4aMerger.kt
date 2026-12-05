package io.github.ztfang.eye.data.recording

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * 把 MediaCodecRecorder 的多个 m4a 分片按顺序无损拼接。
 *
 * AACH 分片的 PTS 都从 0 开始，拼接时给每片加一个累计偏移。
 * 整个过程只重封装，不重编码，CPU 开销可以忽略。
 */
object M4aMerger {
    fun merge(
        shards: List<File>,
        output: File,
    ): Boolean {
        if (shards.isEmpty()) return false
        if (shards.size == 1) {
            return runCatching {
                shards.first().copyTo(output, overwrite = true)
                true
            }.getOrDefault(false)
        }
        if (output.exists()) output.delete()

        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var offsetUs = 0L
        var wroteAny = false
        return try {
            shards.forEach { shard ->
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(shard.absolutePath)
                    val audioTrack = findAudioTrack(extractor)
                    if (audioTrack < 0) return@forEach
                    extractor.selectTrack(audioTrack)
                    val format = extractor.getTrackFormat(audioTrack)
                    if (trackIndex < 0) {
                        trackIndex = muxer.addTrack(format)
                        muxer.start()
                    }
                    val capacity =
                        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).takeIf { it > 0 } ?: 256 * 1024
                        } else {
                            256 * 1024
                        }
                    val buffer = ByteBuffer.allocate(capacity)
                    val info = MediaCodec.BufferInfo()
                    var maxTimeUs = 0L
                    while (true) {
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) break
                        val time = extractor.sampleTime
                        if (time < 0) {
                            extractor.advance()
                            continue
                        }
                        info.set(0, size, time + offsetUs, extractor.sampleFlags)
                        muxer.writeSampleData(trackIndex, buffer, info)
                        wroteAny = true
                        maxTimeUs = maxOf(maxTimeUs, time)
                        extractor.advance()
                    }
                    // 20 ms 保护间隔，避免相邻片时间戳完全重叠
                    offsetUs += maxTimeUs + 20_000
                } finally {
                    runCatching { extractor.release() }
                }
            }
            if (wroteAny) {
                runCatching { muxer.stop() }
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        } finally {
            runCatching { muxer.release() }
            if (!wroteAny) output.delete()
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }
}
