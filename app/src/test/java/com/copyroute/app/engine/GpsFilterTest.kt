package com.copyroute.app.engine

import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsFilterTest {

    private val baseLat = 39.908722
    private val baseLon = 116.397499

    private fun pointAtOffset(
        northMeters: Double,
        eastMeters: Double,
        tMs: Long,
        accuracy: Float = 6.0f
    ): RoutePoint {
        val (lat, lon) = GeoMath.offsetMeters(baseLat, baseLon, northMeters, eastMeters)
        return RoutePoint(
            lat = lat,
            lon = lon,
            accuracy = accuracy,
            timestampOffsetMs = tMs
        )
    }

    @Test
    fun rejectsLowAccuracyPoints_andAllowsConfigurableThreshold() {
        val defaultFilter = GpsFilter()
        // Initial fix allows up to initialFixMaxAccuracyMeters (100m) for indoor lock
        assertTrue(defaultFilter.process(pointAtOffset(0.0, 0.0, 0L, accuracy = 100.1f)).isEmpty())
        assertEquals(1, defaultFilter.process(pointAtOffset(0.0, 0.0, 1000L, accuracy = 85.0f)).size)
        // Subsequent fixes use strict maxAccuracyMeters (50m)
        assertTrue(defaultFilter.process(pointAtOffset(5.0, 0.0, 2000L, accuracy = 50.1f)).isEmpty())
        assertEquals(1, defaultFilter.process(pointAtOffset(5.0, 0.0, 3000L, accuracy = 50.0f)).size)

        val strictFilter = GpsFilter(maxAccuracyMeters = 15.0f, initialFixMaxAccuracyMeters = 15.0f)
        assertTrue(strictFilter.process(pointAtOffset(0.0, 0.0, 0L, accuracy = 18.0f)).isEmpty())
        assertEquals(1, strictFilter.process(pointAtOffset(0.0, 0.0, 1000L, accuracy = 12.0f)).size)
    }

    @Test
    fun rejectsSinglePointSpeedSpike_andRecoversOnNormalFix() {
        val filter = GpsFilter()
        val p0 = pointAtOffset(0.0, 0.0, 0L)
        assertEquals(1, filter.process(p0).size)

        // 500m in 1s = 500 m/s (> 65 m/s): held as unconfirmed spike
        val spike = pointAtOffset(500.0, 0.0, 1000L)
        assertTrue(filter.process(spike).isEmpty())

        // Next fix is back near the walking trajectory (4m north at t=2s)
        val normal = pointAtOffset(4.0, 0.0, 2000L)
        val accepted = filter.process(normal)
        assertEquals(1, accepted.size)
        assertEquals(normal.lat, accepted[0].lat, 1e-7)
    }

    @Test
    fun acceptsJumpWhenConsecutiveConfirmationIsConsistent() {
        val filter = GpsFilter()
        val p0 = pointAtOffset(0.0, 0.0, 0L)
        assertEquals(1, filter.process(p0).size)

        // Sudden 200m jump in 1s (e.g., tunnel exit), > 65 m/s -> held pending confirmation
        val jump1 = pointAtOffset(200.0, 0.0, 1000L)
        assertTrue(filter.process(jump1).isEmpty())

        // Follow-up point 1s later is 5m further north (5 m/s relative to jump1) -> confirms!
        val jump2 = pointAtOffset(205.0, 0.0, 2000L)
        val accepted = filter.process(jump2)
        assertEquals(2, accepted.size)
        assertEquals(jump1.lat, accepted[0].lat, 1e-7)
        assertEquals(jump2.lat, accepted[1].lat, 1e-7)
    }

    @Test
    fun deduplicatesStationarySpam_andPreservesPauseTimestampsCleanly() {
        val filter = GpsFilter(minDistanceMeters = 1.0, pausePreserveThresholdMs = 3000L)
        val collected = mutableListOf<RoutePoint>()

        collected += filter.process(pointAtOffset(0.0, 0.0, 0L))
        assertEquals(1, collected.size)

        // 5 seconds of sub-1m jitter spam
        for (sec in 1..5) {
            val res = filter.process(pointAtOffset(0.2 * (sec % 2), 0.1, sec * 1000L))
            assertTrue("Expected sub-1m point at ${sec}s to be deduplicated", res.isEmpty())
        }

        // Now user moves 10m north at t=6s -> emits the pause-end timestamp (5000ms) + moving point (6000ms)
        val moving = pointAtOffset(10.0, 0.0, 6000L)
        val emitted = filter.process(moving)
        assertEquals(2, emitted.size)
        assertEquals(5000L, emitted[0].timestampOffsetMs)
        assertEquals(0f, emitted[0].speedMps, 1e-5f)
        assertEquals(6000L, emitted[1].timestampOffsetMs)
    }

    @Test
    fun notifyPauseBoundaryFlushesDwellAndAllowsPostPauseRelocation() {
        val filter = GpsFilter()
        filter.process(pointAtOffset(0.0, 0.0, 0L))
        assertTrue(filter.process(pointAtOffset(0.3, 0.0, 2000L)).isEmpty())

        val flushed = filter.notifyPauseBoundary()
        assertEquals(1, flushed.size)
        assertEquals(2000L, flushed[0].timestampOffsetMs)

        // Resuming 300m away 1s later is allowed because pause boundary was marked
        val resumed = pointAtOffset(300.0, 0.0, 3000L)
        val accepted = filter.process(resumed)
        assertEquals(1, accepted.size)
        assertEquals(resumed.lat, accepted[0].lat, 1e-7)
    }
}
