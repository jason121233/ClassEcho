package io.github.ztfang.eye.domain.repository

import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.CloudTranslationProvider
import io.github.ztfang.eye.domain.model.DisplayMode
import io.github.ztfang.eye.domain.model.TranslationEngine
import kotlinx.coroutines.flow.Flow

/** 应用配置读写，底层基于 DataStore */
interface SettingsRepository {
    // 显示模式
    val displayMode: Flow<DisplayMode>

    suspend fun setDisplayMode(mode: DisplayMode)

    // 悬浮窗位置和大小
    val overlayX: Flow<Int>
    val overlayY: Flow<Int>
    val overlayWidth: Flow<Int>
    val overlayHeight: Flow<Int>

    suspend fun setOverlayX(x: Int)

    suspend fun setOverlayY(y: Int)

    suspend fun setOverlayWidth(width: Int)

    suspend fun setOverlayHeight(height: Int)

    // 语言设置
    val sourceLanguage: Flow<String>
    val targetLanguage: Flow<String>

    suspend fun setSourceLanguage(code: String)

    suspend fun setTargetLanguage(code: String)

    // 翻译引擎（LOCAL/CLOUD/AI）
    val translationEngine: Flow<TranslationEngine>

    suspend fun setTranslationEngine(engine: TranslationEngine)

    // 云端翻译服务商（CLOUD 模式下选择具体云服务）
    val cloudTranslationProvider: Flow<CloudTranslationProvider>

    suspend fun setCloudTranslationProvider(provider: CloudTranslationProvider)

    // 云端翻译 API Key（各服务商共用一个字段，按当前 provider 读取）
    val cloudTranslationApiKey: Flow<String>

    suspend fun setCloudTranslationApiKey(key: String)

    // API Key（已加密存储）
    val openAiKey: Flow<String>
    val claudeKey: Flow<String>
    val openAiKeyProvider: Flow<String>

    suspend fun setOpenAiKey(key: String)

    suspend fun setClaudeKey(key: String)

    suspend fun setOpenAiKeyProvider(provider: String)

    // 个性化设置：侧边栏颜色索引、背景透明度、字体大小（sp 连续值）
    val accentColorIndex: Flow<Int>
    val backgroundTransparency: Flow<Float>
    val fontSize: Flow<Float>

    suspend fun setAccentColorIndex(index: Int)

    suspend fun setBackgroundTransparency(value: Float)

    suspend fun setFontSize(value: Float)

    // 音频源：0=麦克风，1=应用内声音（AudioPlaybackCapture，Android 10+）
    val audioSource: Flow<Int>

    suspend fun setAudioSource(source: Int)

    // LLM 自定义设置
    val llmUrl: Flow<String>
    val llmModel: Flow<String>
    val llmProvider: Flow<String>
    val isLlmConfigReady: Flow<Boolean>

    suspend fun setLlmUrl(url: String)

    suspend fun setLlmModel(model: String)

    suspend fun setLlmProvider(provider: String)

    /** 课堂答题 AI 来源：云端 API / 本地模型（免费）。 */
    val aiBackend: Flow<AiBackend>

    suspend fun setAiBackend(backend: AiBackend)

    /** 本地答题模型 id（LocalLlmModel.id），默认 1.5B。 */
    val localLlmModelId: Flow<String>

    suspend fun setLocalLlmModelId(id: String)

    /**
     * 本地模型答不准时是否允许回退云端 API。
     *
     * 默认开启，但只有云端 LLM 配置完整（Key+URL）时才真正发请求；
     * 关闭后保持完全离线，不会产生任何 API 费用。
     */
    val localCloudFallbackEnabled: Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(true)

    suspend fun setLocalCloudFallbackEnabled(enabled: Boolean) = Unit

    /** 本地自评把握度低于该值时触发云端补答，默认 0.55。 */
    val localFallbackThreshold: Flow<Float>
        get() = kotlinx.coroutines.flow.flowOf(0.55f)

    suspend fun setLocalFallbackThreshold(value: Float) = Unit

    /**
     * 是否用本地小模型对 ASR 成句做上下文纠错。
     *
     * 只改同音字/术语/标点，不改意思；开启后字幕会先显示原始 ASR 文本，
     * 本地模型返回后替换为校对句。默认开启，可完全关闭。
     */
    val localAsrCorrectionEnabled: Flow<Boolean>
        get() = kotlinx.coroutines.flow.flowOf(true)

    suspend fun setLocalAsrCorrectionEnabled(enabled: Boolean) = Unit

    /** 引导页勾选的共用功能：translate,qa,summary,cloud_asr（逗号分隔）。 */
    val sharedApiScopes: Flow<String>

    suspend fun setSharedApiScopes(scopes: String)

    // 云端识别（OpenAI 兼容 /audio/transcriptions）
    val cloudAsrBaseUrl: Flow<String>
    val cloudAsrApiKey: Flow<String>
    val cloudAsrModel: Flow<String>

    suspend fun setCloudAsrBaseUrl(url: String)

    suspend fun setCloudAsrApiKey(key: String)

    suspend fun setCloudAsrModel(model: String)

    // 课堂默认值
    val defaultCourseName: Flow<String>
    val keepAudioByDefault: Flow<Boolean>

    suspend fun setDefaultCourseName(name: String)

    suspend fun setKeepAudioByDefault(keep: Boolean)

    // 引导开关
    val showOnboarding: Flow<Boolean>

    suspend fun setShowOnboarding(show: Boolean)

    // 界面语言
    val interfaceLanguage: Flow<String>

    suspend fun setInterfaceLanguage(language: String)
}
