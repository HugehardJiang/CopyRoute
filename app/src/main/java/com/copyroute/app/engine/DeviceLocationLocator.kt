package com.copyroute.app.engine

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import kotlin.coroutines.resume

data class DeviceLocationResult(
    val wgs84Lat: Double,
    val wgs84Lon: Double,
    val accuracyMeters: Float,
    val provider: String,
    val timestampMs: Long,
    val altitude: Double = 0.0,
    val speedMps: Float = 0f,
    val bearingDeg: Float = 0f
)

sealed interface LocateOutcome {
    data class Success(val location: DeviceLocationResult, val isCached: Boolean) : LocateOutcome
    data object PermissionMissing : LocateOutcome
    data object ProvidersDisabled : LocateOutcome
    data class Failed(val reason: String) : LocateOutcome
}

/**
 * Real-device locator backed strictly by Android's native [LocationManager]
 * (zero GMS dependencies so it runs reliably on HarmonyOS 卓易通).
 */
open class DeviceLocationLocator private constructor(
    private val context: Context?,
    @Suppress("UNUSED_PARAMETER") testMarker: Boolean
) {
    constructor(context: Context) : this(context, false)

    internal constructor() : this(null, true)

    private val locationManager: LocationManager? by lazy {
        context?.applicationContext?.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    open fun hasLocationPermission(): Boolean {
        val ctx = context ?: return false
        val fineGranted = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fineGranted || coarseGranted
    }

    open fun hasEnabledProvider(): Boolean {
        val manager = locationManager ?: return false
        return candidateActiveProviders(manager).any { provider ->
            isProviderEnabledSafe(manager, provider)
        }
    }

    @SuppressLint("MissingPermission")
    open fun getBestLastKnownLocation(maxAgeMs: Long = 180_000L): DeviceLocationResult? {
        if (!hasLocationPermission()) return null
        val manager = locationManager ?: return null
        val nowMs = System.currentTimeMillis()
        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                safeAllProviders(manager).contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
        }

        val candidates = mutableListOf<DeviceLocationResult>()
        for (provider in providers) {
            val loc = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Throwable) {
                null
            } ?: continue

            val result = toValidResult(loc, provider, nowMs, maxAgeMs) ?: continue
            candidates.add(result)
        }

        if (candidates.isEmpty()) return null
        return candidates.reduce { best, current ->
            pickBetterResult(best, current)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun requestFreshLocation(timeoutMs: Long = 5_000L): LocateOutcome {
        if (!hasLocationPermission()) return LocateOutcome.PermissionMissing
        val manager = locationManager ?: return LocateOutcome.ProvidersDisabled
        val enabledProviders = candidateActiveProviders(manager).filter {
            isProviderEnabledSafe(manager, it)
        }
        if (enabledProviders.isEmpty()) return LocateOutcome.ProvidersDisabled

        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<DeviceLocationResult?> { cont ->
                val settled = AtomicBoolean(false)
                val listeners = mutableListOf<LocationListener>()
                val signals = mutableListOf<CancellationSignal>()

                fun cleanup() {
                    for (signal in signals) {
                        try {
                            signal.cancel()
                        } catch (_: Throwable) {
                        }
                    }
                    signals.clear()
                    for (listener in listeners) {
                        try {
                            manager.removeUpdates(listener)
                        } catch (_: Throwable) {
                        }
                    }
                    listeners.clear()
                }

                fun onCandidateFix(location: Location, provider: String) {
                    val nowMs = System.currentTimeMillis()
                    val result = toValidResult(location, provider, nowMs, maxAgeMs = Long.MAX_VALUE)
                        ?: return
                    if (settled.compareAndSet(false, true)) {
                        cleanup()
                        if (cont.isActive) {
                            cont.resume(result)
                        }
                    }
                }

                cont.invokeOnCancellation {
                    settled.set(true)
                    cleanup()
                }

                val looper = Looper.getMainLooper()
                val mainExecutor = context?.let { ContextCompat.getMainExecutor(it) }
                var registeredCount = 0

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mainExecutor != null) {
                    for (provider in enabledProviders) {
                        if (settled.get()) break
                        val signal = CancellationSignal()
                        signals.add(signal)
                        try {
                            manager.getCurrentLocation(
                                provider,
                                signal,
                                mainExecutor,
                                Consumer { location ->
                                    if (location != null) {
                                        onCandidateFix(location, provider)
                                    }
                                }
                            )
                            registeredCount++
                        } catch (_: SecurityException) {
                            signals.remove(signal)
                        } catch (_: IllegalArgumentException) {
                            signals.remove(signal)
                        } catch (_: Throwable) {
                            signals.remove(signal)
                        }
                    }
                }

                val updateProviders = buildList {
                    addAll(enabledProviders)
                    if (safeAllProviders(manager).contains(LocationManager.PASSIVE_PROVIDER) &&
                        !contains(LocationManager.PASSIVE_PROVIDER)
                    ) {
                        add(LocationManager.PASSIVE_PROVIDER)
                    }
                }

                for (provider in updateProviders) {
                    if (settled.get()) break
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            onCandidateFix(location, provider)
                        }

                        @Deprecated("Deprecated in API 29")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                        override fun onProviderEnabled(provider: String) {}
                        override fun onProviderDisabled(provider: String) {}
                    }

                    try {
                        manager.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            looper
                        )
                        listeners.add(listener)
                        registeredCount++
                    } catch (_: SecurityException) {
                    } catch (_: IllegalArgumentException) {
                    } catch (_: Throwable) {
                    }
                }

                if (registeredCount == 0 && settled.compareAndSet(false, true)) {
                    cleanup()
                    if (cont.isActive) {
                        cont.resume(null)
                    }
                }
            }
        }

        if (fresh != null) {
            return LocateOutcome.Success(location = fresh, isCached = false)
        }

        val cached = getBestLastKnownLocation(maxAgeMs = FALLBACK_CACHED_MAX_AGE_MS)
        if (cached != null) {
            return LocateOutcome.Success(location = cached, isCached = true)
        }

        return LocateOutcome.Failed("定位超时，请移至窗边或开启系统定位后重试")
    }

    @SuppressLint("MissingPermission")
    open fun observeRealtimeLocation(minIntervalMs: Long = 1_000L): Flow<DeviceLocationResult> = callbackFlow {
        if (!hasLocationPermission()) {
            close()
            return@callbackFlow
        }
        val manager = locationManager ?: run {
            close()
            return@callbackFlow
        }
        val enabledProviders = candidateActiveProviders(manager).filter {
            isProviderEnabledSafe(manager, it)
        }
        if (enabledProviders.isEmpty()) {
            close()
            return@callbackFlow
        }

        getBestLastKnownLocation(maxAgeMs = REALTIME_CACHED_MAX_AGE_MS)?.let { cached ->
            trySend(cached)
        }

        val listeners = mutableListOf<LocationListener>()
        val signals = mutableListOf<CancellationSignal>()
        val looper = Looper.getMainLooper()
        val mainExecutor = context?.let { ContextCompat.getMainExecutor(it) }
        val effectiveMinIntervalMs = minIntervalMs.coerceAtLeast(0L)
        var lastGpsFixElapsedMs = -1L

        fun handleRealtimeLocation(location: Location, provider: String) {
            val nowMs = System.currentTimeMillis()
            val result = toValidResult(location, provider, nowMs, maxAgeMs = Long.MAX_VALUE)
                ?: return
            val nowElapsed = SystemClock.elapsedRealtime()
            val isGps = provider == LocationManager.GPS_PROVIDER ||
                result.provider == LocationManager.GPS_PROVIDER
            val isSecondary = provider == LocationManager.NETWORK_PROVIDER ||
                provider == LocationManager.PASSIVE_PROVIDER ||
                result.provider == LocationManager.NETWORK_PROVIDER ||
                result.provider == LocationManager.PASSIVE_PROVIDER
            if (isGps) {
                lastGpsFixElapsedMs = nowElapsed
            } else if (isSecondary &&
                lastGpsFixElapsedMs >= 0L &&
                nowElapsed - lastGpsFixElapsedMs < GPS_PRIORITY_WINDOW_MS
            ) {
                return
            }
            trySend(result)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mainExecutor != null) {
            for (provider in enabledProviders) {
                val signal = CancellationSignal()
                signals.add(signal)
                try {
                    manager.getCurrentLocation(
                        provider,
                        signal,
                        mainExecutor,
                        Consumer { location ->
                            if (location != null) {
                                handleRealtimeLocation(location, provider)
                            }
                        }
                    )
                } catch (_: SecurityException) {
                    signals.remove(signal)
                } catch (_: IllegalArgumentException) {
                    signals.remove(signal)
                } catch (_: Throwable) {
                    signals.remove(signal)
                }
            }
        }

        val streamProviders = buildList {
            addAll(enabledProviders)
            if (safeAllProviders(manager).contains(LocationManager.PASSIVE_PROVIDER) &&
                !contains(LocationManager.PASSIVE_PROVIDER)
            ) {
                add(LocationManager.PASSIVE_PROVIDER)
            }
        }

        for (provider in streamProviders) {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    handleRealtimeLocation(location, provider)
                }

                @Deprecated("Deprecated in API 29")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            try {
                manager.requestLocationUpdates(
                    provider,
                    effectiveMinIntervalMs,
                    0f,
                    listener,
                    looper
                )
                listeners.add(listener)
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            } catch (_: Throwable) {
            }
        }

        if (listeners.isEmpty() && signals.isEmpty()) {
            close()
        }

        awaitClose {
            for (signal in signals) {
                try {
                    signal.cancel()
                } catch (_: Throwable) {
                }
            }
            signals.clear()
            for (listener in listeners) {
                try {
                    manager.removeUpdates(listener)
                } catch (_: Throwable) {
                }
            }
            listeners.clear()
        }
    }

    private fun candidateActiveProviders(manager: LocationManager): List<String> {
        val all = safeAllProviders(manager)
        return buildList {
            if (all.contains(LocationManager.GPS_PROVIDER) || all.isEmpty()) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (all.contains(LocationManager.NETWORK_PROVIDER) || all.isEmpty()) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                all.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
        }.distinct()
    }

    private fun safeAllProviders(manager: LocationManager): List<String> {
        return try {
            manager.allProviders
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun isProviderEnabledSafe(manager: LocationManager, provider: String): Boolean {
        return try {
            manager.isProviderEnabled(provider)
        } catch (_: Throwable) {
            false
        }
    }

    private fun toValidResult(
        location: Location,
        fallbackProvider: String,
        nowMs: Long,
        maxAgeMs: Long
    ): DeviceLocationResult? {
        val lat = location.latitude
        val lon = location.longitude
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat == 0.0 && lon == 0.0) return null

        val fixTime = if (location.time > 0L) location.time else nowMs
        if (maxAgeMs < Long.MAX_VALUE) {
            val ageMs = nowMs - fixTime
            if (ageMs > maxAgeMs) return null
        }

        val accuracy = if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy > 0f) {
            location.accuracy
        } else {
            50f
        }
        val altitude = if (location.hasAltitude() && location.altitude.isFinite()) {
            location.altitude
        } else {
            0.0
        }
        val speedMps = if (location.hasSpeed() && location.speed.isFinite() && location.speed >= 0f) {
            location.speed
        } else {
            0f
        }
        val bearingDeg = if (location.hasBearing() && location.bearing.isFinite()) {
            location.bearing
        } else {
            0f
        }
        return DeviceLocationResult(
            wgs84Lat = lat,
            wgs84Lon = lon,
            accuracyMeters = accuracy,
            provider = location.provider?.takeIf { it.isNotBlank() } ?: fallbackProvider,
            timestampMs = fixTime,
            altitude = altitude,
            speedMps = speedMps,
            bearingDeg = bearingDeg
        )
    }

    private fun pickBetterResult(
        first: DeviceLocationResult,
        second: DeviceLocationResult
    ): DeviceLocationResult {
        val timeDelta = second.timestampMs - first.timestampMs
        if (timeDelta > FRESHNESS_PRIORITY_DELTA_MS) return second
        if (-timeDelta > FRESHNESS_PRIORITY_DELTA_MS) return first
        return if (second.accuracyMeters < first.accuracyMeters) {
            second
        } else if (first.accuracyMeters < second.accuracyMeters) {
            first
        } else if (second.timestampMs > first.timestampMs) {
            second
        } else {
            first
        }
    }

    companion object {
        private const val FALLBACK_CACHED_MAX_AGE_MS = 600_000L
        private const val REALTIME_CACHED_MAX_AGE_MS = 300_000L
        private const val GPS_PRIORITY_WINDOW_MS = 5_000L
        private const val FRESHNESS_PRIORITY_DELTA_MS = 30_000L
    }
}
