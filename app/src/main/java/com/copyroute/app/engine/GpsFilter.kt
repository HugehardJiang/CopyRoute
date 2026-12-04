package com.copyroute.app.engine

import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.RoutePoint

/**
 * Stateful GPS stream filter for route recording.
 *
 * - Rejects points with accuracy worse than [maxAccuracyMeters] (or
 *   [initialFixMaxAccuracyMeters] for the first fix when [lastAccepted] is null).
 * - Rejects impossible speed spikes above [maxSpeedMps] unless confirmed by a
 *   consecutive consistent fix.
 * - De-duplicates sub-[minDistanceMeters] stationary spam while preserving pause
 *   end timestamps when stationary dwells exceed [pausePreserveThresholdMs].
 */
class GpsFilter(
    val maxAccuracyMeters: Float = DEFAULT_MAX_ACCURACY_METERS,
    val maxSpeedMps: Float = DEFAULT_MAX_SPEED_MPS,
    val minDistanceMeters: Double = DEFAULT_MIN_DISTANCE_METERS,
    val pausePreserveThresholdMs: Long = DEFAULT_PAUSE_PRESERVE_THRESHOLD_MS,
    val initialFixMaxAccuracyMeters: Float = DEFAULT_INITIAL_MAX_ACCURACY_METERS
) {
    private var lastAccepted: RoutePoint? = null
    private var pendingSpike: RoutePoint? = null
    private var lastSuppressedStationary: RoutePoint? = null
    private var allowNextJump: Boolean = false

    /**
     * Evaluates a newly captured [point] and returns zero, one, or two accepted
     * [RoutePoint]s in chronological order.
     */
    fun process(point: RoutePoint): List<RoutePoint> {
        if (!point.lat.isFinite() || !point.lon.isFinite()) return emptyList()
        val anchor = lastAccepted
        val effectiveMaxAccuracy = if (anchor == null) {
            maxOf(maxAccuracyMeters, initialFixMaxAccuracyMeters)
        } else {
            maxAccuracyMeters
        }
        if (!point.accuracy.isFinite() || point.accuracy < 0f || point.accuracy > effectiveMaxAccuracy) {
            return emptyList()
        }

        if (anchor == null) {
            lastAccepted = point
            pendingSpike = null
            lastSuppressedStationary = null
            allowNextJump = false
            return listOf(point)
        }

        // Reject out-of-order timestamps relative to the last accepted point.
        if (point.timestampOffsetMs < anchor.timestampOffsetMs) {
            return emptyList()
        }

        // If resuming after an explicit user pause, allow relocation without spike rejection.
        if (allowNextJump) {
            allowNextJump = false
            pendingSpike = null
            lastSuppressedStationary = null
            lastAccepted = point
            return listOf(point)
        }

        // Check whether a previously held speed-spike candidate is now confirmed.
        val candidate = pendingSpike
        if (candidate != null) {
            if (isSpeedPlausible(candidate, point)) {
                pendingSpike = null
                val emitted = mutableListOf<RoutePoint>()
                emitPausedAnchorIfNeeded(anchor, candidate, emitted)
                emitted.add(candidate)
                lastAccepted = candidate

                val distFromCandidate = GeoMath.haversineMeters(
                    candidate.lat, candidate.lon, point.lat, point.lon
                )
                if (distFromCandidate >= minDistanceMeters) {
                    emitted.add(point)
                    lastAccepted = point
                    lastSuppressedStationary = null
                } else if (point.timestampOffsetMs > candidate.timestampOffsetMs) {
                    lastSuppressedStationary = point
                }
                return emitted
            } else {
                // Candidate was not confirmed by this follow-up fix; discard it and evaluate
                // the new point against the last trusted anchor.
                pendingSpike = null
            }
        }

        // Reject impossible speed spikes unless confirmed by the next point.
        if (!isSpeedPlausible(anchor, point)) {
            pendingSpike = point
            return emptyList()
        }

        val distance = GeoMath.haversineMeters(anchor.lat, anchor.lon, point.lat, point.lon)
        if (distance < minDistanceMeters) {
            val prevSuppressed = lastSuppressedStationary
            if (prevSuppressed == null || point.timestampOffsetMs >= prevSuppressed.timestampOffsetMs) {
                lastSuppressedStationary = point
            }
            return emptyList()
        }

        val emitted = mutableListOf<RoutePoint>()
        emitPausedAnchorIfNeeded(anchor, point, emitted)
        emitted.add(point)
        lastAccepted = point
        lastSuppressedStationary = null
        return emitted
    }

    /**
     * Marks a pause/resume boundary so an active stationary dwell is flushed cleanly and
     * resuming at a new location is not misclassified as a GPS spike.
     */
    fun notifyPauseBoundary(): List<RoutePoint> {
        allowNextJump = true
        pendingSpike = null
        return flushStationaryAnchor()
    }

    /**
     * Flushes any trailing suppressed stationary point so the final dwell timestamp is
     * preserved when recording pauses or stops.
     */
    fun flushStationaryAnchor(): List<RoutePoint> {
        val anchor = lastAccepted ?: return emptyList()
        val suppressed = lastSuppressedStationary ?: return emptyList()
        lastSuppressedStationary = null
        if (suppressed.timestampOffsetMs <= anchor.timestampOffsetMs) {
            return emptyList()
        }
        val stationaryPoint = suppressed.copy(
            lat = anchor.lat,
            lon = anchor.lon,
            speedMps = 0f
        )
        lastAccepted = stationaryPoint
        return listOf(stationaryPoint)
    }

    fun reset() {
        lastAccepted = null
        pendingSpike = null
        lastSuppressedStationary = null
        allowNextJump = false
    }

    private fun emitPausedAnchorIfNeeded(
        anchor: RoutePoint,
        nextMovingPoint: RoutePoint,
        out: MutableList<RoutePoint>
    ) {
        val suppressed = lastSuppressedStationary ?: return
        lastSuppressedStationary = null
        val dwellMs = suppressed.timestampOffsetMs - anchor.timestampOffsetMs
        if (dwellMs >= pausePreserveThresholdMs &&
            suppressed.timestampOffsetMs < nextMovingPoint.timestampOffsetMs
        ) {
            val pauseEndPoint = suppressed.copy(
                lat = anchor.lat,
                lon = anchor.lon,
                speedMps = 0f
            )
            out.add(pauseEndPoint)
        }
    }

    private fun isSpeedPlausible(from: RoutePoint, to: RoutePoint): Boolean {
        val distance = GeoMath.haversineMeters(from.lat, from.lon, to.lat, to.lon)
        val dtMs = to.timestampOffsetMs - from.timestampOffsetMs
        if (dtMs <= 0L) {
            return distance < minDistanceMeters
        }
        val dtSec = dtMs / 1000.0
        val impliedSpeed = distance / dtSec
        return impliedSpeed <= maxSpeedMps
    }

    companion object {
        const val DEFAULT_MAX_ACCURACY_METERS = 50.0f
        const val DEFAULT_INITIAL_MAX_ACCURACY_METERS = 100.0f
        const val DEFAULT_MAX_SPEED_MPS = 65.0f
        const val DEFAULT_MIN_DISTANCE_METERS = 1.0
        const val DEFAULT_PAUSE_PRESERVE_THRESHOLD_MS = 3_000L
    }
}
