package io.github.ztfang.eye.data.repository

import io.github.ztfang.eye.domain.model.KeyPoint
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SummarySanitizer
import org.json.JSONArray
import org.json.JSONObject

/** LectureSummary ↔ JSON，详情页与 Markdown 导出共用。 */
object SummaryCodec {
    fun encode(summary: LectureSummary): String =
        JSONObject()
            .put("title", summary.title)
            .put("outline", JSONArray(summary.outline))
            .put(
                "keyPoints",
                JSONArray().apply {
                    summary.keyPoints.forEach {
                        put(JSONObject().put("point", it.point).put("timestamp", it.timestamp))
                    }
                },
            )
            .put("formulas", JSONArray(summary.formulas))
            .put("assignments", JSONArray(summary.assignments))
            .put("questionsAsked", JSONArray(summary.questionsAsked))
            .put("unclear", JSONArray(summary.unclear))
            .toString()

    fun decode(raw: String?): LectureSummary {
        if (raw.isNullOrBlank()) return LectureSummary()
        return try {
            val obj = JSONObject(raw)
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
            LectureSummary()
        }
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
}
