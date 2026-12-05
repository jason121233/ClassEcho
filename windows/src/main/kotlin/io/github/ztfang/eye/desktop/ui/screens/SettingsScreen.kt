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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.desktop.AppContainer
import io.github.ztfang.eye.desktop.AppPaths
import io.github.ztfang.eye.desktop.audio.AudioCapture
import io.github.ztfang.eye.desktop.data.SecureStore
import io.github.ztfang.eye.desktop.data.SettingsData
import io.github.ztfang.eye.desktop.model.ModelManager
import io.github.ztfang.eye.desktop.ui.EyeAquaContainer
import io.github.ztfang.eye.desktop.ui.EyeCard
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.EyeTealDeep
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.desktop.ui.Pill
import io.github.ztfang.eye.desktop.ui.SectionTitle
import io.github.ztfang.eye.domain.model.CloudTranslationProvider
import io.github.ztfang.eye.domain.model.DisplayMode
import io.github.ztfang.eye.domain.model.SherpaOnnxModel
import io.github.ztfang.eye.domain.model.TranslationEngine
import io.github.ztfang.eye.engine.translation.llm.LLMProvider
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.io.File

private val LANGUAGE_NAMES =
    listOf(
        "zh" to "中文",
        "en" to "English",
        "ja" to "日本語",
        "ko" to "한국어",
        "fr" to "Français",
        "de" to "Deutsch",
        "es" to "Español",
        "ru" to "Русский",
        "bn" to "বাংলা",
    )

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    toast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings = container.settings
    val initial: SettingsData = remember { settings.current }

    var provider by remember { mutableStateOf(initial.llmProvider) }
    var llmUrl by remember {
        mutableStateOf(
            initial.llmUrl.ifBlank {
                runCatching { LLMProvider.valueOf(initial.llmProvider) }.getOrDefault(LLMProvider.OPEN_AI).defaultBaseUrl
            },
        )
    }
    var llmModel by remember {
        mutableStateOf(
            initial.llmModel.ifBlank {
                runCatching { LLMProvider.valueOf(initial.llmProvider) }.getOrDefault(LLMProvider.OPEN_AI).models.firstOrNull().orEmpty()
            },
        )
    }
    var openAiKey by remember { mutableStateOf(SecureStore.decrypt(initial.openAiKeyEnc)) }
    var claudeKey by remember { mutableStateOf(SecureStore.decrypt(initial.claudeKeyEnc)) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    var cloudAsrUrl by remember { mutableStateOf(initial.cloudAsrBaseUrl) }
    var cloudAsrModel by remember { mutableStateOf(initial.cloudAsrModel) }
    var cloudAsrKey by remember { mutableStateOf(SecureStore.decrypt(initial.cloudAsrApiKeyEnc)) }

    var translationEngine by remember { mutableStateOf(initial.translationEngine) }
    var translationProvider by remember { mutableStateOf(initial.cloudTranslationProvider) }
    var translationKey by remember { mutableStateOf(SecureStore.decrypt(initial.cloudTranslationApiKeyEnc)) }
    var sourceLang by remember { mutableStateOf(initial.sourceLanguage) }
    var targetLang by remember { mutableStateOf(initial.targetLanguage) }

    var defaultCourse by remember { mutableStateOf(initial.defaultCourseName) }
    var keepAudio by remember { mutableStateOf(initial.keepAudioByDefault) }
    var micDevice by remember { mutableStateOf(initial.micDevice) }
    var fontSize by remember { mutableStateOf(initial.fontSize) }

    var downloadId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var downloadLabel by remember { mutableStateOf("") }
    var modelRefresh by remember { mutableStateOf(0) }

    fun saveAll() {
        scope.launch {
            settings.setLlmProvider(provider)
            settings.setLlmUrl(llmUrl)
            settings.setLlmModel(llmModel)
            settings.setOpenAiKey(openAiKey)
            settings.setClaudeKey(claudeKey)
            settings.setCloudAsrBaseUrl(cloudAsrUrl)
            settings.setCloudAsrApiKey(cloudAsrKey)
            settings.setCloudAsrModel(cloudAsrModel)
            settings.setTranslationEngine(runCatching { TranslationEngine.valueOf(translationEngine) }.getOrDefault(TranslationEngine.AI))
            settings.setCloudTranslationProvider(
                runCatching { CloudTranslationProvider.valueOf(translationProvider) }.getOrDefault(CloudTranslationProvider.PAPAGO),
            )
            settings.setCloudTranslationApiKey(translationKey)
            settings.setSourceLanguage(sourceLang)
            settings.setTargetLanguage(targetLang)
            settings.setDefaultCourseName(defaultCourse)
            settings.setKeepAudioByDefault(keepAudio)
            settings.setMicDevice(micDevice)
            settings.setFontSize(fontSize)
            toast("设置已保存")
        }
    }

    val devices = remember { AudioCapture.listDevices() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = InkMuted) }
            Text("设置", style = MaterialTheme.typography.headlineSmall, color = NeutralDark, modifier = Modifier.weight(1f))
            BadgeText("Windows 2.0")
            Spacer(Modifier.width(10.dp))
            Button(onClick = { saveAll() }, shape = RoundedCornerShape(50)) { Text("保存设置") }
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------------- 大模型 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("大模型（答题 / 翻译 / 总结）") {
                    Pill(if (provider == "CLAUDE") "Claude" else "OpenAI 兼容", EyeTealDeep, EyeAquaContainer)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "填自己的 Key（BYOK）。Key 用 Windows DPAPI 加密后存在本机，不会写日志或上传。",
                    color = InkMuted,
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.height(14.dp))
                DropdownField(
                    label = "服务商",
                    value = providerLabel(provider),
                    options = LLMProvider.entries.map { it.name to providerDisplay(it) },
                    onSelect = { p ->
                        provider = p
                        val e = runCatching { LLMProvider.valueOf(p) }.getOrNull()
                        if (e != null) {
                            if (llmUrl.isBlank() || LLMProvider.entries.any { it.defaultBaseUrl == llmUrl }) {
                                llmUrl = e.defaultBaseUrl
                            }
                            if (llmModel.isBlank() || LLMProvider.entries.any { it.models.contains(llmModel) }) {
                                llmModel = e.models.firstOrNull().orEmpty()
                            }
                        }
                    },
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Base URL", llmUrl, { llmUrl = it }, Modifier.weight(1.2f), "https://api.openai.com/v1")
                    Field("模型", llmModel, { llmModel = it }, Modifier.weight(0.8f), "gpt-5.1")
                }
                Spacer(Modifier.height(10.dp))
                Field(
                    if (provider == "CLAUDE") "Claude API Key" else "API Key",
                    if (provider == "CLAUDE") claudeKey else openAiKey,
                    { if (provider == "CLAUDE") claudeKey = it else openAiKey = it },
                    Modifier.fillMaxWidth(),
                    "sk-…",
                    password = true,
                    showPassword = showKey,
                    onTogglePassword = { showKey = !showKey },
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                saveAll()
                                testing = true
                                container.llmClient.chat(
                                    listOf("system" to "You are a health check. Reply with OK only.", "user" to "ping"),
                                    maxTokens = 8,
                                )
                                    .let { toast("连接成功：${it.trim().take(20)}") }
                                testing = false
                            }
                        },
                        enabled = !testing,
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = EyeTeal)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("测试连接")
                    }
                    Text("测试会发一次最小请求，可能产生极少费用", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                }
            }

            // ---------------- 云端识别 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("云端精修（可选）")
                Text("OpenAI 兼容 /audio/transcriptions；只在你点「云端精修」时上传整段录音。", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field("Base URL", cloudAsrUrl, { cloudAsrUrl = it }, Modifier.weight(1.2f), "https://api.openai.com/v1")
                    Field("模型", cloudAsrModel, { cloudAsrModel = it }, Modifier.weight(0.8f), "whisper-1")
                }
                Spacer(Modifier.height(10.dp))
                Field("API Key", cloudAsrKey, { cloudAsrKey = it }, Modifier.fillMaxWidth(), "sk-…", password = true)
            }

            // ---------------- 翻译 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("翻译")
                Spacer(Modifier.height(6.dp))
                DropdownField(
                    label = "翻译引擎",
                    value =
                        when (translationEngine) {
                            "AI" -> "AI 翻译（质量最好，需大模型 Key）"
                            "CLOUD" -> "云端翻译 API"
                            else -> "本地离线（Windows 暂无内置模型）"
                        },
                    options =
                        listOf(
                            "AI" to "AI 翻译（推荐）",
                            "CLOUD" to "云端翻译 API",
                            "LOCAL" to "本地离线（暂不可用）",
                        ),
                    onSelect = { translationEngine = it },
                )
                if (translationEngine == "LOCAL") {
                    Text("安卓版的 ML Kit 是 Google Play 服务专属，Windows 上没有等价组件；选 AI 或云端即可。", color = Color(0xFF9A5B00), style = MaterialTheme.typography.labelMedium)
                }
                if (translationEngine == "CLOUD") {
                    Spacer(Modifier.height(10.dp))
                    DropdownField(
                        label = "云端通道",
                        value = translationProvider,
                        options = CloudTranslationProvider.entries.map { it.name to it.name },
                        onSelect = { translationProvider = it },
                    )
                    Spacer(Modifier.height(10.dp))
                    Field("API Key", translationKey, { translationKey = it }, Modifier.fillMaxWidth(), "格式见提示", password = true)
                    Text(
                        "Papago: id:secret · 百度: appid:secret · DeepL: AuthKey · Azure: key[:region] · Google: key",
                        color = InkMuted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DropdownField(
                        label = "源语言",
                        value = LANGUAGE_NAMES.firstOrNull { it.first == sourceLang }?.second ?: sourceLang,
                        options = LANGUAGE_NAMES,
                        onSelect = { sourceLang = it },
                        modifier = Modifier.weight(1f),
                    )
                    DropdownField(
                        label = "目标语言",
                        value = LANGUAGE_NAMES.firstOrNull { it.first == targetLang }?.second ?: targetLang,
                        options = LANGUAGE_NAMES,
                        onSelect = { targetLang = it },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // ---------------- 课堂默认值 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("课堂默认值")
                Spacer(Modifier.height(10.dp))
                Field("默认课程名", defaultCourse, { defaultCourse = it }, Modifier.fillMaxWidth(), "留空则用「课堂 月-日 时:分」")
                Spacer(Modifier.height(6.dp))
                SwitchLine("默认保留录音", "结束后不自动删除音频", keepAudio) { keepAudio = it }
                Spacer(Modifier.height(6.dp))
                DropdownField(
                    label = "麦克风",
                    value = micDevice.ifBlank { "系统默认" },
                    options = listOf("" to "系统默认") + devices.map { it to it },
                    onSelect = { micDevice = it },
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Mic, contentDescription = null, tint = EyeTeal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = { runCatching { Desktop.getDesktop().browse(java.net.URI("ms-settings:privacy-microphone")) } }) {
                        Text("打开 Windows 麦克风隐私设置")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("字幕字号：${fontSize.toInt()} sp", style = MaterialTheme.typography.labelMedium, color = InkMuted)
                androidx.compose.material3.Slider(
                    value = fontSize,
                    onValueChange = { fontSize = it },
                    valueRange = 13f..24f,
                    steps = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // ---------------- 本地模型 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("本地模型")
                Text(
                    "识别在本机完成，音频不出电脑。模型可下载到 ${AppPaths.sherpaModels.absolutePath}",
                    color = InkMuted,
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.height(10.dp))
                ModelRow(
                    model = SherpaOnnxModel.X_ASR_ZH_EN_960MS,
                    ready = remember(modelRefresh) { ModelManager.isModelReady(SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId) },
                    downloading = downloadId == SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId,
                    progress = downloadProgress,
                    label = downloadLabel,
                    onDownload = {
                        scope.launch {
                            downloadId = SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId
                            downloadProgress = 0f
                            ModelManager.ensureModel(SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId) { p, l ->
                                downloadProgress = p
                                downloadLabel = l
                            }.onSuccess { modelRefresh++; toast("中英文模型已就绪") }
                                .onFailure { toast("下载失败：${it.message}") }
                            downloadId = null
                        }
                    },
                    onDelete = {
                        ModelManager.deleteModel(SherpaOnnxModel.X_ASR_ZH_EN_960MS.modelId).onSuccess {
                            modelRefresh++
                            toast("已删除中英文模型")
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                ModelRow(
                    model = SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8,
                    ready = remember(modelRefresh) { ModelManager.isModelReady(SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId) },
                    downloading = downloadId == SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId,
                    progress = downloadProgress,
                    label = downloadLabel,
                    onDownload = {
                        scope.launch {
                            downloadId = SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId
                            downloadProgress = 0f
                            ModelManager.ensureModel(SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId) { p, l ->
                                downloadProgress = p
                                downloadLabel = l
                            }.onSuccess { modelRefresh++; toast("多语种模型已就绪") }
                                .onFailure { toast("下载失败：${it.message}") }
                            downloadId = null
                        }
                    },
                    onDelete = {
                        ModelManager.deleteModel(SherpaOnnxModel.NEMOTRON_3_5_320MS_INT8.modelId).onSuccess {
                            modelRefresh++
                            toast("已删除多语种模型")
                        }
                    },
                )
            }

            // ---------------- 关于 ----------------
            EyeCard(Modifier.fillMaxWidth()) {
                SectionTitle("数据与隐私")
                Spacer(Modifier.height(8.dp))
                InfoLine("数据目录", AppPaths.home.absolutePath)
                InfoLine("版本", "ClassEcho Windows 2.0.0 · 对应安卓 v1.5.8 功能")
                InfoLine("隐私", "录音、字幕、总结只存本机；仅云端精修/大模型请求会联网")
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { runCatching { Desktop.getDesktop().open(AppPaths.home) } }) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("打开数据目录")
                }
            }

            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotBlank()) Text(placeholder, color = Color(0xFFA9BBBE)) },
        singleLine = true,
        modifier = modifier,
        visualTransformation = if (password && !showPassword) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = {
            if (password) {
                IconButton(onClick = { onTogglePassword?.invoke() }) {
                    Icon(
                        if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        tint = InkMuted,
                    )
                }
            }
        },
    )
}

@Composable
private fun DropdownField(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = Color.Transparent,
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF8A9A9D)),
            modifier = Modifier.fillMaxWidth().clickable { expanded = true },
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                Text(label, color = InkMuted, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value, color = NeutralDark, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = InkMuted)
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.width(340.dp)) {
            options.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(key); expanded = false })
            }
        }
    }
}

