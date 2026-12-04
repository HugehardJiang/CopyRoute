package com.copyroute.app.ui.components

import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.LoopMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatCoord(lat: Double, lon: Double): String {
        return String.format(Locale.US, "%.6f, %.6f", lat, lon)
    }

    fun formatDistance(meters: Double): String {
        return if (meters < 1000.0) {
            String.format(Locale.US, "%.0f m", meters)
        } else {
            String.format(Locale.US, "%.2f km", meters / 1000.0)
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatSpeedMps(speedMps: Float): String {
        val kmh = speedMps * 3.6f
        return String.format(Locale.US, "%.1f m/s (%.1f km/h)", speedMps, kmh)
    }

    fun formatSpeedCompact(speedMps: Float): String {
        return String.format(Locale.US, "%.1f m/s", speedMps)
    }

    fun formatBearing(deg: Float): String {
        val norm = ((deg % 360f) + 360f) % 360f
        return String.format(Locale.US, "%.0f°", norm)
    }

    fun formatDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "未知时间"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return fmt.format(Date(epochMs))
    }

    fun coordSystemLabel(system: CoordinateSystem): String = when (system) {
        CoordinateSystem.WGS84 -> "WGS-84"
        CoordinateSystem.GCJ02 -> "GCJ-02"
        CoordinateSystem.BD09 -> "BD-09"
    }

    fun loopModeLabel(mode: LoopMode): String = when (mode) {
        LoopMode.ONCE -> "单次"
        LoopMode.REPEAT_N -> "重复N次"
        LoopMode.INFINITE -> "无限循环"
        LoopMode.PING_PONG_N -> "往返N次"
        LoopMode.PING_PONG_INFINITE -> "无限往返"
    }
}
