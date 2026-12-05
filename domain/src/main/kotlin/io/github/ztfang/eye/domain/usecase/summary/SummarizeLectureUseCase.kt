package io.github.ztfang.eye.domain.usecase.summary

import io.github.ztfang.eye.domain.engine.summary.SummaryEngine
import io.github.ztfang.eye.domain.model.KeyPoint
import io.github.ztfang.eye.domain.model.LectureSummary
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 课程总结：Map-Reduce。
 *
 * 1. 把全文按 3000 字切块（保留段落边界）；
 * 2. 每块单独抽取结构化要点（JSON）；
 * 3. 再让模型把多块要点合并成一份完整 JSON；
 * 4. 解析失败时降级为纯文本大纲，绝不把异常糊到用户脸上。
 *
 * 不做 token 级精确计数：中文 1 字≈1 token，3000 字留足余量。
 */
@Singleton
class SummarizeLectureUseCase
    @Inject
    constructor(
        private val engine: SummaryEngine,
    ) {
        fun isReady(): Boolean = engine.isReady()

        suspend fun summarize(
            transcript: String,
            onProgress: (Float) -> Unit = {},
        ): Result<LectureSummary> {
            val text = transcript.trim()
            if (text.length < MIN_CHARS) {
                return Result.failure(IllegalArgumentException("转写内容太短，至少需要 $MIN_CHARS 字才能总结"))
            }
            if (!engine.isReady()) {
                return Result.failure(IllegalStateException("尚未配置大模型，无法生成总结"))
            }

            val chunks = splitChunks(text)
            val partials = mutableListOf<String>()
            chunks.forEachIndexed { index, chunk ->
                onProgress(0.05f + 0.7f * index / chunks.size)
                val partial =
                    engine.complete(MAP_SYSTEM, buildMapPrompt(chunk, index, chunks.size))
                        .getOrElse { return Result.failure(it) }
                partials += partial.takeIf { it.isNotBlank() } ?: "{}"
            }

            onProgress(0.8f)
            val reduced =
                engine.complete(REDUCE_SYSTEM, buildReducePrompt(partials))
                    .getOrElse { return Result.failure(it) }

            onProgress(0.95f)
            val summary =
                parseSummary(reduced)
                    ?: LectureSummary(title = "课程总结", outline = reduced.lines().filter { it.isNotBlank() }.take(30))
            onProgress(1f)
            return Result.success(summary)
        }

        private fun splitChunks(text: String): List<String> {
            if (text.length <= CHUNK_SIZE) return listOf(text)
            val chunks = mutableListOf<String>()
            var start = 0
            while (start < text.length) {
                var end = (start + CHUNK_SIZE).coerceAtMost(text.length)
                if (end < text.length) {
                    val window = text.substring(start, end)
                    val cut = maxOf(window.lastIndexOf('\n'), window.lastIndexOf('。'), window.lastIndexOf('！'), window.lastIndexOf('？'))
                    if (cut > CHUNK_SIZE / 2) end = start + cut + 1
                }
                chunks += text.substring(start, end)
                start = end
            }
            return chunks
        }

        private fun buildMapPrompt(
            chunk: String,
            index: Int,
            total: Int,
        ): String =
            """
            这是课堂转写稿的第 ${index + 1}/$total 段。请只提取本段出现的信息，不要补充、不要推测。
            只输出 JSON，不要 Markdown 代码块，不要解释：
            {
              "outline": ["本段讲了什么，按顺序列 1-5 条"],
              "keyPoints": [{"point": "结论/定义/定理，尽量保留数字、公式、专有名词", "timestamp": "若原文有时间戳则填，否则空字符串"}],
              "formulas": ["本段出现的公式，用纯文本或 LaTeX 表示"],
              "assignments": ["作业、考试范围、deadline"],
              "questionsAsked": ["老师提出的问题"],
              "unclear": ["转写明显有错、语义不通、无法确认的内容"]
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
            3. 合并后 outline 控制在 5-12 条，keyPoints 控制在 8-20 条；
            4. 只输出 JSON，不要 Markdown 代码块，不要解释，结构如下：
            {
              "title": "课程标题（根据内容拟，不超过 20 字）",
              "outline": ["..."],
              "keyPoints": [{"point": "...", "timestamp": "..."}],
              "formulas": ["..."],
              "assignments": ["..."],
              "questionsAsked": ["..."],
              "unclear": ["..."]
            }

            片段结果：
            ${partials.joinToString("\n---\n")}
            """.trimIndent()

        private fun parseSummary(raw: String): LectureSummary? {
            val jsonText = extractJson(raw) ?: return null
            return try {
                val obj = JSONObject(jsonText)
                LectureSummary(
                    title = obj.optString("title", ""),
                    outline = obj.optJSONArray("outline").toStringList(),
                    keyPoints =
                        obj.optJSONArray("keyPoints")?.let { arr ->
                            (0 until arr.length()).mapNotNull { i ->
                                when (val item = arr.opt(i)) {
                                    is JSONObject ->
                                        KeyPoint(
                                            point = item.optString("point", ""),
                                            timestamp = item.optString("timestamp", ""),
                                        ).takeIf { it.point.isNotBlank() }
                                    is String -> KeyPoint(item).takeIf { item.isNotBlank() }
                                    else -> null
                                }
                            }
                        } ?: emptyList(),
                    formulas = obj.optJSONArray("formulas").toStringList(),
                    assignments = obj.optJSONArray("assignments").toStringList(),
                    questionsAsked = obj.optJSONArray("questionsAsked").toStringList(),
                    unclear = obj.optJSONArray("unclear").toStringList(),
                ).takeUnless { it.isEmpty() }
            } catch (_: Exception) {
                null
            }
        }

        private fun extractJson(raw: String): String? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return raw.substring(start, end + 1)
        }

        private fun JSONArray?.toStringList(): List<String> =
            this?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    arr.optString(i, "").takeIf { it.isNotBlank() }
                }
            } ?: emptyList()

        companion object {
            private const val MIN_CHARS = 120
            private const val CHUNK_SIZE = 3000

            private val MAP_SYSTEM =
                "你是课堂笔记整理助手。只提取原文出现的信息，禁止补充和推测。输出必须是合法 JSON。"

            private val REDUCE_SYSTEM =
                "你是课程总结编辑。把多段课堂笔记合并成一份不重复、按时间顺序的结构化总结。输出必须是合法 JSON。"
        }
    }
