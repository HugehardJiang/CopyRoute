package com.copyroute.app.data

import android.content.Context
import android.content.SharedPreferences
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.StaticPin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _playbackConfig = MutableStateFlow(loadPlaybackConfig())
    val playbackConfig: StateFlow<PlaybackConfig> = _playbackConfig.asStateFlow()

    private val _lastSelectedRouteId = MutableStateFlow(loadLastSelectedRouteId())
    val lastSelectedRouteId: StateFlow<Long?> = _lastSelectedRouteId.asStateFlow()

    private val _lastStaticPin = MutableStateFlow(loadLastStaticPin())
    val lastStaticPin: StateFlow<StaticPin?> = _lastStaticPin.asStateFlow()

    private val _mapTileSourceId = MutableStateFlow(loadMapTileSourceId())
    val mapTileSourceId: StateFlow<String> = _mapTileSourceId.asStateFlow()

    private val _lastBrowserUrl = MutableStateFlow(loadLastBrowserUrl())
    val lastBrowserUrl: StateFlow<String> = _lastBrowserUrl.asStateFlow()

    private val _keepScreenOn = MutableStateFlow(loadKeepScreenOn())
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    private val _runFilterConfig = MutableStateFlow(loadRunFilterConfig())
    val runFilterConfig: StateFlow<RunFilterConfig> = _runFilterConfig.asStateFlow()

    fun updatePlaybackConfig(config: PlaybackConfig) {
        _playbackConfig.value = config
        prefs.edit().putString(KEY_PLAYBACK_CONFIG, json.encodeToString(config)).apply()
    }

    fun updatePlaybackConfig(transform: (PlaybackConfig) -> PlaybackConfig) {
        updatePlaybackConfig(transform(_playbackConfig.value))
    }

    fun setLastSelectedRouteId(routeId: Long?) {
        _lastSelectedRouteId.value = routeId
        prefs.edit().apply {
            if (routeId == null || routeId <= 0L) {
                remove(KEY_LAST_ROUTE_ID)
            } else {
                putLong(KEY_LAST_ROUTE_ID, routeId)
            }
        }.apply()
    }

    fun setLastStaticPin(pin: StaticPin?) {
        _lastStaticPin.value = pin
        prefs.edit().apply {
            if (pin == null) {
                remove(KEY_LAST_STATIC_PIN)
            } else {
                putString(KEY_LAST_STATIC_PIN, json.encodeToString(pin))
            }
        }.apply()
    }

    fun setMapTileSourceId(sourceId: String) {
        val clean = sourceId.trim().ifEmpty { DEFAULT_MAP_TILE_SOURCE }
        _mapTileSourceId.value = clean
        prefs.edit().putString(KEY_MAP_TILE_SOURCE_ID, clean).apply()
    }

    fun setLastBrowserUrl(url: String) {
        val clean = url.trim().ifEmpty { DEFAULT_BROWSER_URL }
        _lastBrowserUrl.value = clean
        prefs.edit().putString(KEY_LAST_BROWSER_URL, clean).apply()
    }

    fun setKeepScreenOn(enabled: Boolean) {
        _keepScreenOn.value = enabled
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
    }

    fun updateRunFilterConfig(config: RunFilterConfig) {
        val sanitized = sanitizeRunFilterConfig(config)
        _runFilterConfig.value = sanitized
        prefs.edit().putString(KEY_RUN_FILTER_CONFIG, json.encodeToString(sanitized)).apply()
    }

    fun updateRunFilterConfig(transform: (RunFilterConfig) -> RunFilterConfig) {
        updateRunFilterConfig(transform(_runFilterConfig.value))
    }

    private fun loadPlaybackConfig(): PlaybackConfig {
        val raw = prefs.getString(KEY_PLAYBACK_CONFIG, null) ?: return PlaybackConfig()
        return runCatching { json.decodeFromString<PlaybackConfig>(raw) }
            .getOrDefault(PlaybackConfig())
    }

    private fun loadLastSelectedRouteId(): Long? {
        if (!prefs.contains(KEY_LAST_ROUTE_ID)) return null
        val id = prefs.getLong(KEY_LAST_ROUTE_ID, -1L)
        return id.takeIf { it > 0L }
    }

    private fun loadLastStaticPin(): StaticPin? {
        val raw = prefs.getString(KEY_LAST_STATIC_PIN, null) ?: return null
        return runCatching { json.decodeFromString<StaticPin>(raw) }.getOrNull()
    }

    private fun loadMapTileSourceId(): String {
        return prefs.getString(KEY_MAP_TILE_SOURCE_ID, DEFAULT_MAP_TILE_SOURCE)
            ?: DEFAULT_MAP_TILE_SOURCE
    }

    private fun loadLastBrowserUrl(): String {
        return prefs.getString(KEY_LAST_BROWSER_URL, DEFAULT_BROWSER_URL)
            ?: DEFAULT_BROWSER_URL
    }

    private fun loadKeepScreenOn(): Boolean =
        prefs.getBoolean(KEY_KEEP_SCREEN_ON, DEFAULT_KEEP_SCREEN_ON)

    private fun loadRunFilterConfig(): RunFilterConfig {
        val raw = prefs.getString(KEY_RUN_FILTER_CONFIG, null) ?: return RunFilterConfig()
        val decoded = runCatching { json.decodeFromString<RunFilterConfig>(raw) }
            .getOrDefault(RunFilterConfig())
        return sanitizeRunFilterConfig(decoded)
    }

    private fun sanitizeRunFilterConfig(config: RunFilterConfig): RunFilterConfig =
        config.copy(
            excludedIds = NeuRunFilterCatalog.sanitizeIds(config.excludedIds),
            minKeepPerZone = config.minKeepPerZone.coerceIn(0, 2)
        )

    companion object {
        private const val PREFS_NAME = "copyroute_prefs"
        private const val KEY_PLAYBACK_CONFIG = "playback_config"
        private const val KEY_LAST_ROUTE_ID = "last_selected_route_id"
        private const val KEY_LAST_STATIC_PIN = "last_static_pin"
        private const val KEY_MAP_TILE_SOURCE_ID = "map_tile_source_id"
        private const val KEY_LAST_BROWSER_URL = "last_browser_url"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_RUN_FILTER_CONFIG = "run_filter_config"

        const val DEFAULT_MAP_TILE_SOURCE = "GAODE_STANDARD"
        const val DEFAULT_BROWSER_URL = "copyroute://diagnostics"
        const val DEFAULT_KEEP_SCREEN_ON = true
    }
}
