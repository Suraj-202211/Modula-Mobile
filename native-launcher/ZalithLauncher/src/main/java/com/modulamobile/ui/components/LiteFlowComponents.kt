package com.modulamobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.modulamobile.ui.theme.LiteFlowColors
import com.modulamobile.ui.theme.LiteFlowTypography

@Composable
fun LiteCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val bgColor = if (selected) LiteFlowColors.Bg2 else LiteFlowColors.Bg1
    val borderColor = if (selected) LiteFlowColors.Indigo else LiteFlowColors.BorderSubtle
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(16.dp),
        content = content
    )
}

@Composable
fun LiteSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = LiteFlowTypography.label.copy(fontWeight = FontWeight.SemiBold),
        color = LiteFlowColors.TextSecondary,
        modifier = modifier.padding(vertical = 4.dp)
    )
}

@Composable
fun LitePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) LiteFlowColors.Indigo else LiteFlowColors.Bg2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = LiteFlowTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) com.modulamobile.ui.theme.ModulaTextOnGreen else LiteFlowColors.TextMuted
        )
    }
}

@Composable
fun LiteStatusBadge(
    text: String,
    color: Color = LiteFlowColors.Cyan,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = LiteFlowTypography.label,
            color = color
        )
    }
}
