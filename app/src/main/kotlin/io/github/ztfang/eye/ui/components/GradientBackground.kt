package io.github.ztfang.eye.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * 青蓝渐变背景，与应用图标的「青绿 → 湖蓝 → 深蓝」一致。
 * 顶部偏薄荷、底部偏浅湖蓝，保证浅色卡片与深色文字可读。
 */
@Composable
fun GradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val gradient =
        Brush.verticalGradient(
            colorStops =
                arrayOf(
                    0.0f to Color(0xFFE4FAF7), // 顶部:浅薄荷
                    0.45f to Color(0xFFEAF7FC), // 中段:浅湖蓝
                    1.0f to Color(0xFFF4FBFF), // 底部:近白
                ),
        )
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(gradient),
    ) {
        content()
    }
}
