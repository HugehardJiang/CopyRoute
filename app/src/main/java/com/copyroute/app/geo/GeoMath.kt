package com.copyroute.app.geo

import com.copyroute.app.model.RoutePoint
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geodesic distance, bearing, interpolation, and meter-offset utilities.
 */
object GeoMath {

    const val EARTH_RADIUS_METERS = 6_371_000.0

    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val sinHalfLat = sin(dLat * 0.5)
        val sinHalfLon = sin(dLon * 0.5)
        val a = (sinHalfLat * sinHalfLat +
            cos(radLat1) * cos(radLat2) * sinHalfLon * sinHalfLon)
            .coerceIn(0.0, 1.0)
        val c = 2.0 * asin(sqrt(a))
        return EARTH_RADIUS_METERS * c
    }

    fun totalDistanceMeters(points: List<RoutePoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            total += haversineMeters(a.lat, a.lon, b.lat, b.lon)
        }
        return total
    }

    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Float {
        if (lat1 == lat2 && lon1 == lon2) return 0.0f
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)

        val y = sin(dLon) * cos(radLat2)
        val x = cos(radLat1) * sin(radLat2) - sin(radLat1) * cos(radLat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        val normalized = (((deg % 360.0) + 360.0) % 360.0).toFloat()
        return if (normalized >= 360.0f) 0.0f else normalized
    }

    fun interpolate(
        p1: RoutePoint,
        p2: RoutePoint,
        fraction: Double
    ): RoutePoint {
        val t = fraction.coerceIn(0.0, 1.0)
        val tf = t.toFloat()
        val lat = p1.lat + (p2.lat - p1.lat) * t
        val lon = p1.lon + (p2.lon - p1.lon) * t
        val altitude = p1.altitude + (p2.altitude - p1.altitude) * t
        val accuracy = p1.accuracy + (p2.accuracy - p1.accuracy) * tf
        val speedMps = p1.speedMps + (p2.speedMps - p1.speedMps) * tf
        val timestampOffsetMs =
            p1.timestampOffsetMs + ((p2.timestampOffsetMs - p1.timestampOffsetMs) * t).toLong()
        val bearing = if (p1.lat == p2.lat && p1.lon == p2.lon) {
            p1.bearingDeg
        } else {
            bearingDegrees(p1.lat, p1.lon, p2.lat, p2.lon)
        }
        return RoutePoint(
            id = 0L,
            routeId = p1.routeId,
            seqIndex = p1.seqIndex,
            lat = lat,
            lon = lon,
            altitude = altitude,
            accuracy = accuracy,
            speedMps = speedMps,
            bearingDeg = bearing,
            timestampOffsetMs = timestampOffsetMs
        )
    }

    fun offsetMeters(
        lat: Double,
        lon: Double,
        northMeters: Double,
        eastMeters: Double
    ): Pair<Double, Double> {
        val dLatDeg = Math.toDegrees(northMeters / EARTH_RADIUS_METERS)
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(1e-6)
        val dLonDeg = Math.toDegrees(eastMeters / (EARTH_RADIUS_METERS * cosLat))
        val newLat = (lat + dLatDeg).coerceIn(-90.0, 90.0)
        val rawLon = lon + dLonDeg
        val newLon = ((rawLon + 540.0) % 360.0) - 180.0
        return newLat to newLon
    }
}
