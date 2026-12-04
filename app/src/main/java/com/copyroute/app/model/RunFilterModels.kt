package com.copyroute.app.model

import kotlinx.serialization.Serializable

@Serializable
data class RunFilterConfig(
    val enabled: Boolean = true,
    val excludedIds: List<Int> = emptyList(),
    val minKeepPerZone: Int = 0
)

data class RunFilterCheckpoint(
    val id: Int,
    val zoneId: String,
    val zoneName: String,
    val shortName: String,
    val positionLabel: String,
    val coordLabel: String = "",
    val isDynamic: Boolean = false
)

data class RunFilterZoneGroup(
    val zoneId: String,
    val zoneName: String,
    val checkpoints: List<RunFilterCheckpoint>
)

@Serializable
data class SeenCheckpointInfo(
    val id: Int,
    val address: String = "",
    val jingwei: String = ""
)

@Serializable
data class RunFilterTelemetry(
    val activeOnPage: Boolean = false,
    val enabled: Boolean = true,
    val zoneName: String = "",
    val cutCount: Int = 0,
    val blockedCount: Int = 0,
    val lastCutAt: String = "",
    val lastSrc: String = "",
    val livePointCount: Int? = null,
    val removedIds: List<Int> = emptyList(),
    val seenPoints: List<SeenCheckpointInfo> = emptyList()
)

/**
 * Known NEU campus run-zone checkpoint catalog and helper functions for
 * ID sanitization, short display names, zone retention counts, and URL matching.
 */
object NeuRunFilterCatalog {

    private const val ZONE_HUNNAN_ID = "hunnan"
    private const val ZONE_HUNNAN_NAME = "浑南校区田径场"

    private const val ZONE_WUSI_ID = "wusi"
    private const val ZONE_WUSI_NAME = "南湖校区五四体育场"

    private const val ZONE_WUWU_ID = "wuwu"
    private const val ZONE_WUWU_NAME = "南湖校区五五体育场"

    val zones: List<RunFilterZoneGroup> = listOf(
        RunFilterZoneGroup(
            zoneId = ZONE_HUNNAN_ID,
            zoneName = ZONE_HUNNAN_NAME,
            checkpoints = listOf(
                RunFilterCheckpoint(
                    id = 4,
                    zoneId = ZONE_HUNNAN_ID,
                    zoneName = ZONE_HUNNAN_NAME,
                    shortName = "浑南·南",
                    positionLabel = "体育场南",
                    coordLabel = "41.6529, 123.4201"
                ),
                RunFilterCheckpoint(
                    id = 5,
                    zoneId = ZONE_HUNNAN_ID,
                    zoneName = ZONE_HUNNAN_NAME,
                    shortName = "浑南·东",
                    positionLabel = "体育场东",
                    coordLabel = "41.6533, 123.4207"
                ),
                RunFilterCheckpoint(
                    id = 6,
                    zoneId = ZONE_HUNNAN_ID,
                    zoneName = ZONE_HUNNAN_NAME,
                    shortName = "浑南·北",
                    positionLabel = "体育场北",
                    coordLabel = "41.6545, 123.4201"
                ),
                RunFilterCheckpoint(
                    id = 7,
                    zoneId = ZONE_HUNNAN_ID,
                    zoneName = ZONE_HUNNAN_NAME,
                    shortName = "浑南·东北",
                    positionLabel = "体育场东北",
                    coordLabel = "41.6541, 123.4207"
                )
            )
        ),
        RunFilterZoneGroup(
            zoneId = ZONE_WUSI_ID,
            zoneName = ZONE_WUSI_NAME,
            checkpoints = listOf(
                RunFilterCheckpoint(
                    id = 1,
                    zoneId = ZONE_WUSI_ID,
                    zoneName = ZONE_WUSI_NAME,
                    shortName = "南湖五四·西",
                    positionLabel = "田径场西",
                    coordLabel = "41.7670, 123.4231"
                ),
                RunFilterCheckpoint(
                    id = 2,
                    zoneId = ZONE_WUSI_ID,
                    zoneName = ZONE_WUSI_NAME,
                    shortName = "南湖五四·东南",
                    positionLabel = "田径场东南",
                    coordLabel = "41.7674, 123.4239"
                ),
                RunFilterCheckpoint(
                    id = 3,
                    zoneId = ZONE_WUSI_ID,
                    zoneName = ZONE_WUSI_NAME,
                    shortName = "南湖五四·东北",
                    positionLabel = "田径场东北",
                    coordLabel = "41.7683, 123.4240"
                ),
                RunFilterCheckpoint(
                    id = 8,
                    zoneId = ZONE_WUSI_ID,
                    zoneName = ZONE_WUSI_NAME,
                    shortName = "南湖五四·东",
                    positionLabel = "田径场东",
                    coordLabel = "41.7677, 123.4240"
                )
            )
        ),
        RunFilterZoneGroup(
            zoneId = ZONE_WUWU_ID,
            zoneName = ZONE_WUWU_NAME,
            checkpoints = listOf(
                RunFilterCheckpoint(
                    id = 9,
                    zoneId = ZONE_WUWU_ID,
                    zoneName = ZONE_WUWU_NAME,
                    shortName = "南湖五五·北",
                    positionLabel = "五五北",
                    coordLabel = "41.7662, 123.4141"
                ),
                RunFilterCheckpoint(
                    id = 10,
                    zoneId = ZONE_WUWU_ID,
                    zoneName = ZONE_WUWU_NAME,
                    shortName = "南湖五五·东北",
                    positionLabel = "五五东北",
                    coordLabel = "41.7657, 123.4147"
                ),
                RunFilterCheckpoint(
                    id = 11,
                    zoneId = ZONE_WUWU_ID,
                    zoneName = ZONE_WUWU_NAME,
                    shortName = "南湖五五·东南",
                    positionLabel = "五五东南",
                    coordLabel = "41.7650, 123.4146"
                ),
                RunFilterCheckpoint(
                    id = 12,
                    zoneId = ZONE_WUWU_ID,
                    zoneName = ZONE_WUWU_NAME,
                    shortName = "南湖五五·南",
                    positionLabel = "五五南",
                    coordLabel = "41.7646, 123.4141"
                )
            )
        )
    )

