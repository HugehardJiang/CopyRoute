package com.copyroute.app.engine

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
import com.copyroute.app.model.VirtualSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RoutePlaybackEngineTest {

    private fun createTestRoute(
        meters: Double = 100.0,
        durationMs: Long = 50_000L,
        coordSystem: CoordinateSystem = CoordinateSystem.WGS84
    ): RouteDetail {
        val startLat = 39.908722
        val startLon = 116.397499
        val (midLat, midLon) = GeoMath.offsetMeters(startLat, startLon, northMeters = meters * 0.5, eastMeters = 0.0)
        val (endLat, endLon) = GeoMath.offsetMeters(startLat, startLon, northMeters = meters, eastMeters = 0.0)
        val points = listOf(
            RoutePoint(seqIndex = 0, lat = startLat, lon = startLon, altitude = 40.0, speedMps = 2.0f, timestampOffsetMs = 0L),
            RoutePoint(seqIndex = 1, lat = midLat, lon = midLon, altitude = 42.0, speedMps = 2.0f, timestampOffsetMs = durationMs / 2L),
            RoutePoint(seqIndex = 2, lat = endLat, lon = endLon, altitude = 44.0, speedMps = 2.0f, timestampOffsetMs = durationMs)
        )
        return RouteDetail(
            summary = RouteSummary(
                id = 1L,
                name = "Test Straight Route",
                coordSystem = coordSystem,
                pointCount = points.size,
                totalDistanceMeters = meters,
                durationMs = durationMs
            ),
            points = points
        )
    }

    private fun createEngine(): RoutePlaybackEngine {
        return RoutePlaybackEngine(
            context = null,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            timeSourceMs = { 1_700_000_000_000L }
        )
    }

    @Test
    fun strictHoldRuleNeverEmitsNullOnLoadPauseStopCompleteOrStaticPin() {
        val engine = createEngine()
        val route = createTestRoute(meters = 100.0, durationMs = 20_000L)

        engine.setStaticPin(31.230416, 121.473701, CoordinateSystem.GCJ02)
        val pinState = engine.virtualLocation.value
        assertNotNull(pinState)
        assertEquals(VirtualSource.STATIC_PIN, pinState!!.source)
        assertEquals(0.0f, pinState.speedMps, 1e-5f)
        assertEquals(31.230416, pinState.gcj02Lat, 1e-4)

        engine.loadRoute(route)
        val startHold = engine.virtualLocation.value
        assertNotNull(startHold)
        assertEquals(VirtualSource.ROUTE_START_HOLD, startHold!!.source)
        assertEquals(0.0f, startHold.speedMps, 1e-5f)

        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 10.0f,
                loopMode = LoopMode.ONCE,
                antiDetect = AntiDetectProfile(speedMicroVariationEnabled = false)
            )
        )
        engine.play()
        engine.tick(3_000L)
        assertEquals(VirtualSource.PLAYBACK, engine.virtualLocation.value!!.source)

        engine.pause()
        val pausedState = engine.virtualLocation.value
        assertNotNull(pausedState)
        assertEquals(PlaybackStatus.PAUSED, engine.snapshot.value.status)
        assertEquals(VirtualSource.PAUSED_HOLD, pausedState!!.source)
        assertEquals(0.0f, pausedState.speedMps, 1e-5f)

        engine.play()
        engine.tick(10_000L) // reaches end -> COMPLETED
        assertEquals(PlaybackStatus.COMPLETED, engine.snapshot.value.status)
        val completedState = engine.virtualLocation.value
        assertNotNull(completedState)
        assertEquals(VirtualSource.PAUSED_HOLD, completedState!!.source)
        assertEquals(0.0f, completedState.speedMps, 1e-5f)

        engine.stop()
        val stoppedState = engine.virtualLocation.value
        assertNotNull(stoppedState)
        assertEquals(PlaybackStatus.IDLE, engine.snapshot.value.status)
        assertEquals(VirtualSource.ROUTE_START_HOLD, stoppedState!!.source)
        assertEquals(0.0f, stoppedState.speedMps, 1e-5f)
    }

    @Test
    fun constantSpeedAndMultiplierModesAdvanceAccurately() {
        val engine = createEngine()
        val route = createTestRoute(meters = 100.0, durationMs = 50_000L) // base speed = 2.0 m/s
        val cleanAntiDetect = AntiDetectProfile(
            gpsJitterEnabled = false,
            driftWhenPausedEnabled = false,
            speedMicroVariationEnabled = false,
            altitudeVariationEnabled = false
        )

        // Constant 5.0 m/s: 10s should advance 50m (50%)
        engine.loadRoute(route)
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 5.0f,
                loopMode = LoopMode.ONCE,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(10_000L)
        assertEquals(0.5f, engine.snapshot.value.progressFraction, 0.01f)
        assertEquals(50.0, engine.snapshot.value.elapsedDistanceMeters, 0.5)

        // Multiplier 2.0x on 2.0 m/s route -> 4.0 m/s: 10s should advance 40m (40%)
        engine.stop()
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.MULTIPLIER,
                speedMultiplier = 2.0f,
                loopMode = LoopMode.ONCE,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(10_000L)
        assertEquals(0.4f, engine.snapshot.value.progressFraction, 0.01f)
        assertEquals(4.0f, engine.snapshot.value.currentSpeedMps, 0.05f)
    }

    @Test
    fun repeatNAndInfiniteLoopsBehaveAsExpected() {
        val engine = createEngine()
        val route = createTestRoute(meters = 100.0, durationMs = 10_000L)
        val cleanAntiDetect = AntiDetectProfile(
            gpsJitterEnabled = false,
            driftWhenPausedEnabled = false,
            speedMicroVariationEnabled = false
        )

        engine.loadRoute(route)
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 10.0f, // 10s per loop
                loopMode = LoopMode.REPEAT_N,
                repeatCount = 3,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(15_000L) // loop 2 at 50%
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)
        assertEquals(2, engine.snapshot.value.currentLoop)
        assertEquals(0.5f, engine.snapshot.value.progressFraction, 0.02f)

        engine.tick(16_000L) // total 31s > 30s -> COMPLETED on loop 3
        assertEquals(PlaybackStatus.COMPLETED, engine.snapshot.value.status)
        assertEquals(3, engine.snapshot.value.currentLoop)

        // INFINITE keeps playing past many loops
        engine.stop()
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 10.0f,
                loopMode = LoopMode.INFINITE,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(55_000L) // loop 6 at 50%
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)
        assertEquals(6, engine.snapshot.value.currentLoop)
        assertEquals(0.5f, engine.snapshot.value.progressFraction, 0.02f)
    }

    @Test
    fun pingPongNAndPingPongInfiniteReverseDirectionAndBearing() {
        val engine = createEngine()
        val route = createTestRoute(meters = 100.0, durationMs = 10_000L)
        val cleanAntiDetect = AntiDetectProfile(
            gpsJitterEnabled = false,
            driftWhenPausedEnabled = false,
            speedMicroVariationEnabled = false
        )

        engine.loadRoute(route)
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 10.0f, // 10s per leg, 20s per round-trip
                loopMode = LoopMode.PING_PONG_N,
                repeatCount = 1,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(5_000L) // forward halfway (North ~0 deg)
        assertFalse(engine.snapshot.value.isReversed)
        assertEquals(0.5f, engine.snapshot.value.progressFraction, 0.02f)
        val forwardBearing = engine.virtualLocation.value!!.bearingDeg
        assertTrue(forwardBearing < 5f || forwardBearing > 355f)

        engine.tick(10_000L) // 15s total -> reversed halfway back (South ~180 deg)
        assertTrue(engine.snapshot.value.isReversed)
        assertEquals(0.5f, engine.snapshot.value.progressFraction, 0.02f)
        val reverseBearing = engine.virtualLocation.value!!.bearingDeg
        assertEquals(180f, reverseBearing, 5f)

        engine.tick(6_000L) // 21s total > 20s -> completed back at start
        assertEquals(PlaybackStatus.COMPLETED, engine.snapshot.value.status)
        assertEquals(0.0f, engine.snapshot.value.progressFraction, 0.02f)

        // PING_PONG_INFINITE continues beyond round-trip 1
        engine.stop()
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 10.0f,
                loopMode = LoopMode.PING_PONG_INFINITE,
                antiDetect = cleanAntiDetect
            )
        )
        engine.play()
        engine.tick(25_000L) // loop 2 forward at 50%
        assertEquals(PlaybackStatus.PLAYING, engine.snapshot.value.status)
        assertEquals(2, engine.snapshot.value.currentLoop)
        assertFalse(engine.snapshot.value.isReversed)
    }

    @Test
    fun seekToUpdatesPositionAndPreservesHold() {
        val engine = createEngine()
        val route = createTestRoute(meters = 200.0, durationMs = 20_000L)
        engine.loadRoute(route)
        engine.updateConfig(
            PlaybackConfig(
                antiDetect = AntiDetectProfile(
                    gpsJitterEnabled = false,
                    driftWhenPausedEnabled = false
                )
            )
        )

        engine.seekTo(0.75f)
        assertEquals(0.75f, engine.snapshot.value.progressFraction, 1e-4f)
        assertEquals(150.0, engine.snapshot.value.elapsedDistanceMeters, 0.5)
        val loc = engine.virtualLocation.value!!
        assertEquals(VirtualSource.PAUSED_HOLD, loc.source)
        val distFromStart = GeoMath.haversineMeters(
            route.points.first().lat,
            route.points.first().lon,
            loc.wgs84Lat,
            loc.wgs84Lon
        )
        assertEquals(150.0, distFromStart, 0.5)
    }

    @Test
    fun jitterIsBoundedAndSyntheticAccuracyStaysInExpectedBandWithSensors() {
        val engine = createEngine()
        val route = createTestRoute(meters = 100.0, durationMs = 50_000L)
        val jitterRadius = 2.0f
        engine.loadRoute(route)
        engine.updateConfig(
            PlaybackConfig(
                speedMode = SpeedMode.CONSTANT_MPS,
                constantSpeedMps = 1.6f, // walking
                loopMode = LoopMode.INFINITE,
                antiDetect = AntiDetectProfile(
                    gpsJitterEnabled = true,
                    gpsJitterMeters = jitterRadius,
                    accuracyRandomizationEnabled = true,
                    minAccuracyMeters = 4.0f,
                    maxAccuracyMeters = 14.0f,
                    sensorSimulationEnabled = true,
                    stepCadenceHz = 1.8f
                )
            )
        )
        engine.play()
        repeat(10) {
            engine.tick(500L)
            val loc = engine.virtualLocation.value!!
            assertTrue("Accuracy ${loc.accuracy} should be in [5, 11]", loc.accuracy in 5.0f..11.0f)
            // Lateral east deviation from North-bound line must stay <= jitterRadius
            val eastDeviation = abs(
                GeoMath.haversineMeters(
                    loc.wgs84Lat,
                    route.points.first().lon,
                    loc.wgs84Lat,
                    loc.wgs84Lon
                )
            )
            assertTrue("Jitter deviation $eastDeviation exceeded $jitterRadius", eastDeviation <= jitterRadius + 0.05)
        }
        val finalLoc = engine.virtualLocation.value!!
        assertTrue("Expected step accumulation during walking", finalLoc.sensorFrame.totalSteps > 0L)
    }
}
