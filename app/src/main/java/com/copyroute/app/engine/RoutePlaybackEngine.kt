package com.copyroute.app.engine

import android.content.Context
import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.AntiDetectProfile
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackSnapshot
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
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
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Virtual GPS & sensor route playback engine.
 *
 * Supports:
 * - [SpeedMode.MULTIPLIER] and [SpeedMode.CONSTANT_MPS]
 * - All 5 [LoopMode]s (`ONCE`, `REPEAT_N`, `INFINITE`, `PING_PONG_N`, `PING_PONG_INFINITE`)
 * - Smooth interpolation via [GeoMath]
 * - Correlated micro-jitter bounded by `gpsJitterMeters`, synthetic accuracy fluctuation,
 *   and [SensorSynthesizer] integration
 * - **Strict Hold Rule**: once any route or static pin is loaded, [virtualLocation] NEVER
 *   reverts to `null` during `loadRoute`, `pause`, `stop`, or `COMPLETED`, ensuring the built-in
 *   browser never leaks real device GPS.
 */
class RoutePlaybackEngine(
    private val context: Context? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val sensorSynthesizer: SensorSynthesizer = SensorSynthesizer(),
    private val timeSourceMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private val _virtualLocation = MutableStateFlow<VirtualLocationState?>(null)
    val virtualLocation: StateFlow<VirtualLocationState?> = _virtualLocation.asStateFlow()

    private var config: PlaybackConfig = PlaybackConfig()
    private var loadedRoute: RouteDetail? = null
    private var canonicalPoints: List<RoutePoint> = emptyList()
    private var cumulativeDistances: DoubleArray = DoubleArray(0)
    private var totalDistanceMeters: Double = 0.0

    private var staticPinWgs84: Pair<Double, Double>? = null
    private var distanceAlongRoute: Double = 0.0
    private var currentSegmentIndex: Int = 0
    private var currentLoop: Int = 1
    private var isReversed: Boolean = false
    private var elapsedTimeMs: Long = 0L

    private var engineClockSec: Double = 0.0
    private var cumulativeSteps: Long = 0L
    private var fractionalStepAccumulator: Double = 0.0
    private var playbackJob: Job? = null

    private val serviceListener = LocationForegroundService.ActionListener { mode, action ->
        if (mode != LocationForegroundService.Mode.PLAYBACK) return@ActionListener
        when (action) {
            LocationForegroundService.UserAction.PAUSE_OR_RESUME -> {
                when (_snapshot.value.status) {
                    PlaybackStatus.PLAYING -> pause()
                    PlaybackStatus.PAUSED,
                    PlaybackStatus.IDLE,
                    PlaybackStatus.COMPLETED -> play()
                }
            }
            LocationForegroundService.UserAction.STOP -> {
                stop()
            }
        }
    }

    init {
        if (context != null) {
            LocationForegroundService.addActionListener(serviceListener)
        }
    }

    @Synchronized
    fun loadRoute(route: RouteDetail) {
        cancelPlaybackJob()
        if (route.points.isEmpty()) {
            return
        }
        val normalized = normalizeRouteToWgs84(route)
        loadedRoute = route
        canonicalPoints = normalized
        cumulativeDistances = buildCumulativeDistances(normalized)
        totalDistanceMeters = cumulativeDistances.lastOrNull() ?: 0.0

        distanceAlongRoute = 0.0
        currentSegmentIndex = 0
        currentLoop = 1
        isReversed = false
        elapsedTimeMs = 0L

        val startPoint = normalized.first()
        _snapshot.value = PlaybackSnapshot(
            status = PlaybackStatus.IDLE,
            routeId = route.summary.id,
            routeName = route.summary.name,
            currentSegmentIndex = 0,
            totalPoints = normalized.size,
            currentLoop = 1,
            targetLoops = computeTargetLoops(config),
            progressFraction = 0.0f,
            elapsedDistanceMeters = 0.0,
            totalDistanceMeters = totalDistanceMeters,
            elapsedTimeMs = 0L,
            currentSpeedMps = 0.0f,
            isReversed = false
        )
        _virtualLocation.value = buildVirtualLocation(
            basePoint = startPoint,
            isMoving = false,
            source = VirtualSource.ROUTE_START_HOLD,
            speedMps = 0.0f,
            dtSec = 0.0
        )
        stopForegroundServiceIfNeeded()
    }

    @Synchronized
    fun setRouteStartHold(route: RouteDetail) {
        loadRoute(route)
    }

    @Synchronized
    fun setStaticPin(lat: Double, lon: Double) {
        setStaticPin(lat, lon, CoordinateSystem.WGS84)
    }

    @Synchronized
    fun setStaticPin(
        lat: Double,
        lon: Double,
        coordSystem: CoordinateSystem = CoordinateSystem.WGS84
    ) {
        cancelPlaybackJob()
        val (wgsLat, wgsLon) = CoordTransform.convert(lat, lon, coordSystem, CoordinateSystem.WGS84)
        staticPinWgs84 = wgsLat to wgsLon
        loadedRoute = null
        canonicalPoints = emptyList()
        cumulativeDistances = DoubleArray(0)
        totalDistanceMeters = 0.0
        distanceAlongRoute = 0.0
        currentSegmentIndex = 0
        currentLoop = 1
        isReversed = false
        elapsedTimeMs = 0L

        _snapshot.value = PlaybackSnapshot(status = PlaybackStatus.IDLE)
        val pinPoint = RoutePoint(
            lat = wgsLat,
            lon = wgsLon,
            speedMps = 0.0f,
            bearingDeg = 0.0f
        )
        _virtualLocation.value = buildVirtualLocation(
            basePoint = pinPoint,
            isMoving = false,
            source = VirtualSource.STATIC_PIN,
            speedMps = 0.0f,
            dtSec = 0.0
        )
        stopForegroundServiceIfNeeded()
    }

    @Synchronized
    fun updateConfig(config: PlaybackConfig) {
        this.config = config
        val current = _snapshot.value
        if (loadedRoute != null) {
            _snapshot.value = current.copy(targetLoops = computeTargetLoops(config))
        }
    }

    @Synchronized
    fun currentConfig(): PlaybackConfig = config

    @Synchronized
    fun play() {
        val points = canonicalPoints
        if (points.isEmpty()) return

        val currentStatus = _snapshot.value.status
        if (currentStatus == PlaybackStatus.COMPLETED) {
            distanceAlongRoute = 0.0
            currentSegmentIndex = 0
            currentLoop = 1
            isReversed = false
            elapsedTimeMs = 0L
        }

        if (points.size == 1 || totalDistanceMeters <= 0.0) {
            val single = points.first()
            _snapshot.value = _snapshot.value.copy(
                status = PlaybackStatus.COMPLETED,
                progressFraction = 1.0f,
                currentSpeedMps = 0.0f,
                targetLoops = computeTargetLoops(config)
            )
            _virtualLocation.value = buildVirtualLocation(
                basePoint = single,
                isMoving = false,
                source = VirtualSource.PAUSED_HOLD,
                speedMps = 0.0f,
                dtSec = 0.0
            )
            stopForegroundServiceIfNeeded()
            return
        }

        if (currentStatus == PlaybackStatus.PLAYING && playbackJob?.isActive == true) {
            return
        }

        val sample = sampleAtCurrentPosition(dtSec = 0.0, applySpeedJitter = false)
        _snapshot.value = _snapshot.value.copy(
            status = PlaybackStatus.PLAYING,
            currentSegmentIndex = currentSegmentIndex,
            currentLoop = currentLoop,
            targetLoops = computeTargetLoops(config),
            progressFraction = computeProgressFraction(),
            elapsedDistanceMeters = distanceAlongRoute,
            totalDistanceMeters = totalDistanceMeters,
            elapsedTimeMs = elapsedTimeMs,
            currentSpeedMps = sample.speedMps,
            isReversed = isReversed
        )
        _virtualLocation.value = buildVirtualLocation(
            basePoint = sample,
            isMoving = true,
            source = VirtualSource.PLAYBACK,
            speedMps = sample.speedMps,
            dtSec = 0.0
        )

        startPlaybackLoop()
        updateForegroundNotification()
    }

    @Synchronized
    fun pause() {
        cancelPlaybackJob()
        if (canonicalPoints.isEmpty()) {
            // Keep static pin hold if active
            val pin = staticPinWgs84 ?: return
            _virtualLocation.value = buildVirtualLocation(
                basePoint = RoutePoint(lat = pin.first, lon = pin.second),
                isMoving = false,
                source = VirtualSource.STATIC_PIN,
                speedMps = 0.0f,
                dtSec = 0.0
            )
            return
        }

        val currentPoint = sampleAtCurrentPosition(dtSec = 0.0, applySpeedJitter = false)
        _snapshot.value = _snapshot.value.copy(
            status = PlaybackStatus.PAUSED,
            currentSpeedMps = 0.0f
        )
        _virtualLocation.value = buildVirtualLocation(
            basePoint = currentPoint,
            isMoving = false,
            source = VirtualSource.PAUSED_HOLD,
            speedMps = 0.0f,
            dtSec = 0.0
        )
        updateForegroundNotification()
    }

    @Synchronized
    fun stop() {
        cancelPlaybackJob()
        if (canonicalPoints.isNotEmpty()) {
            distanceAlongRoute = 0.0
            currentSegmentIndex = 0
            currentLoop = 1
            isReversed = false
            elapsedTimeMs = 0L

            val startPoint = canonicalPoints.first()
            _snapshot.value = _snapshot.value.copy(
                status = PlaybackStatus.IDLE,
                currentSegmentIndex = 0,
                currentLoop = 1,
                targetLoops = computeTargetLoops(config),
                progressFraction = 0.0f,
                elapsedDistanceMeters = 0.0,
                totalDistanceMeters = totalDistanceMeters,
                elapsedTimeMs = 0L,
                currentSpeedMps = 0.0f,
                isReversed = false
            )
            _virtualLocation.value = buildVirtualLocation(
                basePoint = startPoint,
                isMoving = false,
                source = VirtualSource.ROUTE_START_HOLD,
                speedMps = 0.0f,
                dtSec = 0.0
            )
        } else {
            val pin = staticPinWgs84
            if (pin != null) {
                _snapshot.value = PlaybackSnapshot(status = PlaybackStatus.IDLE)
                _virtualLocation.value = buildVirtualLocation(
                    basePoint = RoutePoint(lat = pin.first, lon = pin.second),
                    isMoving = false,
                    source = VirtualSource.STATIC_PIN,
                    speedMps = 0.0f,
                    dtSec = 0.0
                )
            }
        }
        stopForegroundServiceIfNeeded()
    }

    @Synchronized
    fun seekTo(fraction: Float) {
        val points = canonicalPoints
        if (points.isEmpty()) return

        val clamped = fraction.coerceIn(0.0f, 1.0f)
        distanceAlongRoute = totalDistanceMeters * clamped.toDouble()
        val (segIdx, _) = locateSegment(distanceAlongRoute, isReversed)
        currentSegmentIndex = segIdx

        val currentStatus = _snapshot.value.status
        val isActivelyPlaying = currentStatus == PlaybackStatus.PLAYING
        val nextStatus = if (currentStatus == PlaybackStatus.COMPLETED && clamped < 1.0f) {
            PlaybackStatus.PAUSED
        } else {
            currentStatus
        }

        val sample = sampleAtCurrentPosition(dtSec = 0.0, applySpeedJitter = false)
        val reportedSpeed = if (isActivelyPlaying) sample.speedMps else 0.0f
        val holdSource = when {
            isActivelyPlaying -> VirtualSource.PLAYBACK
            nextStatus == PlaybackStatus.IDLE && clamped == 0.0f -> VirtualSource.ROUTE_START_HOLD
            else -> VirtualSource.PAUSED_HOLD
        }

        _snapshot.value = _snapshot.value.copy(
            status = nextStatus,
            currentSegmentIndex = currentSegmentIndex,
            progressFraction = clamped,
            elapsedDistanceMeters = distanceAlongRoute,
            currentSpeedMps = reportedSpeed
        )
        _virtualLocation.value = buildVirtualLocation(
            basePoint = sample,
            isMoving = isActivelyPlaying,
            source = holdSource,
            speedMps = reportedSpeed,
            dtSec = 0.0
        )
        if (isActivelyPlaying) {
            updateForegroundNotification()
        }
    }

    /**
     * Advances playback simulation by [dtMs] milliseconds.
     * Used by the internal playback coroutine loop and directly by deterministic unit tests.
     */
    @Synchronized
    internal fun tick(dtMs: Long) {
        if (_snapshot.value.status != PlaybackStatus.PLAYING) return
        val points = canonicalPoints
        if (points.size < 2 || totalDistanceMeters <= 0.0) return

        val dtSec = (dtMs.coerceAtLeast(1L)) / 1000.0
        engineClockSec += dtSec
        elapsedTimeMs += dtMs.coerceAtLeast(1L)

        var remainingDt = dtSec
        var completed = false
        var lastEffectiveSpeed = 0.0f
        val targetLoops = computeTargetLoops(config)

        var guard = 0
        while (remainingDt > 1e-6 && !completed && guard++ < MAX_TICK_ITERATIONS) {
            val (segIdx, _) = locateSegment(distanceAlongRoute, isReversed)
            currentSegmentIndex = segIdx

            val baseSpeed = segmentBaseSpeedMps(segIdx)
            val speedWithJitter = applySpeedMicroVariation(baseSpeed)
            lastEffectiveSpeed = speedWithJitter.toFloat()

            val stepDist = speedWithJitter * remainingDt
            if (!isReversed) {
                val distToEnd = (totalDistanceMeters - distanceAlongRoute).coerceAtLeast(0.0)
                if (stepDist < distToEnd) {
                    distanceAlongRoute += stepDist
                    remainingDt = 0.0
                } else {
                    val usedTime = if (speedWithJitter > 0.0) distToEnd / speedWithJitter else remainingDt
                    remainingDt = (remainingDt - usedTime).coerceAtLeast(0.0)
                    distanceAlongRoute = totalDistanceMeters

                    when (config.loopMode) {
                        LoopMode.ONCE -> {
                            completed = true
                        }
                        LoopMode.REPEAT_N -> {
                            if (currentLoop < targetLoops) {
                                currentLoop++
                                distanceAlongRoute = 0.0
                            } else {
                                completed = true
                            }
                        }
                        LoopMode.INFINITE -> {
                            currentLoop++
                            distanceAlongRoute = 0.0
                        }
                        LoopMode.PING_PONG_N,
                        LoopMode.PING_PONG_INFINITE -> {
                            isReversed = true
                        }
                    }
                }
            } else {
                val distToStart = distanceAlongRoute.coerceAtLeast(0.0)
                if (stepDist < distToStart) {
                    distanceAlongRoute -= stepDist
                    remainingDt = 0.0
                } else {
                    val usedTime = if (speedWithJitter > 0.0) distToStart / speedWithJitter else remainingDt
                    remainingDt = (remainingDt - usedTime).coerceAtLeast(0.0)
                    distanceAlongRoute = 0.0

                    when (config.loopMode) {
                        LoopMode.PING_PONG_N -> {
                            if (currentLoop < targetLoops) {
                                currentLoop++
                                isReversed = false
                            } else {
                                completed = true
                            }
                        }
                        LoopMode.PING_PONG_INFINITE -> {
                            currentLoop++
                            isReversed = false
                        }
                        else -> {
                            isReversed = false
                        }
                    }
                }
            }
        }

        val (finalSegIdx, localFrac) = locateSegment(distanceAlongRoute, isReversed)
        currentSegmentIndex = finalSegIdx
        val interpolated = interpolateAt(finalSegIdx, localFrac, isReversed, lastEffectiveSpeed)

        if (completed) {
            cancelPlaybackJob()
            _snapshot.value = _snapshot.value.copy(
                status = PlaybackStatus.COMPLETED,
                currentSegmentIndex = finalSegIdx,
                currentLoop = currentLoop,
                targetLoops = targetLoops,
                progressFraction = computeProgressFraction(),
                elapsedDistanceMeters = distanceAlongRoute,
                elapsedTimeMs = elapsedTimeMs,
                currentSpeedMps = 0.0f,
                isReversed = isReversed
            )
            // Strict Hold Rule: hold final position with isMoving = false, NEVER null
            _virtualLocation.value = buildVirtualLocation(
                basePoint = interpolated,
                isMoving = false,
                source = VirtualSource.PAUSED_HOLD,
                speedMps = 0.0f,
                dtSec = dtSec
            )
            stopForegroundServiceIfNeeded()
        } else {
            _snapshot.value = _snapshot.value.copy(
                status = PlaybackStatus.PLAYING,
                currentSegmentIndex = finalSegIdx,
                currentLoop = currentLoop,
                targetLoops = targetLoops,
                progressFraction = computeProgressFraction(),
                elapsedDistanceMeters = distanceAlongRoute,
                elapsedTimeMs = elapsedTimeMs,
                currentSpeedMps = lastEffectiveSpeed,
                isReversed = isReversed
            )
            _virtualLocation.value = buildVirtualLocation(
                basePoint = interpolated,
                isMoving = true,
                source = VirtualSource.PLAYBACK,
                speedMps = lastEffectiveSpeed,
                dtSec = dtSec
            )
            updateForegroundNotification()
        }
    }

    private fun startPlaybackLoop() {
        cancelPlaybackJob()
        playbackJob = scope.launch {
            while (isActive) {
                val intervalMs = config.updateIntervalMs.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)
                delay(intervalMs)
                tick(intervalMs)
                if (_snapshot.value.status != PlaybackStatus.PLAYING) {
                    break
                }
            }
        }
    }

    private fun cancelPlaybackJob() {
        playbackJob?.cancel()
        playbackJob = null
    }

    private fun sampleAtCurrentPosition(dtSec: Double, applySpeedJitter: Boolean): RoutePoint {
        val (segIdx, localFrac) = locateSegment(distanceAlongRoute, isReversed)
        val baseSpeed = segmentBaseSpeedMps(segIdx)
        val speed = if (applySpeedJitter) applySpeedMicroVariation(baseSpeed) else baseSpeed
        return interpolateAt(segIdx, localFrac, isReversed, speed.toFloat())
    }

    private fun interpolateAt(
        segIdx: Int,
        localFrac: Double,
        reversed: Boolean,
        effectiveSpeedMps: Float
    ): RoutePoint {
        val points = canonicalPoints
        if (points.size == 1) return points.first().copy(speedMps = effectiveSpeedMps)
        val safeIdx = segIdx.coerceIn(0, points.lastIndex - 1)
        val p1 = points[safeIdx]
        val p2 = points[safeIdx + 1]
        val raw = if (!reversed) {
            GeoMath.interpolate(p1, p2, localFrac)
        } else {
            GeoMath.interpolate(p2, p1, 1.0 - localFrac)
        }
        return raw.copy(speedMps = effectiveSpeedMps)
    }

    private fun locateSegment(distance: Double, reversed: Boolean): Pair<Int, Double> {
        val points = canonicalPoints
        if (points.size < 2 || totalDistanceMeters <= 0.0) return 0 to 0.0
        val d = distance.coerceIn(0.0, totalDistanceMeters)

        if (!reversed) {
            for (i in 0 until points.lastIndex) {
                val segStart = cumulativeDistances[i]
                val segEnd = cumulativeDistances[i + 1]
                val segLen = segEnd - segStart
                if (segLen <= 0.0) continue
                if (d < segEnd || i == points.lastIndex - 1) {
                    val frac = ((d - segStart) / segLen).coerceIn(0.0, 1.0)
                    return i to frac
                }
            }
            return (points.lastIndex - 1) to 1.0
        } else {
            for (i in points.lastIndex - 1 downTo 0) {
                val segStart = cumulativeDistances[i]
                val segEnd = cumulativeDistances[i + 1]
                val segLen = segEnd - segStart
                if (segLen <= 0.0) continue
                if (d > segStart || i == 0) {
                    val frac = ((d - segStart) / segLen).coerceIn(0.0, 1.0)
                    return i to frac
                }
            }
            return 0 to 0.0
        }
    }

    private fun segmentBaseSpeedMps(segIdx: Int): Double {
        val points = canonicalPoints
        if (points.size < 2) return 0.0
        return when (config.speedMode) {
            SpeedMode.CONSTANT_MPS -> config.constantSpeedMps.toDouble().coerceAtLeast(MIN_SPEED_MPS)
            SpeedMode.MULTIPLIER -> {
                val i = segIdx.coerceIn(0, points.lastIndex - 1)
                val p1 = points[i]
                val p2 = points[i + 1]
                val segDist = (cumulativeDistances[i + 1] - cumulativeDistances[i]).coerceAtLeast(0.0)
                val dtMs = p2.timestampOffsetMs - p1.timestampOffsetMs
                val base = if (dtMs > 0L && segDist > 0.0) {
                    segDist / (dtMs / 1000.0)
                } else {
                    ((p1.speedMps + p2.speedMps) * 0.5).coerceAtLeast(DEFAULT_FALLBACK_SPEED_MPS)
                }
                (base * config.speedMultiplier.toDouble()).coerceAtLeast(MIN_SPEED_MPS)
            }
        }
    }

    private fun applySpeedMicroVariation(baseSpeedMps: Double): Double {
        val antiDetect = config.antiDetect
        if (!antiDetect.speedMicroVariationEnabled) return baseSpeedMps
        val ratio = antiDetect.speedVariationRatio.coerceIn(0.0f, 0.5f).toDouble()
        val factor = 1.0 + ratio * sin(engineClockSec * 0.73)
        return (baseSpeedMps * factor).coerceAtLeast(MIN_SPEED_MPS)
    }

    private fun buildVirtualLocation(
        basePoint: RoutePoint,
        isMoving: Boolean,
        source: VirtualSource,
        speedMps: Float,
        dtSec: Double
    ): VirtualLocationState {
        val antiDetect = config.antiDetect
        val t = engineClockSec

        val jitterRadius = when {
            isMoving && antiDetect.gpsJitterEnabled -> antiDetect.gpsJitterMeters.toDouble().coerceAtLeast(0.0)
            !isMoving && antiDetect.driftWhenPausedEnabled -> antiDetect.driftRadiusMeters.toDouble().coerceAtLeast(0.0)
            else -> 0.0
        }

        val (jitteredLat, jitteredLon) = if (jitterRadius > 0.0) {
            val rawNorth = jitterRadius * (0.55 * sin(t * 1.13) + 0.35 * cos(t * 2.37))
            val rawEast = jitterRadius * (0.55 * cos(t * 0.89) + 0.35 * sin(t * 2.11))
            val mag = hypot(rawNorth, rawEast)
            val scale = if (mag > jitterRadius && mag > 0.0) jitterRadius / mag else 1.0
            GeoMath.offsetMeters(
                basePoint.lat,
                basePoint.lon,
                northMeters = rawNorth * scale,
                eastMeters = rawEast * scale
            )
        } else {
            basePoint.lat to basePoint.lon
        }

        val altitude = if (antiDetect.altitudeVariationEnabled && antiDetect.altitudeJitterMeters > 0f) {
            val altDelta = antiDetect.altitudeJitterMeters * (0.6 * sin(t * 0.41) + 0.4 * cos(t * 0.97))
            basePoint.altitude + altDelta
        } else {
            basePoint.altitude
        }

        val accuracy = computeSyntheticAccuracy(antiDetect, basePoint.accuracy, t)

        val nowMs = timeSourceMs()
        val rawSensor = sensorSynthesizer.synthesize(
            speedMps = speedMps,
            bearingDeg = basePoint.bearingDeg,
            isMoving = isMoving,
            elapsedSec = t,
            cadenceHz = antiDetect.stepCadenceHz,
            antiDetect = antiDetect,
            timestampMs = nowMs
        )

        val regime = SensorSynthesizer.classifyRegime(speedMps, isMoving)
        val stepDelta = if (antiDetect.sensorSimulationEnabled &&
            dtSec > 0.0 &&
            (regime == SensorSynthesizer.MotionRegime.WALKING ||
                regime == SensorSynthesizer.MotionRegime.RUNNING)
        ) {
            val cadenceScale = if (regime == SensorSynthesizer.MotionRegime.RUNNING) 1.45 else 1.0
            val effCadence = antiDetect.stepCadenceHz.coerceIn(0.8f, 3.5f) * cadenceScale
            fractionalStepAccumulator += effCadence * dtSec
            val delta = floor(fractionalStepAccumulator).toInt().coerceAtLeast(0)
            fractionalStepAccumulator -= delta
            cumulativeSteps += delta
            delta
        } else {
            0
        }

        val sensorFrame = rawSensor.copy(
            stepCountDelta = stepDelta,
            totalSteps = cumulativeSteps,
            timestampMs = nowMs
        )

        val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(jitteredLat, jitteredLon)
        val (bdLat, bdLon) = CoordTransform.wgs84ToBd09(jitteredLat, jitteredLon)

        return VirtualLocationState(
            active = true,
            source = source,
            wgs84Lat = jitteredLat,
            wgs84Lon = jitteredLon,
            gcj02Lat = gcjLat,
            gcj02Lon = gcjLon,
            bd09Lat = bdLat,
            bd09Lon = bdLon,
            altitude = altitude,
            accuracy = accuracy,
            speedMps = speedMps,
            bearingDeg = basePoint.bearingDeg,
            timestampMs = nowMs,
            sensorFrame = sensorFrame
        )
    }

    private fun computeSyntheticAccuracy(
        antiDetect: AntiDetectProfile,
        fallbackAccuracy: Float,
        t: Double
    ): Float {
        if (!antiDetect.accuracyRandomizationEnabled) {
            return fallbackAccuracy.coerceIn(1.0f, 50.0f)
        }
        val minA = antiDetect.minAccuracyMeters.coerceAtLeast(1.0f)
        val maxA = antiDetect.maxAccuracyMeters.coerceAtLeast(minA)
        val (lo, hi) = if (minA <= 5.0f && maxA >= 11.0f) {
            5.0f to 11.0f
        } else {
            minA to maxA
        }
        val wave = (0.5 + 0.5 * (0.65 * sin(t * 0.53) + 0.35 * cos(t * 1.17))).coerceIn(0.0, 1.0)
        return (lo + (hi - lo) * wave.toFloat()).coerceIn(lo, hi)
    }

    private fun computeProgressFraction(): Float {
        if (totalDistanceMeters <= 0.0) return 0.0f
        return (distanceAlongRoute / totalDistanceMeters).toFloat().coerceIn(0.0f, 1.0f)
    }

    private fun computeTargetLoops(cfg: PlaybackConfig): Int = when (cfg.loopMode) {
        LoopMode.ONCE -> 1
        LoopMode.REPEAT_N,
        LoopMode.PING_PONG_N -> cfg.repeatCount.coerceAtLeast(1)
        LoopMode.INFINITE,
        LoopMode.PING_PONG_INFINITE -> 0
    }

    private fun normalizeRouteToWgs84(route: RouteDetail): List<RoutePoint> {
        val system = route.summary.coordSystem
        if (system == CoordinateSystem.WGS84) return route.points
        return route.points.map { pt ->
            val (wLat, wLon) = CoordTransform.convert(pt.lat, pt.lon, system, CoordinateSystem.WGS84)
            pt.copy(lat = wLat, lon = wLon)
        }
    }

    private fun buildCumulativeDistances(points: List<RoutePoint>): DoubleArray {
        val dists = DoubleArray(points.size)
        if (points.isEmpty()) return dists
        dists[0] = 0.0
        for (i in 1 until points.size) {
            val prev = points[i - 1]
            val curr = points[i]
            dists[i] = dists[i - 1] + GeoMath.haversineMeters(prev.lat, prev.lon, curr.lat, curr.lon)
        }
        return dists
    }

    private fun updateForegroundNotification() {
        val ctx = context ?: return
        val snap = _snapshot.value
        val isPaused = snap.status == PlaybackStatus.PAUSED
        val statusLabel = if (isPaused) "已暂停" else "模拟中"
        val pct = (snap.progressFraction * 100f).toInt()
        val subtitle = String.format(
            java.util.Locale.US,
            "%s · %d%% · %.1f m/s",
            statusLabel,
            pct,
            snap.currentSpeedMps
        )
        LocationForegroundService.startOrUpdate(
            context = ctx,
            mode = LocationForegroundService.Mode.PLAYBACK,
            title = "CopyRoute: ${snap.routeName.ifBlank { "虚拟路线" }}",
            subtitle = subtitle,
            isPaused = isPaused
        )
    }

    private fun stopForegroundServiceIfNeeded() {
        val ctx = context ?: return
        LocationForegroundService.stop(ctx)
    }

    companion object {
        private const val MIN_INTERVAL_MS = 50L
        private const val MAX_INTERVAL_MS = 5_000L
        private const val MIN_SPEED_MPS = 0.05
        private const val DEFAULT_FALLBACK_SPEED_MPS = 1.5
        private const val MAX_TICK_ITERATIONS = 1_000
    }
}
