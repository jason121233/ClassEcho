package io.github.ztfang.eye.desktop.asr

import io.github.ztfang.eye.domain.engine.asr.CloudTranscriber
import io.github.ztfang.eye.domain.model.CloudTranscript
import io.github.ztfang.eye.domain.model.TranscriptSegment
import io.github.ztfang.eye.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容的整段识别（/audio/transcriptions）。
 *
 * 桌面版录音是 WAV，直接按 24 MB 上限切片，不再依赖 MediaExtractor；
 * 时间戳按切片在整段录音中的起点偏移。只在用户点“云端精修”时上传。
 */
class DesktopCloudTranscriber(
    private val settings: SettingsRepository,
    sharedClient: OkHttpClient,
) : CloudTranscriber {
    private val client =
        sharedClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(300, TimeUnit.SECONDS)
            .build()

    private val audioMedia = "audio/wav".toMediaType()

    override suspend fun isConfigured(): Boolean {
        val base = settings.cloudAsrBaseUrl.first().trim()
        val key = settings.cloudAsrApiKey.first().trim()
        return base.isNotBlank() && key.isNotBlank()
    }

    override suspend fun transcribeFile(
        filePath: String,
        language: String?,
        onProgress: (Float) -> Unit,
    ): Result<CloudTranscript> =
        withContext(Dispatchers.IO) {
            try {
                val baseUrl = settings.cloudAsrBaseUrl.first().trim().trimEnd('/')
                val apiKey = settings.cloudAsrApiKey.first().trim()
                val model = settings.cloudAsrModel.first().trim().ifBlank { "whisper-1" }
                if (baseUrl.isBlank() || apiKey.isBlank()) error("尚未配置云端识别 Base URL / API Key")
                val source = File(filePath)
                if (!source.isFile || source.length() == 0L) error("录音文件不存在或为空")

                val wav = WavInfo.read(source)
                val chunks = splitWav(source, wav)
                val totalDurationMs = wav.dataBytes * 1000 / (wav.sampleRate * wav.channels * wav.bitsPerSample / 8).toLong()
                val texts = mutableListOf<String>()
                val segments = mutableListOf<TranscriptSegment>()
                try {
                    chunks.forEachIndexed { i, chunk ->
                        onProgress(0.05f + 0.9f * i / chunks.size)
                        val up = upload(baseUrl, apiKey, model, chunk.file, language)
                        texts += up.text
                        segments += up.segments.map { it.copy(startMs = it.startMs + chunk.startMs, endMs = it.endMs + chunk.startMs) }
                    }
                } finally {
                    chunks.filter { it.file != source }.forEach { it.file.delete() }
                }
                onProgress(1f)
                Result.success(
                    CloudTranscript(
                        text = texts.filter { it.isNotBlank() }.joinToString("\n"),
                        segments = segments,
                        provider = "OpenAI 兼容 · $model",
                        costEstimateYuan = totalDurationMs / 60_000.0 * 0.006 * 7.2,
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun upload(
        baseUrl: String,
        apiKey: String,
        model: String,
        file: File,
        language: String?,
    ): UploadResult {
        val endpoint = if (baseUrl.endsWith("/audio/transcriptions")) baseUrl else "$baseUrl/audio/transcriptions"
        val body =
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, file.asRequestBody(audioMedia))
                .addFormDataPart("model", model)
                .apply { if (!language.isNullOrBlank()) addFormDataPart("language", language) }
                .addFormDataPart("response_format", if (model.contains("whisper", true)) "verbose_json" else "json")
                .build()
        val request =
            Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $apiKey")
                .post(body)
                .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string() ?: ""
            if (!response.isSuccessful) error("云端识别失败 HTTP ${response.code}: ${raw.take(300)}")
            val json = JSONObject(raw)
            val text = json.optString("text", "").trim()
            val durationMs = (json.optDouble("duration", 0.0) * 1000).toLong()
            val list = mutableListOf<TranscriptSegment>()
            json.optJSONArray("segments")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val content = item.optString("text", "").trim()
                    if (content.isBlank()) continue
                    list +=
                        TranscriptSegment(
                            startMs = (item.optDouble("start", 0.0) * 1000).toLong(),
                            endMs = (item.optDouble("end", 0.0) * 1000).toLong(),
                            text = content,
                            refined = true,
                        )
                }
            }
            if (list.isEmpty() && text.isNotBlank()) {
                list += TranscriptSegment(startMs = 0, endMs = durationMs, text = text, refined = true)
            }
            return UploadResult(text, list)
        }
    }

    private data class UploadResult(val text: String, val segments: List<TranscriptSegment>)

    private data class Chunk(val file: File, val startMs: Long)

    private fun splitWav(source: File, info: WavInfo): List<Chunk> {
        val bytesPerMs = (info.sampleRate * info.channels * info.bitsPerSample / 8) / 1000L
        val maxData = 24L * 1024 * 1024
        if (info.dataBytes <= maxData) return listOf(Chunk(source, 0))
        val result = mutableListOf<Chunk>()
        RandomAccessFile(source, "r").use { input ->
            var offset = 0L
            var index = 0
            while (offset < info.dataBytes) {
                val len = minOf(maxData, info.dataBytes - offset)
                val part = File(source.parentFile, "${source.nameWithoutExtension}_part${index}.wav")
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(0)
                    writeHeader(out, info, len)
                    input.seek(info.dataOffset + offset)
                    val buf = ByteArray(256 * 1024)
                    var remaining = len
                    while (remaining > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        remaining -= n
                    }
                }
                result += Chunk(part, offset / bytesPerMs)
                offset += len
                index++
            }
        }
        return result
    }

    private fun writeHeader(out: RandomAccessFile, info: WavInfo, dataLen: Long) {
        val byteRate = info.sampleRate * info.channels * info.bitsPerSample / 8
        out.writeBytes("RIFF")
        out.write(intLE((36 + dataLen).toInt()))
        out.writeBytes("WAVEfmt ")
        out.write(intLE(16))
        out.write(shortLE(1))
        out.write(shortLE(info.channels))
        out.write(intLE(info.sampleRate))
        out.write(intLE(byteRate))
        out.write(shortLE(info.channels * info.bitsPerSample / 8))
        out.write(shortLE(info.bitsPerSample))
        out.writeBytes("data")
        out.write(intLE(dataLen.toInt()))
    }

    private fun intLE(v: Int) =
        byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(), ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte())

    private fun shortLE(v: Int) = byteArrayOf((v and 0xff).toByte(), ((v shr 8) and 0xff).toByte())

    data class WavInfo(
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val dataOffset: Long,
        val dataBytes: Long,
    ) {
        companion object {
            /** 解析标准 PCM WAV 的 fmt/data 块；录音器写的是固定 44 字节头，但这里按块遍历更稳。 */
            fun read(file: File): WavInfo =
                RandomAccessFile(file, "r").use { raf ->
                    val riff = ByteArray(12)
                    raf.readFully(riff)
                    require(String(riff, 0, 4) == "RIFF" && String(riff, 8, 4) == "WAVE") { "不是 WAV 文件" }
                    var sampleRate = 16000
                    var channels = 1
                    var bits = 16
                    var dataOffset = 44L
                    var dataBytes = 0L
                    while (raf.filePointer < raf.length()) {
                        val id = ByteArray(4)
                        if (raf.read(id) < 4) break
                        val size = readIntLE(raf).let { if (it < 0) 0 else it }
                        val name = String(id)
                        if (name == "fmt ") {
                            readShortLE(raf) // audio format
                            channels = readShortLE(raf)
                            sampleRate = readIntLE(raf)
                            readIntLE(raf) // byte rate
                            readShortLE(raf) // block align
                            bits = readShortLE(raf)
                            raf.seek(raf.filePointer + (size - 16))
                        } else if (name == "data") {
                            dataOffset = raf.filePointer
                            dataBytes = size.toLong()
                            break
                        } else {
                            raf.seek(raf.filePointer + size)
                        }
                    }
                    WavInfo(sampleRate, channels, bits, dataOffset, dataBytes)
                }

            private fun readIntLE(raf: RandomAccessFile): Int {
                val b = ByteArray(4)
                raf.readFully(b)
                return (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8) or
                    ((b[2].toInt() and 0xff) shl 16) or ((b[3].toInt() and 0xff) shl 24)
            }

            private fun readShortLE(raf: RandomAccessFile): Int {
                val b = ByteArray(2)
                raf.readFully(b)
                return (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
            }
        }
    }
}
