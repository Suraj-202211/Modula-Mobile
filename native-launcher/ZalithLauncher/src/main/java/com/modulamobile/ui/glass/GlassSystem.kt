package com.modulamobile.ui.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.modulamobile.ui.theme.*
import com.modulamobile.ui.state.GlobalState
import com.modulamobile.ui.state.FluxTheme

import androidx.compose.ui.composed

enum class GlassVariant { GOLD, DARK, DEEP, HERO, SOLID_GOLD, OUTLINE_GOLD }

fun Modifier.glass(
    variant: GlassVariant = GlassVariant.DARK,
    radius: Dp = 4.dp
): Modifier = composed {
    val transparency = com.modulamobile.ui.state.LocalUiSettings.current.uiTransparency

    val (bgColor, borderColor) = when (variant) {
        GlassVariant.GOLD         -> ModulaSurface to ModulaGold.copy(alpha = 0.70f)
        GlassVariant.SOLID_GOLD   -> ModulaGold to ModulaGoldHover
        GlassVariant.OUTLINE_GOLD -> Color.Transparent to ModulaGold
        GlassVariant.DARK         -> ModulaSurface.copy(alpha = 0.85f * (1f - transparency).coerceAtLeast(0.1f)) to Color.White.copy(alpha = 0.12f)
        GlassVariant.DEEP         -> ModulaBackground.copy(alpha = 0.90f * (1f - transparency).coerceAtLeast(0.1f)) to Color.Transparent
        GlassVariant.HERO         -> ModulaSurfaceVariant to ModulaGold
    }

    this
        .clip(RoundedCornerShape(radius))
        .background(bgColor)
        .border(if (borderColor != Color.Transparent) 1.dp else 0.dp, borderColor, RoundedCornerShape(radius))
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    variant: GlassVariant = GlassVariant.DARK,
    radius: Dp = 4.dp,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.glass(variant, radius), content = content)
}

@Composable
fun GlassHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.glass(GlassVariant.HERO, 8.dp), content = content)
}

@Composable
fun GlassListItem(
    modifier: Modifier = Modifier,
    variant: GlassVariant = GlassVariant.DARK,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glass(variant, 4.dp)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        content = content
    )
}

@Composable
fun GlassChip(
    text: String,
    modifier: Modifier = Modifier,
    variant: GlassVariant = GlassVariant.DARK,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val boxModifier = modifier
        .glass(if (selected) GlassVariant.GOLD else variant, 4.dp)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 12.dp, vertical = 6.dp)
    Box(
        modifier = boxModifier
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) ModulaGold else ModulaTextPrimary
        )
    }
}

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: GlassVariant = GlassVariant.GOLD,
    enabled: Boolean = true,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
    textStyle: TextStyle = ModulaTypography.labelLarge.copy(
        fontWeight = FontWeight.Black,
        letterSpacing = 1.sp
    )
) {
    val isSolid = variant == GlassVariant.GOLD || variant == GlassVariant.SOLID_GOLD
    val isOutline = variant == GlassVariant.OUTLINE_GOLD

    val containerColor = when {
        isSolid -> ModulaGold
        else -> Color.Transparent
    }
    val contentColor = when {
        isSolid -> ModulaTextOnGold
        isOutline -> ModulaGold
        else -> ModulaTextPrimary
    }
    val borderColor = when {
        isSolid -> ModulaGoldHover
        isOutline -> ModulaGold
        else -> Color.White.copy(alpha = 0.15f)
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = if (isSolid) ModulaGold.copy(alpha = 0.45f) else Color.Transparent,
            disabledContentColor = if (isSolid) ModulaTextOnGold.copy(alpha = 0.60f) else ModulaTextMuted
        ),
        border = BorderStroke(if (isOutline) 1.5.dp else 1.dp, if (enabled) borderColor else borderColor.copy(alpha = 0.35f)),
        contentPadding = PaddingValues(0.dp),
        shape = RoundedCornerShape(4.dp),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(contentPadding)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) contentColor else contentColor.copy(alpha = 0.60f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = textStyle,
                color = if (enabled) contentColor else contentColor.copy(alpha = 0.60f)
            )
        }
    }
}

@Composable
fun GlassGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.border(1.5.dp, if (enabled) ModulaGold else ModulaGold.copy(alpha = 0.35f), RoundedCornerShape(4.dp)),
        shape = RoundedCornerShape(4.dp)
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
            color = if (enabled) ModulaGold else ModulaGold.copy(alpha = 0.5f)
        )
    }
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.1f))
    )
}

@Composable
fun GlassTextField(modifier: Modifier = Modifier, value: String, onValueChange: (String) -> Unit, placeholder: String = "") {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, color = ModulaTextMuted) },
        modifier = modifier.glass(GlassVariant.DARK, 4.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ModulaGold,
            unfocusedBorderColor = Color.Transparent,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            cursorColor = ModulaGold,
            focusedTextColor = ModulaTextPrimary,
            unfocusedTextColor = ModulaTextPrimary
        )
    )
}

@Composable
fun GlassTopBar(modifier: Modifier = Modifier, title: @Composable () -> Unit) {
    Box(modifier = modifier.fillMaxWidth().height(64.dp).background(ModulaBackground), contentAlignment = Alignment.Center) {
        title()
    }
}

@Composable
fun GlassBottomNav(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().height(80.dp).background(ModulaBackground).border(1.dp, ModulaSurfaceElevated),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun GlassSideNav(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.width(240.dp).fillMaxHeight().background(ModulaBackground).padding(16.dp),
        content = content
    )
}

@Composable
fun GlassBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(ModulaGold.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
            .border(1.dp, ModulaGold.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold), color = ModulaGold)
    }
}

@Composable
fun GlassProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(4.dp).background(ModulaSurfaceVariant)) {
        Box(modifier = Modifier.fillMaxWidth(progress).fillMaxHeight().background(ModulaGold))
    }
}

@Composable
fun GlassToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = ModulaGold,
            checkedTrackColor = ModulaGoldGlow40,
            uncheckedThumbColor = ModulaTextMuted,
            uncheckedTrackColor = ModulaSurfaceVariant
        ),
        modifier = modifier
    )
}

@Composable
fun GlassSlider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f) {
    var localValue by androidx.compose.runtime.remember(value) { androidx.compose.runtime.mutableStateOf(value) }
    Slider(
        value = localValue,
        onValueChange = { localValue = it },
        onValueChangeFinished = { onValueChange(localValue) },
        valueRange = valueRange,
        colors = SliderDefaults.colors(
            thumbColor = ModulaGold,
            activeTrackColor = ModulaGold,
            inactiveTrackColor = ModulaSurfaceElevated
        ),
        modifier = modifier
    )
}
