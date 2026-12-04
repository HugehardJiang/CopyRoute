package com.copyroute.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.copyroute.app.CopyRouteApp
import com.copyroute.app.browser.BrowserAntiDetectOptions
import com.copyroute.app.browser.BrowserController
import com.copyroute.app.browser.WebViewCapabilityReport
import com.copyroute.app.data.AppPreferences
import com.copyroute.app.data.RouteRepository
import com.copyroute.app.data.io.RouteSerializer
import com.copyroute.app.engine.DeviceLocationLocator
import com.copyroute.app.engine.DeviceLocationResult
import com.copyroute.app.engine.LocateOutcome
import com.copyroute.app.engine.PassthroughPhase
import com.copyroute.app.engine.RealLocationPassthroughManager
import com.copyroute.app.engine.RoutePlaybackEngine
import com.copyroute.app.engine.RouteRecorderManager
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.BookmarkItem
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.RecordingState
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.RunFilterTelemetry
import com.copyroute.app.model.SiteConfig
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.StaticPin
import com.copyroute.app.model.VirtualLocationState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CopyRouteViewModelFactory(
    private val app: CopyRouteApp
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(MapRecordViewModel::class.java) -> MapRecordViewModel(
                repository = app.repository,
                preferences = app.preferences,
                recorderManager = app.recorderManager,
                playbackEngine = app.playbackEngine,
                deviceLocator = app.deviceLocator
            ) as T

            modelClass.isAssignableFrom(RoutesViewModel::class.java) -> RoutesViewModel(
                repository = app.repository,
                preferences = app.preferences
            ) as T

            modelClass.isAssignableFrom(PlaybackViewModel::class.java) -> PlaybackViewModel(
                repository = app.repository,
                preferences = app.preferences,
                playbackEngine = app.playbackEngine,
                deviceLocator = app.deviceLocator,
                realLocationPassthrough = app.realLocationPassthrough
            ) as T

            modelClass.isAssignableFrom(BrowserViewModel::class.java) -> BrowserViewModel(
                repository = app.repository,
                preferences = app.preferences,
                browserController = app.browserController
            ) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                app = app,
                preferences = app.preferences,
                playbackEngine = app.playbackEngine,
                browserController = app.browserController
            ) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}

