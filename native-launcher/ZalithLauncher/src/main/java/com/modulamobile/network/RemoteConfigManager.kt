package com.modulamobile.network

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.IOException

@Serializable
data class RemoteConfig(
    val maintenanceMode: Boolean = false,
    val latestAppVersion: String = "1.0.0",
    val forceUpdate: Boolean = false,
    val updateUrl: String = "",
    val disableSnapshots: Boolean = false,
    val motdMessage: String? = null
)

@Singleton
class RemoteConfigManager(
    private val client: HttpClient,
    initialConfigUrl: String? = null,
    autoFetchOnInit: Boolean = true
) {
    @Inject
    constructor(client: HttpClient) : this(client, null, true)
    companion object {
        private const val TAG = "RemoteConfig"
        const val DEFAULT_CONFIG_URL = "https://raw.githubusercontent.com/modula-mobile/modula-mobile/main/remote_config.json"

        // Cooldown throttle: 15 minutes after failure/404 to avoid querying missing endpoint on every refresh
        const val FAILURE_COOLDOWN_MS = 15 * 60 * 1000L

        // Cache lifetime for successful fetch: 1 hour
        const val SUCCESS_CACHE_MS = 60 * 60 * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val _config = MutableStateFlow(RemoteConfig())
    val config: StateFlow<RemoteConfig> = _config.asStateFlow()

    @Volatile
    var customConfigUrl: String? = null

    val effectiveConfigUrl: String
        get() = customConfigUrl ?: DEFAULT_CONFIG_URL

    @Volatile
    var lastFetchAttemptTime: Long = 0L
        private set

    @Volatile
    var lastFetchSuccess: Boolean = false
        private set

    init {
        if (initialConfigUrl != null) {
            customConfigUrl = initialConfigUrl
        }
        if (autoFetchOnInit) {
            scope.launch {
                fetchConfig()
            }
        }
    }

    /**
     * Fetches remote configuration with status checking, safe fallback, and request throttling.
     * @param force If true, bypasses cooldown throttling.
     * @return true if config was successfully fetched and updated, false if defaults were used.
     */
    suspend fun fetchConfig(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        val cooldown = if (lastFetchSuccess) SUCCESS_CACHE_MS else FAILURE_COOLDOWN_MS
        if (!force && (now - lastFetchAttemptTime < cooldown)) {
            Log.d(TAG, "Skipping remote config fetch; throttling cooldown active (${(cooldown - (now - lastFetchAttemptTime)) / 1000}s remaining)")
            return lastFetchSuccess
        }

        lastFetchAttemptTime = now

        return try {
            val response: HttpResponse = client.get(effectiveConfigUrl)
            val statusCode = response.status.value

            when {
                response.status == HttpStatusCode.NotFound -> {
                    Log.w(TAG, "Remote configuration endpoint unavailable (HTTP 404 at $effectiveConfigUrl). Using built-in defaults.")
                    _config.value = RemoteConfig()
                    lastFetchSuccess = false
                    false
                }
                !response.status.isSuccess() -> {
                    Log.w(TAG, "Remote configuration request failed with HTTP $statusCode. Using built-in defaults.")
                    _config.value = RemoteConfig()
                    lastFetchSuccess = false
                    false
                }
                else -> {
                    val rawBody = response.bodyAsText()
                    val parsed = try {
                        json.decodeFromString<RemoteConfig>(rawBody)
                    } catch (e: Exception) {
                        Log.w(TAG, "Remote configuration payload is malformed JSON (${e.message}). Using built-in defaults.")
                        _config.value = RemoteConfig()
                        lastFetchSuccess = false
                        return false
                    }

                    _config.value = parsed
                    lastFetchSuccess = true
                    Log.i(TAG, "Remote configuration successfully loaded from $effectiveConfigUrl (maintenance=${parsed.maintenanceMode}, version=${parsed.latestAppVersion})")
                    true
                }
            }
        } catch (e: HttpRequestTimeoutException) {
            Log.w(TAG, "Remote configuration request timed out (${e.message}). Using built-in defaults.")
            _config.value = RemoteConfig()
            lastFetchSuccess = false
            false
        } catch (e: IOException) {
            Log.w(TAG, "Network connection failure while fetching remote configuration: ${e.message}. Using built-in defaults.")
            _config.value = RemoteConfig()
            lastFetchSuccess = false
            false
        } catch (e: Exception) {
            Log.w(TAG, "Unexpected error fetching remote configuration (${e.message}). Using built-in defaults.")
            _config.value = RemoteConfig()
            lastFetchSuccess = false
            false
        }
    }
}
