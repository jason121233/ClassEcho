package io.github.ztfang.eye.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ztfang.eye.domain.model.DenoiseMode
import io.github.ztfang.eye.domain.model.PostSessionTasks
import io.github.ztfang.eye.domain.model.SessionConfig

/**
 * 开始一节课面板（v1.3 §6.1）。
 *
 * 交互原则：所有开关默认沿用上次/预设，用户不展开也能一键开始。
 * 处理层开关控制「跑不跑」，显示层开关只控制「看不看」，两者在 UI 上分组呈现。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StartSessionSheet(
    initial: SessionConfig = SessionConfig(),
    defaultCourseName: String = "",
    onDismiss: () -> Unit,
    onStart: (SessionConfig, String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        SessionConfigForm(
            initial = initial,
            defaultCourseName = defaultCourseName,
            onDismiss = onDismiss,
            onStart = onStart,
            showTitle = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 新建课程页（全屏）。与底部「开始一节课」共用同一份表单，避免两套逻辑漂移。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewCourseScreen(
    initial: SessionConfig = SessionConfig(),
    defaultCourseName: String = "",
    onBack: () -> Unit,
    onStart: (SessionConfig, String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Spacer(Modifier.weight(1f))
        }
        SessionConfigForm(
            initial = initial,
            defaultCourseName = defaultCourseName,
            onDismiss = onBack,
            onStart = onStart,
            showTitle = true,
            modifier = Modifier.fillMaxWidth().weight(1f),
            primaryLabel = "创建并开始",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionConfigForm(
    initial: SessionConfig,
    defaultCourseName: String,
    onDismiss: () -> Unit,
    onStart: (SessionConfig, String) -> Unit,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
    primaryLabel: String = "开始记录",
) {
    var config by remember { mutableStateOf(initial) }
    var course by remember { mutableStateOf(defaultCourseName) }

    Column(
        modifier =
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showTitle) {
            Text("开始一节课", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "开关决定这节课跑什么、屏幕上显示什么。下节课会沿用本次配置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

            OutlinedTextField(
                value = course,
                onValueChange = { course = it },
                label = { Text("课程名（可留空）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // 一键预设：FlowRow 自动换行，窄屏不会把“纯录音”压成竖排
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                PresetChip("全功能") { config = SessionConfig.FULL }
                PresetChip("只看答案") { config = SessionConfig.ANSWERS_ONLY }
                PresetChip("静音记录") { config = SessionConfig.QUIET_RECORDING }
                PresetChip("纯录音") { config = SessionConfig.RECORDER_ONLY }
            }

            HorizontalDivider()
            Text("处理层：决定跑不跑", style = MaterialTheme.typography.titleSmall)
            SwitchRow("录音保存", "下课后可回听 / 云端精修", config.recordAudio) {
                config = config.copy(recordAudio = it)
            }
            if (config.recordAudio) {
                SwitchRow("高音质录音", "128 kbps；默认 64 kbps 约 43 MB/90 分钟", config.highQualityAudio) {
                    config = config.copy(highQualityAudio = it)
                }
            }
            SwitchRow("实时转录", "离线 ASR，屏幕上出文字", config.transcribe) {
                config =
                    if (!it && (config.liveTranslation || config.liveQa)) {
                        // 翻译和答题都依赖转录；关掉转录时一并关掉，避免“开着却永远没结果”。
                        config.copy(transcribe = false, liveTranslation = false, liveQa = false)
                    } else {
                        config.copy(transcribe = it)
                    }
            }
            SwitchRow("实时翻译", "逐句翻译，额外消耗电量", config.liveTranslation) {
                config = config.copy(liveTranslation = it, transcribe = config.transcribe || it)
            }
            SwitchRow("实时答题", "检测老师提问并给出答案", config.liveQa) {
                config = config.copy(liveQa = it, transcribe = config.transcribe || it)
            }

            Text("降噪", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DenoiseMode.entries.forEach { mode ->
                    FilterChip(
                        selected = config.denoiseMode == mode,
                        onClick = { config = config.copy(denoiseMode = mode) },
                        label = { Text(mode.displayName) },
                        enabled = mode == DenoiseMode.OFF,
                    )
                }
            }
            if (config.denoiseMode != DenoiseMode.OFF) {
                Text("当前版本未集成降噪模型，该档位暂不可用", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text("默认关：安静教室开降噪可能反而降低识别率", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text("ASR 模型", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = config.asrModel == "x-asr-zh-en",
                    onClick = { config = config.copy(asrModel = "x-asr-zh-en") },
                    label = { Text("X-ASR 中英") },
                )
                FilterChip(
                    selected = config.asrModel == "sense-voice",
                    onClick = { config = config.copy(asrModel = "sense-voice") },
                    label = { Text("SenseVoice") },
                    enabled = false,
                )
            }

            HorizontalDivider()
            Text("显示层：决定看不看（不影响任何处理）", style = MaterialTheme.typography.titleSmall)
            SwitchRow("显示原文", "关掉后仍然照常转录并保存", config.showOriginal) {
                config = config.copy(showOriginal = it)
            }
            SwitchRow("显示译文", "翻译处理仍按上方开关执行", config.showTranslation) {
                config = config.copy(showTranslation = it)
            }
            SwitchRow("显示答案", "提问时在字幕下方单独显示", config.showAnswer) {
                config = config.copy(showAnswer = it)
            }
            if (!config.showOriginal && !config.showTranslation) {
                Text("字幕区会收起，只保留答案区", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!config.hasAnyProcessing) {
                Text("至少开启一项处理，否则这节课没有任何产物", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
                Button(
                    onClick = { onStart(config, course.trim()) },
                    enabled = config.hasAnyProcessing,
                    modifier = Modifier.weight(2f),
                ) { Text(primaryLabel) }
            }
            Spacer(Modifier.height(16.dp))
        }
}

@Composable
private fun PresetChip(
    label: String,
    onClick: () -> Unit,
) {
    FilterChip(selected = false, onClick = onClick, label = { Text(label) })
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 结束面板：四个动作全部由用户勾选，系统不自动上传。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EndSessionSheet(
    durationMs: Long = 0,
    hasAudio: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (PostSessionTasks) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var cloud by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    var deleteAudio by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("结束这节课", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("已记录 ${formatDuration(durationMs)}", style = MaterialTheme.typography.bodyMedium)

            SwitchRow("云端精修", if (hasAudio) "上传录音重新识别，约 ¥${"%.2f".format(durationMs / 60000.0 * 0.006 * 7.2)} / 按实际计费" else "没有录音，无法精修", cloud) {
                if (hasAudio) cloud = it
            }
            SwitchRow("生成课程总结", "用大模型整理大纲、公式、作业", summary) { summary = it }
            SwitchRow("导出 Markdown", "保存到应用导出目录，可分享", export) { export = it }
            SwitchRow("删除录音", "只保留文字，节省空间", if (hasAudio) deleteAudio else false) {
                if (hasAudio) deleteAudio = it
            }

            Text(
                "云端精修与总结会消耗 API 额度；所有上传都由你在这里手动勾选。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("继续记录") }
                Button(
                    onClick = {
                        onConfirm(
                            PostSessionTasks(
                                cloudReTranscribe = cloud && hasAudio,
                                generateSummary = summary,
                                exportMarkdown = export,
                                deleteAudio = deleteAudio && hasAudio,
                            ),
                        )
                    },
                    modifier = Modifier.weight(2f),
                ) { Text("结束并保存") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

internal fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d 小时 %02d 分".format(h, m) else "%d 分 %02d 秒".format(m, s)
}
