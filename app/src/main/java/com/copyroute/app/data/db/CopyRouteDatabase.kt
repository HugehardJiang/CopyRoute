package com.copyroute.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RouteEntity::class,
        RoutePointEntity::class,
        SiteConfigEntity::class,
        BookmarkEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CopyRouteDatabase : RoomDatabase() {

    abstract fun routeDao(): RouteDao
    abstract fun siteConfigDao(): SiteConfigDao
    abstract fun bookmarkDao(): BookmarkDao

    companion object {
        private const val DATABASE_NAME = "copyroute.db"

        @Volatile
        private var instance: CopyRouteDatabase? = null

        fun getInstance(context: Context): CopyRouteDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CopyRouteDatabase::class.java,
                    DATABASE_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
