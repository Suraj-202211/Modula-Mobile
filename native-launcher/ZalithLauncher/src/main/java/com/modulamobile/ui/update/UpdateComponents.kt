package com.modulamobile.ui.update

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.modulamobile.updater.DownloadPayload
import com.modulamobile.updater.UpdateInfo
import com.modulamobile.updater.UpdateState
import com.movtery.zalithlauncher.R
import java.io.File

val UpdateInfo.displaySizeBytes: Long
    @Composable
    get() {
        val context = androidx.compose.ui.platform.LocalContext.current
        val payload = remember(this) {
            com.modulamobile.updater.PayloadSelector.selectPayload(context, this)
        }
        return payload.sizeBytes
    }

@Composable
fun UpdateBanner(
    info: UpdateInfo,
    onUpdate: () -> Unit,
    onDownloadFullApk: () -> Unit,
    onDismiss: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val deltaBytes = info.displaySizeBytes
    val fullBytes = info.apkSizeBytes
    val isDeltaAvailable = deltaBytes < fullBytes && deltaBytes > 0

    androidx.compose.material3.Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .animateContentSize(),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF10101C)),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCC9900))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⚡", fontSize = 20.sp, modifier = Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Update Available",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFFFFF)
                    )
                    val sizeLabel = if (isDeltaAvailable) {
                        "v${info.versionName} • Delta: ${"%.1f".format(deltaBytes / 1024f / 1024f)}MB (Full: ${"%.1f".format(fullBytes / 1024f / 1024f)}MB)"
                    } else {
                        "v${info.versionName} • ${"%.1f".format(fullBytes / 1024f / 1024f)}MB"
                    }
                    Text(
                        sizeLabel,
                        fontSize = 13.sp,
                        color = Color(0xFFAAAAAA)
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = Color(0xFFFFD700)
                    )
                }
            }

            if (expanded) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Color(0x33FFD700))
                Spacer(Modifier.height(8.dp))
                info.releaseNotes.forEach { note ->
                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                        Text("• ", color = Color(0xFFFFD700))
                        Text(note, color = Color(0xFFF2F2F2))
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(
                    onClick = onUpdate,
                    modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color(0xFF060609))
                ) {
                    Text(if (isDeltaAvailable) "UPDATE NOW" else "DOWNLOAD")
                }

                if (isDeltaAvailable) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = onDownloadFullApk,
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFD700)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x88FFD700))
                    ) {
                        Text("FULL APK")
                    }
                }

                androidx.compose.material3.TextButton(
                    onClick = onDismiss,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = Color(0xFFAAAAAA))
                ) {
                    Text("LATER")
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
    androidx.compose.material3.Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF161626)),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x66FFD700))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "Modula Mobile ${info.versionName}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFD700)
                    )
                    Text(
                        "Target version code: ${info.versionCode}",
                        fontSize = 13.sp,
                        color = Color(0xFFAAAAAA)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            when (state) {
                is UpdateState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFFFD700)
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val stepText = if (state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                        Text("${"%.1f".format(state.downloadedMb)}MB / ${"%.1f".format(state.totalMb)}MB$stepText", color = Color(0xFFAAAAAA))
                        Text("${"%.1f".format(state.speedMbps)} MB/s", color = Color(0xFFFFD700))
                    }
                    Spacer(Modifier.height(16.dp))
                    androidx.compose.material3.Button(
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0x33FFFFFF), contentColor = Color(0xFFFFFFFF))
                    ) { Text("CANCEL") }
                }

                is UpdateState.Processing, is UpdateState.Applying -> {
                    val statusMsg = if (state is UpdateState.Processing) state.statusMessage else (state as UpdateState.Applying).statusMessage
                    val stepInfo = if (state is UpdateState.Processing && state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("$statusMsg$stepInfo", color = Color(0xFFFFD700))
                    }
                }

                is UpdateState.Verifying -> {
                    val stepInfo = if (state.totalSteps > 1) " (Patch ${state.currentStep} of ${state.totalSteps})" else ""
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("${state.statusMessage}$stepInfo", color = Color(0xFFFFD700))
                    }
                }

                is UpdateState.Installing -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Launching Android installer...", color = Color(0xFFFFD700))
                    }
                }

                is UpdateState.ReadyToInstall -> {
                    Text("✅ Update ready to install!", color = Color(0xFF22C55E), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    androidx.compose.material3.Button(
                        onClick = { onInstall(state.apkFile) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color(0xFF060609))
                    ) { Text("⚡ INSTALL NOW") }
                }

                is UpdateState.Failed -> {
                    Text("❌ ${state.message}", color = Color(0xFFEF4444))
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.Button(
                            onClick = onRetry,
                            modifier = Modifier.weight(1f),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color(0xFF060609))
                        ) { Text("TRY AGAIN") }

                        if (onDownloadFullApk != null) {
                            androidx.compose.material3.OutlinedButton(
                                onClick = onDownloadFullApk,
                                modifier = Modifier.weight(1f),
                                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFD700)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFD700))
                            ) { Text("FULL APK") }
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
    Box(Modifier.fillMaxSize().background(Color(0xFF080810)), contentAlignment = Alignment.Center) {
        Column(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val pulse by rememberInfiniteTransition().animateFloat(0.92f, 1.08f, infiniteRepeatable(tween(1000), RepeatMode.Reverse))
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(100.dp).scale(pulse).border(2.dp, Brush.sweepGradient(listOf(Color(0xFFFFD700), Color(0xFFFFB300))), CircleShape)
            )

            Spacer(Modifier.height(24.dp))
            Text("UPDATE REQUIRED", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
            Spacer(Modifier.height(8.dp))
            Text("Version ${info.versionName} is required to continue.", color = Color(0xFFAAAAAA), textAlign = TextAlign.Center)

            Spacer(Modifier.height(20.dp))
            androidx.compose.material3.Card(
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF10101C)),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCC9900))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("WHAT'S NEW", fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
                    Spacer(Modifier.height(8.dp))
                    info.releaseNotes.forEach { Text("• $it", color = Color(0xFFF2F2F2)) }
                }
            }

            Spacer(Modifier.height(20.dp))
            UpdateProgressSheet(state = state, info = info, onInstall = onInstall, onCancel = { }, onRetry = onUpdate)

            if (state is UpdateState.Available) {
                androidx.compose.material3.Button(
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color(0xFF060609))
                ) {
                    Text("UPDATE NOW — ${"%.1f".format(info.displaySizeBytes / 1024f / 1024f)}MB")
                }
            }
        }
    }
}

