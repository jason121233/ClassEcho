package io.github.ztfang.eye.engine.qa

import io.github.ztfang.eye.domain.engine.qa.QuestionAnswerEngine
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.engine.translation.llm.LLMClient
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * L3：一次 LLM 调用完成「判定 + 作答」。
 *
 * 失败策略：
 * - 网络错误 → Result.failure，由 UseCase 静默跳过（绝不打断字幕）；
 * - JSON 解析失败 → 尝试从文本里截取第一个 `{...}`；
 * - 仍然失败 → 用原始文本当作答案，confidence 置 0（宁可显示一句话，也不弹错误）。
 */
@Singleton
class LlmQuestionAnswerEngine
    @Inject
    constructor(
        private val llmClient: LLMClient,
    ) : QuestionAnswerEngine {
        override fun isReady(): Boolean = true

        override suspend fun analyze(
            context: List<String>,
            utterance: String,
            localThreshold: Float?,
        ): Result<QaResult> =
            try {
                val raw =
                    llmClient.chat(
                        listOf(
                            "system" to QaPrompts.SYSTEM,
                            "user" to QaPrompts.userPrompt("", context, utterance),
                        ),
                    )
                Result.success(parse(raw, utterance))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

        private fun parse(
            raw: String,
            utterance: String,
        ): QaResult {
            val jsonText = extractJson(raw)
            if (jsonText != null) {
                try {
                    val obj = JSONObject(jsonText)
                    val isQuestion =
                        when {
                            obj.has("is_question") -> obj.optBoolean("is_question", false)
                            obj.has("isQuestion") -> obj.optBoolean("isQuestion", false)
                            else -> false
                        }
                    return QaResult(
                        isQuestion = isQuestion,
                        confidence = obj.optDouble("confidence", 0.0).toFloat().coerceIn(0f, 1f),
                        question = obj.optString("question", utterance).ifBlank { utterance },
                        answer = obj.optString("answer", ""),
                    )
                } catch (_: Exception) {
                    // fall through
                }
            }
            return QaResult(
                isQuestion = true,
                confidence = 0.5f,
                question = utterance,
                answer = raw.trim().take(160),
            )
        }

        private fun extractJson(raw: String): String? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return raw.substring(start, end + 1)
        }

        override suspend fun release() = Unit
    }
