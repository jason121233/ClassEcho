package io.github.ztfang.eye.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ztfang.eye.domain.model.CloudAsrCatalog
import io.github.ztfang.eye.domain.model.CloudAsrProvider
import io.github.ztfang.eye.ui.theme.Dimens
import io.github.ztfang.eye.viewmodel.SettingsViewModel

/**
 * 云端语音识别设置。
 *
 * 只列 OpenAI 兼容 /audio/transcriptions 的服务商；阿里云百炼、讯飞、腾讯云等
 * 需要专用协议，当前版本不伪装成"可直接用"。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloudAsrSettingsScreen(
    onBack: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val currentBaseUrl by settingsViewModel.cloudAsrBaseUrl.collectAsStateWithLifecycle(initialValue = "")
    val currentApiKey by settingsViewModel.cloudAsrApiKey.collectAsStateWithLifecycle(initialValue = "")
    val currentModel by settingsViewModel.cloudAsrModel.collectAsStateWithLifecycle(initialValue = "")

    var provider by rememberSaveable { mutableStateOf(CloudAsrCatalog.OPENAI.id) }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    var apiKey by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var initialized by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("") }
    var statusIsError by rememberSaveable { mutableStateOf(false) }
    var showKey by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!initialized) {
            val matched = CloudAsrCatalog.findByBaseUrl(currentBaseUrl)
            provider = matched?.id ?: CloudAsrCatalog.CUSTOM.id
            baseUrl = currentBaseUrl
            apiKey = currentApiKey
            model = currentModel
            initialized = true
        }
    }

    val selectedProvider = CloudAsrCatalog.findById(provider) ?: CloudAsrCatalog.CUSTOM

    fun selectProvider(target: CloudAsrProvider) {
        provider = target.id
        baseUrl = target.baseUrl
        model = target.models.firstOrNull()?.id ?: ""
        status = ""
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding(),
    ) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth().height(Dimens.PersonalizationTopBarHeight).padding(horizontal = Dimens.SpaceXs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(Dimens.TopAppBarIconBox)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
                        .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.size(Dimens.SpaceSm))
            Text("云端语音识别", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPaddingH),
            verticalArrangement = Arrangement.spacedBy(Dimens.SpaceMd),
        ) {
            Text(
                text = "课后精修使用。录音只在你点「云端精修」时上传；实时课堂仍然只跑本地 ASR。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("选择服务商", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CloudAsrCatalog.supportedProviders.forEach { p ->
                    FilterChip(
                        selected = provider == p.id,
                        onClick = { selectProvider(p) },
                        label = { Text(p.displayName) },
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(Dimens.CornerLg),
            ) {
                Column(Modifier.fillMaxWidth().padding(Dimens.SpaceMd), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Cloud, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(selectedProvider.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text =
                            when (selectedProvider.id) {
                                "openai" -> "推荐 gpt-4o-transcribe；适合课堂录音整段转写，按分钟计费。"
                                "groq" -> "推荐 whisper-large-v3-turbo；速度快，适合 90 分钟课堂。"
                                "siliconflow" -> "推荐 SenseVoiceSmall；国内直连，中英日韩粤表现好。"
                                else -> "任何实现 POST /audio/transcriptions 的 OpenAI 兼容网关。"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (selectedProvider.note.isNotBlank()) {
                        Text(selectedProvider.note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Base URL") },
                placeholder = { Text("https://api.openai.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                placeholder = { Text(selectedProvider.keyHint) },
                singleLine = true,
                visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Text(
                        text = if (showKey) "隐藏" else "显示",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF0E93A6),
                        modifier = Modifier.clickable { showKey = !showKey }.padding(8.dp),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Text("模型", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (selectedProvider.models.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    selectedProvider.models.forEach { m ->
                        FilterChip(
                            selected = model == m.id,
                            onClick = { model = m.id },
                            label = { Text(m.displayName) },
                        )
                    }
                }
                selectedProvider.models.firstOrNull { it.id == model }?.let { m ->
                    Text(m.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("模型 ID") },
                placeholder = { Text(if (selectedProvider.id == "openai") "gpt-4o-transcribe" else "模型 id") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    if (baseUrl.isBlank() || apiKey.isBlank() || model.isBlank()) {
                        status = "请填写 Base URL、API Key 和模型"
                        statusIsError = true
                        return@Button
                    }
                    settingsViewModel.setCloudAsrBaseUrl(baseUrl.trim().trimEnd('/'))
                    settingsViewModel.setCloudAsrApiKey(apiKey.trim())
                    settingsViewModel.setCloudAsrModel(model.trim())
                    status = "已保存。下课后勾选「云端精修」即可使用。"
                    statusIsError = false
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(Dimens.CornerLg),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E93A6)),
            ) {
                Text("保存云端识别配置", fontWeight = FontWeight.SemiBold)
            }

            if (status.isNotBlank()) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else Color(0xFF2E7D32),
                    fontWeight = FontWeight.Medium,
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(Dimens.CornerLg),
            ) {
                Column(Modifier.fillMaxWidth().padding(Dimens.SpaceMd), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color(0xFF2E7D32))
                        Spacer(Modifier.size(8.dp))
                        Text("建议", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text("• 课堂录音较长：Groq Whisper Turbo 或 OpenAI gpt-transcribe。", style = MaterialTheme.typography.bodySmall)
                    Text("• 国内网络：硅基流动 SenseVoiceSmall，免代理。", style = MaterialTheme.typography.bodySmall)
                    Text("• 阿里云百炼 Paraformer、讯飞、腾讯云需要专用签名/异步接口，本版本暂未接入，不会伪装成可用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(Dimens.SpaceLg))
        }
    }
}

