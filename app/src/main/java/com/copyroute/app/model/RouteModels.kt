package com.copyroute.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class CoordinateSystem {
    WGS84,
    GCJ02,
    BD09
}

@Serializable
enum class SpeedMode {
    MULTIPLIER,
    CONSTANT_MPS
}

@Serializable
enum class LoopMode {
    ONCE,
    REPEAT_N,
    INFINITE,
    PING_PONG_N,
    PING_PONG_INFINITE
}

@Serializable
enum class VirtualSource {
    PLAYBACK,
    PAUSED_HOLD,
    ROUTE_START_HOLD,
    STATIC_PIN
}

@Serializable
enum class PlaybackStatus {
    IDLE,
    PLAYING,
    PAUSED,
    COMPLETED
}

@Serializable
data class RoutePoint(
    val id: Long = 0L,
    val routeId: Long = 0L,
    val seqIndex: Int = 0,
    val lat: Double,
    val lon: Double,
    val altitude: Double = 0.0,
    val accuracy: Float = 5.0f,
    val speedMps: Float = 1.5f,
    val bearingDeg: Float = 0.0f,
    val timestampOffsetMs: Long = 0L
)

@Serializable
data class RouteSummary(
    val id: Long = 0L,
    val name: String,
    val description: String = "",
    val coordSystem: CoordinateSystem = CoordinateSystem.WGS84,
    val pointCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val durationMs: Long = 0L,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

@Serializable
data class RouteDetail(
    val summary: RouteSummary,
    val points: List<RoutePoint> = emptyList()
)

@Serializable
data class AntiDetectProfile(
    val gpsJitterEnabled: Boolean = true,
    val gpsJitterMeters: Float = 1.8f,
    val altitudeVariationEnabled: Boolean = true,
    val altitudeJitterMeters: Float = 0.8f,
    val accuracyRandomizationEnabled: Boolean = true,
    val minAccuracyMeters: Float = 4.0f,
    val maxAccuracyMeters: Float = 14.0f,
    val speedMicroVariationEnabled: Boolean = true,
    val speedVariationRatio: Float = 0.08f,
    val sensorSimulationEnabled: Boolean = true,
    val stepCadenceHz: Float = 1.8f,
    val accelerometerNoiseStd: Float = 0.25f,
    val gyroscopeNoiseStd: Float = 0.03f,
    val driftWhenPausedEnabled: Boolean = true,
    val driftRadiusMeters: Float = 1.5f
)

@Serializable
data class PlaybackConfig(
    val speedMode: SpeedMode = SpeedMode.CONSTANT_MPS,
    val speedMultiplier: Float = 1.0f,
    val constantSpeedMps: Float = 1.4f,
    val loopMode: LoopMode = LoopMode.INFINITE,
    val repeatCount: Int = 1,
    val updateIntervalMs: Long = 500L,
    val holdRouteStartWhenIdle: Boolean = true,
    val antiDetect: AntiDetectProfile = AntiDetectProfile()
)

@Serializable
data class SensorFrame(
    val accelX: Float = 0.0f,
    val accelY: Float = 0.0f,
    val accelZ: Float = 9.81f,
    val gyroX: Float = 0.0f,
    val gyroY: Float = 0.0f,
    val gyroZ: Float = 0.0f,
    val magX: Float = 0.0f,
    val magY: Float = 25.0f,
    val magZ: Float = -40.0f,
    val stepCountDelta: Int = 0,
    val totalSteps: Long = 0L,
    val timestampMs: Long = 0L
)

@Serializable
data class VirtualLocationState(
    val active: Boolean = false,
    val source: VirtualSource = VirtualSource.STATIC_PIN,
    val wgs84Lat: Double = 0.0,
    val wgs84Lon: Double = 0.0,
    val gcj02Lat: Double = 0.0,
    val gcj02Lon: Double = 0.0,
    val bd09Lat: Double = 0.0,
    val bd09Lon: Double = 0.0,
    val altitude: Double = 0.0,
    val accuracy: Float = 6.0f,
    val speedMps: Float = 0.0f,
    val bearingDeg: Float = 0.0f,
    val timestampMs: Long = 0L,
    val sensorFrame: SensorFrame = SensorFrame()
) {
    fun latLonFor(system: CoordinateSystem): Pair<Double, Double> = when (system) {
        CoordinateSystem.WGS84 -> wgs84Lat to wgs84Lon
        CoordinateSystem.GCJ02 -> gcj02Lat to gcj02Lon
        CoordinateSystem.BD09 -> bd09Lat to bd09Lon
    }
}

@Serializable
data class PlaybackSnapshot(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val routeId: Long? = null,
    val routeName: String = "",
    val currentSegmentIndex: Int = 0,
    val totalPoints: Int = 0,
    val currentLoop: Int = 1,
    val targetLoops: Int = 1,
    val progressFraction: Float = 0.0f,
    val elapsedDistanceMeters: Double = 0.0,
    val totalDistanceMeters: Double = 0.0,
    val elapsedTimeMs: Long = 0L,
    val currentSpeedMps: Float = 0.0f,
    val isReversed: Boolean = false
)

@Serializable
data class RecordingState(
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val routeName: String = "",
    val pointCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val durationMs: Long = 0L,
    val lastPoint: RoutePoint? = null,
    val points: List<RoutePoint> = emptyList()
)

@Serializable
data class SiteConfig(
    val host: String,
    val spoofEnabled: Boolean = true,
    val outputCoordSystem: CoordinateSystem = CoordinateSystem.WGS84,
    val injectSensorMock: Boolean = true,
    val injectUaOverride: Boolean = false,
    val customUserAgent: String = "",
    val notes: String = "",
    val updatedAtMs: Long = 0L
)

@Serializable
data class BookmarkItem(
    val id: Long = 0L,
    val title: String,
    val url: String,
    val createdAtMs: Long = 0L
)

@Serializable
data class StaticPin(
    val lat: Double = 39.908722,
    val lon: Double = 116.397499,
    val coordSystem: CoordinateSystem = CoordinateSystem.WGS84,
    val label: String = ""
)
