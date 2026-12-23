package com.modulamobile.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modulamobile.ui.components.*
import com.modulamobile.ui.glass.*
import com.modulamobile.ui.theme.*
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.coroutine.TaskSystem
import com.movtery.zalithlauncher.game.account.AccountsManager
import com.movtery.zalithlauncher.game.launch.LaunchGame
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.setting.AllSettings
import com.movtery.zalithlauncher.viewmodel.LaunchGameViewModel

@Composable
fun LaunchScreen(
    onBack: () -> Unit,
    onNavigateToVersions: () -> Unit = {},
    onNavigateToMods: () -> Unit = {},
    launchGameViewModel: LaunchGameViewModel? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val themeAccentColor = LocalModulaColors.current.primary

    val currentVersion by VersionsManager.currentVersion.collectAsState()
    val currentAccount by AccountsManager.currentAccountFlow.collectAsState(initial = null)
    val tasks by TaskSystem.tasksFlow.collectAsState()
    val activeTask = tasks.firstOrNull()

    // Pre-launch checks: RAM, Java version compatibility, and Mod dependencies
    val physicalRam = remember { com.modulamobile.utils.DeviceRamUtils.getTotalRamMb(context) }
    val ramMb = AllSettings.ramAllocation.state ?: 4096
    val isRamExcessive = (ramMb > (physicalRam * 0.75f).toInt())

    val javaCheck = remember(currentVersion) {
        val ver = currentVersion
        if (ver != null) {
            val mcVer = ver.getVersionName()
            val loaderInfo = ver.getVersionInfo()?.loaderInfo
            val runtimeName = ver.getJavaRuntime().takeIf { it.isNotEmpty() } ?: AllSettings.javaRuntime.getValue()
            val loadedRuntime = com.movtery.zalithlauncher.game.multirt.RuntimesManager.loadRuntime(runtimeName)
            com.modulamobile.utils.JavaCompatibilityValidator.validate(
                minecraftVersion = mcVer,
                loader = loaderInfo?.loader?.name,
                loaderVersion = loaderInfo?.version,
                currentJavaVersion = loadedRuntime.javaVersion
            )
        } else null
    }

    var modValidation by remember { mutableStateOf<com.modulamobile.mods.ModValidationResult?>(null) }
    var isValidationChecked by remember { mutableStateOf(false) }
    var hasBypassedWarnings by remember { mutableStateOf(false) }

    LaunchedEffect(currentVersion) {
        val ver = currentVersion
        if (ver != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val modsDir = com.movtery.zalithlauncher.game.version.installed.VersionFolders.MOD.getDir(ver.getGameDir())
                val res = com.modulamobile.mods.ModDependencyValidator.validateMods(
                    modsDir = modsDir,
                    currentMinecraftVersion = ver.getVersionName(),
                    currentLoader = ver.getVersionInfo()?.loaderInfo?.loader?.name
                )
                modValidation = res
                isValidationChecked = true
            }
        } else {
            isValidationChecked = true
        }
    }

    // Trigger launch pipeline automatically once validation is checked (or when user bypasses warnings)
    LaunchedEffect(currentVersion, hasBypassedWarnings, isValidationChecked) {
        val ver = currentVersion
        if (ver != null && !LaunchGame.isLaunching && tasks.isEmpty() && isValidationChecked) {
            val hasJavaIssue = javaCheck != null && !javaCheck.isCompatible
            val hasModIssue = modValidation != null && !modValidation!!.isValid
            if ((!hasJavaIssue && !hasModIssue) || hasBypassedWarnings) {
                launchGameViewModel?.tryLaunch(ver)
            }
        }
    }

    // Dynamic JVM parameter chain calculation
    val userCustomJvmArgs = AllSettings.jvmArgs.getValue().trim()
    val defaultGcArgs = if (userCustomJvmArgs.isNotEmpty()) userCustomJvmArgs else "-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=150"
    val jvmCommandLine = remember(ramMb, defaultGcArgs, currentVersion) {
        val mcVer = currentVersion?.getVersionName() ?: "1.20.1"
        "java -Xms${ramMb}M -Xmx${ramMb}M $defaultGcArgs -Dminecraft.launcher.brand=ModulaMobile -Dmodula.version=$mcVer net.minecraft.client.main.Main"
    }

    // Determine current pipeline step (0: Account, 1: Files, 2: JVM Args, 3: Bridge, 4: Ready)
    val currentStep = remember(activeTask, tasks.isEmpty(), LaunchGame.isLaunching) {
        when {
            activeTask == null && !LaunchGame.isLaunching -> 0
            activeTask?.id?.contains("login", ignoreCase = true) == true -> 0
            activeTask?.id?.contains("download", ignoreCase = true) == true || activeTask?.id?.contains("minecraft", ignoreCase = true) == true -> 1
            LaunchGame.isLaunching && tasks.isEmpty() -> 3
            else -> 2
        }
    }

    // Progress calculation
    val progressFloat = activeTask?.currentProgress ?: -1f
    val displayPercentage = if (progressFloat >= 0f) (progressFloat * 100f).toInt() else 35

    // Status message resolution
    val statusText = when {
        currentVersion == null -> "No Minecraft version selected"
        activeTask != null -> {
            val res = activeTask.currentMessageRes
            val args = activeTask.currentMessageArgs
            if (res != null) {
                try {
                    if (args != null && args.isNotEmpty()) context.getString(res, *args)
                    else context.getString(res)
                } catch (e: Exception) {
                    "Verifying game files & libraries..."
                }
            } else {
                "Verifying game files & libraries..."
            }
        }
        LaunchGame.isLaunching -> "Initializing graphics bridge & launching JVM..."
        else -> "Preparing launch pipeline..."
    }

    // Transfer rate
    val speedText = remember(activeTask?.currentRateBytesPerSec) {
        val bytes = activeTask?.currentRateBytesPerSec ?: -1L
        if (bytes > 0) {
            String.format(java.util.Locale.US, "%.1f MB/S", bytes / 1024f / 1024f)
        } else {
            "READY"
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "launchSpin")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    Box(modifier = Modifier.fillMaxSize().background(ColorBg0)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassButton(
                    text = "BACK",
                    variant = GlassVariant.DARK,
                    onClick = {
                        activeTask?.let { TaskSystem.cancelTask(it) }
                        onBack()
                    },
                    icon = Icons.Filled.Close,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    textStyle = ModulaTypography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    modifier = Modifier.height(36.dp)
                )

                Text(
                    "MODULA LAUNCHER",
                    style = ModulaTypography.labelSmall.copy(letterSpacing = 4.sp, fontWeight = FontWeight.Black),
                    color = Color.White.copy(alpha = 0.5f)
                )

                Spacer(modifier = Modifier.width(32.dp))
            }

            // Preflight Warning Recovery Banner (UI-level guidance only)
            val hasJavaIssue = javaCheck != null && !javaCheck.isCompatible
            val hasModIssue = modValidation != null && !modValidation!!.isValid
            if ((hasJavaIssue || isRamExcessive || hasModIssue) && !hasBypassedWarnings) {
                AuroraSurface(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    AuroraStatusBadge(text = "Preflight Check", color = AuroraWarning)
                    Spacer(modifier = Modifier.height(6.dp))
                    if (hasJavaIssue) {
                        Text(
                            "Java version may be incompatible with this Minecraft version.",
                            style = ModulaTypography.bodyMedium,
                            color = TerrainTextSecondary
                        )
                    }
                    if (isRamExcessive) {
                        Text(
                            "Allocated RAM (${ramMb}MB) is high for this device (${physicalRam}MB) and may risk low-memory termination.",
                            style = ModulaTypography.bodyMedium,
                            color = TerrainTextSecondary
                        )
                    }
                    if (hasModIssue) {
                        Text(
                            "Some installed mods reported compatibility or dependency warnings.",
                            style = ModulaTypography.bodyMedium,
                            color = TerrainTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasModIssue) {
                            AuroraSecondaryButton(
                                text = "Manage Mods",
                                onClick = onNavigateToMods,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            AuroraSecondaryButton(
                                text = "Versions",
                                onClick = onNavigateToVersions,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        AuroraPrimaryButton(
                            text = "Launch Anyway",
                            onClick = { hasBypassedWarnings = true },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (currentVersion == null) {
                // Empty state if no version is selected
                GlassCard(
                    variant = GlassVariant.DARK,
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(32.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            "NO VERSION SELECTED",
                            style = ModulaTypography.titleLarge,
                            color = TerrainTextPrimary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Please install or choose a Minecraft version before launching.",
                            style = ModulaTypography.bodyMedium,
                            color = TerrainTextSecondary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        AuroraPrimaryButton(
                            text = "Go to Versions",
                            onClick = onNavigateToVersions,
                            modifier = Modifier.fillMaxWidth(0.8f)
                        )
                    }
                }
            } else {
                val modIssues = modValidation?.issues ?: emptyList()
                val javaWarning = javaCheck?.takeIf { !it.isCompatible }?.message
                if (!hasBypassedWarnings && (javaWarning != null || modIssues.isNotEmpty() || isRamExcessive)) {
                    GlassCard(
                        variant = GlassVariant.DARK,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                            .border(1.dp, TerrainPrimary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = TerrainPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "PRE-LAUNCH COMPATIBILITY NOTICE",
                                    style = ModulaTypography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    ),
                                    color = TerrainPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            if (javaWarning != null) {
                                Text(
                                    javaWarning,
                                    style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            if (modIssues.isNotEmpty()) {
                                Text(
                                    "${modIssues.size} mod dependency warning(s) detected: ${modIssues.first().description}",
                                    style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            if (isRamExcessive) {
                                Text(
                                    "Requested ${ramMb}MB RAM exceeds 75% of physical memory (${physicalRam}MB). Allocation will be clamped to prevent OS termination.",
                                    style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                                    color = Color.White.copy(alpha = 0.9f)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassButton(
                                    text = "CONTINUE ANYWAY",
                                    variant = GlassVariant.GOLD,
                                    onClick = {
                                        hasBypassedWarnings = true
                                        currentVersion?.let { launchGameViewModel?.tryLaunch(it) }
                                    },
                                    modifier = Modifier.height(30.dp)
                                )
                                if (modIssues.isNotEmpty()) {
                                    GlassButton(
                                        text = "MOD MANAGER",
                                        variant = GlassVariant.DARK,
                                        onClick = onNavigateToMods,
                                        modifier = Modifier.height(30.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Main Launch HUD Card
                GlassCard(
                    variant = GlassVariant.DARK,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .background(themeAccentColor, RoundedCornerShape(22.dp))
                                .rotate(rotation),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "M",
                                style = ModulaTypography.displayLarge.copy(fontSize = 38.sp, fontStyle = FontStyle.Italic),
                                color = ColorBg1,
                                modifier = Modifier.rotate(-15f)
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            "STARTING MINECRAFT",
                            style = ModulaTypography.displayLarge.copy(fontSize = 22.sp, letterSpacing = (-0.5).sp),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        val verName = currentVersion?.getVersionName() ?: "v1.20.1"
                        val loaderName = currentVersion?.getVersionInfo()?.loaderInfo?.loader?.name ?: "VANILLA"

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassBadge(text = verName)
                            GlassBadge(text = loaderName)
                            GlassBadge(text = "${ramMb / 1024}GB RAM")
                        }

                        Spacer(modifier = Modifier.height(28.dp))

                        // Progress Bar & Diagnostics
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "âš¡ $statusText",
                                    style = ModulaTypography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold),
                                    color = TextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "$displayPercentage%",
                                    style = ModulaTypography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Black),
                                    color = themeAccentColor
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .background(Color.White.copy(alpha = 0.05f), CircleShape)
                                    .clip(CircleShape)
                            ) {
                                val fillFraction = if (progressFloat >= 0f) progressFloat.coerceIn(0.05f, 1f) else 0.4f
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fillFraction)
                                        .fillMaxHeight()
                                        .background(themeAccentColor)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                val accountName = currentAccount?.username ?: "Offline Player"
                                Text(
                                    "PROFILE: $accountName".uppercase(),
                                    style = ModulaTypography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White.copy(alpha = 0.4f)
                                )
                                Text(
                                    speedText,
                                    style = ModulaTypography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White.copy(alpha = 0.4f)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Pipeline Step Indicators
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("Account", "Files", "JVM Args", "Bridge", "Ready").forEachIndexed { index, step ->
                        val isActive = index == currentStep
                        val isCompleted = index < currentStep
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .border(2.dp, if (isActive || isCompleted) themeAccentColor else Color.White.copy(alpha = 0.2f), CircleShape)
                                    .background(if (isCompleted) themeAccentColor else ColorBg1, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isActive) {
                                    Box(modifier = Modifier.size(6.dp).background(themeAccentColor, CircleShape))
                                }
                            }
                            Text(
                                step.uppercase(),
                                style = ModulaTypography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Black),
                                color = if (isActive) themeAccentColor else if (isCompleted) themeAccentColor.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.3f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // JVM Parameter Chain Inspector Card
                GlassCard(
                    variant = GlassVariant.DARK,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.03f))
                                .border(1.dp, Color.White.copy(alpha = 0.05f))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = themeAccentColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    "JVM RUNTIME PARAMETERS",
                                    style = ModulaTypography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Black),
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                            }
                            GlassButton(
                                text = "COPY",
                                variant = GlassVariant.DARK,
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(jvmCommandLine))
                                    Toast.makeText(context, "JVM arguments copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                textStyle = ModulaTypography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                ),
                                modifier = Modifier.height(28.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.45f))
                                .padding(14.dp)
                        ) {
                            Text(
                                jvmCommandLine,
                                style = ModulaTypography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    lineHeight = 14.sp
                                ),
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Cancel Button
                GlassButton(
                    text = "CANCEL LAUNCH",
                    variant = GlassVariant.DARK,
                    onClick = {
                        activeTask?.let { TaskSystem.cancelTask(it) }
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth(0.6f).height(38.dp)
                )
            }
        }
    }
}
