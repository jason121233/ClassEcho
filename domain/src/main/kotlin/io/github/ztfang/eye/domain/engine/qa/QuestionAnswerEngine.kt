package io.github.ztfang.eye.domain.engine.qa

import io.github.ztfang.eye.domain.model.QaResult

/** 提问判定 + 作答引擎。一次调用同时完成判定与作答，省一半延迟。 */
interface QuestionAnswerEngine {
    fun isReady(): Boolean

    /**
     * @param context 最近若干条 final（不含当前句），用于消解代词与保持话题
     * @param utterance 当前句
     * @param localThreshold 本地模型自评置信度低于它时改用云端补答；null 用全局设置
     */
    suspend fun analyze(
        context: List<String>,
        utterance: String,
        localThreshold: Float? = null,
    ): Result<QaResult>

    suspend fun release()
}