    val allKnownCheckpoints: List<RunFilterCheckpoint> = zones.flatMap { it.checkpoints }

    private val knownById: Map<Int, RunFilterCheckpoint> = allKnownCheckpoints.associateBy { it.id }

    private val AREAS = listOf(
        "浑南" to "浑南",
        "南湖五四" to "南湖五四",
        "五四" to "南湖五四",
        "南湖五五" to "南湖五五",
        "五五" to "南湖五五",
        "南湖" to "南湖"
    )

    private val DIRS = listOf("东北", "东南", "西北", "西南", "东", "南", "西", "北", "中")

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun sanitizeIds(ids: Iterable<Int>): List<Int> {
        val seen = LinkedHashSet<Int>()
        for (id in ids) {
            if (id > 0) {
                seen.add(id)
            }
        }
        return seen.toList()
    }

    fun shortNameFor(id: Int, address: String = ""): String {
        knownById[id]?.let { return it.shortName }
        val clean = address.replace(WHITESPACE_REGEX, "")
        if (clean.isEmpty()) return "点位 $id"
        val matchedArea = AREAS.firstOrNull { clean.contains(it.first) }
        val area = matchedArea?.second.orEmpty()
        val remainder = if (matchedArea != null) clean.replaceFirst(matchedArea.first, "") else clean
        val dir = DIRS.firstOrNull { remainder.contains(it) }.orEmpty()
        if (area.isNotEmpty() && dir.isNotEmpty()) {
            return "$area·$dir"
        }
        return clean
    }

    fun remainingInZone(zone: RunFilterZoneGroup, excludedIds: Collection<Int>): Int {
        val excludedSet = if (excludedIds is Set<Int>) excludedIds else excludedIds.toHashSet()
        return zone.checkpoints.count { it.id !in excludedSet }
    }

    fun underMinimumZones(
        excludedIds: Collection<Int>,
        minRecommended: Int = 2
    ): List<RunFilterZoneGroup> {
        val excludedSet = if (excludedIds is Set<Int>) excludedIds else excludedIds.toHashSet()
        return zones.filter { remainingInZone(it, excludedSet) < minRecommended }
    }

    fun isNeuRunUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.contains("bdlp_h5_fitness_test", ignoreCase = true) ||
            url.contains("tybzhtypt", ignoreCase = true)
    }
}
