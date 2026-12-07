package io.github.ztfang.eye.domain.usecase.summary

import io.github.ztfang.eye.domain.engine.summary.SummaryEngine
import io.github.ztfang.eye.domain.model.KeyPoint
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SummarySanitizer
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课程总结：Map-Reduce。
 *
 * 1. 把全文按 3000 字切块（本地 Qwen 用 1400 字，见 [LOCAL_CHUNK_SIZE]）；
 * 2. 每块单独抽取结构化要点（JSON）；
 * 3. 再让模型把多块要点合并成一份完整 JSON；
 * 4. 解析失败时降级为纯文本大纲，绝不把异常糊到用户脸上。
 *
 * 不做 token 级精确计数：中文 1 字≈1 token，3000 字留足云端余量。
 */
@Singleton
class SummarizeLectureUseCase
    @Inject
    constructor(
        private val engine: SummaryEngine,
    ) {
        fun isReady(): Boolean = engine.isReady()

        fun isReady(selected: SummaryEngine): Boolean = selected.isReady()

        /** 云端总结引擎是否可用；实时总结在没有本地模型时靠它。 */
        fun isCloudReady(): Boolean = engine.isReady()

        /**
         * 直接做一次补全，不做 Map-Reduce。
         *
         * 实时总结每次只处理「上次之后的一小段」，走完整 Map-Reduce 既慢又没必要。
         */
        suspend fun complete(
            systemPrompt: String,
            userContent: String,
        ): Result<String> = engine.complete(systemPrompt, userContent)

        suspend fun summarize(
            transcript: String,
            onProgress: (Float) -> Unit = {},
        ): Result<LectureSummary> = summarize(engine, transcript, onProgress = onProgress)

        /**
         * 用指定引擎生成总结。
         *
         * 云端与本地共用同一套 Map-Reduce、分块和 JSON 解析；本地引擎只是把
         * [SummaryEngine.complete] 换成手机上的 GGUF 推理，因此不需要复制两份总结逻辑。
         */
        suspend fun summarize(
            selected: SummaryEngine,
            transcript: String,
            chunkSize: Int = CHUNK_SIZE,
            reduceBatchSize: Int = Int.MAX_VALUE,
            onProgress: (Float) -> Unit = {},
        ): Result<LectureSummary> {
            val text = transcript.trim()
            if (text.length < MIN_CHARS) {
                return Result.failure(IllegalArgumentException("转写内容太短，至少需要 $MIN_CHARS 字才能总结"))
            }
            if (!selected.isReady()) {
                // 不再写死“尚未配置大模型”：本地引擎不可用时这句话会把用户引到 API 设置页，
                // 而他真正需要做的是下载本地模型。
                return Result.failure(IllegalStateException("总结引擎不可用，请检查大模型配置或本地模型"))
            }

            val chunks = splitChunks(text, chunkSize)
            // 短课（一节课只有几百字）不值得走两遍模型：先抽 JSON、再合并，
            // 小模型第二遍特别容易把“他报名了/他通过了考试”越写越离谱。
            // 直接一次生成结构化总结，既快又少一次幻觉机会。
            if (chunks.size == 1) {
                onProgress(0.15f)
                val direct =
                    selected.complete(SUMMARY_SYSTEM, buildDirectPrompt(text))
                        .getOrElse { return Result.failure(it) }
                onProgress(0.95f)
                val summary = finalizeSummary(direct, text, selected)
                onProgress(1f)
                return Result.success(summary)
            }
            val partials = mutableListOf<String>()
            chunks.forEachIndexed { index, chunk ->
                onProgress(0.05f + 0.55f * index / chunks.size)
                val partial =
                    selected.complete(MAP_SYSTEM, buildMapPrompt(chunk, index, chunks.size))
                        .getOrElse { return Result.failure(it) }
                partials += partial.takeIf { it.isNotBlank() } ?: "{}"
            }

            onProgress(0.65f)
            val reduced =
                reducePartials(selected, partials, reduceBatchSize) { fraction ->
                    onProgress(0.65f + 0.3f * fraction)
                }.getOrElse { return Result.failure(it) }

            onProgress(0.95f)
            val summary = finalizeSummary(reduced, text, selected)
            onProgress(1f)
            return Result.success(summary)
        }

        /**
         * 有界 Reduce。
         *
         * 云端上下文大，默认一次合并全部分块；本地 1.5B 只有 3072 token，
         * 长课的 partials 直接拼起来会溢出，所以按 [batchSize] 分批合并，
         * 直到只剩一批再输出最终 JSON。
         */
        private suspend fun reducePartials(
            engine: SummaryEngine,
            partials: List<String>,
            batchSize: Int,
            onProgress: (Float) -> Unit,
        ): Result<String> {
            if (partials.isEmpty()) return Result.success("{}")
            val safeBatchSize = batchSize.coerceAtLeast(2)
            var current = partials
            // 进度必须是全局单调递增的：旧实现每轮都从 0 重新报，长课分多轮 Reduce 时
            // 进度条会一次次往回跳（用户以为卡住了又重新开始）。
            // 先按“每轮合并后条数”算出总批次数，再累加已完成数。
            var totalBatches = 0
            run {
                var size = current.size
                while (size > safeBatchSize) {
                    totalBatches += (size + safeBatchSize - 1) / safeBatchSize
                    size = (size + safeBatchSize - 1) / safeBatchSize
                }
            }
            var doneBatches = 0
            while (current.size > safeBatchSize) {
                val batches = current.chunked(safeBatchSize)
                val next = mutableListOf<String>()
                batches.forEach { batch ->
                    val merged =
                        engine.complete(REDUCE_SYSTEM, buildReducePrompt(batch))
                            .getOrElse { return Result.failure(it) }
                    next += merged.takeIf { it.isNotBlank() } ?: "{}"
                    doneBatches++
                    onProgress((doneBatches.toFloat() / totalBatches.coerceAtLeast(1)).coerceIn(0f, 0.95f))
                }
                current = next
            }
            return engine.complete(REDUCE_SYSTEM, buildReducePrompt(current))
        }

        private fun splitChunks(
            text: String,
            chunkSize: Int,
        ): List<String> {
            if (text.length <= chunkSize) return listOf(text)
            val chunks = mutableListOf<String>()
            var start = 0
            while (start < text.length) {
                var end = (start + chunkSize).coerceAtMost(text.length)
                if (end < text.length) {
                    val window = text.substring(start, end)
                    val cut = maxOf(window.lastIndexOf('\n'), window.lastIndexOf('。'), window.lastIndexOf('！'), window.lastIndexOf('？'))
                    if (cut > chunkSize / 2) end = start + cut + 1
                }
                chunks += text.substring(start, end)
                start = end
            }
            return chunks
        }

        private fun buildDirectPrompt(transcript: String): String =
            """
            下面是一节课的完整转写稿。请只根据原文做一份课程总结，不要补充、不要推测。
            只输出 JSON，不要 Markdown 代码块，不要解释。所有数组里只能放字符串：
            {
              "title": "课程标题，不超过 20 字",
              "outline": ["按讲课顺序概括 3-6 条"],
              "keyPoints": ["结论、定义、定理、数字，3-8 条，每条不超过 80 字"],
              "formulas": ["原文出现的公式"],
              "assignments": ["作业、考试范围、deadline"],
              "questionsAsked": ["老师提出的问题"],
              "unclear": ["转写明显有错、无法确认的内容"]
            }
            没有内容的字段给空数组 []，不要编造。

            转写稿：
            $transcript
            """.trimIndent()

        private fun buildMapPrompt(
            chunk: String,
            index: Int,
            total: Int,
        ): String =
            """
            这是课堂转写稿的第 ${index + 1}/$total 段。请只提取本段出现的信息，不要补充、不要推测。
            只输出 JSON，不要 Markdown 代码块，不要解释。所有数组里只能放字符串，禁止放对象：
            {
              "outline": ["本段按顺序讲了什么，1-5 条"],
              "keyPoints": ["结论、定义、定理，保留数字、公式、专有名词"],
              "formulas": ["本段出现的公式"],
              "assignments": ["作业、考试范围、deadline"],
              "questionsAsked": ["老师提出的问题"],
              "unclear": ["转写明显有错、无法确认的内容"]
            }

            转写稿：
            $chunk
            """.trimIndent()

        private fun buildReducePrompt(partials: List<String>): String =
            """
            下面是一门课多个片段的抽取结果（JSON 数组）。请合并成一份完整课程总结。
            要求：
            1. 去重、按讲课顺序排列；
            2. 保留所有公式、数字、作业、老师提问；
            3. 合并后 outline 5-10 条，keyPoints 6-12 条，每条不超过 80 字；
            4. 只输出 JSON，不要 Markdown 代码块，不要解释。所有数组里只能放字符串：
            {
              "title": "课程标题，不超过 20 字",
              "outline": ["..."],
              "keyPoints": ["..."],
              "formulas": ["..."],
              "assignments": ["..."],
              "questionsAsked": ["..."],
              "unclear": ["..."]
            }

            片段结果：
            ${partials.joinToString("\n---\n")}
            """.trimIndent()

        /**
         * 解析模型返回的总结。
         *
         * 先按完整 JSON 解析；本地小模型经常把 JSON 截断或输出成半结构化文本，
         * 因此再用「按字段抓数组」的方式抢救；两者都失败时走纯文本大纲。
         * 所有条目都经过 [SummarySanitizer]，绝不把 `{"point":...}` 原样显示。
         */
        private fun parseSummary(raw: String): LectureSummary? {
            val text = stripCodeFence(raw)
            parseStrictJson(text)?.let { if (!it.isEmpty()) return it }
            salvageSummary(text)?.let { if (!it.isEmpty()) return it }
            return null
        }

        private fun parseStrictJson(raw: String): LectureSummary? {
            val jsonText = extractJson(raw) ?: return null
            return try {
                val obj = JSONObject(jsonText)
                LectureSummary(
                    title = SummarySanitizer.cleanTitle(obj.optString("title", "")),
                    outline = obj.optJSONArray("outline").toStringList(),
                    keyPoints =
                        obj.optJSONArray("keyPoints")?.let { arr ->
                            (0 until arr.length()).mapNotNull { i ->
                                when (val item = arr.opt(i)) {
                                    is JSONObject ->
                                        KeyPoint(
                                            point = SummarySanitizer.cleanItem(item.optString("point", "")).orEmpty(),
                                            timestamp = item.optString("timestamp", "").trim(),
                                        ).takeIf { it.point.isNotBlank() }
                                    is String ->
                                        SummarySanitizer.cleanItem(item)?.let { KeyPoint(it) }
                                    else -> null
                                }
                            }
                        } ?: emptyList(),
                    formulas = obj.optJSONArray("formulas").toStringList(),
                    assignments = obj.optJSONArray("assignments").toStringList(),
                    questionsAsked = obj.optJSONArray("questionsAsked").toStringList(),
                    unclear = obj.optJSONArray("unclear").toStringList(),
                )
            } catch (_: Exception) {
                null
            }
        }

        /**
         * 截断/半结构化 JSON 的抢救式解析。
         *
         * 只按字段名抓取数组内容，能抓到多少算多少；title 单独抓。
         */
        private fun salvageSummary(raw: String): LectureSummary? {
            val title = TITLE_FIELD.find(raw)?.groupValues?.get(1)?.let(SummarySanitizer::unescape)
            val outline = stringsOfField(raw, "outline")
            val keyPoints =
                pointObjects(raw).ifEmpty {
                    stringsOfField(raw, "keyPoints").filterNot { it.equals("timestamp", true) }
                }
            val formulas = stringsOfField(raw, "formulas")
            val assignments = stringsOfField(raw, "assignments")
            val questions = stringsOfField(raw, "questionsAsked")
            val unclear = stringsOfField(raw, "unclear")
            if (title == null && outline.isEmpty() && keyPoints.isEmpty() && formulas.isEmpty() &&
                assignments.isEmpty() && questions.isEmpty() && unclear.isEmpty()
            ) {
                return null
            }
            return LectureSummary(
                title = SummarySanitizer.cleanTitle(title.orEmpty()),
                outline = SummarySanitizer.cleanList(outline),
                keyPoints = SummarySanitizer.cleanList(keyPoints).map { KeyPoint(it) },
                formulas = SummarySanitizer.cleanList(formulas),
                assignments = SummarySanitizer.cleanList(assignments),
                questionsAsked = SummarySanitizer.cleanList(questions),
                unclear = SummarySanitizer.cleanList(unclear),
            )
        }

        /**
         * 最终质检。
         *
         * 手机上的小模型（尤其是内置 0.5B）在几百字的短课上会连续输出
         * “他不仅通过了考试，还通过了所有科目……”这种同头复读。格式再干净，
         * 内容也是错的；这时不再硬着头皮用模型结果，而是退回原文摘录，
         * 保证每条都能在实时稿里找到出处。
         */
        private fun finalizeSummary(
            raw: String,
            transcript: String,
            selected: SummaryEngine,
        ): LectureSummary {
            val parsed = parseSummary(raw) ?: fallbackSummary(raw)
            // 本地小模型还有另一种失败：JSON 能解析、也没复读，但整份总结没有大纲，
            // 只剩两三条“关键结论”和一句“公式：没有出现”。这同样是错乱，不能直接上屏。
            if (selected.isLocal && (parsed.looksDegenerate() || parsed.looksUnusable())) {
                return extractiveSummary(transcript)
            }
            return parsed.withoutCrossDuplicates()
        }

        /** 结构残缺：没有大纲，或全篇凑不出两条像样的要点。 */
        private fun LectureSummary.looksUnusable(): Boolean {
            val items = outline + keyPoints.map { it.point } + formulas + assignments + questionsAsked
            if (items.isEmpty()) return true
            if (outline.isEmpty()) return true
            if (outline.size < 2) return true
            return items.size < 2
        }

        /** 同一前缀出现 3 条以上，基本就是小模型在换着尾巴复读。 */
        private fun LectureSummary.looksDegenerate(): Boolean {
            val items = outline + keyPoints.map { it.point }
            if (items.size < 4) return false
            val groups =
                items.groupBy { SummarySanitizer.prefixKey(it) }
                    .filterKeys { it.length >= 4 }
            if (groups.values.any { it.size >= 3 }) return true
            return items.count { it.length > 120 } >= 2
        }

        /** 不生成、只摘录：按原文顺序均匀取几条，短课也不会被小模型带偏。 */
        private fun extractiveSummary(transcript: String): LectureSummary {
            val sentences =
                SummarySanitizer.cleanList(
                    transcript
                        .split(Regex("[。！？!?；;\\n]+"))
                        .map { it.trim().trim('，', ',') }
                        .filter { it.isNotBlank() }
                        .map { if (it.length > 90) it.take(90) + "…" else it },
                    limit = 30,
                )
            if (sentences.isEmpty()) {
                return LectureSummary(
                    title = "课程要点",
                    outline = listOf(transcript.trim().take(120)),
                    unclear = listOf("本地模型输出重复，原文也过短，未能整理成条目。"),
                )
            }
            val max = 6
            val step = ((sentences.size + max - 1) / max).coerceAtLeast(1)
            val picked = buildList {
                var i = 0
                while (i < sentences.size && size < max) {
                    add(sentences[i])
                    i += step
                }
            }
            return LectureSummary(
                title = "课程要点（原文摘录）",
                outline = picked,
                unclear =
                    listOf(
                        "本地模型这次没整理好，下面是原文摘录。可切换到云端重新生成。",
                    ),
            )
        }

        /** 大纲里已经有的句子不要在「关键结论」里再抄一遍。 */
        private fun LectureSummary.withoutCrossDuplicates(): LectureSummary {
            if (outline.isEmpty() || keyPoints.isEmpty()) return this
            val filtered =
                keyPoints.filterNot { kp ->
                    outline.any { SummarySanitizer.isSimilar(it, kp.point) }
                }
            return if (filtered.size == keyPoints.size) this else copy(keyPoints = filtered)
        }

        /** JSON 彻底解析失败时的兜底：把模型输出按行抽成可读要点，丢掉所有结构噪声。 */
        private fun fallbackSummary(raw: String): LectureSummary {
            val items =
                SummarySanitizer.cleanList(
                    stripCodeFence(raw)
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() },
                    limit = 30,
                )
            return LectureSummary(
                title = "课程总结",
                outline = if (items.isEmpty()) listOf("本节内容较短，暂未提炼出可用要点。") else items,
            )
        }

        private fun stripCodeFence(raw: String): String {
            var text = raw.trim()
            if (text.startsWith("```")) {
                text = text.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
                val end = text.lastIndexOf("```")
                if (end >= 0) text = text.substring(0, end)
            }
            return text.trim()
        }

        /**
         * 取第一个「配平的」大括号对象。
         *
         * 旧实现直接 lastIndexOf('}')，模型输出两个对象或后面跟解释时会把两段拼在一起，
         * JSONObject 必然抛异常，最后整份总结退化成原始文本。
         */
        private fun extractJson(raw: String): String? {
            val start = raw.indexOf('{')
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until raw.length) {
                val c = raw[i]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) return raw.substring(start, i + 1)
                        }
                    }
                }
            }
            return null
        }

        private fun stringsOfField(raw: String, field: String): List<String> {
            val arrayBody = arrayBodyOf(raw, field) ?: return emptyList()
            return STRING_VALUE.findAll(arrayBody)
                .map { SummarySanitizer.unescape(it.groupValues[1]) }
                .toList()
        }

        private fun pointObjects(raw: String): List<String> {
            val body = arrayBodyOf(raw, "keyPoints") ?: return emptyList()
            return POINT_IN_ARRAY.findAll(body)
                .map { SummarySanitizer.unescape(it.groupValues[1]) }
                .toList()
        }

        private fun arrayBodyOf(raw: String, field: String): String? {
            val keyIndex = raw.indexOf("\"$field\"")
            if (keyIndex < 0) return null
            val start = raw.indexOf('[', keyIndex)
            if (start < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            for (i in start until raw.length) {
                val c = raw[i]
                if (inString) {
                    when {
                        escaped -> escaped = false
                        c == '\\' -> escaped = true
                        c == '"' -> inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '[' -> depth++
                        ']' -> {
                            depth--
                            if (depth == 0) return raw.substring(start + 1, i)
                        }
                    }
                }
            }
            // 输出被截断：从头一直取到结尾，尽量抢救已有条目
            return raw.substring(start + 1)
        }

        private fun JSONArray?.toStringList(): List<String> =
            this?.let { arr ->
                SummarySanitizer.cleanList(
                    (0 until arr.length()).mapNotNull { i ->
                        when (val item = arr.opt(i)) {
                            is String -> SummarySanitizer.unescape(item)
                            is JSONObject -> item.optString("point", "")
                            else -> null
                        }
                    },
                )
            } ?: emptyList()

        companion object {
            private const val MIN_CHARS = 120
            private const val CHUNK_SIZE = 3000

            /**
             * 本地 1.5B 的上下文只有 3072 token；3000 字一块再加 JSON 输出会溢出，
             * 所以本地单独用更小的块。1400 字 + 1200 token 输出留有余量。
             */
            const val LOCAL_CHUNK_SIZE = 1400

            /** 本地 1.5B 的 3072 context 里，一次只合并 2 个 partial。 */
            const val LOCAL_REDUCE_BATCH = 2

            private val MAP_SYSTEM =
                "你是课堂笔记整理助手。只提取原文出现的信息，禁止补充和推测。输出必须是合法 JSON，数组里只能放字符串。"

            private val SUMMARY_SYSTEM =
                "你是课堂总结助手。只提取原文出现的信息，禁止补充和推测。输出必须是合法 JSON，数组里只能放字符串。"

            private val REDUCE_SYSTEM =
                "你是课程总结编辑。把多段课堂笔记合并成一份不重复、按时间顺序的结构化总结。输出必须是合法 JSON，数组里只能放字符串。"

            private val TITLE_FIELD = Regex(""""title"\s*:\s*"((?:[^"\\]|\\.)*)"""")
            private val STRING_VALUE = Regex(""""((?:[^"\\]|\\.)*)"""")
            private val POINT_IN_ARRAY = Regex(""""point"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        }
    }