class MapRecordViewModel(
    private val repository: RouteRepository,
    private val preferences: AppPreferences,
    private val recorderManager: RouteRecorderManager,
    private val playbackEngine: RoutePlaybackEngine,
    private val deviceLocator: DeviceLocationLocator
) : ViewModel() {

    val recordingState: StateFlow<RecordingState> = recorderManager.state
    val virtualLocation: StateFlow<VirtualLocationState?> = playbackEngine.virtualLocation
    val playbackSnapshot: StateFlow<PlaybackSnapshot> = playbackEngine.snapshot
    val staticPin: StateFlow<StaticPin?> = preferences.lastStaticPin
    val mapTileSourceId: StateFlow<String> = preferences.mapTileSourceId

    private val _editorMode = MutableStateFlow(MapEditorMode.FIELD_RECORD)
    val editorMode: StateFlow<MapEditorMode> = _editorMode.asStateFlow()

    private val _drawInputMode = MutableStateFlow(HandDrawInputMode.CROSSHAIR)
    val drawInputMode: StateFlow<HandDrawInputMode> = _drawInputMode.asStateFlow()

    private val _drawnPoints = MutableStateFlow<List<RoutePoint>>(emptyList())
    val drawnPoints: StateFlow<List<RoutePoint>> = _drawnPoints.asStateFlow()

    private val _realLocation = MutableStateFlow<DeviceLocationResult?>(null)
    val realLocation: StateFlow<DeviceLocationResult?> = _realLocation.asStateFlow()

    private val _isLocating = MutableStateFlow(false)
    val isLocating: StateFlow<Boolean> = _isLocating.asStateFlow()

    private val _locateMessage = MutableStateFlow<String?>(null)
    val locateMessage: StateFlow<String?> = _locateMessage.asStateFlow()

    private val _locatePulse = MutableStateFlow(0)
    val locatePulse: StateFlow<Int> = _locatePulse.asStateFlow()

    var savedCameraCenterWgs84: Pair<Double, Double>? = null
        private set
    var savedCameraZoom: Double? = null
        private set

    private var locateJob: Job? = null
    private var hasAutoLocated = false

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeRouteDetail: StateFlow<RouteDetail?> = playbackEngine.snapshot
        .map { it.routeId }
        .flatMapLatest { routeId ->
            if (routeId != null && routeId > 0L) {
                repository.observeRouteDetail(routeId)
            } else {
                flowOf(null)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    fun selectTileSource(sourceId: String) {
        preferences.setMapTileSourceId(sourceId)
    }

    fun setEditorMode(mode: MapEditorMode) {
        _editorMode.value = mode
    }

    fun setDrawInputMode(mode: HandDrawInputMode) {
        _drawInputMode.value = mode
    }

    fun addDrawnPoint(wgsLat: Double, wgsLon: Double) {
        val current = _drawnPoints.value
        _drawnPoints.value = rebuildDrawnRoutePoints(
            current + RoutePoint(lat = wgsLat, lon = wgsLon)
        )
    }

    fun updateDrawnPoint(index: Int, wgsLat: Double, wgsLon: Double) {
        val current = _drawnPoints.value
        if (index !in current.indices) return
        val updated = current.toMutableList().apply {
            this[index] = this[index].copy(lat = wgsLat, lon = wgsLon)
        }
        _drawnPoints.value = rebuildDrawnRoutePoints(updated)
    }

    fun closeDrawnLoop() {
        val current = _drawnPoints.value
        if (current.size < 3) return
        val first = current.first()
        val last = current.last()
        if (GeoMath.haversineMeters(first.lat, first.lon, last.lat, last.lon) <= 2.0) return
        _drawnPoints.value = rebuildDrawnRoutePoints(
            current + RoutePoint(lat = first.lat, lon = first.lon)
        )
    }

    fun undoDrawnPoint() {
        val current = _drawnPoints.value
        if (current.isNotEmpty()) {
            _drawnPoints.value = current.dropLast(1)
        }
    }

    fun clearDrawnPoints() {
        _drawnPoints.value = emptyList()
    }

    private fun rebuildDrawnRoutePoints(points: List<RoutePoint>): List<RoutePoint> {
        if (points.isEmpty()) return emptyList()
        val rebuilt = ArrayList<RoutePoint>(points.size)
        for (i in points.indices) {
            val pt = points[i]
            val prev = rebuilt.lastOrNull()
            val dist = if (prev != null) GeoMath.haversineMeters(prev.lat, prev.lon, pt.lat, pt.lon) else 0.0
            val dtMs = if (prev == null) 0L else ((dist / 1.5) * 1000.0).toLong().coerceAtLeast(1000L)
            val bearing = if (prev != null) GeoMath.bearingDegrees(prev.lat, prev.lon, pt.lat, pt.lon) else 0f
            rebuilt.add(
                pt.copy(
                    seqIndex = i,
                    speedMps = 1.5f,
                    bearingDeg = bearing,
                    timestampOffsetMs = (prev?.timestampOffsetMs ?: 0L) + dtMs
                )
            )
        }
        return rebuilt
    }

    fun saveCameraState(wgsLat: Double, wgsLon: Double, zoom: Double) {
        savedCameraCenterWgs84 = wgsLat to wgsLon
        savedCameraZoom = zoom
    }

    fun consumeLocateMessage() {
        _locateMessage.value = null
    }

    fun autoLocateIfNeeded() {
        if (hasAutoLocated) return
        hasAutoLocated = true
        if (virtualLocation.value?.active == true || staticPin.value != null || savedCameraCenterWgs84 != null) {
            return
        }
        requestCurrentDeviceLocation(autoSilent = true)
    }

    fun requestCurrentDeviceLocation(autoSilent: Boolean = false) {
        if (!deviceLocator.hasLocationPermission()) {
            if (!autoSilent) {
                _locateMessage.value = "请先授予位置权限以获取当前位置"
            }
            return
        }
        if (!deviceLocator.hasEnabledProvider()) {
            if (!autoSilent) {
                _locateMessage.value = "系统定位服务未开启，请先打开定位开关"
            }
            return
        }

        val cached = deviceLocator.getBestLastKnownLocation(maxAgeMs = 600_000L)
        if (cached != null) {
            _realLocation.value = cached
            _locatePulse.value += 1
        }

        val isVeryFreshCache = cached != null &&
            (System.currentTimeMillis() - cached.timestampMs) <= 20_000L &&
            cached.accuracyMeters <= 65f

        locateJob?.cancel()
        if (isVeryFreshCache) {
            _isLocating.value = false
            if (!autoSilent) {
                _locateMessage.value = "已定位到当前位置"
            }
            locateJob = viewModelScope.launch {
                val outcome = deviceLocator.requestFreshLocation(3_500L)
                if (outcome is LocateOutcome.Success &&
                    !outcome.isCached &&
                    outcome.location.timestampMs > cached!!.timestampMs
                ) {
                    _realLocation.value = outcome.location
                    _locatePulse.value += 1
                }
            }
            return
        }

        locateJob = viewModelScope.launch {
            _isLocating.value = true
            try {
                if (cached != null) {
                    when (val outcome = deviceLocator.requestFreshLocation(3_500L)) {
                        is LocateOutcome.Success -> {
                            if (!outcome.isCached || outcome.location.timestampMs > cached.timestampMs) {
                                _realLocation.value = outcome.location
                                _locatePulse.value += 1
                            }
                        }

                        LocateOutcome.PermissionMissing,
                        LocateOutcome.ProvidersDisabled,
                        is LocateOutcome.Failed -> Unit
                    }
                    if (!autoSilent) {
                        _locateMessage.value = "已定位到当前位置"
                    }
                } else {
                    when (val outcome = deviceLocator.requestFreshLocation(5_500L)) {
                        is LocateOutcome.Success -> {
                            _realLocation.value = outcome.location
                            _locatePulse.value += 1
                            if (!autoSilent) {
                                _locateMessage.value = "已定位到当前位置"
                            }
                        }

                        LocateOutcome.PermissionMissing -> {
                            if (!autoSilent) {
                                _locateMessage.value = "请先授予位置权限以获取当前位置"
                            }
                        }

                        LocateOutcome.ProvidersDisabled -> {
                            if (!autoSilent) {
                                _locateMessage.value = "系统定位服务未开启，请先打开定位开关"
                            }
                        }

                        is LocateOutcome.Failed -> {
                            if (!autoSilent) {
                                _locateMessage.value = outcome.reason
                            }
                        }
                    }
                }
            } finally {
                _isLocating.value = false
            }
        }
    }

    fun startRecording() {
        recorderManager.startRecording()
    }

    fun pauseRecording() {
        recorderManager.pauseRecording()
    }

    fun resumeRecording() {
        recorderManager.resumeRecording()
    }

    fun discardRecording() {
        recorderManager.discard()
    }

    fun stopAndSaveRecording(name: String, description: String) {
        val points = recorderManager.stopAndCollect()
        if (points.isEmpty()) return
        viewModelScope.launch {
            val id = repository.saveRoute(
                name = name,
                points = points,
                description = description,
                coordSystem = CoordinateSystem.WGS84
            )
            preferences.setLastSelectedRouteId(id)
        }
    }

    fun saveDrawnRoute(name: String, description: String, points: List<RoutePoint>) {
        if (points.size < 2) return
        _drawnPoints.value = emptyList()
        viewModelScope.launch {
            val id = repository.saveRoute(
                name = name,
                points = points,
                description = description,
                coordSystem = CoordinateSystem.WGS84
            )
            preferences.setLastSelectedRouteId(id)
        }
    }

    fun setStaticPin(wgsLat: Double, wgsLon: Double) {
        val pin = StaticPin(
            lat = wgsLat,
            lon = wgsLon,
            coordSystem = CoordinateSystem.WGS84,
            label = "静态虚拟位置"
        )
        preferences.setLastStaticPin(pin)
        preferences.setLastSelectedRouteId(null)
        playbackEngine.setStaticPin(wgsLat, wgsLon, CoordinateSystem.WGS84)
    }
}

class RoutesViewModel(
    private val repository: RouteRepository,
    private val preferences: AppPreferences
) : ViewModel() {

    val routes: StateFlow<List<RouteSummary>> = repository.routes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val lastSelectedRouteId: StateFlow<Long?> = preferences.lastSelectedRouteId

    suspend fun importRoute(rawContent: String, displayName: String): Result<String> {
        return runCatching {
            val fallback = displayName.substringBeforeLast('.').ifBlank { "导入路线" }
            val detail = RouteSerializer.importFromText(
                rawText = rawContent,
                fallbackName = fallback
            ).detail
            val savedId = repository.saveRouteDetail(detail)
            preferences.setLastSelectedRouteId(savedId)
            detail.summary.name
        }
    }

    suspend fun importRouteText(
        rawText: String,
        customName: String = "",
        inputCoordSystem: CoordinateSystem = CoordinateSystem.WGS84
    ): Result<String> {
        return runCatching {
            val fallback = customName.trim().ifEmpty { "粘贴导入路线" }
            val parsed = RouteSerializer.importFromText(
                rawText = rawText,
                fallbackName = fallback,
                inputCoordSystem = inputCoordSystem
            )
            val finalDetail = if (customName.isNotBlank()) {
                parsed.detail.copy(summary = parsed.detail.summary.copy(name = customName.trim()))
            } else {
                parsed.detail
            }
            val savedId = repository.saveRouteDetail(finalDetail)
            preferences.setLastSelectedRouteId(savedId)
            "${finalDetail.summary.name}（${parsed.format.label} · ${finalDetail.points.size} 点）"
        }
    }

    suspend fun exportGpx(routeId: Long): String? {
        val detail = repository.getRouteDetail(routeId) ?: return null
        return RouteSerializer.exportToGpx(detail)
    }

    suspend fun exportJson(routeId: Long): String? {
        val detail = repository.getRouteDetail(routeId) ?: return null
        return RouteSerializer.exportToJson(detail)
    }

    fun renameRoute(routeId: Long, newName: String) {
        viewModelScope.launch {
            repository.renameRoute(routeId, newName)
        }
    }

    fun duplicateRoute(routeId: Long) {
        viewModelScope.launch {
            val detail = repository.getRouteDetail(routeId) ?: return@launch
            repository.duplicateRoute(routeId, "${detail.summary.name} 副本")
        }
    }

    fun deleteRoute(routeId: Long) {
        viewModelScope.launch {
            repository.deleteRoute(routeId)
            if (preferences.lastSelectedRouteId.value == routeId) {
                preferences.setLastSelectedRouteId(null)
            }
        }
    }
}

class PlaybackViewModel(
    private val repository: RouteRepository,
    private val preferences: AppPreferences,
    private val playbackEngine: RoutePlaybackEngine,
    private val deviceLocator: DeviceLocationLocator,
    private val realLocationPassthrough: RealLocationPassthroughManager
) : ViewModel() {

    val snapshot: StateFlow<PlaybackSnapshot> = playbackEngine.snapshot
    val virtualLocation: StateFlow<VirtualLocationState?> = playbackEngine.virtualLocation
    val playbackConfig: StateFlow<PlaybackConfig> = preferences.playbackConfig
    val routes: StateFlow<List<RouteSummary>> = repository.routes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val passthroughPhase: StateFlow<PassthroughPhase> = realLocationPassthrough.phase
    val isUsingRealLocation: StateFlow<Boolean> = realLocationPassthrough.isUsingRealLocation
    val realPassthroughLocation: StateFlow<VirtualLocationState?> = realLocationPassthrough.realLocationState
    val passthroughStatusMessage: StateFlow<String?> = realLocationPassthrough.statusMessage
    val isTransitioningToReal: StateFlow<Boolean> = realLocationPassthrough.isTransitioningToReal
    val isReturningToSim: StateFlow<Boolean> = realLocationPassthrough.isReturningToSim
    val willResumeOnArrival: StateFlow<Boolean> = realLocationPassthrough.willResumeOnArrival
    val realTransitionProgress: StateFlow<Float> = realLocationPassthrough.transitionProgress
    val remainingTransitMeters: StateFlow<Double> = realLocationPassthrough.remainingDistanceMeters

    fun toggleRealLocation(onPermissionMissing: () -> Unit = {}) {
        if (isUsingRealLocation.value) {
            realLocationPassthrough.returnToSimulated(autoPlayOnArrival = false)
        } else if (!deviceLocator.hasLocationPermission()) {
            onPermissionMissing()
            realLocationPassthrough.enable()
        } else {
            realLocationPassthrough.enable()
        }
    }

    fun consumePassthroughMessage() = realLocationPassthrough.consumeStatusMessage()

    fun startRoutePlayback(
        routeId: Long,
        config: PlaybackConfig,
        onReady: () -> Unit = {}
    ) {
        realLocationPassthrough.disable()
        preferences.updatePlaybackConfig(config)
        preferences.setLastSelectedRouteId(routeId)
        playbackEngine.updateConfig(config)
        viewModelScope.launch {
            val detail = repository.getRouteDetail(routeId) ?: return@launch
            playbackEngine.loadRoute(detail)
            playbackEngine.play()
            onReady()
        }
    }

    fun switchRouteHoldOrPlay(routeId: Long, autoPlay: Boolean = true) {
        realLocationPassthrough.disable()
        preferences.setLastSelectedRouteId(routeId)
        viewModelScope.launch {
            val detail = repository.getRouteDetail(routeId) ?: return@launch
            playbackEngine.loadRoute(detail)
            if (autoPlay) {
                playbackEngine.play()
            }
        }
    }

    fun togglePlayPause() {
        when {
            isUsingRealLocation.value -> {
                realLocationPassthrough.returnToSimulated(autoPlayOnArrival = true)
            }
            isReturningToSim.value -> {
                realLocationPassthrough.setResumeOnArrival(true)
            }
            else -> when (playbackEngine.snapshot.value.status) {
                PlaybackStatus.PLAYING -> playbackEngine.pause()
                PlaybackStatus.PAUSED,
                PlaybackStatus.IDLE,
                PlaybackStatus.COMPLETED -> {
                    realLocationPassthrough.disable()
                    playbackEngine.play()
                }
            }
        }
    }

    fun stopPlayback() {
        realLocationPassthrough.disable()
        playbackEngine.stop()
    }

    fun seekTo(fraction: Float) {
        playbackEngine.seekTo(fraction)
    }

    fun setSpeedMode(mode: SpeedMode) {
        val updated = preferences.playbackConfig.value.copy(speedMode = mode)
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }

    fun setLoopMode(mode: LoopMode) {
        val updated = preferences.playbackConfig.value.copy(loopMode = mode)
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }

    fun setRepeatCount(count: Int) {
        val clamped = count.coerceIn(1, 99)
        val updated = preferences.playbackConfig.value.copy(repeatCount = clamped)
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }

    fun setConstantSpeedMps(mps: Float) {
        val rounded = kotlin.math.round(mps.coerceIn(0.5f, 30.0f) * 10f) / 10f
        val updated = preferences.playbackConfig.value.copy(
            speedMode = SpeedMode.CONSTANT_MPS,
            constantSpeedMps = rounded
        )
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }

    fun setSpeedMultiplier(multiplier: Float) {
        val rounded = kotlin.math.round(multiplier.coerceIn(0.25f, 5.0f) * 10f) / 10f
        val updated = preferences.playbackConfig.value.copy(
            speedMode = SpeedMode.MULTIPLIER,
            speedMultiplier = rounded
        )
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }

    fun adjustSpeed(direction: Float) {
        val current = preferences.playbackConfig.value
        val updated = if (current.speedMode == SpeedMode.MULTIPLIER) {
            val next = (current.speedMultiplier + if (direction >= 0f) 0.5f else -0.5f)
                .coerceIn(0.5f, 5.0f)
            current.copy(speedMultiplier = next)
        } else {
            val cur = current.constantSpeedMps
            val step = if (direction >= 0f) {
                when {
                    cur < 5.0f -> 0.2f
                    cur < 12.0f -> 0.5f
                    else -> 1.0f
                }
            } else {
                when {
                    cur <= 5.0f -> -0.2f
                    cur <= 12.0f -> -0.5f
                    else -> -1.0f
                }
            }
            val next = kotlin.math.round((cur + step).coerceIn(0.5f, 30.0f) * 10f) / 10f
            current.copy(constantSpeedMps = next)
        }
        preferences.updatePlaybackConfig(updated)
        playbackEngine.updateConfig(updated)
    }
}

class BrowserViewModel(
    private val repository: RouteRepository,
    private val preferences: AppPreferences,
    val browserController: BrowserController
) : ViewModel() {

    val currentUrl: StateFlow<String> = browserController.currentUrl
    val pageTitle: StateFlow<String> = browserController.pageTitle
    val progress: StateFlow<Int> = browserController.progress
    val isLoading: StateFlow<Boolean> = browserController.isLoading
    val canGoBack: StateFlow<Boolean> = browserController.canGoBack
    val canGoForward: StateFlow<Boolean> = browserController.canGoForward
    val activeSiteConfig: StateFlow<SiteConfig> = browserController.activeSiteConfig
    val antiDetectOptions: StateFlow<BrowserAntiDetectOptions> = browserController.antiDetectOptions
    val runFilterConfig: StateFlow<RunFilterConfig> = preferences.runFilterConfig
    val runFilterTelemetry: StateFlow<RunFilterTelemetry> = browserController.runFilterTelemetry
    val bookmarks: StateFlow<List<BookmarkItem>> = repository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun toggleRunFilterEnabled(enabled: Boolean) = applyRunFilterEnabled(preferences, enabled)

    fun toggleRunFilterCheckpoint(id: Int) = applyToggleRunFilterCheckpoint(preferences, id)

    fun setRunFilterMinKeep(minKeep: Int) = applyRunFilterMinKeep(preferences, minKeep)

    fun clearRunFilterExclusions() = applyClearRunFilterExclusions(preferences)

    fun refreshRunFilterTelemetry() {
        browserController.refreshRunFilterTelemetry()
    }

    fun loadUrl(input: String) {
        browserController.loadUrl(input)
    }

    fun loadDiagnostics() {
        browserController.loadDiagnosticsPage()
    }

    fun goBack() {
        browserController.goBack()
    }

    fun goForward() {
        browserController.goForward()
    }

    fun reload() {
        browserController.reload()
    }

    fun stopLoading() {
        browserController.stopLoading()
    }

    fun toggleCoordinateSystem(system: CoordinateSystem) {
        browserController.toggleCoordinateSystem(system)
    }

    fun saveSiteConfig(config: SiteConfig) {
        browserController.applySiteConfig(config)
    }

    fun resetSiteConfig(host: String) {
        viewModelScope.launch {
            if (host.isNotBlank()) {
                repository.deleteSiteConfig(host)
            }
            browserController.applySiteConfig(RouteRepository.defaultSiteConfigFor(host))
        }
    }

    fun toggleCurrentBookmark() {
        val url = currentUrl.value.trim()
        if (url.isEmpty()) return
        val existing = bookmarks.value.firstOrNull { it.url == url }
        viewModelScope.launch {
            if (existing != null) {
                repository.deleteBookmark(existing.id)
            } else {
                val title = pageTitle.value.trim().ifEmpty {
                    BrowserController.extractHost(url).ifEmpty { url }
                }
                repository.addBookmark(title, url)
            }
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            repository.deleteBookmark(id)
        }
    }
}

class SettingsViewModel(
    private val app: CopyRouteApp,
    private val preferences: AppPreferences,
    private val playbackEngine: RoutePlaybackEngine,
    private val browserController: BrowserController
) : ViewModel() {

    val playbackConfig: StateFlow<PlaybackConfig> = preferences.playbackConfig
    val antiDetectOptions: StateFlow<BrowserAntiDetectOptions> = browserController.antiDetectOptions
    val capabilities: StateFlow<WebViewCapabilityReport> = browserController.capabilities
    val defaultCoordSystem: StateFlow<CoordinateSystem> = app.defaultCoordSystem
    val keepScreenOn: StateFlow<Boolean> = preferences.keepScreenOn
    val runFilterConfig: StateFlow<RunFilterConfig> = preferences.runFilterConfig
    val runFilterTelemetry: StateFlow<RunFilterTelemetry> = browserController.runFilterTelemetry

    fun toggleRunFilterEnabled(enabled: Boolean) = applyRunFilterEnabled(preferences, enabled)

    fun toggleRunFilterCheckpoint(id: Int) = applyToggleRunFilterCheckpoint(preferences, id)

    fun setRunFilterMinKeep(minKeep: Int) = applyRunFilterMinKeep(preferences, minKeep)

    fun clearRunFilterExclusions() = applyClearRunFilterExclusions(preferences)

    fun refreshRunFilterTelemetry() {
        browserController.refreshRunFilterTelemetry()
    }

    fun setKeepScreenOn(enabled: Boolean) {
        preferences.setKeepScreenOn(enabled)
    }

    fun updatePlaybackConfig(transform: (PlaybackConfig) -> PlaybackConfig) {
        preferences.updatePlaybackConfig { current ->
            val updated = transform(current)
            playbackEngine.updateConfig(updated)
            browserController.updateAntiDetectOptions { opts ->
                opts.copy(injectSensorMock = updated.antiDetect.sensorSimulationEnabled)
            }
            updated
        }
    }

    fun setDefaultCoordSystem(system: CoordinateSystem) {
        app.setDefaultCoordSystem(system)
    }

    fun updateBrowserGlobalSettings(
        stripWebViewUa: Boolean,
        blockWebRtcLocalIp: Boolean,
        desktopMode: Boolean,
        customUserAgent: String
    ) {
        app.saveBrowserGlobalDefaults(
            stripWebViewUa = stripWebViewUa,
            blockWebRtcLocalIp = blockWebRtcLocalIp,
            desktopMode = desktopMode,
            customUserAgent = customUserAgent
        )
    }

    fun refreshCapabilities() {
        browserController.detectWebViewCapabilities()
    }

    fun clearBrowserData() {
        browserController.clearBrowserData()
    }
}

private fun applyRunFilterEnabled(preferences: AppPreferences, enabled: Boolean) {
    preferences.updateRunFilterConfig { it.copy(enabled = enabled) }
}

private fun applyToggleRunFilterCheckpoint(preferences: AppPreferences, id: Int) {
    preferences.updateRunFilterConfig { current ->
        val nextIds = if (id in current.excludedIds) {
            current.excludedIds.filterNot { it == id }
        } else {
            NeuRunFilterCatalog.sanitizeIds(current.excludedIds + id)
        }
        current.copy(excludedIds = nextIds)
    }
}

private fun applyRunFilterMinKeep(preferences: AppPreferences, minKeep: Int) {
    preferences.updateRunFilterConfig { it.copy(minKeepPerZone = minKeep.coerceAtLeast(0)) }
}

private fun applyClearRunFilterExclusions(preferences: AppPreferences) {
    preferences.updateRunFilterConfig { it.copy(excludedIds = emptyList()) }
}
