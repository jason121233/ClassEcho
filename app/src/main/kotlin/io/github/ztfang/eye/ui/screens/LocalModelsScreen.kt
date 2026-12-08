package io.github.ztfang.eye.ui.screens

import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ztfang.eye.R
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.AsrRoutingTable
import io.github.ztfang.eye.domain.model.ImportedDocument
import io.github.ztfang.eye.domain.model.KnowledgeBaseStats
import io.github.ztfang.eye.domain.model.KnowledgeCategory
import io.github.ztfang.eye.domain.model.KnowledgePack
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.domain.model.ModelCatalog
import io.github.ztfang.eye.domain.model.ModelState
import io.github.ztfang.eye.domain.model.ModelStatus
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.domain.model.VoskLanguage
import io.github.ztfang.eye.domain.repository.LocalAssetState
import io.github.ztfang.eye.engine.qa.LocalLlmRuntimeState
import io.github.ztfang.eye.engine.qa.LocalModelBenchmark
import io.github.ztfang.eye.ui.components.AiSourceSelector
import io.github.ztfang.eye.ui.theme.Dimens
import io.github.ztfang.eye.viewmodel.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** Sherpa-ONNX 覆盖的语言代码集合（Vosk 下载列表中不再显示）。
 *
 *  包含：
 *  - X-ASR 覆盖：zh, en（Nemotron 列表中已含）
 *  - Nemotron 3.5 覆盖：ready + broad 共 28 种语言
 *  - BN Vosk 覆盖：bn
 *
 *  注意：en-in（印度英语）是 Vosk 独有变体，Sherpa-ONNX 无对应模型，保留在 Vosk 列表。
 *  使用精确匹配（非 substringBefore），避免误过滤 en-in 等变体。
 */
private val SHERPA_COVERED_LANGS: Set<String> = AsrRoutingTable.sherpaCoveredLanguages

/** LocalModelsScreen UI 层日志标签 */
private const val TAG_UI = "LocalModelsScreen"

/** 待确认删除的模型：仓库模型名 + 展示标题 + 体积文案 */
private data class PendingDelete(
    val modelName: String,
    val title: String,
    val sizeText: String,
)

/**
 * 本地模型页的三级分类。
 *
 * 一级 = 整个设置页；二级 = 本页（[LocalModelsScreen] 且 section == null，只列三个分类入口）；
 * 三级 = 分类内的具体条目：答题模型（本地大模型）/ 语音识别（Sherpa-ONNX、Vosk）/ 知识库（基础库、讲义、扩展包）。
 */
enum class LocalModelsSection(
    val title: String,
    val route: String,
) {
    ANSWER("答题模型", "local_models/answer"),
    ASR("语音识别", "local_models/asr"),
    KNOWLEDGE("知识库", "local_models/knowledge"),
}

/**
 * 本地模型设置页。
 *
 * [section] 为 null 时是二级「分类总览」：只放三张分类卡片，不再把十几张模型卡平铺在一页里；
 * 否则渲染该分类的三级页面。下载 ViewModel 一律挂在 Activity 上，在分类之间来回切换不会中断下载。
 */
