package com.copyroute.app.engine

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.RecordingState
import com.copyroute.app.model.RoutePoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * GPS route recorder backed strictly by Android's native [LocationManager]
 * (`GPS_PROVIDER` + `NETWORK_PROVIDER`), with zero `com.google.android.gms` dependencies.
 */
class RouteRecorderManager(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val gpsFilter: GpsFilter = GpsFilter(),
    private val elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() }
) {
    private val locationManager: LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val recordedPoints = mutableListOf<RoutePoint>()
    private var accumulatedActiveMs: Long = 0L
    private var segmentStartElapsedMs: Long = 0L
    private var lastGpsFixElapsedMs: Long = Long.MIN_VALUE
    private var durationTickerJob: Job? = null
    private var registeredListeners: Boolean = false

    private val serviceListener = LocationForegroundService.ActionListener { mode, action ->
        if (mode != LocationForegroundService.Mode.RECORDING) return@ActionListener
        if (!_state.value.isRecording) return@ActionListener
        when (action) {
            LocationForegroundService.UserAction.PAUSE_OR_RESUME -> {
                if (_state.value.isPaused) resumeRecording() else pauseRecording()
            }
            LocationForegroundService.UserAction.STOP -> {
                stopAndCollect()
            }
        }
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastGpsFixElapsedMs = elapsedRealtimeMs()
            handleIncomingLocation(location)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val networkListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val now = elapsedRealtimeMs()
            val gpsRecent = lastGpsFixElapsedMs != Long.MIN_VALUE &&
                (now - lastGpsFixElapsedMs) < GPS_PRIORITY_WINDOW_MS
            if (!gpsRecent) {
                handleIncomingLocation(location)
            }
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val fusedListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val now = elapsedRealtimeMs()
            val gpsRecent = lastGpsFixElapsedMs != Long.MIN_VALUE &&
                (now - lastGpsFixElapsedMs) < GPS_PRIORITY_WINDOW_MS
            if (!gpsRecent) {
                handleIncomingLocation(location)
            }
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    init {
        LocationForegroundService.addActionListener(serviceListener)
    }

    @Synchronized
    fun startRecording(routeName: String = defaultRouteName()) {
        val current = _state.value
        if (current.isRecording) return

        gpsFilter.reset()
        recordedPoints.clear()
        accumulatedActiveMs = 0L
        segmentStartElapsedMs = elapsedRealtimeMs()
        lastGpsFixElapsedMs = Long.MIN_VALUE

        _state.value = RecordingState(
            isRecording = true,
            isPaused = false,
            routeName = routeName.ifBlank { defaultRouteName() },
            pointCount = 0,
            totalDistanceMeters = 0.0,
            durationMs = 0L,
            lastPoint = null,
            points = emptyList()
        )

        registerLocationProviders()
        seedInitialLastKnownLocation()
        startTicker()
        updateForegroundNotification()
    }

    @Synchronized
    fun pauseRecording() {
        val current = _state.value
        if (!current.isRecording || current.isPaused) return

        val now = elapsedRealtimeMs()
        accumulatedActiveMs += (now - segmentStartElapsedMs).coerceAtLeast(0L)
        durationTickerJob?.cancel()
        durationTickerJob = null

        val flushed = gpsFilter.notifyPauseBoundary()
        if (flushed.isNotEmpty()) {
            appendAcceptedPoints(flushed)
        }

        _state.value = _state.value.copy(
            isPaused = true,
            durationMs = accumulatedActiveMs,
            pointCount = recordedPoints.size,
            totalDistanceMeters = GeoMath.totalDistanceMeters(recordedPoints),
            lastPoint = recordedPoints.lastOrNull(),
            points = recordedPoints.toList()
        )
        updateForegroundNotification()
    }

    @Synchronized
    fun resumeRecording() {
        val current = _state.value
        if (!current.isRecording || !current.isPaused) return

        segmentStartElapsedMs = elapsedRealtimeMs()
        _state.value = current.copy(isPaused = false)
        startTicker()
        updateForegroundNotification()
    }

    @Synchronized
    fun stopAndCollect(): List<RoutePoint> {
        val current = _state.value
        if (!current.isRecording) return emptyList()

        if (!current.isPaused) {
            accumulatedActiveMs += (elapsedRealtimeMs() - segmentStartElapsedMs).coerceAtLeast(0L)
        }
        val flushed = gpsFilter.flushStationaryAnchor()
        if (flushed.isNotEmpty()) {
            appendAcceptedPoints(flushed)
        }

        val collected = finalizeBearingsAndIndices(recordedPoints)
        teardownRecordingSession()
        return collected
    }

    @Synchronized
    fun discard() {
        if (!_state.value.isRecording && recordedPoints.isEmpty()) return
        teardownRecordingSession()
    }

    @Synchronized
    internal fun handleIncomingLocation(location: Location) {
        val current = _state.value
        if (!current.isRecording || current.isPaused) return

        val activeDurationMs = currentActiveDurationMs()
        val rawPoint = RoutePoint(
            seqIndex = recordedPoints.size,
            lat = location.latitude,
            lon = location.longitude,
            altitude = if (location.hasAltitude()) location.altitude else 0.0,
            accuracy = if (location.hasAccuracy()) location.accuracy else 10.0f,
            speedMps = if (location.hasSpeed()) location.speed else 0.0f,
            bearingDeg = if (location.hasBearing()) location.bearing else 0.0f,
            timestampOffsetMs = activeDurationMs
        )

        val accepted = gpsFilter.process(rawPoint)
        if (accepted.isEmpty()) return

        appendAcceptedPoints(accepted)
        val totalDist = GeoMath.totalDistanceMeters(recordedPoints)
        _state.value = _state.value.copy(
            pointCount = recordedPoints.size,
            totalDistanceMeters = totalDist,
            durationMs = activeDurationMs,
            lastPoint = recordedPoints.lastOrNull(),
            points = recordedPoints.toList()
        )
        updateForegroundNotification()
    }

    private fun appendAcceptedPoints(points: List<RoutePoint>) {
        for (p in points) {
            val prev = recordedPoints.lastOrNull()
            val computedBearing = if (prev != null && (prev.lat != p.lat || prev.lon != p.lon)) {
                GeoMath.bearingDegrees(prev.lat, prev.lon, p.lat, p.lon)
            } else {
                p.bearingDeg
            }
            recordedPoints.add(
                p.copy(
                    seqIndex = recordedPoints.size,
                    bearingDeg = computedBearing
                )
            )
        }
    }

    private fun finalizeBearingsAndIndices(source: List<RoutePoint>): List<RoutePoint> {
        if (source.isEmpty()) return emptyList()
        return source.mapIndexed { index, point ->
            val bearing = when {
                index < source.lastIndex -> {
                    val next = source[index + 1]
                    if (point.lat != next.lat || point.lon != next.lon) {
                        GeoMath.bearingDegrees(point.lat, point.lon, next.lat, next.lon)
                    } else {
                        point.bearingDeg
                    }
                }
                index > 0 -> {
                    val prev = source[index - 1]
                    if (prev.lat != point.lat || prev.lon != point.lon) {
                        GeoMath.bearingDegrees(prev.lat, prev.lon, point.lat, point.lon)
                    } else {
                        point.bearingDeg
                    }
                }
                else -> point.bearingDeg
            }
            point.copy(seqIndex = index, bearingDeg = bearing)
        }
    }

    private fun teardownRecordingSession() {
        durationTickerJob?.cancel()
        durationTickerJob = null
        unregisterLocationProviders()
        gpsFilter.reset()
        recordedPoints.clear()
        accumulatedActiveMs = 0L
        _state.value = RecordingState()
        LocationForegroundService.stop(context)
    }

    @SuppressLint("MissingPermission")
    private fun registerLocationProviders() {
        val manager = locationManager ?: return
        if (registeredListeners) return

        val providers = try {
            manager.allProviders
        } catch (_: Throwable) {
            emptyList()
        }

        val looper = Looper.getMainLooper()
        var anyRegistered = false
        if (providers.contains(LocationManager.GPS_PROVIDER)) {
            try {
                manager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    MIN_UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    gpsListener,
                    looper
                )
                anyRegistered = true
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            } catch (_: Throwable) {
            }
        }
        if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
            try {
                manager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    MIN_UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    networkListener,
                    looper
                )
                anyRegistered = true
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            } catch (_: Throwable) {
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            providers.contains(LocationManager.FUSED_PROVIDER)
        ) {
            try {
                manager.requestLocationUpdates(
                    LocationManager.FUSED_PROVIDER,
                    MIN_UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_METERS,
                    fusedListener,
                    looper
                )
                anyRegistered = true
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            } catch (_: Throwable) {
            }
        }
        registeredListeners = anyRegistered
    }

    @SuppressLint("MissingPermission")
    private fun seedInitialLastKnownLocation() {
        val manager = locationManager ?: return
        val nowMs = System.currentTimeMillis()
        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val all = try {
                    manager.allProviders
                } catch (_: Throwable) {
                    emptyList()
                }
                if (all.contains(LocationManager.FUSED_PROVIDER)) {
                    add(LocationManager.FUSED_PROVIDER)
                }
            }
        }

        var best: Location? = null
        for (provider in providers) {
            val loc = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Throwable) {
                null
            } ?: continue

            if (!loc.latitude.isFinite() || !loc.longitude.isFinite()) continue
            if (loc.latitude == 0.0 && loc.longitude == 0.0) continue
            if (loc.time <= 0L || (nowMs - loc.time) > INITIAL_SEED_MAX_AGE_MS) continue

            val currentBest = best
            if (currentBest == null) {
                best = loc
            } else {
                val locAcc = if (loc.hasAccuracy()) loc.accuracy else Float.MAX_VALUE
                val bestAcc = if (currentBest.hasAccuracy()) currentBest.accuracy else Float.MAX_VALUE
                if (loc.time > currentBest.time + 5_000L ||
                    (kotlin.math.abs(loc.time - currentBest.time) <= 5_000L && locAcc < bestAcc)
                ) {
                    best = loc
                }
            }
        }

        if (best != null) {
            handleIncomingLocation(best)
        }
    }

    private fun unregisterLocationProviders() {
        val manager = locationManager ?: return
        if (!registeredListeners) return
        try {
            manager.removeUpdates(gpsListener)
        } catch (_: Throwable) {
        }
        try {
            manager.removeUpdates(networkListener)
        } catch (_: Throwable) {
        }
        try {
            manager.removeUpdates(fusedListener)
        } catch (_: Throwable) {
        }
        registeredListeners = false
    }

    private fun startTicker() {
        durationTickerJob?.cancel()
        durationTickerJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                synchronized(this@RouteRecorderManager) {
                    val s = _state.value
                    if (s.isRecording && !s.isPaused) {
                        _state.value = s.copy(durationMs = currentActiveDurationMs())
                    }
                }
            }
        }
    }

    private fun currentActiveDurationMs(): Long {
        val current = _state.value
        if (!current.isRecording) return 0L
        return if (current.isPaused) {
            accumulatedActiveMs
        } else {
            accumulatedActiveMs + (elapsedRealtimeMs() - segmentStartElapsedMs).coerceAtLeast(0L)
        }
    }

    private fun updateForegroundNotification() {
        val current = _state.value
        if (!current.isRecording) return
        val statusText = if (current.isPaused) "已暂停" else "录制中"
        val subtitle = String.format(
            Locale.US,
            "%s · %d 点 · %.0f m",
            statusText,
            current.pointCount,
            current.totalDistanceMeters
        )
        LocationForegroundService.startOrUpdate(
            context = context,
            mode = LocationForegroundService.Mode.RECORDING,
            title = "CopyRoute 正在录制: ${current.routeName}",
            subtitle = subtitle,
            isPaused = current.isPaused
        )
    }

    private fun defaultRouteName(): String {
        val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        return "路线 ${fmt.format(Date())}"
    }

    companion object {
        private const val MIN_UPDATE_INTERVAL_MS = 1_000L
        private const val MIN_UPDATE_DISTANCE_METERS = 0f
        private const val GPS_PRIORITY_WINDOW_MS = 5_000L
        private const val INITIAL_SEED_MAX_AGE_MS = 30_000L
    }
}
