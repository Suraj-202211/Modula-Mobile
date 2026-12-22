package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modulamobile.ui.components.ModulaBrandedHeader
import com.modulamobile.ui.components.ModulaScreenHeader
import com.modulamobile.ui.components.ModulaSectionHeader
import com.modulamobile.ui.theme.*
import com.movtery.zalithlauncher.BuildConfig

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
            .background(ModulaBgBase)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            ModulaBrandedHeader()
            ModulaScreenHeader(
                title = "More",
                subtitle = "Settings and utilities"
            )
        }

        item { ModulaSectionHeader(title = "Account & Controls") }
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
            ModulaSectionHeader(title = "Launcher & Runtime")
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
            ModulaSectionHeader(title = "Network, Diagnostics & Info")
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

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ModulaBgSurface)
                    .border(1.dp, ModulaBorderSubtle, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ModulaGreen.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = ModulaGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Modula Mobile v${BuildConfig.VERSION_NAME}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AuroraTextPrimary
                    )
                    Text(
                        text = "A modern, lightweight Minecraft launcher",
                        fontSize = 12.sp,
                        color = AuroraTextSecondary
                    )
                }
            }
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
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ModulaBgSurface.copy(alpha = if (enabled) 1f else 0.5f))
            .border(1.dp, ModulaBorderSubtle.copy(alpha = if (enabled) 1f else 0.5f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (enabled) ModulaBgRaised else ModulaBgRaised.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (enabled) AuroraTextPrimary else AuroraTextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) AuroraTextPrimary else AuroraTextMuted
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (enabled) AuroraTextSecondary else AuroraTextMuted
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = AuroraTextMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
