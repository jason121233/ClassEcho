package io.github.ztfang.eye.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.R
import io.github.ztfang.eye.ui.theme.Dimens
import kotlinx.coroutines.launch

/**
 * 新手教程 / 首次引导。
 *
 * 版式遵循 Material Onboarding 的「Top User Benefits」结构：
 *  - 每屏只讲一件事，标题 1 行、说明最多 2 行；
 *  - 视觉在上、文案在下，正文不再堆参数和路径；
 *  - 底部固定主按钮 + 跳过，进度点常驻；
 *  - 进阶配置（API）只在首次安装出现，回放教程不重复。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    replay: Boolean = false,
) {
    val pageCount = if (replay) 4 else 5
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val coroutineScope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage
    val showBottomControls = replay || currentPage < pageCount - 1

    fun nextPage() {
        if (currentPage < pageCount - 1) {
            coroutineScope.launch { pagerState.animateScrollToPage(currentPage + 1) }
        } else {
            onFinished()
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFE4FAF7), Color(0xFFEAF7FC), Color(0xFFF4FBFF)),
                    ),
                ),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(bottom = if (showBottomControls) 164.dp else 0.dp),
        ) { page ->
            when (page) {
                0 -> WelcomePage()
                1 -> StartClassPage()
                2 -> ClassroomPage()
                3 -> AfterClassPage()
                4 -> OnboardingApiPage(onFinished = onFinished)
            }
        }

        if (showBottomControls) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xFFF4FBFF))),
                        ),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .navigationBarsPadding()
                        .padding(horizontal = Dimens.ScreenPaddingH)
                        .padding(top = 14.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(pageCount) { index ->
                        val selected = currentPage == index
                        Box(
                            modifier =
                                Modifier
                                    .size(if (selected) 10.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) {
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFF2BB3A3), Color(0xFF0B6FC2)),
                                            )
                                        } else {
                                            Brush.horizontalGradient(
                                                listOf(
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                                                ),
                                            )
                                        },
                                    ),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF2BB3A3), Color(0xFF0B6FC2), Color(0xFF57D6C9)),
                                ),
                            ).clickable(onClick = { nextPage() }, role = Role.Button),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text =
                            when {
                                replay && currentPage == pageCount - 1 -> "完成教程"
                                !replay && currentPage == pageCount - 2 -> "下一步：配置 AI（可选）"
                                currentPage == 0 -> "开始了解"
                                else -> "下一步"
                            },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
                TextButton(onClick = onFinished) {
                    Text(
                        text = if (replay) "关闭" else "跳过",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 页面骨架
// ---------------------------------------------------------------------------

@Composable
private fun TutorialPage(
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                )
                .padding(horizontal = 28.dp)
                .padding(top = 20.dp, bottom = 24.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp,
            )
            Spacer(Modifier.height(26.dp))
            content()
        }
    }
}

/** 白色圆角视觉卡：放界面示意、手机框、流程图。 */
@Composable
private fun VisualCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White.copy(alpha = 0.92f))
                .border(1.dp, Color.White, RoundedCornerShape(24.dp))
                .padding(16.dp),
        content = content,
    )
}

/** 页面底部的单行提示。 */
@Composable
private fun HintLine(text: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFEAF7F5))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = Color(0xFF0B6FC2),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}

/** 手机外框：让示意图看起来像真实界面，而不是又一张文字卡。 */
@Composable
private fun PhoneFrame(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White)
                .border(1.5.dp, Color(0xFF0B6FC2).copy(alpha = 0.12f), RoundedCornerShape(28.dp))
                .padding(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .width(42.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0B6FC2).copy(alpha = 0.14f))
                    .align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** 小圆角标签。 */
@Composable
private fun TinyPill(
    text: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (selected) Color(0xFF0B6FC2) else Color(0xFFEAF3F7))
                .border(
                    1.dp,
                    if (selected) Color.Transparent else Color(0xFFD7E6EF),
                    RoundedCornerShape(9.dp),
                ).padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else Color(0xFF5D7285),
        )
    }
}

