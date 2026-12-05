package io.github.ztfang.eye.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.desktop.AppContainer
import io.github.ztfang.eye.desktop.ui.EyeAquaContainer
import io.github.ztfang.eye.desktop.ui.EyeCard
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.EyeTealDeep
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.desktop.ui.Pill
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SessionStatus
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DetailTab(val label: String) {
    REALTIME("实时稿"),
    REFINED("精修稿"),
    SUMMARY("总结"),
}

@Composable
fun SessionDetailScreen(
    container: AppContainer,
    sessionId: Long,
    onBack: () -> Unit,
    toast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val session by container.classroom.observeSession(sessionId).collectAsState(initial = null)
    val engineState by container.classroom.state.collectAsState()
    var tab by remember { mutableStateOf(DetailTab.REALTIME) }
    var confirmDeleteAudio by remember { mutableStateOf(false) }
    var confirmDeleteSession by remember { mutableStateOf(false) }

    val s = session
    if (s == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("课程不存在或已删除", color = InkMuted)
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = InkMuted)
                }
                Column(Modifier.weight(1f)) {
                    Text(s.courseName, style = MaterialTheme.typography.headlineSmall, color = NeutralDark)
                    Text(
                        "${SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.getDefault()).format(Date(s.startedAt))} · ${formatDuration(s.durationMs)} · ${s.rowCount} 句",
                        color = InkMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (s.status == SessionStatus.RECORDING) {
                    Pill("未收尾", Color(0xFF9A5B00), Color(0xFFFFE8C2))
                }
                if (s.audioPath != null) {
                    Spacer(Modifier.width(6.dp))
                    Pill("录音 ${formatSize(s.audioSizeBytes)}", Color(0xFF5A5A5A), Color(0xFFEFEFEF))
                }
            }

            Spacer(Modifier.height(16.dp))
            ActionBar(
                session = s,
                onReTranscribe = {
                    scope.launch {
                        val r = container.classroom.retranscribe(sessionId)
                        r.onFailure { toast("精修失败：${it.message}") }
                    }
                },
                onSummarize = {
                    scope.launch {
                        container.classroom.regenerateSummary(sessionId)
                            .onSuccess { tab = DetailTab.SUMMARY; toast("总结已生成") }
                            .onFailure { toast("总结失败：${it.message}") }
                    }
                },
                onExport = {
                    scope.launch {
                        container.classroom.exportMarkdown(sessionId)
                            .onSuccess { toast("已导出：$it") }
                            .onFailure { toast("导出失败：${it.message}") }
                    }
                },
                onOpenAudio = {
                    s.audioPath?.let { p ->
                        runCatching {
                            Desktop.getDesktop().open(File(p).parentFile)
                        }.onFailure { toast("打开文件夹失败：${it.message}") }
                    }
                },
                onDeleteAudio = { confirmDeleteAudio = true },
                onDeleteSession = { confirmDeleteSession = true },
            )

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DetailTab.entries.forEach { t ->
                    val selected = tab == t
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) EyeTeal else Color.Transparent,
                        modifier = Modifier.clickable { tab = t },
                    ) {
                        Text(
                            t.label,
                            color = if (selected) Color.White else InkMuted,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            EyeCard(modifier = Modifier.weight(1f).fillMaxWidth(), padding = 22) {
                when (tab) {
                    DetailTab.REALTIME -> TranscriptText(s.realtimeText, "还没有实时字幕")
                    DetailTab.REFINED -> TranscriptText(s.refinedText.orEmpty(), "还没有精修稿。点上方「云端精修」上传录音重新识别。")
                    DetailTab.SUMMARY -> SummaryView(SummaryCodec.decode(s.summaryJson), hasSummary = !s.summaryJson.isNullOrBlank())
                }
            }
        }

        if (engineState.progressLabel != null) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                Surface(shape = RoundedCornerShape(18.dp), color = Color.White, shadowElevation = 12.dp) {
                    Column(Modifier.width(380.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = EyeTeal, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(engineState.progressLabel ?: "", style = MaterialTheme.typography.titleMedium, color = NeutralDark)
                        engineState.progress?.let {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = EyeTeal)
                        }
                    }
                }
            }
        }
    }

    if (confirmDeleteAudio) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAudio = false },
            title = { Text("删除录音？") },
            text = { Text("只会删除音频文件，字幕与总结保留。此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteAudio = false
                    scope.launch {
                        container.classroom.deleteAudio(sessionId)
                            .onSuccess { toast("录音已删除") }
                            .onFailure { toast("删除失败：${it.message}") }
                    }
                }) { Text("删除", color = Color(0xFFBA1A1A)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAudio = false }) { Text("取消") } },
        )
    }

    if (confirmDeleteSession) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSession = false },
            title = { Text("删除这节课？") },
            text = { Text("录音、字幕、总结都会删除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteSession = false
                    scope.launch {
                        container.classroom.deleteSession(sessionId)
                            .onSuccess {
                                toast("课程已删除")
                                onBack()
                            }
                            .onFailure { toast("删除失败：${it.message}") }
                    }
                }) { Text("删除", color = Color(0xFFBA1A1A)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteSession = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ActionBar(
    session: LectureSession,
    onReTranscribe: () -> Unit,
    onSummarize: () -> Unit,
    onExport: () -> Unit,
    onOpenAudio: () -> Unit,
    onDeleteAudio: () -> Unit,
    onDeleteSession: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ActionChip("云端精修", Icons.Default.CloudUpload, enabled = session.audioPath != null, onClick = onReTranscribe)
        ActionChip("生成总结", Icons.Default.AutoAwesome, onClick = onSummarize)
        ActionChip("导出 MD", Icons.Default.Description, onClick = onExport)
        if (session.audioPath != null) {
            ActionChip("打开录音", Icons.Default.FolderOpen, onClick = onOpenAudio)
            ActionChip("删录音", Icons.Default.Delete, onClick = onDeleteAudio)
        }
        Spacer(Modifier.weight(1f))
        ActionChip("删除课程", Icons.Default.Delete, danger = true, onClick = onDeleteSession)
    }
}

@Composable
private fun ActionChip(
    text: String,
    icon: ImageVector,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (danger) Color(0xFFFFF0F0) else Color(0xFFF1F7F8),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (!enabled) Color(0xFFB6C4C6) else if (danger) Color(0xFFBA1A1A) else EyeTealDeep,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text,
                color = if (!enabled) Color(0xFFB6C4C6) else if (danger) Color(0xFFBA1A1A) else NeutralDark,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun TranscriptText(text: String, emptyHint: String) {
    if (text.isBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyHint, color = InkMuted)
        }
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NeutralDark,
                    lineHeight = 27.sp,
                    modifier = Modifier.padding(bottom = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun SummaryView(summary: LectureSummary, hasSummary: Boolean) {
    if (!hasSummary || summary.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Summarize, contentDescription = null, tint = Color(0xFFB6C4C6), modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(8.dp))
                Text("还没有课程总结", color = InkMuted)
                Text("点上方「生成总结」，用大模型整理这节课", color = InkMuted, style = MaterialTheme.typography.labelMedium)
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (summary.title.isNotBlank()) {
            Text(summary.title, style = MaterialTheme.typography.headlineSmall, color = NeutralDark)
            Spacer(Modifier.height(14.dp))
        }
        if (summary.outline.isNotEmpty()) {
            SummarySection("大纲") { summary.outline.forEach { BulletLine(it) } }
        }
        if (summary.keyPoints.isNotEmpty()) {
            SummarySection("关键结论") {
                summary.keyPoints.forEach { kp ->
                    BulletLine(("${kp.timestamp}  ${kp.point}").trim(), highlight = true)
                }
            }
        }
        if (summary.formulas.isNotEmpty()) {
            SummarySection("公式") {
                summary.formulas.forEach {
                    Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFFF2F8F9)) {
                        Text(it, modifier = Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
        if (summary.assignments.isNotEmpty()) {
            SummarySection("作业 / 考试范围") { summary.assignments.forEach { BulletLine(it) } }
        }
        if (summary.questionsAsked.isNotEmpty()) {
            SummarySection("老师提问") { summary.questionsAsked.forEach { BulletLine(it) } }
        }
        if (summary.unclear.isNotEmpty()) {
            SummarySection("未确认内容") { summary.unclear.forEach { BulletLine(it, muted = true) } }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SummarySection(title: String, content: @Composable () -> Unit) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = EyeTealDeep)
    Spacer(Modifier.height(8.dp))
    content()
    Spacer(Modifier.height(18.dp))
}

@Composable
private fun BulletLine(text: String, highlight: Boolean = false, muted: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 8.dp)
                .size(6.dp)
                .clip(RoundedCornerShape(50))
                .background(if (highlight) EyeTeal else Color(0xFFB6C4C6)),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (muted) InkMuted else NeutralDark,
            lineHeight = 22.sp,
        )
    }
}
