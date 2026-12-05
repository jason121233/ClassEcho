package io.github.ztfang.eye.domain.model

/** 一次提问判定的结果。 */
data class QaResult(
    val isQuestion: Boolean,
    val confidence: Float,
    val question: String,
    val answer: String,
    val elapsedMs: Long = 0L,
    /** 触发了哪条 L1 规则，null 表示没有命中规则（调试面板用）。 */
    val ruleHit: String? = null,
)
