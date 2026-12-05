package io.github.ztfang.eye.desktop.data

import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.CloudTranslationProvider
import io.github.ztfang.eye.domain.model.DisplayMode
import io.github.ztfang.eye.domain.model.TranslationEngine
import io.github.ztfang.eye.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * 桌面版设置仓库。
 *
 * 与安卓版字段一一对应；API Key 用 Windows DPAPI 加密后落 JSON 文件，
 * 明文只在内存中出现，不写日志、不上传。
 */
class DesktopSettingsRepository(
    file: File,
) : SettingsRepository {
    private val store = SettingsStore(file)
    private val state = MutableStateFlow(store.data)

    /** 同步快照：设置页初始化表单时用，避免每个字段都等 Flow 首帧。 */
    val current: SettingsData get() = state.value

    private fun edit(transform: (SettingsData) -> SettingsData) {
        state.update(transform)
        store.save(state.value)
    }

    // ---------------- 显示 ----------------
    override val displayMode: Flow<DisplayMode> =
        state.map { runCatching { DisplayMode.valueOf(it.displayMode) }.getOrDefault(DisplayMode.BILINGUAL) }

    override suspend fun setDisplayMode(mode: DisplayMode) = edit { it.copy(displayMode = mode.name) }

    override val overlayX: Flow<Int> = state.map { it.overlayX }

    override val overlayY: Flow<Int> = state.map { it.overlayY }

    override val overlayWidth: Flow<Int> = state.map { it.overlayWidth }

    override val overlayHeight: Flow<Int> = state.map { it.overlayHeight }

    override suspend fun setOverlayX(x: Int) = edit { it.copy(overlayX = x) }

    override suspend fun setOverlayY(y: Int) = edit { it.copy(overlayY = y) }

    override suspend fun setOverlayWidth(width: Int) = edit { it.copy(overlayWidth = width) }

    override suspend fun setOverlayHeight(height: Int) = edit { it.copy(overlayHeight = height) }

    // ---------------- 语言 ----------------
    override val sourceLanguage: Flow<String> = state.map { it.sourceLanguage }

    override val targetLanguage: Flow<String> = state.map { it.targetLanguage }

    override suspend fun setSourceLanguage(code: String) = edit { it.copy(sourceLanguage = code) }

    override suspend fun setTargetLanguage(code: String) = edit { it.copy(targetLanguage = code) }

    // ---------------- 翻译 ----------------
    override val translationEngine: Flow<TranslationEngine> =
        state.map { runCatching { TranslationEngine.valueOf(it.translationEngine) }.getOrDefault(TranslationEngine.LOCAL) }

    override suspend fun setTranslationEngine(engine: TranslationEngine) = edit { it.copy(translationEngine = engine.name) }

    override val cloudTranslationProvider: Flow<CloudTranslationProvider> =
        state.map {
            runCatching { CloudTranslationProvider.valueOf(it.cloudTranslationProvider) }
                .getOrDefault(CloudTranslationProvider.PAPAGO)
        }

    override suspend fun setCloudTranslationProvider(provider: CloudTranslationProvider) =
        edit { it.copy(cloudTranslationProvider = provider.name) }

    override val cloudTranslationApiKey: Flow<String> =
        state.map { SecureStore.decrypt(it.cloudTranslationApiKeyEnc) }

    override suspend fun setCloudTranslationApiKey(key: String) =
        edit { it.copy(cloudTranslationApiKeyEnc = SecureStore.encrypt(key.trim())) }

    // ---------------- LLM ----------------
    override val openAiKey: Flow<String> = state.map { SecureStore.decrypt(it.openAiKeyEnc) }

    override val claudeKey: Flow<String> = state.map { SecureStore.decrypt(it.claudeKeyEnc) }

    override val openAiKeyProvider: Flow<String> = state.map { it.openAiKeyProvider }

    override suspend fun setOpenAiKey(key: String) = edit { it.copy(openAiKeyEnc = SecureStore.encrypt(key.trim())) }

    override suspend fun setClaudeKey(key: String) = edit { it.copy(claudeKeyEnc = SecureStore.encrypt(key.trim())) }

    override suspend fun setOpenAiKeyProvider(provider: String) = edit { it.copy(openAiKeyProvider = provider) }

    // ---------------- 个性化 ----------------
    override val accentColorIndex: Flow<Int> = state.map { it.accentColorIndex }

    override val backgroundTransparency: Flow<Float> = state.map { it.backgroundTransparency }

    override val fontSize: Flow<Float> = state.map { it.fontSize }

    override suspend fun setAccentColorIndex(index: Int) = edit { it.copy(accentColorIndex = index) }

    override suspend fun setBackgroundTransparency(value: Float) = edit { it.copy(backgroundTransparency = value) }

    override suspend fun setFontSize(value: Float) = edit { it.copy(fontSize = value) }

    // ---------------- 音频 ----------------
    override val audioSource: Flow<Int> = state.map { it.audioSource }

    override suspend fun setAudioSource(source: Int) = edit { it.copy(audioSource = source) }

    // ---------------- LLM 自定义 ----------------
    override val llmUrl: Flow<String> = state.map { it.llmUrl }

    override val llmModel: Flow<String> = state.map { it.llmModel }

    override val llmProvider: Flow<String> = state.map { it.llmProvider }

    // ---------------- 本地 AI ----------------
    // Android 端有本地 llama.cpp 答题/纠错；桌面端暂未接入本地模型，
    // 这里按“云端”返回，保证接口实现完整、行为与桌面端实际能力一致。
    override val aiBackend: Flow<AiBackend> =
        state.map { runCatching { AiBackend.valueOf(it.aiBackend) }.getOrDefault(AiBackend.CLOUD) }

    override suspend fun setAiBackend(backend: AiBackend) = edit { it.copy(aiBackend = backend.name) }

    override val localLlmModelId: Flow<String> = state.map { it.localLlmModelId }

    override suspend fun setLocalLlmModelId(id: String) = edit { it.copy(localLlmModelId = id.trim()) }

    override val localCloudFallbackEnabled: Flow<Boolean> = state.map { it.localCloudFallbackEnabled }

    override suspend fun setLocalCloudFallbackEnabled(enabled: Boolean) = edit { it.copy(localCloudFallbackEnabled = enabled) }

    override val localFallbackThreshold: Flow<Float> = state.map { it.localFallbackThreshold }

    override suspend fun setLocalFallbackThreshold(value: Float) = edit { it.copy(localFallbackThreshold = value) }

    override val localAsrCorrectionEnabled: Flow<Boolean> = state.map { it.localAsrCorrectionEnabled }

    override suspend fun setLocalAsrCorrectionEnabled(enabled: Boolean) = edit { it.copy(localAsrCorrectionEnabled = enabled) }

    override val isLlmConfigReady: Flow<Boolean> =
        combine(llmProvider, llmUrl, openAiKey, claudeKey) { provider, url, openAi, claude ->
            val apiKey = if (provider.uppercase() == "CLAUDE") claude else openAi
            url.isNotBlank() && apiKey.isNotBlank()
        }.distinctUntilChanged()

    override suspend fun setLlmUrl(url: String) = edit { it.copy(llmUrl = url.trim()) }

    override suspend fun setLlmModel(model: String) = edit { it.copy(llmModel = model.trim()) }

    override suspend fun setLlmProvider(provider: String) = edit { it.copy(llmProvider = provider) }

    // ---------------- 共用 Key 范围 ----------------
    override val sharedApiScopes: Flow<String> = state.map { it.sharedApiScopes }

    override suspend fun setSharedApiScopes(scopes: String) = edit { it.copy(sharedApiScopes = scopes) }

    // ---------------- 云端识别 ----------------
    override val cloudAsrBaseUrl: Flow<String> = state.map { it.cloudAsrBaseUrl }

    override val cloudAsrApiKey: Flow<String> = state.map { SecureStore.decrypt(it.cloudAsrApiKeyEnc) }

    override val cloudAsrModel: Flow<String> = state.map { it.cloudAsrModel }

    override suspend fun setCloudAsrBaseUrl(url: String) = edit { it.copy(cloudAsrBaseUrl = url.trim()) }

    override suspend fun setCloudAsrApiKey(key: String) = edit { it.copy(cloudAsrApiKeyEnc = SecureStore.encrypt(key.trim())) }

    override suspend fun setCloudAsrModel(model: String) = edit { it.copy(cloudAsrModel = model.trim()) }

    // ---------------- 课堂默认值 ----------------
    override val defaultCourseName: Flow<String> = state.map { it.defaultCourseName }

    override val keepAudioByDefault: Flow<Boolean> = state.map { it.keepAudioByDefault }

    override suspend fun setDefaultCourseName(name: String) = edit { it.copy(defaultCourseName = name.trim()) }

    override suspend fun setKeepAudioByDefault(keep: Boolean) = edit { it.copy(keepAudioByDefault = keep) }

    // ---------------- 引导 ----------------
    override val showOnboarding: Flow<Boolean> = state.map { it.showOnboarding }

    override suspend fun setShowOnboarding(show: Boolean) = edit { it.copy(showOnboarding = show) }

    // ---------------- 界面语言 ----------------
    override val interfaceLanguage: Flow<String> = state.map { it.interfaceLanguage }

    override suspend fun setInterfaceLanguage(language: String) = edit { it.copy(interfaceLanguage = language) }

    // ---------------- 桌面版扩展：麦克风设备 ----------------
    val micDevice: Flow<String> = state.map { it.micDevice }

    suspend fun setMicDevice(name: String) = edit { it.copy(micDevice = name) }
}
