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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import com.modulamobile.ui.components.LiteCard
import com.modulamobile.ui.components.LitePrimaryButton
import com.modulamobile.ui.components.LiteStatusBadge
import com.modulamobile.ui.components.ModulaBrandedHeader
import com.modulamobile.ui.components.ModulaSectionHeader
import com.modulamobile.ui.theme.ModulaBgBase
import com.modulamobile.ui.theme.ModulaGreen
import com.modulamobile.ui.settings.SettingsViewModel
import com.modulamobile.ui.theme.LiteFlowColors
import com.modulamobile.ui.theme.LiteFlowTypography
import com.movtery.zalithlauncher.BuildConfig
import com.movtery.zalithlauncher.game.account.AccountsManager
import com.movtery.zalithlauncher.game.account.SkinResolver
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.game.version.installed.VersionsManager
import com.movtery.zalithlauncher.setting.AllSettings

private data class LiteNewsItem(
    val title: String,
    val category: String,
    val text: String,
    val imageUrl: String,
    val link: String
)

private object SessionNewsCache {
    private val fetchMutex = Mutex()
    @Volatile
    private var cachedItems: List<LiteNewsItem>? = null

    fun getCached(): List<LiteNewsItem>? = cachedItems

    suspend fun getOrFetch(fetcher: suspend () -> List<LiteNewsItem>?): List<LiteNewsItem>? {
        cachedItems?.let { return it }
        return fetchMutex.withLock {
            cachedItems?.let { return it }
            val fetched = fetcher()
            if (fetched != null) {
                cachedItems = fetched
            }
            cachedItems
        }
    }
}

