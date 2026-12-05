package io.github.ztfang.eye.engine.qa

import kotlin.math.min

/**
 * 本地小模型的输出解析与“能否回答”自评校准。
 *
 * 单独抽出来是为了能在 JVM 上做契约测试：没有真机时，至少保证
 * `CONF:` / `ANS:` 的解析、阈值判断和“不确定”降分不会被改坏。
 */
internal object LocalAnswerParser {
    private val confidencePatterns =
        listOf(
            Regex("(?i)\\bCONF(?:IDENCE)?\\s*[:：]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*%?"),
            Regex("置信度\\s*[:：]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*%?"),
        )

    private val answerPattern = Regex("(?is)\\bANS(?:WER)?\\s*[:：]")
    private val confidenceLinePattern = Regex("(?i)^(CONF(?:IDENCE)?|置信度)\\s*[:：].*$")
    private val leadingConfidencePattern =
        Regex("(?is)^\\s*(?:CONF(?:IDENCE)?|置信度)\\s*[:：]\\s*[0-9]+(?:\\.[0-9]+)?\\s*%?\\s*")

    private val uncertainMarkers =
        listOf(
            "不确定",
            "不知道",
            "无法确定",
            "无法回答",
            "不能确定",
            "不太清楚",
            "资料不足",
            "没有足够",
            "缺乏足够",
        )

    fun parseConfidence(raw: String): Float? {
        for (pattern in confidencePatterns) {
            val match = pattern.find(raw) ?: continue
            val value = match.groupValues.getOrNull(1)?.toFloatOrNull() ?: continue
            return (if (value > 1f) value / 100f else value).coerceIn(0f, 1f)
        }
        return null
    }

    fun cleanAnswer(raw: String): String {
        var text = raw.trim()
        text = text.replace("<|im_end|>", "").replace("<|im_start|>", "").trim()
        text = text.removePrefix("```").removeSuffix("```").trim()
        // 优先截取 ANS: 后面的正文；兼容 CONF 与 ANS 写在同一行。
        answerPattern.find(text)?.let { text = text.substring(it.range.last + 1).trim() }
        text =
            text.lines()
                .filterNot { it.trim().matches(confidenceLinePattern) }
                .joinToString("\n")
                .trim()
        text = text.replaceFirst(leadingConfidencePattern, "").trim()
        val cut =
            listOf("直接回答：", "直接回答:", "答案：", "答案:", "答：", "答:", "回答：", "回答:")
                .firstOrNull { text.startsWith(it) }
        if (cut != null) text = text.removePrefix(cut).trim()
        text = text.removeSurrounding("\"").removeSurrounding("“", "”").trim()
        // 小模型偶尔会续写“问题：…”，只保留第一段答案。
        val stop =
            listOf("\n问题：", "\n问题:", "\n解析：", "\n解析:")
                .map { text.indexOf(it) }
                .filter { it > 0 }
        if (stop.isNotEmpty()) text = text.substring(0, stop.min())
        return text.take(240)
    }

    /**
     * 自评 + 规则纠偏。
     *
     * 小模型经常“嘴上很自信”，所以只要答案出现“不确定/不知道/资料不足”，
     * 无论它写多少分都压到 0.30 以下；答案过短、复述问题也降分。
     */
    fun calibrateConfidence(
        modelConfidence: Float?,
        answer: String,
        utterance: String,
        snippetCount: Int,
    ): Float {
        var score = modelConfidence ?: 0.62f
        if (snippetCount == 0) {
            score -= 0.04f
        } else {
            score += 0.03f
        }
        val compact = answer.replace(Regex("\\s+"), "")
        if (uncertainMarkers.any { compact.contains(it) }) {
            score = min(score, 0.30f)
        }
        if (answer.length < 8) {
            score = min(score, 0.35f)
        }
        val question = utterance.replace(Regex("\\s+"), "")
        if (question.length >= 8 &&
            compact.length <= question.length + 3 &&
            compact.contains(question.take(8))
        ) {
            score -= 0.12f
        }
        if (compact.startsWith("这是一个") && compact.length < 30) {
            score = min(score, 0.40f)
        }
        return score.coerceIn(0.05f, 0.98f)
    }
}