data class ReleaseHistoryItem(
    val versionName: String,
    val versionCode: Int,
    val releaseDate: String,
    val releaseNotes: List<String>,
    val apkSize: Long,
    val isLatest: Boolean
)

@Composable
fun ReleaseHistoryDialog(
    releases: List<ReleaseHistoryItem>,
    installedVersionCode: Int,
    onInstallLatest: () -> Unit,
    onInstallSelected: (ReleaseHistoryItem) -> Unit,
    onDismissRequest: () -> Unit
) {
    Dialog(onDismissRequest = onDismissRequest) {
        androidx.compose.material3.Card(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF10101C)),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCC9900)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("RELEASE HISTORY", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
                    IconButton(onClick = onDismissRequest) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFAAAAAA))
                    }
                }

                HorizontalDivider(color = Color(0x33FFD700))
                Spacer(Modifier.height(8.dp))

                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(releases) { release ->
                        val isCurrentInstalled = release.versionCode == installedVersionCode
                        val isOlder = release.versionCode < installedVersionCode

                        androidx.compose.material3.Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = Color(0xFF161626)),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (isCurrentInstalled) Color(0xFF22C55E) else Color(0x33FFD700)
                            )
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "v${release.versionName} (${release.versionCode})",
                                        fontWeight = FontWeight.Bold,
                                        color = if (isCurrentInstalled) Color(0xFF22C55E) else Color(0xFFFFFFFF)
                                    )
                                    if (release.isLatest) {
                                        Text("LATEST", fontSize = 11.sp, color = Color(0xFFFFD700), fontWeight = FontWeight.Bold)
                                    } else if (isCurrentInstalled) {
                                        Text("INSTALLED", fontSize = 11.sp, color = Color(0xFF22C55E), fontWeight = FontWeight.Bold)
                                    }
                                }

                                if (release.releaseDate.isNotBlank()) {
                                    Text(release.releaseDate, fontSize = 12.sp, color = Color(0xFF888888))
                                }

                                Spacer(Modifier.height(4.dp))
                                release.releaseNotes.forEach { note ->
                                    Text("• $note", fontSize = 13.sp, color = Color(0xFFCCCCCC))
                                }

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${"%.1f".format(release.apkSize / 1024f / 1024f)} MB",
                                        fontSize = 12.sp,
                                        color = Color(0xFFAAAAAA)
                                    )

                                    if (isOlder) {
                                        Text(
                                            "Downgrade restricted by Android",
                                            fontSize = 11.sp,
                                            color = Color(0xFFEF4444)
                                        )
                                    } else if (!isCurrentInstalled) {
                                        androidx.compose.material3.TextButton(
                                            onClick = { onInstallSelected(release) }
                                        ) {
                                            Text("INSTALL", color = Color(0xFFFFD700))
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
