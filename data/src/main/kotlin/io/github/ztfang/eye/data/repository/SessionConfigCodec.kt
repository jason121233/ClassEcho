package io.github.ztfang.eye.data.repository

import io.github.ztfang.eye.domain.model.DenoiseMode
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.TranslationEngine
import org.json.JSONObject

/** SessionConfig ↔ JSON。只用于持久化，不参与业务判断。 */
object SessionConfigCodec {
    fun encode(config: SessionConfig): String =
        JSONObject()
            .put("recordAudio", config.recordAudio)
            .put("transcribe", config.transcribe)
            .put("liveTranslation", config.liveTranslation)
            .put("translationEngine", config.translationEngine.name)
            .put("liveQa", config.liveQa)
            .put("denoiseMode", config.denoiseMode.name)
            .put("asrModel", config.asrModel)
            .put("highQualityAudio", config.highQualityAudio)
            .put("showOriginal", config.showOriginal)
            .put("showTranslation", config.showTranslation)
            .put("showAnswer", config.showAnswer)
            .toString()

    fun decode(raw: String?): SessionConfig {
        if (raw.isNullOrBlank()) return SessionConfig()
        return try {
            val obj = JSONObject(raw)
            SessionConfig(
                recordAudio = obj.optBoolean("recordAudio", true),
                transcribe = obj.optBoolean("transcribe", true),
                liveTranslation = obj.optBoolean("liveTranslation", false),
                translationEngine =
                    runCatching { TranslationEngine.valueOf(obj.optString("translationEngine", "LOCAL")) }
                        .getOrDefault(TranslationEngine.LOCAL),
                liveQa = obj.optBoolean("liveQa", true),
                denoiseMode =
                    runCatching { DenoiseMode.valueOf(obj.optString("denoiseMode", "OFF")) }
                        .getOrDefault(DenoiseMode.OFF),
                asrModel = obj.optString("asrModel", "x-asr-zh-en"),
                highQualityAudio = obj.optBoolean("highQualityAudio", false),
                showOriginal = obj.optBoolean("showOriginal", true),
                showTranslation = obj.optBoolean("showTranslation", true),
                showAnswer = obj.optBoolean("showAnswer", true),
            )
        } catch (_: Exception) {
            SessionConfig()
        }
    }
}
