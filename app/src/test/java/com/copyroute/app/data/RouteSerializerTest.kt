package com.copyroute.app.data

import com.copyroute.app.data.io.ImportedFormat
import com.copyroute.app.data.io.RouteSerializer
import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteSerializerTest {

    private fun sampleRoute(): RouteDetail {
        val points = listOf(
            RoutePoint(
                seqIndex = 0,
                lat = 39.908722,
                lon = 116.397499,
                altitude = 43.5,
                accuracy = 5.0f,
                speedMps = 1.8f,
                bearingDeg = 90.0f,
                timestampOffsetMs = 0L
            ),
            RoutePoint(
                seqIndex = 1,
                lat = 39.908722,
                lon = 116.398670,
                altitude = 44.0,
                accuracy = 6.0f,
                speedMps = 2.0f,
                bearingDeg = 0.0f,
                timestampOffsetMs = 50_000L
            ),
            RoutePoint(
                seqIndex = 2,
                lat = 39.909622,
                lon = 116.398670,
                altitude = 45.2,
                accuracy = 4.5f,
                speedMps = 1.6f,
                bearingDeg = 0.0f,
                timestampOffsetMs = 110_000L
            )
        )
        return RouteDetail(
            summary = RouteSummary(
                id = 7L,
                name = "Morning Loop & Sprint <1>",
                description = "Test route around center",
                coordSystem = CoordinateSystem.GCJ02,
                pointCount = points.size,
                totalDistanceMeters = 200.0,
                durationMs = 110_000L,
                createdAtMs = 1_700_000_000_000L,
                updatedAtMs = 1_700_000_000_000L
            ),
            points = points
        )
    }

    @Test
    fun gpxRoundTrip_preservesMetadataPointsAndOffsets() {
        val original = sampleRoute()
        val gpx = RouteSerializer.exportToGpx(original)
        assertTrue(gpx.contains("<gpx"))
        assertTrue(gpx.contains("&amp;"))

        val imported = RouteSerializer.importFromGpx(gpx)
        assertEquals(original.summary.name, imported.summary.name)
        assertEquals(original.summary.description, imported.summary.description)
        assertEquals(CoordinateSystem.GCJ02, imported.summary.coordSystem)
        assertEquals(3, imported.points.size)
        assertEquals(3, imported.summary.pointCount)
        assertEquals(110_000L, imported.summary.durationMs)
        assertTrue(imported.summary.totalDistanceMeters > 190.0)

        for (i in original.points.indices) {
            assertEquals(original.points[i].lat, imported.points[i].lat, 1e-6)
            assertEquals(original.points[i].lon, imported.points[i].lon, 1e-6)
            assertEquals(original.points[i].altitude, imported.points[i].altitude, 1e-2)
            assertEquals(original.points[i].speedMps, imported.points[i].speedMps, 1e-2f)
            assertEquals(original.points[i].timestampOffsetMs, imported.points[i].timestampOffsetMs)
        }
    }

    @Test
    fun importFromGpx_supportsMinimalRteptWithoutTimestamps() {
        val minimalGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="ExternalTool">
              <rte>
                <name>Park Walk</name>
                <rtept lat="31.230000" lon="121.470000" />
                <rtept lat="31.230900" lon="121.470000" />
              </rte>
            </gpx>
        """.trimIndent()

        val imported = RouteSerializer.importFromGpx(minimalGpx)
        assertEquals("Park Walk", imported.summary.name)
        assertEquals(CoordinateSystem.WGS84, imported.summary.coordSystem)
        assertEquals(2, imported.points.size)
        assertEquals(0L, imported.points[0].timestampOffsetMs)
        assertTrue(imported.points[1].timestampOffsetMs > 0L)
        assertTrue(imported.summary.totalDistanceMeters > 90.0)
    }

    @Test
    fun jsonRoundTrip_preservesAllFields() {
        val original = sampleRoute()
        val json = RouteSerializer.exportToJson(original)
        val imported = RouteSerializer.importFromJson(json)

        assertEquals(original.summary.name, imported.summary.name)
        assertEquals(original.summary.description, imported.summary.description)
        assertEquals(original.summary.coordSystem, imported.summary.coordSystem)
        assertEquals(original.points.size, imported.points.size)
        assertEquals(original.summary.durationMs, imported.summary.durationMs)
        assertEquals(original.points[1].speedMps, imported.points[1].speedMps, 1e-4f)
        assertEquals(original.points[2].accuracy, imported.points[2].accuracy, 1e-4f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun importFromGpx_rejectsEmptyXml() {
        RouteSerializer.importFromGpx("   ")
    }

    @Test(expected = IllegalArgumentException::class)
    fun importFromJson_rejectsEmptyPoints() {
        val emptyRoute = RouteDetail(
            summary = RouteSummary(name = "Empty"),
            points = emptyList()
        )
        RouteSerializer.importFromJson(RouteSerializer.exportToJson(emptyRoute))
    }

    @Test
    fun importFromText_parsesGpxWrappedInChatTextAndConvertsImplicitCoordSystem() {
        val wrappedGpx = """
            ${"\uFEFF"}给你发一条跑步路线，直接复制导入就行：
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="QQShare">
              <trk>
                <name>Chaoyang Run</name>
                <trkseg>
                  <trkpt lat="39.908722" lon="116.397499"><ele>40.0</ele></trkpt>
                  <trkpt lat="39.909622" lon="116.398499"><ele>41.0</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
            请查收
        """.trimIndent()

        val parsed = RouteSerializer.importFromText(
            rawText = wrappedGpx,
            fallbackName = "默认路线",
            inputCoordSystem = CoordinateSystem.GCJ02
        )

        assertEquals(ImportedFormat.GPX, parsed.format)
        assertEquals("Chaoyang Run", parsed.detail.summary.name)
        assertEquals(CoordinateSystem.WGS84, parsed.detail.summary.coordSystem)
        assertEquals(2, parsed.detail.points.size)
        val (expectedLat, expectedLon) = CoordTransform.gcj02ToWgs84(39.908722, 116.397499)
        assertEquals(expectedLat, parsed.detail.points[0].lat, 1e-6)
        assertEquals(expectedLon, parsed.detail.points[0].lon, 1e-6)
        assertTrue(parsed.detail.summary.totalDistanceMeters > 100.0)
    }

    @Test
    fun importFromText_parsesCopyRouteJsonAndNormalizesToWgs84() {
        val original = sampleRoute()
        val jsonText = RouteSerializer.exportToJson(original)

        val parsed = RouteSerializer.importFromText(jsonText)
        assertEquals(ImportedFormat.JSON, parsed.format)
        assertEquals(original.summary.name, parsed.detail.summary.name)
        assertEquals(CoordinateSystem.WGS84, parsed.detail.summary.coordSystem)
        assertEquals(3, parsed.detail.points.size)

        val (expectedLat, expectedLon) = CoordTransform.gcj02ToWgs84(39.908722, 116.397499)
        assertEquals(expectedLat, parsed.detail.points[0].lat, 1e-6)
        assertEquals(expectedLon, parsed.detail.points[0].lon, 1e-6)
    }

    @Test
    fun importFromText_parsesGeoJsonLineStringAndFeatureCollection() {
        val lineString = """
            {
              "type": "LineString",
              "coordinates": [
                [116.397499, 39.908722, 42.0],
                [116.398670, 39.908722, 43.0],
                [116.398670, 39.909622]
              ]
            }
        """.trimIndent()

        val parsedLine = RouteSerializer.importFromText(lineString, fallbackName = "自定义线段")
        assertEquals(ImportedFormat.GEOJSON, parsedLine.format)
        assertEquals("自定义线段", parsedLine.detail.summary.name)
        assertEquals(CoordinateSystem.WGS84, parsedLine.detail.summary.coordSystem)
        assertEquals(3, parsedLine.detail.points.size)
        assertEquals(39.908722, parsedLine.detail.points[0].lat, 1e-6)
        assertEquals(116.397499, parsedLine.detail.points[0].lon, 1e-6)
        assertEquals(42.0, parsedLine.detail.points[0].altitude, 1e-3)
        assertTrue(parsedLine.detail.points[1].timestampOffsetMs > 0L)
        assertTrue(parsedLine.detail.points[0].bearingDeg in 85f..95f)

        val featureCollection = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "properties": { "name": "West Lake Loop" },
                  "geometry": {
                    "type": "MultiLineString",
                    "coordinates": [
                      [
                        [120.145000, 30.245000],
                        [120.146000, 30.245000]
                      ],
                      [
                        [120.146000, 30.246000]
                      ]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsedFc = RouteSerializer.importFromText(featureCollection, fallbackName = "Fallback")
        assertEquals(ImportedFormat.GEOJSON, parsedFc.format)
        assertEquals("West Lake Loop", parsedFc.detail.summary.name)
        assertEquals(3, parsedFc.detail.points.size)
        assertEquals(30.245000, parsedFc.detail.points[0].lat, 1e-6)
        assertEquals(120.145000, parsedFc.detail.points[0].lon, 1e-6)
    }

    @Test
    fun importFromText_parsesPlainLatLonListAndAutoSwapsChinaLonLat() {
        val mixedText = """
            39.908722, 116.397499
            39.909000 116.398000
            39.909500	116.398500
            lat=39.910000, lon=116.399000
        """.trimIndent()

        val parsed = RouteSerializer.importFromText(mixedText, fallbackName = "坐标轨迹")
        assertEquals(ImportedFormat.COORD_LIST, parsed.format)
        assertEquals("坐标轨迹", parsed.detail.summary.name)
        assertEquals(CoordinateSystem.WGS84, parsed.detail.summary.coordSystem)
        assertEquals(4, parsed.detail.points.size)
        assertEquals(39.908722, parsed.detail.points[0].lat, 1e-6)
        assertEquals(116.397499, parsed.detail.points[0].lon, 1e-6)
        assertEquals(39.910000, parsed.detail.points[3].lat, 1e-6)
        assertEquals(116.399000, parsed.detail.points[3].lon, 1e-6)
        assertTrue(parsed.detail.summary.durationMs > 0L)

        // China lon,lat order separated by semicolons
        val swappedText = "116.397499, 39.908722; 116.398670, 39.909622"
        val parsedSwapped = RouteSerializer.importFromText(
            rawText = swappedText,
            fallbackName = "高德坐标",
            inputCoordSystem = CoordinateSystem.GCJ02
        )
        assertEquals(ImportedFormat.COORD_LIST, parsedSwapped.format)
        assertEquals(2, parsedSwapped.detail.points.size)
        val (expectedLat, expectedLon) = CoordTransform.gcj02ToWgs84(39.908722, 116.397499)
        assertEquals(expectedLat, parsedSwapped.detail.points[0].lat, 1e-6)
        assertEquals(expectedLon, parsedSwapped.detail.points[0].lon, 1e-6)
    }

    @Test(expected = IllegalArgumentException::class)
    fun importFromText_rejectsInvalidText() {
        RouteSerializer.importFromText("今天天气不错 95.0, 200.0")
    }
}
