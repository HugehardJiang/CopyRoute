package com.copyroute.app.data.io

import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.time.Instant
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs

enum class ImportedFormat(val label: String) {
    GPX("GPX"),
    JSON("CopyRoute JSON"),
    GEOJSON("GeoJSON"),
    COORD_LIST("坐标列表")
}

data class ParsedTextRoute(
    val format: ImportedFormat,
    val detail: RouteDetail
)

object RouteSerializer {

    private const val DEFAULT_GPX_BASE_TIME_MS = 1_700_000_000_000L
    private const val DEFAULT_SPEED_MPS = 1.5f
    private const val INVALID_TEXT_ERROR = "未能从文本中识别出有效轨迹坐标，请检查格式"

    private val numberRegex = Regex("[-+]?\\d+(?:\\.\\d+)?")
    private val leadingIndexRegex = Regex("^\\s*\\d+\\s*[.:：、)\\]]\\s+")
    private val namedLatRegex = Regex("\\blat(?:itude)?\\s*[=:]\\s*([-+]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
    private val namedLonRegex = Regex("\\b(?:lon|lng|longitude)\\s*[=:]\\s*([-+]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class RouteJsonPayload(
        val formatVersion: Int = 1,
        val route: RouteDetail
    )

    private data class ParsedRawCoord(
        val lat: Double,
        val lon: Double,
        val altitude: Double = 0.0
    )

    fun exportToGpx(route: RouteDetail): String {
        val summary = route.summary
        val baseTimeMs = if (summary.createdAtMs > 0L) summary.createdAtMs else DEFAULT_GPX_BASE_TIME_MS
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append(
            "<gpx version=\"1.1\" creator=\"CopyRoute\" " +
                "xmlns=\"http://www.topografix.com/GPX/1/1\" " +
                "xmlns:copyroute=\"https://copyroute.app/gpx/1\">\n"
        )
        sb.append("  <metadata>\n")
        sb.append("    <name>").append(escapeXml(summary.name)).append("</name>\n")
        if (summary.description.isNotBlank()) {
            sb.append("    <desc>").append(escapeXml(summary.description)).append("</desc>\n")
        }
        sb.append("    <time>").append(Instant.ofEpochMilli(baseTimeMs).toString()).append("</time>\n")
        sb.append("    <extensions>\n")
        sb.append("      <copyroute:coordSystem>").append(summary.coordSystem.name).append("</copyroute:coordSystem>\n")
        sb.append("    </extensions>\n")
        sb.append("  </metadata>\n")
        sb.append("  <trk>\n")
        sb.append("    <name>").append(escapeXml(summary.name)).append("</name>\n")
        sb.append("    <trkseg>\n")
        for (pt in route.points) {
            val latStr = String.format(Locale.US, "%.7f", pt.lat)
            val lonStr = String.format(Locale.US, "%.7f", pt.lon)
            val eleStr = String.format(Locale.US, "%.2f", pt.altitude)
            val timeStr = Instant.ofEpochMilli(baseTimeMs + pt.timestampOffsetMs).toString()
            sb.append("      <trkpt lat=\"").append(latStr).append("\" lon=\"").append(lonStr).append("\">\n")
            sb.append("        <ele>").append(eleStr).append("</ele>\n")
            sb.append("        <time>").append(timeStr).append("</time>\n")
            sb.append("        <extensions>\n")
            sb.append("          <copyroute:speed>").append(String.format(Locale.US, "%.3f", pt.speedMps)).append("</copyroute:speed>\n")
            sb.append("          <copyroute:bearing>").append(String.format(Locale.US, "%.2f", pt.bearingDeg)).append("</copyroute:bearing>\n")
            sb.append("          <copyroute:accuracy>").append(String.format(Locale.US, "%.2f", pt.accuracy)).append("</copyroute:accuracy>\n")
            sb.append("        </extensions>\n")
            sb.append("      </trkpt>\n")
        }
        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")
        return sb.toString()
    }

    fun importFromGpx(
        gpxXml: String,
        fallbackName: String = "Imported Route"
    ): RouteDetail {
        return parseGpxInternal(gpxXml, fallbackName).first
    }

    private fun parseGpxInternal(
        gpxXml: String,
        fallbackName: String
    ): Pair<RouteDetail, Boolean> {
        val trimmed = gpxXml.removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "GPX input is empty" }

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(trimmed)))
        val root = doc.documentElement
        require(root != null && root.localNameOrTagName() == "gpx") {
            "Root element must be <gpx>"
        }

        val metadataEl = root.firstChildElement("metadata")
        val trkEl = root.firstChildElement("trk")
        val rteEl = root.firstChildElement("rte")

        val parsedName = trkEl?.childText("name")
            ?: rteEl?.childText("name")
            ?: metadataEl?.childText("name")
            ?: fallbackName

        val parsedDesc = trkEl?.childText("desc")
            ?: rteEl?.childText("desc")
            ?: metadataEl?.childText("desc")
            ?: ""

        val explicitCoordSystem = metadataEl
            ?.firstChildElement("extensions")
            ?.childText("coordSystem")
            ?.let { raw -> runCatching { CoordinateSystem.valueOf(raw.trim()) }.getOrNull() }
        val coordSystem = explicitCoordSystem ?: CoordinateSystem.WGS84

        val pointElements = mutableListOf<Element>()
        val trkPts = root.getElementsByTagName("trkpt")
        for (i in 0 until trkPts.length) {
            (trkPts.item(i) as? Element)?.let { pointElements.add(it) }
        }
        if (pointElements.isEmpty()) {
            val rtePts = root.getElementsByTagName("rtept")
            for (i in 0 until rtePts.length) {
                (rtePts.item(i) as? Element)?.let { pointElements.add(it) }
            }
        }
        if (pointElements.isEmpty()) {
            val wpts = root.getElementsByTagName("wpt")
            for (i in 0 until wpts.length) {
                (wpts.item(i) as? Element)?.let { pointElements.add(it) }
            }
        }

        require(pointElements.isNotEmpty()) { "GPX contains no track, route, or waypoint points" }

        data class RawParsedPoint(
            val lat: Double,
            val lon: Double,
            val ele: Double,
            val timeMs: Long?,
            val speed: Float?,
            val bearing: Float?,
            val accuracy: Float?
        )

        val rawPoints = pointElements.mapIndexed { idx, el ->
            val lat = el.getAttribute("lat").toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid lat at point $idx")
            val lon = el.getAttribute("lon").toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid lon at point $idx")
            require(isValidLatLon(lat, lon)) { "Invalid coordinates at point $idx" }
            val ele = el.childText("ele")?.toDoubleOrNull() ?: 0.0
            val timeMs = el.childText("time")?.let { parseIsoTimeMs(it) }
            val ext = el.firstChildElement("extensions")
            val speed = ext?.childText("speed")?.toFloatOrNull()
            val bearing = ext?.childText("bearing")?.toFloatOrNull()
            val accuracy = ext?.childText("accuracy")?.toFloatOrNull()
            RawParsedPoint(lat, lon, ele, timeMs, speed, bearing, accuracy)
        }

        val firstTimestampMs = rawPoints.firstOrNull()?.timeMs
        val hasAllTimestamps = firstTimestampMs != null && rawPoints.all { it.timeMs != null }

        var cumulativeOffsetMs = 0L
        val points = mutableListOf<RoutePoint>()
        for (i in rawPoints.indices) {
            val cur = rawPoints[i]
            val offsetMs = if (hasAllTimestamps) {
                ((cur.timeMs ?: firstTimestampMs!!) - firstTimestampMs!!).coerceAtLeast(0L)
            } else if (i == 0) {
                0L
            } else {
                val prev = rawPoints[i - 1]
                val dist = GeoMath.haversineMeters(prev.lat, prev.lon, cur.lat, cur.lon)
                val segSpeed = (cur.speed ?: prev.speed ?: DEFAULT_SPEED_MPS).coerceAtLeast(0.2f)
                cumulativeOffsetMs += ((dist / segSpeed) * 1000.0).toLong()
                cumulativeOffsetMs
            }

            val computedBearing = cur.bearing ?: if (i < rawPoints.lastIndex) {
                val next = rawPoints[i + 1]
                GeoMath.bearingDegrees(cur.lat, cur.lon, next.lat, next.lon)
            } else if (i > 0) {
                val prev = rawPoints[i - 1]
                GeoMath.bearingDegrees(prev.lat, prev.lon, cur.lat, cur.lon)
            } else {
                0.0f
            }

            val computedSpeed = cur.speed ?: if (i > 0) {
                val prev = rawPoints[i - 1]
                val dtMs = (offsetMs - points[i - 1].timestampOffsetMs).coerceAtLeast(1L)
                val dist = GeoMath.haversineMeters(prev.lat, prev.lon, cur.lat, cur.lon)
                if (hasAllTimestamps && dist > 0.0) {
                    (dist / (dtMs / 1000.0)).toFloat().coerceIn(0.1f, 100.0f)
                } else {
                    DEFAULT_SPEED_MPS
                }
            } else {
                DEFAULT_SPEED_MPS
            }

            points.add(
                RoutePoint(
                    id = 0L,
                    routeId = 0L,
                    seqIndex = i,
                    lat = cur.lat,
                    lon = cur.lon,
                    altitude = cur.ele,
                    accuracy = cur.accuracy ?: 5.0f,
                    speedMps = computedSpeed,
                    bearingDeg = computedBearing,
                    timestampOffsetMs = offsetMs
                )
            )
        }

        val now = System.currentTimeMillis()
        val createdAtMs = metadataEl?.childText("time")?.let { parseIsoTimeMs(it) }
            ?: firstTimestampMs
            ?: now
        val totalDistance = GeoMath.totalDistanceMeters(points)
        val durationMs = (points.lastOrNull()?.timestampOffsetMs ?: 0L).coerceAtLeast(0L)

        val detail = RouteDetail(
            summary = RouteSummary(
                id = 0L,
                name = parsedName.trim().ifEmpty { fallbackName },
                description = parsedDesc.trim(),
                coordSystem = coordSystem,
                pointCount = points.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs,
                createdAtMs = createdAtMs,
                updatedAtMs = now
            ),
            points = points
        )
        return detail to (explicitCoordSystem != null)
    }

    fun exportToJson(route: RouteDetail): String {
        return json.encodeToString(RouteJsonPayload(route = route))
    }

    fun importFromJson(
        jsonString: String,
        fallbackName: String = "Imported Route"
    ): RouteDetail {
        val trimmed = jsonString.removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "JSON input is empty" }

        val detail = runCatching {
            json.decodeFromString<RouteJsonPayload>(trimmed).route
        }.getOrElse {
            json.decodeFromString<RouteDetail>(trimmed)
        }

        require(detail.points.isNotEmpty()) { "JSON route contains no points" }

        val normalizedPoints = detail.points.mapIndexed { idx, pt ->
            require(isValidLatLon(pt.lat, pt.lon)) { "Invalid coordinates at point $idx" }
            val bearing = if (pt.bearingDeg != 0.0f || idx >= detail.points.lastIndex) {
                pt.bearingDeg
            } else {
                val next = detail.points[idx + 1]
                GeoMath.bearingDegrees(pt.lat, pt.lon, next.lat, next.lon)
            }
            pt.copy(id = 0L, routeId = 0L, seqIndex = idx, bearingDeg = bearing)
        }
        val totalDistance = GeoMath.totalDistanceMeters(normalizedPoints)
        val durationMs = (normalizedPoints.lastOrNull()?.timestampOffsetMs ?: 0L).coerceAtLeast(0L)
        val now = System.currentTimeMillis()

        return RouteDetail(
            summary = detail.summary.copy(
                id = 0L,
                name = detail.summary.name.trim().ifEmpty { fallbackName },
                pointCount = normalizedPoints.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs,
                createdAtMs = if (detail.summary.createdAtMs > 0L) detail.summary.createdAtMs else now,
                updatedAtMs = now
            ),
            points = normalizedPoints
        )
    }

    fun importFromText(
        rawText: String,
        fallbackName: String = "粘贴导入路线",
        inputCoordSystem: CoordinateSystem = CoordinateSystem.WGS84
    ): ParsedTextRoute {
        val clean = rawText.removePrefix("\uFEFF").trim()
        require(clean.isNotEmpty()) { INVALID_TEXT_ERROR }

        val cleanFallback = fallbackName.trim().ifEmpty { "粘贴导入路线" }

        // 1. GPX XML (including QQ/WeChat chat wrappers around <?xml or <gpx ... </gpx>)
        val gpxXml = extractGpxXml(clean)
        if (gpxXml != null) {
            val (parsedDetail, hasExplicitCoord) = parseGpxInternal(gpxXml, cleanFallback)
            val sourceCoordSystem = if (hasExplicitCoord) parsedDetail.summary.coordSystem else inputCoordSystem
            val normalized = normalizeToWgs84IfNeeded(parsedDetail, sourceCoordSystem)
            require(normalized.points.isNotEmpty()) { INVALID_TEXT_ERROR }
            return ParsedTextRoute(format = ImportedFormat.GPX, detail = normalized)
        }

        // 2. JSON / GeoJSON / JSON coordinate array
        val jsonCandidate = extractJsonCandidate(clean)
        if (jsonCandidate != null) {
            parseJsonFamily(jsonCandidate, cleanFallback, inputCoordSystem)?.let { parsed ->
                return parsed
            }
        }

        // 3. Plain-text coordinate list (line-by-line or ';'-separated)
        val coordListPoints = parsePlainTextCoordList(clean)
        if (coordListPoints.isNotEmpty()) {
            val detail = buildRouteFromRawCoords(
                rawCoords = coordListPoints,
                routeName = cleanFallback,
                inputCoordSystem = inputCoordSystem
            )
            return ParsedTextRoute(format = ImportedFormat.COORD_LIST, detail = detail)
        }

        throw IllegalArgumentException(INVALID_TEXT_ERROR)
    }

    private fun extractGpxXml(text: String): String? {
        val gpxOpenIdx = text.indexOf("<gpx", ignoreCase = true)
        val xmlDeclIdx = text.indexOf("<?xml", ignoreCase = true)
        if (gpxOpenIdx < 0 && xmlDeclIdx < 0) return null

        val gpxCloseIdx = text.lastIndexOf("</gpx>", ignoreCase = true)
        if (gpxOpenIdx < 0 || gpxCloseIdx <= gpxOpenIdx) return null

        val startIdx = if (xmlDeclIdx in 0 until gpxOpenIdx) xmlDeclIdx else gpxOpenIdx
        return text.substring(startIdx, gpxCloseIdx + "</gpx>".length)
    }

    private fun extractJsonCandidate(text: String): String? {
        if (text.startsWith("{") || text.startsWith("[")) return text
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return text.substring(firstBrace, lastBrace + 1)
        }
        val firstBracket = text.indexOf('[')
        val lastBracket = text.lastIndexOf(']')
        if (firstBracket >= 0 && lastBracket > firstBracket) {
            return text.substring(firstBracket, lastBracket + 1)
        }
        return null
    }

    private fun parseJsonFamily(
        jsonCandidate: String,
        fallbackName: String,
        inputCoordSystem: CoordinateSystem
    ): ParsedTextRoute? {
        // 2a. CopyRoute JSON
        val copyRouteDetail = runCatching { importFromJson(jsonCandidate, fallbackName) }.getOrNull()
        if (copyRouteDetail != null) {
            val hasExplicitSummaryCoord = hasExplicitCoordSystemInJson(jsonCandidate)
            val sourceCoordSystem = if (hasExplicitSummaryCoord) {
                copyRouteDetail.summary.coordSystem
            } else {
                inputCoordSystem
            }
            val normalized = normalizeToWgs84IfNeeded(copyRouteDetail, sourceCoordSystem)
            return ParsedTextRoute(format = ImportedFormat.JSON, detail = normalized)
        }

        // Parse generic JSON tree for GeoJSON or JSON coordinate arrays
        val element = runCatching { json.parseToJsonElement(jsonCandidate) }.getOrNull() ?: return null

        // 2b. GeoJSON
        if (element is JsonObject) {
            parseGeoJson(element, fallbackName, inputCoordSystem)?.let { geoDetail ->
                return ParsedTextRoute(format = ImportedFormat.GEOJSON, detail = geoDetail)
            }
        }

        // 2c. Plain JSON array of {lat, lon} / {latitude, longitude} or [a, b]
        if (element is JsonArray) {
            val rawCoords = parsePlainJsonCoordArray(element)
            if (rawCoords.isNotEmpty()) {
                val detail = buildRouteFromRawCoords(
                    rawCoords = rawCoords,
                    routeName = fallbackName,
                    inputCoordSystem = inputCoordSystem
                )
                return ParsedTextRoute(format = ImportedFormat.COORD_LIST, detail = detail)
            }
        }

        return null
    }

    private fun hasExplicitCoordSystemInJson(jsonCandidate: String): Boolean {
        val root = runCatching { json.parseToJsonElement(jsonCandidate) as? JsonObject }.getOrNull()
            ?: return false
        val summaryObj = (root["route"] as? JsonObject)?.get("summary") as? JsonObject
            ?: root["summary"] as? JsonObject
            ?: return false
        return summaryObj.containsKey("coordSystem")
    }

    private fun parseGeoJson(
        root: JsonObject,
        fallbackName: String,
        inputCoordSystem: CoordinateSystem
    ): RouteDetail? {
        val type = root["type"]?.jsonStringOrNull() ?: return null
        val extractedName = extractGeoJsonName(root)
        val coords = mutableListOf<ParsedRawCoord>()
        var firstFeatureName: String? = null

        fun collectGeometry(obj: JsonObject) {
            when (obj["type"]?.jsonStringOrNull()) {
                "LineString" -> {
                    val arr = obj["coordinates"] as? JsonArray ?: return
                    arr.forEach { item ->
                        parseGeoJsonPosition(item)?.let { coords.add(it) }
                    }
                }
                "MultiLineString" -> {
                    val lines = obj["coordinates"] as? JsonArray ?: return
                    lines.forEach { lineEl ->
                        val lineArr = lineEl as? JsonArray ?: return@forEach
                        lineArr.forEach { item ->
                            parseGeoJsonPosition(item)?.let { coords.add(it) }
                        }
                    }
                }
                "Point" -> {
                    parseGeoJsonPosition(obj["coordinates"])?.let { coords.add(it) }
                }
                "MultiPoint" -> {
                    val pts = obj["coordinates"] as? JsonArray ?: return
                    pts.forEach { item ->
                        parseGeoJsonPosition(item)?.let { coords.add(it) }
                    }
                }
                "GeometryCollection" -> {
                    val geometries = obj["geometries"] as? JsonArray ?: return
                    geometries.forEach { geomEl ->
                        (geomEl as? JsonObject)?.let { collectGeometry(it) }
                    }
                }
            }
        }

        when (type) {
            "FeatureCollection" -> {
                val features = root["features"] as? JsonArray ?: return null
                features.forEach { featureEl ->
                    val featureObj = featureEl as? JsonObject ?: return@forEach
                    if (firstFeatureName == null) {
                        firstFeatureName = extractGeoJsonName(featureObj)
                    }
                    val geometry = featureObj["geometry"] as? JsonObject ?: return@forEach
                    collectGeometry(geometry)
                }
            }
            "Feature" -> {
                val geometry = root["geometry"] as? JsonObject ?: return null
                if (firstFeatureName == null) {
                    firstFeatureName = extractGeoJsonName(geometry)
                }
                collectGeometry(geometry)
            }
            "LineString", "MultiLineString", "GeometryCollection", "Point", "MultiPoint" -> {
                collectGeometry(root)
            }
            else -> return null
        }

        if (coords.isEmpty()) return null

        val routeName = extractedName
            ?: firstFeatureName
            ?: fallbackName

        return buildRouteFromRawCoords(
            rawCoords = coords,
            routeName = routeName,
            inputCoordSystem = inputCoordSystem
        )
    }

    private fun extractGeoJsonName(obj: JsonObject): String? {
        val props = obj["properties"] as? JsonObject
        val propName = props?.get("name")?.jsonStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        if (propName != null) return propName
        return obj["name"]?.jsonStringOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseGeoJsonPosition(element: JsonElement?): ParsedRawCoord? {
        val arr = element as? JsonArray ?: return null
        if (arr.size < 2) return null
        val lon = arr[0].jsonDoubleOrNull() ?: return null
        val lat = arr[1].jsonDoubleOrNull() ?: return null
        if (!isValidLatLon(lat, lon)) return null
        val alt = if (arr.size >= 3) arr[2].jsonDoubleOrNull() ?: 0.0 else 0.0
        return ParsedRawCoord(lat = lat, lon = lon, altitude = alt)
    }

    private fun parsePlainJsonCoordArray(array: JsonArray): List<ParsedRawCoord> {
        val coords = mutableListOf<ParsedRawCoord>()
        for (item in array) {
            when (item) {
                is JsonObject -> {
                    val lat = (item["lat"] ?: item["latitude"])?.jsonDoubleOrNull()
                    val lon = (item["lon"] ?: item["lng"] ?: item["longitude"])?.jsonDoubleOrNull()
                    if (lat != null && lon != null && isValidLatLon(lat, lon)) {
                        val alt = (item["alt"] ?: item["altitude"] ?: item["ele"])?.jsonDoubleOrNull() ?: 0.0
                        coords.add(ParsedRawCoord(lat = lat, lon = lon, altitude = alt))
                    }
                }
                is JsonArray -> {
                    if (item.size >= 2) {
                        val a = item[0].jsonDoubleOrNull()
                        val b = item[1].jsonDoubleOrNull()
                        if (a != null && b != null) {
                            val alt = if (item.size >= 3) item[2].jsonDoubleOrNull() ?: 0.0 else 0.0
                            resolveLatLonPair(a, b, alt)?.let { coords.add(it) }
                        }
                    }
                }
                else -> Unit
            }
        }
        return coords
    }

    private fun parsePlainTextCoordList(text: String): List<ParsedRawCoord> {
        val segments = text.split(Regex("[\\r\\n;；]+"))
        val coords = mutableListOf<ParsedRawCoord>()

        for (rawSegment in segments) {
            val line = rawSegment.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue

            val latMatch = namedLatRegex.find(line)
            val lonMatch = namedLonRegex.find(line)
            if (latMatch != null && lonMatch != null) {
                val lat = latMatch.groupValues[1].toDoubleOrNull()
                val lon = lonMatch.groupValues[1].toDoubleOrNull()
                if (lat != null && lon != null && isValidLatLon(lat, lon)) {
                    coords.add(ParsedRawCoord(lat = lat, lon = lon))
                    continue
                }
            }

            val withoutLeadingIndex = line.replace(leadingIndexRegex, "")
            val nums = numberRegex.findAll(withoutLeadingIndex)
                .mapNotNull { it.value.toDoubleOrNull() }
                .toList()
            if (nums.size < 2) continue

            val a = nums[0]
            val b = nums[1]
            val alt = if (nums.size == 3) nums[2] else 0.0
            resolveLatLonPair(a, b, alt)?.let { coords.add(it) }
        }

        return coords
    }

    private fun resolveLatLonPair(a: Double, b: Double, altitude: Double = 0.0): ParsedRawCoord? {
        if (!a.isFinite() || !b.isFinite()) return null
        val (lat, lon) = if (abs(a) > 60.0 && abs(b) <= 60.0) {
            b to a
        } else {
            a to b
        }
        if (!isValidLatLon(lat, lon)) return null
        return ParsedRawCoord(lat = lat, lon = lon, altitude = altitude)
    }

    private fun buildRouteFromRawCoords(
        rawCoords: List<ParsedRawCoord>,
        routeName: String,
        inputCoordSystem: CoordinateSystem
    ): RouteDetail {
        require(rawCoords.isNotEmpty()) { INVALID_TEXT_ERROR }

        val wgsCoords = rawCoords.map { raw ->
            val (wgsLat, wgsLon) = if (inputCoordSystem != CoordinateSystem.WGS84) {
                CoordTransform.convert(raw.lat, raw.lon, inputCoordSystem, CoordinateSystem.WGS84)
            } else {
                raw.lat to raw.lon
            }
            raw.copy(lat = wgsLat, lon = wgsLon)
        }

        var cumulativeOffsetMs = 0L
        val points = ArrayList<RoutePoint>(wgsCoords.size)
        for (i in wgsCoords.indices) {
            val cur = wgsCoords[i]
            if (i > 0) {
                val prev = wgsCoords[i - 1]
                val dist = GeoMath.haversineMeters(prev.lat, prev.lon, cur.lat, cur.lon)
                cumulativeOffsetMs += ((dist / DEFAULT_SPEED_MPS) * 1000.0).toLong()
            }
            val bearing = if (i < wgsCoords.lastIndex) {
                val next = wgsCoords[i + 1]
                GeoMath.bearingDegrees(cur.lat, cur.lon, next.lat, next.lon)
            } else if (i > 0) {
                val prev = wgsCoords[i - 1]
                GeoMath.bearingDegrees(prev.lat, prev.lon, cur.lat, cur.lon)
            } else {
                0.0f
            }
            points.add(
                RoutePoint(
                    id = 0L,
                    routeId = 0L,
                    seqIndex = i,
                    lat = cur.lat,
                    lon = cur.lon,
                    altitude = cur.altitude,
                    accuracy = 5.0f,
                    speedMps = DEFAULT_SPEED_MPS,
                    bearingDeg = bearing,
                    timestampOffsetMs = cumulativeOffsetMs
                )
            )
        }

        val now = System.currentTimeMillis()
        val totalDistance = GeoMath.totalDistanceMeters(points)
        val durationMs = (points.lastOrNull()?.timestampOffsetMs ?: 0L).coerceAtLeast(0L)

        return RouteDetail(
            summary = RouteSummary(
                id = 0L,
                name = routeName.trim().ifEmpty { "粘贴导入路线" },
                description = "",
                coordSystem = CoordinateSystem.WGS84,
                pointCount = points.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs,
                createdAtMs = now,
                updatedAtMs = now
            ),
            points = points
        )
    }

    private fun normalizeToWgs84IfNeeded(
        detail: RouteDetail,
        sourceCoordSystem: CoordinateSystem
    ): RouteDetail {
        if (sourceCoordSystem == CoordinateSystem.WGS84 && detail.summary.coordSystem == CoordinateSystem.WGS84) {
            return detail
        }

        val convertedRaw = detail.points.mapIndexed { idx, pt ->
            val (wgsLat, wgsLon) = if (sourceCoordSystem != CoordinateSystem.WGS84) {
                CoordTransform.convert(pt.lat, pt.lon, sourceCoordSystem, CoordinateSystem.WGS84)
            } else {
                pt.lat to pt.lon
            }
            pt.copy(id = 0L, routeId = 0L, seqIndex = idx, lat = wgsLat, lon = wgsLon)
        }

        val finalPoints = convertedRaw.mapIndexed { idx, pt ->
            val bearing = if (idx < convertedRaw.lastIndex) {
                val next = convertedRaw[idx + 1]
                GeoMath.bearingDegrees(pt.lat, pt.lon, next.lat, next.lon)
            } else if (idx > 0) {
                val prev = convertedRaw[idx - 1]
                GeoMath.bearingDegrees(prev.lat, prev.lon, pt.lat, pt.lon)
            } else {
                0.0f
            }
            pt.copy(bearingDeg = bearing)
        }

        val totalDistance = GeoMath.totalDistanceMeters(finalPoints)
        val durationMs = (finalPoints.lastOrNull()?.timestampOffsetMs ?: 0L).coerceAtLeast(0L)

        return RouteDetail(
            summary = detail.summary.copy(
                id = 0L,
                coordSystem = CoordinateSystem.WGS84,
                pointCount = finalPoints.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs
            ),
            points = finalPoints
        )
    }

    private fun isValidLatLon(lat: Double, lon: Double): Boolean {
        return lat.isFinite() && lon.isFinite() && abs(lat) <= 90.0 && abs(lon) <= 180.0
    }

    private fun JsonElement.jsonStringOrNull(): String? {
        val primitive = this as? JsonPrimitive ?: return null
        return if (primitive.isString) primitive.content else null
    }

    private fun JsonElement.jsonDoubleOrNull(): Double? {
        return (this as? JsonPrimitive)?.doubleOrNull
    }

    private fun parseIsoTimeMs(raw: String): Long? {
        return runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()
    }

    private fun escapeXml(value: String): String {
        return buildString(value.length) {
            for (ch in value) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }

    private fun Node.localNameOrTagName(): String {
        return localName ?: nodeName.substringAfter(':')
    }

    private fun Element.firstChildElement(name: String): Element? {
        val children = childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element && node.localNameOrTagName() == name) {
                return node
            }
        }
        return null
    }

    private fun Element.childText(name: String): String? {
        return firstChildElement(name)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }
}
