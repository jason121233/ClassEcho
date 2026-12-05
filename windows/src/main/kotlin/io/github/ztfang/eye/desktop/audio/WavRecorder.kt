package io.github.ztfang.eye.desktop.audio

import io.github.ztfang.eye.domain.model.RecordingResult
import java.io.File
import java.io.RandomAccessFile

/**
 * 课堂录音（WAV / PCM16 / 16kHz 单声道）。
 *
 * 与安卓版行为对齐：
 * - 每 10 分钟一个分片，避免进程崩溃丢掉整节课；
 * - 结束时把分片合并成一个 lecture.wav；
 * - 只写本地，不上传。
 *
 * 安卓用 MediaCodec 编 AAC（64/128 kbps）；桌面版不引入 ffmpeg，直接保留无损 WAV，
 * 体积约为 AAC 的 4 倍（约 115 MB/小时），但兼容所有转写接口与播放器。
 */
class WavRecorder {
    private var sessionId: Long = 0
    private var dir: File? = null
    private var shardIndex = 0
    private var raf: RandomAccessFile? = null
    private var dataBytes: Long = 0
    private var totalBytes: Long = 0
    private val shards = mutableListOf<File>()

    companion object {
        const val SAMPLE_RATE = 16_000
        const val BYTES_PER_SECOND = SAMPLE_RATE * 2L
        private const val SHARD_SECONDS = 10 * 60

        private fun writeHeader(out: RandomAccessFile, dataLen: Long) {
            val byteRate = SAMPLE_RATE * 2
            out.writeBytes("RIFF")
            out.write(intLEs((36 + dataLen).toInt()))
            out.writeBytes("WAVE")
            out.writeBytes("fmt ")
            out.write(intLEs(16))
            out.write(shortLEs(1))
            out.write(shortLEs(1))
            out.write(intLEs(SAMPLE_RATE))
            out.write(intLEs(byteRate))
            out.write(shortLEs(2))
            out.write(shortLEs(16))
            out.writeBytes("data")
            out.write(intLEs(dataLen.toInt()))
        }

        private fun intLEs(v: Int) =
            byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(), ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())

        private fun shortLEs(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())

        /** 崩溃恢复：把已经落盘的分片合并为 lecture.wav。 */
        fun mergeShards(dir: File): RecordingResult? {
            val shards =
                dir.listFiles { f -> f.isFile && f.name.startsWith("shard_") && f.extension.equals("wav", true) }
                    ?.sortedBy { it.name }
                    .orEmpty()
            if (shards.isEmpty()) return null
            val total = shards.sumOf { (it.length() - 44).coerceAtLeast(0) }
            if (total <= 0) return null
            return try {
                val merged = File(dir, "lecture.wav")
                RandomAccessFile(merged, "rw").use { out ->
                    out.setLength(0)
                    writeHeader(out, total)
                    shards.forEach { shard ->
                        RandomAccessFile(shard, "r").use { input ->
                            input.seek(44)
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
                shards.forEach { runCatching { it.delete() } }
                RecordingResult(
                    filePath = merged.absolutePath,
                    durationMs = total * 1000 / BYTES_PER_SECOND,
                    sizeBytes = merged.length(),
                    sampleRate = SAMPLE_RATE,
                    shardPaths = emptyList(),
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    @Synchronized
    fun start(sessionId: Long, recordingsDir: File): Result<Unit> =
        try {
            this.sessionId = sessionId
            val d = File(recordingsDir, sessionId.toString())
            d.mkdirs()
            dir = d
            shards.clear()
            shardIndex = 0
            dataBytes = 0
            totalBytes = 0
            openShard()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun openShard() {
        val d = dir ?: error("recorder not started")
        val f = File(d, "shard_%03d.wav".format(shardIndex))
        shardIndex++
        val out = RandomAccessFile(f, "rw")
        out.setLength(0)
        writeWavHeader(out, 0)
        raf = out
        dataBytes = 0
        shards += f
    }

    @Synchronized
    fun write(samples: ShortArray) {
        val out = raf ?: return
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            bytes[i * 2] = (v and 0xff).toByte()
            bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
        }
        out.write(bytes)
        dataBytes += bytes.size
        totalBytes += bytes.size
        if (dataBytes >= SHARD_SECONDS * BYTES_PER_SECOND) {
            closeShard()
            openShard()
        }
    }

    private fun closeShard() {
        val out = raf ?: return
        try {
            out.seek(0)
            writeWavHeader(out, dataBytes)
            out.close()
        } catch (_: Exception) {
        }
        raf = null
    }

    private fun writeWavHeader(out: RandomAccessFile, dataLen: Long) = writeHeader(out, dataLen)

    private fun intLE(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(), ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())

    private fun shortLE(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())

    @Synchronized
    fun finish(): Result<RecordingResult> {
        closeShard()
        val d = dir ?: return Result.failure(IllegalStateException("录音未开始"))
        if (shards.isEmpty() || totalBytes == 0L) {
            return Result.failure(IllegalStateException("没有录到音频"))
        }
        val merged = File(d, "lecture.wav")
        try {
            RandomAccessFile(merged, "rw").use { out ->
                out.setLength(0)
                writeWavHeader(out, totalBytes)
                shards.forEach { shard ->
                    RandomAccessFile(shard, "r").use { input ->
                        input.seek(44)
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
            shards.forEach { runCatching { it.delete() } }
            return Result.success(
                RecordingResult(
                    filePath = merged.absolutePath,
                    durationMs = totalBytes * 1000 / BYTES_PER_SECOND,
                    sizeBytes = merged.length(),
                    sampleRate = SAMPLE_RATE,
                    shardPaths = emptyList(),
                ),
            )
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            raf = null
            shards.clear()
        }
    }

    @Synchronized
    fun abort() {
        runCatching { closeShard() }
        shards.forEach { runCatching { it.delete() } }
        shards.clear()
        raf = null
    }
}
