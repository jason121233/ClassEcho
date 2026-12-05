package io.github.ztfang.eye.desktop.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.desktop.session.LiveState
import io.github.ztfang.eye.desktop.ui.EyeMint
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.SubtitleLine
import java.util.Locale

private val LiveBg = Color(0xFF0C171D)
private val LivePanel = Color(0xFF13242C)
private val LivePanelSoft = Color(0xFF172B34)
private val LiveText = Color(0xFFF2F8FA)
private val LiveMuted = Color(0xFF8FA6AD)

@Composable
fun LiveScreen(
    state: LiveState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: (PostSessionTasks) -> Unit,
) {
    var showFinish by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(LiveBg)) {
        Column(Modifier.fillMaxSize().padding(22.dp)) {
            LiveTopBar(state, onPause, onResume, onEnd = { showFinish = true })
            Spacer(Modifier.height(16.dp))

            if (state.finishing) {
                FinishingOverlay(state)
            } else if (!state.config.showOriginal && !state.config.showTranslation && !state.config.showAnswer) {
                QuietMode(state)
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (state.config.showOriginal || state.config.showTranslation) {
                        TranscriptPane(state, Modifier.weight(if (state.config.showAnswer) 1f else 1f).fillMaxHeight())
                    }
                    if (state.config.showAnswer) {
                        AnswerPane(state, Modifier.width(if (state.config.showOriginal || state.config.showTranslation) 360.dp else 560.dp).fillMaxHeight())
                    }
                }
            }
        }

        if (state.paused && !state.finishing) {
            Box(
                Modifier.fillMaxSize().background(Color(0x88000000)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(shape = RoundedCornerShape(22.dp), color = LivePanel, shadowElevation = 18.dp) {
                    Column(
                        Modifier.padding(horizontal = 42.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("已暂停", color = LiveText, style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("麦克风与转写已暂停，计时不计入暂停时间", color = LiveMuted, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = onResume,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = EyeMint, contentColor = LiveBg),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("继续上课")
                        }
                    }
                }
            }
        }

        if (showFinish) {
            FinishDialog(
                state = state,
                onDismiss = { showFinish = false },
                onConfirm = { tasks ->
                    showFinish = false
                    onFinish(tasks)
                },
            )
        }
    }
}

