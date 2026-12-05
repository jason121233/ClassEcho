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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.desktop.AppContainer
import io.github.ztfang.eye.desktop.audio.AudioCapture
import io.github.ztfang.eye.desktop.model.ModelManager
import io.github.ztfang.eye.desktop.ui.EyeAquaContainer
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.domain.model.DenoiseMode
import io.github.ztfang.eye.domain.model.SessionConfig
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Preset(val label: String) {
    FULL("全功能"),
    ANSWERS_ONLY("只看答案"),
    QUIET("静默记录"),
    RECORDER("纯录音机"),
}

@Composable
fun StartSessionDialog(
    container: AppContainer,
    onDismiss: () -> Unit,
    onStarted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val defaultName by container.settings.defaultCourseName.collectAsState(initial = "")
    val savedDevice by container.settings.micDevice.collectAsState(initial = "")
    var name by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf<Preset?>(Preset.FULL) }
    var config by remember { mutableStateOf(SessionConfig.FULL) }
    var device by remember { mutableStateOf(savedDevice) }
    var useMultilingual by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var downloadLabel by remember { mutableStateOf("") }
    val devices = remember { AudioCapture.listDevices() }

    LaunchedEffect(Unit) {
        if (name.isBlank()) {
            name = defaultName.ifBlank {
                "课堂 " + SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
            }
        }
        if (device.isBlank()) device = AudioCapture.defaultDevice().orEmpty()
    }

    val modelId = ModelManager.modelIdForAsr(if (useMultilingual) "multilingual" else "x-asr-zh-en")
    var modelReady by remember(modelId) { mutableStateOf(ModelManager.isModelReady(modelId)) }

    Box(
        modifier = Modifier.fillMaxSize().background(Color(0x660C1A22)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier =
                Modifier
                    .width(680.dp)
                    .heightIn(max = 760.dp)
                    .padding(16.dp)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) {},
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 16.dp,
        ) {
            Column(Modifier.padding(26.dp).verticalScroll(rememberScrollState())) {
                Text("开始一节课", style = MaterialTheme.typography.headlineSmall, color = NeutralDark)
                Text("先选这节课要做什么，之后随时可以暂停。", color = InkMuted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(18.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("课程名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(18.dp))
                Text("课堂模式", style = MaterialTheme.typography.titleMedium, color = NeutralDark)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Preset.entries.forEach { p ->
                        val selected = preset == p
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) EyeTeal else Color(0xFFF1F6F7),
                            modifier = Modifier.clickable {
                                preset = p
                                error = null
                                config =
                                    when (p) {
                                        Preset.FULL -> SessionConfig.FULL
                                        Preset.ANSWERS_ONLY -> SessionConfig.ANSWERS_ONLY
                                        Preset.QUIET -> SessionConfig.QUIET_RECORDING
                                        Preset.RECORDER -> SessionConfig.RECORDER_ONLY
                                    }
                            },
                        ) {
                            Text(
                                p.label,
                                color = if (selected) Color.White else NeutralDark,
                                modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                SectionLabel("处理")
                SwitchRow("录音", "保存为 WAV，10 分钟一个分片，崩溃也不丢整节课", config.recordAudio) {
                    config = config.copy(recordAudio = it)
                    preset = null
                }
                SwitchRow("实时转录", "本地离线识别，不上传音频", config.transcribe) {
                    config =
                        config.copy(
                            transcribe = it,
                            liveTranslation = if (it) config.liveTranslation else false,
                            liveQa = if (it) config.liveQa else false,
                        )
                    preset = null
                }
                SwitchRow("实时翻译", "把每句字幕翻成目标语言（用 AI 或云端）", config.liveTranslation) {
                    config = config.copy(liveTranslation = it)
                    preset = null
                }
                SwitchRow("自动答题", "检测到老师提问时，结合最近上下文给答案", config.liveQa) {
                    config = config.copy(liveQa = it)
                    preset = null
                }

                if (config.transcribe) {
                    Spacer(Modifier.height(8.dp))
                    ModelPicker(
                        useMultilingual = useMultilingual,
                        onChange = {
                            useMultilingual = it
                            config = config.copy(asrModel = if (it) "multilingual" else "x-asr-zh-en")
                        },
                        ready = modelReady,
                        downloading = downloading,
                        progress = downloadProgress,
                        label = downloadLabel,
                        onDownload = {
                            scope.launch {
                                downloading = true
                                error = null
                                val r = ModelManager.ensureModel(modelId) { p, l ->
                                    downloadProgress = p
                                    downloadLabel = l
                                }
                                downloading = false
                                r.onSuccess {
                                    modelReady = true
                                    downloadLabel = "模型已就绪"
                                }.onFailure {
                                    error = "模型下载失败：${it.message}"
                                }
                            }
                        },
                    )
                }

                Spacer(Modifier.height(16.dp))
                SectionLabel("显示")
                SwitchRow("原文", "关闭只影响显示，仍然照常转录与答题", config.showOriginal) {
                    config = config.copy(showOriginal = it)
                    preset = null
                }
                SwitchRow("译文", "字幕下方显示译文", config.showTranslation) {
                    config = config.copy(showTranslation = it)
                    preset = null
                }
                SwitchRow("答案", "右侧答题卡", config.showAnswer) {
                    config = config.copy(showAnswer = it)
                    preset = null
                }

                Spacer(Modifier.height(16.dp))
                SectionLabel("麦克风")
                var deviceMenu by remember { mutableStateOf(false) }
                Box {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF4F8F9),
                        modifier = Modifier.fillMaxWidth().clickable { deviceMenu = true },
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, tint = EyeTeal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(device.ifBlank { "系统默认麦克风" }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = InkMuted)
                        }
                    }
                    DropdownMenu(expanded = deviceMenu, onDismissRequest = { deviceMenu = false }) {
                        DropdownMenuItem(text = { Text("系统默认麦克风") }, onClick = { device = ""; deviceMenu = false })
                        devices.forEach { d ->
                            DropdownMenuItem(text = { Text(d) }, onClick = { device = d; deviceMenu = false })
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "录音为 16 kHz 单声道无损 WAV（约 115 MB/小时）；字幕、录音、总结只保存在本机。",
                    color = InkMuted,
                    style = MaterialTheme.typography.labelMedium,
                )

                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFEEEE)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFBA1A1A), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(it, color = Color(0xFFBA1A1A), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, enabled = !starting) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (!config.hasAnyProcessing) {
                                error = "至少开启一项处理（录音 / 转录 / 翻译 / 答题）"
                                return@Button
                            }
                            if (!config.transcribe && (config.liveTranslation || config.liveQa)) {
                                error = "翻译与答题依赖实时转录，请先打开实时转录"
                                return@Button
                            }
                            starting = true
                            error = null
                            scope.launch {
                                if (device.isNotBlank()) container.settings.setMicDevice(device)
                                val result = container.classroom.start(config, name, device.ifBlank { null })
                                starting = false
                                result
                                    .onSuccess { onStarted() }
                                    .onFailure { error = it.message ?: "启动失败" }
                            }
                        },
                        enabled = !starting,
                        shape = RoundedCornerShape(50),
                    ) {
                        if (starting) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (starting) "正在启动…" else "开始上课")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = NeutralDark)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = NeutralDark)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = InkMuted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ModelPicker(
    useMultilingual: Boolean,
    onChange: (Boolean) -> Unit,
    ready: Boolean,
    downloading: Boolean,
    progress: Float,
    label: String,
    onDownload: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFF6FAFA),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("离线识别模型", style = MaterialTheme.typography.bodyLarge, color = NeutralDark)
                    Text(
                        if (useMultilingual) "Nemotron 3.5 多语种 · 约 685 MB" else "X-ASR 中英文 · 约 161 MB",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkMuted,
                    )
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { menu = true }) {
                        Text(if (useMultilingual) "多语种" else "中英文")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("中英文（X-ASR，推荐）") },
                            onClick = { onChange(false); menu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("多语种（Nemotron 3.5）") },
                            onClick = { onChange(true); menu = false },
                        )
                    }
                }
            }
            if (!ready) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (downloading) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = EyeTeal)
                        Spacer(Modifier.width(8.dp))
                        Text("${label.ifBlank { "正在下载" }} ${(progress * 100).toInt()}%", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                    } else {
                        Text("尚未下载，首次使用需要联网", color = Color(0xFF9A5B00), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = onDownload) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("下载模型")
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(4.dp))
                Text("已就绪，本地推理，不上传音频", color = EyeTeal, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
