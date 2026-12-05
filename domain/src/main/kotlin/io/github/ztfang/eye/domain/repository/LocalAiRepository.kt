package io.github.ztfang.eye.domain.repository

import io.github.ztfang.eye.domain.model.KnowledgePack
import io.github.ztfang.eye.domain.model.LocalLlmModel
import kotlinx.coroutines.flow.Flow

/** 本地 AI 资产（GGUF 模型 / 知识包）的安装状态。 */
data class LocalAssetState(
    val id: String,
    val installed: Boolean = false,
    val bytes: Long = 0L,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val error: String? = null,
)

/** 本地 AI 文件仓库：模型与知识包都落在 filesDir/local_ai，删 App 即清理。 */
interface LocalAiRepository {
    fun observeLlmModels(): Flow<Map<String, LocalAssetState>>

    fun observeKnowledgePacks(): Flow<Map<String, LocalAssetState>>

    fun llmModelPath(id: String): String?

    fun knowledgePackPath(id: String): String?

    fun isLlmInstalled(id: String): Boolean

    /**
     * 用户是否主动删除过这个内置模型。删除后启动时不再自动从安装包释放
     * （否则用户刚释放的 1.1GB 空间下次打开又被占回去）；点“释放到本机”会重新释放。
     */
    fun isBundledModelDismissed(id: String): Boolean

    /** 内置模型：从 APK assets 复制到 filesDir，不联网。 */
    suspend fun ensureBundledModel(
        model: LocalLlmModel,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    suspend fun downloadLlmModel(
        model: LocalLlmModel,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    suspend fun downloadKnowledgePack(
        pack: KnowledgePack,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    suspend fun deleteLlmModel(id: String): Result<Unit>

    suspend fun deleteKnowledgePack(id: String): Result<Unit>

    fun cancel(id: String)
}
