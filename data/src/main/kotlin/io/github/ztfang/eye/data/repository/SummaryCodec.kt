package io.github.ztfang.eye.data.repository

import io.github.ztfang.eye.domain.model.KeyPoint
import io.github.ztfang.eye.domain.model.LectureSummary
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
            )
        } catch (_: Exception) {
            LectureSummary()
        }
    }

    private fun JSONArray?.toStringList(): List<String> =
        this?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i, "").takeIf { it.isNotBlank() }
            }
        } ?: emptyList()
}
