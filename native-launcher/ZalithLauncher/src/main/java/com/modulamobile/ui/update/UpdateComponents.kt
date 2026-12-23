package com.modulamobile.ui.update

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.modulamobile.ui.glass.GlassCard
import com.modulamobile.ui.glass.GlassVariant
import com.modulamobile.ui.theme.*
import com.modulamobile.updater.DownloadPayload
import com.modulamobile.updater.UpdateInfo
import com.modulamobile.updater.UpdateState
import com.movtery.zalithlauncher.R
import java.io.File

val UpdateInfo.advertisedSizeBytes: Long
    get() = patchSizeBytes?.takeIf { it in 1 until apkSizeBytes } ?: apkSizeBytes

data class UpdateDiscoveryStatus(
    val text: String,
    val isChecking: Boolean = false,
    val isError: Boolean = false,
    val isUpdateAvailable: Boolean = false
)

/**
 * Maps [UpdateState] to a consistent user-facing discovery status for Settings and About screens.
 */
fun UpdateState.toDiscoveryStatus(installedVersionName: String): UpdateDiscoveryStatus = when (this) {
    is UpdateState.Idle -> UpdateDiscoveryStatus("Tap to check for Modula Mobile updates.")
    is UpdateState.Checking -> UpdateDiscoveryStatus("Checking for updates...", isChecking = true)
    is UpdateState.UpToDate -> UpdateDiscoveryStatus("Modula Mobile v$installedVersionName is up to date.")
    is UpdateState.Available -> UpdateDiscoveryStatus(
        text = "Update available: v${info.versionName} (build ${info.versionCode}).",
        isUpdateAvailable = true
    )
    is UpdateState.CheckFailed -> UpdateDiscoveryStatus(message, isError = true)
    is UpdateState.Downloading -> UpdateDiscoveryStatus("Downloading update v${info.versionName}...")
    is UpdateState.Processing, is UpdateState.Applying -> UpdateDiscoveryStatus("Applying update...")
    is UpdateState.Verifying -> UpdateDiscoveryStatus("Verifying update...")
    is UpdateState.ReadyToInstall -> UpdateDiscoveryStatus(
        text = "Update v${info.versionName} is ready to install.",
        isUpdateAvailable = true
    )
    is UpdateState.Installing -> UpdateDiscoveryStatus("Installing update v${info.versionName}...")
    is UpdateState.Success -> UpdateDiscoveryStatus("Updated to build ${this.installedVersionCode}.")
    is UpdateState.Failed -> UpdateDiscoveryStatus(message, isError = true)
}


private fun formatSize(bytes: Long): String {
    return if (bytes < 1024L * 1024L) {
        "${"%.1f".format(bytes / 1024f)} KB"
    } else {
        "${"%.1f".format(bytes / 1024f / 1024f)} MB"
    }
}

@Composable
fun UpdateBanner(
    info: UpdateInfo,
    onUpdate: () -> Unit,
    onDownloadFullApk: () -> Unit,
    onDismiss: () -> Unit,
    payload: DownloadPayload? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val accentYellow = TerrainPrimary
    val cardBackground = ModulaSurfaceVariant
    val textSecondaryColor = ModulaTextSecondary

    val patchBytes = info.patchSizeBytes ?: 0L
    val fullBytes = info.apkSizeBytes
    val hasPatch = patchBytes in 1 until fullBytes
    val deltaBytes = if (hasPatch) patchBytes else fullBytes

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        color = cardBackground,
        border = BorderStroke(1.5.dp, accentYellow)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = accentYellow,
                    modifier = Modifier.size(26.dp)
                )

                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Update Available",
                        style = ModulaTypography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = Color.White
                    )

                    Spacer(Modifier.height(2.dp))

                    val sizeLabel = when (payload) {
                        is DownloadPayload.Patch -> {
                            "v${info.versionName} â€¢ PATCH: ${formatSize(payload.sizeBytes)} (Full: ${formatSize(fullBytes)})"
                        }
                        is DownloadPayload.PatchChain -> {
                            "v${info.versionName} â€¢ PATCH_CHAIN (${payload.patches.size}): ${formatSize(payload.sizeBytes)} (Full: ${formatSize(fullBytes)})"
                        }
                        is DownloadPayload.FullApk -> {
                            "v${info.versionName} â€¢ FULL_APK: ${formatSize(payload.sizeBytes)}"
                        }
                        null -> {
                            if (hasPatch) {
                                "v${info.versionName} â€¢ PATCH: ${formatSize(deltaBytes)} (Full: ${formatSize(fullBytes)})"
                            } else {
                                "v${info.versionName} â€¢ FULL_APK: ${formatSize(fullBytes)}"
                            }
                        }
                    }

                    Text(
                        text = sizeLabel,
                        style = ModulaTypography.bodySmall.copy(fontSize = 12.5.sp),
                        color = textSecondaryColor
                    )
                }

                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Toggle release notes",
                        tint = accentYellow
                    )
                }
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = accentYellow.copy(alpha = 0.25f))
                Spacer(Modifier.height(8.dp))
                info.releaseNotes.forEach { note ->
                    Row(modifier = Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Text("â€¢ ", color = accentYellow, style = ModulaTypography.bodySmall)
                        Text(note, color = Color.White, style = ModulaTypography.bodySmall)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onUpdate,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentYellow,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text(
                        text = if (hasPatch) "UPDATE NOW" else "DOWNLOAD",
                        style = ModulaTypography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            letterSpacing = 0.5.sp
                        ),
                        color = Color.Black
                    )
                }

                if (hasPatch) {
                    OutlinedButton(
                        onClick = onDownloadFullApk,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = accentYellow
                        ),
                        border = BorderStroke(1.5.dp, accentYellow),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(
                            text = "FULL APK",
                            style = ModulaTypography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.5.sp
                            ),
                            color = accentYellow
                        )
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(44.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = textSecondaryColor
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Text(
                        text = "LATER",
                        style = ModulaTypography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            letterSpacing = 0.5.sp
                        ),
                        color = textSecondaryColor
                    )
                }
            }
        }
    }
}

