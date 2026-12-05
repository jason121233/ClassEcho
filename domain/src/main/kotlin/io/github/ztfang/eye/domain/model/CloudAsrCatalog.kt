package io.github.ztfang.eye.domain.model

/**
 * 云端语音识别服务目录。
 *
 * 只收录「直接提供 OpenAI 兼容 POST /audio/transcriptions」的服务商，
 * 因为 [io.github.ztfang.eye.engine.asr.OpenAiCloudTranscriber] 只实现这一种协议。
 * 阿里云百炼、讯飞、腾讯云等需要专用 SDK / 签名 / 异步任务接口，暂不列入可直接配置项。
 */
data class CloudAsrModel(
    val id: String,
    val displayName: String,
    val note: String = "",
)

data class CloudAsrProvider(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val keyHint: String,
    val models: List<CloudAsrModel>,
    val note: String = "",
) {
    val supportsOpenAiCompatible: Boolean get() = baseUrl.isNotBlank()
}

object CloudAsrCatalog {
    val OPENAI =
        CloudAsrProvider(
            id = "openai",
            displayName = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            keyHint = "sk-...",
            models =
                listOf(
                    CloudAsrModel("gpt-4o-transcribe", "GPT-4o Transcribe", "推荐；文件转写，支持语言提示"),
                    CloudAsrModel("gpt-4o-mini-transcribe", "GPT-4o mini Transcribe", "更便宜，适合长录音"),
                    CloudAsrModel("whisper-1", "Whisper-1", "旧版；支持 verbose_json 时间轴"),
                ),
        )

    val GROQ =
        CloudAsrProvider(
            id = "groq",
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            keyHint = "gsk_...",
            models =
                listOf(
                    CloudAsrModel("whisper-large-v3-turbo", "Whisper Large v3 Turbo", "速度快，适合长录音"),
                    CloudAsrModel("whisper-large-v3", "Whisper Large v3", "精度更高，速度稍慢"),
                ),
            note = "免费额度较慷慨，但有限流；适合课后精修。",
        )

    val SILICONFLOW =
        CloudAsrProvider(
            id = "siliconflow",
            displayName = "硅基流动",
            baseUrl = "https://api.siliconflow.cn/v1",
            keyHint = "sk-...",
            models =
                listOf(
                    CloudAsrModel("FunAudioLLM/SenseVoiceSmall", "SenseVoice Small", "中英日韩粤，国内直连"),
                    CloudAsrModel("TeleAI/TeleSpeechASR", "TeleSpeechASR", "中文为主"),
                ),
            note = "国内网络友好；模型选择较少。",
        )

    val CUSTOM =
        CloudAsrProvider(
            id = "custom",
            displayName = "自定义 OpenAI 兼容",
            baseUrl = "",
            keyHint = "sk-...",
            models = emptyList(),
            note = "填写任何兼容 /audio/transcriptions 的服务地址与模型名。",
        )

    /** 当前客户端可直接使用的服务商（不含需要专用协议的厂商）。 */
    val supportedProviders: List<CloudAsrProvider> = listOf(OPENAI, GROQ, SILICONFLOW, CUSTOM)

    fun findById(id: String): CloudAsrProvider? = supportedProviders.firstOrNull { it.id == id }

    /** 根据 Base URL 反查服务商，用于设置页回显。 */
    fun findByBaseUrl(baseUrl: String): CloudAsrProvider? {
        val normalized = baseUrl.trim().trimEnd('/')
        if (normalized.isBlank()) return null
        return supportedProviders.firstOrNull {
            it.baseUrl.isNotBlank() && it.baseUrl.trimEnd('/').equals(normalized, ignoreCase = true)
        }
    }
}
