package io.github.ztfang.eye.domain.model

/** 课程总结的结构化结果，字段与工程书 §5.6-B 的 JSON 一一对应。 */
data class LectureSummary(
    val title: String = "",
    val outline: List<String> = emptyList(),
    val keyPoints: List<KeyPoint> = emptyList(),
    val formulas: List<String> = emptyList(),
    val assignments: List<String> = emptyList(),
    val questionsAsked: List<String> = emptyList(),
    val unclear: List<String> = emptyList(),
) {
    fun isEmpty(): Boolean =
        title.isBlank() && outline.isEmpty() && keyPoints.isEmpty() &&
            formulas.isEmpty() && assignments.isEmpty() && questionsAsked.isEmpty() && unclear.isEmpty()
}

data class KeyPoint(
    val point: String,
    val timestamp: String = "",
)
