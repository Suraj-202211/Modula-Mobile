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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modulamobile.ui.components.ModulaBrandedHeader
import com.modulamobile.ui.components.ModulaCardVariant
import com.modulamobile.ui.components.ModulaPrimaryButton
import com.modulamobile.ui.components.ModulaScreenHeader
import com.modulamobile.ui.components.ModulaSurface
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
            .background(ModulaBgBase)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
    ) {
        item {
            ModulaBrandedHeader()
            ModulaScreenHeader(
                title = "Library",
                subtitle = "Your Minecraft content"
            )
        }

        item {
            val versionName = currentVersion?.getVersionName()
            ModulaSurface(
                variant = if (versionName != null) ModulaCardVariant.Elevated else ModulaCardVariant.Outlined,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (versionName != null) ModulaGreen.copy(alpha = 0.14f) else ModulaBgRaised),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (versionName != null) Icons.Rounded.CheckCircle else Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = if (versionName != null) ModulaGreen else AuroraTextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (versionName != null) "Managing: $versionName" else "No version selected",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AuroraTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (versionName != null) {
                                "Active installation for all content below"
                            } else {
                                "Install or select a version to manage content"
                            },
                            fontSize = 12.sp,
                            color = AuroraTextSecondary
                        )
                    }
                }
                if (versionName == null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    ModulaPrimaryButton(
                        text = "Go to Versions",
                        onClick = onNavigateToVersions,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LibraryCategoryTile(
                    icon = Icons.Rounded.Extension,
                    iconTint = ModulaGreen,
                    title = "Mods",
                    subtitle = "Enhance your game",
                    onClick = onOpenMods,
                    modifier = Modifier.weight(1f)
                )
                LibraryCategoryTile(
                    icon = Icons.Rounded.Palette,
                    iconTint = ModulaRed,
                    title = "Resource Packs",
                    subtitle = "Change look & feel",
                    onClick = onOpenResourcePacks,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LibraryCategoryTile(
                    icon = Icons.Rounded.AutoAwesome,
                    iconTint = Color(0xFF38BDF8),
                    title = "Shaders",
                    subtitle = "Improve visuals",
                    onClick = onOpenShaders,
                    modifier = Modifier.weight(1f)
                )
                LibraryCategoryTile(
                    icon = Icons.Rounded.ViewModule,
                    iconTint = Color(0xFFA855F7),
                    title = "Modpacks",
                    subtitle = "Curated bundles",
                    onClick = onOpenModpacks,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            LibraryCategoryTile(
                icon = Icons.Rounded.Public,
                iconTint = Color(0xFFF59E0B),
                title = "Worlds",
                subtitle = "Manage your saved Minecraft worlds",
                onClick = onOpenWorlds,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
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
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(ModulaGreen.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = ModulaGreen,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "Manage your content easily and enjoy a better Minecraft experience.",
                    fontSize = 12.sp,
                    color = AuroraTextSecondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun LibraryCategoryTile(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ModulaBgSurface)
            .border(1.dp, ModulaBorderSubtle, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = AuroraTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = AuroraTextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = AuroraTextMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}
