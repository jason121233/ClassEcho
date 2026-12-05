package io.github.ztfang.eye.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// 品牌色：取自应用图标「青绿 → 湖蓝 → 深蓝」渐变。
// 不再跟随 Material You 动态取色，保证所有设备看到同一套课堂回声视觉。
private val EyeMint = Color(0xFF5ED9CE)
private val EyeTeal = Color(0xFF0E93A6)
private val EyeTealDeep = Color(0xFF087E8B)
private val EyeBlue = Color(0xFF0B6FC2)
private val EyeBlueDeep = Color(0xFF084B8A)
private val EyeAquaContainer = Color(0xFFC9F5F1)
private val EyeBlueContainer = Color(0xFFD6E9FF)
private val NeutralDark = Color(0xFF14212B)
private val NeutralLight = Color(0xFFF7FCFD)
private val NeutralVariantLight = Color(0xFFDCEEF0)

// ---------- M3 ColorScheme ----------
private val LightColors =
    lightColorScheme(
        primary = EyeTeal,
        onPrimary = Color.White,
        primaryContainer = EyeAquaContainer,
        onPrimaryContainer = Color(0xFF00363C),
        secondary = EyeBlue,
        onSecondary = Color.White,
        secondaryContainer = EyeBlueContainer,
        onSecondaryContainer = Color(0xFF001D36),
        tertiary = EyeMint,
        onTertiary = Color(0xFF003731),
        tertiaryContainer = Color(0xFFB8F5EC),
        onTertiaryContainer = Color(0xFF00201C),
        background = NeutralLight,
        onBackground = NeutralDark,
        surface = Color.White,
        onSurface = NeutralDark,
        surfaceVariant = NeutralVariantLight,
        onSurfaceVariant = Color(0xFF3D4B4D),
        outline = Color(0xFF6F7F82),
        outlineVariant = Color(0xFFBFD2D5),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
    )

/**
 * App 全局主题入口（Material 3）—— **仅浅色主题**。
 *
 * 视觉基线：应用图标的青蓝渐变。所有页面通过 MaterialTheme.colorScheme 取色；
 * 大面积的欢迎页/首页背景另由 GradientBackground 提供同色系渐变。
 *
 * 为什么固定品牌色：Material You 动态取色会把主色替换成壁纸色，导致图标是青蓝、
 * 界面却是紫/粉，品牌不统一。设置 dynamicColor 参数仅为兼容旧调用，默认 false。
 */
@Composable
fun EyeTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme =
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dynamicLightColorScheme(LocalContext.current)
        } else {
            LightColors
        }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
