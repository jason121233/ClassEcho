package io.github.ztfang.eye.desktop.model

import io.github.ztfang.eye.desktop.AppPaths
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * 本地模型管理：优先用内置/已下载模型，缺失时从 ModelScope / HuggingFace 拉取。
 * 安卓版把模型打进 APK；桌面版允许首启下载，也支持把模型放到安装目录 models/ 下随包分发。
 */
object ModelManager {
    private val http =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .build()

    fun modelIdForAsr(asrModel: String): String =
        when (asrModel.lowercase()) {
            "multilingual", "nemotron", "nemotron-3.5" -> SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId
            else -> SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId
        }

    fun modelById(modelId: String): SherpaOnnxModel? = SherpaOnnxModel.fromModelId(modelId)

    /** 已就绪：关键文件齐全且大小合理（开发期直接引用安卓 assets 也算就绪）。 */
    fun isModelReady(modelId: String): Boolean {
        val model = modelById(modelId) ?: return false
        val dir = AppPaths.bundledModelDir(modelId)
        if (!dir.isDirectory) return false
        return listOf(model.encoderFile, model.decoderFile, model.joinerFile, model.tokensFile).all { name ->
            val f = File(dir, name)
            f.isFile && f.length() > 1024
        }
    }

    fun modelDir(modelId: String): File = AppPaths.bundledModelDir(modelId)

    suspend fun ensureModel(modelId: String, onProgress: (Float, String) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                val model = modelById(modelId) ?: error("未知模型：$modelId")
                val target = File(AppPaths.sherpaModels, modelId)
                if (isModelReady(modelId)) {
                    onProgress(1f, "模型已就绪")
                    return@withContext Result.success(AppPaths.bundledModelDir(modelId))
                }
                val files = model.files ?: return@withContext Result.failure(
                    IllegalStateException("${model.displayName} 需要手动安装（Windows 版暂不支持该压缩包自动解压）"),
                )
                target.mkdirs()
                val totalBytes = files.sumOf { it.sizeBytes }.coerceAtLeast(1L)
                var doneBytes = 0L
                files.forEachIndexed { index, spec ->
                    val out = File(target, spec.relativePath)
                    val ok = out.isFile && out.length() == spec.sizeBytes
                    if (ok) {
                        doneBytes += spec.sizeBytes
                    } else {
                        out.delete()
                        val part = File(target, spec.relativePath + ".part")
                        val request = Request.Builder().url(spec.url).build()
                        http.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) error("下载失败 HTTP ${response.code}：${spec.relativePath}")
                            val body = response.body ?: error("下载响应为空")
                            val length = body.contentLength().takeIf { it > 0 } ?: spec.sizeBytes
                            part.outputStream().use { outs ->
                                body.byteStream().use { ins ->
                                    val buf = ByteArray(256 * 1024)
                                    var readTotal = 0L
                                    var lastReport = 0L
                                    while (true) {
                                        val n = ins.read(buf)
                                        if (n <= 0) break
                                        outs.write(buf, 0, n)
                                        readTotal += n
                                        val now = System.currentTimeMillis()
                                        if (now - lastReport > 250) {
                                            lastReport = now
                                            val fraction = (doneBytes + readTotal.toDouble() * spec.sizeBytes / length) / totalBytes
                                            onProgress(fraction.toFloat().coerceIn(0f, 0.99f), "正在下载 ${model.displayName} (${index + 1}/${files.size})")
                                        }
                                    }
                                }
                            }
                        }
                        if (part.length() != spec.sizeBytes && spec.sizeBytes > 0) {
                            // 大小不完全一致也接受（CDN 可能压缩/更新），但太小视为失败
                            if (part.length() < spec.sizeBytes * 0.95) error("下载不完整：${spec.relativePath}")
                        }
                        if (!part.renameTo(out)) {
                            part.copyTo(out, overwrite = true)
                            part.delete()
                        }
                        doneBytes += spec.sizeBytes
                    }
                }
                onProgress(1f, "模型已就绪")
                Result.success(target)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /** Silero VAD：内置 643KB，随包分发；首次运行时释放到数据目录。 */
    fun ensureVad(): Result<File> {
        val existing = AppPaths.sileroVadModel()
        if (existing.isFile && existing.length() > 1024) return Result.success(existing)
        return try {
            val out = File(AppPaths.models, "silero_vad.onnx")
            val input = ModelManager::class.java.classLoader.getResourceAsStream("silero_vad.onnx")
                ?: error("内置 silero_vad.onnx 缺失")
            input.use { ins -> out.outputStream().use { outs -> ins.copyTo(outs) } }
            Result.success(out)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 删除某个已下载模型，释放磁盘。 */
    fun deleteModel(modelId: String): Result<Unit> =
        try {
            val dir = File(AppPaths.sherpaModels, modelId)
            if (dir.exists()) dir.deleteRecursively()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
}
