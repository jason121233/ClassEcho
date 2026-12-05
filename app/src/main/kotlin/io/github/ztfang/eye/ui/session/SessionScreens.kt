package io.github.ztfang.eye.ui.session

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SessionStatus
import io.github.ztfang.eye.session.ClassroomEvent
import io.github.ztfang.eye.session.ClassroomSessionManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 课程列表：所有上过的课，按开始时间倒序。 */
@Composable
fun SessionsScreen(
    sessionManager: ClassroomSessionManager,
    onOpen: (Long) -> Unit,
    onNewCourse: () -> Unit = {},
) {
    val sessions by sessionManager.observeSessions().collectAsState(initial = emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("我的课堂", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("${sessions.size} 节", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onNewCourse) {
                Icon(Icons.Filled.Add, contentDescription = "新建课程", tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (sessions.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有记录。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onNewCourse) { Text("新建第一节课") }
                }
            }
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(sessions, key = { it.id }) { session ->
                    SessionCard(session) { onOpen(session.id) }
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: LectureSession,
    onClick: () -> Unit,
) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(session.courseName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                StatusBadge(session.status)
            }
            Text(
                "${formatDate(session.startedAt)} · ${formatDuration(session.durationMs)} · ${session.rowCount} 句",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (session.audioPath != null) Text("录音 ${formatSize(session.audioSizeBytes)}", style = MaterialTheme.typography.bodySmall)
                if (session.refinedText != null) Text("已精修", style = MaterialTheme.typography.bodySmall)
                if (session.summaryJson != null) Text("有总结", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun StatusBadge(status: SessionStatus) {
    val text =
        when (status) {
            SessionStatus.RECORDING -> "录制中"
            SessionStatus.FINALIZING -> "收尾中"
            SessionStatus.REVIEW -> "已保存"
            SessionStatus.FAILED -> "异常结束"
        }
    val color =
        when (status) {
            SessionStatus.FAILED -> MaterialTheme.colorScheme.error
            SessionStatus.RECORDING -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
}

/** 课程详情：实时稿 / 精修稿 / 总结 三轨 + 后处理动作。 */
@Composable
fun SessionDetailScreen(
    sessionId: Long,
    sessionManager: ClassroomSessionManager,
    onBack: () -> Unit,
) {
    val session by sessionManager.observeSession(sessionId).collectAsState(initial = null)
    val segments by sessionManager.observeSegments(sessionId).collectAsState(initial = emptyList())
    val progress by sessionManager.progress.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var showDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(sessionManager) {
        sessionManager.events.collect { event ->
            when (event) {
                is ClassroomEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
                is ClassroomEvent.Finished ->
                    Toast.makeText(context, "课堂已保存", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Text(
                session?.courseName ?: "课堂详情",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        progress?.let {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                Text("${it.label} ${(it.fraction * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { it.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
        val current = session
        if (current == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }

        // 动作条
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { sessionManager.retranscribeAsync(sessionId) },
                enabled = current.audioPath != null && progress == null,
            ) { Text("云端精修") }
            OutlinedButton(
                onClick = { sessionManager.summarizeAsync(sessionId) },
                enabled = progress == null,
            ) { Text("生成总结") }
            OutlinedButton(
                onClick = { sessionManager.exportAsync(sessionId) },
                enabled = progress == null,
            ) { Text("导出") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { scope.launch { sessionManager.deleteAudio(sessionId) } },
                enabled = current.audioPath != null,
            ) { Text("删除录音") }
            OutlinedButton(onClick = { showDelete = true }) { Text("删除这节课") }
            Spacer(Modifier.weight(1f))
            Text(
                "${formatDate(current.startedAt)} · ${formatDuration(current.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val titles = listOf("实时稿", "精修稿", "总结")
            titles.forEachIndexed { index, title ->
                FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(title) })
            }
        }

        val summary = remember(current.summaryJson) { SummaryCodec.decode(current.summaryJson) }
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            when (tab) {
                0 -> {
                    Text("${current.realtimeText.length} 字", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(current.realtimeText.ifBlank { "（没有实时稿）" }, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (segments.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        Text("时间轴", style = MaterialTheme.typography.titleSmall)
                        segments.forEach { segment ->
                            Text(
                                "${formatClock(segment.startMs)}  ${segment.text}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                1 -> {
                    val text = current.refinedText
                    if (text == null) {
                        Text("还没有精修稿。点上方「云端精修」上传录音重新识别。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("${text.length} 字", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                else -> SummaryView(summary, current)
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("删除这节课？") },
            text = { Text("文字、总结和录音都会删除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDelete = false
                        scope.launch {
                            sessionManager.deleteSession(sessionId)
                            onBack()
                        }
                    },
                ) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SummaryView(
    summary: LectureSummary,
    session: LectureSession,
) {
    if (summary.isEmpty()) {
        Text("还没有总结。点上方「生成总结」用大模型整理这节课。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (summary.title.isNotBlank()) {
        Text(summary.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
    }
    SummarySection("大纲", summary.outline)
    SummarySection("关键结论", summary.keyPoints.map { "${it.timestamp} ${it.point}".trim() })
    SummarySection("公式", summary.formulas)
    SummarySection("作业 / 考试范围", summary.assignments)
    SummarySection("老师提问", summary.questionsAsked)
    SummarySection("未确认内容", summary.unclear)
    Text(
        "由 ${if (session.refinedText != null) "精修稿" else "实时稿"} 生成，建议对照原文核对公式与数字。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SummarySection(
    title: String,
    items: List<String>,
) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    items.forEach { item ->
        Text("• $item", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun formatDate(ts: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

private fun formatClock(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}

private fun formatSize(bytes: Long): String =
    when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
