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

    /** 自动模式用的英文疑问词：去掉 “right”（英文课堂里几乎每句都带，是口头禅不是提问）。 */
    private val ENGLISH_CONTENT_QUESTION =
        Regex(
            """(?i)\b(what|why|how|which|who|whom|whose|when|where|is it|are there|does|do you|did you|can you|could you|would you|should we|any questions|explain|define|what's|how do|why does|can anyone|anyone know)\b""",
        )

    private val ENDING_PARTICLES = listOf("吗", "呢", "么")

    /** 老师课堂上的“确认听懂 / 征求意见”口头禅：本身不是需要回答的问题。 */
    private val CHECK_PHRASES =
        listOf(
            "听懂了吗", "听明白了吗", "明白了吗", "明白吗", "会了吗", "清楚吗", "对不对", "是不是",
            "好不好", "行不行", "有问题吗", "还有问题吗", "大家看", "想一想", "大家想想", "思考一下",
            "对吗", "是吗", "好吗", "可以吗", "没错吧", "记住没有", "记住了吗",
        )

    /** 真正指向“内容”的疑问词：命中其一才算一个值得花一次 LLM 调用的问题。 */
    private val CONTENT_QUESTION_WORDS =
        listOf(
            "什么", "为什么", "为何", "怎么", "怎样", "如何", "是否", "能不能", "可不可以",
            "有没有", "谁", "哪里", "哪儿", "多少", "几个", "请问", "什么叫", "是什么意思",
            "解释一下", "请解释", "定义是什么", "举个例子", "有什么区别", "谁来说", "谁来回答",
            "回答一下", "选什么", "选哪个", "等于多少", "算一下", "求", "证明",
        )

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

    /**
     * 自动答题的准入门槛（比 [classify] 严格）。
     *
     * [classify] 为了“宁可多送、不可漏掉”允许误报；但自动模式下每一次误报都是一次
     * 真实的 LLM 调用（云端按 token 计费、本地占住 CPU），环境噪声和老师口头禅
     * （“对不对”“听懂了吗”）曾经能把一节课刷出十几次“答题中”。
     *
     * 这里要求：
     * 1. 去掉问号后至少 [MIN_AUTO_ANSWER_CHARS] 个字——短句几乎都是口头禅或噪声；
     * 2. 命中内容疑问词、英文疑问词，或带问号且足够长；
     * 3. 纯口头禅短句（“大家听懂了吗”）没有其他内容疑问词时直接放行到上下文，不答题。
     */
    fun isAutoAnswerable(text: String): Boolean {
        val clean = text.trim()
        val body = clean.trimEnd('?', '？', '!', '！', '。', '.', ' ', '，', ',')
        if (body.length < MIN_AUTO_ANSWER_CHARS) return false

        val hasContentWord = CONTENT_QUESTION_WORDS.any { body.contains(it) }
        if (!hasContentWord && CHECK_PHRASES.any { body.contains(it) } && body.length <= MAX_CHECK_PHRASE_CHARS) {
            return false
        }
        val hasQuestionMark = clean.contains('?') || clean.contains('？')
        val hasEnglish = ENGLISH_CONTENT_QUESTION.containsMatchIn(body)
        return hasContentWord || hasEnglish || hasQuestionMark
    }

    private const val MIN_AUTO_ANSWER_CHARS = 8

    /** 口头禅判定只对不超过这个长度的短句生效；长句里带“什么”等内容词时仍按真问题处理。 */
    private const val MAX_CHECK_PHRASE_CHARS = 16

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
