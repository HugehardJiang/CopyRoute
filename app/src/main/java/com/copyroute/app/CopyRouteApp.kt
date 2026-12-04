package com.copyroute.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import com.copyroute.app.browser.BrowserAntiDetectOptions
import com.copyroute.app.browser.BrowserController
import com.copyroute.app.data.AppPreferences
import com.copyroute.app.data.RouteRepository
import com.copyroute.app.data.db.CopyRouteDatabase
import com.copyroute.app.engine.DeviceLocationLocator
import com.copyroute.app.engine.RealLocationPassthroughManager
import com.copyroute.app.engine.RoutePlaybackEngine
import com.copyroute.app.engine.RouteRecorderManager
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.SpeedMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

class CopyRouteApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: CopyRouteDatabase by lazy {
        CopyRouteDatabase.getInstance(this)
    }

    val repository: RouteRepository by lazy {
        RouteRepository(database)
    }

    val preferences: AppPreferences by lazy {
        AppPreferences(this)
    }

    val recorderManager: RouteRecorderManager by lazy {
        RouteRecorderManager(applicationContext)
    }

    val playbackEngine: RoutePlaybackEngine by lazy {
        RoutePlaybackEngine(applicationContext)
    }

    val deviceLocator: DeviceLocationLocator by lazy {
        DeviceLocationLocator(applicationContext)
    }

    val realLocationPassthrough: RealLocationPassthroughManager by lazy {
        RealLocationPassthroughManager(deviceLocator, playbackEngine, appScope)
    }

    val browserController: BrowserController by lazy {
        BrowserController(
            context = applicationContext,
            virtualLocationFlow = playbackEngine.virtualLocation,
            preferences = preferences,
            repository = repository,
            parentScope = appScope,
            realLocationFlow = realLocationPassthrough.realLocationState,
            isUsingRealLocationFlow = realLocationPassthrough.isUsingRealLocation,
            isRealTransitioningFlow = realLocationPassthrough.isTransitioningToReal,
            passthroughPhaseFlow = realLocationPassthrough.phase
        )
    }

    private val uiPrefs: SharedPreferences by lazy {
        getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val _defaultCoordSystem = MutableStateFlow(CoordinateSystem.WGS84)
    val defaultCoordSystem: StateFlow<CoordinateSystem> = _defaultCoordSystem.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        configureOsmDroid()
        restoreInitialState()
    }

    fun setDefaultCoordSystem(system: CoordinateSystem) {
        _defaultCoordSystem.value = system
        uiPrefs.edit().putString(KEY_DEFAULT_COORD_SYSTEM, system.name).apply()
        browserController.setDefaultCoordSystem(system)
    }

    fun saveBrowserGlobalDefaults(
        stripWebViewUa: Boolean,
        blockWebRtcLocalIp: Boolean,
        desktopMode: Boolean,
        customUserAgent: String
    ) {
        uiPrefs.edit()
            .putBoolean(KEY_STRIP_WV_UA, stripWebViewUa)
            .putBoolean(KEY_BLOCK_WEBRTC, blockWebRtcLocalIp)
            .putBoolean(KEY_DESKTOP_MODE, desktopMode)
            .putString(KEY_CUSTOM_UA, customUserAgent)
            .apply()
        browserController.updateAntiDetectOptions { opts ->
            opts.copy(
                stripWebViewUa = stripWebViewUa,
                blockWebRtcLocalIp = blockWebRtcLocalIp,
                desktopMode = desktopMode,
                customUserAgent = customUserAgent
            )
        }
    }

    private fun configureOsmDroid() {
        val osmBase = File(cacheDir, "osmdroid").apply { mkdirs() }
        val osmTiles = File(osmBase, "tiles").apply { mkdirs() }
        val config = Configuration.getInstance()
        config.load(this, getSharedPreferences("osmdroid_prefs", Context.MODE_PRIVATE))
        config.userAgentValue = packageName
        config.osmdroidBasePath = osmBase
        config.osmdroidTileCache = osmTiles
    }

    private fun restoreInitialState() {
        playbackEngine.updateConfig(preferences.playbackConfig.value)

        if (!uiPrefs.getBoolean(KEY_V3_SPEED_DEFAULT_MIGRATED, false)) {
            val currentCfg = preferences.playbackConfig.value
            if (currentCfg.speedMode == SpeedMode.MULTIPLIER && currentCfg.speedMultiplier == 1.0f) {
                val migrated = currentCfg.copy(
                    speedMode = SpeedMode.CONSTANT_MPS,
                    constantSpeedMps = 1.4f
                )
                preferences.updatePlaybackConfig(migrated)
                playbackEngine.updateConfig(migrated)
            }
            uiPrefs.edit().putBoolean(KEY_V3_SPEED_DEFAULT_MIGRATED, true).apply()
        }

        if (!uiPrefs.getBoolean(KEY_V4_LOOP_DEFAULT_MIGRATED, false)) {
            val currentCfg = preferences.playbackConfig.value
            if (currentCfg.loopMode == LoopMode.ONCE) {
                val migrated = currentCfg.copy(loopMode = LoopMode.INFINITE)
                preferences.updatePlaybackConfig(migrated)
                playbackEngine.updateConfig(migrated)
            }
            uiPrefs.edit().putBoolean(KEY_V4_LOOP_DEFAULT_MIGRATED, true).apply()
        }

        if (!uiPrefs.getBoolean(KEY_V2_COORD_DEFAULTS_MIGRATED, false)) {
            uiPrefs.edit()
                .putString(KEY_DEFAULT_COORD_SYSTEM, CoordinateSystem.WGS84.name)
                .putBoolean(KEY_V2_COORD_DEFAULTS_MIGRATED, true)
                .apply()
            if (preferences.mapTileSourceId.value == "OSM_STANDARD") {
                preferences.setMapTileSourceId("GAODE_STANDARD")
            }
            appScope.launch {
                repository.deleteSiteConfig("m.amap.com")
                repository.deleteSiteConfig("map.baidu.com")
                browserController.setDefaultCoordSystem(CoordinateSystem.WGS84)
            }
        }

        val savedCoord = uiPrefs.getString(KEY_DEFAULT_COORD_SYSTEM, CoordinateSystem.WGS84.name)
            ?.let { runCatching { CoordinateSystem.valueOf(it) }.getOrNull() }
            ?: CoordinateSystem.WGS84
        _defaultCoordSystem.value = savedCoord
        browserController.setDefaultCoordSystem(savedCoord)

        val stripWv = uiPrefs.getBoolean(KEY_STRIP_WV_UA, true)
        val blockWebRtc = uiPrefs.getBoolean(KEY_BLOCK_WEBRTC, true)
        val desktopMode = uiPrefs.getBoolean(KEY_DESKTOP_MODE, false)
        val customUa = uiPrefs.getString(KEY_CUSTOM_UA, "") ?: ""

        browserController.updateAntiDetectOptions {
            BrowserAntiDetectOptions(
                spoofEnabled = true,
                targetCoordSystem = savedCoord,
                injectSensorMock = preferences.playbackConfig.value.antiDetect.sensorSimulationEnabled,
                blockWebRtcLocalIp = blockWebRtc,
                stripWebViewUa = stripWv,
                desktopMode = desktopMode,
                customUserAgent = customUa
            )
        }

        // Restore last active route or static pin so virtual location is never leaked on cold start
        val lastRouteId = preferences.lastSelectedRouteId.value
        val lastPin = preferences.lastStaticPin.value
        if (lastRouteId != null && lastRouteId > 0L) {
            appScope.launch {
                val detail = repository.getRouteDetail(lastRouteId)
                if (detail != null && detail.points.isNotEmpty()) {
                    if (preferences.playbackConfig.value.holdRouteStartWhenIdle) {
                        playbackEngine.setRouteStartHold(detail)
                    }
                } else if (lastPin != null) {
                    playbackEngine.setStaticPin(lastPin.lat, lastPin.lon, lastPin.coordSystem)
                }
            }
        } else if (lastPin != null) {
            playbackEngine.setStaticPin(lastPin.lat, lastPin.lon, lastPin.coordSystem)
        }
    }

    companion object {
        private const val UI_PREFS_NAME = "copyroute_ui_prefs"
        private const val KEY_DEFAULT_COORD_SYSTEM = "default_coord_system"
        private const val KEY_STRIP_WV_UA = "strip_wv_ua"
        private const val KEY_BLOCK_WEBRTC = "block_webrtc"
        private const val KEY_DESKTOP_MODE = "desktop_mode"
        private const val KEY_CUSTOM_UA = "global_custom_ua"
        private const val KEY_V2_COORD_DEFAULTS_MIGRATED = "v2_coord_defaults_migrated"
        private const val KEY_V3_SPEED_DEFAULT_MIGRATED = "v3_speed_default_migrated"
        private const val KEY_V4_LOOP_DEFAULT_MIGRATED = "v4_loop_default_migrated"
    }
}
