package com.copyroute.app.ui.map

import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.model.CoordinateSystem
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex

enum class MapTileSourceOption(
    val id: String,
    val label: String,
    val usesGcj02: Boolean
) {
    GAODE_STANDARD("GAODE_STANDARD", "高德标准", usesGcj02 = true),
    GAODE_SATELLITE("GAODE_SATELLITE", "高德卫星", usesGcj02 = true),
    OSM_STANDARD("OSM_STANDARD", "OpenStreetMap", usesGcj02 = false),
    CARTO_LIGHT("CARTO_LIGHT", "Carto Light", usesGcj02 = false);

    val mapCoordSystem: CoordinateSystem
        get() = if (usesGcj02) CoordinateSystem.GCJ02 else CoordinateSystem.WGS84

    companion object {
        fun fromId(id: String?): MapTileSourceOption {
            return entries.firstOrNull { it.id == id } ?: GAODE_STANDARD
        }
    }
}

object CopyRouteTileSources {

    private val gaodeStandard: OnlineTileSourceBase = object : XYTileSource(
        "GaodeStandard",
        3,
        18,
        256,
        ".png",
        arrayOf(
            "https://webrd01.is.autonavi.com/appmaptile",
            "https://webrd02.is.autonavi.com/appmaptile",
            "https://webrd03.is.autonavi.com/appmaptile",
            "https://webrd04.is.autonavi.com/appmaptile"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "$baseUrl?lang=zh_cn&size=1&scale=1&style=8&x=$x&y=$y&z=$z"
        }
    }

    private val gaodeSatellite: OnlineTileSourceBase = object : XYTileSource(
        "GaodeSatellite",
        3,
        18,
        256,
        ".jpg",
        arrayOf(
            "https://webst01.is.autonavi.com/appmaptile",
            "https://webst02.is.autonavi.com/appmaptile",
            "https://webst03.is.autonavi.com/appmaptile",
            "https://webst04.is.autonavi.com/appmaptile"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "$baseUrl?style=6&x=$x&y=$y&z=$z"
        }
    }

    private val cartoLight: OnlineTileSourceBase = object : XYTileSource(
        "CartoLight",
        1,
        19,
        256,
        ".png",
        arrayOf(
            "https://a.basemaps.cartocdn.com/light_all/",
            "https://b.basemaps.cartocdn.com/light_all/",
            "https://c.basemaps.cartocdn.com/light_all/",
            "https://d.basemaps.cartocdn.com/light_all/"
        )
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return "$baseUrl$z/$x/$y.png"
        }
    }

    fun resolveTileSource(option: MapTileSourceOption): OnlineTileSourceBase {
        return when (option) {
            MapTileSourceOption.GAODE_STANDARD -> gaodeStandard
            MapTileSourceOption.GAODE_SATELLITE -> gaodeSatellite
            MapTileSourceOption.OSM_STANDARD -> TileSourceFactory.MAPNIK
            MapTileSourceOption.CARTO_LIGHT -> cartoLight
        }
    }

    fun wgs84ToMapGeoPoint(wgsLat: Double, wgsLon: Double, option: MapTileSourceOption): GeoPoint {
        return if (option.usesGcj02) {
            val (gcjLat, gcjLon) = CoordTransform.wgs84ToGcj02(wgsLat, wgsLon)
            GeoPoint(gcjLat, gcjLon)
        } else {
            GeoPoint(wgsLat, wgsLon)
        }
    }

    fun mapGeoPointToWgs84(point: GeoPoint, option: MapTileSourceOption): Pair<Double, Double> {
        return if (option.usesGcj02) {
            CoordTransform.gcj02ToWgs84(point.latitude, point.longitude)
        } else {
            point.latitude to point.longitude
        }
    }
}
