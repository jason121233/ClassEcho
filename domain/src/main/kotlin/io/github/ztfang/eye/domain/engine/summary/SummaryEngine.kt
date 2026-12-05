package io.github.ztfang.eye.domain.engine.summary

/** 总结引擎：只负责一次 LLM 文本补全，分段与合并由 UseCase 负责。 */
interface SummaryEngine {
    fun isReady(): Boolean

    suspend fun complete(
        systemPrompt: String,
        userContent: String,
    ): Result<String>
}
