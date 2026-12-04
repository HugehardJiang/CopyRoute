package com.copyroute.app.geo

import com.copyroute.app.model.CoordinateSystem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-precision coordinate transformations between WGS84, GCJ02 (Mars), and BD09 (Baidu).
 */
object CoordTransform {

    private const val X_PI = PI * 3000.0 / 180.0
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun outOfChina(lat: Double, lon: Double): Boolean {
        return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        if (outOfChina(lat, lon)) return lat to lon
        val (dLat, dLon) = delta(lat, lon)
        return (lat + dLat) to (lon + dLon)
    }

    fun gcj02ToWgs84(lat: Double, lon: Double): Pair<Double, Double> {
        if (outOfChina(lat, lon)) return lat to lon
        var wgsLat = lat
        var wgsLon = lon
        repeat(5) {
            val (gLat, gLon) = wgs84ToGcj02(wgsLat, wgsLon)
            val errLat = lat - gLat
            val errLon = lon - gLon
            wgsLat += errLat
            wgsLon += errLon
            if (abs(errLat) < 1e-11 && abs(errLon) < 1e-11) {
                return wgsLat to wgsLon
            }
        }
        return wgsLat to wgsLon
    }

    fun gcj02ToBd09(lat: Double, lon: Double): Pair<Double, Double> {
        val x = lon
        val y = lat
        val z = sqrt(x * x + y * y) + 0.00002 * sin(y * X_PI)
        val theta = atan2(y, x) + 0.000003 * cos(x * X_PI)
        val bdLon = z * cos(theta) + 0.0065
        val bdLat = z * sin(theta) + 0.006
        return bdLat to bdLon
    }

    fun bd09ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        val x = lon - 0.0065
        val y = lat - 0.006
        val z = sqrt(x * x + y * y) - 0.00002 * sin(y * X_PI)
        val theta = atan2(y, x) - 0.000003 * cos(x * X_PI)
        var gcjLat = z * sin(theta)
        var gcjLon = z * cos(theta)
        // Iterative fixed-point refinement for sub-millimeter inverse precision
        repeat(4) {
            val (bLat, bLon) = gcj02ToBd09(gcjLat, gcjLon)
            val errLat = lat - bLat
            val errLon = lon - bLon
            gcjLat += errLat
            gcjLon += errLon
            if (abs(errLat) < 1e-11 && abs(errLon) < 1e-11) {
                return gcjLat to gcjLon
            }
        }
        return gcjLat to gcjLon
    }

    fun wgs84ToBd09(lat: Double, lon: Double): Pair<Double, Double> {
        val (gcjLat, gcjLon) = wgs84ToGcj02(lat, lon)
        return gcj02ToBd09(gcjLat, gcjLon)
    }

    fun bd09ToWgs84(lat: Double, lon: Double): Pair<Double, Double> {
        val (gcjLat, gcjLon) = bd09ToGcj02(lat, lon)
        return gcj02ToWgs84(gcjLat, gcjLon)
    }

    fun convert(
        lat: Double,
        lon: Double,
        from: CoordinateSystem,
        to: CoordinateSystem
    ): Pair<Double, Double> {
        if (from == to) return lat to lon
        return when (from) {
            CoordinateSystem.WGS84 -> when (to) {
                CoordinateSystem.WGS84 -> lat to lon
                CoordinateSystem.GCJ02 -> wgs84ToGcj02(lat, lon)
                CoordinateSystem.BD09 -> wgs84ToBd09(lat, lon)
            }
            CoordinateSystem.GCJ02 -> when (to) {
                CoordinateSystem.WGS84 -> gcj02ToWgs84(lat, lon)
                CoordinateSystem.GCJ02 -> lat to lon
                CoordinateSystem.BD09 -> gcj02ToBd09(lat, lon)
            }
            CoordinateSystem.BD09 -> when (to) {
                CoordinateSystem.WGS84 -> bd09ToWgs84(lat, lon)
                CoordinateSystem.GCJ02 -> bd09ToGcj02(lat, lon)
                CoordinateSystem.BD09 -> lat to lon
            }
        }
    }

    private fun delta(lat: Double, lon: Double): Pair<Double, Double> {
        val dLatRaw = transformLat(lon - 105.0, lat - 35.0)
        val dLonRaw = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        val dLat = (dLatRaw * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        val dLon = (dLonRaw * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return dLat to dLon
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