@Composable
fun UpdateProgressSheet(
    state: UpdateState,
    info: UpdateInfo,
    onInstall: (File) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDownloadFullApk: (() -> Unit)? = null
) {
    val themeAccent = LocalModulaColors.current.primary

    GlassCard(
        variant = GlassVariant.HERO,
        radius = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .animateContentSize()
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(themeAccent.copy(alpha = 0.15f), CircleShape)
                        .border(1.dp, themeAccent.copy(alpha = 0.40f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "MODULA MOBILE ${info.versionName}",
                        style = ModulaTypography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = OrbitronFamily,
                            letterSpacing = 0.5.sp
                        ),
                        color = themeAccent
                    )
                    Text(
                        "Target version code: ${info.versionCode}",
                        style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                        color = TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            when (state) {
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = themeAccent,
                        trackColor = ColorBg3
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val stepText = if (state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                        Text(
                            "${"%.1f".format(state.downloadedMb)}MB / ${"%.1f".format(state.totalMb)}MB$stepText",
                            style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                            color = TextSecondary
                        )
                        Text(
                            "${"%.1f".format(state.speedMbps)} MB/s",
                            style = ModulaTypography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = themeAccent
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = onCancel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.10f),
                            contentColor = Color.White
                        )
                    ) {
                        Text("CANCEL", style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }

                is UpdateState.Processing, is UpdateState.Applying -> {
                    val statusMsg = if (state is UpdateState.Processing) state.statusMessage else (state as UpdateState.Applying).statusMessage
                    val stepInfo = if (state is UpdateState.Processing && state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = themeAccent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "$statusMsg$stepInfo",
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = themeAccent
                        )
                    }
                }

                is UpdateState.Verifying -> {
                    val stepInfo = if (state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = themeAccent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${state.statusMessage}$stepInfo",
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = themeAccent
                        )
                    }
                }

                is UpdateState.Installing -> {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = themeAccent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Launching Android installer...",
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = themeAccent
                        )
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ColorSuccess, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Update verified & ready to install!",
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            color = ColorSuccess
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { onInstall(state.apkFile) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = themeAccent,
                            contentColor = ColorBg0
                        )
                    ) {
                        Icon(Icons.Rounded.RocketLaunch, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("INSTALL NOW", style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp))
                    }
                }

                is UpdateState.Failed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ColorError, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            state.message,
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                            color = ColorError
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = themeAccent,
                                contentColor = ColorBg0
                            )
                        ) {
                            Text("TRY AGAIN", style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        }

                        if (onDownloadFullApk != null) {
                            OutlinedButton(
                                onClick = onDownloadFullApk,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = themeAccent),
                                border = BorderStroke(1.dp, themeAccent.copy(alpha = 0.6f))
                            ) {
                                Text("FULL APK", style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }

                else -> {}
            }
        }
    }
}

