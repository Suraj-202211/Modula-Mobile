package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modulamobile.ui.components.ModulaScreenHeader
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
    val themeColors = LocalModulaColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.bgBase),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            ModulaScreenHeader(
                title = "More",
                subtitle = "Launcher settings & utilities",
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        item { TerrainSettingsSectionTitle("Account & Controls") }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Person,
                title = "Accounts",
                subtitle = "Accounts and skins",
                onClick = onOpenAccounts
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Gamepad,
                title = "Controls & Input",
                subtitle = "Touch layouts and input",
                onClick = onOpenControls
            )
        }

        item { TerrainSettingsSectionTitle("Launcher & Runtime") }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Settings,
                title = "Settings",
                subtitle = "Launcher preferences",
                onClick = onOpenSettings
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Memory,
                title = "Java Runtimes",
                subtitle = "Java 8, 17, and 21",
                onClick = onOpenJavaRuntimes
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Tune,
                title = "Renderer",
                subtitle = "Graphics API settings",
                onClick = onOpenRenderer
            )
        }

        item { TerrainSettingsSectionTitle("Network, Diagnostics & Info") }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Groups,
                title = "Multiplayer",
                subtitle = "Peer-to-peer multiplayer",
                onClick = onOpenMultiplayer
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Description,
                title = "Logs",
                subtitle = "Launcher and crash logs",
                onClick = onOpenLogs
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Storage,
                title = "Storage & Backup",
                subtitle = "Unavailable in this release",
                enabled = false,
                onClick = onOpenStorageAndBackup
            )
            MoreRowDivider()
        }
        item {
            MoreSettingRow(
                icon = Icons.Rounded.Info,
                title = "About & Updates",
                subtitle = "Modula Mobile v${BuildConfig.VERSION_NAME}",
                onClick = onOpenAbout
            )
        }
    }
}

@Composable
private fun TerrainSettingsSectionTitle(title: String) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalModulaColors.current.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp)
    )
}

@Composable
private fun MoreRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 56.dp, end = 16.dp),
        thickness = 1.dp,
        color = LocalModulaColors.current.borderSubtle
    )
}

@Composable
private fun MoreSettingRow(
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
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (enabled) LocalModulaColors.current.textSecondary else ModulaTextDisabled,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = if (enabled) LocalModulaColors.current.textPrimary else ModulaTextDisabled
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = if (enabled) LocalModulaColors.current.textSecondary else ModulaTextDisabled
            )
        }
        if (enabled) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = LocalModulaColors.current.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
