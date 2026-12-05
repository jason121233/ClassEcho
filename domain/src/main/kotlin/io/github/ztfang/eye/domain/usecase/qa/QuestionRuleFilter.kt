package io.github.ztfang.eye.domain.usecase.qa

/**
 * L1 规则判定：零成本、高召回、允许误报。
 *
 * 设计原则：宁可多送几条给 LLM，也不要把真问题漏在本地。
 * LLM 会在同一次调用里同时完成「是不是问题」和「给答案」两件事，
 * 所以这里只负责把明显的陈述句挡掉。
 */
object QuestionRuleFilter {
    data class RuleResult(val isQuestion: Boolean, val hit: String?)

    private val QUESTION_WORDS =
        listOf(
            "吗", "呢", "什么", "为什么", "怎么", "怎样", "如何", "是否", "是不是",
            "能不能", "可不可以", "对不对", "有没有", "谁", "哪里", "哪儿", "多少",
            "几个", "请问", "大家想想", "思考一下", "有什么区别",
            "定义是什么", "举个例子", "听懂了吗", "听明白了吗", "有问题吗", "还有问题吗",
            "什么叫", "是什么意思", "解释一下", "请解释", "谁来说", "谁来回答",
            "回答一下", "选什么", "选哪个", "等于多少", "会了吗", "明白吗", "清楚吗",
            "行不行", "好不好", "对不对呢", "大家看", "想一想",
        )

    private val ENGLISH_QUESTION =
        Regex(
            """(?i)\b(what|why|how|which|who|whom|whose|when|where|is it|are there|does|do you|did you|can you|could you|would you|should we|right|any questions|explain|define|what's|how do|why does|can anyone|anyone know)\b""",
        )

    private val ENDING_PARTICLES = listOf("吗", "呢", "么")

    fun classify(text: String): RuleResult {
        val clean = text.trim()
        if (clean.length < 6) return RuleResult(false, null)

        if (clean.contains('?') || clean.contains('？')) return RuleResult(true, "问号")

        QUESTION_WORDS.firstOrNull { clean.contains(it) }?.let {
            return RuleResult(true, "词表:$it")
        }

        if (ENDING_PARTICLES.any { clean.endsWith(it) }) return RuleResult(true, "句尾语气词")

        if (ENGLISH_QUESTION.containsMatchIn(clean)) return RuleResult(true, "英文疑问词")

        return RuleResult(false, null)
    }

    /** 用于去重：去掉标点、空白、语气词后比较字符二元组相似度。 */
    fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("""[\s，。！？、；：""''（）()《》\[\]{}]"""), "")
            .removeSuffix("吗")
            .removeSuffix("呢")

    fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 2 || b.length < 2) return false
        val setA = bigrams(a)
        val setB = bigrams(b)
        val inter = setA.intersect(setB).size
        val union = setA.union(setB).size
        return union > 0 && inter.toFloat() / union >= 0.65f
    }

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        return (0 until s.length - 1).map { s.substring(it, it + 2) }.toSet()
    }
}
