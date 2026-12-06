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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import io.github.ztfang.eye.domain.model.SummaryBackend
import io.github.ztfang.eye.domain.model.TranslationEngine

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
    fireRedReady: Boolean = false,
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
            fireRedReady = fireRedReady,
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
    fireRedReady: Boolean = false,
    translationEngine: TranslationEngine = initial.translationEngine,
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
            fireRedReady = fireRedReady,
            translationEngine = translationEngine,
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
    fireRedReady: Boolean,
    translationEngine: TranslationEngine = initial.translationEngine,
    onDismiss: () -> Unit,
    onStart: (SessionConfig, String) -> Unit,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
    primaryLabel: String = "开始记录",
) {
    var config by remember {
        mutableStateOf(
            initial.copy(
                // 当前 Android 端只实现了「关」；旧配置里若残留 GTCRN/DPDFNet2，
                // 会在灰显档位上“看不见地选中”，这里统一归零。
                denoiseMode = DenoiseMode.OFF,
                // 翻译后端以当前全局设置为准；旧课堂快照里可能是过期值。
                translationEngine = translationEngine,
                asrModel =
                    if (!fireRedReady && initial.asrModel == SessionConfig.ASR_FIRE_RED) {
                        SessionConfig.ASR_X_ASR
                    } else {
                        initial.asrModel
                    },
            ),
        )
    }
    var course by remember { mutableStateOf(defaultCourseName) }
    var advanced by remember { mutableStateOf(false) }

    // 表单内容可滚动，底部「取消 / 创建并开始」固定在屏幕底部：
    // 旧实现把按钮放在滚动流末尾，选项一多就要滑到底才能开始，还留出一大片空白。
    // imePadding：课程名输入框聚焦时软键盘弹出，按钮行必须跟着上移；
    // 否则「创建并开始」被键盘盖住，点上去只会打到键盘（表现为“按钮失效”）。
    Column(
        modifier =
            modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        if (showTitle) {
            Text("开始一节课", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "选一个模式就能开始；要更细的控制再展开「更多设置」。下节课会沿用本次配置。",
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

            // 一句话选模式：三种最常见的目标，选完就能开始。
            // 旧版这里是 4 个预设 chip + 7 个开关 + 3 组 chip（翻译/降噪/ASR）+ 3 个显示开关，
            // 一屏放不下，用户必须先读懂 17 个控件才能上课。细项收进「更多设置」。
            Text("这节课要做什么", style = MaterialTheme.typography.titleSmall)
            ModeOption(
                title = "完整课堂",
                desc = "录音 + 实时字幕 + 翻译 + 课堂答题，课后可生成总结",
                selected = config.sameModeAs(SessionConfig.FULL),
                onClick = { config = SessionConfig.FULL.copy(translationEngine = config.translationEngine) },
            )
            ModeOption(
                title = "只看答案",
                desc = "录音 + 字幕 + 答题，屏幕上只留老师提问和答案",
                selected = config.sameModeAs(SessionConfig.ANSWERS_ONLY),
                onClick = { config = SessionConfig.ANSWERS_ONLY.copy(translationEngine = config.translationEngine) },
            )
            ModeOption(
                title = "纯录音",
                desc = "只存音频，不转录、不联网、零费用",
                selected = config.sameModeAs(SessionConfig.RECORDER_ONLY),
                onClick = { config = SessionConfig.RECORDER_ONLY.copy(translationEngine = config.translationEngine) },
            )

            // 翻译方式：只有开了实时翻译才出现，避免“关着翻译还让人选引擎”。
            if (config.liveTranslation) {
                HorizontalDivider()
                Text("翻译方式", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ChoiceChip(
                        text = "本地 ML Kit",
                        selected = config.translationEngine == TranslationEngine.LOCAL,
                        onClick = { config = config.copy(translationEngine = TranslationEngine.LOCAL) },
                    )
                    ChoiceChip(
                        text = "云端 API",
                        selected = config.translationEngine == TranslationEngine.CLOUD,
                        onClick = { config = config.copy(translationEngine = TranslationEngine.CLOUD) },
                    )
                    ChoiceChip(
                        text = "AI 大模型",
                        selected = config.translationEngine == TranslationEngine.AI,
                        onClick = { config = config.copy(translationEngine = TranslationEngine.AI) },
                    )
                }
                Text(
                    when (config.translationEngine) {
                        TranslationEngine.LOCAL -> "离线运行，不联网、不计费；首次使用某语言对会下载 ML Kit 语言包。"
                        TranslationEngine.CLOUD -> "调用已选的云端服务（Papago / 百度 / DeepL 等），按服务商计费。"
                        TranslationEngine.AI -> "用已配置的大模型逐句翻译，按 token 计费。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            TextButton(
                onClick = { advanced = !advanced },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Text(if (advanced) "收起更多设置" else "更多设置")
            }

            if (advanced) {
                HorizontalDivider()
                Text("处理", style = MaterialTheme.typography.titleSmall)
                SwitchRow("保存录音", "下课后可回听 / 云端精修", config.recordAudio) {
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
                SwitchRow("实时翻译", "逐句翻译成目标语言", config.liveTranslation) {
                    config = config.copy(liveTranslation = it, transcribe = config.transcribe || it)
                }
                SwitchRow("实时答题", "检测老师提问并给出答案", config.liveQa) {
                    config = config.copy(liveQa = it, transcribe = config.transcribe || it)
                }

                Text("识别模型", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip(
                        text = "X-ASR 实时",
                        selected = config.asrModel == SessionConfig.ASR_X_ASR,
                        onClick = { config = config.copy(asrModel = SessionConfig.ASR_X_ASR) },
                    )
                    ChoiceChip(
                        text = if (fireRedReady) "FireRed 高精度" else "FireRed 未下载",
                        selected = config.asrModel == SessionConfig.ASR_FIRE_RED,
                        enabled = fireRedReady,
                        onClick = { config = config.copy(asrModel = SessionConfig.ASR_FIRE_RED) },
                    )
                }
                Text(
                    if (fireRedReady) {
                        "高精度档：仅中文课生效，句末约 1–3 秒定稿；占用约 740MB。"
                    } else {
                        "FireRed 未下载，需先到「设置 → 本地模型 → 语音识别」下载（约 740MB）。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()
                Text("显示", style = MaterialTheme.typography.titleSmall)
                SwitchRow("显示原文", "关掉后仍然照常转录并保存", config.showOriginal) {
                    config = config.copy(showOriginal = it)
                }
                SwitchRow("显示译文", "翻译处理仍按上方开关执行", config.showTranslation) {
                    config = config.copy(showTranslation = it)
                }
                SwitchRow("显示答案", "提问时在字幕下方单独显示", config.showAnswer) {
                    config = config.copy(showAnswer = it)
                }
            }

            if (!config.showOriginal && !config.showTranslation && config.transcribe) {
                Text("字幕区会收起，只保留答案区", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!config.hasAnyProcessing) {
                Text("至少开启一项处理，否则这节课没有任何产物", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(
                onClick = { onStart(config, course.trim()) },
                enabled = config.hasAnyProcessing,
                modifier = Modifier.weight(2f),
            ) { Text(primaryLabel) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ModeOption(
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    androidx.compose.material3.Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        colors =
            androidx.compose.material3.CardDefaults.cardColors(
                containerColor =
                    if (selected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
            ),
        border =
            if (selected) {
                androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Text("已选", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 表单里的「模式」判定：只比较“跑不跑”和“看不看”，不比较翻译引擎与 ASR 模型。
 * 否则用户把翻译方式从本地改成云端，三个模式卡会同时变成未选中，看起来像配置丢了。
 */
private fun SessionConfig.sameModeAs(other: SessionConfig): Boolean =
    recordAudio == other.recordAudio &&
        transcribe == other.transcribe &&
        liveTranslation == other.liveTranslation &&
        liveQa == other.liveQa &&
        showOriginal == other.showOriginal &&
        showTranslation == other.showTranslation &&
        showAnswer == other.showAnswer

/** 旧的预设 chip 已被模式卡取代。 */

/**
 * 单选项：选中态用主题色实底 + onPrimary（白字），未选中留描边，
 * 禁用档位用灰底灰字 + 弱描边，避免“点不动”和“没选中”看起来一样。
 */
@Composable
private fun ChoiceChip(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        },
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surface,
                labelColor = MaterialTheme.colorScheme.onSurface,
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = enabled,
                selected = selected,
                borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                selectedBorderColor = MaterialTheme.colorScheme.primary,
                disabledBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
            ),
    )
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
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    var summaryBackend by remember { mutableStateOf<SummaryBackend?>(null) }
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
            if (summary) {
                Text("总结方式", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ChoiceChip(
                        text = "本地模型（免费）",
                        selected = summaryBackend == SummaryBackend.LOCAL,
                        onClick = { summaryBackend = SummaryBackend.LOCAL },
                    )
                    ChoiceChip(
                        text = "云端模型（计费）",
                        selected = summaryBackend == SummaryBackend.CLOUD,
                        onClick = { summaryBackend = SummaryBackend.CLOUD },
                    )
                }
                Text(
                    when (summaryBackend) {
                        null -> "请选择本地或云端；不选不会生成总结。"
                        SummaryBackend.LOCAL -> "在手机上离线生成，不上传转写稿；长课会明显慢于云端，首次使用会加载约 1.1GB 模型。"
                        SummaryBackend.CLOUD -> "调用已配置的云端大模型，速度快；按 token 计费，需要 API Key。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SwitchRow("导出 Markdown", "保存到应用导出目录，可分享", export) { export = it }
            SwitchRow("删除录音", "只保留文字，节省空间", if (hasAudio) deleteAudio else false) {
                if (hasAudio) deleteAudio = it
            }

            Text(
                when {
                    !summary -> "云端精修会消耗 API 额度；所有上传都由你在这里手动勾选。"
                    summaryBackend == SummaryBackend.LOCAL ->
                        "云端精修会消耗 API 额度；本地总结不上传、不计费。所有上传都由你在这里手动勾选。"
                    summaryBackend == SummaryBackend.CLOUD ->
                        "云端精修与云端总结会消耗 API 额度；所有上传都由你在这里手动勾选。"
                    else -> "已勾选生成总结，请先选择本地或云端。"
                },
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
                                summaryBackend = summaryBackend ?: SummaryBackend.CLOUD,
                                exportMarkdown = export,
                                deleteAudio = deleteAudio && hasAudio,
                            ),
                        )
                    },
                    enabled = !summary || summaryBackend != null,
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
