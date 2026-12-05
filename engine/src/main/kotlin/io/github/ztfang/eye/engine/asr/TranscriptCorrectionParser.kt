package io.github.ztfang.eye.engine.asr

import kotlin.math.max
import kotlin.math.min

/**
 * 本地 LLM 字幕校对的输出解析与安全护栏。
 *
 * 小模型很容易“顺手”把一句话扩写成解释，甚至直接回答课堂问题。这里刻意做成
 * 宁可少改、不可改错：解析只认 FIX/修正 行；[safeCorrection] 再用长度、编辑距离、
 * 解释性措辞三道闸门挡住扩写。任何一道不通过都返回 null，调用方保留原始 ASR 文本。
 */
object TranscriptCorrectionParser {
    private val MARKERS = listOf("FIX:", "FIX：", "修正：", "校正：", "校对：", "修正后：")
    private val EXPLANATION_MARKERS =
        listOf("原文", "修正后", "这句话", "意思是", "答案是", "解释", "因此建议", "改为")

    /** 从模型输出中取回整句；没有明确标记或明显是解释时返回 null。 */
    fun parse(raw: String): String? {
        val text =
            raw
                .trim()
                .removePrefix("```text")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        if (text.isBlank()) return null

        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val marked =
            lines.firstNotNullOfOrNull { line ->
                val marker = MARKERS.firstOrNull { line.startsWith(it, ignoreCase = true) }
                if (marker == null) null else line.substring(marker.length).trim()
            }
        val body = (marked ?: lines.singleOrNull())?.trim().orEmpty()
        if (body.isBlank()) return null

        var cleaned =
            body
                .removePrefix("-")
                .removePrefix("•")
                .trim()
                .removeSurrounding("`")
                .removeSurrounding("**")
                .trim()
        cleaned = cleaned.removeSurrounding("\"").removeSurrounding("“", "”").trim()
        // 模型偶尔输出 "FIX: 原文：..."，把标签一起剥掉
        cleaned = cleaned.removePrefix("原文：").removePrefix("原文:").trim()
        if (cleaned.isBlank()) return null
        if (cleaned.contains('\n')) return null
        if (EXPLANATION_MARKERS.any { cleaned.contains(it) } && cleaned.length > 8) return null
        return cleaned
    }

    /**
     * 只接受“同一句话的小修小补”。
     *
     * @return 可安全替换的文本；不安全则 null（调用方必须保留原句）。
     */
    fun safeCorrection(
        original: String,
        candidate: String?,
    ): String? {
        val source = original.trim()
        val fixed = candidate?.trim().orEmpty()
        if (source.isBlank() || fixed.isBlank()) return null
        if (source == fixed) return source
        if (fixed.contains('\n') || fixed.length > source.length + deltaLimit(source)) return null
        if (source.length > fixed.length + deltaLimit(source)) return null

        val a = normalize(source)
        val b = normalize(fixed)
        if (a.length < 2 || b.length < 2) return null
        if (similarity(a, b) < MIN_SIMILARITY) return null

        // 不允许校对器新增“答案是/因为所以”这类答题内容。
        if (fixed.contains("答案是") && !source.contains("答案是")) return null
        if (fixed.contains("这句话") && !source.contains("这句话")) return null
        if (fixed.contains("意思是") && !source.contains("意思是")) return null
        return fixed
    }

    private fun deltaLimit(text: String): Int = min(MAX_DELTA, max(MIN_DELTA, text.length / 5))

    private fun normalize(text: String): String =
        text.filter { it.isLetterOrDigit() }.lowercase()

    /** 1 - 归一化编辑距离 / 较长长度。 */
    private fun similarity(
        a: String,
        b: String,
    ): Float {
        val distance = editDistance(a, b)
        return 1f - distance.toFloat() / max(a.length, b.length).toFloat()
    }

    private fun editDistance(
        a: String,
        b: String,
    ): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private const val MIN_SIMILARITY = 0.58f
    private const val MIN_DELTA = 4
    private const val MAX_DELTA = 12
}
