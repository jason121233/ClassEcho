package io.github.ztfang.eye.domain.model

/** 答案由谁生成：云端 API / 手机本地模型 / 本地不确定后云端补答。 */
enum class QaSource {
    CLOUD,
    LOCAL,
    CLOUD_FALLBACK,
}

/** 一次提问判定的结果。 */
data class QaResult(
    val isQuestion: Boolean,
    val confidence: Float,
    val question: String,
    val answer: String,
    val elapsedMs: Long = 0L,
    /** 触发了哪条 L1 规则，null 表示没有命中规则（调试面板用）。 */
    val ruleHit: String? = null,
    /** 生成来源；旧调用保持默认云端，不影响现有逻辑。 */
    val source: QaSource = QaSource.CLOUD,
    /** 本地答题时实际引用的知识片段数（0 表示只用了课堂上下文）。 */
    val usedKnowledge: Int = 0,
    /** 本地模型自评的把握度；云端答案或旧调用为 null。 */
    val localConfidence: Float? = null,
    /** 本地答不准时的说明：未开补答 / 未配 Key / 云端失败等。 */
    val fallbackReason: String? = null,
)
