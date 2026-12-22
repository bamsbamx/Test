package com.trailbook

import com.trailbook.app.ui.map.MapCamera
import com.trailbook.app.ui.map.MapProjection
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapProjectionTest {

    private fun assertGeoEquals(expectedLat: Double, expectedLon: Double, actual: Pair<Double, Double>, tolerance: Double = 1e-6) {
        assertEquals(expectedLat, actual.first, tolerance)
        assertEquals(expectedLon, actual.second, tolerance)
    }

    @Test
    fun centerProjectsToScreenCenter() {
        val camera = MapCamera(centerLat = 47.3769, centerLon = 8.5417, zoom = 12.0)
        val projection = MapProjection(camera, widthPx = 1000f, heightPx = 800f)
        val pos = projection.project(camera.centerLat, camera.centerLon)
        assertEquals(500f, pos.x, 0.01f)
        assertEquals(400f, pos.y, 0.01f)
    }

    @Test
    fun projectUnprojectRoundTripAtIntegerZoom() {
        val camera = MapCamera(centerLat = 47.3769, centerLon = 8.5417, zoom = 14.0)
        val projection = MapProjection(camera, widthPx = 1000f, heightPx = 800f)
        for (screenX in listOf(0f, 250f, 500f, 999f)) {
            for (screenY in listOf(0f, 200f, 400f, 799f)) {
                val (lat, lon) = projection.unproject(screenX, screenY)
                val pos = projection.project(lat, lon)
                assertEquals(screenX, pos.x, 0.5f)
                assertEquals(screenY, pos.y, 0.5f)
            }
        }
    }

    @Test
    fun projectUnprojectRoundTripAtFractionalZoom() {
        val camera = MapCamera(centerLat = 46.5, centerLon = 8.0, zoom = 12.5)
        val projection = MapProjection(camera, widthPx = 1000f, heightPx = 800f)
        assertEquals(12, projection.z)
        assertEquals(2.0.pow(0.5).toFloat(), projection.tileScale, 1e-4f)
        for (screenX in listOf(0f, 333f, 500f, 999f)) {
            for (screenY in listOf(0f, 200f, 400f, 799f)) {
                val (lat, lon) = projection.unproject(screenX, screenY)
                val pos = projection.project(lat, lon)
                assertEquals(screenX, pos.x, 0.5f)
                assertEquals(screenY, pos.y, 0.5f)
            }
        }
    }

    @Test
    fun fractionalZoomScalesDistances() {
        val base = MapProjection(MapCamera(centerLat = 47.0, centerLon = 8.0, zoom = 12.0), 1000f, 800f)
        val zoomedIn = MapProjection(MapCamera(centerLat = 47.0, centerLon = 8.0, zoom = 13.0), 1000f, 800f)
        val basePos = base.project(47.001, 8.0)
        val zoomedPos = zoomedIn.project(47.001, 8.0)
        val baseDist = abs(basePos.y - 400f)
        val zoomedDist = abs(zoomedPos.y - 400f)
        assertEquals(baseDist * 2, zoomedDist, 0.5f)
    }

    @Test
    fun visibleTileRangesContainCenterTile() {
        val camera = MapCamera(centerLat = 47.3769, centerLon = 8.5417, zoom = 12.5)
        val projection = MapProjection(camera, widthPx = 1000f, heightPx = 800f)
        val centerTileX = com.trailbook.core.geo.TileMath.lonToTileX(camera.centerLon, projection.z).toInt()
        val centerTileY = com.trailbook.core.geo.TileMath.latToTileY(camera.centerLat, projection.z).toInt()
        assertTrue(centerTileX in projection.visibleTileXRange())
        assertTrue(centerTileY in projection.visibleTileYRange())
    }

    @Test
    fun tileDestCoversCenterTileAroundScreenCenter() {
        val camera = MapCamera(centerLat = 47.3769, centerLon = 8.5417, zoom = 12.0)
        val projection = MapProjection(camera, widthPx = 1000f, heightPx = 800f)
        val centerTileX = com.trailbook.core.geo.TileMath.lonToTileX(camera.centerLon, projection.z).toInt()
        val centerTileY = com.trailbook.core.geo.TileMath.latToTileY(camera.centerLat, projection.z).toInt()
        val dest = projection.tileDest(centerTileX, centerTileY)
        assertTrue(dest.offset.x <= 500 && dest.offset.x + dest.size.width >= 500)
        assertTrue(dest.offset.y <= 400 && dest.offset.y + dest.size.height >= 400)
    }

    @Test
    fun metersPerPixelShrinksWhenZoomingIn() {
        val base = MapProjection(MapCamera(centerLat = 47.0, centerLon = 8.0, zoom = 12.0), 1000f, 800f)
        val zoomedIn = MapProjection(MapCamera(centerLat = 47.0, centerLon = 8.0, zoom = 13.0), 1000f, 800f)
        assertEquals(
            base.metersPerPixel(47.0) / 2,
            zoomedIn.metersPerPixel(47.0),
            1e-6,
        )
    }
}
