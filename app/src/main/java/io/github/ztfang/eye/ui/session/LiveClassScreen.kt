package io.github.ztfang.eye.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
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
import io.github.ztfang.eye.domain.model.PostSessionTasks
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
    val detectedQuestion by session.detectedQuestion.collectAsState()
    val autoAnswer by session.autoAnswer.collectAsState()
    val qaThinking by session.qaThinking.collectAsState()
    val subtitleState by subtitleManager.subtitleState.collectAsState()
    val runtimeError by subtitleManager.runtimeError.collectAsState()
    val progress by session.progress.collectAsState()
    // 本地模型的真实状态：弹窗里“本地总结”旁边要如实写“已就绪 / 正在释放 / 首次需释放”
    val localModel by session.localModelStatus.collectAsState()

    var showEndDialog by remember { mutableStateOf(false) }
    var summaryChoice by remember { mutableStateOf<SummaryBackend?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var finishError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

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
                ),
            )
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Night)
                .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ===== 实时转录 =====
            // 显示层开关（显示原文/译文/答案）以前只被旧悬浮窗读取，全屏课堂完全无视，
            // 于是“关掉显示原文”这节课照样满屏原文 —— 开关形同虚设。
            val showTranscript = config.showOriginal || config.showTranslation
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(if (config.showAnswer) 3f else 1f)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF101722), Night, Night),
                            ),
                        ),
            ) {
                TranscriptPane(
                    lines = lines,
                    listState = listState,
                    paused = paused,
                    transcribe = config.transcribe,
                    showOriginal = config.showOriginal,
                    showTranslation = config.showTranslation,
                    runtimeError = runtimeError,
                    modifier = Modifier.fillMaxSize(),
                )
                LiveHeader(
                    courseName = courseName,
                    elapsedMs = elapsed,
                    paused = paused,
                    finishing = finishing,
                    onEnd = {
                        summaryChoice = null
                        showEndDialog = true
                    },
                    onTogglePause = {
                        if (finishing) return@LiveHeader
                        if (paused) {
                            session.resumeSession()
                            ClassroomAudioService.start(context, clearSubtitle = false)
                        } else {
                            session.pauseSession()
                            subtitleManager.stopAudioProcessing(clearSubtitle = false)
                            // 暂停时连前台服务一起停：释放麦克风、去掉常驻通知；
                            // 点“继续”再由 ClassroomAudioService.start 恢复。
                            ClassroomAudioService.stop(context, preserveSubtitles = true)
                        }
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            if (config.showAnswer) {
                // ===== 明确分隔线 =====
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Accent.copy(alpha = 0.65f), Color.Transparent),
                                ),
                            ),
                )

                // ===== 下 2/5：上一个问题与答案（没有提问时收成一条提示） =====
                val answerIdle =
                    answerHistory.isEmpty() && detectedQuestion == null && !qaThinking && notice == null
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
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(if (answerIdle) 0.55f else 2f),
                )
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
                    Text("已录 ${formatClock(elapsed)}，${lines.size} 句字幕。结束后会停止录音与识别并保存文字；总结用哪种方式，由你现在选择：")
                    val localLine =
                        when (localModel.readiness) {
                            LocalModelReadiness.READY ->
                                "离线运行，不上传、不计费；内置 ${localModel.effectiveModel.shortName} 已就绪。"
                            LocalModelReadiness.PREPARING ->
                                "离线运行，不上传、不计费；正在释放内置 ${localModel.effectiveModel.shortName}（${(localModel.progress * 100).toInt()}%），结束后会等它就绪再总结。"
                            LocalModelReadiness.NEEDS_PREPARE ->
                                "离线运行，不上传、不计费；首次使用会先从安装包释放内置 ${localModel.effectiveModel.shortName}（约 ${localModel.effectiveModel.sizeMb}MB，数十秒）。"
                            LocalModelReadiness.UNAVAILABLE ->
                                "当前设备没有可用的本地模型，请改用云端总结。"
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
                            null -> "只保存文字，不生成总结，不产生 API 费用。"
                            SummaryBackend.LOCAL -> localLine
                            SummaryBackend.CLOUD -> "调用已配置的云端大模型，速度快；按 token 计费，需要 API Key。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                    )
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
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
            Spacer(Modifier.width(12.dp))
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
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            HeaderButton(
                text = if (paused) "继续" else "暂停",
                icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                tint = if (paused) Night else PauseAmber,
                background = if (paused) PauseAmber else Color(0xFF2A2418),
                enabled = !finishing,
                onClick = onTogglePause,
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = text, tint = tint, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
    modifier: Modifier = Modifier,
) {
    if (!transcribe) {
        EmptyPane(
            icon = Icons.Filled.GraphicEq,
            title = "本课只录音，不转写",
            subtitle = "需要实时文字时，新建课程时打开「实时转录」。",
            modifier = modifier,
        )
        return
    }
    if (!showOriginal && !showTranslation) {
        EmptyPane(
            icon = Icons.Filled.VisibilityOff,
            title = "字幕已隐藏",
            subtitle = "按这节课的设置，原文与译文都不显示；录音、转录和保存仍在正常进行。",
            modifier = modifier,
        )
        return
    }
    if (lines.isEmpty()) {
        val title =
            when {
                paused -> "课堂已暂停"
                !runtimeError.isNullOrBlank() -> "暂时无法转写"
                else -> "正在聆听课堂…"
            }
        val subtitle =
            when {
                paused -> "点右上角「继续」，录音和识别会一起恢复。"
                !runtimeError.isNullOrBlank() -> runtimeError
                else -> "老师开始说话后，文字会实时出现在这里。"
            }
        EmptyPane(
            icon = Icons.Filled.GraphicEq,
            title = title,
            subtitle = subtitle,
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding =
            androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 120.dp,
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
                        "等待老师提问，答案会自动出现在这里",
                        color = InkMuted,
                        fontSize = 13.sp,
                    )
                }
            !liveQa ->
                CenterHint(
                    title = "本课未开启课堂答题",
                    subtitle = "新建课程时打开「课堂答题」，提问会自动在这里生成答案。",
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
                    subtitle = "识别到提问后，AI 正在组织答案。",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            else ->
                CenterHint(
                    title = "等待老师提问",
                    subtitle =
                        notice
                            ?: if (autoAnswer) {
                                "听到问题后，答案会按顺序保存在这里，可上下滑动回看。"
                            } else {
                                "手动模式：识别到问题后，点下方按钮才会请求 AI 答案。"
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

