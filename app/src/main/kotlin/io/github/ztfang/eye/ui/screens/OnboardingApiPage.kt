package io.github.ztfang.eye.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ztfang.eye.domain.model.AiBackend
import io.github.ztfang.eye.domain.model.CloudAsrCatalog
import io.github.ztfang.eye.domain.model.CloudAsrProvider
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.engine.qa.LocalLlmRuntimeState
import io.github.ztfang.eye.engine.translation.llm.LLMProvider
import io.github.ztfang.eye.engine.translation.llm.LlmModelNames
import io.github.ztfang.eye.ui.theme.Dimens
import io.github.ztfang.eye.viewmodel.SettingsViewModel

/**
 * 引导页第 4 页：直接配置 API Key / 模型，并勾选哪些功能共用这一个 Key。
 *
 * 设计取舍：
 *  - 翻译、答题、总结本来就共用同一套 LLM 配置，因此一个 Key 足够；
 *  - 云端语音识别是不同的 /audio/transcriptions 端点，只有 OpenAI / Groq /
 *    硅基流动这类同时提供 LLM 与 ASR 的服务商才能复用同一个 Key；DeepSeek、
 *    Claude 等不提供 ASR，勾选框会明确禁用，避免把无效 Key 写进云端识别。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingApiPage(
    onFinished: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val currentProvider by settingsViewModel.llmProvider.collectAsStateWithLifecycle(initialValue = "")
    val currentKey by settingsViewModel.openAiKey.collectAsStateWithLifecycle(initialValue = "")
    val currentClaudeKey by settingsViewModel.claudeKey.collectAsStateWithLifecycle(initialValue = "")
    val currentKeyProvider by settingsViewModel.openAiKeyProvider.collectAsStateWithLifecycle(initialValue = "")
    val currentUrl by settingsViewModel.llmUrl.collectAsStateWithLifecycle(initialValue = "")
    val currentModel by settingsViewModel.llmModel.collectAsStateWithLifecycle(initialValue = "")
    val localRuntimeState by settingsViewModel.localRuntimeState.collectAsStateWithLifecycle()
    val localSupported = localRuntimeState !is LocalLlmRuntimeState.Unsupported
    val aiBackend by settingsViewModel.aiBackend.collectAsStateWithLifecycle(initialValue = AiBackend.CLOUD)

    var provider by rememberSaveable { mutableStateOf(LLMProvider.DEEP_SEEK) }
    var apiKey by rememberSaveable { mutableStateOf("") }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var initialized by rememberSaveable { mutableStateOf(false) }
    var useTranslation by rememberSaveable { mutableStateOf(true) }
    var useQa by rememberSaveable { mutableStateOf(true) }
    var useSummary by rememberSaveable { mutableStateOf(true) }
    var useCloudAsr by rememberSaveable { mutableStateOf(false) }
    var asrModel by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var showKey by rememberSaveable { mutableStateOf(false) }

    // 推荐模型预取：FireRed 高精度 ASR + 1.5B 答题模型。
    // 首次进入本页先探测缺哪些，缺就弹「现在下载」；下载在单例里跑，跳过引导也不会中断。
    val prefetch by settingsViewModel.prefetchState.collectAsStateWithLifecycle()
    var showPrefetchDialog by remember { mutableStateOf(false) }
    var prefetchPrompted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!prefetchPrompted) {
            prefetchPrompted = true
            if (settingsViewModel.needsRecommendedPrefetch()) showPrefetchDialog = true
        }
    }

    LaunchedEffect(Unit) {
        if (!initialized) {
            val p =
                runCatching { LLMProvider.valueOf(currentProvider) }.getOrDefault(LLMProvider.DEEP_SEEK)
            provider = p
            baseUrl = currentUrl.ifBlank { p.defaultBaseUrl }
            model = currentModel.ifBlank { p.defaultModel }
            apiKey =
                when (p) {
                    LLMProvider.CLAUDE -> currentClaudeKey
                    else -> if (currentKeyProvider == p.name) currentKey else ""
                }
            asrModel = CloudAsrCatalog.OPENAI.models.first().id
            initialized = true
        }
    }

    // 以当前 Base URL 反查可复用的云端识别服务；用户手动改 Base URL 时也能正确匹配
    val cloudProvider: CloudAsrProvider? = CloudAsrCatalog.findByBaseUrl(baseUrl)

    fun selectProvider(target: LLMProvider) {
        provider = target
        baseUrl = target.defaultBaseUrl
        model = target.defaultModel
        error = ""
        val asrProvider = CloudAsrCatalog.findByBaseUrl(target.defaultBaseUrl)
        if (asrProvider != null) {
            asrModel = asrProvider.models.firstOrNull()?.id.orEmpty()
        } else {
            useCloudAsr = false
        }
    }

    fun save() {
        if (apiKey.isBlank() && aiBackend == AiBackend.CLOUD) {
            error = "请填写 API Key，或点「先用本地模型」/「稍后设置」。"
            return
        }
        if (baseUrl.isBlank() || model.isBlank()) {
            error = "请填写 Base URL 和模型。"
            return
        }
        if (apiKey.isNotBlank()) {
            when (provider) {
                LLMProvider.CLAUDE -> settingsViewModel.setClaudeKey(apiKey.trim())
                else -> {
                    settingsViewModel.setOpenAiKey(apiKey.trim())
                    settingsViewModel.setOpenAiKeyProvider(provider.name)
                }
            }
        }
        settingsViewModel.setLlmUrl(baseUrl.trim().trimEnd('/'))
        settingsViewModel.setLlmModel(model.trim())
        settingsViewModel.setLlmProvider(provider.name)

        if (useCloudAsr && cloudProvider != null && apiKey.isNotBlank()) {
            val validAsrModel =
                cloudProvider.models.firstOrNull { it.id == asrModel.trim() }?.id
                    ?: cloudProvider.models.firstOrNull()?.id
            if (validAsrModel != null) {
                settingsViewModel.setCloudAsrBaseUrl(baseUrl.trim().trimEnd('/'))
                settingsViewModel.setCloudAsrApiKey(apiKey.trim())
                settingsViewModel.setCloudAsrModel(validAsrModel)
            }
        }
        settingsViewModel.setApiSharedScopes(
            buildList {
                if (useTranslation) add("translate")
                if (useQa) add("qa")
                if (useSummary) add("summary")
                if (useCloudAsr && cloudProvider != null) add("cloud_asr")
            }.joinToString(","),
        )
        onFinished()
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                )
                .navigationBarsPadding()
                .padding(horizontal = Dimens.ScreenPaddingH)
                .padding(top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "配置 AI",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "翻译、答题、总结，共用一个 Key。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = localSupported) {
                        settingsViewModel.useLocalDefault { onFinished() }
                    },
            colors =
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = if (localSupported) 0.10f else 0.04f),
                ),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (localSupported) "先用本地模型（免费）" else "本机不支持本地模型",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color =
                        if (localSupported) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                        },
                )
                Text(
                    if (localSupported) {
                        // 全量版内置 0.5B+1.5B，精简版只有 0.5B —— 文案不能写死型号，
                        // 否则精简版用户点进本地模式会找不到所说的那个模型。
                        val bundledModel = LocalLlmModel.entries.filter { it.bundled }.maxByOrNull { it.sizeBytes }
                        if (bundledModel != null) {
                            "${bundledModel.shortName} 已内置，不填 Key 也能答题；不联网，不产生费用。"
                        } else {
                            "在「设置 → 本地模型」下载后离线使用，不联网、不产生费用。"
                        }
                    } else {
                        "本地模型需要 arm64 设备（Android 9 及以上）；请继续使用云端 API。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp,
                )
            }
        }

        // 预取进度 / 结果：下载在本页后台进行，离开引导也会继续
        if (prefetch.running || prefetch.finished || prefetch.error != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    ),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when {
                            prefetch.error != null -> "推荐模型下载中断"
                            prefetch.finished -> "推荐模型已就绪"
                            else -> "正在后台下载推荐模型"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        prefetch.error
                            ?: if (prefetch.finished) {
                                "FireRed 和 1.5B 已就绪，并设为默认。"
                            } else {
                                prefetch.message
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (prefetch.error != null) {
                        TextButton(onClick = { settingsViewModel.dismissPrefetchError() }) {
                            Text("知道了")
                        }
                    }
                }
            }
        }

        Text("服务商", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                LLMProvider.DEEP_SEEK,
                LLMProvider.OPEN_AI,
                LLMProvider.CLAUDE,
                LLMProvider.ZHIPU,
                LLMProvider.QWEN,
                LLMProvider.SILICONFLOW,
                LLMProvider.CUSTOM,
            ).forEach { p ->
                FilterChip(
                    selected = provider == p,
                    onClick = { selectProvider(p) },
                    label = { Text(p.displayName) },
                )
            }
        }

        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; error = "" },
            label = { Text("API Key") },
            placeholder = { Text("sk-...") },
            leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
            singleLine = true,
            visualTransformation =
                if (showKey) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
            trailingIcon = {
                Text(
                    text = if (showKey) "隐藏" else "显示",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF2BB3A3),
                    modifier = Modifier.clickable { showKey = !showKey }.padding(8.dp),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; error = "" },
            label = { Text("Base URL") },
            placeholder = { Text(provider.defaultBaseUrl.ifBlank { "https://.../v1" }) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("模型", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (provider.models.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                provider.models.forEach { id ->
                    FilterChip(
                        selected = model == id,
                        onClick = { model = id; error = "" },
                        label = { Text(LlmModelNames.displayName(id)) },
                    )
                }
            }
        }
        OutlinedTextField(
            value = model,
            onValueChange = { model = it; error = "" },
            label = { Text("模型 ID（可手动修改）") },
            placeholder = { Text(provider.defaultModel.ifBlank { "模型 id" }) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (model.isNotBlank()) {
            Text(
                text = "当前：${LlmModelNames.displayName(model)}",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF2BB3A3),
                fontWeight = FontWeight.Medium,
            )
        }

        Text("这个 Key 用于", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        ShareRow("实时翻译字幕", "课堂字幕翻译", useTranslation) { useTranslation = it }
        ShareRow("实时课堂答题", "识别提问并作答", useQa) { useQa = it }
        ShareRow("课程总结", "课后生成笔记", useSummary) { useSummary = it }
        ShareRow(
            label = "云端语音识别（可选）",
            desc =
                if (cloudProvider != null) {
                    "同一 Key 用于课后精修"
                } else {
                    "该服务商不支持语音识别"
                },
            checked = useCloudAsr,
            enabled = cloudProvider != null,
        ) { useCloudAsr = it }

        if (useCloudAsr && cloudProvider != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("云端识别模型", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        cloudProvider.models.forEach { m ->
                            FilterChip(
                                selected = asrModel == m.id,
                                onClick = { asrModel = m.id },
                                label = { Text(m.displayName) },
                            )
                        }
                    }
                    Text(
                        "录音只在你下课后勾选「云端精修」时上传。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (error.isNotBlank()) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(4.dp))
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF2BB3A3), Color(0xFF0B6FC2), Color(0xFF57D6C9))))
                    .clickable { save() },
            contentAlignment = Alignment.Center,
        ) {
            Text("保存并开始使用", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        TextButton(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
            Text("稍后设置", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    // 下载前先问一句：1.8GB 走用户流量不是小事
    if (showPrefetchDialog) {
        AlertDialog(
            onDismissRequest = { showPrefetchDialog = false },
            title = { Text("现在补齐推荐模型？") },
            text = {
                Text(
                    "· 高精度语音识别 FireRed：约 740MB\n" +
                        "· 1.5B 本地答题模型：约 1.1GB\n\n" +
                        "合计约 1.8GB，后台下载；装好自动设为默认。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPrefetchDialog = false
                        settingsViewModel.startRecommendedPrefetch()
                    },
                ) { Text("现在下载") }
            },
            dismissButton = {
                TextButton(onClick = { showPrefetchDialog = false }) { Text("稍后") }
            },
        )
    }
}

@Composable
private fun ShareRow(
    label: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 0.7f else 0.35f))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                .clickable(enabled = enabled) { onCheckedChange(!checked) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 0.8f else 0.45f),
            )
        }
    }
}

