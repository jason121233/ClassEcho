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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import io.github.ztfang.eye.domain.model.SubtitleType
import io.github.ztfang.eye.session.ClassroomSessionManager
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
    val qaThinking by session.qaThinking.collectAsState()
    val subtitleState by subtitleManager.subtitleState.collectAsState()
    val runtimeError by subtitleManager.runtimeError.collectAsState()
    val progress by session.progress.collectAsState()

    var showEndDialog by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var finishError by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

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

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // 课堂进行中：系统返回键不直接退出，先走“结束课堂”确认。
    BackHandler {
        if (!finishing) showEndDialog = true
    }

    val elapsed by produceState(initialValue = 0L, paused, finishing) {
        while (true) {
            value = session.elapsedMs()
            delay(1_000L)
        }
    }

    val lines = subtitleState.lines
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size, lines.lastOrNull()?.sourceText) {
        if (lines.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(lines.lastIndex) }
        }
    }

    fun finishClass() {
        if (finishing) return
        if (!session.isActive()) {
            onFinished(null)
            return
        }
        finishing = true
        finishError = null
        session.pauseSession()
        subtitleManager.stopAudioProcessing(clearSubtitle = false)
        ClassroomAudioService.stop(context)
        // 没配大模型、或本节课没开识别时不去生成总结：
        // 以前无条件 generateSummary=true，没配 Key 的用户每次下课都会等一轮 401 再报“总结失败”。
        val generateSummary = session.config.value.transcribe && subtitleManager.isLlmConfigReady.value
        session.finishAsync(PostSessionTasks(generateSummary = generateSummary))
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Night)
                .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ===== 上 3/5：实时转录 =====
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(3f)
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
                    runtimeError = runtimeError,
                    modifier = Modifier.fillMaxSize(),
                )
                LiveHeader(
                    courseName = courseName,
                    elapsedMs = elapsed,
                    paused = paused,
                    finishing = finishing,
                    onEnd = { showEndDialog = true },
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

            // ===== 下 2/5：上一个问题与答案 =====
            AnswerPane(
                history = answerHistory,
                detectedQuestion = detectedQuestion,
                thinking = qaThinking,
                liveQa = config.liveQa,
                paused = paused,
                notice = notice,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(2f),
            )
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
            text = { Text("结束后会停止录音与识别，保存本节课的文字，并自动生成课程总结。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEndDialog = false
                        finishClass()
                    },
                ) {
                    Text("结束课堂", color = Danger, fontWeight = FontWeight.SemiBold)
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
                Text(
                    text = if (partial) "${line.sourceText}…" else line.sourceText,
                    color = if (partial) Ink.copy(alpha = 0.58f) else Ink.copy(alpha = if (isLast) 1f else 0.82f),
                    fontSize = if (isLast) 21.sp else 18.sp,
                    lineHeight = if (isLast) 31.sp else 27.sp,
                    fontWeight = if (isLast) FontWeight.Medium else FontWeight.Normal,
                )
                if (line.translatedText.isNotBlank()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = line.translatedText,
                        color = AccentBlue.copy(alpha = if (partial) 0.55f else 0.92f),
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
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
    paused: Boolean,
    notice: String?,
    modifier: Modifier = Modifier,
) {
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
                text = if (history.isEmpty()) "上一个问题" else "问答记录 · ${history.size}",
                color = Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )
            if (thinking) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    color = Accent,
                    strokeWidth = 1.6.dp,
                )
                Spacer(Modifier.width(6.dp))
                Text("正在生成答案", color = InkMuted, fontSize = 11.sp)
            }
            if (history.size > 1) {
                Spacer(Modifier.weight(1f))
                Text("上下滑动", color = InkMuted.copy(alpha = 0.7f), fontSize = 10.sp)
            }
        }
        Spacer(Modifier.height(12.dp))

        when {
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
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            !detectedQuestion.isNullOrBlank() ->
                DetectedQuestionPane(
                    question = detectedQuestion,
                    thinking = thinking,
                    liveQa = liveQa,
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
                    subtitle = notice ?: "听到问题后，答案会按顺序保存在这里，可上下滑动回看。",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
        }
    }
}

@Composable
private fun AnswerHistoryList(
    history: List<QaResult>,
    thinking: Boolean,
    paused: Boolean,
    notice: String?,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // 有新答案时回到最新一条；旧答案仍可向下滑动查看。
    LaunchedEffect(history.firstOrNull()?.question, history.size) {
        if (history.isNotEmpty()) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 4.dp),
    ) {
        if (thinking) {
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
                    Text("正在生成下一问的答案…", color = InkMuted, fontSize = 12.sp)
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
                    if (thinking && liveQa) {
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

