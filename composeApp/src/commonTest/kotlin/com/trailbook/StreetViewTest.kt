package com.trailbook

import com.trailbook.core.geo.GeoMath
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.streetview.Camera3D
import com.trailbook.core.streetview.EnuFrame
import com.trailbook.core.streetview.Point2
import com.trailbook.core.streetview.TerrainEncoding
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.Vec3
import com.trailbook.core.streetview.StreetViewRenderer
import com.trailbook.core.streetview.StreetViewTerrain
import com.trailbook.core.streetview.affineFromCorners
import com.trailbook.core.streetview.cardinalDirection
import com.trailbook.core.streetview.gradedAxis
import com.trailbook.core.streetview.globalPixelAt
import com.trailbook.core.streetview.imageryZoomForDistance
import com.trailbook.core.streetview.normalizeDegrees
import com.trailbook.core.streetview.terrainZoomForDistance
import com.trailbook.core.streetview.tileSample
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreetViewTest {

    @Test
    fun terrariumDecoding() {
        assertEquals(0.0, TerrainEncoding.TERRARIUM.decode(128, 0, 0), 0.001)
        assertEquals(-100.0, TerrainEncoding.TERRARIUM.decode(127, 156, 0), 0.001)
        assertEquals(1000.0, TerrainEncoding.TERRARIUM.decode(131, 232, 0), 0.001)
    }

    @Test
    fun mapboxTerrainDecoding() {
        assertEquals(-10000.0, TerrainEncoding.MAPBOX.decode(0, 0, 0), 0.001)
        assertEquals(0.0, TerrainEncoding.MAPBOX.decode(1, 134, 160), 0.001)
    }

    @Test
    fun enuFrameMatchesGeoMath() {
        val origin = GeoPoint(47.0, 8.0)
        val frame = EnuFrame(origin)
        val east = frame.toEnu(GeoMath.destination(origin, 1000.0, 90.0))
        assertEquals(1000.0, east.east, 2.0)
        assertEquals(0.0, east.north, 2.0)
        val north = frame.toEnu(GeoMath.destination(origin, 1000.0, 0.0))
        assertEquals(1000.0, north.north, 2.0)
        assertEquals(0.0, north.east, 2.0)
    }

    @Test
    fun projectionCenterAndDepth() {
        val camera = Camera3D(eye = Vec3(0.0, 0.0, 10.0), yawDeg = 0.0, pitchDeg = 0.0, fovYDeg = 60.0)
        val center = camera.project(Vec3(0.0, 100.0, 10.0), 800.0, 600.0)
        assertEquals(400.0, center!!.x, 0.001)
        assertEquals(300.0, center.y, 0.001)
        assertEquals(100.0, center.depth, 0.001)
    }

    @Test
    fun projectionRightAboveAndBehind() {
        val camera = Camera3D(eye = Vec3(0.0, 0.0, 10.0), yawDeg = 0.0, pitchDeg = 0.0, fovYDeg = 60.0)
        val right = camera.project(Vec3(50.0, 100.0, 10.0), 800.0, 600.0)!!
        assertTrue(right.x > 400.0)
        val above = camera.project(Vec3(0.0, 100.0, 20.0), 800.0, 600.0)!!
        assertTrue(above.y < 300.0)
        assertNull(camera.project(Vec3(0.0, -100.0, 10.0), 800.0, 600.0))
    }

    @Test
    fun projectionYawAndPitch() {
        val eastFacing = Camera3D(eye = Vec3(0.0, 0.0, 10.0), yawDeg = 90.0, pitchDeg = 0.0, fovYDeg = 60.0)
        val center = eastFacing.project(Vec3(100.0, 0.0, 10.0), 800.0, 600.0)!!
        assertEquals(400.0, center.x, 0.001)
        assertEquals(300.0, center.y, 0.001)

        val upFacing = Camera3D(eye = Vec3(0.0, 0.0, 10.0), yawDeg = 0.0, pitchDeg = 90.0, fovYDeg = 60.0)
        val zenith = upFacing.project(Vec3(0.0, 0.0, 110.0), 800.0, 600.0)!!
        assertEquals(400.0, zenith.x, 0.01)
        assertEquals(300.0, zenith.y, 0.01)
    }

    @Test
    fun horizonMovesWithPitch() {
        val level = Camera3D(pitchDeg = 0.0, fovYDeg = 60.0)
        assertEquals(300.0, level.horizonY(600.0), 0.001)
        val up = Camera3D(pitchDeg = 45.0, fovYDeg = 60.0)
        assertEquals(300.0 + up.focalPx(600.0), up.horizonY(600.0), 0.001)
        assertTrue(up.horizonY(600.0) > 600.0)
    }

    @Test
    fun degreesNormalizationAndCardinals() {
        assertEquals(270.0, normalizeDegrees(-90.0), 0.001)
        assertEquals(10.0, normalizeDegrees(370.0), 0.001)
        assertEquals("N", cardinalDirection(0.0))
        assertEquals("NE", cardinalDirection(45.0))
        assertEquals("E", cardinalDirection(90.0))
        assertEquals("S", cardinalDirection(180.0))
        assertEquals("W", cardinalDirection(270.0))
    }

    @Test
    fun exaggerationScalesAroundBase() {
        assertEquals(200.0, StreetViewRenderer.exaggerateHeight(100.0, 150.0, 2.0), 0.001)
        assertEquals(125.0, StreetViewRenderer.exaggerateHeight(100.0, 150.0, 0.5), 0.001)
        assertEquals(150.0, StreetViewRenderer.exaggerateHeight(100.0, 150.0, 1.0), 0.001)
    }

    @Test
    fun gridLatLonMatchesLocalCoordinates() {
        val origin = GeoPoint(47.0, 8.0)
        val grid = TerrainGrid(origin, 3, 3, 10.0, FloatArray(9) { 100f })
        assertEquals(origin, grid.latLonAt(1, 1))
        val east = grid.latLonAt(2, 1)
        assertEquals(10.0, origin.distanceTo(east), 0.5)
        assertEquals(90.0, origin.bearingTo(east), 1.0)
        val north = grid.latLonAt(1, 0)
        assertEquals(10.0, origin.distanceTo(north), 0.5)
        assertEquals(0.0, origin.bearingTo(north), 1.0)
    }

    @Test
    fun sceneCullsCellsBehindCameraAndSortsByDepth() {
        val grid = TerrainGrid(GeoPoint(47.0, 8.0), 3, 3, 10.0, FloatArray(9) { 100f })
        val camera = Camera3D(eye = Vec3(0.0, 0.0, 101.7), yawDeg = 0.0, pitchDeg = -20.0, fovYDeg = 60.0)
        val scene = StreetViewRenderer.buildScene(grid, camera, 800.0, 600.0, 1.0)
        assertEquals(2, scene.size)
        for (i in 0 until scene.size - 1) {
            assertTrue(scene[i].depth >= scene[i + 1].depth)
        }
        assertTrue(scene.all { it.corners.size == 4 })
    }

    @Test
    fun sceneIsEmptyWhenLookingAtSky() {
        val grid = TerrainGrid(GeoPoint(47.0, 8.0), 3, 3, 10.0, FloatArray(9) { 100f })
        val camera = Camera3D(eye = Vec3(0.0, 0.0, 101.7), yawDeg = 0.0, pitchDeg = 85.0, fovYDeg = 60.0)
        val scene = StreetViewRenderer.buildScene(grid, camera, 800.0, 600.0, 1.0)
        assertTrue(scene.isEmpty())
    }

    @Test
    fun tileSampleMatchesSlippyMapCoordinates() {
        val origin = tileSample(GeoPoint(0.0, 0.0), 1, 256)
        assertEquals(1, origin.tileX)
        assertEquals(1, origin.tileY)
        assertEquals(0, origin.pixelX)
        assertEquals(0, origin.pixelY)

        val east256 = tileSample(GeoPoint(0.0, 90.0), 1, 256)
        assertEquals(1, east256.tileX)
        assertEquals(128, east256.pixelX)
        val east512 = tileSample(GeoPoint(0.0, 90.0), 1, 512)
        assertEquals(1, east512.tileX)
        assertEquals(256, east512.pixelX)
    }

    @Test
    fun tileSampleClampsToTileBounds() {
        val eastEdge = tileSample(GeoPoint(0.0, 180.0), 1, 512)
        assertEquals(1, eastEdge.tileX)
        assertEquals(511, eastEdge.pixelX)
        val southEdge = tileSample(GeoPoint(-85.05112878, 0.0), 0, 512)
        assertEquals(0, southEdge.tileY)
        assertEquals(511, southEdge.pixelY)
    }

    @Test
    fun terrainSourcesDeclareTileSizesAndDefaults() {
        assertEquals(512, StreetViewTerrain.MAPTERHORN.tileSizePx)
        assertEquals(TerrainEncoding.TERRARIUM, StreetViewTerrain.MAPTERHORN.encoding)
        assertEquals(256, StreetViewTerrain.AWS.tileSizePx)
        assertEquals(StreetViewTerrain.MAPTERHORN, StreetViewTerrain.byId(null))
        assertEquals(StreetViewTerrain.MAPTERHORN, StreetViewTerrain.byId("mapterhorn"))
        assertEquals(StreetViewTerrain.AWS, StreetViewTerrain.byId("aws_terrarium"))
    }

    @Test
    fun gradedAxisIsSymmetricWithFineCenter() {
        val axis = gradedAxis(500.0, 1.5, 1.25)
        assertEquals(-500.0, axis.first(), 0.001)
        assertEquals(500.0, axis.last(), 0.001)
        assertEquals(0.0, axis[axis.size / 2], 0.001)
        assertEquals(1, axis.size % 2)
        for (i in 0 until axis.size - 1) {
            assertTrue(axis[i + 1] > axis[i])
        }
        val center = axis.size / 2
        assertEquals(1.5, axis[center + 1] - axis[center], 0.001)
        assertTrue(axis[axis.size - 1] - axis[axis.size - 2] > 10.0)
    }

    @Test
    fun gradedAxisRespectsMaxStep() {
        val axis = gradedAxis(500.0, 1.5, 1.18, 30.0)
        assertEquals(-500.0, axis.first(), 0.001)
        assertEquals(500.0, axis.last(), 0.001)
        assertEquals(1, axis.size % 2)
        for (i in 0 until axis.size - 1) {
            assertTrue(axis[i + 1] - axis[i] <= 30.0 + 0.001)
        }
    }

    @Test
    fun gradedGridLatLonMatchesLocalCoordinates() {
        val origin = GeoPoint(47.0, 8.0)
        val axis = gradedAxis(100.0, 2.0, 1.5)
        val cols = axis.size
        val north = DoubleArray(cols) { axis[cols - 1 - it] }
        val grid = TerrainGrid(origin, cols, cols, axis, north, FloatArray(cols * cols) { 100f })
        val center = cols / 2
        assertEquals(origin, grid.latLonAt(center, center))
        val east = grid.latLonAt(center + 1, center)
        assertEquals(2.0, origin.distanceTo(east), 0.2)
        assertEquals(90.0, origin.bearingTo(east), 1.0)
    }

    @Test
    fun sceneStrideReducesCellCount() {
        val grid = TerrainGrid(GeoPoint(47.0, 8.0), 5, 5, 10.0, FloatArray(25) { 100f })
        val camera = Camera3D(eye = Vec3(0.0, 0.0, 101.7), yawDeg = 0.0, pitchDeg = -90.0, fovYDeg = 60.0)
        val full = StreetViewRenderer.buildScene(grid, camera, 800.0, 600.0, 1.0)
        assertEquals(16, full.size)
        val coarse = StreetViewRenderer.buildScene(grid, camera, 800.0, 600.0, 1.0, stride = 2)
        assertEquals(4, coarse.size)
    }

    @Test
    fun zoomSelectionScalesWithRenderingDistance() {
        assertEquals(16, terrainZoomForDistance(500.0, 17))
        assertEquals(15, terrainZoomForDistance(1000.0, 17))
        assertEquals(14, terrainZoomForDistance(2000.0, 17))
        assertEquals(15, terrainZoomForDistance(500.0, 15))
        assertEquals(17, imageryZoomForDistance(500.0, 19))
        assertEquals(16, imageryZoomForDistance(1000.0, 19))
        assertEquals(15, imageryZoomForDistance(2000.0, 19))
        assertEquals(16, imageryZoomForDistance(500.0, 16))
    }

    @Test
    fun affineFromCornersIdentityTranslationAndScale() {
        val identity = affineFromCorners(
            Point2(10f, 20f), Point2(110f, 20f), Point2(10f, 220f),
            Point2(10f, 20f), Point2(110f, 20f), Point2(10f, 220f),
        )!!
        assertEquals(1f, identity.a, 0.0001f)
        assertEquals(1f, identity.e, 0.0001f)
        assertEquals(0f, identity.b, 0.0001f)
        assertEquals(0f, identity.d, 0.0001f)
        assertEquals(0f, identity.tx, 0.0001f)
        assertEquals(0f, identity.ty, 0.0001f)
        assertEquals(110f, identity.mapX(110f, 20f), 0.001f)
        assertEquals(220f, identity.mapY(10f, 220f), 0.001f)

        val translated = affineFromCorners(
            Point2(0f, 0f), Point2(100f, 0f), Point2(0f, 100f),
            Point2(50f, 60f), Point2(150f, 60f), Point2(50f, 160f),
        )!!
        assertEquals(50f, translated.mapX(0f, 0f), 0.001f)
        assertEquals(60f, translated.mapY(0f, 0f), 0.001f)
        assertEquals(150f, translated.mapX(100f, 0f), 0.001f)
        assertEquals(160f, translated.mapY(0f, 100f), 0.001f)

        val scaled = affineFromCorners(
            Point2(0f, 0f), Point2(100f, 0f), Point2(0f, 100f),
            Point2(0f, 0f), Point2(200f, 0f), Point2(0f, 300f),
        )!!
        assertEquals(200f, scaled.mapX(100f, 0f), 0.001f)
        assertEquals(300f, scaled.mapY(0f, 100f), 0.001f)
    }

    @Test
    fun affineFromCornersDegenerateReturnsNull() {
        assertNull(
            affineFromCorners(
                Point2(0f, 0f), Point2(0f, 0f), Point2(0f, 100f),
                Point2(0f, 0f), Point2(1f, 0f), Point2(0f, 1f),
            )
        )
    }

    @Test
    fun globalPixelAtMatchesTileSampling() {
        val point = GeoPoint(47.3769, 8.5417)
        val global = globalPixelAt(point, 14, 512)
        val sample = tileSample(point, 14, 512)
        assertEquals(sample.tileX, floor(global.x / 512).toInt())
        assertEquals(sample.tileY, floor(global.y / 512).toInt())
        val origin = globalPixelAt(GeoPoint(0.0, 0.0), 1, 256)
        assertEquals(256.0, origin.x, 0.001)
        assertEquals(256.0, origin.y, 0.001)
    }

    @Test
    fun flatTerrainShadeAndFogAreNeutral() {
        val grid = TerrainGrid(GeoPoint(47.0, 8.0), 3, 3, 10.0, FloatArray(9) { 100f })
        val factor = StreetViewRenderer.shadeFactor(grid, 0, 0, 1, 1, 100.0, 1.0)
        assertEquals(0.55 + 0.45 * kotlin.math.sin(Math.toRadians(45.0)), factor, 0.001)
        val color = 0xFF336699.toInt()
        assertEquals(color, StreetViewRenderer.applyShade(color, 1.0))
        assertEquals(color, StreetViewRenderer.applyFog(color, 0.0, 0xFFDCE7F0.toInt()))
    }
}
