package io.github.ztfang.eye.viewmodel
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.CloudTranslationProvider
import io.github.ztfang.eye.domain.model.DisplayMode
import io.github.ztfang.eye.domain.model.DownloadProgress
import io.github.ztfang.eye.domain.model.KnowledgeBaseStats
import io.github.ztfang.eye.domain.model.KnowledgePack
import io.github.ztfang.eye.domain.model.ImportedDocument
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.model.ModelCatalog
import io.github.ztfang.eye.domain.model.ModelState
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.domain.model.TranslationEngine
import io.github.ztfang.eye.domain.repository.LocalAiRepository
import io.github.ztfang.eye.domain.repository.SettingsRepository
import io.github.ztfang.eye.domain.engine.qa.LectureKnowledgeBase
import io.github.ztfang.eye.domain.usecase.model.ModelManagementUseCase
import io.github.ztfang.eye.engine.ModelPreparer
import io.github.ztfang.eye.engine.qa.LocalLlmRuntime
import io.github.ztfang.eye.engine.qa.LocalLlmRuntimeState
import io.github.ztfang.eye.engine.qa.LocalModelBenchmark
import io.github.ztfang.eye.engine.translation.llm.LLMClient
import io.github.ztfang.eye.engine.translation.llm.LLMProvider
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val modelManagementUseCase: ModelManagementUseCase,
        private val modelPreparer: ModelPreparer,
        private val llmClient: LLMClient,
        private val localAiRepository: LocalAiRepository,
        private val knowledgeBase: LectureKnowledgeBase,
        private val localLlmRuntime: LocalLlmRuntime,
        private val modelPrefetcher: io.github.ztfang.eye.session.ModelPrefetcher,
    ) : ViewModel() {
        /** 引导页推荐模型的预取进度（FireRed + 1.5B） */
        val prefetchState: StateFlow<io.github.ztfang.eye.session.ModelPrefetcher.State> = modelPrefetcher.state

        /** 引导页是否需要提示「现在下载推荐模型」 */
        fun needsRecommendedPrefetch(): Boolean = modelPrefetcher.needsPrefetch()

        fun startRecommendedPrefetch() = modelPrefetcher.start()

        fun dismissPrefetchError() = modelPrefetcher.dismissError()

        val displayMode: Flow<DisplayMode> = settingsRepository.displayMode
        val sourceLanguage: Flow<String> = settingsRepository.sourceLanguage
        val targetLanguage: Flow<String> = settingsRepository.targetLanguage
        val translationEngine: Flow<TranslationEngine> = settingsRepository.translationEngine
        val cloudTranslationProvider: Flow<CloudTranslationProvider> = settingsRepository.cloudTranslationProvider
        val cloudTranslationApiKey: Flow<String> = settingsRepository.cloudTranslationApiKey
        val accentColorIndex: Flow<Int> = settingsRepository.accentColorIndex
        val backgroundTransparency: Flow<Float> = settingsRepository.backgroundTransparency
        val fontSize: Flow<Float> = settingsRepository.fontSize
        val openAiKey: Flow<String> = settingsRepository.openAiKey
        val claudeKey: Flow<String> = settingsRepository.claudeKey
        val openAiKeyProvider: Flow<String> = settingsRepository.openAiKeyProvider
        val audioSource: Flow<Int> = settingsRepository.audioSource
        val llmUrl: Flow<String> = settingsRepository.llmUrl
        val llmModel: Flow<String> = settingsRepository.llmModel
        val llmProvider: Flow<String> = settingsRepository.llmProvider
        val sharedApiScopes: Flow<String> = settingsRepository.sharedApiScopes
        val cloudAsrBaseUrl: Flow<String> = settingsRepository.cloudAsrBaseUrl
        val cloudAsrApiKey: Flow<String> = settingsRepository.cloudAsrApiKey
        val cloudAsrModel: Flow<String> = settingsRepository.cloudAsrModel
        val defaultCourseName: Flow<String> = settingsRepository.defaultCourseName
        val keepAudioByDefault: Flow<Boolean> = settingsRepository.keepAudioByDefault
        val showOnboarding: Flow<Boolean> = settingsRepository.showOnboarding
        val interfaceLanguage: Flow<String> = settingsRepository.interfaceLanguage

        // ==================== 本地 AI（离线答题） ====================
        val aiBackend: Flow<AiBackend> = settingsRepository.aiBackend
        val localLlmModelId: Flow<String> = settingsRepository.localLlmModelId
        val localCloudFallbackEnabled: Flow<Boolean> = settingsRepository.localCloudFallbackEnabled
        val localFallbackThreshold: Flow<Float> = settingsRepository.localFallbackThreshold
        val localAsrCorrectionEnabled: Flow<Boolean> = settingsRepository.localAsrCorrectionEnabled
        val isLlmConfigReady: Flow<Boolean> = settingsRepository.isLlmConfigReady
        val localLlmStates: StateFlow<Map<String, io.github.ztfang.eye.domain.repository.LocalAssetState>> =
            localAiRepository
                .observeLlmModels()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
        val knowledgePackStates: StateFlow<Map<String, io.github.ztfang.eye.domain.repository.LocalAssetState>> =
            localAiRepository
                .observeKnowledgePacks()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
        val localRuntimeState: StateFlow<LocalLlmRuntimeState> = localLlmRuntime.state
        private val _knowledgeStats = MutableStateFlow(KnowledgeBaseStats())
        val knowledgeStats: StateFlow<KnowledgeBaseStats> = _knowledgeStats.asStateFlow()
        private val _importedDocs = MutableStateFlow<List<ImportedDocument>>(emptyList())
        val importedDocs: StateFlow<List<ImportedDocument>> = _importedDocs.asStateFlow()
        private val _localAiMessage = MutableStateFlow<String?>(null)
        val localAiMessage: StateFlow<String?> = _localAiMessage.asStateFlow()
        private val _localBenchmark = MutableStateFlow<LocalModelBenchmark?>(null)
        val localBenchmark: StateFlow<LocalModelBenchmark?> = _localBenchmark.asStateFlow()
        private val _localBenchmarkRunning = MutableStateFlow(false)
        val localBenchmarkRunning: StateFlow<Boolean> = _localBenchmarkRunning.asStateFlow()

        init {
            refreshKnowledgeStats()
        }

        fun selectAiBackend(backend: AiBackend) {
            viewModelScope.launch {
                settingsRepository.setAiBackend(backend)
                if (backend != AiBackend.CLOUD) {
                    prepareSelectedModelIfNeeded()
                }
            }
        }

        fun selectLocalLlmModel(id: String) {
            viewModelScope.launch {
                _localBenchmark.value = null
                settingsRepository.setLocalLlmModelId(id)
                if (settingsRepository.aiBackend.first() != AiBackend.CLOUD) {
                    prepareSelectedModelIfNeeded()
                }
            }
        }

        fun setLocalCloudFallbackEnabled(enabled: Boolean) {
            viewModelScope.launch { settingsRepository.setLocalCloudFallbackEnabled(enabled) }
        }

        fun setLocalFallbackThreshold(value: Float) {
            viewModelScope.launch { settingsRepository.setLocalFallbackThreshold(value) }
        }

        fun setLocalAsrCorrectionEnabled(enabled: Boolean) {
            viewModelScope.launch { settingsRepository.setLocalAsrCorrectionEnabled(enabled) }
        }

        /** 引导页一键本地模式：模型档位和来源一起写，写完再回调跳转，避免竞态。 */
        fun useLocalDefault(onReady: () -> Unit) {
            viewModelScope.launch {
                settingsRepository.setLocalLlmModelId(LocalLlmModel.DEFAULT.id)
                settingsRepository.setAiBackend(AiBackend.LOCAL)
                onReady()
                // 引导页跳转后 ViewModel 可能被销毁，但模型复制要跑完；
                // 用 NonCancellable 保证 1.1GB 资产复制不会半途而废。
                withContext(NonCancellable) { prepareSelectedModelIfNeeded() }
            }
        }

        /** 用户在模型卡片上点「启用」/「下载」。内置模型复制 assets，3B 走网络。 */
        fun prepareLocalModel(id: String) {
            viewModelScope.launch {
                _localBenchmark.value = null
                val model = LocalLlmModel.fromId(id)
                _localAiMessage.value =
                    if (model.bundled) "正在启用内置模型 ${model.shortName}…" else "正在下载 ${model.displayName}…"
                val result =
                    if (model.bundled &&
                        localAiRepository.llmModelPath(id) == null
                    ) {
                        localAiRepository.ensureBundledModel(model)
                    } else if (localAiRepository.llmModelPath(id) != null) {
                        Result.success(localAiRepository.llmModelPath(id)!!)
                    } else {
                        localAiRepository.downloadLlmModel(model)
                    }
                result
                    .onSuccess {
                        settingsRepository.setLocalLlmModelId(id)
                        _localAiMessage.value = "${model.shortName} 已就绪，可以把 AI 来源切到「本地模型」了"
                    }.onFailure {
                        _localAiMessage.value = "准备失败：${it.message ?: "未知错误"}"
                    }
                refreshKnowledgeStats()
            }
        }

        fun cancelLocalModel(id: String) {
            localAiRepository.cancel(id)
        }

        fun deleteLocalModel(id: String) {
            viewModelScope.launch {
                _localBenchmark.value = null
                localLlmRuntime.release()
                localAiRepository.deleteLlmModel(id)
                _localAiMessage.value = "已删除 ${LocalLlmModel.fromId(id).shortName}，释放手机空间"
            }
        }

        fun unloadLocalModel() {
            viewModelScope.launch {
                _localBenchmark.value = null
                localLlmRuntime.release()
                _localAiMessage.value = "已从内存卸载本地模型"
            }
        }

        /**
         * 设置页“测试速度”：固定长对话 + 固定问题，测 decode 阶段 tok/s。
         * 结论分四档：可升档 / 保持 / 建议降档 / 强制降档。
         */
        fun testLocalModel() {
            if (_localBenchmarkRunning.value) return
            viewModelScope.launch {
                if (!localLlmRuntime.isSupported) {
                    _localAiMessage.value = "当前设备不支持本地模型（需要 Android 9+ 且 arm64）"
                    return@launch
                }
                val id = settingsRepository.localLlmModelId.first()
                val model = LocalLlmModel.fromId(id)
                _localBenchmarkRunning.value = true
                _localBenchmark.value = null
                _localAiMessage.value = "正在用标准长对话测速：${model.shortName}（首次会先加载模型）…"
                try {
                    val path =
                        localAiRepository.llmModelPath(id)
                            ?: if (model.bundled) {
                                localAiRepository.ensureBundledModel(model).getOrElse {
                                    _localAiMessage.value = "启用失败：${it.message ?: "未知错误"}"
                                    return@launch
                                }
                            } else {
                                _localAiMessage.value = "${model.displayName} 尚未下载，请先在卡片上点「下载」"
                                return@launch
                            }
                    localLlmRuntime
                        .benchmark(
                            modelId = id,
                            modelName = model.shortName,
                            modelPath = path,
                        ).onSuccess { bench ->
                            _localBenchmark.value = bench
                            val speed = "%.1f".format(bench.tokensPerSecond)
                            when (bench.grade) {
                                LocalModelBenchmark.SpeedGrade.FAST -> {
                                    val larger =
                                        LocalLlmModel.entries.firstOrNull { it.sizeBytes > model.sizeBytes }
                                    _localAiMessage.value =
                                        if (larger == null) {
                                            "测速 $speed tok/s，远快于课堂要求；当前已是最大档，保持即可。"
                                        } else {
                                            "测速 $speed tok/s，远快于课堂要求；可以试试${larger.shortName}，不强制切换。"
                                        }
                                }

                                LocalModelBenchmark.SpeedGrade.OK -> {
                                    _localAiMessage.value = "测速 $speed tok/s，达到课堂要求，保持当前档位。"
                                }

                                LocalModelBenchmark.SpeedGrade.SLOW -> {
                                    val smaller =
                                        LocalLlmModel.entries.lastOrNull { it.sizeBytes < model.sizeBytes }
                                    _localAiMessage.value =
                                        if (smaller == null) {
                                            "测速 $speed tok/s，低于课堂要求；当前已是最小档，建议改用云端答题。"
                                        } else {
                                            "测速 $speed tok/s，低于课堂要求；建议换${smaller.shortName}。"
                                        }
                                }

                                LocalModelBenchmark.SpeedGrade.CRITICAL -> {
                                    val smaller =
                                        LocalLlmModel.entries
                                            .filter { it.sizeBytes < model.sizeBytes }
                                            .filter { localAiRepository.llmModelPath(it.id) != null }
                                            .maxByOrNull { it.sizeBytes }
                                    if (smaller == null) {
                                        _localAiMessage.value =
                                            "测速 $speed tok/s，已慢到无法支撑课堂；当前没有可立即切换的更小模型，建议改用云端答题。"
                                    } else {
                                        settingsRepository.setLocalLlmModelId(smaller.id)
                                        localLlmRuntime.release()
                                        _localBenchmark.value = null
                                        _localAiMessage.value =
                                            "测速 $speed tok/s，已慢到无法支撑课堂；已强制切换到${smaller.shortName}，请再测一次。"
                                    }
                                }
                            }
                        }.onFailure {
                            _localAiMessage.value = "测速失败：${it.message ?: "未知错误"}"
                        }
                } finally {
                    _localBenchmarkRunning.value = false
                }
            }
        }

        fun downloadKnowledgePack(id: String) {
            viewModelScope.launch {
                val pack = KnowledgePack.fromId(id) ?: return@launch
                _localAiMessage.value = "正在下载「${pack.displayName}」…"
                localAiRepository
                    .downloadKnowledgePack(pack)
                    .onSuccess {
                        knowledgeBase.reloadPacks()
                        refreshKnowledgeStats()
                        _localAiMessage.value = "「${pack.displayName}」已加入知识库"
                    }.onFailure {
                        _localAiMessage.value = "知识包下载失败：${it.message ?: "未知错误"}"
                    }
            }
        }

        fun deleteKnowledgePack(id: String) {
            viewModelScope.launch {
                localAiRepository.deleteKnowledgePack(id)
                knowledgeBase.reloadPacks()
                refreshKnowledgeStats()
                _localAiMessage.value = "已移除扩展知识包"
            }
        }

        fun importKnowledgeText(name: String, content: String) {
            viewModelScope.launch {
                knowledgeBase
                    .importText(name, content)
                    .onSuccess {
                        refreshKnowledgeStats()
                        _localAiMessage.value = "已导入「${name}」，本堂课及之后都能检索"
                    }.onFailure {
                        _localAiMessage.value = "导入失败：${it.message ?: "未知错误"}"
                    }
            }
        }

        fun deleteImportedDocument(name: String) {
            viewModelScope.launch {
                knowledgeBase.deleteImported(name)
                refreshKnowledgeStats()
            }
        }

        fun reportLocalAiMessage(message: String) {
            _localAiMessage.value = message
        }

        fun refreshKnowledgeStats() {
            viewModelScope.launch {
                runCatching { knowledgeBase.stats() }
                    .onSuccess { _knowledgeStats.value = it }
                runCatching { knowledgeBase.listImported() }
                    .onSuccess { _importedDocs.value = it }
            }
        }

        private suspend fun prepareSelectedModelIfNeeded() {
            if (!localLlmRuntime.isSupported) {
                _localAiMessage.value = "当前设备不支持本地模型（需要 Android 9+ 且 arm64）"
                return
            }
            val id = settingsRepository.localLlmModelId.first()
            if (localAiRepository.llmModelPath(id) != null) return
            val model = LocalLlmModel.fromId(id)
            if (!model.bundled) {
                _localAiMessage.value = "${model.displayName} 尚未下载，请在下方模型卡片点「下载」"
                return
            }
            _localAiMessage.value = "首次使用，正在从安装包启用 ${model.shortName}…"
            localAiRepository
                .ensureBundledModel(model)
                .onSuccess { _localAiMessage.value = "${model.shortName} 已就绪" }
                .onFailure { _localAiMessage.value = "内置模型启用失败：${it.message}" }
        }

        val allModels: Flow<List<ModelState>> =
            modelManagementUseCase
                .observeAllModels()
                .also { flow ->
                    // allModels Flow 变化时打日志，方便排查
                    viewModelScope.launch {
                        flow.collect { list ->
                            val summary =
                                list.joinToString {
                                    "[${it.modelName}=${it.status.name}@${it.progress} localPath=${it.localPath != null}]"
                                }
                            Log.d(TAG_VM, "[ALL_MODELS] size=${list.size}, data=$summary")
                        }
                    }
                }
        private val _downloadProgressMap = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
        val downloadProgressMap: StateFlow<Map<String, DownloadProgress>> = _downloadProgressMap.asStateFlow()

        private val _downloadError = MutableStateFlow<String?>(null)
        val downloadError: StateFlow<String?> = _downloadError.asStateFlow()

        /** 用户主动取消的模型集合（用于在下载结果返回时不显示"下载失败"错误） */
        private val _cancelledModels = ConcurrentHashMap<String, Boolean>()

        /**
         * 下载 Vosk ASR 模型（30–82 MB zip，解压至 filesDir/models/vosk/<lang>/）。
         * 下载中文模型前检查 Sherpa-ONNX 互斥，存在则提示先删除。
         */
        fun downloadVoskModel(languageCode: String) {
            viewModelScope.launch {
                Log.d(TAG_VM, "[START] downloadVoskModel language=$languageCode")
                _downloadError.value = null

                val modelName = ModelCatalog.voskModelName(languageCode)
                val zipSpec = ModelCatalog.voskZipSpec(languageCode)
                if (zipSpec == null) {
                    _downloadError.value = "不支持的语种: $languageCode"
                    Log.e(TAG_VM, "[FAIL] downloadVoskModel zipSpec为空, lang=$languageCode")
                    return@launch
                }
                val extractDir = modelPreparer.asrModelDir(languageCode).absolutePath
                val totalMb = zipSpec.sizeBytes / 1024 / 1024
                Log.d(
                    TAG_VM,
                    "[INFO] vosk modelName=$modelName, totalSize=${totalMb}MB, extractDir=$extractDir",
                )
                _downloadProgressMap.value = _downloadProgressMap.value + (
                    modelName to
                        DownloadProgress(
                            modelName = modelName,
                            bytesDownloaded = 0L,
                            totalBytes = zipSpec.sizeBytes,
                            speedBytesPerSec = 0L,
                        )
                )
                val result =
                    modelManagementUseCase.downloadAndExtractVosk(
                        modelName = modelName,
                        zipSpec = zipSpec,
                        extractDir = extractDir,
                        onProgress = { progress ->
                            if (progress.bytesDownloaded and 0xFFFFFL == 0L || progress.bytesDownloaded == progress.totalBytes) {
                                Log.v(
                                    TAG_VM,
                                    "[PROGRESS] vosk $languageCode: ${progress.bytesDownloaded}/${progress.totalBytes} (${progress.fraction})",
                                )
                            }
                            _downloadProgressMap.value = _downloadProgressMap.value + (modelName to progress)
                        },
                    )
                Log.d(
                    TAG_VM,
                    "[RESULT] downloadVoskModel $languageCode: success=${result.isSuccess}, ex=${result.exceptionOrNull()?.message}",
                )
                result.onFailure { e ->
                    reportDownloadError(modelName, e, "${languageCode.uppercase()} 模型下载失败")
                }
                _downloadProgressMap.value = _downloadProgressMap.value - modelName
                Log.d(TAG_VM, "[CLEANUP] vosk $languageCode 从 progressMap 移除, 剩余keys=${_downloadProgressMap.value.keys}")
            }
        }

        fun downloadSherpaOnnxModel(modelId: String) {
            viewModelScope.launch {
                Log.d(TAG_VM, "[START] downloadSherpaOnnxModel modelId=$modelId")
                _downloadError.value = null

                val modelName = ModelCatalog.sherpaOnnxModelName(modelId)
                val extractDir = modelPreparer.sherpaOnnxModelDir(modelId).absolutePath
                Log.d(TAG_VM, "[INFO] sherpa modelName=$modelName, extractDir=$extractDir")

                // 分支：若模型声明了 files（多文件直链），走 downloadSherpaOnnxFiles；否则走 tar.bz2
                val fileSpecs = ModelCatalog.sherpaOnnxFileSpecs(modelId)
                if (fileSpecs != null) {
                    // 多文件直链下载（如 X-ASR，无 tar.bz2 直链）
                    val totalBytes = fileSpecs.sumOf { it.sizeBytes }
                    Log.d(TAG_VM, "[INFO] sherpa files=${fileSpecs.size}, totalSize=${totalBytes / 1024 / 1024}MB")
                    _downloadProgressMap.value = _downloadProgressMap.value + (
                        modelName to
                            DownloadProgress(
                                modelName = modelName,
                                bytesDownloaded = 0L,
                                totalBytes = totalBytes,
                                speedBytesPerSec = 0L,
                            )
                    )
                    val result =
                        modelManagementUseCase.downloadSherpaOnnxFiles(
                            modelName = modelName,
                            files = fileSpecs,
                            targetDir = extractDir,
                            onProgress = { progress ->
                                if (progress.bytesDownloaded and 0xFFFFFL == 0L || progress.bytesDownloaded == progress.totalBytes) {
                                    Log.v(
                                        TAG_VM,
                                        "[PROGRESS] sherpa-files $modelId: ${progress.bytesDownloaded}/${progress.totalBytes} (${progress.fraction})",
                                    )
                                }
                                _downloadProgressMap.value = _downloadProgressMap.value + (modelName to progress)
                            },
                        )
                    Log.d(TAG_VM, "[RESULT] sherpa-files $modelId: success=${result.isSuccess}, ex=${result.exceptionOrNull()?.message}")
                    result.onFailure { e ->
                        reportDownloadError(modelName, e, "Sherpa-ONNX 模型下载失败")
                    }
                    _downloadProgressMap.value = _downloadProgressMap.value - modelName
                    Log.d(TAG_VM, "[CLEANUP] sherpa-files $modelId 从 progressMap 移除, 剩余keys=${_downloadProgressMap.value.keys}")
                    return@launch
                }

                // tar.bz2 下载流程（原有逻辑）
                val tarSpec = ModelCatalog.sherpaOnnxTarSpec(modelId)
                if (tarSpec == null) {
                    _downloadError.value = "不支持的 Sherpa-ONNX 模型: $modelId"
                    Log.e(TAG_VM, "[FAIL] sherpa tarSpec为空, modelId=$modelId")
                    return@launch
                }
                Log.d(TAG_VM, "[INFO] sherpa tar size=${tarSpec.sizeBytes / 1024 / 1024}MB, url=${tarSpec.url}")

                _downloadProgressMap.value = _downloadProgressMap.value + (
                    modelName to
                        DownloadProgress(
                            modelName = modelName,
                            bytesDownloaded = 0L,
                            totalBytes = tarSpec.sizeBytes,
                            speedBytesPerSec = 0L,
                        )
                )
                val result =
                    modelManagementUseCase.downloadAndExtractSherpaOnnx(
                        modelName = modelName,
                        tarSpec = tarSpec,
                        extractDir = extractDir,
                        onProgress = { progress ->
                            if (progress.bytesDownloaded and 0xFFFFFL == 0L || progress.bytesDownloaded == progress.totalBytes) {
                                Log.v(
                                    TAG_VM,
                                    "[PROGRESS] sherpa-tar $modelId: ${progress.bytesDownloaded}/${progress.totalBytes} (${progress.fraction})",
                                )
                            }
                            _downloadProgressMap.value = _downloadProgressMap.value + (modelName to progress)
                        },
                    )
                Log.d(TAG_VM, "[RESULT] sherpa-tar $modelId: success=${result.isSuccess}, ex=${result.exceptionOrNull()?.message}")
                result.onFailure { e ->
                    reportDownloadError(modelName, e, "Sherpa-ONNX 模型下载失败")
                }
                _downloadProgressMap.value = _downloadProgressMap.value - modelName
                Log.d(TAG_VM, "[CLEANUP] sherpa-tar $modelId 从 progressMap 移除, 剩余keys=${_downloadProgressMap.value.keys}")
            }
        }

        /** 获取所有支持的 Sherpa-ONNX 模型列表 */
        fun getSherpaOnnxModels(): List<SherpaOnnxModel> = modelPreparer.getSherpaOnnxModels()

        fun deleteModel(name: String) {
            viewModelScope.launch {
                modelManagementUseCase.removeModel(name)
            }
        }

        /** 取消正在进行的模型下载（协作式：仓库下一文件块中断并清理 .part，状态回滚 NOT_EXIST） */
        fun cancelModelDownload(modelName: String) {
            Log.w(TAG_VM, "[CANCEL] cancelModelDownload: $modelName")
            _cancelledModels[modelName] = true
            modelManagementUseCase.cancelDownload(modelName)
            // 立即从进度映射移除，UI 取消按钮即时消失
            _downloadProgressMap.value = _downloadProgressMap.value - modelName
        }

        /**
         * 统一处理下载结果：用户主动取消时不显示"下载失败"错误，仅记录日志。
         */
        private fun reportDownloadError(
            modelName: String,
            e: Throwable,
            label: String,
        ) {
            if (_cancelledModels.remove(modelName) == true) {
                _downloadError.value = null
                Log.i(TAG_VM, "[CANCELLED] $modelName: 下载已被用户取消，不显示错误（${e.message}）")
            } else {
                _downloadError.value = "$label: ${e.message}"
                Log.e(TAG_VM, "[FAIL] $modelName", e)
            }
        }

        suspend fun isModelAvailable(name: String): Boolean = modelManagementUseCase.isModelAvailable(name)

        fun setCloudTranslationProvider(provider: CloudTranslationProvider) {
            viewModelScope.launch { settingsRepository.setCloudTranslationProvider(provider) }
        }

        fun setCloudTranslationApiKey(key: String) {
            viewModelScope.launch { settingsRepository.setCloudTranslationApiKey(key) }
        }

        fun setDisplayMode(mode: DisplayMode) {
            viewModelScope.launch { settingsRepository.setDisplayMode(mode) }
        }

        fun setAccentColorIndex(index: Int) {
            viewModelScope.launch { settingsRepository.setAccentColorIndex(index) }
        }

        fun setBackgroundTransparency(value: Float) {
            viewModelScope.launch { settingsRepository.setBackgroundTransparency(value) }
        }

        fun setFontSize(value: Float) {
            viewModelScope.launch { settingsRepository.setFontSize(value) }
        }

        fun setAudioSource(source: Int) {
            viewModelScope.launch { settingsRepository.setAudioSource(source) }
        }

        fun setOpenAiKey(key: String) {
            viewModelScope.launch { settingsRepository.setOpenAiKey(key) }
        }

        fun setClaudeKey(key: String) {
            viewModelScope.launch { settingsRepository.setClaudeKey(key) }
        }

        fun setOpenAiKeyProvider(provider: String) {
            viewModelScope.launch { settingsRepository.setOpenAiKeyProvider(provider) }
        }

        fun setLlmUrl(url: String) {
            viewModelScope.launch { settingsRepository.setLlmUrl(url) }
        }

        fun setLlmModel(model: String) {
            viewModelScope.launch { settingsRepository.setLlmModel(model) }
        }

        fun setLlmProvider(provider: String) {
            viewModelScope.launch { settingsRepository.setLlmProvider(provider) }
        }

        fun setApiSharedScopes(scopes: String) {
            viewModelScope.launch { settingsRepository.setSharedApiScopes(scopes) }
        }

        fun setCloudAsrBaseUrl(url: String) {
            viewModelScope.launch { settingsRepository.setCloudAsrBaseUrl(url) }
        }

        fun setCloudAsrApiKey(key: String) {
            viewModelScope.launch { settingsRepository.setCloudAsrApiKey(key) }
        }

        fun setCloudAsrModel(model: String) {
            viewModelScope.launch { settingsRepository.setCloudAsrModel(model) }
        }

        fun setDefaultCourseName(name: String) {
            viewModelScope.launch { settingsRepository.setDefaultCourseName(name) }
        }

        fun setKeepAudioByDefault(keep: Boolean) {
            viewModelScope.launch { settingsRepository.setKeepAudioByDefault(keep) }
        }

        /**
         * 从当前服务商 API 拉取可用模型列表（GET {baseUrl}/models）。
         * apiKey/apiUrl 使用设置页当前输入值（允许用户未保存即预览）。
         * 失败返回 Result.failure，由 UI 层回退到预设清单。
         */
        suspend fun fetchLlmModels(
            provider: LLMProvider,
            baseUrl: String,
            apiKey: String,
        ): Result<List<String>> = llmClient.fetchModels(provider, baseUrl, apiKey)

        fun setShowOnboarding(show: Boolean) {
            viewModelScope.launch { settingsRepository.setShowOnboarding(show) }
        }

        fun setInterfaceLanguage(language: String) {
            viewModelScope.launch { settingsRepository.setInterfaceLanguage(language) }
        }

        private companion object {
            private const val TAG_VM = "SettingsViewModel"
        }
    }
