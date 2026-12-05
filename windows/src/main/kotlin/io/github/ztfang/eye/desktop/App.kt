package io.github.ztfang.eye.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.ztfang.eye.desktop.session.ClassroomEvent
import io.github.ztfang.eye.desktop.ui.EyeCard
import io.github.ztfang.eye.desktop.ui.EyeTeal
import io.github.ztfang.eye.desktop.ui.EyeTheme
import io.github.ztfang.eye.desktop.ui.GradientBackground
import io.github.ztfang.eye.desktop.ui.InkMuted
import io.github.ztfang.eye.desktop.ui.NeutralDark
import io.github.ztfang.eye.desktop.ui.screens.HomeScreen
import io.github.ztfang.eye.desktop.ui.screens.LiveScreen
import io.github.ztfang.eye.desktop.ui.screens.OnboardingScreen
import io.github.ztfang.eye.desktop.ui.screens.SessionDetailScreen
import io.github.ztfang.eye.desktop.ui.screens.SettingsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen

    data class Detail(val id: Long) : Screen

    data object Settings : Screen
}

@Composable
fun AppRoot(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var screen by remember {
        mutableStateOf<Screen>(
            if (System.getenv("CLASSEHCO_PREVIEW") == "settings") Screen.Settings else Screen.Home,
        )
    }
    var toast by remember { mutableStateOf<String?>(null) }
    val live by container.classroom.state.collectAsState()
    val showOnboarding by container.settings.showOnboarding.collectAsState(initial = null)

    LaunchedEffect(Unit) {
        container.classroom.events.collect { event ->
            when (event) {
                is ClassroomEvent.Message -> toast = event.text
                is ClassroomEvent.Finished -> {
                    screen = Screen.Detail(event.sessionId)
                    toast =
                        if (event.exportPath != null) {
                            "课堂已保存，Markdown 已导出"
                        } else {
                            "课堂已保存"
                        }
                }
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(4_000)
            toast = null
        }
    }

    GradientBackground {
        val previewMode = System.getenv("CLASSEHCO_PREVIEW")
        val onboarding = showOnboarding == true && previewMode == null
        Row(Modifier.fillMaxSize()) {
            if (!onboarding && !(live.isActive || live.finishing || previewMode == "live")) {
                NavRail(
                    current = screen,
                    onHome = { screen = Screen.Home },
                    onSettings = { screen = Screen.Settings },
                )
            }
            Box(Modifier.fillMaxSize()) {
                val preview = previewMode
                if (preview == "live") {
                    LiveScreen(
                        state = previewLiveState(),
                        onPause = {},
                        onResume = {},
                        onFinish = {},
                    )
                } else if (live.isActive || live.finishing) {
                    LiveScreen(
                        state = live,
                        onPause = container.classroom::pause,
                        onResume = container.classroom::resume,
                        onFinish = { tasks ->
                            scope.launch {
                                container.classroom.finishSession(tasks)
                            }
                        },
                    )
                } else {
                    when (val s = screen) {
                        Screen.Home ->
                            HomeScreen(
                                container = container,
                                onOpenSession = { screen = Screen.Detail(it) },
                                onSettings = { screen = Screen.Settings },
                                onStarted = { toast = null },
                            )

                        is Screen.Detail ->
                            SessionDetailScreen(
                                container = container,
                                sessionId = s.id,
                                onBack = { screen = Screen.Home },
                                toast = { toast = it },
                            )

                        Screen.Settings ->
                            SettingsScreen(
                                container = container,
                                onBack = { screen = Screen.Home },
                                toast = { toast = it },
                            )
                    }
                }

                toast?.let {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = NeutralDark,
                        shadowElevation = 8.dp,
                    ) {
                        Text(
                            it,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                if (showOnboarding == true && preview == null) {
                    OnboardingScreen(container = container)
                }
            }
        }
    }
}

@Composable
private fun NavRail(
    current: Screen,
    onHome: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .width(78.dp)
                .fillMaxHeight()
                .background(Color.White.copy(alpha = 0.72f))
                .padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(EyeTeal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text("回声", fontSize = 11.sp, color = InkMuted, fontWeight = FontWeight.Medium)
        VSpace(14)
        RailButton(Icons.Default.Home, "课程", current is Screen.Home || current is Screen.Detail, onHome)
        RailButton(Icons.Default.Settings, "设置", current is Screen.Settings, onSettings)
    }
}

@Composable
private fun VSpace(dp: Int) {
    Box(Modifier.size(0.dp, dp.dp))
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .width(60.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (selected) EyeTeal else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (selected) Color.White else InkMuted, modifier = Modifier.size(20.dp))
        }
        Text(label, fontSize = 11.sp, color = if (selected) EyeTeal else InkMuted)
    }
}

private fun previewLiveState(): io.github.ztfang.eye.desktop.session.LiveState =
    io.github.ztfang.eye.desktop.session.LiveState(
        courseName = "软件工程导论 · 第 6 讲",
        config = io.github.ztfang.eye.domain.model.SessionConfig.FULL,
        elapsedMs = 1_283_000,
        level = 0.62f,
        lines =
            listOf(
                io.github.ztfang.eye.domain.model.SubtitleLine(
                    sourceText = "今天我们讲软件生命周期的五个阶段。",
                    translatedText = "Today we cover the five stages of the software life cycle.",
                    subtitleType = io.github.ztfang.eye.domain.model.SubtitleType.FINAL,
                ),
                io.github.ztfang.eye.domain.model.SubtitleLine(
                    sourceText = "需求分析阶段最重要的产出是需求规格说明书。",
                    translatedText = "The most important deliverable in requirements analysis is the SRS document.",
                    subtitleType = io.github.ztfang.eye.domain.model.SubtitleType.FINAL,
                ),
                io.github.ztfang.eye.domain.model.SubtitleLine(
                    sourceText = "设计阶段要把需求转换成可实现的模块结构。",
                    translatedText = "The design phase converts requirements into an implementable module structure.",
                    subtitleType = io.github.ztfang.eye.domain.model.SubtitleType.FINAL,
                ),
            ),
        partialText = "测试阶段的核心目标是发现",
        partialTranslation = "The core goal of testing is to find",
        detectedQuestion = "软件生命周期包括哪几个阶段？",
        thinking = true,
        answers =
            listOf(
                io.github.ztfang.eye.domain.model.QaResult(
                    isQuestion = true,
                    confidence = 0.93f,
                    question = "瀑布模型和敏捷模型最大的区别是什么？",
                    answer = "瀑布模型按阶段线性推进，需求在前期冻结；敏捷以短迭代交付可用软件，需求可以持续调整。",
                ),
            ),
    )
