package com.modulamobile.ui.legal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.modulamobile.ui.theme.LiteFlowColors
import com.modulamobile.ui.theme.LiteFlowTypography

object LegalDocuments {
    const val CURRENT_TERMS_VERSION = 1

    const val MINECRAFT_DISCLAIMER = """
Modula Mobile is an independent third-party Minecraft launcher.
It is not an official Minecraft product and is not approved by, associated with, supported by, or endorsed by Mojang AB or Microsoft Corporation.
Minecraft and all associated trademarks, game assets, and intellectual property belong to their respective owners.
You are responsible for complying with the applicable Minecraft and Microsoft terms and policies.
"""

    const val TERMS_OF_SERVICE = """
MODULA MOBILE — TERMS OF SERVICE (MOBILE)

1. Introduction & Acceptance
Modula Mobile is an Android launcher for Minecraft: Java Edition. By using Modula Mobile, you agree to these Terms.

2. Minecraft Ownership
You are responsible for holding a valid Minecraft: Java Edition license where required. Modula Mobile does not grant Minecraft entitlements.

3. Supported Software & User Content
Modula Mobile supports Java runtimes (8, 17, 21), mod loaders, mods, resource packs, shaders, and worlds. You are responsible for any third-party files or mods you choose to install.

4. Third-Party Services
Downloads and account integrations may interact with third-party services (such as Mojang, Microsoft, Modrinth, and CurseForge) outside Modula's control.

5. Updates & Compatibility
Features may change or vary depending on your Android device hardware and OS version.

6. Minecraft Disclaimer
$MINECRAFT_DISCLAIMER
"""

    const val PRIVACY_POLICY = """
MODULA MOBILE — PRIVACY POLICY (MOBILE)

1. Local Storage
Your launcher settings, local accounts, installed versions, mods, worlds, and Terms acceptance record (version and timestamp) are stored locally on your device.

2. Network Requests
Modula Mobile makes network requests when you browse/download Minecraft versions, mods, modpacks, resource packs, shaders, news, or check for updates.

3. Diagnostic Logs
Launcher and crash logs are stored locally on your device.

4. Data Control
You can remove local accounts, installations, mods, and cached files at any time from the launcher or Android App Settings.
"""

    const val OPEN_SOURCE_NOTICES = """
OPEN-SOURCE & THIRD-PARTY NOTICES

Modula Mobile is built on ZalithLauncher 2 (GPL-3.0) and uses open-source libraries including Jetpack Compose, Kotlin Coroutines, Coil, OkHttp, and LWJGL.
"""
}

@Composable
fun LegalDocumentDialog(
    title: String,
    content: String,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(LiteFlowColors.Bg1)
                .border(1.dp, LiteFlowColors.BorderSubtle, RoundedCornerShape(12.dp))
                .padding(16.dp)
        ) {
            Text(
                text = title,
                style = LiteFlowTypography.titleLarge,
                color = LiteFlowColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = content.trim(),
                    style = LiteFlowTypography.body,
                    color = LiteFlowColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LiteFlowColors.Indigo)
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Close",
                    style = LiteFlowTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
    }
}
