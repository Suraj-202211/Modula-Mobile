package com.movtery.zalithlauncher.ui.screens

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.movtery.zalithlauncher.ui.navigation.ModulaBottomNavigation
import com.movtery.zalithlauncher.ui.theme.Bg0
import com.modulamobile.ui.screens.HomeScreen
import com.modulamobile.ui.screens.ModsScreen
import com.modulamobile.ui.screens.SettingsScreen
import com.modulamobile.ui.screens.ProfileScreen
import com.modulamobile.ui.screens.VersionsScreen
import com.modulamobile.ui.screens.LoginScreen
import com.modulamobile.ui.screens.ModpacksScreen
import com.modulamobile.ui.screens.LaunchScreen
import com.modulamobile.ui.screens.LibraryScreen
import com.modulamobile.ui.screens.MoreScreen
import com.movtery.zalithlauncher.game.account.AccountsManager

import androidx.compose.ui.platform.LocalContext
import android.app.Activity
import androidx.compose.runtime.collectAsState
import com.movtery.zalithlauncher.ui.screens.content.elements.LaunchGameOperation
import com.movtery.zalithlauncher.viewmodel.LaunchGameViewModel
import com.movtery.zalithlauncher.viewmodel.ErrorViewModel
import kotlinx.coroutines.delay