@Composable
private fun LiveTopBar(
    state: LiveState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEnd: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(state.courseName, color = LiveText, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(state.elapsedMs), color = EyeMint, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
                Spacer(Modifier.width(10.dp))
                Text(
                    when {
                        state.paused -> "已暂停"
                        state.config.recordAudio && state.config.transcribe -> "录音中 · 本地识别"
                        state.config.recordAudio -> "录音中"
                        else -> "识别中"
                    },
                    color = LiveMuted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        LevelMeter(state.level)
        Spacer(Modifier.width(16.dp))
        if (state.paused) {
            LiveButton("继续", Icons.Default.PlayArrow, true, onResume)
        } else {
            LiveButton("暂停", Icons.Default.Pause, false, onPause)
        }
        Spacer(Modifier.width(8.dp))
        LiveButton("结束课堂", Icons.Default.Stop, false, onEnd, danger = true)
    }
}

@Composable
private fun LiveButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color =
            when {
                danger -> Color(0xFF3A1F22)
                primary -> EyeMint
                else -> LivePanelSoft
            },
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick)
                .padding(horizontal = 15.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (primary) LiveBg else if (danger) Color(0xFFFF9AA2) else LiveText,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(text, color = if (primary) LiveBg else if (danger) Color(0xFFFF9AA2) else LiveText, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
private fun LevelMeter(level: Float) {
    val animated by animateFloatAsState(level, label = "level")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(9) { i ->
            val base = 0.18f + ((i % 4) * 0.12f)
            val factor = (animated * (1.1f - i * 0.05f)).coerceIn(0f, 1f)
            val h = (6 + 20 * base * (0.4f + factor)).dp
            Box(
                Modifier
                    .width(3.dp)
                    .height(h.coerceAtLeast(5.dp))
                    .clip(RoundedCornerShape(50))
                    .background(if (factor > 0.12f) EyeMint else Color(0xFF2A4149)),
            )
        }
    }
}

@Composable
private fun TranscriptPane(state: LiveState, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = LivePanel) {
        val listState = rememberLazyListState()
        LaunchedEffect(state.lines.size, state.partialText) {
            if (state.lines.isNotEmpty()) listState.animateScrollToItem(state.lines.size - 1)
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = EyeMint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("实时字幕", color = LiveMuted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text("${state.lines.size} 句", color = LiveMuted, style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(12.dp))
            if (state.lines.isEmpty() && state.partialText.isBlank()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (state.config.transcribe) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = EyeMint)
                            Spacer(Modifier.height(10.dp))
                            Text("正在等老师开口…", color = LiveMuted)
                        } else {
                            Text("纯录音模式，不转写", color = LiveMuted)
                        }
                    }
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(state.lines) { _, line -> TranscriptLine(line, state.config.showOriginal, state.config.showTranslation) }
                    item {
                        if (state.partialText.isNotBlank()) {
                            Column {
                                if (state.config.showOriginal) {
                                    Text(state.partialText, color = LiveText.copy(alpha = 0.55f), style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
                                }
                                if (state.config.showTranslation && state.partialTranslation.isNotBlank()) {
                                    Text(state.partialTranslation, color = EyeMint.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TranscriptLine(line: SubtitleLine, showOriginal: Boolean, showTranslation: Boolean) {
    Column {
        if (showOriginal && line.sourceText.isNotBlank()) {
            Text(line.sourceText, color = LiveText, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
        }
        if (showTranslation && line.translatedText.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(line.translatedText, color = EyeMint, style = MaterialTheme.typography.bodyMedium, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun AnswerPane(state: LiveState, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = LivePanel) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.QuestionAnswer, contentDescription = null, tint = EyeMint, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("课堂答案", color = LiveMuted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                if (state.thinking) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = EyeMint)
                }
            }
            Spacer(Modifier.height(10.dp))
            state.detectedQuestion?.let { q ->
                Surface(shape = RoundedCornerShape(12.dp), color = LivePanelSoft) {
                    Text(
                        q,
                        color = LiveText.copy(alpha = 0.9f),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            if (state.answers.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (state.config.liveQa) "老师说提问句时，答案会出现在这里" else "自动答题未开启",
                        color = LiveMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(state.answers) { index, ans ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (index == 0) LivePanelSoft else Color(0xFF16262E),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    ans.question,
                                    color = LiveMuted,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    ans.answer.ifBlank { "模型未给出答案" },
                                    color = LiveText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    lineHeight = 24.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuietMode(state: LiveState) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(110.dp).clip(RoundedCornerShape(50)).background(EyeTeal.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = EyeMint, modifier = Modifier.size(46.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("正在安静记录", color = LiveText, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text("屏幕不显示任何内容；结束课堂后可在课程详情查看", color = LiveMuted)
        }
    }
}

@Composable
private fun FinishingOverlay(state: LiveState) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(420.dp)) {
            CircularProgressIndicator(color = EyeMint)
            Spacer(Modifier.height(16.dp))
            Text(state.progressLabel ?: "正在收尾", color = LiveText, style = MaterialTheme.typography.titleMedium)
            state.progress?.let { p ->
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = EyeMint, trackColor = Color(0xFF243941))
            }
        }
    }
}

@Composable
private fun FinishDialog(
    state: LiveState,
    onDismiss: () -> Unit,
    onConfirm: (PostSessionTasks) -> Unit,
) {
    var cloud by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf(true) }
    var export by remember { mutableStateOf(false) }
    var deleteAudio by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(22.dp), color = LivePanel, shadowElevation = 20.dp) {
            Column(Modifier.width(480.dp).padding(26.dp)) {
                Text("结束这节课？", color = LiveText, style = MaterialTheme.typography.headlineSmall)
                Text("已录 ${formatClock(state.elapsedMs)}，${state.lines.size} 句字幕", color = LiveMuted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                FinishOption("云端精修", "上传整段录音重新识别（需配置，产生费用）", cloud) { cloud = it }
                FinishOption("生成课程总结", "用大模型整理大纲、公式与作业", summary) { summary = it }
                FinishOption("导出 Markdown", "存到本地 exports 文件夹", export) { export = it }
                if (state.config.recordAudio) {
                    FinishOption("保存后删除录音", "只保留文字，省磁盘", deleteAudio) { deleteAudio = it }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("继续上课", color = LiveMuted) }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            onConfirm(
                                PostSessionTasks(
                                    cloudReTranscribe = cloud,
                                    generateSummary = summary,
                                    exportMarkdown = export,
                                    deleteAudio = deleteAudio,
                                ),
                            )
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = EyeMint, contentColor = LiveBg),
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("结束并保存")
                    }
                }
            }
        }
    }
}

@Composable
private fun FinishOption(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Column(Modifier.weight(1f)) {
            Text(title, color = LiveText, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, color = LiveMuted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun formatClock(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}
