package io.github.ztfang.eye.engine.qa

import io.github.ztfang.eye.domain.engine.qa.QuestionAnswerEngine
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.QaSource
import io.github.ztfang.eye.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课堂答题路由：按设置选择云端 API / 本地模型。
 *
 * 本地模式默认带「苹果智能式」回退：
 * 1. 本地模型先作答并自评 CONF；
 * 2. 低于用户阈值、明确说“不确定”、或本地加载失败时；
 * 3. 若云端 LLM 已配置且用户开启补答，则再调一次云端 API；
 * 4. 未配置 Key / 关闭补答 / 云端失败时，保留本地答案并标记原因，绝不静默丢答案。
 */
@Singleton
class AiBackendQuestionAnswerEngine
    @Inject
    constructor(
        private val settings: SettingsRepository,
        private val cloud: LlmQuestionAnswerEngine,
        private val local: LocalQuestionAnswerEngine,
    ) : QuestionAnswerEngine {
        override fun isReady(): Boolean = true

        override suspend fun analyze(
            context: List<String>,
            utterance: String,
            localThreshold: Float?,
        ): Result<QaResult> {
            val backend = settings.aiBackend.first()
            if (backend == AiBackend.CLOUD) {
                return cloud.analyze(context, utterance)
            }

            val localResult = local.analyze(context, utterance)
            val localAnswer = localResult.getOrNull()
            val threshold =
                (localThreshold ?: settings.localFallbackThreshold.first()).coerceIn(0.2f, 0.9f)
            val localConfidence = localAnswer?.localConfidence ?: localAnswer?.confidence ?: 0f
            val needsFallback = localAnswer == null || localConfidence < threshold
            if (!needsFallback) return localResult

            // 全本地档：不论把握高低都不联网，答案照给，只标注本地把握度。
            if (backend == AiBackend.LOCAL) {
                return keepLocal(localResult, "全本地模式（本地把握 ${percent(localConfidence)}%），未调用云端")
            }

            if (!settings.isLlmConfigReady.first()) {
                return keepLocal(localResult, "未配置云端 API，保留本地答案")
            }

            val cloudResult = cloud.analyze(context, utterance)
            return cloudResult.fold(
                onSuccess = { answer ->
                    if (answer.isQuestion && answer.answer.isNotBlank()) {
                        Result.success(
                            answer.copy(
                                source = QaSource.CLOUD_FALLBACK,
                                localConfidence = localAnswer?.let { localConfidence },
                                fallbackReason =
                                    if (localAnswer == null) {
                                        "本地模型不可用，已改用云端补答"
                                    } else {
                                        "本地把握 ${percent(localConfidence)}% 低于阈值 ${percent(threshold)}%，已改用云端补答"
                                    },
                            ),
                        )
                    } else {
                        keepLocal(localResult, "云端未判定为可答，保留本地答案")
                    }
                },
                onFailure = { error ->
                    keepLocal(localResult, "云端补答失败：${error.message ?: "未知错误"}")
                },
            )
        }

        private fun keepLocal(
            localResult: Result<QaResult>,
            reason: String,
        ): Result<QaResult> =
            localResult.fold(
                onSuccess = { Result.success(it.copy(fallbackReason = reason)) },
                onFailure = { Result.failure(IllegalStateException("$reason；本地模型：${it.message ?: "不可用"}", it)) },
            )

        private fun percent(value: Float): Int = (value.coerceIn(0f, 1f) * 100).toInt()

        override suspend fun release() {
            local.release()
            cloud.release()
        }
    }
