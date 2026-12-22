package com.modulamobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.modulamobile.ui.components.*
import com.modulamobile.ui.theme.*
import com.modulamobile.viewmodel.InstallLoaderType
import com.modulamobile.viewmodel.LoaderFetchState
import com.modulamobile.viewmodel.LoaderVersionOption
import com.modulamobile.viewmodel.VersionsViewModel
import com.movtery.zalithlauncher.game.download.game.GameInstaller
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.ui.screens.content.elements.TitleTaskFlowDialog

sealed interface InstallStatus {
    data object Idle : InstallStatus
    data class Running(val mcVersion: String, val loader: InstallLoaderType) : InstallStatus
    data class Completed(val versionName: String, val loader: InstallLoaderType) : InstallStatus
    data class Failed(val reason: String) : InstallStatus
    data object Cancelled : InstallStatus
}

@Composable
fun VersionsScreen(
    onBack: () -> Unit,
    versionsViewModel: VersionsViewModel = hiltViewModel()
) {
    var installedVersions by remember { mutableStateOf(VersionsManager.versions) }
    val remoteVersions by versionsViewModel.versions.collectAsState()
    val errorMsg by versionsViewModel.error.collectAsState()
    val loaderFetchState by versionsViewModel.loaderFetchState.collectAsState()
    val currentVersion by VersionsManager.currentVersion.collectAsState()

    DisposableEffect(Unit) {
        val listener: suspend (List<Version>) -> Unit = { versions ->
            installedVersions = versions
        }
        VersionsManager.registerListener(listener)
        onDispose {
            VersionsManager.unregisterListener(listener)
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Installed, 1 = Install New
    var selectedType by remember { mutableStateOf("Release") }
    val types = listOf("Release", "Snapshot", "Beta", "Alpha", "All")

    var configuringMcVersion by remember { mutableStateOf<String?>(null) }
    var selectedLoader by remember { mutableStateOf(InstallLoaderType.VANILLA) }
    var selectedLoaderOption by remember { mutableStateOf<LoaderVersionOption?>(null) }
    var customName by remember { mutableStateOf("") }
    var overwriteExisting by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var installer by remember { mutableStateOf<GameInstaller?>(null) }
    var installStatus by remember { mutableStateOf<InstallStatus>(InstallStatus.Idle) }
    var activeInstallGeneration by remember { mutableLongStateOf(0L) }

    LaunchedEffect(configuringMcVersion, selectedLoader) {
        val mc = configuringMcVersion ?: return@LaunchedEffect
        selectedLoaderOption = null
        versionsViewModel.fetchLoaderVersions(mc, selectedLoader)
    }

    LaunchedEffect(loaderFetchState, configuringMcVersion, selectedLoader) {
        val mc = configuringMcVersion ?: return@LaunchedEffect
        if (selectedLoader == InstallLoaderType.VANILLA) {
            customName = mc
        } else if (loaderFetchState is LoaderFetchState.Loaded) {
            val first = (loaderFetchState as LoaderFetchState.Loaded).options.firstOrNull()
            if (selectedLoaderOption == null && first != null) {
                selectedLoaderOption = first
                customName = "$mc-${selectedLoader.label}-${first.displayName}"
            }
        }
    }

    val filteredRemote = remember(remoteVersions, selectedType) {
        remoteVersions.filter { rv ->
            when (selectedType) {
                "All" -> true
                "Release" -> rv.type == "release"
                "Snapshot" -> rv.type == "snapshot"
                "Beta" -> rv.type == "old_beta" || rv.type == "beta"
                "Alpha" -> rv.type == "old_alpha" || rv.type == "alpha"
                else -> true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ModulaBgBase)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        ModulaBrandedHeader()
        ModulaScreenHeader(
            title = "Versions",
            subtitle = "Manage your Minecraft versions"
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AuroraBg1)
                .border(1.dp, AuroraBorderSubtle, RoundedCornerShape(12.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Installed (${installedVersions.size})", "Install New").forEachIndexed { idx, label ->
                val active = selectedTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) AuroraIndigo else AuroraBg1)
                        .clickable { selectedTab = idx },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = ModulaTypography.labelLarge,
                        color = if (active) AuroraTextPrimary else AuroraTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (val status = installStatus) {
            is InstallStatus.Completed -> {
                AuroraSurface(selected = true, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AuroraStatusBadge(text = "Installed", color = AuroraSuccess)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${status.versionName} (${status.loader.label})",
                            style = ModulaTypography.bodyMedium,
                            color = AuroraTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { installStatus = InstallStatus.Idle }) {
                            Text("Dismiss", color = AuroraTextSecondary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            is InstallStatus.Failed -> {
                AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                    AuroraStatusBadge(text = "Installation Failed", color = AuroraError)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(status.reason, style = ModulaTypography.bodyMedium, color = AuroraTextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AuroraSecondaryButton(
                            text = "Dismiss",
                            onClick = { installStatus = InstallStatus.Idle },
                            modifier = Modifier.weight(1f)
                        )
                        if (configuringMcVersion != null) {
                            AuroraPrimaryButton(
                                text = "Retry",
                                onClick = {
                                    val mc = configuringMcVersion ?: return@AuroraPrimaryButton
                                    val infoResult = versionsViewModel.buildGameDownloadInfo(
                                        mcVersion = mc,
                                        customName = customName,
                                        overwrite = overwriteExisting,
                                        loader = selectedLoader,
                                        selectedOption = selectedLoaderOption
                                    )
                                    val info = infoResult.getOrElse { err ->
                                        installStatus = InstallStatus.Failed(err.message ?: "Invalid loader selection")
                                        return@AuroraPrimaryButton
                                    }
                                    val gen = ++activeInstallGeneration
                                    installStatus = InstallStatus.Running(mc, selectedLoader)
                                    installer = GameInstaller(context, info, coroutineScope).also { gi ->
                                        gi.installGame(
                                            onInstalled = { installedName ->
                                                if (activeInstallGeneration != gen) return@installGame
                                                installer = null
                                                VersionsManager.refresh("VersionsScreen install", installedName)
                                                VersionsManager.saveCurrentVersion(installedName, refresh = true)
                                                installStatus = InstallStatus.Completed(installedName, selectedLoader)
                                                configuringMcVersion = null
                                            },
                                            onError = { th ->
                                                if (activeInstallGeneration != gen) return@installGame
                                                installer = null
                                                installStatus = InstallStatus.Failed(
                                                    th.localizedMessage ?: th.message ?: "Installation failed"
                                                )
                                            },
                                            onGameAlreadyInstalled = {
                                                if (activeInstallGeneration != gen) return@installGame
                                                installer = null
                                                installStatus = InstallStatus.Failed("An installation with this name already exists.")
                                            }
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            is InstallStatus.Cancelled -> {
                AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AuroraStatusBadge(text = "Cancelled", color = AuroraWarning)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Installation cancelled.", style = ModulaTypography.bodyMedium, color = AuroraTextSecondary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { installStatus = InstallStatus.Idle }) {
                            Text("OK", color = AuroraTextSecondary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            else -> Unit
        }

        if (selectedTab == 0) {
            if (installedVersions.isEmpty()) {
                AuroraEmptyState(
                    title = "No Minecraft versions installed",
                    message = "Switch to Install New to download Vanilla or a modded loader.",
                    actionLabel = "Install Minecraft",
                    onActionClick = { selectedTab = 1 }
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(installedVersions, key = { it.getVersionName() }) { version ->
                        val isSelected = currentVersion?.getVersionName() == version.getVersionName()
                        val loaderName = version.getVersionInfo()?.loaderInfo?.loader?.name ?: "Vanilla"
                        AuroraSurface(
                            selected = isSelected,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { VersionsManager.saveCurrentVersion(version.getVersionName(), refresh = true) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(version.getVersionName(), style = ModulaTypography.titleLarge, color = AuroraTextPrimary)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text("Loader: $loaderName", style = ModulaTypography.labelSmall, color = AuroraTextSecondary)
                                }
                                if (isSelected) {
                                    AuroraStatusBadge(text = "Active", color = AuroraSuccess)
                                } else {
                                    AuroraSecondaryButton(
                                        text = "Select",
                                        onClick = { VersionsManager.saveCurrentVersion(version.getVersionName(), refresh = true) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(types) { type ->
                    val active = selectedType == type
                    FilterChip(
                        selected = active,
                        onClick = { selectedType = type },
                        label = { Text(type, style = ModulaTypography.labelSmall) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))

            if (filteredRemote.isEmpty()) {
                AuroraSurface(modifier = Modifier.fillMaxWidth()) {
                    Text(errorMsg ?: "No versions found for this filter.", style = ModulaTypography.bodyMedium, color = AuroraTextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    AuroraSecondaryButton(text = "Refresh", onClick = { versionsViewModel.fetchVersions() }, modifier = Modifier.fillMaxWidth())
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filteredRemote, key = { it.id }) { rv ->
                        AuroraSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedLoader = InstallLoaderType.VANILLA
                                    selectedLoaderOption = null
                                    customName = rv.id
                                    overwriteExisting = false
                                    configuringMcVersion = rv.id
                                }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rv.id, style = ModulaTypography.titleLarge, color = AuroraTextPrimary)
                                    Text(rv.type.replaceFirstChar { it.uppercase() }, style = ModulaTypography.labelSmall, color = AuroraTextSecondary)
                                }
                                AuroraPrimaryButton(
                                    text = "Configure",
                                    onClick = {
                                        selectedLoader = InstallLoaderType.VANILLA
                                        selectedLoaderOption = null
                                        customName = rv.id
                                        overwriteExisting = false
                                        configuringMcVersion = rv.id
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val targetMc = configuringMcVersion
    if (targetMc != null && installer == null) {
        val nameExists = remember(customName) {
            customName.isNotBlank() && VersionsManager.isVersionExists(customName.trim())
        }
        val canInstall = (selectedLoader == InstallLoaderType.VANILLA || selectedLoaderOption != null) &&
            customName.isNotBlank() && (!nameExists || overwriteExisting)

        AlertDialog(
            onDismissRequest = { configuringMcVersion = null },
            containerColor = AuroraBg4,
            title = { Text("Install Minecraft $targetMc", style = ModulaTypography.headlineMedium, color = AuroraTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Mod Loader", style = ModulaTypography.labelSmall, color = AuroraTextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(InstallLoaderType.entries) { loader ->
                            FilterChip(
                                selected = selectedLoader == loader,
                                onClick = { selectedLoader = loader },
                                label = { Text(loader.label, style = ModulaTypography.labelSmall) }
                            )
                        }
                    }

                    if (selectedLoader != InstallLoaderType.VANILLA) {
                        Text("${selectedLoader.label} Version", style = ModulaTypography.labelSmall, color = AuroraTextSecondary)
                        when (val state = loaderFetchState) {
                            is LoaderFetchState.Loading -> {
                                AuroraProgressBar(progress = null)
                            }
                            is LoaderFetchState.Error -> {
                                Text(state.message, style = ModulaTypography.labelSmall, color = AuroraError)
                                AuroraSecondaryButton(
                                    text = "Retry ${selectedLoader.label}",
                                    onClick = { versionsViewModel.fetchLoaderVersions(targetMc, selectedLoader) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            is LoaderFetchState.Loaded -> {
                                if (state.options.isEmpty()) {
                                    Text("No ${selectedLoader.label} builds available for $targetMc.", style = ModulaTypography.labelSmall, color = AuroraWarning)
                                } else {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(state.options.take(15)) { opt ->
                                            FilterChip(
                                                selected = selectedLoaderOption?.displayName == opt.displayName,
                                                onClick = {
                                                    selectedLoaderOption = opt
                                                    customName = "$targetMc-${selectedLoader.label}-${opt.displayName}"
                                                },
                                                label = { Text(opt.displayName, style = ModulaTypography.labelSmall) }
                                            )
                                        }
                                    }
                                }
                            }
                            else -> Unit
                        }
                    }

                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Installation Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (nameExists) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = overwriteExisting, onCheckedChange = { overwriteExisting = it })
                            Text("Overwrite existing '$customName'", style = ModulaTypography.labelSmall, color = AuroraWarning)
                        }
                    }
                }
            },
            confirmButton = {
                AuroraPrimaryButton(
                    text = "Install",
                    enabled = canInstall,
                    useCyanHighlight = true,
                    onClick = {
                        val infoResult = versionsViewModel.buildGameDownloadInfo(
                            mcVersion = targetMc,
                            customName = customName,
                            overwrite = overwriteExisting,
                            loader = selectedLoader,
                            selectedOption = selectedLoaderOption
                        )
                        val info = infoResult.getOrElse { err ->
                            installStatus = InstallStatus.Failed(err.message ?: "Invalid loader selection")
                            return@AuroraPrimaryButton
                        }
                        val gen = ++activeInstallGeneration
                        installStatus = InstallStatus.Running(targetMc, selectedLoader)
                        installer = GameInstaller(context, info, coroutineScope).also { gi ->
                            gi.installGame(
                                onInstalled = { installedName ->
                                    if (activeInstallGeneration != gen) return@installGame
                                    installer = null
                                    VersionsManager.refresh("VersionsScreen install", installedName)
                                    VersionsManager.saveCurrentVersion(installedName, refresh = true)
                                    installStatus = InstallStatus.Completed(installedName, selectedLoader)
                                    configuringMcVersion = null
                                },
                                onError = { th ->
                                    if (activeInstallGeneration != gen) return@installGame
                                    installer = null
                                    installStatus = InstallStatus.Failed(
                                        th.localizedMessage ?: th.message ?: "Installation failed"
                                    )
                                },
                                onGameAlreadyInstalled = {
                                    if (activeInstallGeneration != gen) return@installGame
                                    installer = null
                                    installStatus = InstallStatus.Failed("An installation with this name already exists.")
                                }
                            )
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { configuringMcVersion = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = AuroraTextSecondary)
                }
            }
        )
    }

    if (installer != null) {
        val installTasks by installer!!.tasksFlow.collectAsStateWithLifecycle()
        if (installTasks.isNotEmpty()) {
            TitleTaskFlowDialog(
                title = "Installing ${selectedLoader.label}...",
                tasks = installTasks,
                onCancel = {
                    ++activeInstallGeneration
                    installer?.cancelInstall()
                    installer = null
                    installStatus = InstallStatus.Cancelled
                }
            )
        }
    }
}
