package io.github.ztfang.eye.domain.model

/**
 * 清理总结条目里的脏内容。
 *
 * 本地 1.5B 经常不按 JSON 结构输出：把 `{"point":"...","timestamp":""}` 整段塞进
 * outline，或者把 `- `、`**point**` 这些标记一起返回。旧版本会原样显示，
 * 用户看到的就是一屏 JSON 碎片。这里统一在「解析」和「读取旧记录」两处清洗，
 * 保证界面上只出现人话。
 */
object SummarySanitizer {
    private val POINT_VALUE = Regex(""""point"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    private val TIMESTAMP_TAIL = Regex("""\s*,?\s*"timestamp"\s*:\s*"[^"]*"?""")
    // 数字编号必须带空白（"1. 内容"），否则 "1.5B 参数" 会被误删成 "5B 参数"；
    // 连字符后面紧跟数字时按负号处理，不当作列表符（"-1.5V" 不能变成 "1.5V"）。
    private val BULLET_PREFIX =
        Regex("""^(?:[-*•·–—]+\s+|[-*•·–—](?=[^\d\s])|\d+[.、)]\s+)""")
    private val LABEL_PREFIX = Regex("""^(?:point|要点|结论|大纲)\s*[:：]\s*""", RegexOption.IGNORE_CASE)
    private val POINT_LABEL = Regex("""^point\s+""", RegexOption.IGNORE_CASE)
    private val JSON_KEY_LINE =
        Regex(
            """^"?(?:title|outline|keyPoints|formulas|assignments|questionsAsked|unclear|point|timestamp)"?\s*:\s*.*""",
            RegexOption.IGNORE_CASE,
        )
    private val BOLD = Regex("""\*{2,}""")
    private val EMPTY_VALUES =
        setOf(
            "没有出现", "未出现", "没有", "无", "暂无", "未提及", "无公式", "没有公式",
            "none", "n/a", "null", "-",
        )

    /** 单条要点清洗；返回 null 表示这条是纯结构噪声，不该显示。 */
    fun cleanItem(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty()) return null

        // 1. 整个条目就是一个 JSON 对象：只取 point 字段的值
        if (text.startsWith("{") && text.contains("\"point\"")) {
            val point = POINT_VALUE.find(text)?.groupValues?.get(1)
            if (point != null) {
                text = unescape(point)
            } else {
                return null
            }
        }

        // 2. 去掉残留的 "timestamp": "" 尾巴
        text = TIMESTAMP_TAIL.replace(text, "")

        // 3. 去掉列表符号、** 加粗、JSON 引号
        text = text.trim().trim('"').trim()
        text = BULLET_PREFIX.replace(text, "").trim()
        text = LABEL_PREFIX.replace(text, "").trim()
        text = BOLD.replace(text, "").trim()
        text = POINT_LABEL.replace(text, "").trim()

        // 4. 纯括号、纯键名、时间戳这种结构残渣直接丢掉
        if (text.isEmpty()) return null
        // 旧提示词让模型“保留结论/定义/定理”，小模型会把这行说明原样抄回来，
        // 后面跟着一串逗号名词（顾客、客服、项目leader…），没有任何信息量。
        if (text.startsWith("结论/定义/定理") && text.contains("、")) return null
        if (text.startsWith("结论/定义/定理") && text.length <= 12) return null
        val lower = text.lowercase()
        if (lower in setOf("point", "timestamp", "outline", "keypoints", "{}", "[]", "null")) return null
        // 小模型没找到内容时会写“没有出现 / 未提及 / 无”来凑数，这不是要点，直接丢掉。
        if (lower in EMPTY_VALUES) return null
        if (text.length <= 2 && text.all { it in "{}[]\",: " }) return null
        // fallback 兜底时可能把 `"outline": [`、`"keyPoints": [` 这样的 JSON 键行当成正文。
        if (JSON_KEY_LINE.containsMatchIn(text)) return null
        if (text.startsWith("{") && text.endsWith("}") && text.contains("\":")) return null

        // 5. 条目内部换行会破坏列表排版，压成空格
        return text.replace(Regex("""\s*\n+\s*"""), " ").trim().ifBlank { null }
    }

    fun cleanTitle(raw: String): String {
        var text = raw.trim().trim('"').trim()
        text = BOLD.replace(text, "")
        text = text.removePrefix("标题：").removePrefix("标题:").trim()
        return text.take(60)
    }

    /** 有些旧记录里 title 本身也被包成了 JSON。 */
    fun looksLikeJson(raw: String): Boolean =
        raw.trimStart().startsWith("{") && raw.contains("\":")

    fun unescape(value: String): String =
        value
            .replace("\\\"", "\"")
            .replace("\\n", " ")
            .replace("\\t", " ")
            .replace("\\\\", "\\")

    /** 去重但保持顺序；空串和结构噪声直接过滤。 */
    fun cleanList(items: List<String>, limit: Int = 40): List<String> {
        val out = mutableListOf<String>()
        for (raw in items) {
            val item = cleanItem(raw) ?: continue
            if (normalize(item).length < 2) continue
            if (out.none { isSimilar(it, item) }) out += item
            if (out.size >= limit) break
        }
        return out
    }

    /** 归一化前缀，用来发现“他不仅通过了考试…他不仅通过了所有科目…”这类同头复读。 */
    fun prefixKey(text: String, length: Int = 6): String = normalize(text).take(length)

    /** 两条要点是否高度相似（小模型复读、大纲/结论互相抄时用）。 */
    fun isSimilar(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (x.length >= 12 && y.length >= 12 && x.take(12) == y.take(12)) return true
        if (x.length > y.length && y.length >= 12 && x.contains(y) && y.length * 5 >= x.length * 4) return true
        if (y.length > x.length && x.length >= 12 && y.contains(x) && x.length * 5 >= y.length * 4) return true
        return false
    }

    private fun normalize(text: String): String =
        text.filterNot { it.isWhitespace() || it in "，。；：、！？,.!?;:\"'“”‘’" }
}
