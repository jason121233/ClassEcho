package io.github.ztfang.eye.data.repository

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ztfang.eye.domain.model.KnowledgePack
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.LocalAssetState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 本地 AI 文件仓库。
 *
 * 目录：
 * - filesDir/local_ai/models/<modelId>.gguf
 * - filesDir/local_ai/knowledge/<packId>.json
 *
 * 下载使用 .part + Range 续传；GGUF 严格校验字节数，知识包只校验非空 JSON 文件。
 */
@Singleton
class LocalAiRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val okHttpClient: OkHttpClient,
    ) : LocalAiRepository {
        private val root: File get() = File(context.filesDir, "local_ai")
        private val modelDir: File get() = File(root, "models")
        private val packDir: File get() = File(root, "knowledge")

        private val llmStates = MutableStateFlow(scanLlm())
        private val packStates = MutableStateFlow(scanPacks())
        private val calls = ConcurrentHashMap<String, okhttp3.Call>()
        private val inFlight = ConcurrentHashMap<String, Boolean>()
        private val cancelled = ConcurrentHashMap.newKeySet<String>()

        override fun observeLlmModels(): Flow<Map<String, LocalAssetState>> = llmStates.asStateFlow()

        override fun observeKnowledgePacks(): Flow<Map<String, LocalAssetState>> = packStates.asStateFlow()

        override fun llmModelPath(id: String): String? {
            val model = LocalLlmModel.fromId(id)
            val file = File(modelDir, model.fileName)
            return if (file.isFile && file.length() > 0) file.absolutePath else null
        }

        override fun knowledgePackPath(id: String): String? {
            val pack = KnowledgePack.fromId(id) ?: return null
            val file = File(packDir, pack.fileName)
            return if (file.isFile && file.length() > 0) file.absolutePath else null
        }

        override fun isLlmInstalled(id: String): Boolean = llmModelPath(id) != null

        private fun dismissedMarker(id: String): File {
            val model = LocalLlmModel.fromId(id)
            return File(modelDir, "${model.fileName}.dismissed")
        }

        override fun isBundledModelDismissed(id: String): Boolean = dismissedMarker(id).isFile

        override suspend fun ensureBundledModel(
            model: LocalLlmModel,
            onProgress: (Float) -> Unit,
        ): Result<String> =
            // 复制 1.1GB 资产可能持续几十秒；不能因为引导页/设置页的 ViewModel
            // 被导航销毁就取消，否则用户刚选完本地模型，第一问又要重新复制。
            withContext(Dispatchers.IO + NonCancellable) {
                if (inFlight.putIfAbsent(model.id, true) != null) {
                    // 另一个入口（引导页/设置页/第一问）已经在复制同一个内置模型。
                    // 这里等它完成，而不是直接报“正在准备”，否则用户刚选本地模型就问问题会失败。
                    val target = File(modelDir, model.fileName)
                    repeat(600) {
                        if (target.isFile && target.length() == model.sizeBytes) {
                            updateLlm(model.id, installed = true, bytes = target.length(), progress = 1f)
                            return@withContext Result.success(target.absolutePath)
                        }
                        if (!inFlight.containsKey(model.id)) {
                            return@withContext Result.failure(
                                IllegalStateException(
                                    llmModelPath(model.id)?.let { "模型已就绪" } ?: "内置模型准备失败，请到模型页重试",
                                ),
                            )
                        }
                        onProgress(0.01f)
                        delay(300)
                    }
                    return@withContext Result.failure(IllegalStateException("内置模型准备超时，请重试"))
                }
                cancelled.remove(model.id)
                try {
                    val target = File(modelDir, model.fileName)
                    if (target.isFile && target.length() == model.sizeBytes) {
                        updateLlm(model.id, installed = true, bytes = target.length(), progress = 1f)
                        return@withContext Result.success(target.absolutePath)
                    }
                    target.parentFile?.mkdirs()
                    // 空间预检：1.1GB 释放中途 ENOSPC 会留下半截 .part 并报一句看不懂的
                    // “write failed”，这里直接说清需要多少、还剩多少。
                    val usable = modelDir.usableSpace
                    if (usable in 1 until model.sizeBytes + MIN_FREE_BYTES) {
                        error(
                            "手机空间不足：释放内置模型需要 ${model.sizeMb}MB，当前可用 ${usable / 1024 / 1024}MB",
                        )
                    }
                    val part = File(target.parentFile, "${target.name}.part")
                    part.delete()
                    val assetPath = "bundled-llm/${model.fileName}"
                    val available =
                        runCatching { context.assets.open(assetPath) }.getOrElse {
                            return@withContext Result.failure(
                                IllegalStateException("安装包未内置 ${model.displayName}，请改用下载"),
                            )
                        }
                    var copied = 0L
                    var lastEmit = 0L
                    update(model.id, isPack = false, downloading = true, progress = 0f)
                    available.use { input ->
                        FileOutputStream(part).use { out ->
                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                if (cancelled.contains(model.id)) {
                                    throw IOException("已取消")
                                }
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                copied += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 300) {
                                    lastEmit = now
                                    val progress = (copied.toFloat() / model.sizeBytes).coerceIn(0f, 0.999f)
                                    update(
                                        model.id,
                                        isPack = false,
                                        downloading = true,
                                        bytes = copied,
                                        progress = progress,
                                    )
                                    onProgress(progress)
                                }
                            }
                        }
                    }
                    if (part.length() != model.sizeBytes) {
                        part.delete()
                        error("内置模型大小异常：${part.length()} / ${model.sizeBytes}")
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    // 用户主动释放过 → 清掉“已删除”标记，之后启动时会自动保持就绪
                    dismissedMarker(model.id).delete()
                    updateLlm(model.id, installed = true, bytes = target.length(), progress = 1f)
                    onProgress(1f)
                    Log.i(TAG, "内置模型已启用：$model.id (${target.length()}B)")
                    Result.success(target.absolutePath)
                } catch (e: Exception) {
                    Log.w(TAG, "启用内置模型失败：${model.id}: ${e.message}")
                    update(model.id, isPack = false, installed = false, progress = 0f, error = e.message)
                    Result.failure(e)
                } finally {
                    inFlight.remove(model.id)
                }
            }

        override suspend fun downloadLlmModel(
            model: LocalLlmModel,
            onProgress: (Float) -> Unit,
        ): Result<String> =
            withContext(Dispatchers.IO) {
                if (inFlight.putIfAbsent(model.id, true) != null) {
                    return@withContext Result.failure(IllegalStateException("模型正在下载"))
                }
                cancelled.remove(model.id)
                try {
                    val target = File(modelDir, model.fileName)
                    if (target.isFile && target.length() == model.sizeBytes) {
                        updateLlm(model.id, installed = true, bytes = target.length(), progress = 1f)
                        return@withContext Result.success(target.absolutePath)
                    }
                    downloadFile(
                        id = model.id,
                        url = model.downloadUrl,
                        target = target,
                        expectedBytes = model.sizeBytes,
                        isPack = false,
                        onProgress = onProgress,
                    )
                } finally {
                    inFlight.remove(model.id)
                }
            }

        override suspend fun downloadKnowledgePack(
            pack: KnowledgePack,
            onProgress: (Float) -> Unit,
        ): Result<String> =
            withContext(Dispatchers.IO) {
                if (inFlight.putIfAbsent(pack.id, true) != null) {
                    return@withContext Result.failure(IllegalStateException("知识包正在下载"))
                }
                try {
                    val target = File(packDir, pack.fileName)
                    if (target.isFile && target.length() > 0) {
                        updatePack(pack.id, installed = true, bytes = target.length(), progress = 1f)
                        return@withContext Result.success(target.absolutePath)
                    }
                    // 知识包只有几十 KB，随安装包附带一份；优先本机启用，避免国内网络
                    // 访问 jsDelivr/GitHub 失败导致“下载”按钮永远转圈。
                    val hasBundled =
                        runCatching { context.assets.open("knowledge-packs/${pack.fileName}").close() }.isSuccess
                    if (hasBundled) {
                        return@withContext enableBundledPack(pack, target)
                    }
                    downloadFile(
                        id = pack.id,
                        url = pack.downloadUrl,
                        target = target,
                        expectedBytes = 0L,
                        isPack = true,
                        onProgress = onProgress,
                    )
                } finally {
                    inFlight.remove(pack.id)
                }
            }

        private fun downloadFile(
            id: String,
            url: String,
            target: File,
            expectedBytes: Long,
            isPack: Boolean,
            onProgress: (Float) -> Unit,
        ): Result<String> {
            val host = runCatching { URL(url).host }.getOrNull()
            if (host == null || host !in ALLOWED_HOSTS) {
                val msg = "下载源未授权：$host"
                update(id, isPack, error = msg)
                return Result.failure(SecurityException(msg))
            }
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, "${target.name}.part")
            var lastError: Exception? = null

            repeat(MAX_RETRIES) { attempt ->
                try {
                    val existing = if (part.isFile) part.length() else 0L
                    if (existing > 0 && expectedBytes > 0 && existing == expectedBytes) {
                        part.renameTo(target)
                        update(id, isPack, installed = true, bytes = target.length(), progress = 1f)
                        return Result.success(target.absolutePath)
                    }
                    val request =
                        Request
                            .Builder()
                            .url(url)
                            .apply { if (existing > 0) header("Range", "bytes=$existing-") }
                            .build()
                    val call = okHttpClient.newCall(request)
                    calls[id] = call
                    call.execute().use { response ->
                        if (response.code == 416) {
                            part.delete()
                            throw IOException("HTTP 416，重新下载")
                        }
                        if (!response.isSuccessful) {
                            throw IOException("HTTP ${response.code}")
                        }
                        val body = response.body ?: throw IOException("响应为空")
                        val append = response.code == 206 && existing > 0
                        if (!append && part.exists()) part.delete()
                        val total =
                            when {
                                response.code == 206 -> parseContentRangeTotal(response.header("Content-Range"))
                                body.contentLength() > 0 -> body.contentLength()
                                expectedBytes > 0 -> expectedBytes
                                else -> -1L
                            } ?: -1L
                        var readTotal = if (append) existing else 0L
                        var lastEmit = 0L
                        FileOutputStream(part, append).use { out ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    if (calls[id]?.isCanceled() == true || cancelled.contains(id)) {
                                        throw IOException("已取消")
                                    }
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    readTotal += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 250 || (total > 0 && readTotal >= total)) {
                                        lastEmit = now
                                        val progress =
                                            if (total > 0) {
                                                (readTotal.toFloat() / total).coerceIn(0f, 1f)
                                            } else {
                                                0f
                                            }
                                        update(
                                            id,
                                            isPack,
                                            downloading = true,
                                            bytes = readTotal,
                                            progress = progress,
                                            error = null,
                                        )
                                        onProgress(progress)
                                    }
                                }
                            }
                        }
                        if (expectedBytes > 0 && part.length() != expectedBytes) {
                            part.delete()
                            throw IOException("文件大小不一致：${part.length()} / $expectedBytes")
                        }
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    update(id, isPack, installed = true, bytes = target.length(), progress = 1f)
                    Log.i(TAG, "下载完成：$id -> ${target.absolutePath} (${target.length()}B)")
                    return Result.success(target.absolutePath)
                } catch (e: Exception) {
                    lastError = e
                    if (calls[id]?.isCanceled() == true) {
                        part.delete()
                        update(id, isPack, installed = false, progress = 0f, error = null)
                        return Result.failure(IOException("已取消"))
                    }
                    Log.w(TAG, "下载失败 $id（第 ${attempt + 1}/$MAX_RETRIES 次）：${e.message}")
                    if (attempt < MAX_RETRIES - 1) {
                        Thread.sleep(1_500L * (attempt + 1))
                    }
                } finally {
                    calls.remove(id)
                }
            }
            val msg = lastError?.message ?: "下载失败"
            update(id, isPack, installed = false, progress = 0f, error = msg)
            return Result.failure(lastError ?: IOException(msg))
        }

                override suspend fun deleteLlmModel(id: String): Result<Unit> =
            withContext(Dispatchers.IO) {
                val model = LocalLlmModel.fromId(id)
                File(modelDir, model.fileName).delete()
                File(modelDir, "${model.fileName}.part").delete()
                // 内置模型删掉后记一笔：启动时不再自动从安装包释放，把空间留给用户
                if (model.bundled) runCatching { dismissedMarker(id).writeText("dismissed") }
                updateLlm(id, installed = false, progress = 0f)
                Result.success(Unit)
            }

        private fun enableBundledPack(
            pack: KnowledgePack,
            target: File,
        ): Result<String> =
            runCatching {
                val input =
                    runCatching { context.assets.open("knowledge-packs/${pack.fileName}") }
                        .getOrElse { error("安装包内没有知识包副本：${it.message}") }
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, "${target.name}.part")
                input.use { source ->
                    FileOutputStream(part).use { out -> source.copyTo(out, 64 * 1024) }
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                if (target.length() <= 0) error("知识包副本为空")
                updatePack(pack.id, installed = true, bytes = target.length(), progress = 1f, error = null)
                Log.i(TAG, "知识包已从安装包启用：${pack.id}（${target.length()}B）")
                target.absolutePath
            }.onFailure {
                updatePack(pack.id, installed = false, progress = 0f, error = it.message)
            }

        override suspend fun deleteKnowledgePack(id: String): Result<Unit> =
            withContext(Dispatchers.IO) {
                val pack = KnowledgePack.fromId(id)
                if (pack != null) {
                    File(packDir, pack.fileName).delete()
                    File(packDir, "${pack.fileName}.part").delete()
                }
                updatePack(id, installed = false, progress = 0f)
                Result.success(Unit)
            }

        override fun cancel(id: String) {
            cancelled.add(id)
            calls[id]?.cancel()
        }

        private fun scanLlm(): Map<String, LocalAssetState> =
            LocalLlmModel.entries.associate { model ->
                val file = File(File(context.filesDir, "local_ai/models"), model.fileName)
                model.id to
                    LocalAssetState(
                        id = model.id,
                        installed = file.isFile && file.length() > 0,
                        bytes = file.length(),
                    )
            }

        private fun scanPacks(): Map<String, LocalAssetState> =
            KnowledgePack.entries.associate { pack ->
                val file = File(File(context.filesDir, "local_ai/knowledge"), pack.fileName)
                pack.id to
                    LocalAssetState(
                        id = pack.id,
                        installed = file.isFile && file.length() > 0,
                        bytes = file.length(),
                    )
            }

        private fun updateLlm(
            id: String,
            installed: Boolean = false,
            bytes: Long = 0L,
            progress: Float = 0f,
            error: String? = null,
        ) {
            llmStates.value =
                llmStates.value + (
                    id to
                        LocalAssetState(
                            id = id,
                            installed = installed,
                            bytes = bytes,
                            downloading = progress in 0.001f..0.999f && error == null && !installed,
                            progress = progress,
                            error = error,
                        )
                )
        }

        private fun updatePack(
            id: String,
            installed: Boolean = false,
            bytes: Long = 0L,
            progress: Float = 0f,
            error: String? = null,
        ) {
            packStates.value =
                packStates.value + (
                    id to
                        LocalAssetState(
                            id = id,
                            installed = installed,
                            bytes = bytes,
                            downloading = progress in 0.001f..0.999f && error == null && !installed,
                            progress = progress,
                            error = error,
                        )
                )
        }

        private fun update(
            id: String,
            isPack: Boolean,
            installed: Boolean = false,
            bytes: Long = 0L,
            progress: Float = 0f,
            downloading: Boolean = false,
            error: String? = null,
        ) {
            val state =
                LocalAssetState(
                    id = id,
                    installed = installed,
                    bytes = bytes,
                    downloading = downloading,
                    progress = progress,
                    error = error,
                )
            if (isPack) {
                packStates.value = packStates.value + (id to state)
            } else {
                llmStates.value = llmStates.value + (id to state)
            }
        }

        private fun parseContentRangeTotal(value: String?): Long? {
            if (value == null) return null
            val slash = value.lastIndexOf('/')
            if (slash < 0 || slash == value.length - 1) return null
            return value.substring(slash + 1).toLongOrNull()
        }

        private companion object {
            const val TAG = "LocalAiRepository"
            const val MAX_RETRIES = 3

            /** 释放/下载模型后至少要留下的空间（256MB），低于此值直接拒绝。 */
            const val MIN_FREE_BYTES = 256L * 1024 * 1024

            val ALLOWED_HOSTS =
                setOf(
                    "hf-mirror.com",
                    "cdn.jsdelivr.net",
                    "raw.githubusercontent.com",
                    "objects.githubusercontent.com",
                )
        }
    }
