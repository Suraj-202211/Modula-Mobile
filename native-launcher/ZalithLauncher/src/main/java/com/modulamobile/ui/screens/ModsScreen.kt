package com.modulamobile.ui.screens

import android.widget.Toast
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.modulamobile.network.ModrinthMod
import com.modulamobile.ui.components.ModulaBrandedHeader
import com.modulamobile.ui.components.ModulaScreenHeader
import com.modulamobile.ui.glass.*
import com.modulamobile.ui.theme.*
import com.modulamobile.viewmodel.ModsViewModel
import com.movtery.zalithlauncher.coroutine.TaskSystem
import com.movtery.zalithlauncher.coroutine.TitledTask
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.game.version.mod.LocalMod
import com.movtery.zalithlauncher.game.version.mod.isDisabled
import com.movtery.zalithlauncher.ui.screens.content.elements.TitleTaskFlowDialog
import org.apache.commons.io.FileUtils

@Composable
fun ModsScreen(
    onBack: () -> Unit,
    modsViewModel: ModsViewModel = hiltViewModel()
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Browse", "Installed", "Modpacks")

    val mods by modsViewModel.mods.collectAsState()
    val modpacks by modsViewModel.modpacks.collectAsState()
    val installedMods by modsViewModel.installedModsList.collectAsState()
    val isLoadingMods by modsViewModel.isLoadingMods.collectAsState()
    val isLoadingModpacks by modsViewModel.isLoadingModpacks.collectAsState()
    val isLoadingInstalled by modsViewModel.isLoadingInstalled.collectAsState()
    val errorMods by modsViewModel.errorMods.collectAsState()
    val errorModpacks by modsViewModel.errorModpacks.collectAsState()
    val validationResult by modsViewModel.validationResult.collectAsState()
    val selectedLoader by modsViewModel.selectedLoader.collectAsState()
    val selectedGameVersion by modsViewModel.selectedGameVersion.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    val currentVersion by VersionsManager.currentVersion.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val themeAccentColor = ModulaGreen

    var downloadTasks by remember { mutableStateOf<List<TitledTask>>(emptyList()) }
    var showVersionDialogForMod by remember { mutableStateOf<ModrinthMod?>(null) }
    var showVersionDialogForModpack by remember { mutableStateOf<ModrinthMod?>(null) }
    var modToDelete by remember { mutableStateOf<LocalMod?>(null) }

    // Refresh installed mods and validate on version change or tab switch
    LaunchedEffect(currentVersion, selectedTab) {
        modsViewModel.clearValidation()
        val gameDir = currentVersion?.getGameDir()
        modsViewModel.refreshInstalledMods(gameDir)
        val mcVer = currentVersion?.getVersionName() ?: ""
        val loader = currentVersion?.getVersionInfo()?.loaderInfo?.loader?.name
        modsViewModel.validateInstalledMods(gameDir, mcVer, loader)
    }

    Box(modifier = Modifier.fillMaxSize().background(ModulaBgBase)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            ModulaBrandedHeader()
            ModulaScreenHeader(
                title = "Mods",
                subtitle = "Enhance your gameplay",
                onBack = onBack
            )
            Spacer(modifier = Modifier.height(6.dp))
            // Top Navigation Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ModulaBgSurface)
                    .border(1.dp, ModulaBorderSubtle, RoundedCornerShape(14.dp))
                    .padding(4.dp)
            ) {
                tabs.forEachIndexed { index, title ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selectedTab == index) ModulaGreen else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { selectedTab = index }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            title.uppercase(),
                            style = ModulaTypography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            ),
                            color = if (selectedTab == index) ModulaTextOnGreen else AuroraTextMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search Bar & Filter Controls (for Browse and Modpacks)
            if (selectedTab == 0 || selectedTab == 2) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        modsViewModel.search(it)
                    },
                    placeholder = {
                        Text(
                            if (selectedTab == 0) "Search Modrinth mods..." else "Search Modrinth modpacks...",
                            color = TextMuted,
                            style = ModulaTypography.labelSmall
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ModulaBgSurface)
                        .border(1.dp, ModulaBorderSubtle, RoundedCornerShape(12.dp)),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = ModulaGold,
                        unfocusedBorderColor = Color.Transparent,
                        cursorColor = ModulaGold,
                        focusedTextColor = ModulaTextPrimary,
                        unfocusedTextColor = ModulaTextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    leadingIcon = {
                        if (isLoadingMods || isLoadingModpacks) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = themeAccentColor,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                searchQuery = ""
                                modsViewModel.search("")
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Loader Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val loaders = listOf("all", "fabric", "forge", "neoforge", "quilt")
                    items(loaders) { loader ->
                        val isSelected = selectedLoader.equals(loader, ignoreCase = true)
                        GlassChip(
                            text = loader.uppercase(),
                            selected = isSelected,
                            onClick = { modsViewModel.setLoader(loader) }
                        )
                    }

                    // Optional MC version filter toggle
                    val curVerName = currentVersion?.getVersionName()
                    if (curVerName != null) {
                        item {
                            val isVerFiltered = selectedGameVersion == curVerName
                            GlassChip(
                                text = "MC: $curVerName",
                                selected = isVerFiltered,
                                onClick = {
                                    modsViewModel.setGameVersion(if (isVerFiltered) null else curVerName)
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            }

            // Tab Content
            when (selectedTab) {
                0 -> {
                    // TAB 0: Browse Mods
                    if (isLoadingMods && mods.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = themeAccentColor)
                        }
                    } else if (errorMods != null && mods.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(errorMods!!, color = Color.Red, style = ModulaTypography.labelSmall)
                        }
                    } else if (mods.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No mods found.", color = TextMuted, style = ModulaTypography.labelSmall)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 90.dp)
                        ) {
                            items(mods) { mod ->
                                val isModInstalled = installedMods.any { installed ->
                                    installed.file.name.contains(mod.slug, ignoreCase = true) ||
                                            installed.name.equals(mod.title, ignoreCase = true) ||
                                            installed.id.equals(mod.slug, ignoreCase = true)
                                }
                                RealModCard(
                                    mod = mod,
                                    isInstalled = isModInstalled,
                                    onInstall = { showVersionDialogForMod = mod }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    // TAB 1: Installed Mods & Dependency Compatibility Inspector
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Header bar with mod count & refresh
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val mcName = currentVersion?.getVersionName() ?: "Profile"
                            Text(
                                "INSTALLED MODS ($mcName)",
                                style = ModulaTypography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp
                                ),
                                color = Color.White.copy(alpha = 0.7f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isLoadingInstalled) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = themeAccentColor, strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                GlassButton(
                                    text = "REFRESH",
                                    icon = Icons.Rounded.Refresh,
                                    variant = GlassVariant.DARK,
                                    onClick = {
                                        val gameDir = currentVersion?.getGameDir()
                                        modsViewModel.refreshInstalledMods(gameDir)
                                        val mcVer = currentVersion?.getVersionName() ?: ""
                                        val loader = currentVersion?.getVersionInfo()?.loaderInfo?.loader?.name
                                        modsViewModel.validateInstalledMods(gameDir, mcVer, loader)
                                    },
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }

                        // Compatibility Status Banners (Separated Conflicts vs Warnings)
                        val issues = validationResult?.issues ?: emptyList()
                        val conflicts = issues.filterIsInstance<com.modulamobile.mods.ModDependencyIssue.Conflict>()
                        val warnings = issues.filter { it !is com.modulamobile.mods.ModDependencyIssue.Conflict }

                        if (conflicts.isNotEmpty()) {
                            GlassCard(
                                variant = GlassVariant.DARK,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp)
                                    .border(1.dp, Color(0xFFFF5252).copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Rounded.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFFF5252),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            "MOD CONFLICTS DETECTED (${conflicts.size})",
                                            style = ModulaTypography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp
                                            ),
                                            color = Color(0xFFFF5252)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    conflicts.take(4).forEach { conflict ->
                                        Text(
                                            "• ${conflict.modName}: ${conflict.description}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                                            color = Color.White.copy(alpha = 0.9f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (warnings.isNotEmpty()) {
                            GlassCard(
                                variant = GlassVariant.DARK,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp)
                                    .border(1.dp, Color(0xFFFFB300).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Rounded.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFFFB300),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            "DEPENDENCY WARNINGS (${warnings.size})",
                                            style = ModulaTypography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 1.sp
                                            ),
                                            color = Color(0xFFFFB300)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    warnings.take(4).forEach { issue ->
                                        Text(
                                            "• ${issue.modName}: ${issue.description}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                                            color = Color.White.copy(alpha = 0.85f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else if (conflicts.isEmpty() && installedMods.isNotEmpty()) {
                            GlassCard(
                                variant = GlassVariant.DARK,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp)
                                    .border(1.dp, Color(0xFF4CAF50).copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = Color(0xFF4CAF50),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        "All installed mods are compatible and satisfied.",
                                        style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                                        color = Color(0xFF81C784)
                                    )
                                }
                            }
                        }

                        // Installed Mods List
                        if (installedMods.isEmpty() && !isLoadingInstalled) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .glass(GlassVariant.DARK, 12.dp)
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Rounded.ExtensionOff,
                                        contentDescription = null,
                                        tint = TextMuted,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Text(
                                        "NO MODS INSTALLED IN THIS PROFILE",
                                        style = ModulaTypography.labelSmall.copy(
                                            letterSpacing = 2.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = TextMuted
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "Search Modrinth to install mods for Minecraft ${currentVersion?.getVersionName() ?: ""}.",
                                        style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                                        color = TextSecondary
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    GlassButton(
                                        text = "BROWSE MODS",
                                        variant = GlassVariant.GOLD,
                                        onClick = { selectedTab = 0 }
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 90.dp)
                            ) {
                                items(installedMods, key = { it.file.absolutePath }) { mod ->
                                    val isModDisabled = mod.file.isDisabled()
                                    val modIssues = issues.filter { issue ->
                                        issue.modName.equals(mod.name, ignoreCase = true) ||
                                        issue.modName.equals(mod.id, ignoreCase = true) ||
                                        issue.modName.equals(mod.file.name, ignoreCase = true) ||
                                        issue.modName.equals(mod.file.nameWithoutExtension, ignoreCase = true)
                                    }
                                    InstalledModCard(
                                        mod = mod,
                                        isDisabled = isModDisabled,
                                        issues = modIssues,
                                        onToggle = {
                                            val mcVer = currentVersion?.getVersionName() ?: ""
                                            val loader = currentVersion?.getVersionInfo()?.loaderInfo?.loader?.name
                                            modsViewModel.toggleMod(mod, currentVersion?.getGameDir(), mcVer, loader)
                                        },
                                        onDelete = {
                                            modToDelete = mod
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // TAB 2: Modpacks
                    if (isLoadingModpacks && modpacks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = themeAccentColor)
                        }
                    } else if (errorModpacks != null && modpacks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(errorModpacks!!, color = Color.Red, style = ModulaTypography.labelSmall)
                        }
                    } else if (modpacks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No modpacks found.", color = TextMuted, style = ModulaTypography.labelSmall)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(1),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 90.dp)
                        ) {
                            items(modpacks) { pack ->
                                ModpackCard(
                                    pack = pack,
                                    onInstall = { showVersionDialogForModpack = pack }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Task Flow Dialog for Mod & Modpack Downloads
    if (downloadTasks.isNotEmpty()) {
        TitleTaskFlowDialog(
            title = "Downloading...",
            tasks = downloadTasks,
            onCancel = {
                downloadTasks.forEach { TaskSystem.cancelTask(it.task.id) }
                downloadTasks = emptyList()
            }
        )
    }

    // Version Selection Dialog for Single Mod
    if (showVersionDialogForMod != null) {
        val targetMod = showVersionDialogForMod!!
        VersionSelectionDialog(
            mod = targetMod,
            isModpack = false,
            modsViewModel = modsViewModel,
            onDismiss = { showVersionDialogForMod = null },
            onVersionSelected = { selectedVersion ->
                showVersionDialogForMod = null
                val targetGameDir = currentVersion?.getGameDir()
                if (targetGameDir == null) {
                    Toast.makeText(context, "Please select a game version first.", Toast.LENGTH_SHORT).show()
                    return@VersionSelectionDialog
                }
                try {
                    val task = modsViewModel.downloadMod(targetMod, selectedVersion, targetGameDir)
                    val titledTask = TitledTask(title = targetMod.title, task = task)
                    downloadTasks = downloadTasks + titledTask
                    TaskSystem.submitTask(task)
                } catch (e: Exception) {
                    Toast.makeText(context, e.message, Toast.LENGTH_LONG).show()
                }
            }
        )
    }

    // Version Selection Dialog for Modpack (.mrpack)
    if (showVersionDialogForModpack != null) {
        val targetPack = showVersionDialogForModpack!!
        VersionSelectionDialog(
            mod = targetPack,
            isModpack = true,
            modsViewModel = modsViewModel,
            onDismiss = { showVersionDialogForModpack = null },
            onVersionSelected = { selectedVersion ->
                showVersionDialogForModpack = null
                modsViewModel.downloadModpack(
                    pack = targetPack,
                    targetGameVersion = selectedVersion,
                    context = context,
                    scope = coroutineScope,
                    onTasksUpdate = { tasks ->
                        downloadTasks = tasks
                    }
                )
            }
        )
    }

    // Delete Confirmation Dialog
    if (modToDelete != null) {
        val mod = modToDelete!!
        AlertDialog(
            onDismissRequest = { modToDelete = null },
            containerColor = Color(0xFF15151A),
            title = {
                Text("Delete Mod?", color = Color.White, style = ModulaTypography.titleLarge)
            },
            text = {
                Text(
                    "Are you sure you want to remove '${mod.name}' (${mod.file.name})? This will permanently delete the jar file.",
                    color = TextSecondary,
                    style = ModulaTypography.labelSmall
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mcVer = currentVersion?.getVersionName() ?: ""
                        val loader = currentVersion?.getVersionInfo()?.loaderInfo?.loader?.name
                        modsViewModel.deleteMod(mod, currentVersion?.getGameDir(), mcVer, loader)
                        modToDelete = null
                        Toast.makeText(context, "Mod removed", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("DELETE", color = Color(0xFFFF5252), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { modToDelete = null }) {
                    Text("CANCEL", color = TextSecondary)
                }
            }
        )
    }
}

private data class CachedModIcon(
    val bitmap: androidx.compose.ui.graphics.ImageBitmap,
    val byteCount: Int
)

private object ModIconCache {
    private const val MAX_BYTES = 2 * 1024 * 1024 // 2 MB hard cap
    private const val MAX_ENTRIES = 24
    private const val TARGET_MAX_DIM_PX = 128

    private val lock = Any()
    private val lru = object : android.util.LruCache<String, CachedModIcon>(MAX_BYTES) {
        override fun sizeOf(key: String, value: CachedModIcon): Int = value.byteCount.coerceAtLeast(1)
    }

    fun get(key: String): androidx.compose.ui.graphics.ImageBitmap? = synchronized(lock) {
        lru.get(key)?.bitmap
    }

    fun put(key: String, bitmap: androidx.compose.ui.graphics.ImageBitmap, byteCount: Int) {
        if (byteCount > MAX_BYTES) return
        synchronized(lock) {
            if (lru.get(key) == null) {
                while (lru.snapshot().size >= MAX_ENTRIES) {
                    val eldestKey = lru.snapshot().keys.firstOrNull() ?: break
                    lru.remove(eldestKey)
                }
            }
            lru.put(key, CachedModIcon(bitmap, byteCount))
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun decodeSampled(bytes: ByteArray): Pair<androidx.compose.ui.graphics.ImageBitmap, Int>? {
        return try {
            val bounds = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return null

            var sampleSize = 1
            while ((maxDim / sampleSize) > TARGET_MAX_DIM_PX) {
                sampleSize *= 2
            }

            val decodeOpts = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                ?: return null
            val byteCount = bmp.allocationByteCount
            bmp.asImageBitmap() to byteCount
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun InstalledModCard(
    mod: LocalMod,
    isDisabled: Boolean,
    issues: List<com.modulamobile.mods.ModDependencyIssue> = emptyList(),
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    val themeAccentColor = ModulaGreen
    val modPath = mod.file.absolutePath
    val modIconBitmapState = produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = modPath,
        key2 = mod.icon
    ) {
        val bytes = mod.icon
        if (bytes == null) {
            value = null
            return@produceState
        }
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            ensureActive()
            val key = "$modPath:${bytes.size}:${ModIconCache.sha256Hex(bytes)}"
            ModIconCache.get(key)?.let { cached ->
                return@withContext key to (cached to 0)
            }
            ensureActive()
            val decoded = ModIconCache.decodeSampled(bytes) ?: return@withContext null
            key to decoded
        }
        if (result != null && isActive) {
            val (key, pair) = result
            if (pair.second > 0) {
                ModIconCache.put(key, pair.first, pair.second)
            }
            value = pair.first
        } else if (isActive) {
            value = null
        }
    }
    val modIconBitmap = modIconBitmapState.value

    val hasConflicts = issues.any { it is com.modulamobile.mods.ModDependencyIssue.Conflict }
    val hasMissing = issues.any { it is com.modulamobile.mods.ModDependencyIssue.MissingDependency }
    val hasIncompatibleMc = issues.any { it is com.modulamobile.mods.ModDependencyIssue.IncompatibleMinecraftVersion }
    val hasMalformed = issues.any { it is com.modulamobile.mods.ModDependencyIssue.MalformedMetadata }

    val cardBorderModifier = when {
        hasConflicts -> Modifier.border(1.dp, Color(0xFFFF5252).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
        hasMalformed -> Modifier.border(1.dp, Color(0xFFE040FB).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
        hasMissing || hasIncompatibleMc -> Modifier.border(1.dp, Color(0xFFFFB300).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
        else -> Modifier
    }

    GlassCard(
        variant = GlassVariant.DARK,
        modifier = Modifier.fillMaxWidth().then(cardBorderModifier)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            if (modIconBitmap != null) {
                Image(
                    bitmap = modIconBitmap,
                    contentDescription = mod.name,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .background(ColorBg4, RoundedCornerShape(8.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Extension,
                        contentDescription = null,
                        tint = if (isDisabled) TextMuted else if (hasConflicts) Color(0xFFFF5252) else themeAccentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Info
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        mod.name,
                        style = ModulaTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (isDisabled) TextMuted else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    // Loader badge
                    Box(
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            mod.loader.name.uppercase(),
                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    "${mod.version ?: "v?"} • ${FileUtils.byteCountToDisplaySize(mod.fileSize)}",
                    style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Render diagnostic issue badges if present
                if (issues.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        issues.forEach { issue ->
                            when (issue) {
                                is com.modulamobile.mods.ModDependencyIssue.Conflict -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .background(Color(0xFFFF5252).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                            .border(1.dp, Color(0xFFFF5252).copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFFF5252),
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            "CONFLICT: ${issue.conflictingModId.uppercase()}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = Color(0xFFFF8A80),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                is com.modulamobile.mods.ModDependencyIssue.MissingDependency -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .background(Color(0xFFFFB300).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                            .border(1.dp, Color(0xFFFFB300).copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Warning,
                                            contentDescription = null,
                                            tint = Color(0xFFFFB300),
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            "REQUIRES: ${issue.requiredModId.uppercase()}${if (issue.versionRange.isNotEmpty()) " (${issue.versionRange})" else ""}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = Color(0xFFFFD54F),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                is com.modulamobile.mods.ModDependencyIssue.IncompatibleMinecraftVersion -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .background(Color(0xFFFF9800).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                            .border(1.dp, Color(0xFFFF9800).copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = Color(0xFFFF9800),
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            "REQUIRES MC ${issue.requiredMcVersion}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = Color(0xFFFFB74D),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                is com.modulamobile.mods.ModDependencyIssue.MalformedMetadata -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .background(Color(0xFFE040FB).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                                            .border(1.dp, Color(0xFFE040FB).copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ReportProblem,
                                            contentDescription = null,
                                            tint = Color(0xFFE040FB),
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            "MALFORMED: ${issue.entryName}",
                                            style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = Color(0xFFEA80FC),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Action: Toggle Enable/Disable
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isDisabled) Color.White.copy(alpha = 0.06f) else themeAccentColor.copy(alpha = 0.2f))
                    .border(
                        1.dp,
                        if (isDisabled) Color.White.copy(alpha = 0.1f) else themeAccentColor.copy(alpha = 0.5f),
                        RoundedCornerShape(6.dp)
                    )
                    .clickable { onToggle() }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(
                    if (isDisabled) "DISABLED" else "ENABLED",
                    style = ModulaTypography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    ),
                    color = if (isDisabled) TextMuted else themeAccentColor
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Action: Delete
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete",
                    tint = Color(0xFFFF5252).copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun RealModCard(mod: ModrinthMod, isInstalled: Boolean, onInstall: () -> Unit) {
    val downloadsFormatted = if (mod.downloads > 1000000) {
        String.format(java.util.Locale.US, "%.1fM", mod.downloads / 1000000.0)
    } else if (mod.downloads > 1000) {
        String.format(java.util.Locale.US, "%.1fK", mod.downloads / 1000.0)
    } else {
        mod.downloads.toString()
    }

    val themeAccentColor = ModulaGreen

    GlassCard(
        variant = GlassVariant.DARK,
        modifier = Modifier.fillMaxWidth().height(180.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            if (mod.iconUrl != null) {
                AsyncImage(
                    model = mod.iconUrl,
                    contentDescription = mod.title,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(10.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(ColorBg4, RoundedCornerShape(10.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.GridView,
                        contentDescription = null,
                        tint = themeAccentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                mod.title,
                style = ModulaTypography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                "BY ${mod.author.uppercase()}",
                style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, letterSpacing = 1.5.sp),
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.weight(1f))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.05f)))
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = "Downloads",
                        tint = TextSecondary,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        downloadsFormatted,
                        style = ModulaTypography.labelSmall.copy(fontSize = 12.sp),
                        color = TextSecondary
                    )
                }

                if (isInstalled) {
                    Box(
                        modifier = Modifier
                            .background(Color(0xFF1B5E20).copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                            .border(1.dp, Color(0xFF4CAF50).copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Check, contentDescription = "Installed", tint = Color(0xFF4CAF50), modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("GET", style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Color(0xFF4CAF50))
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .glass(GlassVariant.GOLD, 4.dp)
                            .clickable { onInstall() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "Download", tint = ModulaTextOnGold, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ModpackCard(pack: ModrinthMod, onInstall: () -> Unit) {
    val themeAccentColor = ModulaGreen
    val downloadsFormatted = if (pack.downloads > 1000000) {
        String.format(java.util.Locale.US, "%.1fM", pack.downloads / 1000000.0)
    } else if (pack.downloads > 1000) {
        String.format(java.util.Locale.US, "%.1fK", pack.downloads / 1000.0)
    } else {
        pack.downloads.toString()
    }

    GlassCard(
        variant = GlassVariant.DARK,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (pack.iconUrl != null) {
                    AsyncImage(
                        model = pack.iconUrl,
                        contentDescription = pack.title,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .background(ColorBg4, RoundedCornerShape(12.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = themeAccentColor, modifier = Modifier.size(26.dp))
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        pack.title,
                        style = ModulaTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        "BY ${pack.author.uppercase()}",
                        style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, letterSpacing = 1.5.sp),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(11.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(downloadsFormatted, style = ModulaTypography.labelSmall.copy(fontSize = 12.sp), color = TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                GlassButton(
                    text = "INSTALL",
                    icon = Icons.Rounded.Download,
                    variant = GlassVariant.GOLD,
                    onClick = onInstall,
                    modifier = Modifier.height(34.dp)
                )
            }

            if (!pack.description.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    pack.description,
                    style = ModulaTypography.labelSmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun VersionSelectionDialog(
    mod: ModrinthMod,
    isModpack: Boolean,
    modsViewModel: ModsViewModel,
    onDismiss: () -> Unit,
    onVersionSelected: (String) -> Unit
) {
    var availableVersions by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(mod) {
        availableVersions = if (isModpack) {
            modsViewModel.getAvailableGameVersionsForModpack(mod.projectId)
        } else {
            modsViewModel.getAvailableGameVersionsForMod(mod.projectId)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF15151A),
        title = {
            Text("Select Target Version", color = Color.White, style = ModulaTypography.titleLarge)
        },
        text = {
            Column {
                Text(
                    "Which Minecraft version do you want to install ${mod.title} for?",
                    color = TextSecondary,
                    style = ModulaTypography.labelSmall
                )
                Spacer(modifier = Modifier.height(16.dp))

                if (availableVersions == null) {
                    Box(modifier = Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LocalModulaColors.current.primary)
                    }
                } else if (availableVersions!!.isEmpty()) {
                    Text("No versions found.", color = Color.Red, style = ModulaTypography.labelSmall)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(availableVersions!!) { ver ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .glass(GlassVariant.DARK, 8.dp)
                                    .border(1.dp, Color(0xFF2A2A35), RoundedCornerShape(8.dp))
                                    .clickable { onVersionSelected(ver) }
                                    .padding(12.dp)
                            ) {
                                Text(ver, color = Color.White, style = ModulaTypography.labelLarge)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = TextSecondary)
            }
        }
    )
}