@Composable
private fun SwitchLine(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = NeutralDark)
            Text(subtitle, color = InkMuted, style = MaterialTheme.typography.labelMedium)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ModelRow(
    model: SherpaOnnxModel,
    ready: Boolean,
    downloading: Boolean,
    progress: Float,
    label: String,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFF5F9FA), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(model.displayName, style = MaterialTheme.typography.bodyLarge, color = NeutralDark)
                    Text(
                        "${model.modelId.take(46)}… · ${formatSize(model.sizeBytes)}",
                        color = InkMuted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (ready) {
                    Pill("已就绪", EyeTealDeep, EyeAquaContainer)
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "删除", tint = InkMuted, modifier = Modifier.size(18.dp))
                    }
                } else {
                    TextButton(onClick = onDownload, enabled = !downloading) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("下载")
                    }
                }
            }
            if (downloading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = EyeTeal)
                Text("${label.ifBlank { "下载中" }} ${(progress * 100).toInt()}%", color = InkMuted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = InkMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(70.dp))
        Text(value, color = NeutralDark, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BadgeText(text: String) {
    Surface(shape = RoundedCornerShape(50), color = Color(0xFFEFF5F6)) {
        Text(text, color = InkMuted, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}

private fun providerLabel(name: String): String =
    runCatching { LLMProvider.valueOf(name) }.getOrNull()?.let { providerDisplay(it) } ?: name

private fun providerDisplay(p: LLMProvider): String =
    when (p) {
        LLMProvider.OPEN_AI -> "OpenAI"
        LLMProvider.OPENROUTER -> "OpenRouter"
        LLMProvider.CLAUDE -> "Anthropic Claude"
        LLMProvider.DEEP_SEEK -> "DeepSeek"
        LLMProvider.ZHIPU -> "智谱 GLM"
        LLMProvider.QWEN -> "通义千问（DashScope）"
        LLMProvider.MINIMAX -> "MiniMax"
        LLMProvider.MIMO -> "小米 MiMo"
        LLMProvider.GEMINI -> "Google Gemini"
        LLMProvider.AGNES -> "Agnes"
        LLMProvider.SILICONFLOW -> "硅基流动"
        LLMProvider.CUSTOM -> "自定义（OpenAI 兼容）"
    }
