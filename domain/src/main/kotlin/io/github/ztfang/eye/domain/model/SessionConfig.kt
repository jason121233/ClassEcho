package io.github.ztfang.eye.domain.model

/** 降噪档位：默认关，避免安静教室反而降低识别率。 */
enum class DenoiseMode {
    OFF,
    GTCRN,
    DPDFNET2,
    ;

    val displayName: String
        get() =
            when (this) {
                OFF -> "关"
                GTCRN -> "GTCRN"
                DPDFNET2 -> "DPDFNet2"
            }
}

/**
 * 课堂输入方式。
 *
 * Android 上内置 ASR 与输入法语音输入会抢同一个麦克风，多数机型只允许一路采集，
 * 因此二者互斥：选 [IME] 就停掉内置录音，改由用户自己的输入法（豆包 / 微信）
 * 把话转成文字，存进同一条字幕流。
 */
enum class InputMode {
    BUILTIN,
    IME,
    ;

    val displayName: String
        get() =
            when (this) {
                BUILTIN -> "内置识别"
                IME -> "输入法输入"
            }
}

/**
 * 一节课的处理 / 显示配置（v1.3 两层开关模型）。
 *
 * 处理层字段决定「跑不跑」，会进入采集、ASR、LLM、存储的分支；
 * 显示层字段只决定「看不看」，**只能被渲染层读取**，不得出现在任何处理分支里。
 *
 * 这条约束写在代码审查清单里：`showOriginal == false` 必须仍然照常转录，
 * 翻译与答题完全不受影响。
 */
data class SessionConfig(
    // ---- 处理层：决定跑不跑 ----
    val recordAudio: Boolean = true,
    val transcribe: Boolean = true,
    val liveTranslation: Boolean = false,
    /** 本节课的翻译后端；开始课堂时写回全局设置，下一次沿用。 */
    val translationEngine: TranslationEngine = TranslationEngine.LOCAL,
    val liveQa: Boolean = true,
    val denoiseMode: DenoiseMode = DenoiseMode.OFF,
    val asrModel: String = ASR_X_ASR,
    val highQualityAudio: Boolean = false,
    // ---- 显示层：只影响渲染，不影响任何计算 ----
    val showTranscript: Boolean = true,
    val showSummary: Boolean = true,
    val showOriginal: Boolean = true,
    val showTranslation: Boolean = true,
    val showAnswer: Boolean = true,
    // ---- 课堂内可实时调整 ----
    /** 输入方式；切到 [InputMode.IME] 会停掉内置录音，把麦克风让给输入法。 */
    val inputMode: InputMode = InputMode.BUILTIN,
    /** 本地模型对「这句是不是提问」的置信度门槛，低于它才改走 API / 判为非提问。 */
    val qaConfidenceThreshold: Float = 0.45f,
) {
    /** 至少开一个处理项，否则这节课没有任何产物。 */
    val hasAnyProcessing: Boolean
        get() = recordAudio || transcribe || liveTranslation || liveQa

    companion object {
        /** X-ASR 流式（默认，逐字实时，161MB） */
        const val ASR_X_ASR = "x-asr-zh-en"

        /** FireRedASR2-CTC 离线高精度（句末定稿，需先下载 740MB） */
        const val ASR_FIRE_RED = "firered-offline"

        /** 全功能：录音 + 转录 + 翻译 + 答题，三块都显示。 */
        val FULL =
            SessionConfig(
                recordAudio = true,
                transcribe = true,
                liveTranslation = true,
                liveQa = true,
                showOriginal = true,
                showTranslation = true,
                showAnswer = true,
                showSummary = true,
            )

        /** 只看答案：最低调的组合，屏幕上只留一行答案。 */
        val ANSWERS_ONLY =
            SessionConfig(
                recordAudio = true,
                transcribe = true,
                liveTranslation = false,
                liveQa = true,
                showOriginal = false,
                showTranslation = false,
                showAnswer = true,
                showSummary = false,
            )

        /** 只记录不打扰：后台转录，不显示任何内容。 */
        val QUIET_RECORDING =
            SessionConfig(
                recordAudio = true,
                transcribe = true,
                liveTranslation = false,
                liveQa = false,
                showOriginal = false,
                showTranslation = false,
                showAnswer = false,
                showSummary = false,
            )

        /** 纯录音机：不转录、不联网、零费用。 */
        val RECORDER_ONLY =
            SessionConfig(
                recordAudio = true,
                transcribe = false,
                liveTranslation = false,
                liveQa = false,
                denoiseMode = DenoiseMode.OFF,
                showOriginal = false,
                showTranslation = false,
                showAnswer = false,
                showSummary = false,
            )
    }
}

/** 结束后四个动作：全部由用户勾选，系统永不自动上传。 */
data class PostSessionTasks(
    val cloudReTranscribe: Boolean = false,
    val generateSummary: Boolean = true,
    /** 只有 [generateSummary] 为 true 时生效；由结束页/详情页显式选择。 */
    val summaryBackend: SummaryBackend = SummaryBackend.CLOUD,
    val exportMarkdown: Boolean = false,
    val deleteAudio: Boolean = false,
) {
    companion object {
        val NONE = PostSessionTasks(cloudReTranscribe = false, generateSummary = false, exportMarkdown = false, deleteAudio = false)
    }
}
