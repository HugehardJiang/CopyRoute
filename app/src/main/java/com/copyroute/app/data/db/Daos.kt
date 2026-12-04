package com.copyroute.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RouteDao {

    @Query("SELECT * FROM routes ORDER BY updatedAtMs DESC, id DESC")
    fun observeAllRoutes(): Flow<List<RouteEntity>>

    @Query("SELECT * FROM routes ORDER BY updatedAtMs DESC, id DESC")
    suspend fun getAllRoutes(): List<RouteEntity>

    @Query("SELECT * FROM routes WHERE id = :id")
    suspend fun getRouteById(id: Long): RouteEntity?

    @Query("SELECT * FROM routes WHERE id = :id")
    fun observeRouteById(id: Long): Flow<RouteEntity?>

    @Query("SELECT * FROM route_points WHERE routeId = :routeId ORDER BY seqIndex ASC")
    suspend fun getPointsForRoute(routeId: Long): List<RoutePointEntity>

    @Query("SELECT * FROM route_points WHERE routeId = :routeId ORDER BY seqIndex ASC")
    fun observePointsForRoute(routeId: Long): Flow<List<RoutePointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoute(route: RouteEntity): Long

    @Update
    suspend fun updateRoute(route: RouteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<RoutePointEntity>)

    @Query("DELETE FROM route_points WHERE routeId = :routeId")
    suspend fun deletePointsForRoute(routeId: Long)

    @Query("DELETE FROM routes WHERE id = :routeId")
    suspend fun deleteRouteById(routeId: Long)

    @Transaction
    suspend fun insertRouteWithPoints(
        route: RouteEntity,
        points: List<RoutePointEntity>
    ): Long {
        val routeId = insertRoute(route)
        if (points.isNotEmpty()) {
            insertPoints(points.mapIndexed { idx, pt -> pt.copy(id = 0L, routeId = routeId, seqIndex = idx) })
        }
        return routeId
    }

    @Transaction
    suspend fun replaceRouteWithPoints(
        route: RouteEntity,
        points: List<RoutePointEntity>
    ) {
        updateRoute(route)
        deletePointsForRoute(route.id)
        if (points.isNotEmpty()) {
            insertPoints(points.mapIndexed { idx, pt -> pt.copy(id = 0L, routeId = route.id, seqIndex = idx) })
        }
    }
}

@Dao
interface SiteConfigDao {

    @Query("SELECT * FROM site_configs ORDER BY host ASC")
    fun observeAll(): Flow<List<SiteConfigEntity>>

    @Query("SELECT * FROM site_configs WHERE host = :host")
    suspend fun getByHost(host: String): SiteConfigEntity?

    @Query("SELECT * FROM site_configs WHERE host = :host")
    fun observeByHost(host: String): Flow<SiteConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SiteConfigEntity)

    @Query("DELETE FROM site_configs WHERE host = :host")
    suspend fun deleteByHost(host: String)
}

@Dao
interface BookmarkDao {

    @Query("SELECT * FROM bookmarks ORDER BY createdAtMs DESC, id DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAtMs DESC, id DESC")
    suspend fun getAll(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
