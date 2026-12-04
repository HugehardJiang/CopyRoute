package com.copyroute.app.engine

import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class PassthroughPhase {
    INACTIVE,
    TRANSITING_TO_REAL,
    REAL_LIVE,
    RETURNING_TO_SIM
}

/**
 * Coordinates bidirectional speed-matched pursuit between simulated playback
 * and the device's real-time native location without tearing down the route/pin
 * state held by [RoutePlaybackEngine].
 */
class RealLocationPassthroughManager(
    private val deviceLocator: DeviceLocationLocator,
    private val playbackEngine: RoutePlaybackEngine,
    private val scope: CoroutineScope,
    private val realtimeLocationFlowProvider: () -> Flow<DeviceLocationResult> = {
        deviceLocator.observeRealtimeLocation(minIntervalMs = 500L)
    },
    private val smoothTransitEnabled: Boolean = true,
    private val transitTickMsOverride: Long? = null,
    private val sensorSynthesizer: SensorSynthesizer = SensorSynthesizer(),
    private val timeSourceMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class PursuitTarget(
        val lat: Double,
        val lon: Double,
        val alt: Double
    )

    private val _phase = MutableStateFlow(PassthroughPhase.INACTIVE)
    val phase: StateFlow<PassthroughPhase> = _phase.asStateFlow()

    private val _isUsingRealLocation = MutableStateFlow(false)
    val isUsingRealLocation: StateFlow<Boolean> = _isUsingRealLocation.asStateFlow()

    private val _isTransitioningToReal = MutableStateFlow(false)
    val isTransitioningToReal: StateFlow<Boolean> = _isTransitioningToReal.asStateFlow()

    private val _isReturningToSim = MutableStateFlow(false)
    val isReturningToSim: StateFlow<Boolean> = _isReturningToSim.asStateFlow()

    private val _willResumeOnArrival = MutableStateFlow(false)
    val willResumeOnArrival: StateFlow<Boolean> = _willResumeOnArrival.asStateFlow()

    private val _transitionProgress = MutableStateFlow(0f)
    val transitionProgress: StateFlow<Float> = _transitionProgress.asStateFlow()

    private val _remainingDistanceMeters = MutableStateFlow(0.0)
    val remainingDistanceMeters: StateFlow<Double> = _remainingDistanceMeters.asStateFlow()

    private val _realLocationState = MutableStateFlow<VirtualLocationState?>(null)
    val realLocationState: StateFlow<VirtualLocationState?> = _realLocationState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var collectionJob: Job? = null
    private var transitJob: Job? = null

    @Volatile
    private var latestTarget: DeviceLocationResult? = null

    fun enable(): Boolean {
        if (!deviceLocator.hasLocationPermission()) {
            _statusMessage.value = MSG_PERMISSION_MISSING
            return false
        }
        if (!deviceLocator.hasEnabledProvider()) {
            _statusMessage.value = MSG_PROVIDER_DISABLED
            return false
        }

        val startLocation = if (_phase.value == PassthroughPhase.RETURNING_TO_SIM) {
            _realLocationState.value?.takeIf { it.active }
        } else {
            playbackEngine.virtualLocation.value?.takeIf { it.active }
        }

        if (playbackEngine.snapshot.value.status == PlaybackStatus.PLAYING) {
            playbackEngine.pause()
        }

        transitJob?.cancel()
        transitJob = null
        collectionJob?.cancel()
        collectionJob = null

        val cached = deviceLocator.getBestLastKnownLocation(maxAgeMs = SEED_CACHED_MAX_AGE_MS)
        latestTarget = cached

        if (smoothTransitEnabled && startLocation != null) {
            val initialDist = cached?.let {
                GeoMath.haversineMeters(
                    startLocation.wgs84Lat,
                    startLocation.wgs84Lon,
                    it.wgs84Lat,
                    it.wgs84Lon
                )
            }
            if (cached != null && initialDist != null && initialDist < ARRIVAL_THRESHOLD_METERS) {
                _realLocationState.value = toVirtualLocationState(cached)
                enterRealLiveState(MSG_ENABLED)
                startRealtimeCollection()
            } else {
                _realLocationState.value = startLocation.copy(
                    source = VirtualSource.PLAYBACK,
                    timestampMs = timeSourceMs()
                )
                _transitionProgress.value = 0f
                _remainingDistanceMeters.value = initialDist ?: 0.0
                _willResumeOnArrival.value = false
                _isReturningToSim.value = false
                _isTransitioningToReal.value = true
                _isUsingRealLocation.value = true
                _phase.value = PassthroughPhase.TRANSITING_TO_REAL
                _statusMessage.value = MSG_TRANSITIONING
                startRealtimeCollection()
                startTransitToReal(startLocation)
            }
        } else {
            if (cached != null) {
                _realLocationState.value = toVirtualLocationState(cached)
            }
            enterRealLiveState(MSG_ENABLED)
            startRealtimeCollection()
        }

        return true
    }

    fun returnToSimulated(autoPlayOnArrival: Boolean = false) {
        when (_phase.value) {
            PassthroughPhase.INACTIVE -> {
                if (autoPlayOnArrival) {
                    playbackEngine.play()
                }
                return
            }
            PassthroughPhase.RETURNING_TO_SIM -> {
                _willResumeOnArrival.value = _willResumeOnArrival.value || autoPlayOnArrival
                return
            }
            PassthroughPhase.TRANSITING_TO_REAL,
            PassthroughPhase.REAL_LIVE -> Unit
        }

        val startPos = _realLocationState.value?.takeIf { it.active }
            ?: latestTarget?.let { toVirtualLocationState(it) }
        val simTarget = playbackEngine.virtualLocation.value?.takeIf { it.active }

        transitJob?.cancel()
        transitJob = null
        collectionJob?.cancel()
        collectionJob = null
        latestTarget = null

        val initialDist = if (startPos != null && simTarget != null) {
            GeoMath.haversineMeters(
                startPos.wgs84Lat,
                startPos.wgs84Lon,
                simTarget.wgs84Lat,
                simTarget.wgs84Lon
            )
        } else {
            0.0
        }

        if (!smoothTransitEnabled ||
            startPos == null ||
            simTarget == null ||
            initialDist < ARRIVAL_THRESHOLD_METERS
        ) {
            disable()
            if (autoPlayOnArrival) {
                playbackEngine.play()
            }
            return
        }

        _realLocationState.value = startPos.copy(
            source = VirtualSource.PLAYBACK,
            timestampMs = timeSourceMs()
        )
        _transitionProgress.value = 0f
        _remainingDistanceMeters.value = initialDist
        _willResumeOnArrival.value = autoPlayOnArrival
        _isTransitioningToReal.value = false
        _isUsingRealLocation.value = false
        _isReturningToSim.value = true
        _phase.value = PassthroughPhase.RETURNING_TO_SIM
        _statusMessage.value = if (autoPlayOnArrival) MSG_RETURNING_RESUME else MSG_RETURNING

        startReturnToSim(startPos, initialDist)
    }

    fun setResumeOnArrival(resume: Boolean) {
        if (_phase.value == PassthroughPhase.RETURNING_TO_SIM) {
            _willResumeOnArrival.value = resume
        }
    }

    fun disable() {
        transitJob?.cancel()
        transitJob = null
        collectionJob?.cancel()
        collectionJob = null
        latestTarget = null
        resetToInactive()
    }

    fun toggle(): Boolean {
        return when (_phase.value) {
            PassthroughPhase.INACTIVE,
            PassthroughPhase.RETURNING_TO_SIM -> enable()
            PassthroughPhase.TRANSITING_TO_REAL,
            PassthroughPhase.REAL_LIVE -> {
                returnToSimulated(autoPlayOnArrival = false)
                false
            }
        }
    }

    fun consumeStatusMessage() {
        _statusMessage.value = null
    }

    private fun enterRealLiveState(statusMsg: String?) {
        _remainingDistanceMeters.value = 0.0
        _transitionProgress.value = 1f
        _willResumeOnArrival.value = false
        _isReturningToSim.value = false
        _isTransitioningToReal.value = false
        _isUsingRealLocation.value = true
        _phase.value = PassthroughPhase.REAL_LIVE
        if (statusMsg != null) {
            _statusMessage.value = statusMsg
        }
    }

    private fun resetToInactive() {
        _phase.value = PassthroughPhase.INACTIVE
        _isUsingRealLocation.value = false
        _isTransitioningToReal.value = false
        _isReturningToSim.value = false
        _willResumeOnArrival.value = false
        _transitionProgress.value = 0f
        _remainingDistanceMeters.value = 0.0
        _realLocationState.value = null
    }

    private fun startRealtimeCollection() {
        collectionJob = scope.launch {
            realtimeLocationFlowProvider().collect { result ->
                latestTarget = result
                if (_phase.value == PassthroughPhase.REAL_LIVE) {
                    _realLocationState.value = toVirtualLocationState(result)
                }
            }
        }
    }

    private fun startTransitToReal(startLocation: VirtualLocationState) {
        transitJob = scope.launch {
            if (latestTarget == null) {
                val waitStartMs = timeSourceMs()
                var waitedMs = 0L
                while (latestTarget == null &&
                    isActive &&
                    _phase.value == PassthroughPhase.TRANSITING_TO_REAL
                ) {
                    if (waitedMs >= TARGET_WAIT_TIMEOUT_MS ||
                        timeSourceMs() - waitStartMs >= TARGET_WAIT_TIMEOUT_MS
                    ) {
                        break
                    }
                    val waitTickMs = resolveTickMs(playbackEngine.currentConfig())
                    delay(waitTickMs)
                    waitedMs += waitTickMs
                }
            }

            if (!isActive || _phase.value != PassthroughPhase.TRANSITING_TO_REAL) {
                return@launch
            }

            val initialTarget = latestTarget
            if (initialTarget == null) {
                enterRealLiveState(MSG_ENABLED)
                return@launch
            }

            val initialDist = GeoMath.haversineMeters(
                startLocation.wgs84Lat,
                startLocation.wgs84Lon,
                initialTarget.wgs84Lat,
                initialTarget.wgs84Lon
            )
            if (initialDist <= ARRIVAL_THRESHOLD_METERS) {
                _realLocationState.value = toVirtualLocationState(initialTarget)
                enterRealLiveState(MSG_ENABLED)
                return@launch
            }

            _remainingDistanceMeters.value = initialDist

            runPursuitLoop(
                expectedPhase = PassthroughPhase.TRANSITING_TO_REAL,
                startLocation = startLocation,
                initialDist = initialDist,
                targetProvider = {
                    val target = latestTarget ?: initialTarget
                    PursuitTarget(target.wgs84Lat, target.wgs84Lon, target.altitude)
                },
                onArrival = {
                    val finalTarget = latestTarget ?: initialTarget
                    _realLocationState.value = toVirtualLocationState(finalTarget)
                    enterRealLiveState(MSG_ENABLED)
                }
            )
        }
    }

    private fun startReturnToSim(startPos: VirtualLocationState, initialDist: Double) {
        transitJob = scope.launch {
            val completed = runPursuitLoop(
                expectedPhase = PassthroughPhase.RETURNING_TO_SIM,
                startLocation = startPos,
                initialDist = initialDist,
                targetProvider = {
                    playbackEngine.virtualLocation.value
                        ?.takeIf { it.active }
                        ?.let { PursuitTarget(it.wgs84Lat, it.wgs84Lon, it.altitude) }
                },
                onArrival = {
                    val shouldPlay = _willResumeOnArrival.value
                    resetToInactive()
                    if (shouldPlay) {
                        playbackEngine.play()
                    }
                }
            )
            if (!completed && isActive && _phase.value == PassthroughPhase.RETURNING_TO_SIM) {
                val shouldPlay = _willResumeOnArrival.value
                resetToInactive()
                if (shouldPlay) {
                    playbackEngine.play()
                }
            }
        }
    }

    private suspend fun runPursuitLoop(
        expectedPhase: PassthroughPhase,
        startLocation: VirtualLocationState,
        initialDist: Double,
        targetProvider: () -> PursuitTarget?,
        onArrival: () -> Unit
    ): Boolean {
        var curLat = startLocation.wgs84Lat
        var curLon = startLocation.wgs84Lon
        var curAlt = startLocation.altitude
        var lastBearing = startLocation.bearingDeg
        var clockSec = 0.0
        var prevTimeMs = timeSourceMs()
        val fallbackBaseSpeedMps = startLocation.speedMps.takeIf { it > 0.3f }?.toDouble() ?: 1.8

        while (coroutineContext.isActive && _phase.value == expectedPhase) {
            val cfg = playbackEngine.currentConfig()
            val tickMs = resolveTickMs(cfg)
            delay(tickMs)

            if (!coroutineContext.isActive || _phase.value != expectedPhase) {
                return false
            }

            val target = targetProvider() ?: return false
            val remDist = GeoMath.haversineMeters(curLat, curLon, target.lat, target.lon)
            val bearing = if (remDist > 0.05) {
                GeoMath.bearingDegrees(curLat, curLon, target.lat, target.lon)
            } else {
                lastBearing
            }

            val baseSpeed = when (cfg.speedMode) {
                SpeedMode.CONSTANT_MPS -> cfg.constantSpeedMps.toDouble().coerceAtLeast(MIN_PURSUIT_SPEED_MPS)
                SpeedMode.MULTIPLIER ->
                    (fallbackBaseSpeedMps * cfg.speedMultiplier.toDouble()).coerceAtLeast(MIN_PURSUIT_SPEED_MPS)
            }
            val effectiveSpeed = if (cfg.antiDetect.speedMicroVariationEnabled) {
                val ratio = cfg.antiDetect.speedVariationRatio.coerceIn(0.0f, 0.5f).toDouble()
                (baseSpeed * (1.0 + ratio * sin(clockSec * 0.73))).coerceAtLeast(MIN_PURSUIT_SPEED_MPS)
            } else {
                baseSpeed
            }

            val now = timeSourceMs()
            val dtMs = (now - prevTimeMs).let { if (it > 0L) it else tickMs }
            val dtSec = dtMs / 1000.0
            clockSec += dtSec
            prevTimeMs = now

            val stepMeters = effectiveSpeed * dtSec
            if (remDist <= maxOf(stepMeters, ARRIVAL_THRESHOLD_METERS)) {
                _remainingDistanceMeters.value = 0.0
                _transitionProgress.value = 1f
                onArrival()
                return true
            }

            val rad = Math.toRadians(bearing.toDouble())
            val (nextLat, nextLon) = GeoMath.offsetMeters(
                curLat,
                curLon,
                northMeters = stepMeters * cos(rad),
                eastMeters = stepMeters * sin(rad)
            )
            val nextAlt = curAlt + (target.alt - curAlt) * (stepMeters / remDist).coerceIn(0.0, 1.0)

            val antiDetect = cfg.antiDetect
            val jitterRadius = if (antiDetect.gpsJitterEnabled) {
                antiDetect.gpsJitterMeters.toDouble().coerceAtLeast(0.0)
            } else {
                0.0
            }
            val (jitteredLat, jitteredLon) = if (jitterRadius > 0.0) {
                val rawNorth = jitterRadius * (0.55 * sin(clockSec * 1.13) + 0.35 * cos(clockSec * 2.37))
                val rawEast = jitterRadius * (0.55 * cos(clockSec * 0.89) + 0.35 * sin(clockSec * 2.11))
                val mag = hypot(rawNorth, rawEast)
                val scale = if (mag > jitterRadius && mag > 0.0) jitterRadius / mag else 1.0
                GeoMath.offsetMeters(
                    nextLat,
                    nextLon,
                    northMeters = rawNorth * scale,
                    eastMeters = rawEast * scale
                )
            } else {
                nextLat to nextLon
            }

            val altitude = if (antiDetect.altitudeVariationEnabled && antiDetect.altitudeJitterMeters > 0f) {
                val altDelta = antiDetect.altitudeJitterMeters * (0.6 * sin(clockSec * 0.41) + 0.4 * cos(clockSec * 0.97))
                nextAlt + altDelta
            } else {
                nextAlt
            }

            val accuracy = if (!antiDetect.accuracyRandomizationEnabled) {
                DEFAULT_TRANSIT_ACCURACY_METERS
            } else {
                val minA = antiDetect.minAccuracyMeters.coerceAtLeast(1.0f)
                val maxA = antiDetect.maxAccuracyMeters.coerceAtLeast(minA)
                val (lo, hi) = if (minA <= 5.0f && maxA >= 11.0f) {
                    5.0f to 11.0f
                } else {
                    minA to maxA
                }
                val wave = (0.5 + 0.5 * (0.65 * sin(clockSec * 0.53) + 0.35 * cos(clockSec * 1.17))).coerceIn(0.0, 1.0)
                (lo + (hi - lo) * wave.toFloat()).coerceIn(lo, hi)
            }

            val sensorFrame = sensorSynthesizer.synthesize(
                speedMps = effectiveSpeed.toFloat(),
                bearingDeg = bearing,
                isMoving = true,
                elapsedSec = clockSec,
                cadenceHz = antiDetect.stepCadenceHz,
                antiDetect = antiDetect,
                timestampMs = now
            )

            val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(jitteredLat, jitteredLon)
            val (bdLat, bdLon) = CoordTransform.wgs84ToBd09(jitteredLat, jitteredLon)

            _realLocationState.value = VirtualLocationState(
                active = true,
                source = VirtualSource.PLAYBACK,
                wgs84Lat = jitteredLat,
                wgs84Lon = jitteredLon,
                gcj02Lat = gcjLat,
                gcj02Lon = gcjLon,
                bd09Lat = bdLat,
                bd09Lon = bdLon,
                altitude = altitude,
                accuracy = accuracy,
                speedMps = effectiveSpeed.toFloat(),
                bearingDeg = bearing,
                timestampMs = now,
                sensorFrame = sensorFrame
            )

            curLat = nextLat
            curLon = nextLon
            curAlt = nextAlt
            lastBearing = bearing

            val newRem = GeoMath.haversineMeters(nextLat, nextLon, target.lat, target.lon)
            _remainingDistanceMeters.value = newRem
            _transitionProgress.value = (1.0 - newRem / maxOf(initialDist, newRem, 1.0))
                .toFloat()
                .coerceIn(0f, 0.99f)
        }

        return false
    }

    private fun resolveTickMs(cfg: com.copyroute.app.model.PlaybackConfig): Long =
        (transitTickMsOverride ?: cfg.updateIntervalMs).coerceIn(MIN_TICK_MS, MAX_TICK_MS)

    private fun toVirtualLocationState(result: DeviceLocationResult): VirtualLocationState {
        val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(result.wgs84Lat, result.wgs84Lon)
        val (bdLat, bdLon) = CoordTransform.wgs84ToBd09(result.wgs84Lat, result.wgs84Lon)
        return VirtualLocationState(
            active = true,
            source = VirtualSource.STATIC_PIN,
            wgs84Lat = result.wgs84Lat,
            wgs84Lon = result.wgs84Lon,
            gcj02Lat = gcjLat,
            gcj02Lon = gcjLon,
            bd09Lat = bdLat,
            bd09Lon = bdLon,
            altitude = result.altitude,
            accuracy = result.accuracyMeters,
            speedMps = result.speedMps,
            bearingDeg = result.bearingDeg,
            timestampMs = result.timestampMs
        )
    }

    companion object {
        private const val SEED_CACHED_MAX_AGE_MS = 120_000L
        private const val TARGET_WAIT_TIMEOUT_MS = 8_000L
        private const val ARRIVAL_THRESHOLD_METERS = 3.0
        private const val MIN_PURSUIT_SPEED_MPS = 0.5
        private const val MIN_TICK_MS = 50L
        private const val MAX_TICK_MS = 2_000L
        private const val DEFAULT_TRANSIT_ACCURACY_METERS = 6.0f
        private const val MSG_PERMISSION_MISSING = "请先授予位置权限以使用真实位置"
        private const val MSG_PROVIDER_DISABLED = "系统定位服务未开启，请先打开设备定位开关"
        private const val MSG_ENABLED = "已暂停模拟并切换为实时真实位置"
        private const val MSG_TRANSITIONING = "正按设定速度平滑移向真实位置"
        private const val MSG_RETURNING = "正按设定速度返回模拟位置"
        private const val MSG_RETURNING_RESUME = "正按设定速度返回模拟路线，到达后自动继续"
    }
}
