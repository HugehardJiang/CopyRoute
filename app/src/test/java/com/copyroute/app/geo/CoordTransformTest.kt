package com.copyroute.app.geo

import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordTransformTest {

    @Test
    fun outOfChina_identifiesDomesticAndForeignCoordinates() {
        // Beijing Tiananmen
        assertFalse(CoordTransform.outOfChina(39.908722, 116.397499))
        // Shanghai Pudong
        assertFalse(CoordTransform.outOfChina(31.230416, 121.473701))
        // Tokyo
        assertTrue(CoordTransform.outOfChina(35.6762, 139.6503))
        // San Francisco
        assertTrue(CoordTransform.outOfChina(37.7749, -122.4194))
        // London
        assertTrue(CoordTransform.outOfChina(51.5074, -0.1278))
    }

    @Test
    fun wgs84AndGcj02_roundTripWithinSubMeterInsideChina() {
        val samples = listOf(
            39.908722 to 116.397499, // Beijing
            31.230416 to 121.473701, // Shanghai
            22.543099 to 114.057868, // Shenzhen
            30.657401 to 104.065861  // Chengdu
        )
        for ((lat, lon) in samples) {
            val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(lat, lon)
            // Inside China, GCJ02 is offset from WGS84 by hundreds of meters
            val shiftMeters = GeoMath.haversineMeters(lat, lon, gcjLat, gcjLon)
            assertTrue("Expected significant shift inside China, was $shiftMeters", shiftMeters > 50.0)

            val (backLat, backLon) = CoordTransform.gcj02ToWgs84(gcjLat, gcjLon)
            val errMeters = GeoMath.haversineMeters(lat, lon, backLat, backLon)
            assertTrue("Expected round-trip error < 0.1m, was $errMeters", errMeters < 0.1)
        }
    }

    @Test
    fun wgs84ToGcj02_isIdentityOutsideChina() {
        val lat = 37.7749
        val lon = -122.4194
        val (gLat, gLon) = CoordTransform.wgs84ToGcj02(lat, lon)
        assertEquals(lat, gLat, 1e-12)
        assertEquals(lon, gLon, 1e-12)

        val (wLat, wLon) = CoordTransform.gcj02ToWgs84(lat, lon)
        assertEquals(lat, wLat, 1e-12)
        assertEquals(lon, wLon, 1e-12)
    }

    @Test
    fun gcj02AndBd09_roundTripWithinSubMeter() {
        val gcjLat = 39.908722
        val gcjLon = 116.397499
        val (bdLat, bdLon) = CoordTransform.gcj02ToBd09(gcjLat, gcjLon)
        val shiftMeters = GeoMath.haversineMeters(gcjLat, gcjLon, bdLat, bdLon)
        assertTrue("Expected BD09 shift > 100m, was $shiftMeters", shiftMeters > 100.0)

        val (backLat, backLon) = CoordTransform.bd09ToGcj02(bdLat, bdLon)
        val errMeters = GeoMath.haversineMeters(gcjLat, gcjLon, backLat, backLon)
        assertTrue("Expected BD09->GCJ02 error < 0.1m, was $errMeters", errMeters < 0.1)
    }

    @Test
    fun wgs84AndBd09_roundTripWithinSubMeter() {
        val wgsLat = 31.230416
        val wgsLon = 121.473701
        val (bdLat, bdLon) = CoordTransform.wgs84ToBd09(wgsLat, wgsLon)
        val (backLat, backLon) = CoordTransform.bd09ToWgs84(bdLat, bdLon)
        val errMeters = GeoMath.haversineMeters(wgsLat, wgsLon, backLat, backLon)
        assertTrue("Expected WGS84->BD09->WGS84 error < 0.1m, was $errMeters", errMeters < 0.1)
    }

    @Test
    fun convert_allCoordinateSystemPairsConsistent() {
        val lat = 39.916345
        val lon = 116.397155
        for (from in CoordinateSystem.entries) {
            for (to in CoordinateSystem.entries) {
                val (midLat, midLon) = CoordTransform.convert(lat, lon, from, to)
                val (backLat, backLon) = CoordTransform.convert(midLat, midLon, to, from)
                val errMeters = GeoMath.haversineMeters(lat, lon, backLat, backLon)
                assertTrue("Convert $from <-> $to error $errMeters m", errMeters < 0.1)
            }
        }
    }

    @Test
    fun geoMath_distanceBearingInterpolateAndOffset() {
        val p1 = RoutePoint(lat = 39.9000, lon = 116.4000, altitude = 40.0, speedMps = 2.0f, timestampOffsetMs = 0L)
        val (p2Lat, p2Lon) = GeoMath.offsetMeters(p1.lat, p1.lon, northMeters = 100.0, eastMeters = 0.0)
        val dist = GeoMath.haversineMeters(p1.lat, p1.lon, p2Lat, p2Lon)
        assertEquals(100.0, dist, 0.2)

        val bearingNorth = GeoMath.bearingDegrees(p1.lat, p1.lon, p2Lat, p2Lon)
        assertEquals(0.0f, bearingNorth, 0.5f)

        val (eastLat, eastLon) = GeoMath.offsetMeters(p1.lat, p1.lon, northMeters = 0.0, eastMeters = 200.0)
        val bearingEast = GeoMath.bearingDegrees(p1.lat, p1.lon, eastLat, eastLon)
        assertEquals(90.0f, bearingEast, 0.5f)

        val p2 = RoutePoint(lat = p2Lat, lon = p2Lon, altitude = 50.0, speedMps = 4.0f, timestampOffsetMs = 1000L)
        val mid = GeoMath.interpolate(p1, p2, 0.5)
        assertEquals(45.0, mid.altitude, 1e-6)
        assertEquals(3.0f, mid.speedMps, 1e-5f)
        assertEquals(500L, mid.timestampOffsetMs)
        assertEquals(50.0, GeoMath.haversineMeters(p1.lat, p1.lon, mid.lat, mid.lon), 0.2)

        val total = GeoMath.totalDistanceMeters(listOf(p1, mid, p2))
        assertEquals(100.0, total, 0.2)
    }
}
