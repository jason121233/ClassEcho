package io.github.ztfang.eye.ui.session

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.ztfang.eye.data.repository.SummaryCodec
import io.github.ztfang.eye.domain.model.LectureSession
import io.github.ztfang.eye.domain.model.LectureSummary
import io.github.ztfang.eye.domain.model.SessionStatus
import io.github.ztfang.eye.domain.model.SummaryBackend
import io.github.ztfang.eye.ui.components.LatexFormula
import io.github.ztfang.eye.ui.components.MathText
import io.github.ztfang.eye.session.ClassroomEvent
import io.github.ztfang.eye.session.ClassroomSessionManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    var showSummaryPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var moreOpen by remember { mutableStateOf(false) }
    // 导出录音：大文件复制 + 拉起分享面板，期间锁住入口防止连点生成多份
    var exportingAudio by remember { mutableStateOf(false) }
    // 重命名：默认课程名全是“未命名课程”，列表里根本分不清哪节是哪节
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    // 本地模型真实状态：弹窗里不再把“内置未释放”说成随时可用
    val localModel by sessionManager.localModelStatus.collectAsState()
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
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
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
        val summary = remember(current.summaryJson) { SummaryCodec.decode(current.summaryJson) }

        // 动作条：一个主操作 + 「更多」。
        // 旧版把 6 个按钮平铺成两行（云端精修/生成总结/导出/删除录音/删除这节课），
        // 每个都和主操作一样大，用户每次都要在 6 个同等权重的按钮里找。
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { showSummaryPicker = true },
                enabled = progress == null,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (summary.isEmpty()) "生成总结" else "重新生成总结")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        sessionManager
                            .exportMarkdown(sessionId)
                            .onSuccess { path -> shareMarkdown(context, path) }
                            .onFailure {
                                Toast
                                    .makeText(context, "导出失败：${it.message ?: "未知错误"}", Toast.LENGTH_LONG)
                                    .show()
                            }
                    }
                },
                enabled = progress == null,
                shape = RoundedCornerShape(12.dp),
            ) { Text("导出") }
            Box {
                OutlinedButton(onClick = { moreOpen = true }, shape = RoundedCornerShape(12.dp)) { Text("更多") }
                DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("重命名") },
                        onClick = {
                            moreOpen = false
                            renameText = current.courseName
                            showRename = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("云端精修录音") },
                        enabled = current.audioPath != null && progress == null,
                        onClick = {
                            moreOpen = false
                            sessionManager.retranscribeAsync(sessionId)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (exportingAudio) "正在导出录音…" else "导出录音") },
                        enabled = current.audioPath != null && !exportingAudio,
                        onClick = {
                            moreOpen = false
                            exportingAudio = true
                            scope.launch {
                                sessionManager
                                    .exportAudio(sessionId)
                                    .onSuccess { path -> shareAudio(context, path) }
                                    .onFailure {
                                        Toast
                                            .makeText(context, "导出录音失败：${it.message ?: "未知错误"}", Toast.LENGTH_LONG)
                                            .show()
                                    }
                                exportingAudio = false
                            }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("删除录音") },
                        enabled = current.audioPath != null,
                        onClick = {
                            moreOpen = false
                            scope.launch { sessionManager.deleteAudio(sessionId) }
                        },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("删除这节课", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            moreOpen = false
                            showDelete = true
                        },
                    )
                }
            }
        }
        Text(
            text = buildString {
                append("${formatDate(current.startedAt)} · ${formatDuration(current.durationMs)} · ${current.rowCount} 句")
                if (current.audioPath != null && current.audioSizeBytes > 0L) {
                    append(" · 录音 ${formatSize(current.audioSizeBytes)}")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )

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
                        Text("还没有精修稿。在「更多 → 云端精修录音」里上传录音重新识别。", color = MaterialTheme.colorScheme.onSurfaceVariant)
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

    if (showSummaryPicker) {
        AlertDialog(
            onDismissRequest = { showSummaryPicker = false },
            title = { Text("用哪种方式生成总结？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val readiness = localModel.readiness
                    val localCaption =
                        when (readiness) {
                            ClassroomSessionManager.LocalModelReadiness.READY ->
                                "本地 ${localModel.effectiveModel.shortName} · 离线运行，不上传、不计费；长课会慢一些。"
                            ClassroomSessionManager.LocalModelReadiness.PREPARING ->
                                "正在准备本地模型（${(localModel.progress * 100).toInt()}%），完成后自动开始。"
                            ClassroomSessionManager.LocalModelReadiness.NEEDS_PREPARE ->
                                "首次使用需准备本地模型（约 ${localModel.effectiveModel.sizeMb}MB）。"
                            ClassroomSessionManager.LocalModelReadiness.UNAVAILABLE ->
                                "当前设备没有可用的本地模型，请用云端。"
                        }
                    OutlinedButton(
                        onClick = {
                            showSummaryPicker = false
                            sessionManager.summarizeAsync(sessionId, SummaryBackend.LOCAL)
                        },
                        enabled = readiness != ClassroomSessionManager.LocalModelReadiness.UNAVAILABLE,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                if (readiness == ClassroomSessionManager.LocalModelReadiness.READY) "本地模型 · 已就绪" else "本地模型",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                localCaption,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showSummaryPicker = false
                            sessionManager.summarizeAsync(sessionId, SummaryBackend.CLOUD)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("云端模型", fontWeight = FontWeight.SemiBold)
                            Text(
                                "速度快；按 token 计费，需要已配置 API Key",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSummaryPicker = false }) { Text("取消") }
            },
        )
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
    if (showRename) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("重命名这节课") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { if (it.length <= 40) renameText = it },
                    singleLine = true,
                    placeholder = { Text("例如：高数 · 泰勒展开") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRename = false
                        val name = renameText
                        scope.launch { sessionManager.renameSession(sessionId, name) }
                    },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SummaryView(
    summary: LectureSummary,
    session: LectureSession,
) {
    if (summary.isEmpty()) {
        Text("还没有总结。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (summary.title.isNotBlank()) {
        Text(summary.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
    }
    SummarySection("大纲", summary.outline)
    SummarySection("关键结论", summary.keyPoints.map { "${it.timestamp} ${it.point}".trim() })
    // 公式区整条按 LaTeX 排版；其余区域只做行内公式识别，避免误伤普通文本。
    SummarySection("公式", summary.formulas, asMath = true)
    SummarySection("作业 / 考试范围", summary.assignments)
    SummarySection("老师提问", summary.questionsAsked)
    SummarySection("未确认内容", summary.unclear, titleOverride = if (summary.title.contains("原文摘录")) "说明" else null)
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
    asMath: Boolean = false,
    titleOverride: String? = null,
) {
    if (items.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(titleOverride ?: title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    items.forEach { item ->
        if (asMath) {
            // 公式条目通常整条就是 LaTeX（没有 $ 定界符），直接按块排版。
            LatexFormula(
                latex = item,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                fontSize = 17.sp,
            )
        } else {
            MathText(
                text = "• $item",
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun formatDate(ts: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

/**
 * 把导出的 Markdown 交给系统分享面板。
 *
 * 以前导出只写进 Android/data/.../exports，Android 11+ 的文件管理器根本进不去，
 * 提示“已导出”却等于没交付。走 FileProvider + 分享面板后，用户可以直接发到微信/文件/邮件，
 * 也可以选“保存到文件”落到自己能找到的位置。
 */
internal fun shareMarkdown(
    context: Context,
    path: String,
) {
    runCatching {
        val file = java.io.File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(Intent.createChooser(intent, "分享课堂记录"))
    }.onFailure {
        Toast.makeText(context, "分享失败：${it.message ?: "无法打开分享面板"}", Toast.LENGTH_LONG).show()
    }
}

/**
 * 把导出的录音交给系统分享面板。
 *
 * 录音是 m4a（AAC），微信、QQ、邮件、文件管理器都能接收；
 * 用户也可以选“保存到文件”把它挪到自己的目录，不再受 Android/data 沙箱限制。
 */
internal fun shareAudio(
    context: Context,
    path: String,
) {
    runCatching {
        val file = java.io.File(path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "audio/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(Intent.createChooser(intent, "导出课堂录音"))
    }.onFailure {
        Toast.makeText(context, "无法打开分享面板：${it.message ?: "未知错误"}", Toast.LENGTH_LONG).show()
    }
}

internal fun formatClock(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}

private fun formatSize(bytes: Long): String =
    when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
