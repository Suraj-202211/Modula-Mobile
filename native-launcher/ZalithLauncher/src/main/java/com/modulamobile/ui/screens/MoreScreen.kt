package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.modulamobile.ui.components.AuroraSectionHeader
import com.modulamobile.ui.theme.*

@Composable
fun MoreScreen(
    onOpenAccounts: () -> Unit,
    onOpenControls: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenJavaRuntimes: () -> Unit,
    onOpenRenderer: () -> Unit,
    onOpenMultiplayer: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenStorageAndBackup: () -> Unit,
    onOpenAbout: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalModulaColors.current.bgBase)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp)
    ) {
        item { AuroraSectionHeader(title = "Account & Controls") }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Person,
                title = "Accounts",
                subtitle = "Manage Local accounts and player skins",
                onClick = onOpenAccounts
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Gamepad,
                title = "Controls & Input",
                subtitle = "Touch control layouts and input settings",
                onClick = onOpenControls
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            AuroraSectionHeader(title = "Launcher & Runtime")
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Settings,
                title = "Settings",
                subtitle = "Performance Mode, RAM, themes, and preferences",
                onClick = onOpenSettings
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Memory,
                title = "Java Runtimes",
                subtitle = "Manage Java 8, 17, and 21 runtimes",
                onClick = onOpenJavaRuntimes
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Tune,
                title = "Renderer",
                subtitle = "Graphics API and renderer configuration",
                onClick = onOpenRenderer
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            AuroraSectionHeader(title = "Network, Diagnostics & Info")
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Groups,
                title = "Multiplayer",
                subtitle = "Terracotta peer-to-peer multiplayer",
                onClick = onOpenMultiplayer
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Description,
                title = "Logs",
                subtitle = "View latest launcher and crash logs",
                onClick = onOpenLogs
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Storage,
                title = "Storage & Backup",
                subtitle = "Not yet available",
                enabled = false,
                onClick = onOpenStorageAndBackup
            )
        }
        item {
            MoreUtilityRow(
                icon = Icons.Rounded.Info,
                title = "About & Updates",
                subtitle = "Version info, licenses, and update check",
                onClick = onOpenAbout
            )
        }
    }
}

@Composable
private fun MoreUtilityRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(com.modulamobile.ui.theme.LiteFlowColors.Bg1.copy(alpha = if (enabled) 1f else 0.45f))
            .border(1.dp, com.modulamobile.ui.theme.LiteFlowColors.BorderSubtle.copy(alpha = if (enabled) 1f else 0.45f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (enabled) LocalModulaColors.current.primary else AuroraTextMuted,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ModulaTypography.titleLarge,
                color = if (enabled) AuroraTextPrimary else AuroraTextMuted
            )
            Text(
                text = subtitle,
                style = ModulaTypography.labelSmall,
                color = if (enabled) AuroraTextSecondary else AuroraTextMuted
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = AuroraTextMuted
        )
    }
}
