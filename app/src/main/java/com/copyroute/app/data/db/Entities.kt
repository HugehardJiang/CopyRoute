package com.copyroute.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.copyroute.app.model.BookmarkItem
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.RoutePoint
import com.copyroute.app.model.RouteSummary
import com.copyroute.app.model.SiteConfig

@Entity(tableName = "routes")
data class RouteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val description: String = "",
    val coordSystem: String = CoordinateSystem.WGS84.name,
    val pointCount: Int = 0,
    val totalDistanceMeters: Double = 0.0,
    val durationMs: Long = 0L,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

@Entity(
    tableName = "route_points",
    foreignKeys = [
        ForeignKey(
            entity = RouteEntity::class,
            parentColumns = ["id"],
            childColumns = ["routeId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["routeId", "seqIndex"])]
)
data class RoutePointEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val routeId: Long,
    val seqIndex: Int,
    val lat: Double,
    val lon: Double,
    val altitude: Double = 0.0,
    val accuracy: Float = 5.0f,
    val speedMps: Float = 1.5f,
    val bearingDeg: Float = 0.0f,
    val timestampOffsetMs: Long = 0L
)

@Entity(tableName = "site_configs")
data class SiteConfigEntity(
    @PrimaryKey
    val host: String,
    val spoofEnabled: Boolean = true,
    val outputCoordSystem: String = CoordinateSystem.GCJ02.name,
    val injectSensorMock: Boolean = true,
    val injectUaOverride: Boolean = false,
    val customUserAgent: String = "",
    val notes: String = "",
    val updatedAtMs: Long = 0L
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val url: String,
    val createdAtMs: Long = 0L
)

fun RouteEntity.toModel(): RouteSummary = RouteSummary(
    id = id,
    name = name,
    description = description,
    coordSystem = runCatching { CoordinateSystem.valueOf(coordSystem) }
        .getOrDefault(CoordinateSystem.WGS84),
    pointCount = pointCount,
    totalDistanceMeters = totalDistanceMeters,
    durationMs = durationMs,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

fun RoutePointEntity.toModel(): RoutePoint = RoutePoint(
    id = id,
    routeId = routeId,
    seqIndex = seqIndex,
    lat = lat,
    lon = lon,
    altitude = altitude,
    accuracy = accuracy,
    speedMps = speedMps,
    bearingDeg = bearingDeg,
    timestampOffsetMs = timestampOffsetMs
)

fun RoutePoint.toEntity(routeId: Long, seqIndex: Int): RoutePointEntity = RoutePointEntity(
    id = 0L,
    routeId = routeId,
    seqIndex = seqIndex,
    lat = lat,
    lon = lon,
    altitude = altitude,
    accuracy = accuracy,
    speedMps = speedMps,
    bearingDeg = bearingDeg,
    timestampOffsetMs = timestampOffsetMs
)

fun SiteConfigEntity.toModel(): SiteConfig = SiteConfig(
    host = host,
    spoofEnabled = spoofEnabled,
    outputCoordSystem = runCatching { CoordinateSystem.valueOf(outputCoordSystem) }
        .getOrDefault(CoordinateSystem.GCJ02),
    injectSensorMock = injectSensorMock,
    injectUaOverride = injectUaOverride,
    customUserAgent = customUserAgent,
    notes = notes,
    updatedAtMs = updatedAtMs
)

fun SiteConfig.toEntity(): SiteConfigEntity = SiteConfigEntity(
    host = host.trim().lowercase(),
    spoofEnabled = spoofEnabled,
    outputCoordSystem = outputCoordSystem.name,
    injectSensorMock = injectSensorMock,
    injectUaOverride = injectUaOverride,
    customUserAgent = customUserAgent,
    notes = notes,
    updatedAtMs = updatedAtMs
)

fun BookmarkEntity.toModel(): BookmarkItem = BookmarkItem(
    id = id,
    title = title,
    url = url,
    createdAtMs = createdAtMs
)
