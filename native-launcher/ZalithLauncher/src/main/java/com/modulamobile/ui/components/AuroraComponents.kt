package com.modulamobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.modulamobile.ui.state.LocalPerformanceMode
import com.modulamobile.ui.theme.*

@Composable
fun AuroraSurface(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    shape: Shape = RoundedCornerShape(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val themeColors = LocalModulaColors.current
    val bgColor = if (selected) themeColors.bgSurface.copy(alpha = 0.85f) else themeColors.bgSurface
    val borderColor = if (selected) themeColors.primary else AuroraBorderSubtle

    Column(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(1.dp, borderColor, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun AuroraHeroCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val performanceMode = LocalPerformanceMode.current
    val baseModifier = modifier
        .clip(shape)
        .let {
            if (performanceMode) it.background(AuroraBg2)
            else it.background(AuroraHeroGradient)
        }
        .border(1.dp, AuroraBorderActive, shape)
        .padding(20.dp)

    Column(modifier = baseModifier, content = content)
}

@Composable
fun AuroraPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    useCyanHighlight: Boolean = false
) {
    val containerColor = if (useCyanHighlight) AuroraCyan else AuroraIndigo
    val contentColor = if (useCyanHighlight) AuroraTextOnAccent else AuroraTextPrimary

    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = AuroraBg3,
            disabledContentColor = AuroraTextDisabled
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AuroraSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = AuroraBg3,
            contentColor = AuroraTextPrimary,
            disabledContainerColor = AuroraBg2,
            disabledContentColor = AuroraTextDisabled
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AuroraOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (enabled) AuroraBorderActive else AuroraBorderSubtle),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = AuroraTextPrimary,
            disabledContentColor = AuroraTextDisabled
        ),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AuroraSectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = ModulaTypography.titleLarge,
        color = AuroraTextPrimary,
        modifier = modifier.padding(vertical = 4.dp)
    )
}

@Composable
fun AuroraStatusBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AuroraProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier
) {
    if (progress != null && progress >= 0f) {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = AuroraCyan,
            trackColor = AuroraBg3,
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    } else {
        LinearProgressIndicator(
            color = AuroraCyan,
            trackColor = AuroraBg3,
            modifier = modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
fun AuroraConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDestructive: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraBg4,
        titleContentColor = AuroraTextPrimary,
        textContentColor = AuroraTextSecondary,
        title = { Text(text = title, style = ModulaTypography.headlineMedium) },
        text = { Text(text = message, style = ModulaTypography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDestructive) AuroraError else AuroraIndigo,
                    contentColor = AuroraTextPrimary
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(confirmText, style = ModulaTypography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel", style = ModulaTypography.labelLarge, color = AuroraTextSecondary)
            }
        }
    )
}

@Composable
fun AuroraGlobalProgressPill(
    title: String,
    progress: Float?,
    onView: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AuroraBg3)
            .border(1.dp, AuroraBorderActive, RoundedCornerShape(12.dp))
            .clickable(onClick = onView)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            progress = { (progress ?: 0f).coerceIn(0f, 1f) },
            color = AuroraCyan,
            trackColor = AuroraBg2,
            strokeWidth = 3.dp,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = ModulaTypography.bodyMedium,
            color = AuroraTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text("Cancel", style = ModulaTypography.labelSmall, color = AuroraTextSecondary)
        }
    }
}

/**
 * Consistent Aurora top screen header for primary and nested destinations.
 * Enforces a minimum 48dp touch target on the optional back button.
 */
@Composable
fun AuroraScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBackClick: (() -> Unit)? = null,
    backContentDescription: String = "Back",
    trailingContent: @Composable (RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBackClick != null) {
            Box(
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AuroraBg2)
                    .border(1.dp, AuroraBorderSubtle, RoundedCornerShape(12.dp))
                    .semantics { contentDescription = backContentDescription }
                    .clickable(onClick = onBackClick),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "←",
                    style = ModulaTypography.titleMedium,
                    color = AuroraTextPrimary
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ModulaTypography.titleLarge,
                color = AuroraTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = ModulaTypography.bodySmall,
                    color = AuroraTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingContent != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                content = trailingContent
            )
        }
    }
}

/**
 * Standardized Aurora empty-state card with optional icon slot and primary action.
 */
@Composable
fun AuroraEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    AuroraSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (icon != null) {
                icon()
                Spacer(modifier = Modifier.height(12.dp))
            }
            Text(
                text = title,
                style = ModulaTypography.titleMedium,
                color = AuroraTextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                style = ModulaTypography.bodyMedium,
                color = AuroraTextSecondary
            )
            if (!actionLabel.isNullOrBlank() && onActionClick != null) {
                Spacer(modifier = Modifier.height(16.dp))
                AuroraPrimaryButton(
                    text = actionLabel,
                    onClick = onActionClick
                )
            }
        }
    }
}

/**
 * Lightweight, Performance-Mode-safe Aurora list row for Versions, Library, and Settings.
 */
@Composable
fun AuroraListItem(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null
) {
    val itemModifier = modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .let { base ->
            if (onClick != null) base.clickable(onClick = onClick) else base
        }

    AuroraSurface(
        modifier = itemModifier,
        selected = selected,
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = ModulaTypography.bodyLarge,
                    color = AuroraTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = ModulaTypography.bodySmall,
                        color = AuroraTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailingContent != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailingContent
                )
            }
        }
    }
}
