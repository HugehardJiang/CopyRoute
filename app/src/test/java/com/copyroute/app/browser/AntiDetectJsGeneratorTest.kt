package com.copyroute.app.browser

import com.copyroute.app.data.RouteRepository
import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.model.AntiDetectProfile
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.SensorFrame
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiDetectJsGeneratorTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun sampleLocation(
        active: Boolean = true,
        speedMps: Float = 1.6f,
        bearingDeg: Float = 90.0f
    ): VirtualLocationState {
        val wgsLat = 39.908722
        val wgsLon = 116.397499
        val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(wgsLat, wgsLon)
        val (bdLat, bdLon) = CoordTransform.wgs84ToBd09(wgsLat, wgsLon)
        return VirtualLocationState(
            active = active,
            source = VirtualSource.PLAYBACK,
            wgs84Lat = wgsLat,
            wgs84Lon = wgsLon,
            gcj02Lat = gcjLat,
            gcj02Lon = gcjLon,
            bd09Lat = bdLat,
            bd09Lon = bdLon,
            altitude = 43.5,
            accuracy = 6.2f,
            speedMps = speedMps,
            bearingDeg = bearingDeg,
            timestampMs = 1_700_000_000_000L,
            sensorFrame = SensorFrame(
                accelX = 0.25f,
                accelY = -0.15f,
                accelZ = 9.95f,
                gyroX = 0.01f,
                gyroY = -0.02f,
                gyroZ = 0.05f,
                magX = 1.2f,
                magY = 24.5f,
                magZ = -41.0f,
                timestampMs = 1_700_000_000_000L
            )
        )
    }

    @Test
    fun strictUnavailableFallbackWhenLocationMissingOrInactive() {
        val profile = AntiDetectProfile()

        val nullScript = AntiDetectJsGenerator.buildInjectionScript(null, profile)
        assertTrue(nullScript.contains("Position unavailable"))
        assertTrue(nullScript.contains("makeGeoError(2"))
        assertTrue(nullScript.contains("\"active\":false"))

        val inactiveLoc = sampleLocation(active = false)
        val inactivePayload = AntiDetectJsGenerator.buildPayload(inactiveLoc, profile)
        assertFalse(inactivePayload.active)
        assertEquals(0.0, inactivePayload.latitude, 1e-9)
        assertEquals(0.0, inactivePayload.longitude, 1e-9)

        val updateJs = AntiDetectJsGenerator.buildUpdateCall(null, profile)
        assertTrue(updateJs.contains("window.__copyRoutePush"))
        assertTrue(updateJs.contains("\"active\":false"))
    }

    @Test
    fun coordinateConversionMatchesWgs84Gcj02Bd09() {
        val profile = AntiDetectProfile()
        // Construct with ONLY WGS84 populated to verify on-the-fly conversion
        val wgsOnly = VirtualLocationState(
            active = true,
            source = VirtualSource.PLAYBACK,
            wgs84Lat = 39.908722,
            wgs84Lon = 116.397499,
            speedMps = 2.0f,
            bearingDeg = 135.0f,
            timestampMs = 1_700_000_000_500L
        )

        val wgsPayload = AntiDetectJsGenerator.buildPayload(
            wgsOnly,
            profile,
            BrowserAntiDetectOptions(targetCoordSystem = CoordinateSystem.WGS84)
        )
        assertEquals(39.908722, wgsPayload.latitude, 1e-7)
        assertEquals(116.397499, wgsPayload.longitude, 1e-7)
        assertEquals("WGS84", wgsPayload.coordSystem)

        val (expectedGcjLat, expectedGcjLon) = CoordTransform.convert(
            39.908722,
            116.397499,
            CoordinateSystem.WGS84,
            CoordinateSystem.GCJ02
        )
        val gcjPayload = AntiDetectJsGenerator.buildPayload(
            wgsOnly,
            profile,
            BrowserAntiDetectOptions(targetCoordSystem = CoordinateSystem.GCJ02)
        )
        assertEquals(expectedGcjLat, gcjPayload.latitude, 1e-7)
        assertEquals(expectedGcjLon, gcjPayload.longitude, 1e-7)
        assertEquals("GCJ02", gcjPayload.coordSystem)

        val (expectedBdLat, expectedBdLon) = CoordTransform.convert(
            39.908722,
            116.397499,
            CoordinateSystem.WGS84,
            CoordinateSystem.BD09
        )
        val bdScript = AntiDetectJsGenerator.buildInjectionScript(
            wgsOnly,
            profile,
            BrowserAntiDetectOptions(targetCoordSystem = CoordinateSystem.BD09)
        )
        assertTrue(bdScript.contains("\"coordSystem\":\"BD09\""))
        assertTrue(bdScript.contains(expectedBdLat.toString().take(8)))
        assertTrue(bdScript.contains(expectedBdLon.toString().take(9)))
    }

    @Test
    fun jsonSerializationAndInlineScriptEscapingAreSafe() {
        val loc = sampleLocation(speedMps = 0.0f, bearingDeg = 45.0f)
        val profile = AntiDetectProfile()
        val encoded = AntiDetectJsGenerator.encodePayloadJson(loc, profile)

        // Must never contain raw </script> or unescaped line separators
        assertFalse(encoded.contains("</", ignoreCase = true))
        assertFalse(encoded.contains("\u2028"))
        assertFalse(encoded.contains("\u2029"))

        val decoded = json.decodeFromString<JsVirtualPayload>(encoded)
        assertTrue(decoded.active)
        assertNull(decoded.heading) // Stationary speed=0 => W3C heading is null
        assertEquals(0.0, decoded.speed, 1e-6)
        assertEquals(315.0, decoded.sensor.alpha, 1e-4) // (360 - 45) % 360
        assertEquals(9.95, decoded.sensor.accelZ, 1e-4)
        assertEquals(0.14, decoded.sensor.accelNoGravZ, 1e-3)
    }

    @Test
    fun injectionScriptContainsRequiredAntiDetectionHooks() {
        val script = AntiDetectJsGenerator.buildInjectionScript(
            initialLocation = sampleLocation(),
            profile = AntiDetectProfile(),
            options = BrowserAntiDetectOptions(
                targetCoordSystem = CoordinateSystem.GCJ02,
                blockWebRtcLocalIp = true
            )
        )

        // Idempotency guard & live push receiver
        assertTrue(script.contains("__copyRouteInstalled"))
        assertTrue(script.contains("__copyRoutePush"))

        // Geolocation + triple-layer hooks + pending waiter + fresh Date.now() timestamp
        assertTrue(script.contains("getCurrentPosition"))
        assertTrue(script.contains("watchPosition"))
        assertTrue(script.contains("clearWatch"))
        assertTrue(script.contains("Geolocation.prototype"))
        assertTrue(script.contains("Navigator.prototype"))
        assertTrue(script.contains("pendingOnceWaiters"))
        assertTrue(script.contains("flushPendingWaiters"))
        assertTrue(script.contains("var ts = Date.now();"))
        assertTrue(script.contains("GeolocationCoordinates"))
        assertTrue(script.contains("toJSON"))
        assertTrue(script.contains("[native code]"))

        // Permissions hook
        assertTrue(script.contains("permissions"))
        assertTrue(script.contains("'granted'"))

        // Sensor hooks & Generic Sensor API
        assertTrue(script.contains("'devicemotion'"))
        assertTrue(script.contains("'deviceorientation'"))
        assertTrue(script.contains("'deviceorientationabsolute'"))
        assertTrue(script.contains("ondevicemotion"))
        assertTrue(script.contains("ondeviceorientation"))
        assertTrue(script.contains("Accelerometer"))
        assertTrue(script.contains("LinearAccelerationSensor"))
        assertTrue(script.contains("Gyroscope"))
        assertTrue(script.contains("AbsoluteOrientationSensor"))

        // Environment hardening + iframe propagation + WebRTC candidate stripping
        assertTrue(script.contains("webdriver"))
        assertTrue(script.contains("userAgentData"))
        assertTrue(script.contains("HTMLIFrameElement"))
        assertTrue(script.contains("contentWindow"))
        assertTrue(script.contains("MutationObserver"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("stripSdpHostCandidates"))
    }

    @Test
    fun userAgentSanitizerStripsWebViewMarkersAndSupportsDesktopAndCustom() {
        val rawWebViewUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/126.0.6478.122 Mobile Safari/537.36"

        val stripped = UserAgentSanitizer.sanitizeUserAgent(
            defaultUa = rawWebViewUa,
            stripWebViewUa = true,
            desktopMode = false
        )
        assertFalse(stripped.contains("; wv"))
        assertFalse(stripped.contains("Version/4.0"))
        assertTrue(stripped.contains("Chrome/126.0.6478.122"))

        val desktop = UserAgentSanitizer.sanitizeUserAgent(
            defaultUa = rawWebViewUa,
            stripWebViewUa = true,
            desktopMode = true
        )
        assertTrue(desktop.contains("Windows NT 10.0"))
        assertTrue(desktop.contains("Chrome/126.0.0.0"))

        val custom = UserAgentSanitizer.sanitizeUserAgent(
            defaultUa = rawWebViewUa,
            stripWebViewUa = true,
            desktopMode = true,
            customUa = "  CustomAgent/1.0  "
        )
        assertEquals("CustomAgent/1.0", custom)
    }

    @Test
    fun htmlFallbackInjectionAndDiagnosticsPageAreValid() {
        val rawHtml = "<!DOCTYPE html><html><head><title>Test</title></head><body>Hi</body></html>"
        val injected = CopyRouteWebViewClient.injectScriptIntoHtml(rawHtml, "window.__test=1;")
        assertTrue(injected.contains("<head><script>window.__test=1;</script><title>"))

        val diagHtml = BrowserTestPage.buildHtml(CoordinateSystem.GCJ02)
        assertTrue(diagHtml.contains("#FAF9F5"))
        assertTrue(diagHtml.contains("#F2F0E8"))
        assertTrue(diagHtml.contains("#DBE8D0"))
        assertTrue(diagHtml.contains("#141413"))
        assertTrue(diagHtml.contains("#5B7A4A"))
        assertTrue(diagHtml.contains("GCJ02"))
        assertTrue(diagHtml.contains("getCurrentPosition"))
        assertTrue(diagHtml.contains("watchPosition"))
        assertTrue(diagHtml.contains("permissions.query"))
        assertTrue(diagHtml.contains("devicemotion"))
        assertTrue(diagHtml.contains("deviceorientation"))
        assertTrue(diagHtml.contains("diag-frame"))
        assertTrue(diagHtml.contains("快捷测试站点"))
        assertTrue(diagHtml.contains("https://pass.neu.edu.cn/"))
        assertTrue(diagHtml.contains("https://m.amap.com"))
        assertTrue(diagHtml.contains("https://map.baidu.com"))
        assertTrue(diagHtml.contains("https://www.openstreetmap.org"))
        assertFalse(diagHtml.contains("！"))
    }

    @Test
    fun staticPinPayloadUsesFreshTimestampAndAmapDefaultsToWgs84() {
        val before = System.currentTimeMillis()
        val staticPin = VirtualLocationState(
            active = true,
            source = VirtualSource.STATIC_PIN,
            wgs84Lat = 39.908722,
            wgs84Lon = 116.397499,
            timestampMs = 1_600_000_000_000L
        )
        val payload = AntiDetectJsGenerator.buildPayload(staticPin, AntiDetectProfile())
        val after = System.currentTimeMillis()
        assertTrue(payload.timestamp in before..after)

        val amapDefault = RouteRepository.defaultSiteConfigFor("m.amap.com")
        assertEquals(CoordinateSystem.WGS84, amapDefault.outputCoordSystem)
        val baiduDefault = RouteRepository.defaultSiteConfigFor("map.baidu.com")
        assertEquals(CoordinateSystem.WGS84, baiduDefault.outputCoordSystem)
        val siteConfigDefault = com.copyroute.app.model.SiteConfig(host = "example.com")
        assertEquals(CoordinateSystem.WGS84, siteConfigDefault.outputCoordSystem)
    }

    @Test
    fun realLocationPassthroughPayloadAndNativeSwitchHooksArePresent() {
        val profile = AntiDetectProfile()
        val realNullPayload = AntiDetectJsGenerator.buildPayload(
            location = null,
            profile = profile,
            options = BrowserAntiDetectOptions(useRealLocation = true)
        )
        assertFalse(realNullPayload.active)
        assertTrue(realNullPayload.useRealLocation)

        val realActivePayload = AntiDetectJsGenerator.buildPayload(
            location = sampleLocation(),
            profile = profile,
            options = BrowserAntiDetectOptions(useRealLocation = true)
        )
        assertTrue(realActivePayload.active)
        assertTrue(realActivePayload.useRealLocation)

        val script = AntiDetectJsGenerator.buildInjectionScript(
            initialLocation = null,
            profile = profile,
            options = BrowserAntiDetectOptions(useRealLocation = true)
        )
        assertTrue(script.contains("\"useRealLocation\":true"))
        assertTrue(script.contains("origGetCurrentPositionFn"))
        assertTrue(script.contains("origWatchPositionFn"))
        assertTrue(script.contains("origClearWatchFn"))
        assertTrue(script.contains("startRealWatch"))
        assertTrue(script.contains("stopRealWatch"))
        assertTrue(script.contains("clearFallbackTimer"))
        assertTrue(script.contains("clearBridgeTimer"))
        assertTrue(script.contains("haversineMetersJs"))
        assertTrue(script.contains("NATIVE_STALL_TIMEOUT_MS"))
        assertTrue(script.contains("lastNativeFixAt"))
        assertTrue(script.contains("bridgeTimerId"))
        assertTrue(script.contains("deliverWithJumpGuard"))
    }

    @Test
    fun headlessNeuRunFilterEnginePropagatesConfigAndHasZeroDomOrShadowUi() {
        val profile = AntiDetectProfile()
        val filterCfg = RunFilterConfig(
            enabled = true,
            excludedIds = listOf(0, -1, 4, 7, 4, 12),
            minKeepPerZone = 5
        )
        val options = BrowserAntiDetectOptions(runFilter = filterCfg)

        val inactivePayload = AntiDetectJsGenerator.buildPayload(null, profile, options)
        assertFalse(inactivePayload.active)
        assertTrue(inactivePayload.runFilter.enabled)
        assertEquals(listOf(4, 7, 12), inactivePayload.runFilter.excludedIds)
        assertEquals(2, inactivePayload.runFilter.minKeepPerZone)

        val activePayload = AntiDetectJsGenerator.buildPayload(sampleLocation(), profile, options)
        assertTrue(activePayload.active)
        assertEquals(listOf(4, 7, 12), activePayload.runFilter.excludedIds)
        assertEquals(2, activePayload.runFilter.minKeepPerZone)

        val updateJs = AntiDetectJsGenerator.buildRunFilterUpdateCall(filterCfg)
        assertTrue(updateJs.contains("window.__copyRoutePushRunFilter"))
        assertTrue(updateJs.contains("\"excludedIds\":[4,7,12]"))
        assertTrue(updateJs.contains("\"minKeepPerZone\":2"))

        assertTrue(AntiDetectJsGenerator.RUN_FILTER_DUMP_JS.contains("__copyRouteRunFilterDump"))

        val script = AntiDetectJsGenerator.buildInjectionScript(
            initialLocation = sampleLocation(),
            profile = profile,
            options = options
        )

        // Strict URL gating and 4 filtering hooks
        assertTrue(script.contains("isNeuRunPage"))
        assertTrue(script.contains("bdlp_h5_fitness_test"))
        assertTrue(script.contains("tybzhtypt"))
        assertTrue(script.contains("vena_point_id"))
        assertTrue(script.contains("rfHookStore"))
        assertTrue(script.contains("\$store"))
        assertTrue(script.contains("rfSweep"))
        assertTrue(script.contains("rfSyncStorage"))
        assertTrue(script.contains("RF_MAX_DEPTH = 9"))
        assertTrue(script.contains("RF_BUDGET = 4000"))
        assertTrue(script.contains("__ob__"))
        assertTrue(script.contains("run_zone_name"))
        assertTrue(script.contains("point_list"))
        assertTrue(script.contains("XMLHttpRequest"))
        assertTrue(script.contains("__copyRoutePushRunFilter"))
        assertTrue(script.contains("__copyRouteRunFilterDump"))

        // Completely headless: zero DOM nodes, zero ShadowDOM, zero window.RF pollution
        assertFalse(script.contains("#rf-host"))
        assertFalse(script.contains("rf-host"))
        assertFalse(script.contains("attachShadow"))
        assertFalse(script.contains("window.RF"))
        assertFalse(script.contains("G.RF"))
    }
}
