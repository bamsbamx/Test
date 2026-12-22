package com.trailbook

import com.trailbook.app.ui.map.ElevationGrid
import com.trailbook.app.ui.map.markersGeoJson
import com.trailbook.app.ui.map.pointGeoJson
import com.trailbook.app.ui.map.routesGeoJson
import com.trailbook.app.ui.map.trailbookBaseStyle
import com.trailbook.app.ui.map.tracksGeoJson
import com.trailbook.core.model.Marker
import com.trailbook.core.model.Route
import com.trailbook.core.model.RoutePoint
import com.trailbook.core.model.Track
import com.trailbook.core.model.TrackPoint
import com.trailbook.core.prefs.MapStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.long
import kotlinx.serialization.json.int
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapLibreHelpersTest {

    private val track = Track(
        id = "t1",
        name = "Hike",
        points = listOf(
            TrackPoint(47.0, 8.0, 500.0, 1L),
            TrackPoint(47.1, 8.1, 600.0, 2L),
        ),
        createdAt = 1L,
    )

    private val route = Route(
        id = "r1",
        name = "Route",
        points = listOf(
            RoutePoint(46.0, 7.0, 400.0),
            RoutePoint(46.1, 7.1, 500.0),
        ),
        createdAt = 1L,
    )

    private val marker = Marker(
        id = "m1", name = "Summit", latitude = 47.2, longitude = 8.2,
        createdAt = 1L,
    )

    private fun parse(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun trackGeoJsonHasLineStringInLonLatOrder() {
        val root = parse(tracksGeoJson(listOf(track)))
        assertEquals("FeatureCollection", root["type"]?.toString()?.trim('"'))
        val feature = root["features"]!!.jsonArray[0].jsonObject
        val geometry = feature["geometry"]!!.jsonObject
        assertEquals("LineString", geometry["type"]?.toString()?.trim('"'))
        val first = geometry["coordinates"]!!.jsonArray[0].jsonArray
        assertEquals(8.0, first[0].toString().toDouble())
        assertEquals(47.0, first[1].toString().toDouble())
    }

    @Test
    fun routeGeoJsonSkipsEmptyRoutes() {
        val empty = route.copy(points = emptyList())
        val root = parse(routesGeoJson(listOf(empty)))
        assertEquals(0, root["features"]!!.jsonArray.size)
    }

    @Test
    fun markersGeoJsonHasPointFeatures() {
        val root = parse(markersGeoJson(listOf(marker)))
        val feature = root["features"]!!.jsonArray[0].jsonObject
        val geometry = feature["geometry"]!!.jsonObject
        assertEquals("Point", geometry["type"]?.toString()?.trim('"'))
        val coordinates = geometry["coordinates"]!!.jsonArray
        assertEquals(8.2, coordinates[0].toString().toDouble())
        assertEquals(47.2, coordinates[1].toString().toDouble())
        assertEquals("Summit", feature["properties"]!!.jsonObject["name"]?.toString()?.trim('"'))
    }

    @Test
    fun pointGeoJsonIsEmptyForNullPoint() {
        val root = parse(pointGeoJson(null))
        assertEquals(0, root["features"]!!.jsonArray.size)
    }

    @Test
    fun baseStyleIsRasterStyleWithStyleUrl() {
        for (style in MapStyle.entries) {
            val json = trailbookBaseStyle(style).json
            val root = parse(json)
            assertEquals(8, root["version"]!!.toString().toInt())
            val sources = root["sources"]!!.jsonObject
            val raster = sources["raster"]!!.jsonObject
            assertEquals("raster", raster["type"]?.toString()?.trim('"'))
            val tiles = raster["tiles"]!!.jsonArray
            assertEquals(style.urlPattern, tiles[0].toString().trim('"'))
            assertEquals(style.maxZoom, raster["maxzoom"]!!.toString().toInt())
            val layers = root["layers"]!!.jsonArray
            assertEquals("raster", layers[0].jsonObject["type"]?.toString()?.trim('"'))
        }
    }

    @Test
    fun elevationGridColorGroupsCoverCells() {
        val grid = ElevationGrid(
            centerLat = 47.0, centerLon = 8.0,
            topLat = 47.01, leftLon = 8.0,
            latStep = 0.001, lonStep = 0.001,
            cellSizeMeters = 100.0,
            values = listOf(
                listOf(100.0, 200.0),
                listOf(300.0, null),
            ),
            mode = "elevation",
        )
        val groups = grid.colorGroups()
        assertTrue(groups.isNotEmpty())
        val featureCount = groups.sumOf { group ->
            parse(group.second)["features"]!!.jsonArray.size
        }
        assertEquals(3, featureCount)
    }
}
