package io.github.ztfang.eye.engine.asr

import io.github.ztfang.eye.domain.engine.qa.LectureKnowledgeBase
import io.github.ztfang.eye.domain.model.KnowledgeSnippet
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.engine.qa.LocalLlmRuntime
import io.github.ztfang.eye.engine.qa.LocalLlmRuntimeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用本地 Qwen 对 ASR 成句做上下文纠错。
 *
 * 设计取舍：
 * - **只处理成句**，不处理每个 partial：0.5B/1.5B 在手机上逐 partial 推理会抢 ASR 的 CPU，
 *   字幕会抖动，延迟也追不上说话速度；
 * - **只做保守校对**：同音字、专业术语、明显漏字/多字和标点，禁止扩写/总结/答题；
 * - 输出再过 [TranscriptCorrectionParser.safeCorrection] 的长度与相似度护栏，
 *   不通过就保留原始 ASR 文本；
 * - 失败、超时、模型未加载都静默降级，不影响字幕主链路。
 */
@Singleton
class LocalAsrCorrector
    @Inject
    constructor(
        private val settings: SettingsRepository,
        private val localAiRepository: LocalAiRepository,
        private val knowledgeBase: LectureKnowledgeBase,
        private val runtime: LocalLlmRuntime,
    ) {
        /** 本地模型是否已经加载；未加载时不做 lazy load，避免拖慢课堂热路径。 */
        fun isReady(): Boolean = runtime.state.value is LocalLlmRuntimeState.Ready

        suspend fun correct(
            text: String,
            context: List<String>,
        ): Result<String> =
            withContext(Dispatchers.Default) {
                if (!settings.localAsrCorrectionEnabled.first()) {
                    return@withContext Result.success(text)
                }
                if (!runtime.isSupported) {
                    return@withContext Result.failure(
                        UnsupportedOperationException("当前设备不支持本地模型（需要 Android 9+ 且 arm64）"),
                    )
                }
                // 不在这里触发模型加载：课堂字幕是热路径，首次加载 1.1GB 模型会拖慢
                // 第一句的 final/答题。要求设置页先「测试」或本地答题已加载模型。
                val modelId = settings.localLlmModelId.first()
                val readyState = runtime.state.value
                if (readyState !is LocalLlmRuntimeState.Ready || readyState.modelId != modelId) {
                    return@withContext Result.failure(
                        IllegalStateException("本地模型尚未加载，跳过字幕纠错"),
                    )
                }
                try {
                    val modelPath =
                        localAiRepository.llmModelPath(modelId)
                            ?: return@withContext Result.failure(
                                IllegalStateException("本地模型文件不存在，跳过字幕纠错"),
                            )

                    val snippets = knowledgeBase.retrieve(text, limit = 3)
                    val raw =
                        runtime
                            .generate(
                                modelId = modelId,
                                modelPath = modelPath,
                                systemPrompt = SYSTEM_PROMPT,
                                userPrompt = buildUserPrompt(text, context, snippets),
                                maxTokens = 120,
                            ).getOrElse { return@withContext Result.failure(it) }

                    val fixed = TranscriptCorrectionParser.safeCorrection(text, TranscriptCorrectionParser.parse(raw))
                    Result.success(fixed ?: text)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

        private fun buildUserPrompt(
            text: String,
            context: List<String>,
            snippets: List<KnowledgeSnippet>,
        ): String =
            buildString {
                appendLine("【最近课堂上下文】")
                if (context.isEmpty()) {
                    appendLine("（无）")
                } else {
                    context.takeLast(4).forEach { appendLine("- ${it.take(100)}") }
                }
                appendLine()
                appendLine("【可能相关的术语】")
                if (snippets.isEmpty()) {
                    appendLine("（无）")
                } else {
                    snippets.forEach { appendLine("- ${it.title}：${it.content.take(120)}") }
                }
                appendLine()
                appendLine("【待校对原文】")
                appendLine(text.trim())
                appendLine()
                append("只输出一行 FIX: 后接校对后的整句；无需修改就原样输出。")
            }

        private companion object {
            val SYSTEM_PROMPT =
                """
                你是课堂实时字幕的 ASR 校对器，不是答题助手。
                只允许修正：同音字、近音字、专业术语、明显的漏字/多字、标点和断句。
                禁止：扩写、缩写、总结、换一种说法、解释、回答原文中的问题、添加原文没有的信息。
                如果原文已经通顺，或你不能确定怎么改，必须原样返回。
                只输出一行，格式必须是：
                FIX: 校对后的完整句子
                """.trimIndent()
        }
    }
