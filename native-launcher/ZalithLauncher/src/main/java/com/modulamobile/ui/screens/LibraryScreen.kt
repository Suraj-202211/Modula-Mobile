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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.modulamobile.ui.components.AuroraPrimaryButton
import com.modulamobile.ui.components.AuroraSectionHeader
import com.modulamobile.ui.components.AuroraSurface
import com.modulamobile.ui.theme.*
import com.movtery.zalithlauncher.game.version.installed.VersionsManager

@Composable
fun LibraryScreen(
    onOpenMods: () -> Unit,
    onOpenModpacks: () -> Unit,
    onOpenResourcePacks: () -> Unit,
    onOpenShaders: () -> Unit,
    onOpenWorlds: () -> Unit,
    onNavigateToVersions: () -> Unit
) {
    val currentVersion by VersionsManager.currentVersion.collectAsState()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AuroraBg0)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp)
    ) {
        item {
            AuroraSectionHeader(title = "Library")
            Spacer(modifier = Modifier.height(4.dp))
            AuroraSurface(selected = currentVersion != null, modifier = Modifier.fillMaxWidth()) {
                val versionName = currentVersion?.getVersionName()
                Text(
                    text = if (versionName != null) "Managing: $versionName" else "No Minecraft version selected",
                    style = ModulaTypography.titleLarge,
                    color = AuroraTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (versionName != null) {
                        "Mods, resource packs, shaders, and worlds apply to this installation."
                    } else {
                        "Install or select a Minecraft version to manage resource packs, shaders, and worlds."
                    },
                    style = ModulaTypography.bodyMedium,
                    color = AuroraTextSecondary
                )
                if (versionName == null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    AuroraPrimaryButton(
                        text = "Go to Versions",
                        onClick = onNavigateToVersions,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            LibraryCategoryRow(
                icon = Icons.Rounded.Extension,
                title = "Mods",
                subtitle = "Browse Modrinth and manage installed mods",
                onClick = onOpenMods
            )
        }
        item {
            LibraryCategoryRow(
                icon = Icons.Rounded.ViewModule,
                title = "Modpacks",
                subtitle = "Browse and install Modrinth modpacks",
                onClick = onOpenModpacks
            )
        }
        item {
            LibraryCategoryRow(
                icon = Icons.Rounded.Palette,
                title = "Resource Packs",
                subtitle = "Manage texture and resource packs",
                enabled = true,
                onClick = onOpenResourcePacks
            )
        }
        item {
            LibraryCategoryRow(
                icon = Icons.Rounded.AutoAwesome,
                title = "Shaders",
                subtitle = "Manage shader packs for this version",
                enabled = true,
                onClick = onOpenShaders
            )
        }
        item {
            LibraryCategoryRow(
                icon = Icons.Rounded.Public,
                title = "Worlds",
                subtitle = "Manage saved Minecraft worlds",
                enabled = true,
                onClick = onOpenWorlds
            )
        }
    }
}

@Composable
private fun LibraryCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AuroraBg2)
            .border(1.dp, AuroraBorderSubtle, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (enabled) AuroraIndigo else AuroraTextDisabled,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ModulaTypography.titleLarge,
                color = if (enabled) AuroraTextPrimary else AuroraTextDisabled
            )
            Text(
                text = subtitle,
                style = ModulaTypography.labelSmall,
                color = if (enabled) AuroraTextSecondary else AuroraTextDisabled
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = if (enabled) AuroraTextMuted else AuroraTextDisabled
        )
    }
}
