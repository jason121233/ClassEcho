package io.github.ztfang.eye.engine.qa

import io.github.ztfang.eye.domain.engine.qa.LectureKnowledgeBase
import io.github.ztfang.eye.domain.engine.qa.QuestionAnswerEngine
import io.github.ztfang.eye.domain.model.KnowledgeSnippet
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.QaSource
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 本地离线答题引擎。
 *
 * 与云端不同：L1 规则已经判定“这是提问”才会走到这里，所以不再让 0.5B/1.5B
 * 做二分类（小模型做分类容易误判），而是直接把「资料 + 上下文 + 问题」交给它作答。
 * 输出是纯文本，不做 JSON 约束，避免小模型 JSON 语法错误导致整题失败。
 */
@Singleton
class LocalQuestionAnswerEngine
    @Inject
    constructor(
        private val settings: SettingsRepository,
        private val knowledgeBase: LectureKnowledgeBase,
        private val localAiRepository: LocalAiRepository,
        private val runtime: LocalLlmRuntime,
    ) : QuestionAnswerEngine {
        override fun isReady(): Boolean = runtime.isSupported

        override suspend fun analyze(
            context: List<String>,
            utterance: String,
            localThreshold: Float?,
        ): Result<QaResult> =
            try {
                if (!runtime.isSupported) {
                    error("当前设备不支持本地模型（需要 Android 9+ 且 arm64）")
                }
                val modelId = settings.localLlmModelId.first()
                val model = io.github.ztfang.eye.domain.model.LocalLlmModel.fromId(modelId)
                val modelPath =
                    localAiRepository.llmModelPath(modelId)
                        ?: if (model.bundled) {
                            localAiRepository.ensureBundledModel(model).getOrThrow()
                        } else {
                            error("本地模型未下载，请到「设置 → 本地模型」下载后再用")
                        }
                val snippets = knowledgeBase.retrieve(utterance, limit = 4)
                val raw =
                    runtime
                        .generate(
                            modelId = modelId,
                            modelPath = modelPath,
                            systemPrompt = SYSTEM,
                            userPrompt = buildUserPrompt(context, utterance, snippets),
                            maxTokens = 300,
                        ).getOrThrow()
                val answer = LocalAnswerParser.cleanAnswer(raw)
                if (answer.isBlank()) error("本地模型没有生成答案")
                val localConfidence =
                    LocalAnswerParser.calibrateConfidence(
                        modelConfidence = LocalAnswerParser.parseConfidence(raw),
                        answer = answer,
                        utterance = utterance,
                        snippetCount = snippets.size,
                    )
                Result.success(
                    QaResult(
                        isQuestion = true,
                        // confidence 保留真实自评，QuestionAnswerUseCase 对 LOCAL 不再用云端阈值过滤。
                        confidence = localConfidence,
                        question = utterance.trim().take(80),
                        answer = answer,
                        source = QaSource.LOCAL,
                        usedKnowledge = snippets.size,
                        localConfidence = localConfidence,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

        private fun buildUserPrompt(
            context: List<String>,
            utterance: String,
            snippets: List<KnowledgeSnippet>,
        ): String =
            buildString {
                appendLine("【参考资料】")
                if (snippets.isEmpty()) {
                    appendLine("（无匹配资料，只根据课堂上下文回答）")
                } else {
                    snippets.forEachIndexed { index, snippet ->
                        appendLine("[${index + 1}] ${snippet.title}：${snippet.content.take(260)}")
                    }
                }
                appendLine()
                appendLine("【最近课堂上下文】")
                if (context.isEmpty()) {
                    appendLine("（无）")
                } else {
                    context.takeLast(6).forEach { appendLine("- ${it.take(140)}") }
                }
                appendLine()
                appendLine("【老师刚问】")
                appendLine(utterance.trim())
                appendLine()
                append("先输出 CONF 行（0.00–1.00），再输出 ANS 行和答案：")
            }

        override suspend fun release() {
            runtime.release()
        }

        private companion object {
            val SYSTEM =
                """
                你是课堂实时答题助手，在手机上离线运行。回答必须短、准、直接。
                规则：
                1. 只回答「老师刚问」这一句，不要回答参考资料里的旧问题；
                2. 第一句直接给结论，不超过120个汉字；
                3. 可以引用参考资料里的定义、公式或结论，但绝不能编造；
                4. 资料和上下文都不够时，不要硬编；ANS 以“不确定：”开头，再给出最可能的判断；
                5. 不要输出“好的”“这个问题”等铺垫，不要 Markdown，不要解释你的思考过程；
                6. 必须先单独输出一行 `CONF:0.00`，表示你对答案的把握（0.00=完全没把握，1.00=非常确定），这一行不要写解释；
                7. 再单独输出一行 `ANS:`，后面写学生可以照着念的答案；
                8. 只要资料或上下文不足，CONF 必须低于 0.40，方便上层决定是否转云端补答。
                """.trimIndent()
        }
    }
