package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modulamobile.ui.components.ModulaSectionHeader
import com.modulamobile.ui.components.AuroraSurface
import com.modulamobile.ui.theme.*
import com.modulamobile.ui.update.toDiscoveryStatus
import com.modulamobile.updater.UpdateState
import com.movtery.zalithlauncher.BuildConfig

@Composable
fun AboutAndUpdatesScreen(
    onBack: () -> Unit,
    onCheckUpdates: () -> Unit,
    updateState: UpdateState = UpdateState.Idle
) {
    val themeColors = LocalModulaColors.current
    val discoveryStatus = remember(updateState) {
        updateState.toDiscoveryStatus(BuildConfig.VERSION_NAME)
    }
    var activeLegalDoc by remember { mutableStateOf<Pair<String, String>?>(null) }

    activeLegalDoc?.let { (docTitle, docBody) ->
        com.modulamobile.ui.legal.LegalDocumentDialog(
            title = docTitle,
            content = docBody,
            onDismiss = { activeLegalDoc = null }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(themeColors.bgBase)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 24.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = themeColors.textPrimary
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "About & Updates",
                    style = ModulaTypography.headlineMedium,
                    color = themeColors.textPrimary
                )
            }
        }

        item {
            AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(themeColors.primary.copy(alpha = 0.18f))
                            .border(1.dp, themeColors.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Modula Mobile",
                            tint = themeColors.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Modula Mobile",
                            style = ModulaTypography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = themeColors.textPrimary
                        )
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = ModulaTypography.labelSmall,
                            color = themeColors.primary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Modula Mobile is a custom Minecraft: Java Edition mobile launcher powered by the Modula Engine.",
                    style = ModulaTypography.bodyMedium,
                    color = themeColors.textSecondary
                )
            }
        }

        item {
            ModulaSectionHeader(title = "Software Updates")
            Spacer(modifier = Modifier.height(6.dp))
            AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Modula Mobile Updates",
                            style = ModulaTypography.titleMedium,
                            color = themeColors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = discoveryStatus.text,
                            style = ModulaTypography.labelSmall,
                            color = when {
                                discoveryStatus.isError -> TerrainError
                                discoveryStatus.isUpdateAvailable -> themeColors.primary
                                else -> themeColors.textSecondary
                            }
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .alpha(if (discoveryStatus.isChecking) 0.7f else 1f)
                            .background(themeColors.primary)
                            .clickable(enabled = !discoveryStatus.isChecking) {
                                onCheckUpdates()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (discoveryStatus.isChecking) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (discoveryStatus.isChecking) "CHECKING" else "CHECK",
                                style = ModulaTypography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        item {
            ModulaSectionHeader(title = "Legal")
            Spacer(modifier = Modifier.height(6.dp))
            AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                val legalItems = listOf(
                    "Terms of Service" to com.modulamobile.ui.legal.LegalDocuments.TERMS_OF_SERVICE,
                    "Privacy Policy" to com.modulamobile.ui.legal.LegalDocuments.PRIVACY_POLICY,
                    "Minecraft Disclaimer" to com.modulamobile.ui.legal.LegalDocuments.MINECRAFT_DISCLAIMER,
                    "Open-Source & Third-Party Notices" to com.modulamobile.ui.legal.LegalDocuments.OPEN_SOURCE_NOTICES
                )
                legalItems.forEachIndexed { index, (label, body) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { activeLegalDoc = label to body }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            style = ModulaTypography.bodyMedium,
                            color = themeColors.textPrimary
                        )
                        Text(
                            text = "READ",
                            style = ModulaTypography.labelSmall,
                            color = themeColors.primary
                        )
                    }
                    if (index < legalItems.lastIndex) {
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(themeColors.borderSubtle)
                        )
                    }
                }
            }
        }
    }
}
