package io.github.ztfang.eye.desktop.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 与安卓版 EyeTheme 同一套品牌色：青绿 → 湖蓝 → 深蓝
val EyeMint = Color(0xFF5ED9CE)
val EyeTeal = Color(0xFF0E93A6)
val EyeTealDeep = Color(0xFF087E8B)
val EyeBlue = Color(0xFF0B6FC2)
val EyeBlueDeep = Color(0xFF084B8A)
val EyeAquaContainer = Color(0xFFC9F5F1)
val EyeBlueContainer = Color(0xFFD6E9FF)
val NeutralDark = Color(0xFF14212B)
val NeutralLight = Color(0xFFF7FCFD)
val NeutralVariantLight = Color(0xFFDCEEF0)
val InkMuted = Color(0xFF5B6B70)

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

private val EyeTypography =
    Typography(
        displaySmall = TextStyle(30f, FontWeight.Bold),
        headlineMedium = TextStyle(24f, FontWeight.Bold),
        headlineSmall = TextStyle(20f, FontWeight.SemiBold),
        titleLarge = TextStyle(18f, FontWeight.SemiBold),
        titleMedium = TextStyle(15f, FontWeight.SemiBold),
        bodyLarge = TextStyle(15f, FontWeight.Normal),
        bodyMedium = TextStyle(13.5f, FontWeight.Normal),
        labelLarge = TextStyle(13f, FontWeight.Medium),
        labelMedium = TextStyle(11.5f, FontWeight.Medium),
    )

private fun TextStyle(size: Float, weight: FontWeight) =
    androidx.compose.ui.text.TextStyle(
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = FontFamily.Default,
        lineHeight = (size * 1.45f).sp,
    )

@Composable
fun EyeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, typography = EyeTypography, content = content)
}

@Composable
fun GradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFFF3FDFC), Color(0xFFEDF7FF), Color(0xFFF8FCFD)),
                    ),
                ),
    ) { content() }
}

/** 通用白卡片。 */
@Composable
fun EyeCard(
    modifier: Modifier = Modifier,
    padding: Int = 20,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        shadowElevation = 1.dp,
        tonalElevation = 0.dp,
        contentColor = NeutralDark,
    ) {
        Column(modifier = Modifier.padding(padding.dp), content = content)
    }
}

@Composable
fun Pill(
    text: String,
    color: Color = EyeTeal,
    container: Color = EyeAquaContainer,
) {
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(50))
                .background(container)
                .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SectionTitle(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = NeutralDark)
        trailing?.invoke()
    }
}

@Composable
fun VSpace(height: Int) {
    Spacer(Modifier.height(height.dp))
}

@Composable
fun Bullet(color: Color = EyeTeal, size: Int = 8) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(50))
            .background(color),
    )
}