@Composable
fun HomeScreen(
    onNavigateToVersions: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigateToProfile: () -> Unit = onNavigateToSettings,
    onNavigateToMods: () -> Unit = {},
    onNavigateToModpacks: () -> Unit = {},
    onNavigateToResourcePacks: () -> Unit = {},
    onNavigateToShaders: () -> Unit = {},
    onLaunchGame: (Version?) -> Unit = {},
    settingsViewModel: SettingsViewModel = hiltViewModel()
) {
    val currentAccount by AccountsManager.currentAccountFlow.collectAsState(initial = null)
    val currentVersion by VersionsManager.currentVersion.collectAsState()
    val installedVersions = VersionsManager.versions
    val ramAllocationMb = AllSettings.ramAllocation.state ?: 4096
    val username = currentAccount?.username ?: "Player"
    val performanceMode = com.modulamobile.ui.state.LocalPerformanceMode.current
    var avatarUrl by remember(currentAccount) { mutableStateOf<String?>(null) }
    var newsItems by remember { mutableStateOf(SessionNewsCache.getCached().orEmpty()) }
    var isLoadingNews by remember { mutableStateOf(!performanceMode && SessionNewsCache.getCached() == null) }
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(currentAccount) {
        avatarUrl = SkinResolver.getAvatarUrl(currentAccount)
    }

    LaunchedEffect(performanceMode) {
        if (performanceMode) {
            isLoadingNews = false
            return@LaunchedEffect
        }
        val cached = SessionNewsCache.getCached()
        if (cached != null) {
            newsItems = cached
            isLoadingNews = false
            return@LaunchedEffect
        }
        isLoadingNews = true
        try {
            val fetched = withContext(Dispatchers.IO) {
                SessionNewsCache.getOrFetch {
                    var conn: java.net.HttpURLConnection? = null
                    try {
                        conn = (URL("https://raw.githubusercontent.com/NOVE300IQ/modula-news/main/news.json").openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 5000
                            readTimeout = 5000
                        }
                        val text = conn.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(text)
                        val entries = json.getJSONArray("entries")
                        buildList {
                            for (i in 0 until minOf(entries.length(), 5)) {
                                val e = entries.getJSONObject(i)
                                val imgUrl = e.optJSONObject("playPageImage")?.optString("url")
                                    ?: e.optJSONObject("newsPageImage")?.optString("url")
                                    ?: ""
                                add(
                                    LiteNewsItem(
                                        title = e.optString("title"),
                                        category = e.optString("category"),
                                        text = e.optString("text"),
                                        imageUrl = imgUrl,
                                        link = e.optString("readMoreLink")
                                    )
                                )
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        conn?.disconnect()
                        throw e
                    } catch (_: Exception) {
                        null
                    } finally {
                        conn?.disconnect()
                    }
                }
            }
            if (fetched != null) {
                newsItems = fetched
            }
        } finally {
            if (isActive) {
                isLoadingNews = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ModulaBgBase)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 24.dp)
    ) {
        // 1. Compact Modula Terrain Header & Account Access
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Modula",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = com.modulamobile.ui.theme.TerrainTextPrimary
                )
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(com.modulamobile.ui.theme.TerrainSurface)
                        .border(1.dp, com.modulamobile.ui.theme.TerrainBorder, RoundedCornerShape(24.dp))
                        .clickable(onClick = onNavigateToProfile)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (avatarUrl != null) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = username,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = username,
                            tint = com.modulamobile.ui.theme.TerrainPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = username,
                        style = LiteFlowTypography.body.copy(fontWeight = FontWeight.Medium),
                        color = com.modulamobile.ui.theme.TerrainTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 1b. Neutral Offline-Safe Terrain Hero
        item(key = "terrain_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(com.modulamobile.ui.theme.TerrainSurface)
                    .border(1.dp, com.modulamobile.ui.theme.TerrainBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                Text(
                    text = "MINECRAFT JAVA EDITION",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = com.modulamobile.ui.theme.TerrainPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Ready for your world",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = com.modulamobile.ui.theme.TerrainTextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Offline-safe launch environment",
                    fontSize = 12.sp,
                    color = com.modulamobile.ui.theme.TerrainTextSecondary
                )
            }
        }

        // 2. Selected Minecraft Installation (3 States)
        item(key = "installation") {
            LiteCard(
                modifier = Modifier.fillMaxWidth(),
                selected = currentVersion != null
            ) {
                val ver = currentVersion
                when {
                    installedVersions.isEmpty() -> {
                        Text(
                            text = "No Minecraft Installed",
                            style = LiteFlowTypography.titleLarge,
                            color = LiteFlowColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Install a Minecraft Java Edition version to start playing.",
                            style = LiteFlowTypography.body,
                            color = LiteFlowColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LitePrimaryButton(
                            text = "Install Minecraft",
                            onClick = onNavigateToVersions,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    ver == null -> {
                        Text(
                            text = "No Version Selected",
                            style = LiteFlowTypography.titleLarge,
                            color = LiteFlowColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${installedVersions.size} version(s) available. Select one to launch.",
                            style = LiteFlowTypography.body,
                            color = LiteFlowColors.TextSecondary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LitePrimaryButton(
                            text = "Select Version",
                            onClick = onNavigateToVersions,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {
                        val loaderName = ver.getVersionInfo()?.loaderInfo?.loader?.displayName ?: "Vanilla"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ver.getVersionName(),
                                    style = LiteFlowTypography.titleLarge,
                                    color = LiteFlowColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "RAM: ${ramAllocationMb} MB",
                                    style = LiteFlowTypography.label,
                                    color = LiteFlowColors.TextSecondary
                                )
                            }
                            LiteStatusBadge(text = loaderName)
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            LitePrimaryButton(
                                text = "PLAY",
                                onClick = { onLaunchGame(ver) },
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LiteFlowColors.Bg2)
                                    .border(1.dp, LiteFlowColors.BorderSubtle, RoundedCornerShape(10.dp))
                                    .clickable(onClick = onNavigateToVersions)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Switch",
                                    style = LiteFlowTypography.titleMedium,
                                    color = LiteFlowColors.TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Quick Access 2x2 Grid
        item(key = "quick_access_header") {
            ModulaSectionHeader(title = "Quick Access")
        }
        item(key = "quick_access_row1") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiteQuickAccessTile(
                    icon = Icons.Rounded.Extension,
                    title = "Mods",
                    onClick = onNavigateToMods,
                    modifier = Modifier.weight(1f)
                )
                LiteQuickAccessTile(
                    icon = Icons.Rounded.Inventory2,
                    title = "Modpacks",
                    onClick = onNavigateToModpacks,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item(key = "quick_access_row2") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LiteQuickAccessTile(
                    icon = Icons.Rounded.Palette,
                    title = "Resource Packs",
                    onClick = onNavigateToResourcePacks,
                    modifier = Modifier.weight(1f)
                )
                LiteQuickAccessTile(
                    icon = Icons.Rounded.AutoAwesome,
                    title = "Shaders",
                    onClick = onNavigateToShaders,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 4. Modula Engine
        item(key = "engine") {
            LiteCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNavigateToSettings)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Modula Engine",
                            style = LiteFlowTypography.titleMedium,
                            color = LiteFlowColors.TextPrimary
                        )
                        Text(
                            text = "JVM, renderer, and Performance Mode settings",
                            style = LiteFlowTypography.label,
                            color = LiteFlowColors.TextSecondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = LiteFlowColors.TextMuted
                    )
                }
            }
        }

        // 5. News (from news.json)
        item(key = "news_header") {
            ModulaSectionHeader(title = "News")
        }
        if (performanceMode) {
            item(key = "news_perf_disabled") {
                LiteCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "News disabled in Performance Mode.",
                        style = LiteFlowTypography.body,
                        color = LiteFlowColors.TextSecondary
                    )
                }
            }
        } else if (newsItems.isEmpty()) {
            item(key = "news_empty") {
                LiteCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (isLoadingNews) "Loading news..." else "No news available offline.",
                        style = LiteFlowTypography.body,
                        color = LiteFlowColors.TextSecondary
                    )
                }
            }
        } else {
            items(newsItems.size, key = { "news_$it" }) { index ->
                val item = newsItems[index]
                LiteCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = item.link.isNotBlank()) { uriHandler.openUri(item.link) }
                ) {
                    if (item.imageUrl.isNotBlank()) {
                        AsyncImage(
                            model = item.imageUrl,
                            contentDescription = item.title,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (item.category.isNotBlank()) {
                        LiteStatusBadge(text = item.category.uppercase())
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = item.title,
                        style = LiteFlowTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = LiteFlowColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.text.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.text,
                            style = LiteFlowTypography.body,
                            color = LiteFlowColors.TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Upstream GPLv3 Section 7 attribution notice
        item(key = "upstream_attribution") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Unofficial Modified Versions",
                    style = LiteFlowTypography.label,
                    color = LiteFlowColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun LiteQuickAccessTile(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(LiteFlowColors.Bg1)
            .border(1.dp, LiteFlowColors.BorderSubtle, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = LiteFlowColors.Indigo,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = LiteFlowTypography.titleMedium,
            color = LiteFlowColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
