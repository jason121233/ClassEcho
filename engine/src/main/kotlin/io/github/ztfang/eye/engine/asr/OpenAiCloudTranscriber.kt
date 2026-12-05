package io.github.ztfang.eye.engine.asr

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * OpenAI 兼容的整段识别客户端（v1.3 §5.1）。
 *
 * 只做「用户点了精修」这一条路径，绝不上传实时流。
 * 超过 25 MB 的 m4a 先用 MediaExtractor 按 10 分钟切片，再顺序上传，
 * 时间戳按片偏移累加。
 */
/**
 * Whisper 系列支持 verbose_json（带 segments）；GPT-Transcribe / SenseVoice 等只支持 json。
 */
private fun supportsVerboseJson(model: String): Boolean = model.contains("whisper", ignoreCase = true)

@Singleton
class OpenAiCloudTranscriber
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settingsRepository: SettingsRepository,
        sharedClient: OkHttpClient,
    ) : CloudTranscriber {
        private val client =
            sharedClient
                .newBuilder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .writeTimeout(300, TimeUnit.SECONDS)
                .build()

        private val audioMedia = "audio/mp4".toMediaType()

        override suspend fun isConfigured(): Boolean {
            val base = settingsRepository.cloudAsrBaseUrl.first().trim()
            val key = settingsRepository.cloudAsrApiKey.first().trim()
            return base.isNotBlank() && key.isNotBlank()
        }

        override suspend fun transcribeFile(
            filePath: String,
            language: String?,
            onProgress: (Float) -> Unit,
        ): Result<CloudTranscript> =
            withContext(Dispatchers.IO) {
                try {
                    val baseUrl = settingsRepository.cloudAsrBaseUrl.first().trim().trimEnd('/')
                    val apiKey = settingsRepository.cloudAsrApiKey.first().trim()
                    val model = settingsRepository.cloudAsrModel.first().trim().ifBlank { "whisper-1" }
                    if (baseUrl.isBlank() || apiKey.isBlank()) {
                        error("尚未配置云端识别 Base URL / API Key")
                    }
                    val source = File(filePath)
                    if (!source.exists() || source.length() == 0L) error("录音文件不存在或为空")

                    val chunks = splitIfNeeded(source)
                    // 时长必须在切片被删除之前算好：旧实现放在 finally 删完文件之后，
                    // estimateDurationMs 读不到文件恒返回 0，费用预估一直是 ¥0.00。
                    val totalDurationMs =
                        chunks.lastOrNull()?.let { it.startMs + estimateDurationMs(it.file) }
                            ?: estimateDurationMs(source)
                    val allSegments = mutableListOf<TranscriptSegment>()
                    val texts = mutableListOf<String>()
                    try {
                        chunks.forEachIndexed { index, chunk ->
                            onProgress(0.05f + 0.9f * index / chunks.size)
                            val uploaded = upload(baseUrl, apiKey, model, chunk.file, language)
                            texts += uploaded.text
                            // 用切片在原始录音中的起点做偏移，不能用“累计时长”，否则任一片时长误差都会累积。
                            allSegments +=
                                uploaded.segments.map {
                                    it.copy(
                                        startMs = it.startMs + chunk.startMs,
                                        endMs = it.endMs + chunk.startMs,
                                    )
                                }
                        }
                    } finally {
                        chunks.filter { it.file != source }.forEach { it.file.delete() }
                    }
                    onProgress(1f)
                    val minutes = totalDurationMs / 60_000.0
                    Result.success(
                        CloudTranscript(
                            text = texts.filter { it.isNotBlank() }.joinToString("\n"),
                            segments = allSegments,
                            provider = "OpenAI 兼容 · $model",
                            costEstimateYuan = minutes * 0.006 * 7.2,
                        ),
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        private suspend fun upload(
            baseUrl: String,
            apiKey: String,
            model: String,
            file: File,
            language: String?,
        ): UploadResult {
            val endpoint =
                if (baseUrl.endsWith("/audio/transcriptions")) {
                    baseUrl
                } else {
                    "$baseUrl/audio/transcriptions"
                }
            val body =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", file.name, file.asRequestBody(audioMedia))
                    .addFormDataPart("model", model)
                    .apply { if (!language.isNullOrBlank()) addFormDataPart("language", language) }
                    // 只有 Whisper 系列支持 verbose_json 时间轴；gpt-transcribe / gpt-4o-transcribe
                    // 以及硅基流动的 SenseVoice 只接受 json。强行传 verbose_json 会直接 400。
                    .addFormDataPart("response_format", if (supportsVerboseJson(model)) "verbose_json" else "json")
                    .build()
            val request =
                Request
                    .Builder()
                    .url(endpoint)
                    .addHeader("Authorization", "Bearer $apiKey")
                    .post(body)
                    .build()

            return withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    val raw = response.body?.string() ?: ""
                    if (!response.isSuccessful) {
                        error("云端识别失败 HTTP ${response.code}: ${raw.take(300)}")
                    }
                    val json = JSONObject(raw)
                    val text = json.optString("text", "").trim()
                    val durationMs =
                        (json.optDouble("duration", 0.0) * 1000).toLong().takeIf { it > 0 }
                            ?: estimateDurationMs(file)
                    val segments = mutableListOf<TranscriptSegment>()
                    val arr = json.optJSONArray("segments")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val content = item.optString("text", "").trim()
                            if (content.isBlank()) continue
                            segments +=
                                TranscriptSegment(
                                    startMs = (item.optDouble("start", 0.0) * 1000).toLong(),
                                    endMs = (item.optDouble("end", 0.0) * 1000).toLong(),
                                    text = content,
                                    refined = true,
                                )
                        }
                    }
                    if (segments.isEmpty() && text.isNotBlank()) {
                        segments += TranscriptSegment(startMs = 0, endMs = durationMs, text = text, refined = true)
                    }
                    UploadResult(text = text, segments = segments, durationMs = durationMs)
                }
            }
        }

        private fun estimateDurationMs(file: File): Long {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Exception) {
                0L
            } finally {
                runCatching { retriever.release() }
            }
        }

        private data class Chunk(val file: File, val startMs: Long)

        private data class UploadResult(
            val text: String,
            val segments: List<TranscriptSegment>,
            val durationMs: Long,
        )

        /**
         * 小于 25 MB 直接整传；大于则按 10 分钟切片。
         * 切片失败时退回整传（服务端可能拒绝，但至少错误来自服务端而不是本地崩溃）。
         */
        private fun splitIfNeeded(source: File): List<Chunk> {
            if (source.length() <= MAX_UPLOAD_BYTES) return listOf(Chunk(source, 0))
            val durationMs = estimateDurationMs(source)
            if (durationMs <= CHUNK_MS) return listOf(Chunk(source, 0))

            val result = mutableListOf<Chunk>()
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(source.absolutePath)
                val trackIndex = findAudioTrack(extractor)
                if (trackIndex < 0) return listOf(Chunk(source, 0))
                extractor.selectTrack(trackIndex)
                val format = extractor.getTrackFormat(trackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: MediaFormat.MIMETYPE_AUDIO_AAC

                var startMs = 0L
                var index = 0
                while (startMs < durationMs) {
                    val endMs = (startMs + CHUNK_MS).coerceAtMost(durationMs)
                    val out = File(context.cacheDir, "asr_chunk_${System.currentTimeMillis()}_$index.m4a")
                    val ok = writeChunk(extractor, format, mime, startMs * 1000, endMs * 1000, out)
                    if (!ok) {
                        out.delete()
                        break
                    }
                    result += Chunk(out, startMs)
                    startMs = endMs
                    index++
                }
            } catch (_: Exception) {
                result.forEach { it.file.delete() }
                return listOf(Chunk(source, 0))
            } finally {
                runCatching { extractor.release() }
            }
            return result.ifEmpty { listOf(Chunk(source, 0)) }
        }

        private fun writeChunk(
            extractor: MediaExtractor,
            format: MediaFormat,
            mime: String,
            startUs: Long,
            endUs: Long,
            out: File,
        ): Boolean {
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            return try {
                val outTrack = muxer.addTrack(format)
                muxer.start()
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val maxInput =
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).takeIf { it > 0 } ?: 256 * 1024
                    } else {
                        256 * 1024
                    }
                val buffer = ByteBuffer.allocate(maxInput)
                val info = MediaCodec.BufferInfo()
                var wrote = false
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val time = extractor.sampleTime
                    if (time < 0) {
                        extractor.advance()
                        continue
                    }
                    if (time >= endUs) break
                    info.set(0, size, (time - startUs).coerceAtLeast(0), extractor.sampleFlags)
                    muxer.writeSampleData(outTrack, buffer, info)
                    wrote = true
                    extractor.advance()
                }
                muxer.stop()
                wrote
            } catch (_: Exception) {
                false
            } finally {
                runCatching { muxer.release() }
            }
        }

        private fun findAudioTrack(extractor: MediaExtractor): Int {
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) return i
            }
            return -1
        }

        companion object {
            private const val MAX_UPLOAD_BYTES = 25L * 1024 * 1024
            private const val CHUNK_MS = 10L * 60 * 1000
        }
    }
