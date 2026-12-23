package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.modulamobile.ui.components.*
import com.modulamobile.ui.theme.*
import com.movtery.zalithlauncher.game.account.AccountsManager
import com.movtery.zalithlauncher.game.account.localLogin

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    var username by remember { mutableStateOf("") }
    var usernameError by remember { mutableStateOf<String?>(null) }
    val usernameRegex = remember { Regex("^[a-zA-Z0-9_]{3,16}$") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TerrainBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(TerrainPrimary.copy(alpha = 0.16f), CircleShape)
                .border(1.5.dp, TerrainPrimary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text("M", color = AuroraCyan, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text("Modula Mobile", style = ModulaTypography.displayLarge, color = TerrainTextPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Text("Choose how you want to sign in", style = ModulaTypography.bodyMedium, color = TerrainTextSecondary)

        Spacer(modifier = Modifier.height(24.dp))

        // Honest Microsoft Account Card
        AuroraSurface(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = TerrainTextSecondary, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Microsoft Account", style = ModulaTypography.titleLarge, color = TerrainTextPrimary)
                    Spacer(modifier = Modifier.height(4.dp))
                    AuroraStatusBadge(text = "Unavailable in this build", color = AuroraWarning)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Microsoft sign-in is not available in this build. Use a Local account below for offline and LAN play.",
                style = ModulaTypography.labelSmall,
                color = TerrainTextSecondary
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Local Account Card
        AuroraSurface(selected = true, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("Local Account", style = ModulaTypography.titleLarge, color = TerrainTextPrimary)
                    Text("Offline & LAN play", style = ModulaTypography.labelSmall, color = TerrainTextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = username,
                onValueChange = {
                    username = it
                    usernameError = null
                },
                label = { Text("Username") },
                placeholder = { Text("3-16 characters (A-Z, 0-9, _)") },
                isError = usernameError != null,
                supportingText = usernameError?.let { err ->
                    { Text(err, color = AuroraError, style = ModulaTypography.labelSmall) }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            AuroraPrimaryButton(
                text = "Continue with Local Account",
                useCyanHighlight = true,
                onClick = {
                    val trimmed = username.trim()
                    if (!usernameRegex.matches(trimmed)) {
                        usernameError = "Use 3-16 letters, numbers, or underscores."
                    } else {
                        localLogin(trimmed, null)
                        AccountsManager.reloadAccounts()
                        onLoginSuccess()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            "Note: Local accounts are not Microsoft-authenticated and cannot join official online-mode servers.",
            style = ModulaTypography.labelSmall,
            color = TerrainTextSecondary
        )
    }
}
