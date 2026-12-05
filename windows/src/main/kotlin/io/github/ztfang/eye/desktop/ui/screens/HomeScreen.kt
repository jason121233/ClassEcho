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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import io.github.ztfang.eye.desktop.AppContainer
import io.github.ztfang.eye.desktop.ui.EyeAquaContainer
import io.github.ztfang.eye.desktop.ui.EyeBlue
import io.github.ztfang.eye.desktop.ui.EyeCard
import io.github.ztfang.eye.desktop.ui.EyeMint
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.EyeTealDeep
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.desktop.ui.Pill
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.SessionStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenSession: (Long) -> Unit,
    onSettings: () -> Unit,
    onStarted: () -> Unit,
) {
    val sessions by container.classroom.observeSessions().collectAsState(initial = emptyList())
    var showStart by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 34.dp, vertical = 26.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("课堂回声", style = MaterialTheme.typography.displaySmall, color = NeutralDark)
                    Text("Windows 版 · 实时字幕 / 自动答题 / 课堂录音", color = InkMuted, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "设置", tint = InkMuted)
                }
            }

            Spacer(Modifier.height(22.dp))

            HeroCard(onStart = { showStart = true })

            Spacer(Modifier.height(26.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("最近课堂", style = MaterialTheme.typography.titleLarge, color = NeutralDark)
                Text("${sessions.size} 节", color = InkMuted, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(12.dp))

            if (sessions.isEmpty()) {
                EmptyState()
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(sessions, key = { it.id }) { session ->
                        SessionRow(session, onClick = { onOpenSession(session.id) })
                    }
                    item { Spacer(Modifier.height(20.dp)) }
                }
            }
        }

        if (showStart) {
            StartSessionDialog(
                container = container,
                onDismiss = { showStart = false },
                onStarted = {
                    showStart = false
                    onStarted()
                },
            )
        }
    }
}

@Composable
private fun HeroCard(onStart: () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(listOf(EyeTealDeep, EyeTeal, EyeBlue)),
                )
                .padding(horizontal = 30.dp, vertical = 26.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text("一节课，三种产物", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "边听边转写，老师提问的瞬间给出答案；\n录音、字幕、总结都留在本地。",
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodyLarge,
                lineHeight = 24.sp,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onStart,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = EyeTealDeep),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("开始一节课", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EmptyState() {
    EyeCard(modifier = Modifier.fillMaxWidth(), padding = 34) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(EyeAquaContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, tint = EyeTeal, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text("还没有课堂记录", style = MaterialTheme.typography.titleMedium, color = NeutralDark)
                Spacer(Modifier.height(4.dp))
                Text("点「开始一节课」，麦克风一开就能用。", color = InkMuted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SessionRow(session: LectureSession, onClick: () -> Unit) {
    EyeCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick), padding = 18) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(EyeAquaContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    session.courseName.take(1).ifBlank { "课" },
                    color = EyeTealDeep,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    session.courseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = NeutralDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${formatDate(session.startedAt)} · ${formatDuration(session.durationMs)} · ${session.rowCount} 句" +
                        if (session.audioSizeBytes > 0) " · ${formatSize(session.audioSizeBytes)}" else "",
                    color = InkMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (session.status == SessionStatus.RECORDING) Pill("未收尾", Color(0xFF9A5B00), Color(0xFFFFE8C2))
                if (!session.refinedText.isNullOrBlank()) Pill("精修", EyeBlue, Color(0xFFE3F0FF))
                if (!session.summaryJson.isNullOrBlank()) Pill("总结", EyeTeal, EyeAquaContainer)
                if (session.audioPath != null) Pill("录音", Color(0xFF5A5A5A), Color(0xFFEFEFEF))
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFFB4C4C7), modifier = Modifier.size(20.dp))
            }
        }
    }
}

fun formatDate(ms: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val today = java.util.Calendar.getInstance()
    val sameDay =
        cal.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
    return if (sameDay) {
        "今天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
    } else {
        SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ms))
    }
}

fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d 小时 %02d 分".format(h, m) else "%d 分 %02d 秒".format(m, s)
}

fun formatSize(bytes: Long): String =
    when {
        bytes >= 1024 * 1024 * 1024 -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
