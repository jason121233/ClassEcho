package io.github.ztfang.eye.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import io.github.ztfang.eye.ClassroomAudioService
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.InputMode
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.QaResult
import io.github.ztfang.eye.domain.model.QaSource
import io.github.ztfang.eye.domain.model.SubtitleType
import io.github.ztfang.eye.domain.model.SummaryBackend
import io.github.ztfang.eye.domain.usecase.qa.QuestionRuleFilter
import io.github.ztfang.eye.session.ClassroomSessionManager.LocalModelReadiness
import io.github.ztfang.eye.viewmodel.SubtitleManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Night = Color(0xFF06121B)
private val NightRaised = Color(0xFF0C202B)
private val NightLine = Color(0xFF1B3A49)
private val Ink = Color(0xFFF2F9FC)
private val InkMuted = Color(0xFF9DB4C2)
private val Accent = Color(0xFF5FE3D4)
private val AccentBlue = Color(0xFF58B8FF)
private val Danger = Color(0xFFFF7A8A)
private val PauseAmber = Color(0xFFFFC46B)

/**
 * v1.5 全屏课堂：上 3/5 实时转录，下 2/5 上一问答案。
 *
 * 不再创建悬浮窗。音频由 ClassroomAudioService 前台保活，页面只读单例状态。
 * 暂停时同时停掉录音、ASR、翻译与答题门闩；结束后保存并生成总结。
 */
