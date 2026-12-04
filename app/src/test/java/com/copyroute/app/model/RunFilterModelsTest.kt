package com.copyroute.app.model

import com.copyroute.app.browser.BrowserController
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunFilterModelsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun catalogHasThreeZonesAndTwelveCheckpoints() {
        val zones = NeuRunFilterCatalog.zones
        assertEquals(3, zones.size)
        assertEquals(listOf("hunnan", "wusi", "wuwu"), zones.map { it.zoneId })
        assertEquals(
            listOf("浑南校区田径场", "南湖校区五四体育场", "南湖校区五五体育场"),
            zones.map { it.zoneName }
        )

        val all = NeuRunFilterCatalog.allKnownCheckpoints
        assertEquals(12, all.size)
        assertEquals((1..12).toSet(), all.map { it.id }.toSet())
        assertEquals(listOf(4, 5, 6, 7), zones[0].checkpoints.map { it.id })
        assertEquals(listOf(1, 2, 3, 8), zones[1].checkpoints.map { it.id })
        assertEquals(listOf(9, 10, 11, 12), zones[2].checkpoints.map { it.id })
    }

    @Test
    fun sanitizeIdsFiltersNonPositiveAndPreservesDistinctOrder() {
        val sanitized = NeuRunFilterCatalog.sanitizeIds(listOf(0, -3, 7, 4, 7, 0, 12, 4, -1, 1))
        assertEquals(listOf(7, 4, 12, 1), sanitized)
        assertTrue(NeuRunFilterCatalog.sanitizeIds(listOf(0, -2)).isEmpty())
    }

    @Test
    fun shortNameForResolvesKnownAndCompressesUnknownAddresses() {
        assertEquals("浑南·南", NeuRunFilterCatalog.shortNameFor(4))
        assertEquals("南湖五四·西", NeuRunFilterCatalog.shortNameFor(1, "ignored"))
        assertEquals("南湖五五·东南", NeuRunFilterCatalog.shortNameFor(11))

        assertEquals("浑南·西北", NeuRunFilterCatalog.shortNameFor(99, "浑南田径场 西北门"))
        assertEquals("南湖五四·南", NeuRunFilterCatalog.shortNameFor(99, "五四体育场南入口"))
        assertEquals("南湖五五·东", NeuRunFilterCatalog.shortNameFor(99, "五五操场 东侧"))
        assertEquals("南湖·北", NeuRunFilterCatalog.shortNameFor(99, "南湖校园北侧"))
        assertEquals("体育馆门口", NeuRunFilterCatalog.shortNameFor(99, " 体育馆 门口 "))
        assertEquals("点位 99", NeuRunFilterCatalog.shortNameFor(99, "   "))
    }

    @Test
    fun remainingInZoneAndUnderMinimumZonesCalculateAccurately() {
        val hunnan = NeuRunFilterCatalog.zones[0]
        assertEquals(4, NeuRunFilterCatalog.remainingInZone(hunnan, emptyList()))
        assertEquals(2, NeuRunFilterCatalog.remainingInZone(hunnan, listOf(4, 5)))
        assertEquals(1, NeuRunFilterCatalog.remainingInZone(hunnan, listOf(4, 5, 6)))

        assertTrue(NeuRunFilterCatalog.underMinimumZones(listOf(4, 5, 1, 2, 9, 10)).isEmpty())

        val under = NeuRunFilterCatalog.underMinimumZones(listOf(4, 5, 6, 9, 10, 11))
        assertEquals(listOf("hunnan", "wuwu"), under.map { it.zoneId })
    }

    @Test
    fun isNeuRunUrlGatesStrictlyToRunPages() {
        assertTrue(
            NeuRunFilterCatalog.isNeuRunUrl(
                "https://webvpn.neu.edu.cn/https/77726476/bdlp_h5_fitness_test/index.html"
            )
        )
        assertTrue(
            NeuRunFilterCatalog.isNeuRunUrl(
                "https://TYBZHTYPT.neu.edu.cn/BDLP_H5_FITNESS_TEST/"
            )
        )
        assertTrue(NeuRunFilterCatalog.isNeuRunUrl("https://tybzhtypt.neu.edu.cn/"))

        assertFalse(NeuRunFilterCatalog.isNeuRunUrl(null))
        assertFalse(NeuRunFilterCatalog.isNeuRunUrl(""))
        assertFalse(NeuRunFilterCatalog.isNeuRunUrl("https://pass.neu.edu.cn/"))
        assertFalse(NeuRunFilterCatalog.isNeuRunUrl("https://webvpn.neu.edu.cn/"))
        assertFalse(NeuRunFilterCatalog.isNeuRunUrl("https://m.amap.com/"))
        assertFalse(NeuRunFilterCatalog.isNeuRunUrl("copyroute://diagnostics"))
    }

    @Test
    fun configAndTelemetryRoundTripAndEvaluateJavascriptUnquoting() {
        val cfg = RunFilterConfig(
            enabled = true,
            excludedIds = listOf(4, 8, 12),
            minKeepPerZone = 2
        )
        val decodedCfg = json.decodeFromString<RunFilterConfig>(json.encodeToString(cfg))
        assertEquals(cfg, decodedCfg)

        val telemetry = RunFilterTelemetry(
            activeOnPage = true,
            enabled = true,
            zoneName = "浑南校区田径场",
            cutCount = 2,
            blockedCount = 1,
            lastCutAt = "12:34:56",
            lastSrc = "store.state",
            livePointCount = 3,
            removedIds = listOf(4, 5),
            seenPoints = listOf(
                SeenCheckpointInfo(id = 4, address = "浑南体育场南", jingwei = "41.6529,123.4201"),
                SeenCheckpointInfo(id = 6, address = "浑南体育场北", jingwei = "41.6545,123.4201")
            )
        )
        val innerJson = json.encodeToString(telemetry)
        val evaluateJsResult = json.encodeToString(innerJson)

        val parsed = BrowserController.decodeRunFilterTelemetry(evaluateJsResult)
        assertNotNull(parsed)
        assertEquals(telemetry, parsed)

        assertNull(BrowserController.decodeRunFilterTelemetry(null))
        assertNull(BrowserController.decodeRunFilterTelemetry("null"))
        assertNull(BrowserController.decodeRunFilterTelemetry("\"\""))
    }
}
