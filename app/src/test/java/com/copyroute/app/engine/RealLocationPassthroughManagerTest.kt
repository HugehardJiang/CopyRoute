package com.copyroute.app.engine

import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.AntiDetectProfile
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import com.copyroute.app.model.PlaybackConfig
import com.copyroute.app.model.PlaybackStatus
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.SpeedMode
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealLocationPassthroughManagerTest {

    private class FakeDeviceLocationLocator(
        var permissionGranted: Boolean = true,
        var providerEnabled: Boolean = true,
        var cachedLocation: DeviceLocationResult? = null,
        var realtimeFlow: Flow<DeviceLocationResult> = emptyFlow()
    ) : DeviceLocationLocator() {
        override fun hasLocationPermission(): Boolean = permissionGranted
        override fun hasEnabledProvider(): Boolean = providerEnabled
        override fun getBestLastKnownLocation(maxAgeMs: Long): DeviceLocationResult? = cachedLocation
        override fun observeRealtimeLocation(minIntervalMs: Long): Flow<DeviceLocationResult> = realtimeFlow
    }

    private fun createPlayingEngine(
        constantSpeedMps: Float = 2.0f,
        updateIntervalMs: Long = 500L,
        timeSourceMs: () -> Long = { 1_700_000_000_000L }
    ): RoutePlaybackEngine {
        val engine = RoutePlaybackEngine(
            context = null,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            timeSourceMs = timeSourceMs
        )
        val startLat = 39.908722
        val startLon = 116.397499
        val (endLat, endLon) = GeoMath.offsetMeters(startLat, startLon, northMeters = 100.0, eastMeters = 0.0)
        val route = RouteDetail(
            summary = RouteSummary(
                id = 1L,
                name = "Test Route",
                coordSystem = CoordinateSystem.WGS84,
                pointCount = 2,
                totalDistanceMeters = 100.0,
                durationMs = 20_000L
            ),
            points = listOf(
                RoutePoint(seqIndex = 0, lat = startLat, lon = startLon, speedMps = constantSpeedMps, timestampOffsetMs = 0L),
                RoutePoint(seqIndex = 1, lat = endLat, lon = endLon, speedMps = constantSpeedMps, timestampOffsetMs = 20_000L)
            )
        )
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = constantSpeedMps,
                loopMode = LoopMode.ONCE,
                updateIntervalMs = updateIntervalMs,
                antiDetect = AntiDetectProfile(
                    gpsJitterEnabled = false,
                    altitudeVariationEnabled = false,
                    accuracyRandomizationEnabled = false,
                    speedMicroVariationEnabled = false,
                    driftWhenPausedEnabled = false
                )
            )
        )
        engine.loadRoute(route)
        engine.play()
        return engine
    }

    @Test
    fun enableFailsWhenPermissionMissingOrProviderDisabled() = runTest(UnconfinedTestDispatcher()) {
        val engine = createPlayingEngine()

        val noPermLocator = FakeDeviceLocationLocator(permissionGranted = false, providerEnabled = true)
        val noPermManager = RealLocationPassthroughManager(noPermLocator, engine, backgroundScope)
        assertFalse(noPermManager.enable())
        assertEquals(PassthroughPhase.INACTIVE, noPermManager.phase.value)
        assertFalse(noPermManager.isUsingRealLocation.value)
        assertFalse(noPermManager.isTransitioningToReal.value)
        assertFalse(noPermManager.isReturningToSim.value)
        assertEquals(0f, noPermManager.transitionProgress.value, 1e-6f)
        assertEquals(0.0, noPermManager.remainingDistanceMeters.value, 1e-6)
        assertNull(noPermManager.realLocationState.value)
        assertEquals("请先授予位置权限以使用真实位置", noPermManager.statusMessage.value)
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)

        noPermManager.consumeStatusMessage()
        assertNull(noPermManager.statusMessage.value)

        val noProvLocator = FakeDeviceLocationLocator(permissionGranted = true, providerEnabled = false)
        val noProvManager = RealLocationPassthroughManager(noProvLocator, engine, backgroundScope)
        assertFalse(noProvManager.enable())
        assertEquals(PassthroughPhase.INACTIVE, noProvManager.phase.value)
        assertFalse(noProvManager.isUsingRealLocation.value)
        assertEquals("系统定位服务未开启，请先打开设备定位开关", noProvManager.statusMessage.value)
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)

        engine.stop()
    }

    @Test
    fun immediateModeStreamsConvertedRealLocationsWithoutNullGap() = runTest(UnconfinedTestDispatcher()) {
        val engine = createPlayingEngine()
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)

        val cached = DeviceLocationResult(
            wgs84Lat = 31.230416,
            wgs84Lon = 121.473701,
            accuracyMeters = 12.0f,
            provider = "network",
            timestampMs = 1_700_000_001_000L,
            altitude = 15.0,
            speedMps = 0.5f,
            bearingDeg = 90.0f
        )
        val fakeStream = MutableSharedFlow<DeviceLocationResult>(
            replay = 0,
            extraBufferCapacity = 4,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val locator = FakeDeviceLocationLocator(
            permissionGranted = true,
            providerEnabled = true,
            cachedLocation = cached
        )

        val manager = RealLocationPassthroughManager(
            deviceLocator = locator,
            playbackEngine = engine,
            scope = backgroundScope,
            realtimeLocationFlowProvider = { fakeStream },
            smoothTransitEnabled = false
        )

        val observed = mutableListOf<Pair<Boolean, VirtualLocationState?>>()
        val collectorJob = launch {
            combine(manager.isUsingRealLocation, manager.realLocationState) { useReal, real ->
                Pair(useReal, real)
            }.collect { observed.add(it) }
        }

        assertTrue(manager.enable())
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)
        assertTrue(manager.isUsingRealLocation.value)
        assertFalse(manager.isTransitioningToReal.value)
        assertEquals(PlaybackStatus.PAUSED, engine.snapshot.value.status)
        assertEquals("已暂停模拟并切换为实时真实位置", manager.statusMessage.value)
        assertTrue(observed.isNotEmpty())
        assertTrue(observed.none { (useReal, real) -> useReal && real == null })

        // Seeded immediately from cached location
        val seeded = manager.realLocationState.value
        assertNotNull(seeded)
        assertTrue(seeded!!.active)
        assertEquals(VirtualSource.STATIC_PIN, seeded.source)
        assertEquals(cached.wgs84Lat, seeded.wgs84Lat, 1e-7)
        assertEquals(cached.wgs84Lon, seeded.wgs84Lon, 1e-7)
        val (expectedSeedGcjLat, expectedSeedGcjLon) = CoordTransform.wgs84ToGcj02(cached.wgs84Lat, cached.wgs84Lon)
        val (expectedSeedBdLat, expectedSeedBdLon) = CoordTransform.wgs84ToBd09(cached.wgs84Lat, cached.wgs84Lon)
        assertEquals(expectedSeedGcjLat, seeded.gcj02Lat, 1e-7)
        assertEquals(expectedSeedGcjLon, seeded.gcj02Lon, 1e-7)
        assertEquals(expectedSeedBdLat, seeded.bd09Lat, 1e-7)
        assertEquals(expectedSeedBdLon, seeded.bd09Lon, 1e-7)

        // Live GPS stream update
        val liveFix = DeviceLocationResult(
            wgs84Lat = 39.908722,
            wgs84Lon = 116.397499,
            accuracyMeters = 4.5f,
            provider = "gps",
            timestampMs = 1_700_000_005_000L,
            altitude = 48.2,
            speedMps = 3.2f,
            bearingDeg = 185.0f
        )
        fakeStream.emit(liveFix)

        val liveState = manager.realLocationState.value
        assertNotNull(liveState)
        assertTrue(liveState!!.active)
        assertEquals(VirtualSource.STATIC_PIN, liveState.source)
        assertEquals(liveFix.wgs84Lat, liveState.wgs84Lat, 1e-7)
        assertEquals(liveFix.wgs84Lon, liveState.wgs84Lon, 1e-7)
        val (expectedGcjLat, expectedGcjLon) = CoordTransform.wgs84ToGcj02(liveFix.wgs84Lat, liveFix.wgs84Lon)
        val (expectedBdLat, expectedBdLon) = CoordTransform.wgs84ToBd09(liveFix.wgs84Lat, liveFix.wgs84Lon)
        assertEquals(expectedGcjLat, liveState.gcj02Lat, 1e-7)
        assertEquals(expectedGcjLon, liveState.gcj02Lon, 1e-7)
        assertEquals(expectedBdLat, liveState.bd09Lat, 1e-7)
        assertEquals(expectedBdLon, liveState.bd09Lon, 1e-7)
        assertEquals(48.2, liveState.altitude, 1e-6)
        assertEquals(4.5f, liveState.accuracy, 1e-5f)
        assertEquals(3.2f, liveState.speedMps, 1e-5f)
        assertEquals(185.0f, liveState.bearingDeg, 1e-5f)
        assertEquals(1_700_000_005_000L, liveState.timestampMs)

        // Disable cancels stream and clears state
        manager.disable()
        assertEquals(PassthroughPhase.INACTIVE, manager.phase.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertNull(manager.realLocationState.value)

        // Further upstream emissions must be ignored
        fakeStream.emit(
            liveFix.copy(wgs84Lat = 40.0, wgs84Lon = 117.0, timestampMs = 1_700_000_009_000L)
        )
        assertFalse(manager.isUsingRealLocation.value)
        assertNull(manager.realLocationState.value)

        // Toggle enables and disables cleanly when smoothTransitEnabled = false
        assertTrue(manager.toggle())
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)
        assertTrue(manager.isUsingRealLocation.value)
        assertFalse(manager.toggle())
        assertEquals(PassthroughPhase.INACTIVE, manager.phase.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertNull(manager.realLocationState.value)

        collectorJob.cancel()
        engine.stop()
    }

    @Test
    fun speedMatchedPursuitTracksMovingRealTargetAndSynthesizesSensors() = runTest(UnconfinedTestDispatcher()) {
        val engine = RoutePlaybackEngine(
            context = null,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            timeSourceMs = { testScheduler.currentTime }
        )
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 3.0f,
                updateIntervalMs = 500L,
                antiDetect = AntiDetectProfile(
                    gpsJitterEnabled = false,
                    altitudeVariationEnabled = false,
                    accuracyRandomizationEnabled = false,
                    speedMicroVariationEnabled = false,
                    sensorSimulationEnabled = true,
                    driftWhenPausedEnabled = false
                )
            )
        )
        val simLat = 41.763448
        val simLon = 123.408241
        engine.setStaticPin(simLat, simLon, CoordinateSystem.WGS84)

        val (target0Lat, target0Lon) = GeoMath.offsetMeters(simLat, simLon, northMeters = 30.0, eastMeters = 0.0)
        val cachedReal = DeviceLocationResult(
            wgs84Lat = target0Lat,
            wgs84Lon = target0Lon,
            accuracyMeters = 5.0f,
            provider = "gps",
            timestampMs = 1_000L,
            altitude = 40.0,
            speedMps = 0.2f,
            bearingDeg = 0.0f
        )
        val fakeStream = MutableSharedFlow<DeviceLocationResult>(
            replay = 0,
            extraBufferCapacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val locator = FakeDeviceLocationLocator(
            permissionGranted = true,
            providerEnabled = true,
            cachedLocation = cachedReal
        )
        val manager = RealLocationPassthroughManager(
            deviceLocator = locator,
            playbackEngine = engine,
            scope = backgroundScope,
            realtimeLocationFlowProvider = { fakeStream },
            smoothTransitEnabled = true,
            transitTickMsOverride = 500L,
            timeSourceMs = { testScheduler.currentTime }
        )

        val observed = mutableListOf<Pair<Boolean, VirtualLocationState?>>()
        val collectorJob = launch {
            combine(manager.isUsingRealLocation, manager.realLocationState) { useReal, real ->
                Pair(useReal, real)
            }.collect { observed.add(it) }
        }

        assertTrue(manager.enable())
        assertEquals(PassthroughPhase.TRANSITING_TO_REAL, manager.phase.value)
        assertTrue(manager.isUsingRealLocation.value)
        assertTrue(manager.isTransitioningToReal.value)
        assertFalse(manager.isReturningToSim.value)
        assertEquals(0f, manager.transitionProgress.value, 1e-5f)
        assertEquals(30.0, manager.remainingDistanceMeters.value, 0.5)
        assertTrue(observed.none { (useReal, real) -> useReal && real == null })

        // Advance 2.5s (5 ticks at 3.0 m/s = 7.5m moved north, ~22.5m remaining)
        advanceTimeBy(2_500L)
        runCurrent()
        assertEquals(PassthroughPhase.TRANSITING_TO_REAL, manager.phase.value)
        val midState = manager.realLocationState.value!!
        assertEquals(VirtualSource.PLAYBACK, midState.source)
        assertEquals(3.0f, midState.speedMps, 0.05f)
        assertEquals(7.5, GeoMath.haversineMeters(simLat, simLon, midState.wgs84Lat, midState.wgs84Lon), 0.5)
        assertEquals(22.5, manager.remainingDistanceMeters.value, 0.5)
        assertTrue(midState.sensorFrame.totalSteps > 0L)
        assertTrue(midState.sensorFrame.accelZ != SensorSynthesizer.GRAVITY_MPS2)

        // Move real target +15m farther north mid-pursuit (now ~37.5m away from current position)
        val (target1Lat, target1Lon) = GeoMath.offsetMeters(target0Lat, target0Lon, northMeters = 15.0, eastMeters = 0.0)
        val movedReal = cachedReal.copy(
            wgs84Lat = target1Lat,
            wgs84Lon = target1Lon,
            timestampMs = testScheduler.currentTime
        )
        fakeStream.emit(movedReal)

        // Advance 1 tick (0.5s -> moves 1.5m, remaining ~36.0m)
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(PassthroughPhase.TRANSITING_TO_REAL, manager.phase.value)
        assertEquals(36.0, manager.remainingDistanceMeters.value, 0.6)

        // Advance remaining 12s (12s * 3 m/s = 36m) -> arrives cleanly in REAL_LIVE at moved target
        advanceTimeBy(12_000L)
        runCurrent()
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)
        assertTrue(manager.isUsingRealLocation.value)
        assertFalse(manager.isTransitioningToReal.value)
        assertEquals(1f, manager.transitionProgress.value, 1e-5f)
        assertEquals(0.0, manager.remainingDistanceMeters.value, 1e-6)
        val arrived = manager.realLocationState.value!!
        assertEquals(VirtualSource.STATIC_PIN, arrived.source)
        assertEquals(target1Lat, arrived.wgs84Lat, 1e-6)
        assertEquals(target1Lon, arrived.wgs84Lon, 1e-6)

        collectorJob.cancel()
        manager.disable()
        engine.stop()
    }

    @Test
    fun returnToSimulatedMovesAtSelectedSpeedAndResumesPlaybackOnArrival() = runTest(UnconfinedTestDispatcher()) {
        val engine = createPlayingEngine(
            constantSpeedMps = 3.0f,
            updateIntervalMs = 500L,
            timeSourceMs = { testScheduler.currentTime }
        )
        val simStart = engine.virtualLocation.value!!
        val (realLat, realLon) = GeoMath.offsetMeters(
            simStart.wgs84Lat,
            simStart.wgs84Lon,
            northMeters = 0.0,
            eastMeters = 30.0
        )
        val cachedReal = DeviceLocationResult(
            wgs84Lat = realLat,
            wgs84Lon = realLon,
            accuracyMeters = 5.0f,
            provider = "gps",
            timestampMs = 1_000L
        )
        val locator = FakeDeviceLocationLocator(
            permissionGranted = true,
            providerEnabled = true,
            cachedLocation = cachedReal
        )
        val manager = RealLocationPassthroughManager(
            deviceLocator = locator,
            playbackEngine = engine,
            scope = backgroundScope,
            realtimeLocationFlowProvider = { emptyFlow() },
            smoothTransitEnabled = true,
            transitTickMsOverride = 500L,
            timeSourceMs = { testScheduler.currentTime }
        )

        assertTrue(manager.enable())
        assertEquals(PlaybackStatus.PAUSED, engine.snapshot.value.status)

        // Advance to arrival at real location (30m at 3.0 m/s = 10s)
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)

        // Return to simulated route with autoPlayOnArrival = true
        manager.returnToSimulated(autoPlayOnArrival = true)
        assertEquals(PassthroughPhase.RETURNING_TO_SIM, manager.phase.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertFalse(manager.isTransitioningToReal.value)
        assertTrue(manager.isReturningToSim.value)
        assertTrue(manager.willResumeOnArrival.value)
        assertEquals(30.0, manager.remainingDistanceMeters.value, 0.5)
        assertEquals(PlaybackStatus.PAUSED, engine.snapshot.value.status)
        assertNotNull(manager.realLocationState.value)

        // Advance 5.0s (15m back toward sim at 3.0 m/s)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(PassthroughPhase.RETURNING_TO_SIM, manager.phase.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertTrue(manager.isReturningToSim.value)
        assertEquals(15.0, manager.remainingDistanceMeters.value, 0.5)
        assertEquals(0.5f, manager.transitionProgress.value, 0.05f)
        assertEquals(3.0f, manager.realLocationState.value!!.speedMps, 0.05f)
        assertEquals(PlaybackStatus.PAUSED, engine.snapshot.value.status)

        // Advance remaining 5.0s -> arrives at sim position, transitions to INACTIVE and plays route
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(PassthroughPhase.INACTIVE, manager.phase.value)
        assertFalse(manager.isReturningToSim.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertFalse(manager.willResumeOnArrival.value)
        assertEquals(0.0, manager.remainingDistanceMeters.value, 1e-6)
        assertNull(manager.realLocationState.value)
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)

        engine.stop()
    }

    @Test
    fun midTransitReversalAndDisableHardCancel() = runTest(UnconfinedTestDispatcher()) {
        val engine = RoutePlaybackEngine(
            context = null,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            timeSourceMs = { testScheduler.currentTime }
        )
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 3.0f,
                updateIntervalMs = 500L,
                antiDetect = AntiDetectProfile(
                    gpsJitterEnabled = false,
                    altitudeVariationEnabled = false,
                    accuracyRandomizationEnabled = false,
                    speedMicroVariationEnabled = false,
                    driftWhenPausedEnabled = false
                )
            )
        )
        val simLat = 41.763448
        val simLon = 123.408241
        engine.setStaticPin(simLat, simLon, CoordinateSystem.WGS84)

        val (realLat, realLon) = GeoMath.offsetMeters(simLat, simLon, northMeters = 30.0, eastMeters = 0.0)
        val cachedReal = DeviceLocationResult(
            wgs84Lat = realLat,
            wgs84Lon = realLon,
            accuracyMeters = 5.0f,
            provider = "gps",
            timestampMs = 1_000L
        )
        val fakeStream = MutableSharedFlow<DeviceLocationResult>(
            replay = 0,
            extraBufferCapacity = 4,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
        val locator = FakeDeviceLocationLocator(
            permissionGranted = true,
            providerEnabled = true,
            cachedLocation = cachedReal
        )
        val manager = RealLocationPassthroughManager(
            deviceLocator = locator,
            playbackEngine = engine,
            scope = backgroundScope,
            realtimeLocationFlowProvider = { fakeStream },
            smoothTransitEnabled = true,
            transitTickMsOverride = 500L,
            timeSourceMs = { testScheduler.currentTime }
        )

        // Reach REAL_LIVE first
        assertTrue(manager.enable())
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)

        // Begin returning toward sim and stop halfway (~15m back)
        manager.returnToSimulated(autoPlayOnArrival = false)
        assertEquals(PassthroughPhase.RETURNING_TO_SIM, manager.phase.value)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(PassthroughPhase.RETURNING_TO_SIM, manager.phase.value)
        val midReturnPos = manager.realLocationState.value!!
        assertEquals(15.0, manager.remainingDistanceMeters.value, 0.5)

        // Re-enable mid-return: must reverse smoothly from mid-transit position without jumping back to simPin
        assertTrue(manager.enable())
        assertEquals(PassthroughPhase.TRANSITING_TO_REAL, manager.phase.value)
        assertTrue(manager.isUsingRealLocation.value)
        assertTrue(manager.isTransitioningToReal.value)
        assertFalse(manager.isReturningToSim.value)
        val reversedStart = manager.realLocationState.value!!
        assertEquals(midReturnPos.wgs84Lat, reversedStart.wgs84Lat, 1e-7)
        assertEquals(midReturnPos.wgs84Lon, reversedStart.wgs84Lon, 1e-7)
        assertEquals(15.0, manager.remainingDistanceMeters.value, 0.5)

        // Finish reversed pursuit back to REAL_LIVE (~5s for 15m at 3 m/s)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(PassthroughPhase.REAL_LIVE, manager.phase.value)

        // Now verify disable() hard-cancels RETURNING_TO_SIM (including autoPlayOnArrival) and TRANSITING_TO_REAL
        manager.returnToSimulated(autoPlayOnArrival = true)
        advanceTimeBy(1_500L)
        runCurrent()
        assertEquals(PassthroughPhase.RETURNING_TO_SIM, manager.phase.value)

        manager.disable()
        assertEquals(PassthroughPhase.INACTIVE, manager.phase.value)
        assertFalse(manager.isUsingRealLocation.value)
        assertFalse(manager.isTransitioningToReal.value)
        assertFalse(manager.isReturningToSim.value)
        assertFalse(manager.willResumeOnArrival.value)
        assertEquals(0f, manager.transitionProgress.value, 1e-6f)
        assertEquals(0.0, manager.remainingDistanceMeters.value, 1e-6)
        assertNull(manager.realLocationState.value)

        // Ensure cancelled transit/collection does not resurrect state or auto-play
        advanceTimeBy(10_000L)
        runCurrent()
        fakeStream.emit(cachedReal.copy(wgs84Lat = 41.760000, timestampMs = 30_000L))
        assertEquals(PassthroughPhase.INACTIVE, manager.phase.value)
        assertNull(manager.realLocationState.value)
        assertEquals(PlaybackStatus.IDLE, engine.snapshot.value.status)

        engine.stop()
    }
}