@Composable
fun MandatoryUpdateScreen(
    info: UpdateInfo,
    state: UpdateState,
    onUpdate: () -> Unit,
    onInstall: (File) -> Unit = {}
) {
    val themeAccent = LocalModulaColors.current.primary

    Box(
        Modifier
            .fillMaxSize()
            .background(ColorBg0),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val pulse = 1f
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .size(100.dp)
                    .scale(pulse)
                    .border(2.dp, Brush.sweepGradient(listOf(themeAccent, themeAccent.copy(alpha = 0.6f))), CircleShape)
            )

            Spacer(Modifier.height(24.dp))
            Text(
                "UPDATE REQUIRED",
                style = ModulaTypography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = OrbitronFamily,
                    letterSpacing = 1.sp
                ),
                color = themeAccent
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Version ${info.versionName} is required to continue.",
                style = ModulaTypography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(20.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassVariant.DARK,
                radius = 16.dp
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "WHAT'S NEW",
                        style = ModulaTypography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = OrbitronFamily,
                            letterSpacing = 0.5.sp
                        ),
                        color = themeAccent
                    )
                    Spacer(Modifier.height(8.dp))
                    info.releaseNotes.forEach {
                        Row(modifier = Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                            Text("â€¢ ", color = themeAccent, style = ModulaTypography.bodySmall)
                            Text(it, color = TextPrimary, style = ModulaTypography.bodySmall)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            UpdateProgressSheet(state = state, info = info, onInstall = onInstall, onCancel = { }, onRetry = onUpdate)

            if (state is UpdateState.Available) {
                Button(
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = themeAccent,
                        contentColor = ColorBg0
                    )
                ) {
                    Text(
                        "UPDATE NOW â€” ${"%.1f".format(info.advertisedSizeBytes / 1024f / 1024f)}MB",
                        style = ModulaTypography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                    )
                }
            }
        }
    }
}

data class ReleaseHistoryItem(
    val versionName: String,
    val versionCode: Long,
    val releaseDate: String,
    val releaseNotes: List<String>,
    val apkSize: Long,
    val isLatest: Boolean
)

@Composable
fun ReleaseHistoryDialog(
    releases: List<ReleaseHistoryItem>,
    installedVersionCode: Long,
    onInstallLatest: () -> Unit,
    onInstallSelected: (ReleaseHistoryItem) -> Unit,
    onDismissRequest: () -> Unit
) {
    val themeAccent = LocalModulaColors.current.primary

    Dialog(onDismissRequest = onDismissRequest) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
            variant = GlassVariant.DARK,
            radius = 16.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "RELEASE HISTORY",
                        style = ModulaTypography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = OrbitronFamily,
                            letterSpacing = 0.5.sp
                        ),
                        color = themeAccent
                    )
                    IconButton(onClick = onDismissRequest) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                HorizontalDivider(color = themeAccent.copy(alpha = 0.25f))
                Spacer(Modifier.height(8.dp))

                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(releases) { release ->
                        val isCurrentInstalled = release.versionCode == installedVersionCode
                        val isOlder = release.versionCode < installedVersionCode

                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            variant = if (isCurrentInstalled) GlassVariant.HERO else GlassVariant.DARK,
                            radius = 8.dp
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "v${release.versionName} (${release.versionCode})",
                                        style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isCurrentInstalled) ColorSuccess else TextHero
                                    )
                                    if (release.isLatest) {
                                        Text(
                                            "LATEST",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = themeAccent
                                        )
                                    } else if (isCurrentInstalled) {
                                        Text(
                                            "INSTALLED",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = ColorSuccess
                                        )
                                    }
                                }

                                if (release.releaseDate.isNotBlank()) {
                                    Text(
                                        release.releaseDate,
                                        style = ModulaTypography.labelSmall.copy(fontSize = 10.sp),
                                        color = TextMuted
                                    )
                                }

                                Spacer(Modifier.height(4.dp))
                                release.releaseNotes.forEach { note ->
                                    Text(
                                        "â€¢ $note",
                                        style = ModulaTypography.bodySmall.copy(fontSize = 12.sp),
                                        color = TextSecondary
                                    )
                                }

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${"%.1f".format(release.apkSize / 1024f / 1024f)} MB",
                                        style = ModulaTypography.labelSmall.copy(fontSize = 11.sp),
                                        color = TextMuted
                                    )

                                    if (isOlder) {
                                        Text(
                                            "Downgrade restricted by Android",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 10.sp),
                                            color = ColorError
                                        )
                                    } else if (!isCurrentInstalled) {
                                        TextButton(
                                            onClick = { onInstallSelected(release) }
                                        ) {
                                            Text(
                                                "INSTALL",
                                                style = ModulaTypography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = themeAccent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
