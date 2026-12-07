package io.github.ztfang.eye.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ztfang.eye.domain.model.AiBackend

/**
 * AI 来源三档选择：全本地 / 混合 / 全 API。
 * 选中态用主题色实底 + 白字，和降噪/ASR 的 ChoiceChip 保持一致。
 */
@Composable
fun AiSourceSelector(
    selected: AiBackend,
    localSupported: Boolean,
    onSelect: (AiBackend) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Segment(
                label = "全本地",
                subtitle = if (localSupported) "离线，不花 API 钱" else "本机不支持（需 Android 9+ / arm64）",
                selected = selected == AiBackend.LOCAL,
                enabled = localSupported,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(AiBackend.LOCAL) },
            )
            Segment(
                label = "混合",
                subtitle = "本地先答，把握不足上云",
                selected = selected == AiBackend.HYBRID,
                enabled = localSupported,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(AiBackend.HYBRID) },
            )
            Segment(
                label = "全 API",
                subtitle = "更快更准，按量计费",
                selected = selected == AiBackend.CLOUD,
                enabled = true,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(AiBackend.CLOUD) },
            )
        }
    }
}

@Composable
private fun Segment(
    label: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val bg =
        when {
            selected -> primary
            enabled -> Color.Transparent
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
        }
    val fg =
        when {
            selected -> Color.White
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        }
    Box(
        modifier =
            modifier
                .height(58.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(bg)
                .then(
                    if (enabled) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column {
            Text(
                label,
                color = fg,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
            Text(
                subtitle,
                color = if (selected) Color.White.copy(alpha = 0.82f) else fg.copy(alpha = 0.55f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
        }
    }
}
