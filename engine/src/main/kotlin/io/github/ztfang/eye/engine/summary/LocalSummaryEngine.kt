package io.github.ztfang.eye.engine.summary

import io.github.ztfang.eye.domain.engine.summary.SummaryEngine
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.engine.qa.LocalLlmRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 用手机上的 Qwen GGUF 做课程总结。
 *
 * 和本地答题共用 [LocalLlmRuntime]，但这里是课后批处理：
 * - 不追求首字延迟，允许先加载 1.1GB 模型；
 * - 沿用 [io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase] 的分块，
 *   每个分块单独生成，避免一次塞入整节课导致上下文溢出；
 * - 输出仍是 JSON 提示，但小模型偶尔不听话时由 UseCase 的纯文本降级兜底。
 */
@Singleton
class LocalSummaryEngine
    @Inject
    constructor(
        private val settings: SettingsRepository,
        private val localAiRepository: LocalAiRepository,
        private val runtime: LocalLlmRuntime,
    ) : SummaryEngine {
        override val isLocal: Boolean = true

        override fun isReady(): Boolean = runtime.isSupported

        override suspend fun complete(
            systemPrompt: String,
            userContent: String,
        ): Result<String> =
            try {
                if (!runtime.isSupported) {
                    error("当前设备不支持本地模型（需要 Android 9+ 且 arm64）")
                }
                val (modelId, modelPath) = resolveModel()
                val text =
                    runtime
                        .generate(
                            modelId = modelId,
                            modelPath = modelPath,
                            systemPrompt = systemPrompt,
                            userPrompt = userContent,
                            // 本地只有 3072 context：分块 1400 字、Reduce 一次合并 2 个
                            // partial，配 800 token 输出，输入+输出仍留有余量。
                            maxTokens = LOCAL_MAX_TOKENS,
                            // 总结比答题更怕“复读”：温度压低、重复惩罚抬高，
                            // 1.5B 在 0.35/1.08 下会连续输出“他不仅通过了考试，还……”。
                            temperature = 0.2f,
                            repeatPenalty = 1.18f,
                        ).getOrThrow()
                        .trim()
                if (text.isBlank()) {
                    Result.failure(IllegalStateException("本地模型没有生成总结内容"))
                } else {
                    Result.success(text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

        /**
         * 用户可能选了 3B 但没下载。总结是课后任务，不应因此直接失败：
         * 按“当前选择 → 默认 1.5B → 轻量 0.5B”找第一个可用模型。
         */
        private suspend fun resolveModel(): Pair<String, String> {
            val preferred = LocalLlmModel.fromId(settings.localLlmModelId.first())
            val candidates =
                listOf(preferred, LocalLlmModel.DEFAULT, LocalLlmModel.QWEN_0_5B)
                    .distinctBy { it.id }
            candidates.forEach { model ->
                localAiRepository.llmModelPath(model.id)?.let { path ->
                    if (java.io.File(path).isFile) return model.id to path
                }
                if (model.bundled) {
                    val path = localAiRepository.ensureBundledModel(model).getOrNull()
                    if (path != null && java.io.File(path).isFile) return model.id to path
                }
            }
            error("本地模型未下载，请到「设置 → 本地模型」下载，或改用云端总结")
        }

        private companion object {
            const val LOCAL_MAX_TOKENS = 800
        }
    }
