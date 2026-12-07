package com.modulamobile.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.modulamobile.database.dao.InstalledVersionDao
import com.modulamobile.database.entities.InstalledVersionEntity
import com.modulamobile.network.ApiResult
import com.modulamobile.network.VersionEntry
import com.modulamobile.repositories.VersionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import android.util.Log

import com.modulamobile.data.settings.SettingsRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

import com.movtery.zalithlauncher.game.addons.modloader.cleanroom.CleanroomVersion
import com.movtery.zalithlauncher.game.addons.modloader.cleanroom.CleanroomVersions
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.fabric.FabricVersion
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.fabric.FabricVersions
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.legacyfabric.LegacyFabricVersion
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.legacyfabric.LegacyFabricVersions
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.quilt.QuiltVersion
import com.movtery.zalithlauncher.game.addons.modloader.fabriclike.quilt.QuiltVersions
import com.movtery.zalithlauncher.game.addons.modloader.forgelike.forge.ForgeVersion
import com.movtery.zalithlauncher.game.addons.modloader.forgelike.forge.ForgeVersions
import com.movtery.zalithlauncher.game.addons.modloader.forgelike.neoforge.NeoForgeVersion
import com.movtery.zalithlauncher.game.addons.modloader.forgelike.neoforge.NeoForgeVersions
import com.movtery.zalithlauncher.game.addons.modloader.optifine.OptiFineVersion
import com.movtery.zalithlauncher.game.addons.modloader.optifine.OptiFineVersions
import com.movtery.zalithlauncher.game.download.game.GameDownloadInfo

enum class InstallLoaderType(val label: String) {
    VANILLA("Vanilla"),
    FABRIC("Fabric"),
    FORGE("Forge"),
    NEOFORGE("NeoForge"),
    QUILT("Quilt"),
    LEGACY_FABRIC("LegacyFabric"),
    OPTIFINE("OptiFine"),
    CLEANROOM("Cleanroom")
}

data class LoaderVersionOption(
    val displayName: String,
    val raw: Any
)

sealed interface LoaderFetchState {
    data object Idle : LoaderFetchState
    data object Loading : LoaderFetchState
    data class Loaded(val options: List<LoaderVersionOption>) : LoaderFetchState
    data class Error(val message: String) : LoaderFetchState
}