@Composable
fun MainScaffold(
    navController: NavHostController,
    launchGameViewModel: LaunchGameViewModel,
    errorViewModel: ErrorViewModel
) {
    val activity = LocalContext.current as Activity
    val launchGameOperation = launchGameViewModel.launchGameOperation

    // LaunchGameOperation handles the pre-launch checks, UI dialogs, and actual game launch
    LaunchGameOperation(
        activity = activity,
        launchGameOperation = launchGameOperation,
        updateOperation = launchGameViewModel::updateOperation,
        exitActivity = {
            // Keep task in foreground so VMActivity (:game) receives surface and launches smoothly
        },
        waitForVulkanChecker = {
            val mainActivity = activity as? com.movtery.zalithlauncher.ui.activities.MainActivity
            if (mainActivity != null) {
                mainActivity.eventViewModel.sendEvent(com.movtery.zalithlauncher.viewmodel.EventViewModel.Event.VulkanCheck)
                delay(100)
            }
        },
        submitError = { errorViewModel.showError(it) },
        toAccountManageScreen = { navController.navigate("login") },
        toVersionManageScreen = { navController.navigate("versions") }
    )

    val navBackStackEntry by
        navController.currentBackStackEntryAsState()
    val currentRoute =
        navBackStackEntry?.destination?.route ?: "home"

    val performanceMode = com.modulamobile.ui.state.LocalPerformanceMode.current
    val updateViewModel: com.modulamobile.ui.update.UpdateViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val updateState by updateViewModel.state.collectAsState()
    val resolvedPayload by updateViewModel.resolvedPayload.collectAsState()
    val isUpdateBannerDismissed by updateViewModel.isBannerDismissed.collectAsState()

    LaunchedEffect(Unit) {
        updateViewModel.checkSilently()
    }
    val settingsViewModel: com.modulamobile.ui.settings.SettingsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val themeSelection by settingsViewModel.themeSelection.collectAsState()
    val themeColors = remember(themeSelection) {
        com.modulamobile.ui.theme.ThemeManager.getColors(themeSelection)
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.modulamobile.ui.theme.LocalModulaColors provides themeColors
    ) {
    Box(modifier = Modifier
        .fillMaxSize()
        .background(themeColors.bgBase)
        .systemBarsPadding()
    ) {

        // Screen content + bottom nav
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                val currentAccount by AccountsManager.currentAccountFlow.collectAsState()
                
                LaunchedEffect(currentAccount) {
                    if (currentAccount == null && currentRoute != "login") {
                        navController.navigate("login") {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                }
                
                NavHost(
                    navController    = navController,
                    startDestination = if (AccountsManager.currentAccountFlow.value == null) "login" else "home",
                    enterTransition  = {
                        if (performanceMode) EnterTransition.None else com.modulamobile.ui.motion.pushForwardEnter()
                    },
                    exitTransition   = {
                        if (performanceMode) ExitTransition.None else com.modulamobile.ui.motion.pushForwardExit()
                    },
                    popEnterTransition = {
                        if (performanceMode) EnterTransition.None else com.modulamobile.ui.motion.popBackEnter()
                    },
                    popExitTransition  = {
                        if (performanceMode) ExitTransition.None else com.modulamobile.ui.motion.popBackExit()
                    }
                ) {
                    composable("login") {
                        LoginScreen(
                            onLoginSuccess = {
                                navController.navigate("home") {
                                    popUpTo("login") { inclusive = true }
                                }
                            }
                        )
                    }
                    composable("home")    { 
                        HomeScreen(
                            onNavigateToProfile = {
                                navController.navigate("profile") {
                                    launchSingleTop = true
                                }
                            },
                            onNavigateToVersions = {
                                navController.navigate("versions") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToSettings = {
                                navController.navigate("settings") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToMods = {
                                navController.navigate("mods") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToModpacks = {
                                navController.navigate("modpacks") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToResourcePacks = {
                                navController.navigate("library/resource_packs") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToShaders = {
                                navController.navigate("library/shaders") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onLaunchGame = { version ->
                                if (version != null) {
                                    navController.navigate("launch")
                                } else {
                                    navController.navigate("versions")
                                }
                            }
                        ) 
                    }
                    composable("launch") {
                        LaunchScreen(
                            onBack = { navController.popBackStack() },
                            onNavigateToVersions = {
                                navController.navigate("versions") {
                                    popUpTo("home") { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onNavigateToMods = { navController.navigate("mods") },
                            launchGameViewModel = launchGameViewModel
                        )
                    }
                    composable("versions"){ VersionsScreen(onBack = { navController.popBackStack() }) }
                    composable("mods")    { ModsScreen(onBack = { navController.popBackStack() }) }
                    composable("modpacks"){ ModpacksScreen(onBack = { navController.popBackStack() }) }
                    composable("settings") { 
                        SettingsScreen(
                            onBack = { navController.popBackStack() },
                            onLogout = {
                                navController.navigate("login") {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        ) 
                    }
                    composable("profile") { 
                        ProfileScreen(
                            onBack = { navController.popBackStack() }
                        ) 
                    }
                    composable("library") {
                        LibraryScreen(
                            onOpenMods = { navController.navigate("mods") { launchSingleTop = true } },
                            onOpenModpacks = { navController.navigate("modpacks") { launchSingleTop = true } },
                            onOpenResourcePacks = { navController.navigate("library/resource_packs") { launchSingleTop = true } },
                            onOpenShaders = { navController.navigate("library/shaders") { launchSingleTop = true } },
                            onOpenWorlds = { navController.navigate("library/worlds") { launchSingleTop = true } },
                            onNavigateToVersions = { navController.navigate("versions") { launchSingleTop = true } }
                        )
                    }
                    composable("library/resource_packs") {
                        val ver = com.movtery.zalithlauncher.game.version.installed.VersionsManager.currentVersion.collectAsState().value
                        if (ver != null) {
                            com.movtery.zalithlauncher.ui.screens.content.versions.ResourcePackManageScreen(
                                mainScreenKey = null,
                                versionsScreenKey = null,
                                version = ver,
                                backToMainScreen = { navController.popBackStack() },
                                swapToDownload = { navController.navigate("mods") { launchSingleTop = true } },
                                submitError = { errorViewModel.showError(it) }
                            )
                        } else {
                            val downloadKey = remember {
                                com.movtery.zalithlauncher.ui.screens.NestedNavKey.Download()
                            }
                            val rpKey = remember {
                                com.movtery.zalithlauncher.ui.screens.NestedNavKey.DownloadResourcePack().apply {
                                    backStack.add(com.movtery.zalithlauncher.ui.screens.NormalNavKey.SearchResourcePack)
                                }
                            }
                            var currentRpKey by remember {
                                mutableStateOf<com.movtery.zalithlauncher.ui.screens.TitledNavKey?>(
                                    com.movtery.zalithlauncher.ui.screens.NormalNavKey.SearchResourcePack
                                )
                            }
                            val eventViewModel: com.movtery.zalithlauncher.viewmodel.EventViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                            com.movtery.zalithlauncher.ui.screens.content.download.DownloadResourcePackScreen(
                                key = rpKey,
                                mainScreenKey = downloadKey,
                                downloadScreenKey = rpKey,
                                downloadResourcePackScreenKey = currentRpKey,
                                onCurrentKeyChange = { currentRpKey = it },
                                submitError = { errorViewModel.showError(it) },
                                eventViewModel = eventViewModel
                            )
                        }
                    }
                    composable("library/shaders") {
                        val ver = com.movtery.zalithlauncher.game.version.installed.VersionsManager.currentVersion.collectAsState().value
                        if (ver != null) {
                            com.movtery.zalithlauncher.ui.screens.content.versions.ShadersManagerScreen(
                                mainScreenKey = null,
                                versionsScreenKey = null,
                                version = ver,
                                backToMainScreen = { navController.popBackStack() },
                                swapToDownload = { navController.navigate("mods") { launchSingleTop = true } },
                                submitError = { errorViewModel.showError(it) }
                            )
                        } else {
                            val downloadKey = remember {
                                com.movtery.zalithlauncher.ui.screens.NestedNavKey.Download()
                            }
                            val shadersKey = remember {
                                com.movtery.zalithlauncher.ui.screens.NestedNavKey.DownloadShaders().apply {
                                    backStack.add(com.movtery.zalithlauncher.ui.screens.NormalNavKey.SearchShaders)
                                }
                            }
                            var currentShadersKey by remember {
                                mutableStateOf<com.movtery.zalithlauncher.ui.screens.TitledNavKey?>(
                                    com.movtery.zalithlauncher.ui.screens.NormalNavKey.SearchShaders
                                )
                            }
                            val eventViewModel: com.movtery.zalithlauncher.viewmodel.EventViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                            com.movtery.zalithlauncher.ui.screens.content.download.DownloadShadersScreen(
                                key = shadersKey,
                                mainScreenKey = downloadKey,
                                downloadScreenKey = shadersKey,
                                downloadShadersScreenKey = currentShadersKey,
                                onCurrentKeyChange = { currentShadersKey = it },
                                submitError = { errorViewModel.showError(it) },
                                eventViewModel = eventViewModel
                            )
                        }
                    }
                    composable("library/worlds") {
                        val ver = com.movtery.zalithlauncher.game.version.installed.VersionsManager.currentVersion.collectAsState().value
                        if (ver != null) {
                            com.movtery.zalithlauncher.ui.screens.content.versions.SavesManagerScreen(
                                mainScreenKey = null,
                                versionsScreenKey = null,
                                version = ver,
                                onQuickPlay = { v, saveName -> launchGameViewModel.quickPlaySave(v, saveName) },
                                backToMainScreen = { navController.popBackStack() },
                                swapToDownload = { navController.navigate("mods") { launchSingleTop = true } },
                                submitError = { errorViewModel.showError(it) }
                            )
                        }
                    }
                    composable("more") {
                        MoreScreen(
                            onOpenAccounts = { navController.navigate("profile") { launchSingleTop = true } },
                            onOpenControls = { navController.navigate("more/controls") { launchSingleTop = true } },
                            onOpenSettings = { navController.navigate("settings") { launchSingleTop = true } },
                            onOpenJavaRuntimes = { navController.navigate("more/java") { launchSingleTop = true } },
                            onOpenRenderer = { navController.navigate("more/renderer") { launchSingleTop = true } },
                            onOpenMultiplayer = { navController.navigate("more/multiplayer") { launchSingleTop = true } },
                            onOpenLogs = { navController.navigate("more/logs") { launchSingleTop = true } },
                            onOpenStorageAndBackup = { navController.navigate("settings") { launchSingleTop = true } },
                            onOpenAbout = { navController.navigate("more/about") { launchSingleTop = true } }
                        )
                    }
                    composable("more/controls") {
                        val eventViewModel: com.movtery.zalithlauncher.viewmodel.EventViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                        com.movtery.zalithlauncher.ui.screens.content.settings.ControlManageScreen(
                            key = NestedNavKey.Settings(),
                            settingsScreenKey = null,
                            mainScreenKey = null,
                            eventViewModel = eventViewModel,
                            submitError = { errorViewModel.showError(it) }
                        )
                    }
                    composable("more/java") {
                        com.movtery.zalithlauncher.ui.screens.content.settings.JavaManageScreen(
                            key = NestedNavKey.Settings(),
                            settingsScreenKey = null,
                            mainScreenKey = null,
                            submitError = { errorViewModel.showError(it) }
                        )
                    }
                    composable("more/renderer") {
                        val eventViewModel: com.movtery.zalithlauncher.viewmodel.EventViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                        com.movtery.zalithlauncher.ui.screens.content.settings.RendererSettingsScreen(
                            key = NestedNavKey.Settings(),
                            settingsScreenKey = null,
                            mainScreenKey = null,
                            eventViewModel = eventViewModel
                        )
                    }
                    composable("more/multiplayer") {
                        val backStackViewModel: com.movtery.zalithlauncher.viewmodel.ScreenBackStackViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                        val eventViewModel: com.movtery.zalithlauncher.viewmodel.EventViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                        LaunchedEffect(Unit) {
                            backStackViewModel.mainScreen.currentKey = NormalNavKey.Multiplayer
                        }
                        com.movtery.zalithlauncher.ui.screens.content.MultiplayerScreen(
                            backScreenViewModel = backStackViewModel,
                            eventViewModel = eventViewModel
                        )
                    }
                    composable("more/logs") {
                        val backStackViewModel: com.movtery.zalithlauncher.viewmodel.ScreenBackStackViewModel = androidx.lifecycle.viewmodel.compose.viewModel(activity as androidx.activity.ComponentActivity)
                        val logKey = remember {
                            val logFile = java.io.File(com.movtery.zalithlauncher.path.PathManager.DIR_FILES_PRIVATE, "logs/latest.log")
                            NormalNavKey.LogView(logPath = logFile.absolutePath)
                        }
                        LaunchedEffect(logKey) {
                            backStackViewModel.mainScreen.currentKey = logKey
                        }
                        com.movtery.zalithlauncher.ui.screens.content.LogViewScreen(
                            key = logKey,
                            backStackViewModel = backStackViewModel
                        )
                    }
                    composable("more/about") {
                        com.modulamobile.ui.screens.AboutAndUpdatesScreen(
                            onBack = { navController.popBackStack() },
                            onCheckUpdates = { updateViewModel.checkManually() },
                            updateState = updateState
                        )
                    }
                }
            }

            // Layer 3: Bottom nav (always visible unless on login or launch screen)
            if (currentRoute != "login" && currentRoute != "launch") {
                val avail = updateState as? com.modulamobile.updater.UpdateState.Available
                if (avail != null && !isUpdateBannerDismissed) {
                    com.modulamobile.ui.update.UpdateBanner(
                        info = avail.info,
                        onUpdate = { updateViewModel.startDownload(avail.info) },
                        onDownloadFullApk = { updateViewModel.startDownload(avail.info, forceFullApk = true) },
                        onDismiss = { updateViewModel.dismissBanner() },
                        payload = resolvedPayload
                    )
                }
                ModulaBottomNavigation(navController = navController)
            }
        }
    }
    }
}