@Composable
fun LocalModelsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    section: LocalModelsSection? = null,
    onOpenSection: (LocalModelsSection) -> Unit = {},
) {
    // 关键：下载 ViewModel 必须挂在 Activity 上，而不是下载页的 NavBackStackEntry。
    // 否则用户一返回，viewModelScope 被取消，6xx MB 的模型下载立即中断。
    // 用 LocalActivity 取宿主 Activity（LocalContext 不一定是 Activity，直接强转会在
    // 预览/多窗口等非 Activity 宿主下抛 ClassCastException）。
    val activity =
        checkNotNull(LocalActivity.current) { "LocalModelsScreen 必须挂在 ComponentActivity 上" }
            as ViewModelStoreOwner
    val settingsViewModel: SettingsViewModel = hiltViewModel(viewModelStoreOwner = activity)
    val allModels by settingsViewModel.allModels.collectAsStateWithLifecycle(emptyList())
    val downloadProgressMap by settingsViewModel.downloadProgressMap.collectAsStateWithLifecycle(emptyMap())
    val aiBackend by settingsViewModel.aiBackend.collectAsStateWithLifecycle(initialValue = AiBackend.CLOUD)
    val localLlmModelId by settingsViewModel.localLlmModelId.collectAsStateWithLifecycle(initialValue = LocalLlmModel.DEFAULT.id)
    val localFallbackEnabled by settingsViewModel.localCloudFallbackEnabled.collectAsStateWithLifecycle(initialValue = true)
    val localFallbackThreshold by settingsViewModel.localFallbackThreshold.collectAsStateWithLifecycle(initialValue = 0.55f)
    val localAsrCorrectionEnabled by settingsViewModel.localAsrCorrectionEnabled.collectAsStateWithLifecycle(initialValue = true)
    val cloudConfigReady by settingsViewModel.isLlmConfigReady.collectAsStateWithLifecycle(initialValue = false)
    val localLlmStates by settingsViewModel.localLlmStates.collectAsStateWithLifecycle()
    val knowledgePackStates by settingsViewModel.knowledgePackStates.collectAsStateWithLifecycle()
    val localRuntimeState by settingsViewModel.localRuntimeState.collectAsStateWithLifecycle()
    val knowledgeStats by settingsViewModel.knowledgeStats.collectAsStateWithLifecycle()
    val importedDocs by settingsViewModel.importedDocs.collectAsStateWithLifecycle()
    val localAiMessage by settingsViewModel.localAiMessage.collectAsStateWithLifecycle()
    val localBenchmark by settingsViewModel.localBenchmark.collectAsStateWithLifecycle()
    val localBenchmarkRunning by settingsViewModel.localBenchmarkRunning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val importDocument =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val loaded =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val name =
                                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                    ?.use { cursor ->
                                        if (cursor.moveToFirst()) cursor.getString(0) else null
                                    } ?: "导入讲义"
                            val text =
                                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                                    val sb = StringBuilder()
                                    val buffer = CharArray(16 * 1024)
                                    while (true) {
                                        val read = reader.read(buffer)
                                        if (read < 0) break
                                        sb.append(buffer, 0, read)
                                        if (sb.length > 1_000_000) error("文件超过 1MB，请拆分后再导入")
                                    }
                                    sb.toString()
                                } ?: error("无法读取该文件")
                            name to text
                        }
                    }
                loaded
                    .onSuccess { (name, text) -> settingsViewModel.importKnowledgeText(name, text) }
                    .onFailure { settingsViewModel.reportLocalAiMessage("读取失败：${it.message ?: "无法读取该文件"}") }
            }
        }

    // 删除是破坏性操作（模型最大 685MB），先弹确认再执行
    var pendingDelete by remember { mutableStateOf<PendingDelete?>(null) }

    // 监听变化打日志（UI层可观测性，方便定位按钮不显示问题）
    androidx.compose.runtime.LaunchedEffect(allModels, downloadProgressMap) {
        val summary =
            allModels.joinToString {
                "[${it.modelName}=${it.status.name}@${it.progress} localPathExists=${it.localPath?.let { p ->
                    java.io.File(p).exists()
                }}]"
            }
        Log.d(TAG_UI, "[UI_STATE] allModels=${allModels.size}: $summary")
        Log.d(
            TAG_UI,
            "[UI_STATE] downloadProgressMap=${downloadProgressMap.size}: ${downloadProgressMap.keys.joinToString {
                "$it=${downloadProgressMap[it]?.fraction}"
            }}",
        )
    }

    // Vosk 列表仅保留 Sherpa-ONNX 未覆盖的语言（精确匹配，保留 en-in 等变体）
    val voskLanguages =
        remember {
            VoskLanguage.getAll().filter { it.code !in SHERPA_COVERED_LANGS }
        }
    // 模型顺序：中英文 → 多语种 → 孟加拉语
    val sherpaOnnxModels =
        remember {
            settingsViewModel.getSherpaOnnxModels().sortedWith(
                compareBy {
                    when (it) {
                        SherpaOnnxModel.X_ASR_ZH_EN_960MS -> 0
                        SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8 -> 1
                        SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8 -> 2
                        SherpaOnnxModel.BN_VOSK_2026_02_09 -> 3
                    }
                },
            )
        }

    // 二级总览卡片上的一句话状态：让用户不进三级页也能看到各类当前的启用情况
    val selectedModel = LocalLlmModel.fromId(localLlmModelId)
    val selectedInstalled = localLlmStates[localLlmModelId]?.installed == true
    val answerSummary =
        when (val runtimeState = localRuntimeState) {
            is LocalLlmRuntimeState.Ready -> "已加载 ${selectedModel.shortName}"
            is LocalLlmRuntimeState.Loading -> "正在加载 ${selectedModel.shortName}…"
            is LocalLlmRuntimeState.Error -> "加载失败，点进去查看"
            LocalLlmRuntimeState.Unsupported -> "本机不支持本地模型"
            LocalLlmRuntimeState.Idle ->
                if (selectedInstalled) "已启用 ${selectedModel.shortName}" else "尚未启用，0.5B / 1.5B 已内置"
        } + " · 来源：" + aiBackend.displayName
    val bundledAsrCount = sherpaOnnxModels.count { it == SherpaOnnxModel.X_ASR_ZH_EN_960MS || it == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8 }
    val downloadedAsrCount =
        sherpaOnnxModels.count { model ->
            allModels.find { it.modelName == ModelCatalog.sherpaOnnxModelName(model.modelId) }.isAvailable()
        } + voskLanguages.count { lang ->
            allModels.find { it.modelName == ModelCatalog.voskModelName(lang.code) }.isAvailable()
        }
    val asrSummary = "内置 $bundledAsrCount 个 · 已下载 $downloadedAsrCount 个 · ${voskLanguages.size} 种语言可选"
    val installedPackCount = KnowledgePack.entries.count { knowledgePackStates[it.id]?.installed == true }
    val knowledgeSummary = "知识包 $installedPackCount / ${KnowledgePack.entries.size} · 讲义 ${importedDocs.size} 份"

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        // 顶部栏：圆形玻璃返回按钮 + 标题（三级页标题换成分类名）
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(Dimens.PersonalizationTopBarHeight)
                    .padding(horizontal = Dimens.SpaceXs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(Dimens.TopAppBarIconBox)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.personalization_back_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(Dimens.SpaceSm))
            Text(
                text = section?.title ?: stringResource(R.string.settings_row_local),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Spacer(modifier = Modifier.height(Dimens.SpaceSm))

        when (section) {
            // ---------- 二级：分类总览 ----------
            null ->
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = Dimens.ScreenPaddingH),
                    contentPadding = PaddingValues(bottom = Dimens.SpaceLg),
                ) {
                    item(key = "overview") {
                        LocalModelsOverview(
                            answerSummary = answerSummary,
                            asrSummary = asrSummary,
                            knowledgeSummary = knowledgeSummary,
                            onOpen = onOpenSection,
                        )
                    }
                }

            // ---------- 三级：答题模型 ----------
            LocalModelsSection.ANSWER ->
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = Dimens.ScreenPaddingH),
                    contentPadding = PaddingValues(bottom = Dimens.SpaceLg),
                ) {
                    item(key = "answer") {
                        LocalAnswerSection(
                            aiBackend = aiBackend,
                            selectedModelId = localLlmModelId,
                            fallbackEnabled = localFallbackEnabled,
                            fallbackThreshold = localFallbackThreshold,
                            cloudConfigReady = cloudConfigReady,
                            modelStates = localLlmStates,
                            runtimeState = localRuntimeState,
                            message = localAiMessage,
                            benchmark = localBenchmark,
                            benchmarkRunning = localBenchmarkRunning,
                            onSelectBackend = settingsViewModel::selectAiBackend,
                            onFallbackEnabledChange = settingsViewModel::setLocalCloudFallbackEnabled,
                            onFallbackThresholdChange = settingsViewModel::setLocalFallbackThreshold,
                            onSelectModel = settingsViewModel::selectLocalLlmModel,
                            onPrepareModel = settingsViewModel::prepareLocalModel,
                            onCancelModel = settingsViewModel::cancelLocalModel,
                            onDeleteModel = settingsViewModel::deleteLocalModel,
                            onUnloadModel = settingsViewModel::unloadLocalModel,
                            onTestModel = settingsViewModel::testLocalModel,
                        )
                    }
                }

            // ---------- 三级：语音识别 ----------
            LocalModelsSection.ASR -> {
                // 网络提示：多语种模型需访问 HuggingFace
                Surface(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Dimens.ScreenPaddingH),
                    shape = RoundedCornerShape(Dimens.CornerMd),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = Dimens.SpaceMd, vertical = Dimens.SpaceSm),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "中英文与多语种模型已直接内置在安装包中：首次启动会在本机自动解压，无需下载、也不需要联网。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "其余语言模型仍可下载；离开本页或返回设置不会中断，再次进入可查看进度。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Dimens.SpaceSm))

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Dimens.ScreenPaddingH)
                            .weight(1f),
                    contentPadding = PaddingValues(bottom = Dimens.SpaceLg),
                ) {
                    item(key = "asr_correction") {
                        // 用本地大模型给识别结果做上下文纠错：属于语音识别的一环，放在这里而不是答题模型页
                        LocalAsrCorrectionCard(
                            enabled = localAsrCorrectionEnabled,
                            modelReady = localRuntimeState !is LocalLlmRuntimeState.Unsupported && selectedInstalled,
                            runtimeState = localRuntimeState,
                            onEnabledChange = settingsViewModel::setLocalAsrCorrectionEnabled,
                        )
                    }

                    // Sherpa-ONNX 系列模型
                    items(sherpaOnnxModels) { model ->
                        val modelName = ModelCatalog.sherpaOnnxModelName(model.modelId)
                        val modelState = allModels.find { it.modelName == modelName }
                        val isDownloaded = modelState.isAvailable()
                        val isDownloading = modelState.isInProgress() || downloadProgressMap.containsKey(modelName)
                        val progress =
                            downloadProgressMap[modelName]?.fraction ?: modelState?.progress ?: 0f

                        // 关键UI判断日志（SideEffect：每次组合成功后执行）
                        androidx.compose.runtime.SideEffect {
                            Log.d(TAG_UI, "[UI_SHERPA] ${model.modelId.take(30)}...: modelName=$modelName")
                            Log.d(
                                TAG_UI,
                                "    allModels中是否存在=${modelState != null}" +
                                    " status=${modelState?.status?.name} progress=${modelState?.progress}" +
                                    " localPath=${modelState?.localPath}" +
                                    " localPath.exists=${modelState?.localPath?.let { File(it).exists() }}",
                            )
                            Log.d(TAG_UI, "    计算结果: isDownloaded=$isDownloaded  isDownloading=$isDownloading  progress=$progress")
                        }

                        // 每个模型独立配色：X-ASR 青绿、Nemotron NVIDIA绿、BN 橙黄
                        val (accentStart, accentEnd) =
                            when (model) {
                                SherpaOnnxModel.X_ASR_ZH_EN_960MS ->
                                    Color(0xFF4DD0E1) to Color(0xFF81C784)
                                SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8 ->
                                    Color(0xFFFF8A65) to Color(0xFFE53935)
                                SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8 ->
                                    Color(0xFF76B900) to Color(0xFF4CAF50)
                                SherpaOnnxModel.BN_VOSK_2026_02_09 ->
                                    Color(0xFFFFB74D) to Color(0xFFFF8A65)
                            }
                        // 标题国际化：X-ASR / FireRed / Nemotron 走 strings.xml，BN 用原生孟加拉文
                        val modelTitle =
                            when (model) {
                                SherpaOnnxModel.X_ASR_ZH_EN_960MS ->
                                    stringResource(R.string.local_model_x_asr_name)
                                SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8 ->
                                    stringResource(R.string.local_model_firered_name)
                                SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8 ->
                                    stringResource(R.string.local_model_nemotron_name)
                                else -> model.displayName
                            }
                        // 副标题说明该模型负责的语种，避免用户下错（多语种不覆盖中英文）
                        val modelSubtitle =
                            when (model) {
                                SherpaOnnxModel.X_ASR_ZH_EN_960MS ->
                                    stringResource(R.string.local_model_subtitle_x_asr)
                                SherpaOnnxModel.FIRE_RED_ASR2_CTC_INT8 ->
                                    stringResource(R.string.local_model_subtitle_firered)
                                SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8 ->
                                    stringResource(R.string.local_model_subtitle_nemotron)
                                SherpaOnnxModel.BN_VOSK_2026_02_09 ->
                                    stringResource(R.string.local_model_subtitle_bn)
                            }
                        val sizeText = "${(model.sizeBytes / 1024 / 1024)} MB"
                        val isBundled =
                            model == SherpaOnnxModel.X_ASR_ZH_EN_960MS ||
                                model == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8
                        ModelRowItem(
                            title = modelTitle,
                            size = sizeText,
                            subtitle = modelSubtitle,
                            accentStart = accentStart,
                            accentEnd = accentEnd,
                            downloaded = isDownloaded,
                            downloading = isDownloading,
                            bundled = isBundled,
                            progress = progress,
                            onDownload = { settingsViewModel.downloadSherpaOnnxModel(model.modelId) },
                            onCancel = { settingsViewModel.cancelModelDownload(modelName) },
                            onDelete = { pendingDelete = PendingDelete(modelName, modelTitle, sizeText) },
                        )
                    }

                    // Vosk 系列
                    items(voskLanguages) { lang ->
                        val modelName = ModelCatalog.voskModelName(lang.code)
                        val modelState = allModels.find { it.modelName == modelName }
                        val isDownloaded = modelState.isAvailable()
                        val isDownloading = modelState.isInProgress() || downloadProgressMap.containsKey(modelName)
                        val progress =
                            downloadProgressMap[modelName]?.fraction ?: modelState?.progress ?: 0f

                        // Vosk UI判断日志（SideEffect：每次组合成功后执行）
                        androidx.compose.runtime.SideEffect {
                            Log.d(TAG_UI, "[UI_VOSK] ${lang.code}: modelName=$modelName")
                            Log.d(
                                TAG_UI,
                                "    allModels中是否存在=${modelState != null}" +
                                    " status=${modelState?.status?.name} progress=${modelState?.progress}" +
                                    " localPath=${modelState?.localPath}" +
                                    " localPath.exists=${modelState?.localPath?.let { File(it).exists() }}",
                            )
                            Log.d(TAG_UI, "    计算结果: isDownloaded=$isDownloaded  isDownloading=$isDownloading  progress=$progress")
                        }

                        val sizeText = "${(lang.sizeBytes / 1024 / 1024)} MB"
                        ModelRowItem(
                            title = lang.displayName,
                            size = sizeText,
                            accentStart = voskAccentStart(lang.code),
                            accentEnd = voskAccentEnd(lang.code),
                            downloaded = isDownloaded,
                            downloading = isDownloading,
                            progress = progress,
                            onDownload = { settingsViewModel.downloadVoskModel(lang.code) },
                            onCancel = { settingsViewModel.cancelModelDownload(modelName) },
                            onDelete = { pendingDelete = PendingDelete(modelName, lang.displayName, sizeText) },
                        )
                    }
                }
            }

            // ---------- 三级：知识库 ----------
            LocalModelsSection.KNOWLEDGE ->
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Dimens.SpaceSm),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = Dimens.ScreenPaddingH),
                    contentPadding = PaddingValues(bottom = Dimens.SpaceLg),
                ) {
                    item(key = "knowledge") {
                        LocalKnowledgeSection(
                            packStates = knowledgePackStates,
                            stats = knowledgeStats,
                            importedDocs = importedDocs,
                            onImport = {
                                importDocument.launch(arrayOf("text/plain", "text/markdown", "text/x-markdown", "application/octet-stream"))
                            },
                            onDeleteImported = settingsViewModel::deleteImportedDocument,
                            onDownloadPack = settingsViewModel::downloadKnowledgePack,
                            onCancelPack = settingsViewModel::cancelLocalModel,
                            onDeletePack = settingsViewModel::deleteKnowledgePack,
                        )
                    }
                }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(text = stringResource(R.string.local_model_delete_title)) },
            text = {
                Text(
                    text =
                        stringResource(
                            R.string.local_model_delete_msg,
                            target.title,
                            target.sizeText,
                        ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    settingsViewModel.deleteModel(target.modelName)
                    pendingDelete = null
                }) {
                    Text(text = stringResource(R.string.local_model_action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/** 二级页：三张分类卡片，每张卡片一句话说明当前状态，点进去才是具体条目。 */
@Composable
private fun LocalModelsOverview(
    answerSummary: String,
    asrSummary: String,
    knowledgeSummary: String,
    onOpen: (LocalModelsSection) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "本地 AI · 离线答题",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            "模型和知识库都存在手机里。按下面三类分别管理：答题模型决定课堂答题用哪个本地大模型，语音识别决定离线转写用哪个语种，知识库决定答题时能检索哪些资料。离开页面不会中断下载。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
        CategoryCard(
            title = LocalModelsSection.ANSWER.title,
            subtitle = answerSummary,
            icon = Icons.Filled.Psychology,
            accentStart = Color(0xFF4DD0E1),
            accentEnd = Color(0xFF0E93A6),
        ) { onOpen(LocalModelsSection.ANSWER) }
        CategoryCard(
            title = LocalModelsSection.ASR.title,
            subtitle = asrSummary,
            icon = Icons.Filled.Mic,
            accentStart = Color(0xFFFF8A65),
            accentEnd = Color(0xFFE53935),
        ) { onOpen(LocalModelsSection.ASR) }
        CategoryCard(
            title = LocalModelsSection.KNOWLEDGE.title,
            subtitle = knowledgeSummary,
            icon = Icons.Filled.Book,
            accentStart = Color(0xFF9CCC65),
            accentEnd = Color(0xFF4CAF50),
        ) { onOpen(LocalModelsSection.KNOWLEDGE) }
    }
}

/** 分类入口卡片：渐变圆底图标 + 标题 + 一行状态 + 右侧箭头，整卡可点。 */
@Composable
private fun CategoryCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentStart: Color,
    accentEnd: Color,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(Dimens.CornerLg),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accentStart, accentEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            )
        }
    }
}