@HiltViewModel
class VersionsViewModel @Inject constructor(
    private val versionRepository: VersionRepository,
    private val installedVersionDao: InstalledVersionDao,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _rawVersions = MutableStateFlow<List<VersionEntry>>(emptyList())

    val versions: StateFlow<List<VersionEntry>> = combine(_rawVersions, settingsRepository.enableSnapshots) { list, enableSnapshots ->
        if (enableSnapshots) {
            list
        } else {
            list.filter { it.type != "snapshot" }
        }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), emptyList())
    
    private val _latestRelease = MutableStateFlow("")
    val latestRelease: StateFlow<String> = _latestRelease.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    
    val installedVersions = installedVersionDao.getAllInstalledVersions()

    private val _loaderFetchState = MutableStateFlow<LoaderFetchState>(LoaderFetchState.Idle)
    val loaderFetchState: StateFlow<LoaderFetchState> = _loaderFetchState.asStateFlow()

    fun fetchLoaderVersions(mcVersion: String, loader: InstallLoaderType) {
        if (loader == InstallLoaderType.VANILLA) {
            _loaderFetchState.value = LoaderFetchState.Idle
            return
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            _loaderFetchState.value = LoaderFetchState.Loading
            runCatching {
                when (loader) {
                    InstallLoaderType.VANILLA -> emptyList()
                    InstallLoaderType.FABRIC -> FabricVersions.fetchFabricLoaderList(mcVersion).orEmpty().map {
                        LoaderVersionOption(it.version, it)
                    }
                    InstallLoaderType.FORGE -> ForgeVersions.fetchForgeList(mcVersion).orEmpty().map {
                        LoaderVersionOption(it.versionName, it)
                    }
                    InstallLoaderType.NEOFORGE -> NeoForgeVersions.fetchNeoForgeList(gameVersion = mcVersion).orEmpty().map {
                        LoaderVersionOption(it.versionName, it)
                    }
                    InstallLoaderType.QUILT -> QuiltVersions.fetchQuiltLoaderList(mcVersion).orEmpty().map {
                        LoaderVersionOption(it.version, it)
                    }
                    InstallLoaderType.LEGACY_FABRIC -> LegacyFabricVersions.fetchFabricLoaderList(mcVersion).orEmpty().map {
                        LoaderVersionOption(it.version, it)
                    }
                    InstallLoaderType.OPTIFINE -> OptiFineVersions.fetchOptiFineList(gameVersion = mcVersion).orEmpty().map {
                        LoaderVersionOption(it.realVersion, it)
                    }
                    InstallLoaderType.CLEANROOM -> CleanroomVersions.fetchLoaderList(mcVersion).orEmpty().map {
                        LoaderVersionOption(it.version, it)
                    }
                }
            }.onSuccess { list ->
                _loaderFetchState.value = LoaderFetchState.Loaded(list)
            }.onFailure { e ->
                _loaderFetchState.value = LoaderFetchState.Error(
                    e.localizedMessage ?: e.message ?: "Failed to load ${loader.label} versions"
                )
            }
        }
    }

    fun buildGameDownloadInfo(
        mcVersion: String,
        customName: String,
        overwrite: Boolean,
        loader: InstallLoaderType,
        selectedOption: LoaderVersionOption?
    ): Result<GameDownloadInfo> = runCatching {
        val raw = selectedOption?.raw
        val resolvedName = customName.trim().ifEmpty { mcVersion }
        when (loader) {
            InstallLoaderType.VANILLA -> GameDownloadInfo(
                gameVersion = mcVersion,
                customVersionName = resolvedName,
                overwrite = overwrite
            )
            InstallLoaderType.FABRIC -> {
                val v = raw as? FabricVersion ?: error("A valid Fabric version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, fabric = v)
            }
            InstallLoaderType.FORGE -> {
                val v = raw as? ForgeVersion ?: error("A valid Forge version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, forge = v)
            }
            InstallLoaderType.NEOFORGE -> {
                val v = raw as? NeoForgeVersion ?: error("A valid NeoForge version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, neoforge = v)
            }
            InstallLoaderType.QUILT -> {
                val v = raw as? QuiltVersion ?: error("A valid Quilt version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, quilt = v)
            }
            InstallLoaderType.LEGACY_FABRIC -> {
                val v = raw as? LegacyFabricVersion ?: error("A valid LegacyFabric version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, legacyFabric = v)
            }
            InstallLoaderType.OPTIFINE -> {
                val v = raw as? OptiFineVersion ?: error("A valid OptiFine version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, optifine = v)
            }
            InstallLoaderType.CLEANROOM -> {
                val v = raw as? CleanroomVersion ?: error("A valid Cleanroom version must be selected.")
                GameDownloadInfo(gameVersion = mcVersion, customVersionName = resolvedName, overwrite = overwrite, cleanroom = v)
            }
        }
    }

    init {
        fetchVersions()
    }

    private val CACHE_KEY = stringPreferencesKey("VERSION_MANIFEST_CACHE")
    private val CACHE_TIME_KEY = longPreferencesKey("VERSION_MANIFEST_CACHE_TIME")

    fun fetchVersions() {
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            
            // Check cache first
            val cacheTime = settingsRepository.dataStore.data.map { it[CACHE_TIME_KEY] ?: 0L }.first()
            val isCacheFresh = System.currentTimeMillis() - cacheTime < 5 * 60 * 1000 // 5 minutes
            
            if (isCacheFresh) {
                val cachedJson = settingsRepository.dataStore.data.map { it[CACHE_KEY] }.first()
                if (!cachedJson.isNullOrEmpty()) {
                    try {
                        val manifest: com.modulamobile.network.VersionManifest = Json { ignoreUnknownKeys = true }.decodeFromString(cachedJson)
                        _rawVersions.value = manifest.versions
                        _latestRelease.value = manifest.latest.release
                        _isLoading.value = false
                        return@launch
                    } catch (e: Exception) {
                        Log.e("MODULA_API_ERROR", "Failed: ${e.javaClass.simpleName} - ${e.message}", e)
                        e.printStackTrace()
                    }
                }
            }

            when (val result = versionRepository.getVersions()) {
                is ApiResult.Success -> {
                    _rawVersions.value = result.data.versions
                    _latestRelease.value = result.data.latest.release
                    
                    try {
                        settingsRepository.dataStore.edit { prefs ->
                            prefs[CACHE_KEY] = Json { ignoreUnknownKeys = true }.encodeToString(result.data)
                            prefs[CACHE_TIME_KEY] = System.currentTimeMillis()
                        }
                    } catch (e: Exception) {
                        Log.e("MODULA_API_ERROR", "Failed: ${e.javaClass.simpleName} - ${e.message}", e)
                        e.printStackTrace()
                    }
                }
                is ApiResult.Error, is ApiResult.NetworkError -> {
                    // Try to load cached version even if stale
                    val cachedJson = settingsRepository.dataStore.data.map { it[CACHE_KEY] }.first()
                    if (!cachedJson.isNullOrEmpty()) {
                        try {
                            val manifest: com.modulamobile.network.VersionManifest = Json { ignoreUnknownKeys = true }.decodeFromString(cachedJson)
                            _rawVersions.value = manifest.versions
                            _latestRelease.value = manifest.latest.release
                        } catch (e: Exception) {
                            Log.e("MODULA_API_ERROR", "Failed: ${e.javaClass.simpleName} - ${e.message}", e)
                            _error.value = "Cannot load versions. Check your internet connection and try again."
                        }
                    } else {
                        _error.value = "Cannot load versions. Check your internet connection and try again."
                    }
                }
                else -> {}
            }
            _isLoading.value = false
        }
    }
}