// ---------------------------------------------------------------------------
// 1. 欢迎：一张主视觉 + 一句副标题
// ---------------------------------------------------------------------------

@Composable
private fun WelcomePage() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                )
                .padding(horizontal = 32.dp)
                .padding(bottom = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.onboarding_hero),
                contentDescription = null,
                modifier = Modifier.size(250.dp),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.height(26.dp))
            Text(
                text = "上课，只管听",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "录音、转写、答题、总结。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 2. 开课：界面示意 + 两个步骤
// ---------------------------------------------------------------------------

@Composable
private fun StartClassPage() {
    TutorialPage(
        title = "开始一节课",
        subtitle = "填个课程名，或者直接开始。",
    ) {
        VisualCard {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0xFFF1F7FA))
                        .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("课程名", fontSize = 12.sp, color = Color(0xFF7D8F9E))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TinyPill("X-ASR 实时", selected = true)
                TinyPill("FireRed 高精度")
            }
            Spacer(Modifier.height(14.dp))
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF2BB3A3), Color(0xFF0B6FC2)))),
                contentAlignment = Alignment.Center,
            ) {
                Text("开始上课", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "课程名可以留空，识别模型进课堂也能改。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------
// 3. 课堂：三块面板示意 + 三个操作
// ---------------------------------------------------------------------------

@Composable
private fun ClassroomPage() {
    TutorialPage(
        title = "一块屏，三件事",
        subtitle = "转写、答题、总结，同时进行。",
    ) {
        PhoneFrame(modifier = Modifier.height(396.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TinyPill("结束")
                Spacer(Modifier.width(8.dp))
                Text(
                    "高数 · 12:34",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                TinyPill("暂停")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TinyPill("文字提问", modifier = Modifier.weight(1f))
                TinyPill("拍照搜题", modifier = Modifier.weight(1f))
                TinyPill("课堂设置", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            PanelMock("实时转写", "老师刚刚说……", Color(0xFF2BB3A3), 84.dp)
            Spacer(Modifier.height(7.dp))
            PanelMock("课堂答题", "这道题的答案是……", Color(0xFF5B8DEF), 58.dp)
            Spacer(Modifier.height(7.dp))
            PanelMock("实时总结", "本节大纲 · 3 段", Color(0xFF8B7CF6), 64.dp)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TinyPill("课堂", selected = true, modifier = Modifier.weight(1f))
                TinyPill("对话", modifier = Modifier.weight(1f))
                TinyPill("设置", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PanelMock(
    title: String,
    body: String,
    accent: Color,
    height: androidx.compose.ui.unit.Dp,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.07f))
                .border(1.dp, accent.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(title, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = accent)
        Spacer(Modifier.height(4.dp))
        Text(body, fontSize = 9.sp, color = Color(0xFF6F8290), lineHeight = 13.sp)
    }
}

// ---------------------------------------------------------------------------
// 4. 课后与设置：流程 + 四个入口
// ---------------------------------------------------------------------------

@Composable
private fun AfterClassPage() {
    TutorialPage(
        title = "下课，笔记带走",
        subtitle = "大纲、公式、作业，都能导出。",
    ) {
        VisualCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                FlowNode("结束", Color(0xFF2BB3A3))
                Text("→", fontSize = 20.sp, color = Color(0xFF8FB0C2))
                FlowNode("总结", Color(0xFF5B8DEF))
                Text("→", fontSize = 20.sp, color = Color(0xFF8FB0C2))
                FlowNode("导出", Color(0xFF8B7CF6))
            }
            Spacer(Modifier.height(18.dp))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF4F9FC))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Description,
                    contentDescription = null,
                    tint = Color(0xFF0B6FC2),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "高数_第12讲.md",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        "Markdown 文件",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("已导出", fontSize = 10.sp, color = Color(0xFF2BB3A3))
            }
        }
        Spacer(Modifier.height(18.dp))
        HintLine("课程内容默认留在本机。")
    }
}

@Composable
private fun FlowNode(label: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.14f))
                    .border(1.dp, color.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF35566B))
    }
}
