package io.github.ztfang.eye.engine.summary

import io.github.ztfang.eye.domain.engine.summary.SummaryEngine
import io.github.ztfang.eye.engine.translation.llm.LLMClient
import javax.inject.Inject
import javax.inject.Singleton

/** 用同一个 BYOK 大模型完成总结，不额外引入服务商。 */
@Singleton
class LlmSummaryEngine
    @Inject
    constructor(
        private val llmClient: LLMClient,
    ) : SummaryEngine {
        override fun isReady(): Boolean = true

        override suspend fun complete(
            systemPrompt: String,
            userContent: String,
        ): Result<String> =
            try {
                Result.success(
                    llmClient.chat(
                        listOf(
                            "system" to systemPrompt,
                            "user" to userContent,
                        ),
                    ),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
    }
