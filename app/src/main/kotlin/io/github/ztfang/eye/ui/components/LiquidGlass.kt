package io.github.ztfang.eye.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 底部栏的一个 Tab：路由 + 文案 + 图标。 */
data class GlassTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

/**
 * iOS 风格的「液态玻璃」底部导航栏。
 *
 * 苹果 Liquid Glass 的三个视觉特征，这里都用纯 Compose 复刻：
 *  1. 半透明磨砂底：白色分层渐变 + 极淡的底部内阴影，能透出页面背景；
 *  2. 边缘折射高光：一圈上亮下暗的渐变描边，加一条斜向反光带；
 *  3. 会流动的选中态：选中指示器是一枚会滑行的玻璃药丸，图标带弹性缩放。
 *
 * 不引第三方模糊库：真正的背景模糊需要把窗口内容画进离屏层，成本高且在低端机上掉帧；
 * 页面底色是固定的浅色渐变，分层高光已经足够读出「玻璃」质感。
 */
@Composable
fun LiquidGlassNavBar(
    tabs: List<GlassTab>,
    currentRoute: String?,
    onSelect: (GlassTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val idleTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val shape = RoundedCornerShape(999.dp)
    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)

    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        val innerPad = 6.dp
        val tabWidth = (maxWidth - innerPad * 2) / tabs.size
        // 指示器位置用弹簧动画：换 Tab 时它会「滑」过去，而不是闪现
        val indicatorX by animateDpAsState(
            targetValue = innerPad + tabWidth * selectedIndex + 2.dp,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
            label = "glassIndicator",
        )

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .shadow(
                        elevation = 18.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.20f),
                        spotColor = Color.Black.copy(alpha = 0.14f),
                    ).clip(shape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.72f),
                                Color.White.copy(alpha = 0.40f),
                                Color.White.copy(alpha = 0.54f),
                            ),
                        ),
                    ).border(
                        width = 1.dp,
                        brush =
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.92f),
                                    Color.White.copy(alpha = 0.16f),
                                    Color.White.copy(alpha = 0.60f),
                                ),
                            ),
                        shape = shape,
                    ),
        ) {
            // 顶部高光带：玻璃最上面那条亮边
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.50f), Color.Transparent))),
            )
            // 底部内阴影：让胶囊有厚度
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(14.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.05f)))),
            )
            // 斜向反光带：模拟玻璃表面那一道弧形高光
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent,
                                Color.White.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )

            // 会滑行的选中指示器
            Box(
                Modifier
                    .offset(x = indicatorX)
                    .padding(vertical = 5.dp)
                    .width(tabWidth - 4.dp)
                    .fillMaxHeight()
                    .shadow(
                        elevation = 6.dp,
                        shape = shape,
                        clip = false,
                        ambientColor = primary.copy(alpha = 0.22f),
                        spotColor = Color.Transparent,
                    ).clip(shape)
                    .background(
                        Brush.verticalGradient(
                            listOf(primary.copy(alpha = 0.26f), primary.copy(alpha = 0.12f)),
                        ),
                    ).border(1.dp, Color.White.copy(alpha = 0.70f), shape),
            )

            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = innerPad),
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    val tint by animateColorAsState(
                        targetValue = if (selected) primary else idleTint,
                        animationSpec = tween(220),
                        label = "glassTabTint",
                    )
                    // 未选中时图标略小，选中时弹回原尺寸，形成「吸住」的手感
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1f else 0.90f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                        label = "glassTabScale",
                    )
                    val interaction = remember { MutableInteractionSource() }
                    Column(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                ) { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.labelRes),
                            tint = tint,
                            modifier =
                                Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
