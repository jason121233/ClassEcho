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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.desktop.AppContainer
import io.github.ztfang.eye.desktop.data.SecureStore
import io.github.ztfang.eye.desktop.ui.EyeBlue
import io.github.ztfang.eye.desktop.ui.EyeMint
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.EyeTealDeep
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.desktop.ui.Pill
import io.github.ztfang.eye.engine.translation.llm.LLMProvider
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(container: AppContainer) {
    val scope = rememberCoroutineScope()
    val settings = container.settings
    val initial = remember { settings.current }
    var step by remember { mutableStateOf(0) }
    var language by remember { mutableStateOf(initial.interfaceLanguage.ifBlank { "zh" }) }
    var provider by remember { mutableStateOf(initial.llmProvider.ifBlank { "OPEN_AI" }) }
    var url by remember { mutableStateOf(initial.llmUrl.ifBlank { LLMProvider.OPEN_AI.defaultBaseUrl }) }
    var model by remember { mutableStateOf(initial.llmModel.ifBlank { "gpt-5.1" }) }
    var key by remember { mutableStateOf(SecureStore.decrypt(initial.openAiKeyEnc)) }
    var finishing by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(Color(0xFFEFFDFB), Color(0xFFE8F3FF)))),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(26.dp), color = Color.White, shadowElevation = 12.dp) {
            Column(Modifier.width(620.dp).padding(34.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(EyeTeal), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("课堂回声", style = MaterialTheme.typography.headlineSmall, color = NeutralDark)
                        Text("Windows 版 · 第一次使用", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(3) { i ->
                            Box(
                                Modifier
                                    .size(if (i == step) 20.dp else 7.dp, 7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (i == step) EyeTeal else Color(0xFFD3E2E5)),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                when (step) {
                    0 -> {
                        Text("像上课一样用它", style = MaterialTheme.typography.headlineMedium, color = NeutralDark)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "开始一节课，它会同时做三件事：\n\n· 把老师的话实时转成字幕（本地识别）\n· 录音留档，课后可云端精修\n· 听到提问，结合上下文给答案",
                            style = MaterialTheme.typography.bodyLarge,
                            color = NeutralDark,
                            lineHeight = 26.sp,
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LangChip("中文界面", language == "zh") { language = "zh" }
                            LangChip("English UI", language == "en") { language = "en" }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("界面语言会在下个版本完整覆盖英文；当前以中文为主。", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                    }

                    1 -> {
                        Text("先允许麦克风", style = MaterialTheme.typography.headlineMedium, color = NeutralDark)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Mic, contentDescription = null, tint = EyeTeal)
                            Spacer(Modifier.width(8.dp))
                            Text("Windows 首次录音时会弹权限；若没声音，检查 设置 → 隐私和安全性 → 麦克风。", color = NeutralDark, lineHeight = 24.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = EyeTeal)
                            Spacer(Modifier.width(8.dp))
                            Text("识别与录音都在本机完成；只有你主动点「云端精修」或用大模型答题时才联网。", color = NeutralDark, lineHeight = 24.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFFF3F9FA)) {
                            Text(
                                "首次开始课堂时，会自动检查离线识别模型（X-ASR 中英文，约 161 MB）。开发机已有内置模型则直接可用。",
                                modifier = Modifier.padding(14.dp),
                                color = InkMuted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }

                    else -> {
                        Text("可选：填一个大模型", style = MaterialTheme.typography.headlineMedium, color = NeutralDark)
                        Spacer(Modifier.height(6.dp))
                        Text("答题、翻译、总结都靠它。现在不填也能录音和转写，之后在设置里补。", color = InkMuted, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(16.dp))
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFF4F8F9),
                                modifier = Modifier.fillMaxWidth().clickable { menu = true },
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(provider, modifier = Modifier.weight(1f))
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = InkMuted)
                                }
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                LLMProvider.entries.forEach { p ->
                                    DropdownMenuItem(
                                        text = { Text(p.name) },
                                        onClick = {
                                            provider = p.name
                                            url = p.defaultBaseUrl
                                            model = p.models.firstOrNull().orEmpty()
                                            menu = false
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("模型") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(
                                value = key,
                                onValueChange = { key = it },
                                label = { Text("API Key") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Key 使用 Windows DPAPI 加密，仅当前账户可解密。", color = InkMuted, style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(Modifier.height(28.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (step > 0) {
                        TextButton(onClick = { step-- }) { Text("上一步") }
                    }
                    Spacer(Modifier.weight(1f))
                    if (step < 2) {
                        Button(
                            onClick = { step++ },
                            shape = RoundedCornerShape(50),
                        ) { Text("下一步") }
                    } else {
                        Button(
                            onClick = {
                                finishing = true
                                scope.launch {
                                    settings.setInterfaceLanguage(language)
                                    settings.setLlmProvider(provider)
                                    settings.setLlmUrl(url)
                                    settings.setLlmModel(model)
                                    settings.setOpenAiKey(key)
                                    settings.setShowOnboarding(false)
                                    finishing = false
                                }
                            },
                            shape = RoundedCornerShape(50),
                            enabled = !finishing,
                        ) {
                            if (finishing) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                            }
                            Text("开始使用")
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = {
                            scope.launch { settings.setShowOnboarding(false) }
                        }) { Text("稍后配置", color = InkMuted) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LangChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) EyeTeal else Color(0xFFF1F6F7),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text,
            color = if (selected) Color.White else NeutralDark,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