@Composable
fun LiveClassScreen(
    subtitleManager: SubtitleManager,
    onFinished: (Long?) -> Unit,
) {
    val context = LocalContext.current
    val session = subtitleManager.classroomSession
    val scope = rememberCoroutineScope()

    val courseName by session.courseName.collectAsState()
    val config by session.config.collectAsState()
    val paused by session.isPaused.collectAsState()
    val answerHistory by session.answerHistory.collectAsState()
    val liveSummary by session.liveSummary.collectAsState()
    val detectedQuestion by session.detectedQuestion.collectAsState()
    val autoAnswer by session.autoAnswer.collectAsState()
    val qaThinking by session.qaThinking.collectAsState()
    val subtitleState by subtitleManager.subtitleState.collectAsState()
    val runtimeError by subtitleManager.runtimeError.collectAsState()
    val progress by session.progress.collectAsState()
    // 本地模型的真实状态：弹窗里“本地总结”旁边要如实写“已就绪 / 正在释放 / 首次需释放”
    val localModel by session.localModelStatus.collectAsState()
    val aiBackend by session.aiBackend.collectAsState()

    var showEndDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // 手动输入框的草稿；输入法语音识别的结果就落在这里，提交后并入字幕流。
    var manualDraft by remember { mutableStateOf("") }
    // 转写块在上下分屏里占的权重，拖动分隔条改它；重进页面保持上次比例。
    var transcriptWeight by rememberSaveable { mutableFloatStateOf(3f) }
    // 三块面板的顺序：长按中心 1 秒提起、拖到任意位置松手；记住为以后课堂的默认顺序。
    val paneOrderPrefs =
        remember {
            context.getSharedPreferences(PANE_ORDER_PREFS, android.content.Context.MODE_PRIVATE)
        }
    var fullPaneOrder by remember { mutableStateOf(loadPaneOrder(paneOrderPrefs)) }
    var draggingPane by remember { mutableStateOf<String?>(null) }
    var paneDragDy by remember { mutableFloatStateOf(0f) }
    var panePreviewOrder by remember { mutableStateOf<List<String>?>(null) }
    var summaryChoice by remember { mutableStateOf<SummaryBackend?>(null) }
    // 结束默认导出一份 md（含课堂实时总结）；不想留文件可以在这里关掉
    var exportMd by remember { mutableStateOf(true) }
    var finishing by remember { mutableStateOf(false) }
    var finishError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    // 拍照搜题：相机拍完直接上多模态大模型，结果弹层展示
    var photoBusy by remember { mutableStateOf(false) }
    var photoAnswer by remember { mutableStateOf<String?>(null) }
    // 文字提问：不走 ASR，直接把问题发给大模型
    var showAskDialog by remember { mutableStateOf(false) }
    var askDraft by remember { mutableStateOf("") }
    var askBusy by remember { mutableStateOf(false) }
    var pendingPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val cameraLauncher =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.TakePicture(),
        ) { captured ->
            val uri = pendingPhotoUri
            pendingPhotoUri = null
            if (!captured || uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                photoBusy = true
                notice = "正在识别图片…"
                val bytes =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        }.getOrNull()
                    }
                if (bytes == null || bytes.isEmpty()) {
                    photoBusy = false
                    notice = "照片读取失败，请重拍"
                    return@launch
                }
                session.solvePhoto(bytes)
                    .onSuccess {
                        photoAnswer = it
                        notice = null
                    }.onFailure {
                        notice = "搜题失败：${it.message ?: "未知错误"}"
                    }
                photoBusy = false
            }
        }
    val launchCamera: () -> Unit = {
        val dir = java.io.File(context.cacheDir, "camera").apply { mkdirs() }
        val file = java.io.File(dir, "shot-${System.currentTimeMillis()}.jpg")
        val uri =
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        pendingPhotoUri = uri
        cameraLauncher.launch(uri)
    }

    // 用户在弹窗里选了“本地总结”就立刻开始释放模型（若尚未释放），不等到结束之后
    LaunchedEffect(showEndDialog, summaryChoice) {
        if (showEndDialog && summaryChoice == SummaryBackend.LOCAL) session.prepareLocalModelNow()
    }

    LaunchedEffect(Unit) {
        session.events.collect { event ->
            when (event) {
                is io.github.ztfang.eye.session.ClassroomEvent.Message -> notice = event.text
                // 收尾改走 finishAsync 后，由 Manager 的事件驱动跳转；总结在 Manager 自己的
                // IO scope 里跑，页面被销毁/切后台都不会再把总结掐断。
                is io.github.ztfang.eye.session.ClassroomEvent.Finished -> onFinished(event.sessionId)
            }
        }
    }

    // 收尾看门狗：Manager 的 Finished 事件理论上必达，但进程被系统冻结、DB 卡死等
    // 情况下页面不能永远停在“正在结束”遮罩里（返回键此时也是禁用的）。
    LaunchedEffect(finishing) {
        if (!finishing) return@LaunchedEffect
        delay(120_000L)
        if (finishing && finishError == null) {
            finishError = "收尾超过 2 分钟仍未完成。文字通常已保存，可返回课程列表查看。"
        }
    }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // 课堂进行中：系统返回键不直接退出，先走“结束课堂”确认。
    BackHandler {
        if (!finishing) {
            summaryChoice = null
            showEndDialog = true
        } else if (finishError != null) {
            // 收尾已经明确失败/超时：允许退出，不要把用户锁在遮罩里。
            onFinished(null)
        }
    }

    val elapsed by produceState(initialValue = 0L, paused, finishing) {
        while (true) {
            value = session.elapsedMs()
            delay(1_000L)
        }
    }

    val lines = subtitleState.lines
    val listState = rememberLazyListState()
    // 只有用户已经在底部时才自动跟随。旧实现每来一个 partial 就 animateScrollToItem，
    // 用户往上翻历史字幕会被立刻拽回底部，长课堂里根本没法回看。
    LaunchedEffect(lines.size, lines.lastOrNull()?.sourceText) {
        if (lines.isEmpty()) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        val nearBottom = lastVisible < 0 || lastVisible >= lines.lastIndex - 1
        if (nearBottom) runCatching { listState.scrollToItem(lines.lastIndex) }
    }

    fun finishClass(summaryBackend: SummaryBackend?) {
        if (finishing) return
        if (!session.isActive()) {
            onFinished(null)
            return
        }
        finishing = true
        finishError = null
        session.pauseSession()
        // 先等“最后一句话收口”真正完成，再让 finishSession 去快照文本；
        // 旧实现两个动作并发，末尾半句常常丢在详情页之外。
        scope.launch {
            // 顺序：先把末尾半句收成一行 → 等本地校对落库 → 再断开音频
            runCatching { subtitleManager.commitPendingSentence() }
            runCatching { subtitleManager.awaitPendingCorrections() }
            runCatching { subtitleManager.stopAudioProcessingAndWait(clearSubtitle = false) }
            ClassroomAudioService.stop(context)
            // 是否总结、用本地还是云端，都由结束弹窗里的显式选择决定；
            // 不再根据“有没有配 Key”偷偷替用户生成云端总结。
            session.finishAsync(
                PostSessionTasks(
                    generateSummary = summaryBackend != null,
                    summaryBackend = summaryBackend ?: SummaryBackend.CLOUD,
                    exportMarkdown = exportMd,
                ),
            )
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Night)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                ),
    ) {
        Column(modifier = Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(bottom = 12.dp)) {
            LiveHeader(
                courseName = courseName,
                elapsedMs = elapsed,
                paused = paused,
                finishing = finishing,
                onEnd = {
                    summaryChoice = null
                    showEndDialog = true
                },
                onSettings = { showSettings = true },
                onCamera = { if (!photoBusy) launchCamera() },
                cameraBusy = photoBusy,
                onAsk = { showAskDialog = true },
                askBusy = askBusy,
                onTogglePause = {
                    if (finishing) return@LiveHeader
                    if (paused) {
                        session.resumeSession()
                        if (config.inputMode == InputMode.BUILTIN) {
                            ClassroomAudioService.start(context, clearSubtitle = false)
                        }
                    } else {
                        session.pauseSession()
                        subtitleManager.stopAudioProcessing(clearSubtitle = false)
                        // 暂停时连前台服务一起停：释放麦克风、去掉常驻通知；
                        // 点“继续”再由 ClassroomAudioService.start 恢复。
                        ClassroomAudioService.stop(context, preserveSubtitles = true)
                    }
                },
            )

            val showTranscript = config.showTranscript
            val showAnswer = config.showAnswer
            val showSummary = config.showSummary
            // 转写 / 答题 / 总结三块的高度可调：拖分隔条改比例。
            var answerWeight by rememberSaveable { mutableFloatStateOf(1f) }
            var summaryWeight by rememberSaveable { mutableFloatStateOf(1f) }
            val visiblePanes =
                fullPaneOrder.filter { key ->
                    when (key) {
                        "transcript" -> showTranscript
                        "answer" -> showAnswer
                        "summary" -> showSummary
                        else -> false
                    }
                }
            if (visiblePanes.isEmpty()) {
                MinimalRecordingPane(
                    paused = paused,
                    elapsedMs = elapsed,
                    onOpenSettings = { showSettings = true },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val totalPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                    val density = LocalDensity.current
                    val handlePx = with(density) { 22.dp.toPx() }
                    val weightOf: (String) -> Float = { key ->
                        when (key) {
                            "transcript" -> transcriptWeight
                            "answer" -> answerWeight
                            else -> summaryWeight
                        }
                    }
                    val setWeight: (String, Float) -> Unit = { key, value ->
                        when (key) {
                            "transcript" -> transcriptWeight = value
                            "answer" -> answerWeight = value
                            else -> summaryWeight = value
                        }
                    }
                    val totalWeight = visiblePanes.sumOf { weightOf(it).toDouble() }.toFloat().coerceAtLeast(1f)
                    val availablePx =
                        (totalPx - handlePx * (visiblePanes.size - 1).coerceAtLeast(0)).coerceAtLeast(1f)
                    fun paneHeight(key: String): Float = availablePx * weightOf(key) / totalWeight
                    fun baseTop(key: String): Float {
                        var top = 0f
                        for (pane in visiblePanes) {
                            if (pane == key) return top
                            top += paneHeight(pane) + handlePx
                        }
                        return top
                    }
                    fun previewTop(
                        order: List<String>,
                        index: Int,
                    ): Float {
                        var top = 0f
                        for (i in 0 until index.coerceAtMost(order.size)) {
                            top += paneHeight(order[i]) + handlePx
                        }
                        return top
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        visiblePanes.forEachIndexed { index, key ->
                            val isDragging = draggingPane == key
                            val preview = panePreviewOrder ?: visiblePanes
                            val targetShift =
                                when {
                                    draggingPane == null -> 0f
                                    isDragging -> paneDragDy
                                    else -> previewTop(preview, preview.indexOf(key)) - baseTop(key)
                                }
                            val animatedShift by
                                animateFloatAsState(
                                    targetValue = targetShift,
                                    animationSpec =
                                        spring(
                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    label = "pane-shift-$key",
                                )
                            val shift =
                                when {
                                    isDragging -> paneDragDy
                                    draggingPane != null -> animatedShift
                                    // 松手落位时新布局已经等于预览位置，这里必须立刻归零，
                                    // 否则会先叠加上旧位移再弹回去，出现一次跳动。
                                    else -> 0f
                                }
                            val scale by
                                animateFloatAsState(
                                    targetValue = if (isDragging) 1.02f else 1f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                                    label = "pane-scale-$key",
                                )
                            val startReorder: (String) -> Unit = { started ->
                                draggingPane = started
                                paneDragDy = 0f
                                panePreviewOrder = visiblePanes
                            }
                            val dragReorder: (Float) -> Unit = { dy ->
                                val dragged = draggingPane
                                if (dragged != null) {
                                    paneDragDy += dy
                                    val center =
                                        baseTop(dragged) + paneHeight(dragged) / 2f + paneDragDy
                                    val others = visiblePanes.filterNot { it == dragged }
                                    var insertAt = others.size
                                    for (i in others.indices) {
                                        val mid = baseTop(others[i]) + paneHeight(others[i]) / 2f
                                        if (center < mid) {
                                            insertAt = i
                                            break
                                        }
                                    }
                                    val next = others.toMutableList().apply { add(insertAt, dragged) }
                                    if (next != panePreviewOrder) panePreviewOrder = next
                                }
                            }
                            val endReorder: () -> Unit = {
                                val dragged = draggingPane
                                val nextPreview = panePreviewOrder
                                if (dragged != null &&
                                    nextPreview != null &&
                                    nextPreview != visiblePanes
                                ) {
                                    // 只重排当前可见的面板；被设置隐藏的面板保持原槽位，
                                    // 这样 2 块和 3 块布局都用同一套逻辑。
                                    val slots =
                                        fullPaneOrder.indices.filter { fullPaneOrder[it] in nextPreview }
                                    val nextFull = fullPaneOrder.toMutableList()
                                    slots.forEachIndexed { slotIndex, slot ->
                                        nextFull[slot] = nextPreview[slotIndex]
                                    }
                                    fullPaneOrder = nextFull
                                    savePaneOrder(paneOrderPrefs, nextFull)
                                }
                                draggingPane = null
                                paneDragDy = 0f
                                panePreviewOrder = null
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(weightOf(key))
                                        .zIndex(if (isDragging) 2f else 0f)
                                        // 手势放在 graphicsLayer 外层：面板跟手位移时，
                                        // 手指的本地坐标不会被一起搬走，拖拽不会打滑。
                                        .then(
                                            if (visiblePanes.size >= 2) {
                                                Modifier.paneReorderGesture(
                                                    paneKey = key,
                                                    onStart = startReorder,
                                                    onDrag = dragReorder,
                                                    onEnd = endReorder,
                                                )
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .graphicsLayer {
                                            translationY = shift
                                            scaleX = scale
                                            scaleY = scale
                                            shadowElevation = if (isDragging) 24.dp.toPx() else 0f
                                            shape = RoundedCornerShape(12.dp)
                                            clip = false
                                        }
                                        .background(
                                            if (key == "transcript") {
                                                Brush.verticalGradient(
                                                    listOf(Color(0xFF101722), Night, Night),
                                                )
                                            } else {
                                                Brush.verticalGradient(listOf(Night, Night))
                                            },
                                        ),
                            ) {
                                when (key) {
                                    "transcript" ->
                                        TranscriptPane(
                                            lines = lines,
                                            listState = listState,
                                            paused = paused,
                                            transcribe = config.transcribe,
                                            showOriginal = config.showOriginal,
                                            showTranslation = config.showTranslation,
                                            runtimeError = runtimeError,
                                            inputMode = config.inputMode,
                                            draft = manualDraft,
                                            onDraftChange = { manualDraft = it },
                                            onSubmitDraft = {
                                                val text = manualDraft
                                                manualDraft = ""
                                                subtitleManager.appendManualLine(text)
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    "answer" -> {
                                        val answerIdle =
                                            answerHistory.isEmpty() &&
                                                detectedQuestion == null &&
                                                !qaThinking &&
                                                notice == null
                                        AnswerPane(
                                            history = answerHistory,
                                            detectedQuestion = detectedQuestion,
                                            thinking = qaThinking,
                                            liveQa = config.liveQa,
                                            autoAnswer = autoAnswer,
                                            paused = paused,
                                            notice = notice,
                                            onAutoAnswerChange = session::setAutoAnswer,
                                            onAnswerNow = session::answerLatestQuestion,
                                            compact = answerIdle,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    else ->
                                        SummaryPane(
                                            blocks = liveSummary,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                }
                            }
                            if (index < visiblePanes.lastIndex) {
                                val next = visiblePanes[index + 1]
                                if (draggingPane == null) {
                                    SplitHandle(
                                        onDrag = { dy ->
                                            val delta = dy / totalPx * totalWeight
                                            val cur = weightOf(key)
                                            val nxt = weightOf(next)
                                            val lower = 0.8f
                                            // 拖拽方向必须跟手：向下拖时上方面板变高、分隔条向下走。
                                            // 旧实现写成 cur - delta，手指向上时分隔条反而向下。
                                            val newCur =
                                                (cur + delta).coerceIn(
                                                    lower,
                                                    (cur + nxt - lower).coerceAtLeast(lower),
                                                )
                                            setWeight(key, newCur)
                                            setWeight(next, (cur + nxt - newCur).coerceAtLeast(lower))
                                        },
                                    )
                                } else {
                                    // 换位时保留分隔条占位，避免面板高度在拖动中跳变。
                                    Spacer(Modifier.height(22.dp))
                                }
                            }
                        }
                    }
                    if (draggingPane != null) {
                        Surface(
                            color = NightRaised.copy(alpha = 0.96f),
                            shape = RoundedCornerShape(50),
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 10.dp)
                                    .zIndex(3f),
                        ) {
                            Text(
                                "拖到目标位置",
                                color = Accent,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        if (finishing) {
            FinishingOverlay(
                label = progress?.label,
                fraction = progress?.fraction,
                error = finishError,
                onExit = { onFinished(null) },
            )
        }
    }

    if (showEndDialog && !finishing) {
        AlertDialog(
            onDismissRequest = { showEndDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = true),
            containerColor = NightRaised,
            titleContentColor = Ink,
            textContentColor = InkMuted,
            title = { Text("结束这个课堂？", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("已录 ${formatClock(elapsed)}，${lines.size} 句字幕。")
                    val localLine =
                        when (localModel.readiness) {
                            LocalModelReadiness.READY ->
                                "离线运行，不上传、不计费。"
                            LocalModelReadiness.PREPARING ->
                                "本地模型准备中（${(localModel.progress * 100).toInt()}%），结束后会等它就绪。"
                            LocalModelReadiness.NEEDS_PREPARE ->
                                "首次使用需准备本地模型（约 ${localModel.effectiveModel.sizeMb}MB）。"
                            LocalModelReadiness.UNAVAILABLE ->
                                "当前设备没有可用的本地模型，请用云端总结。"
                        }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SummaryChoiceChip(
                            label = "不生成",
                            selected = summaryChoice == null,
                            onClick = { summaryChoice = null },
                        )
                        SummaryChoiceChip(
                            label = "本地总结",
                            selected = summaryChoice == SummaryBackend.LOCAL,
                            onClick = { summaryChoice = SummaryBackend.LOCAL },
                        )
                        SummaryChoiceChip(
                            label = "云端总结",
                            selected = summaryChoice == SummaryBackend.CLOUD,
                            onClick = { summaryChoice = SummaryBackend.CLOUD },
                        )
                    }
                    if (summaryChoice == SummaryBackend.LOCAL &&
                        localModel.readiness == LocalModelReadiness.PREPARING
                    ) {
                        LinearProgressIndicator(
                            progress = { localModel.progress.coerceIn(0.02f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        when (summaryChoice) {
                            null -> "只保存文字，不生成总结。"
                            SummaryBackend.LOCAL -> localLine
                            SummaryBackend.CLOUD -> "云端生成，按 token 计费。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("导出 Markdown", color = Ink, fontSize = 14.sp)
                            Text(
                                "转写、问答、总结一起保存",
                                color = InkMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = exportMd,
                            onCheckedChange = { exportMd = it },
                            colors =
                                SwitchDefaults.colors(
                                    checkedThumbColor = Night,
                                    checkedTrackColor = Accent,
                                    uncheckedThumbColor = InkMuted,
                                    uncheckedTrackColor = NightLine,
                                ),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEndDialog = false
                        finishClass(summaryChoice)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Danger, contentColor = Night),
                ) {
                    Text("结束课堂", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEndDialog = false }) {
                    Text("取消", color = InkMuted)
                }
            },
        )
    }

    if (showSettings && !finishing) {
        ClassroomSettingsSheet(
            config = config,
            aiBackend = aiBackend,
            onAiBackendChange = session::setAiBackend,
            onDismiss = { showSettings = false },
            onConfigChange = { next ->
                val previous = config
                session.updateConfig { next }
                // 输入方式切换要真的把麦克风交出去 / 收回来，否则只是改了个字段
                if (next.inputMode != previous.inputMode) {
                    if (next.inputMode == InputMode.IME) {
                        subtitleManager.stopAudioProcessing(clearSubtitle = false)
                        ClassroomAudioService.stop(context, preserveSubtitles = true)
                    } else if (!paused) {
                        ClassroomAudioService.start(context, clearSubtitle = false)
                    }
                }
            },
        )
    }

    photoAnswer?.let { text ->
        PhotoAnswerSheet(text = text, onDismiss = { photoAnswer = null })
    }

    if (showAskDialog) {
        AlertDialog(
            onDismissRequest = { if (!askBusy) showAskDialog = false },
            containerColor = NightRaised,
            title = { Text("文字提问", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = askDraft,
                    onValueChange = { askDraft = it },
                    placeholder = { Text("比如：刚才那个公式是怎么推出来的？", color = InkMuted, fontSize = 13.sp) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 16.sp),
                    minLines = 5,
                    maxLines = 8,
                    shape = RoundedCornerShape(14.dp),
                    colors =
                        TextFieldDefaults.colors(
                            focusedTextColor = Ink,
                            unfocusedTextColor = Ink,
                            focusedContainerColor = Night,
                            unfocusedContainerColor = Night,
                            focusedIndicatorColor = Accent,
                            unfocusedIndicatorColor = NightLine,
                            cursorColor = Accent,
                        ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 170.dp),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val q = askDraft.trim()
                        if (q.isEmpty() || askBusy) return@TextButton
                        showAskDialog = false
                        askBusy = true
                        scope.launch {
                            session.askText(q)
                                .onSuccess {
                                    photoAnswer = it
                                    askDraft = ""
                                }.onFailure { notice = "提问失败：${it.message ?: "未知错误"}" }
                            askBusy = false
                        }
                    },
                ) {
                    Text("提问", color = Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAskDialog = false }) {
                    Text("取消", color = InkMuted)
                }
            },
        )
    }
}

/** 拍照搜题结果：整段解答可滚动、可长按复制。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PhotoAnswerSheet(
    text: String,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NightRaised,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
        ) {
            Text("解答", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Text(
                text,
                color = Ink,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                modifier =
                    Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
            )
        }
    }
}

/**
 * 课堂设置：全部项即时生效，关掉弹窗就继续上课，不需要重开课程。
 *
 * 顺序按「屏幕上最先看到什么」排：转写 → 翻译 → 答题 → 输入方式 → 阈值。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ClassroomSettingsSheet(
    config: SessionConfig,
    aiBackend: AiBackend,
    onAiBackendChange: (AiBackend) -> Unit,
    onDismiss: () -> Unit,
    onConfigChange: (SessionConfig) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NightRaised,
        dragHandle = {
            Box(
                modifier =
                    Modifier
                        .padding(vertical = 12.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .background(NightLine, RoundedCornerShape(4.dp)),
            )
        },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("课堂设置", color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "改动即时生效，不影响已经录下的内容。",
                color = InkMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )

            SettingSwitchRow(
                title = "实时转写",
                subtitle = "关掉后屏幕只剩录音状态，文字照常保存",
                checked = config.showTranscript,
                onCheckedChange = { onConfigChange(config.copy(showTranscript = it)) },
            )
            SettingSwitchRow(
                title = "翻译",
                subtitle = "打开后译文跟着原文同屏显示",
                checked = config.showTranslation,
                // 显示开关和处理开关必须一起动，否则会出现「打开了翻译却一直不翻」
                onCheckedChange = { onConfigChange(config.copy(showTranslation = it, liveTranslation = it)) },
            )
            SettingSwitchRow(
                title = "课堂答题",
                subtitle = "识别到老师的提问时自动作答",
                checked = config.liveQa,
                onCheckedChange = { onConfigChange(config.copy(liveQa = it)) },
            )
            SettingSwitchRow(
                title = "实时总结",
                subtitle = "每 2 分钟或满 500 字，把前面的内容压成一段大纲（模型空闲时才跑）",
                checked = config.showSummary,
                onCheckedChange = { onConfigChange(config.copy(showSummary = it)) },
            )

            Spacer(Modifier.height(10.dp))
            Text("输入方式", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "内置识别和输入法会抢同一个麦克风，只能二选一。",
                color = InkMuted,
                fontSize = 12.sp,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InputMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.inputMode == mode,
                        onClick = { onConfigChange(config.copy(inputMode = mode)) },
                        label = {
                            Text(
                                mode.displayName,
                                fontSize = 13.sp,
                                fontWeight = if (config.inputMode == mode) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                containerColor = Night,
                                labelColor = InkMuted,
                                selectedContainerColor = Accent,
                                selectedLabelColor = Night,
                            ),
                        border =
                            FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = config.inputMode == mode,
                                borderColor = NightLine,
                                selectedBorderColor = Accent,
                            ),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("AI 来源", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                aiBackend.summary,
                color = InkMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AiBackend.entries.forEach { mode ->
                    FilterChip(
                        selected = aiBackend == mode,
                        onClick = { onAiBackendChange(mode) },
                        label = {
                            Text(
                                mode.displayName,
                                fontSize = 13.sp,
                                fontWeight = if (aiBackend == mode) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                containerColor = Night,
                                labelColor = InkMuted,
                                selectedContainerColor = Accent,
                                selectedLabelColor = Night,
                            ),
                        border =
                            FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = aiBackend == mode,
                                borderColor = NightLine,
                                selectedBorderColor = Accent,
                            ),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本地判定置信度门槛", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    "${(config.qaConfidenceThreshold * 100).toInt()}%",
                    color = Accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                "本地模型对「这句是不是提问」的把握低于这个值时，就不自动作答。调低更积极、调高更保守。",
                color = InkMuted,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            Slider(
                value = config.qaConfidenceThreshold,
                onValueChange = { onConfigChange(config.copy(qaConfidenceThreshold = it)) },
                valueRange = 0.3f..0.9f,
                steps = 11,
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 15.sp)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = Night,
                    checkedTrackColor = Accent,
                    uncheckedThumbColor = InkMuted,
                    uncheckedTrackColor = NightLine,
                ),
        )
    }
}

@Composable
private fun SummaryChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = Night,
                labelColor = InkMuted,
                selectedContainerColor = Accent,
                selectedLabelColor = Night,
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = NightLine,
                selectedBorderColor = Accent,
            ),
    )
}

@Composable
private fun LiveHeader(
    courseName: String,
    elapsedMs: Long,
    paused: Boolean,
    finishing: Boolean,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
    onCamera: () -> Unit,
    cameraBusy: Boolean,
    onAsk: () -> Unit,
    askBusy: Boolean,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 标题栏必须是实底：实时稿会自动滚动，旧实现用半透明渐变，长课堂里
    // 已经滚上去的句子会透在“结束/暂停”按钮后面（真机 1 分 17 秒的课堂即可复现）。
    // 实底 + 下方 14dp 渐隐条，既挡住文字又保留柔和的过渡。
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(Night),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderButton(
                text = "结束",
                icon = Icons.Filled.Stop,
                tint = Danger,
                background = Color(0xFF2A171C),
                enabled = !finishing,
                onClick = onEnd,
            )
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = courseName.ifBlank { "课堂进行中" },
                    color = Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier =
                            Modifier
                                .size(6.dp)
                                .background(if (paused) PauseAmber else Accent, CircleShape),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (paused) "已暂停 · ${formatClassDuration(elapsedMs)}" else "记录中 · ${formatClassDuration(elapsedMs)}",
                        color = if (paused) PauseAmber else InkMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            HeaderButton(
                text = if (paused) "继续" else "暂停",
                icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                tint = if (paused) Night else PauseAmber,
                background = if (paused) PauseAmber else Color(0xFF2A2418),
                enabled = !finishing,
                onClick = onTogglePause,
            )
        }
        // 三个入口单独一行：旧版把它们和「结束/暂停」塞进同一行，411dp 宽的真机上
        // 中间标题被挤到 0 宽，“记录中 · 00:06” 被折成每行一个字（v1.8.0 实测）。
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickAction(
                text = "文字提问",
                icon = Icons.Filled.Edit,
                busy = askBusy,
                enabled = !finishing,
                onClick = onAsk,
                modifier = Modifier.weight(1f),
            )
            QuickAction(
                text = "拍照搜题",
                icon = Icons.Filled.PhotoCamera,
                busy = cameraBusy,
                enabled = !finishing,
                onClick = onCamera,
                modifier = Modifier.weight(1f),
            )
            QuickAction(
                text = "课堂设置",
                icon = Icons.Filled.Settings,
                busy = false,
                enabled = !finishing,
                onClick = onSettings,
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(Brush.verticalGradient(listOf(Night, Night.copy(alpha = 0f)))),
        )
    }
}

@Composable
private fun HeaderButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    background: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = background,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = text, tint = tint, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 课堂头部的次级入口：三等分一行，图标 + 文字，避免把标题栏挤爆。 */
@Composable
private fun QuickAction(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF17222B),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.height(36.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = Accent,
                )
            } else {
                Icon(
                    icon,
                    contentDescription = text,
                    tint = InkMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(text, color = InkMuted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun TranscriptPane(
    lines: List<io.github.ztfang.eye.domain.model.SubtitleLine>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    paused: Boolean,
    transcribe: Boolean,
    showOriginal: Boolean,
    showTranslation: Boolean,
    runtimeError: String?,
    inputMode: InputMode,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSubmitDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imeMode = inputMode == InputMode.IME
    Column(modifier = modifier) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                !transcribe -> EmptyPane(
                    icon = Icons.Filled.GraphicEq,
                    title = "本课只录音，不转写",
                    subtitle = "需要文字时，新建课程时打开「实时转录」。",
                    modifier = Modifier.fillMaxSize(),
                )
                !showOriginal && !showTranslation -> EmptyPane(
                    icon = Icons.Filled.VisibilityOff,
                    title = "字幕已隐藏",
                    subtitle = "原文和译文都不显示，录音和保存照常进行。",
                    modifier = Modifier.fillMaxSize(),
                )
                lines.isEmpty() -> {
                    val title =
                        when {
                            paused -> "课堂已暂停"
                            !runtimeError.isNullOrBlank() -> "暂时无法转写"
                            imeMode -> "用输入法说话"
                            else -> "正在聆听课堂…"
                        }
                    val subtitle =
                        when {
                            paused -> "点「继续」恢复录音和识别。"
                            !runtimeError.isNullOrBlank() -> runtimeError
                            imeMode -> "用输入法的语音键说一句，结果会直接进字幕。"
                            else -> "开始讲话后，文字会出现在这里。"
                        }
                    EmptyPane(
                        icon = if (imeMode) Icons.Filled.QuestionAnswer else Icons.Filled.GraphicEq,
                        title = title,
                        subtitle = subtitle,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding =
                        androidx.compose.foundation.layout.PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 18.dp,
                            bottom = 22.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(lines) { index, line ->
                        val isLast = index == lines.lastIndex
                        val partial = line.subtitleType == SubtitleType.PARTIAL
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (showOriginal) {
                                Text(
                                    text = if (partial) "${line.sourceText}…" else line.sourceText,
                                    color = if (partial) Ink.copy(alpha = 0.58f) else Ink.copy(alpha = if (isLast) 1f else 0.82f),
                                    fontSize = if (isLast) 21.sp else 18.sp,
                                    lineHeight = if (isLast) 31.sp else 27.sp,
                                    fontWeight = if (isLast) FontWeight.Medium else FontWeight.Normal,
                                )
                            }
                            // 译文和原文一样时不再重复显示一行：源语言=目标语言（或引擎原样返回）时，
                            // 旧版会在每句下面再印一遍几乎相同的句子，看着像识别重复。
                            val translated = line.translatedText.trim()
                            val duplicateOfSource = translated.isNotEmpty() && translated == line.sourceText.trim()
                            if (showTranslation && translated.isNotEmpty() && !duplicateOfSource) {
                                if (showOriginal) Spacer(Modifier.height(5.dp))
                                Text(
                                    text = translated,
                                    color = AccentBlue.copy(alpha = if (partial) 0.55f else 0.92f),
                                    fontSize = if (showOriginal) 15.sp else 18.sp,
                                    lineHeight = if (showOriginal) 22.sp else 27.sp,
                                )
                            }
                            if (isLast) {
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier =
                                        Modifier
                                            .width(34.dp)
                                            .height(2.dp)
                                            .background(Accent.copy(alpha = 0.75f), RoundedCornerShape(2.dp)),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (imeMode) {
            ManualComposer(
                draft = draft,
                onDraftChange = onDraftChange,
                onSubmit = onSubmitDraft,
            )
        }
    }
}

/**
 * 手动输入条：输入法的语音键说一句、或直接打字，回车 / 点发送即并入字幕流。
 *
 * 与内置识别互斥（同一麦克风），所以它只出现在「输入方式 = 输入法」时。
 */
@Composable
private fun ManualComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    Surface(color = Color(0xFF0B1720)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        "用豆包 / 微信输入法说话，或直接打字…",
                        color = InkMuted.copy(alpha = 0.7f),
                        fontSize = 14.sp,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 16.sp),
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (draft.isNotBlank()) onSubmit() }),
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = NightRaised,
                        unfocusedContainerColor = NightRaised,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = Accent,
                    ),
            )
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = { if (draft.isNotBlank()) onSubmit() },
                shape = CircleShape,
                color = if (draft.isNotBlank()) Accent else NightLine,
            ) {
                Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Send,
                        contentDescription = "记入字幕",
                        tint = if (draft.isNotBlank()) Night else InkMuted,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

/**
 * 实时总结块原本是 `- xxx` 的 Markdown 列表，直接扔进 Text 会带着连字符，
 * 段落一多看起来像乱码。这里把列表项换成圆点，并压掉多余空行。
 */
private fun formatLiveSummaryBlock(block: String): String =
    block
        .lines()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .joinToString("\n") { line ->
            val body =
                when {
                    line.startsWith("- ") -> line.removePrefix("- ").trim()
                    line.startsWith("* ") -> line.removePrefix("* ").trim()
                    line.startsWith("• ") || line.startsWith("· ") -> line.drop(2).trim()
                    else -> line
                }
            val clean = body.replace("**", "").trim()
            if (clean.isEmpty()) "" else "• $clean"
        }
        .lines()
        .filter { it.isNotBlank() }
        .joinToString("\n")

/** 实时总结面板：每段是 Markdown 大纲，随时间往下长，自动滚到底。 */
@Composable
private fun SummaryPane(    blocks: List<String>,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(blocks.size) {
        if (blocks.isNotEmpty()) runCatching { listState.scrollToItem(blocks.lastIndex) }
    }
    Column(
        modifier = modifier.background(Brush.verticalGradient(listOf(NightRaised, Night))),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (blocks.isEmpty()) "实时总结" else "实时总结 · ${blocks.size} 段",
                color = AccentBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )
        }
        if (blocks.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "每 2 分钟生成一段大纲，课后可导出。",
                    color = InkMuted.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 22.dp, end = 22.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(blocks) { _, block ->
                    Text(
                        text = formatLiveSummaryBlock(block),
                        color = Ink.copy(alpha = 0.9f),
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                }
            }
        }
    }
}

/**
 * 面板中心的长按换位手势：按住 1 秒（期间手指不能移动）后直接提起，
 * 继续拖动跟手，松手时由外层按预览顺序落位。手势挂在整个面板的外层，
 * 长按前不消费事件，所以面板里的转写/答案照常可以滚动、按钮照常能点。
 */
private fun Modifier.paneReorderGesture(
    paneKey: String,
    onStart: (String) -> Unit,
    onDrag: (Float) -> Unit,
    onEnd: () -> Unit,
): Modifier =
    composed {
        val currentOnStart by rememberUpdatedState(onStart)
        val currentOnDrag by rememberUpdatedState(onDrag)
        val currentOnEnd by rememberUpdatedState(onEnd)
        val haptic = LocalHapticFeedback.current
        val timerScope = rememberCoroutineScope()
        pointerInput(paneKey) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val width = size.width.toFloat()
                val height = size.height.toFloat()
                val inCenter =
                    down.position.x in (width * 0.18f)..(width * 0.82f) &&
                        down.position.y in (height * 0.28f)..(height * 0.72f)
                if (!inCenter) return@awaitEachGesture

                // 用独立协程计时，而不是把 awaitPointerEvent 包进 withTimeout。
                // 后者在超时时会把指针事件作用域一起取消，表现就是按住多久都提不起来。
                var triggered = false
                var pressed = true
                var lastY = down.position.y
                val timer =
                    timerScope.launch {
                        delay(PANE_LONG_PRESS_MS)
                        if (!pressed || triggered) return@launch
                        triggered = true
                        currentOnStart(paneKey)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            pressed = false
                            break
                        }
                        if (!triggered) {
                            if ((change.position - down.position).getDistance() >
                                viewConfiguration.touchSlop
                            ) {
                                break
                            }
                        } else {
                            val dy = change.position.y - lastY
                            lastY = change.position.y
                            change.consume()
                            currentOnDrag(dy)
                        }
                    }
                } finally {
                    timer.cancel()
                    if (triggered) currentOnEnd()
                }
            }
        }
    }

/** 两块面板之间的拖拽条：上下拖动改比例。中间加粗的一小段横条提示可拖。 */
@Composable
private fun SplitHandle(onDrag: (Float) -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Accent.copy(alpha = 0.55f), Color.Transparent),
                        ),
                    ),
        )
        // 横向握把：与分隔线同向，只把中间一小段加粗；不再放竖条。
        Box(
            modifier =
                Modifier
                    .width(56.dp)
                    .height(4.dp)
                    .background(Accent.copy(alpha = 0.75f), RoundedCornerShape(2.dp)),
        )
    }
}

/** 全部显示开关都关掉时的极简屏：只有一个录音指示与计时。 */
@Composable
private fun MinimalRecordingPane(
    paused: Boolean,
    elapsedMs: Long,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(96.dp)
                    .background(if (paused) PauseAmber.copy(alpha = 0.10f) else Accent.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (paused) Icons.Filled.Pause else Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = if (paused) PauseAmber else Accent,
                modifier = Modifier.size(42.dp),
            )
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = if (paused) "已暂停" else "录音中",
            color = if (paused) PauseAmber else Ink,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = formatClassDuration(elapsedMs),
            color = InkMuted,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(26.dp))
        Text(
            text = "打开课堂设置",
            color = Accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier =
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Accent.copy(alpha = 0.10f))
                    .clickable { onOpenSettings() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun EmptyPane(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(56.dp)
                    .background(Accent.copy(alpha = 0.10f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            color = InkMuted,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun AnswerPane(
    history: List<QaResult>,
    detectedQuestion: String?,
    thinking: Boolean,
    liveQa: Boolean,
    autoAnswer: Boolean,
    paused: Boolean,
    notice: String?,
    onAutoAnswerChange: (Boolean) -> Unit,
    onAnswerNow: () -> Unit,
    // 还没有任何提问时收起为一条提示，把屏幕让给字幕；
    // 旧版无论有没有内容都固定占屏幕下方 2/5，上半节课全是空白。
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val detected = detectedQuestion?.trim().orEmpty()
    val pendingQuestion =
        detected.takeIf { q ->
            q.isNotEmpty() &&
                history.firstOrNull()?.let {
                    QuestionRuleFilter.similar(
                        QuestionRuleFilter.normalize(it.question),
                        QuestionRuleFilter.normalize(q),
                    )
                } != true
        }
    val currentAnswered = detected.isNotEmpty() && pendingQuestion == null
    val canAnswer = liveQa && !autoAnswer && !paused && !thinking && pendingQuestion != null

    Column(
        modifier =
            modifier
                .background(
                    Brush.verticalGradient(
                        listOf(NightRaised, Night),
                    ),
                )
                .padding(horizontal = 22.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (history.isEmpty()) "问答记录" else "问答记录 · ${history.size}",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (thinking && !paused) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    color = Accent,
                    strokeWidth = 1.6.dp,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (liveQa) {
                AnswerModeSwitch(auto = autoAnswer, onChange = onAutoAnswerChange)
            }
        }
        Spacer(Modifier.height(12.dp))

        when {
            compact && liveQa ->
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.QuestionAnswer,
                        contentDescription = null,
                        tint = InkMuted.copy(alpha = 0.6f),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "老师提问后，答案会出现在这里",
                        color = InkMuted,
                        fontSize = 13.sp,
                    )
                }
            !liveQa ->
                CenterHint(
                    title = "本课未开启课堂答题",
                    subtitle = "新建课程时打开「课堂答题」。",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            history.isNotEmpty() ->
                AnswerHistoryList(
                    history = history,
                    thinking = thinking,
                    paused = paused,
                    notice = notice,
                    pendingQuestion = pendingQuestion,
                    manual = !autoAnswer,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            pendingQuestion != null ->
                DetectedQuestionPane(
                    question = pendingQuestion,
                    thinking = thinking,
                    liveQa = liveQa,
                    autoAnswer = autoAnswer,
                    paused = paused,
                    notice = notice,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            thinking ->
                CenterHint(
                    title = "正在思考…",
                    subtitle = "正在组织答案。",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            else ->
                CenterHint(
                    title = "等待老师提问",
                    subtitle =
                        notice
                            ?: if (autoAnswer) {
                                "识别到问题后，答案会按顺序出现在这里。"
                            } else {
                                "识别到问题后，点下方按钮生成答案。"
                            },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
        }

        if (liveQa && !autoAnswer) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onAnswerNow,
                enabled = canAnswer,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = Night,
                        disabledContainerColor = NightLine,
                        disabledContentColor = InkMuted,
                    ),
            ) {
                if (thinking && !paused) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = if (canAnswer) Night else InkMuted,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在生成答案…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(
                        Icons.Filled.QuestionAnswer,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text =
                            when {
                                paused -> "课堂已暂停"
                                detected.isEmpty() -> "等待老师提问"
                                currentAnswered -> "本题已回答"
                                else -> "回答上一问"
                            },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/** 「自动 / 手动」双段开关：自动=识别到提问直接答，手动=只识别、按下按钮才答。 */
@Composable
private fun AnswerModeSwitch(
    auto: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Night.copy(alpha = 0.62f))
                .padding(2.dp)
                .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnswerModeSegment("自动", selected = auto) { onChange(true) }
        AnswerModeSegment("手动", selected = !auto) { onChange(false) }
    }
}

@Composable
private fun AnswerModeSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(if (selected) Accent.copy(alpha = 0.18f) else Color.Transparent)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Accent else InkMuted,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun AnswerHistoryList(
    history: List<QaResult>,
    thinking: Boolean,
    paused: Boolean,
    notice: String?,
    pendingQuestion: String?,
    manual: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // 有新答案时回到最新一条；旧答案仍可向下滑动查看。
    LaunchedEffect(history.firstOrNull()?.question, history.size, pendingQuestion) {
        if (history.isNotEmpty() || !pendingQuestion.isNullOrBlank()) {
            listState.animateScrollToItem(0)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 4.dp),
    ) {
        if (manual && !pendingQuestion.isNullOrBlank()) {
            item(key = "pending_question") {
                PendingQuestionCard(pendingQuestion)
            }
        }
        if (thinking && !paused) {
            item(key = "thinking") {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(Accent.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        color = Accent,
                        strokeWidth = 1.6.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (manual) "正在生成答案…" else "正在生成下一问的答案…",
                        color = InkMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
        itemsIndexed(history) { index, item ->
            AnswerCard(
                item = item,
                number = history.size - index,
                latest = index == 0,
            )
        }
        if (paused) {
            item(key = "paused") {
                Text(
                    "已暂停，继续后才会出现新的提问与答案。",
                    color = PauseAmber,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                )
            }
        }
        if (!notice.isNullOrBlank()) {
            item(key = "notice") {
                Text(
                    notice,
                    color = Danger,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun PendingQuestionCard(question: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Accent.copy(alpha = 0.07f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "待回答",
                    color = Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "“$question”",
                color = Ink,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AnswerCard(
    item: QaResult,
    number: Int,
    latest: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (latest) Accent.copy(alpha = 0.08f) else NightRaised.copy(alpha = 0.82f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 15.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (latest) "最新一问" else "第 $number 问",
                    color = if (latest) Accent else InkMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                )
                Spacer(Modifier.weight(1f))
                val sourceLabel =
                    when {
                        item.source == QaSource.CLOUD_FALLBACK -> {
                            val local = item.localConfidence
                            if (local == null) "本地不可用 · 云端补答" else "本地${(local * 100).toInt()}% · 云端补答"
                        }
                        item.source == QaSource.LOCAL -> {
                            val local = ((item.localConfidence ?: item.confidence) * 100).toInt()
                            val suffix =
                                when {
                                    item.fallbackReason?.contains("未配置") == true -> " · 未配云端"
                                    item.fallbackReason?.contains("未开启") == true -> " · 未开补答"
                                    item.fallbackReason?.contains("云端") == true -> " · 云端失败"
                                    item.usedKnowledge > 0 -> " · ${item.usedKnowledge}条资料"
                                    else -> ""
                                }
                            "本地${local}%$suffix"
                        }
                        else -> null
                    }
                if (sourceLabel != null) {
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Accent.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            sourceLabel,
                            color = Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                if (latest) {
                    Text("刚刚生成", color = Accent.copy(alpha = 0.72f), fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = "“${item.question}”",
                color = InkMuted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.answer,
                color = Ink,
                fontSize = 17.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun DetectedQuestionPane(
    question: String,
    thinking: Boolean,
    liveQa: Boolean,
    autoAnswer: Boolean,
    paused: Boolean,
    notice: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Accent.copy(alpha = 0.07f),
        ) {
            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = "识别到提问",
                        color = Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "“$question”",
                    color = Ink,
                    fontSize = 18.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (thinking && liveQa && !paused) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = Accent,
                            strokeWidth = 1.6.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在组织答案…", color = InkMuted, fontSize = 12.sp)
                    } else {
                        Text(
                            text =
                                notice
                                    ?: when {
                                        // 暂停时答案被有意丢弃，不是“没生成”，别让用户去检查 Key
                                        paused -> "课堂已暂停，继续后老师再问到时会重新作答。"
                                        !liveQa -> "本节课未开启课堂答题，可在开始课堂时勾选。"
                                        !autoAnswer -> "问题已识别，点下方「回答上一问」请求 AI 答案。"
                                        else -> "本题没有生成答案。请检查 AI Key、模型和网络后，再问一次。"
                                    },
                            color = if (notice.isNullOrBlank()) InkMuted else Danger,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CenterHint(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.QuestionAnswer,
            contentDescription = null,
            tint = InkMuted.copy(alpha = 0.65f),
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            color = InkMuted,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun FinishingOverlay(
    label: String?,
    fraction: Float?,
    error: String?,
    onExit: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color(0xF20B0E14)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (error == null) {
                CircularProgressIndicator(color = Accent, strokeWidth = 3.dp)
                Spacer(Modifier.height(22.dp))
                Text("正在结束课堂", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    label ?: "正在保存录音与文字，并生成课程总结…",
                    color = InkMuted,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (fraction != null) {
                    Spacer(Modifier.height(18.dp))
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent,
                        trackColor = NightLine,
                    )
                }
            } else {
                Text("结束课堂时遇到问题", color = Danger, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Text(
                    error,
                    color = InkMuted,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                Surface(
                    onClick = onExit,
                    shape = RoundedCornerShape(50),
                    color = NightRaised,
                ) {
                    Text(
                        "返回课堂列表",
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                        color = Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private fun formatClassDuration(ms: Long): String {
    val total = (ms / 1_000L).coerceAtLeast(0L)
    val minutes = total / 60
    val seconds = total % 60
    val hours = minutes / 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes % 60, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

private const val PANE_ORDER_PREFS = "eye_class_pane_order"
private const val PANE_ORDER_KEY = "visible_order_v1"
private const val PANE_LONG_PRESS_MS = 1_000L
private val DEFAULT_PANE_ORDER = listOf("transcript", "answer", "summary")

/** 读取三块面板的默认顺序；旧版本没存过就按 转写 → 答题 → 总结。 */
private fun loadPaneOrder(prefs: android.content.SharedPreferences): List<String> {
    val saved =
        prefs
            .getString(PANE_ORDER_KEY, null)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it in DEFAULT_PANE_ORDER }
            .orEmpty()
    return (saved + DEFAULT_PANE_ORDER.filterNot { it in saved }).distinct()
}

private fun savePaneOrder(
    prefs: android.content.SharedPreferences,
    order: List<String>,
) {
    prefs.edit().putString(PANE_ORDER_KEY, order.joinToString(",")).apply()
}

