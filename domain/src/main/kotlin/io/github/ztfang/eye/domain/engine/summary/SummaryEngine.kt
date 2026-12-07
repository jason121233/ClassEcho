package io.github.ztfang.eye.domain.engine.summary

/** 总结引擎：只负责一次 LLM 文本补全，分段与合并由 UseCase 负责。 */
interface SummaryEngine {
    /** 是否是手机上的小模型；本地小模型在短课上容易复读，UseCase 会做额外质检。 */
    val isLocal: Boolean get() = false

    fun isReady(): Boolean

    suspend fun complete(
        systemPrompt: String,
        userContent: String,
    ): Result<String>
}