/** 三级页：答题模型。AI 来源切换、云端兜底、运行时状态、全部本地大模型。 */
@Composable
private fun LocalAnswerSection(
    aiBackend: AiBackend,
    selectedModelId: String,
    fallbackEnabled: Boolean,
    fallbackThreshold: Float,
    cloudConfigReady: Boolean,
    modelStates: Map<String, LocalAssetState>,
    runtimeState: LocalLlmRuntimeState,
    message: String?,
    benchmark: LocalModelBenchmark?,
    benchmarkRunning: Boolean,
    onSelectBackend: (AiBackend) -> Unit,
    onFallbackEnabledChange: (Boolean) -> Unit,
    onFallbackThresholdChange: (Float) -> Unit,
    onSelectModel: (String) -> Unit,
    onPrepareModel: (String) -> Unit,
    onCancelModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onUnloadModel: () -> Unit,
    onTestModel: () -> Unit,
) {
    val localSupported = runtimeState !is LocalLlmRuntimeState.Unsupported
    val selectedModel = LocalLlmModel.fromId(selectedModelId)
    val selectedInstalled = modelStates[selectedModelId]?.installed == true
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "选择「本地模型」后，课堂答题不联网、不产生 API 费用；总结/翻译仍走云端。本地模型答不准时可自动回退到云端。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        Surface(
            shape = RoundedCornerShape(Dimens.CornerLg),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AiSourceSelector(
                    selected = aiBackend,
                    localSupported = localSupported,
                    onSelect = onSelectBackend,
                )
                LocalFallbackCard(
                    enabled = fallbackEnabled,
                    threshold = fallbackThreshold,
                    cloudConfigReady = cloudConfigReady,
                    onEnabledChange = onFallbackEnabledChange,
                    onThresholdChange = onFallbackThresholdChange,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text =
                            when (runtimeState) {
                                is LocalLlmRuntimeState.Ready -> "已加载：${selectedModel.shortName}"
                                is LocalLlmRuntimeState.Loading -> "正在加载 ${selectedModel.shortName}…"
                                is LocalLlmRuntimeState.Error -> "加载失败：${runtimeState.message}"
                                LocalLlmRuntimeState.Unsupported -> "本机不支持本地模型"
                                LocalLlmRuntimeState.Idle ->
                                    if (selectedInstalled) "已启用：${selectedModel.shortName}" else "尚未启用本地模型"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            when (runtimeState) {
                                is LocalLlmRuntimeState.Error -> MaterialTheme.colorScheme.error
                                is LocalLlmRuntimeState.Ready -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.weight(1f),
                    )
                    if (runtimeState is LocalLlmRuntimeState.Ready) {
                        TextButton(onClick = onUnloadModel) { Text("释放内存") }
                    }
                    if (localSupported && runtimeState !is LocalLlmRuntimeState.Loading) {
                        TextButton(
                            onClick = onTestModel,
                            enabled = !benchmarkRunning,
                        ) {
                            Text(if (benchmarkRunning) "测速中…" else "测试速度")
                        }
                    }
                }
                if (!message.isNullOrBlank()) {
                    Text(
                        message,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (message.contains("失败") || message.contains("不支持")) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        lineHeight = 16.sp,
                    )
                }
                if (benchmark != null) {
                    LocalBenchmarkResultCard(
                        benchmark = benchmark,
                        selectedModel = selectedModel,
                        modelStates = modelStates,
                    )
                }
            }
        }

        Text(
            "答题模型 · 全部可选",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        LocalLlmModel.entries.forEach { model ->
            val state = modelStates[model.id] ?: LocalAssetState(model.id)
            LocalLlmModelCard(
                model = model,
                state = state,
                selected = model.id == selectedModelId,
                onSelect = { onSelectModel(model.id) },
                onPrepare = { onPrepareModel(model.id) },
                onCancel = { onCancelModel(model.id) },
                onDelete = { onDeleteModel(model.id) },
            )
        }
        Text(
            // 全量版内置 0.5B+1.5B，精简版只有 0.5B —— 这句话必须跟着安装包里的实际内容走
            run {
                val bundledIds = LocalLlmModel.entries.filter { it.bundled }
                if (bundledIds.isEmpty()) {
                    "未内置答题模型，需要先下载。"
                } else {
                    val names = bundledIds.joinToString(" / ") { it.shortName }
                    "已内置 $names；其他档位按需下载。"
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
        Spacer(Modifier.height(4.dp))
    }
}

/** 固定长对话测速结果：只展示指标和结论，不把测试输出正文塞进设置页。 */
@Composable
private fun LocalBenchmarkResultCard(
    benchmark: LocalModelBenchmark,
    selectedModel: LocalLlmModel,
    modelStates: Map<String, LocalAssetState>,
) {
    val grade = benchmark.grade
    val accent =
        when (grade) {
            LocalModelBenchmark.SpeedGrade.FAST -> Color(0xFF1B9E62)
            LocalModelBenchmark.SpeedGrade.OK -> Color(0xFF0E93A6)
            LocalModelBenchmark.SpeedGrade.SLOW -> Color(0xFFE8890C)
            LocalModelBenchmark.SpeedGrade.CRITICAL -> Color(0xFFE53935)
        }
    val title =
        when (grade) {
            LocalModelBenchmark.SpeedGrade.FAST -> "远快于课堂要求"
            LocalModelBenchmark.SpeedGrade.OK -> "达到课堂要求"
            LocalModelBenchmark.SpeedGrade.SLOW -> "慢于课堂要求"
            LocalModelBenchmark.SpeedGrade.CRITICAL -> "超出可接受范围"
        }
    val larger = LocalLlmModel.entries.firstOrNull { it.sizeBytes > selectedModel.sizeBytes }
    val smaller = LocalLlmModel.entries.lastOrNull { it.sizeBytes < selectedModel.sizeBytes }
    val smallerInstalled =
        LocalLlmModel.entries
            .filter { it.sizeBytes < selectedModel.sizeBytes && modelStates[it.id]?.installed == true }
            .maxByOrNull { it.sizeBytes }
    val recommendation =
        when (grade) {
            LocalModelBenchmark.SpeedGrade.FAST ->
                if (larger == null) {
                    "当前已是最大档，保持即可；不强制切换。"
                } else {
                    "可以试试${larger.shortName}，不强制切换。"
                }

            LocalModelBenchmark.SpeedGrade.OK -> "保持当前档位即可。"
            LocalModelBenchmark.SpeedGrade.SLOW ->
                if (smaller == null) {
                    "当前已是最小档，建议改用云端答题。"
                } else {
                    "建议换${smaller.shortName}，不强制切换。"
                }

            LocalModelBenchmark.SpeedGrade.CRITICAL ->
                if (smallerInstalled == null) {
                    "当前没有可立即切换的更小模型，建议改用云端答题。"
                } else {
                    "已触发强制降档到${smallerInstalled.shortName}。"
                }
        }
    Surface(
        shape = RoundedCornerShape(Dimens.CornerMd),
        color = accent.copy(alpha = 0.075f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "本地测速",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "%.1f tok/s".format(benchmark.tokensPerSecond),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            Text(
                "${benchmark.modelName} · 生成 ${benchmark.completionTokens} token · ${"%.1f".format(benchmark.predictedMs / 1000.0)} 秒",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            Text(
                recommendation,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )
            Text(
                "固定长对话 1.1k 字 · 只计生成阶段，不含模型加载",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
}

/** 三级页：知识库。基础库 + 导入讲义 + 按学科筛选的扩展知识包。 */
@Composable
private fun LocalKnowledgeSection(
    packStates: Map<String, LocalAssetState>,
    stats: KnowledgeBaseStats,
    importedDocs: List<ImportedDocument>,
    onImport: () -> Unit,
    onDeleteImported: (String) -> Unit,
    onDownloadPack: (String) -> Unit,
    onCancelPack: (String) -> Unit,
    onDeletePack: (String) -> Unit,
) {
    var selectedPackCategory by remember { mutableStateOf<KnowledgeCategory?>(null) }
    val packsByCategory = remember { KnowledgePack.entries.groupBy { it.category } }
    val installedPackCount = KnowledgePack.entries.count { packStates[it.id]?.installed == true }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "内置基础资料；讲义可导入纯文本，一起参与答题检索。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        BasicKnowledgeCard(
            stats = stats,
            importedDocs = importedDocs,
            onImport = onImport,
            onDeleteImported = onDeleteImported,
        )

        Text(
            "扩展知识库 · 可选启用",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            "已启用 $installedPackCount / ${KnowledgePack.entries.size} 个。启用后参与检索。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = selectedPackCategory == null,
                onClick = { selectedPackCategory = null },
                label = { Text("全部 ${KnowledgePack.entries.size}") },
            )
            KnowledgeCategory.entries.forEach { category ->
                val count = packsByCategory[category]?.size ?: 0
                if (count == 0) return@forEach
                FilterChip(
                    selected = selectedPackCategory == category,
                    onClick = { selectedPackCategory = if (selectedPackCategory == category) null else category },
                    label = { Text("${category.displayName} $count") },
                )
            }
        }
        KnowledgeCategory.entries.forEach { category ->
            if (selectedPackCategory != null && selectedPackCategory != category) return@forEach
            val packs = packsByCategory[category].orEmpty()
            if (packs.isEmpty()) return@forEach
            Text(
                category.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            packs.forEach { pack ->
                val state = packStates[pack.id] ?: LocalAssetState(pack.id)
                KnowledgePackCard(
                    pack = pack,
                    state = state,
                    onDownload = { onDownloadPack(pack.id) },
                    onCancel = { onCancelPack(pack.id) },
                    onDelete = { onDeletePack(pack.id) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun LocalAsrCorrectionCard(
    enabled: Boolean,
    modelReady: Boolean,
    runtimeState: LocalLlmRuntimeState,
    onEnabledChange: (Boolean) -> Unit,
) {
    val supported = runtimeState !is LocalLlmRuntimeState.Unsupported
    Surface(
        shape = RoundedCornerShape(Dimens.CornerMd),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "语音识别智能纠错",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "成句后用本地模型结合前文修正同音字、专业术语和标点；只改错，不改意思、不扩写。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = supported,
                )
            }
            when {
                !supported -> Text(
                    "本机不支持本地模型，纠错不可用。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
                !modelReady -> Text(
                    "先到「答题模型」页启用一个本地模型，并点那里的「测试」加载。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
                runtimeState is LocalLlmRuntimeState.Ready -> Text(
                    "已加载：${runtimeState.modelId}。字幕先显示原始识别，校对完成后替换。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                else -> Text(
                    "模型已启用但还没加载；到「答题模型」页点「测试」加载后生效。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LocalFallbackCard(
    enabled: Boolean,
    threshold: Float,
    cloudConfigReady: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(Dimens.CornerMd),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "本地不确定时云端补答",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (cloudConfigReady) {
                            "本地把握低于阈值、明确说“不确定”或加载失败时，自动调一次云端 API。"
                        } else {
                            "未配置云端 API Key，补答暂不可用；现在会保留本地答案。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (cloudConfigReady) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    )
                }
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            if (enabled) {
                var sliderValue by remember(threshold) { mutableStateOf(threshold) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "触发阈值",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${(sliderValue * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = ((it * 20f).roundToInt() / 20f).coerceIn(0.30f, 0.90f) },
                    onValueChangeFinished = { onThresholdChange(sliderValue) },
                    valueRange = 0.30f..0.90f,
                    steps = 11,
                )
                Text(
                    "本地自评低于该分数就转云端；调高会更常补答，调低更省钱。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "已关闭：保持完全离线，不确定时直接显示本地答案和低把握标记。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LocalLlmModelCard(
    model: LocalLlmModel,
    state: LocalAssetState,
    selected: Boolean,
    onSelect: () -> Unit,
    onPrepare: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(Dimens.CornerLg),
        color =
            if (selected) {
                primary.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            },
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, primary.copy(alpha = 0.55f)) else null,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (selected) primary else Color.Transparent)
                            .border(
                                1.5.dp,
                                if (selected) primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                CircleShape,
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        // 「默认」跟着当前安装包实际可用的档位走：全量版是 1.5B，精简版是 0.5B
                        if (model == LocalLlmModel.DEFAULT) "${model.displayName}（默认）" else model.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "${model.sizeMb} MB · 建议 ${model.recommendedRamGb}GB+ 内存" +
                            if (model.bundled) " · 安装包内置，不耗流量" else " · 需下载",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    state.downloading ->
                        TextButton(onClick = onCancel) { Text("取消") }
                    state.installed ->
                        Text(
                            if (selected) "使用中" else "已就绪",
                            style = MaterialTheme.typography.labelMedium,
                            color = primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    else ->
                        TextButton(onClick = onPrepare) {
                            Text(if (model.bundled) "释放到本机" else "下载")
                        }
                }
            }
            Text(
                model.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp,
            )
            if (state.downloading) {
                Text(
                    if (model.bundled) "正在从安装包释放到本机（不耗流量）" else "正在下载…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)),
                        color = primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (!state.error.isNullOrBlank()) {
                Text(
                    "失败：${state.error}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.installed && !state.downloading) {
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDelete) {
                        Text("删除", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BasicKnowledgeCard(
    stats: KnowledgeBaseStats,
    importedDocs: List<ImportedDocument>,
    onImport: () -> Unit,
    onDeleteImported: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(Dimens.CornerLg),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "基础知识库 · 已内置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onImport) { Text("导入讲义") }
            }
            Text(
                "内置 ${stats.builtinEntries} 条 · 本堂课 ${stats.sessionChunks} 段 · " +
                    "导入 ${stats.importedDocuments} 份 · 扩展 ${stats.packEntries} 条",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "自动收录本堂实时稿，答题时按关键词回查更早讲过的内容；支持导入 .txt / .md 讲义（单份 ≤1MB）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp,
            )
            importedDocs.forEach { doc ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(doc.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${doc.chars} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDeleteImported(doc.name) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "删除导入资料",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KnowledgePackCard(
    pack: KnowledgePack,
    state: LocalAssetState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(Dimens.CornerLg),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        pack.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "${pack.entryCount} 条 · 随安装包提供" +
                            if (state.installed) " · 已加入" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    state.downloading -> TextButton(onClick = onCancel) { Text("取消") }
                    state.installed -> IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "移除知识包",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    else -> TextButton(onClick = onDownload) { Text("启用") }
                }
            }
            Text(
                pack.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp,
            )
            if (state.downloading) {
                LinearProgressIndicator(
                    progress = { state.progress },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

/**
 * 基于 code hash 生成起始色，保证 30 种语言各有独特色彩。
 * HSV 模型：色相由 hash 决定，饱和度 0.65，明度 0.85。
 */
private fun voskAccentStart(code: String): Color {
    val hue = (abs(code.hashCode()) % 360).toFloat()
    return hsvToColor(hue, 0.65f, 0.85f)
}

/** 基于 code hash 生成结束色，色相偏移 30° 形成渐变。 */
private fun voskAccentEnd(code: String): Color {
    val hue = (abs(code.hashCode()) % 360).toFloat()
    return hsvToColor((hue + 30f) % 360f, 0.7f, 0.7f)
}

/**
 * 判断模型状态是否已下载可用。
 *
 * 用 ordinal 比较替代 name 比较，避免 release 混淆时枚举 name 匹配失效。
 * 必须状态与目录同时满足：旧实现 `statusHit || pathHit` 仅凭 localPath 目录
 * 存在就判"已下载"，导致只剩 .part 残片的目录也显示 ✓（韩语"假下载"的直接根因：
 * init 已把状态自愈为 NOT_EXIST，但 pathHit 兜底把它掩盖，UI 仍显示已下载，
 * 点韩语时 prepareSherpaOnnxAsr 却因文件不全报"模型未下载"）。
 */
private fun ModelState?.isAvailable(): Boolean {
    if (this == null) return false
    val statusHit = status.ordinal == ModelStatus.AVAILABLE.ordinal
    val pathHit = localPath?.let { File(it).exists() } == true
    return statusHit && pathHit
}

/**
 * 判断模型状态是否下载中。
 * ordinal 比较避免枚举名混淆导致匹配失败。
 */
private fun ModelState?.isInProgress(): Boolean {
    if (this == null) return false
    return status.ordinal == ModelStatus.DOWNLOADING.ordinal
}

/** HSV → Compose Color 转换 */
private fun hsvToColor(
    h: Float,
    s: Float,
    v: Float,
): Color {
    val c = v * s
    val hp = h / 60f
    val x = c * (1 - abs(hp % 2 - 1))
    val (r, g, b) =
        when (hp.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
    val m = v - c
    return Color(r + m, g + m, b + m)
}

@Composable
private fun ModelRowItem(
    title: String,
    size: String,
    accentStart: Color,
    accentEnd: Color,
    downloaded: Boolean,
    downloading: Boolean,
    progress: Float,
    bundled: Boolean = false,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Dimens.CornerLg))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                .border(
                    width = 1.dp,
                    brush =
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.85f),
                                Color.White.copy(alpha = 0.15f),
                            ),
                        ),
                    shape = RoundedCornerShape(Dimens.CornerLg),
                ).padding(horizontal = Dimens.SpaceMd, vertical = Dimens.SpaceSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧：语言图标 + 名称 + 大小
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accentStart, accentEnd))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (downloaded) Icons.Filled.Check else Icons.Filled.Download,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(Dimens.SpaceSm))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(Dimens.SpaceXxs))
                // 副标题（模型类型描述），无则显示大小；单行省略，避免挤压下载进度区
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(Dimens.SpaceXxs))
                }
                Text(
                    text = if (bundled) "$size · 已内置，无需联网" else size,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (downloaded) {
                            accentEnd.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }
        }

        // 下载中：显示进度条
        if (downloading) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(80.dp),
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(percent = 50)),
                    color = accentEnd,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                )
                Spacer(modifier = Modifier.height(Dimens.SpaceXxs))
                Text(
                    text = "${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 取消按钮（下载中）
            IconButton(
                onClick = onCancel,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.local_model_action_cancel),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            // 右侧：上下排列的按钮（下载 / 删除）
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Dimens.SpaceXxs),
            ) {
                if (!downloaded && !bundled) {
                    IconButton(
                        onClick = onDownload,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = stringResource(R.string.local_model_action_download),
                            tint = accentEnd,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (downloaded && !bundled) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.local_model_action_delete),
                            tint = Color(0xFFE57373),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
