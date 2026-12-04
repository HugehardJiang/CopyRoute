package com.copyroute.app.data

import com.copyroute.app.data.db.BookmarkEntity
import com.copyroute.app.data.db.CopyRouteDatabase
import com.copyroute.app.data.db.RouteEntity
import com.copyroute.app.data.db.toEntity
import com.copyroute.app.data.db.toModel
import com.copyroute.app.geo.GeoMath
import com.copyroute.app.model.BookmarkItem
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RouteDetail
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.SiteConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.Locale

class RouteRepository(
    private val db: CopyRouteDatabase
) {
    private val routeDao = db.routeDao()
    private val siteConfigDao = db.siteConfigDao()
    private val bookmarkDao = db.bookmarkDao()

    val routes: Flow<List<RouteSummary>> =
        routeDao.observeAllRoutes().map { list -> list.map { it.toModel() } }

    val siteConfigs: Flow<List<SiteConfig>> =
        siteConfigDao.observeAll().map { list -> list.map { it.toModel() } }

    val bookmarks: Flow<List<BookmarkItem>> =
        bookmarkDao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun getAllRoutes(): List<RouteSummary> {
        return routeDao.getAllRoutes().map { it.toModel() }
    }

    suspend fun getRouteDetail(routeId: Long): RouteDetail? {
        val route = routeDao.getRouteById(routeId) ?: return null
        val points = routeDao.getPointsForRoute(routeId).map { it.toModel() }
        return RouteDetail(summary = route.toModel(), points = points)
    }

    fun observeRouteDetail(routeId: Long): Flow<RouteDetail?> {
        return combine(
            routeDao.observeRouteById(routeId),
            routeDao.observePointsForRoute(routeId)
        ) { route, points ->
            route?.let {
                RouteDetail(
                    summary = it.toModel(),
                    points = points.map { pt -> pt.toModel() }
                )
            }
        }
    }

    suspend fun saveRoute(
        name: String,
        points: List<RoutePoint>,
        description: String = "",
        coordSystem: CoordinateSystem = CoordinateSystem.WGS84,
        existingId: Long? = null
    ): Long {
        val now = System.currentTimeMillis()
        val normalizedPoints = points.mapIndexed { idx, pt ->
            val bearing = if (pt.bearingDeg != 0.0f || idx >= points.lastIndex) {
                pt.bearingDeg
            } else {
                val next = points[idx + 1]
                GeoMath.bearingDegrees(pt.lat, pt.lon, next.lat, next.lon)
            }
            pt.copy(seqIndex = idx, bearingDeg = bearing)
        }
        val totalDistance = GeoMath.totalDistanceMeters(normalizedPoints)
        val durationMs = (normalizedPoints.lastOrNull()?.timestampOffsetMs ?: 0L).coerceAtLeast(0L)

        val existing = existingId?.takeIf { it > 0L }?.let { routeDao.getRouteById(it) }
        return if (existing != null) {
            val updated = existing.copy(
                name = name.trim().ifEmpty { existing.name },
                description = description,
                coordSystem = coordSystem.name,
                pointCount = normalizedPoints.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs,
                updatedAtMs = now
            )
            routeDao.replaceRouteWithPoints(
                route = updated,
                points = normalizedPoints.mapIndexed { idx, pt -> pt.toEntity(existing.id, idx) }
            )
            existing.id
        } else {
            val entity = RouteEntity(
                name = name.trim().ifEmpty { "Route" },
                description = description,
                coordSystem = coordSystem.name,
                pointCount = normalizedPoints.size,
                totalDistanceMeters = totalDistance,
                durationMs = durationMs,
                createdAtMs = now,
                updatedAtMs = now
            )
            routeDao.insertRouteWithPoints(
                route = entity,
                points = normalizedPoints.mapIndexed { idx, pt -> pt.toEntity(0L, idx) }
            )
        }
    }

    suspend fun saveRouteDetail(detail: RouteDetail): Long {
        return saveRoute(
            name = detail.summary.name,
            points = detail.points,
            description = detail.summary.description,
            coordSystem = detail.summary.coordSystem,
            existingId = detail.summary.id.takeIf { it > 0L }
        )
    }

    suspend fun renameRoute(routeId: Long, newName: String) {
        val existing = routeDao.getRouteById(routeId) ?: return
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        routeDao.updateRoute(existing.copy(name = trimmed, updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun deleteRoute(routeId: Long) {
        routeDao.deleteRouteById(routeId)
    }

    suspend fun duplicateRoute(routeId: Long, newName: String): Long? {
        val original = getRouteDetail(routeId) ?: return null
        return saveRoute(
            name = newName.trim().ifEmpty { "${original.summary.name} (Copy)" },
            points = original.points,
            description = original.summary.description,
            coordSystem = original.summary.coordSystem,
            existingId = null
        )
    }

    suspend fun getSiteConfig(host: String): SiteConfig? {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return null
        return siteConfigDao.getByHost(normalized)?.toModel()
    }

    fun observeSiteConfig(host: String): Flow<SiteConfig?> {
        val normalized = normalizeHost(host)
        return siteConfigDao.observeByHost(normalized).map { it?.toModel() }
    }

    suspend fun getEffectiveSiteConfig(
        host: String,
        fallbackCoordSystem: CoordinateSystem = CoordinateSystem.WGS84
    ): SiteConfig {
        val normalized = normalizeHost(host)
        if (normalized.isNotEmpty()) {
            siteConfigDao.getByHost(normalized)?.toModel()?.let { return it }
        }
        return defaultSiteConfigFor(normalized, fallbackCoordSystem)
    }

    suspend fun saveSiteConfig(config: SiteConfig) {
        val normalized = normalizeHost(config.host)
        if (normalized.isEmpty()) return
        val updated = config.copy(
            host = normalized,
            updatedAtMs = System.currentTimeMillis()
        )
        siteConfigDao.upsert(updated.toEntity())
    }

    suspend fun deleteSiteConfig(host: String) {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return
        siteConfigDao.deleteByHost(normalized)
    }

    suspend fun addBookmark(title: String, url: String): Long {
        val now = System.currentTimeMillis()
        return bookmarkDao.insert(
            BookmarkEntity(
                title = title.trim().ifEmpty { url },
                url = url.trim(),
                createdAtMs = now
            )
        )
    }

    suspend fun deleteBookmark(id: Long) {
        bookmarkDao.deleteById(id)
    }

    companion object {
        fun normalizeHost(host: String): String {
            return host.trim().lowercase(Locale.US)
        }

        fun defaultSiteConfigFor(
            host: String,
            fallbackCoordSystem: CoordinateSystem = CoordinateSystem.WGS84
        ): SiteConfig {
            val h = normalizeHost(host)
            return SiteConfig(
                host = h,
                spoofEnabled = true,
                outputCoordSystem = fallbackCoordSystem,
                injectSensorMock = true,
                injectUaOverride = false,
                customUserAgent = "",
                notes = "",
                updatedAtMs = 0L
            )
        }
    }
}
