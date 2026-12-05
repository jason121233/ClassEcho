package io.github.ztfang.eye.domain.model

/** 课程总结的推理位置：本地小模型（免费、离线、较慢）或云端大模型（快、可能计费）。 */
enum class SummaryBackend {
    LOCAL,
    CLOUD,
    ;

    val displayName: String
        get() =
            when (this) {
                LOCAL -> "本地模型"
                CLOUD -> "云端模型"
            }
}
