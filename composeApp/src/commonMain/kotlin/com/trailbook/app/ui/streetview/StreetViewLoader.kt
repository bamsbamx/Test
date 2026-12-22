package com.trailbook.app.ui.streetview

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.trailbook.core.elevation.ElevationService
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.net.HttpRequest
import com.trailbook.core.net.HttpTransport
import com.trailbook.core.streetview.StreetViewImagery
import com.trailbook.core.streetview.StreetViewTerrain
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.gradedAxis
import com.trailbook.core.streetview.imageryZoomForDistance
import com.trailbook.core.streetview.streetViewTileUrl
import com.trailbook.core.streetview.terrainZoomForDistance
import com.trailbook.core.streetview.tileSample
import com.trailbook.platform.AppFileSystem
import com.trailbook.platform.ImageCodec
import kotlin.math.roundToInt

class StreetViewUnavailableException(message: String) : Exception(message)

class StreetViewData(
    val grid: TerrainGrid,
    val cellColorsArgb: IntArray?,
    val imageryAttribution: String,
    val terrainAttribution: String,
    val elevationFallbackUsed: Boolean,
)

class StreetViewLoader(
    private val transport: HttpTransport,
    private val fileSystem: AppFileSystem,
    private val cacheDir: String,
    private val elevationService: ElevationService,
) {
    private val memory = mutableMapOf<String, ImageBitmap>()
    private val failures = mutableListOf<String>()

    suspend fun load(
        center: GeoPoint,
        imagery: StreetViewImagery,
        terrain: StreetViewTerrain,
        halfSpanMeters: Double = 500.0,
        nearStepMeters: Double = 1.5,
        growth: Double = 1.25,
    ): StreetViewData {
        failures.clear()
        val eastAxis = gradedAxis(halfSpanMeters, nearStepMeters, growth)
        val cols = eastAxis.size
        val rows = cols
        val northAxis = DoubleArray(rows) { eastAxis[cols - 1 - it] }
        val geometry = TerrainGrid(center, cols, rows, eastAxis, northAxis, FloatArray(cols * rows))
        val vertices = (0 until cols * rows).map { geometry.latLonAt(it % cols, it / cols) }

        val terrainZoom = terrainZoomForDistance(halfSpanMeters, terrain.maxZoom)
        val sampled = sampleTiles(
            urlPattern = terrain.urlPattern,
            cachePrefix = terrain.id,
            zoom = terrainZoom,
            tileSizePx = terrain.tileSizePx,
            points = vertices,
        ) { r, g, b -> terrain.encoding.decode(r, g, b) }
        var heights = FloatArray(sampled.size) { sampled[it]?.toFloat() ?: Float.NaN }
        var usedFallback = false
        if (heights.count { !it.isNaN() } < vertices.size / 2) {
            heights = try {
                usedFallback = true
                serviceElevations(vertices)
            } catch (e: Exception) {
                failures.add("elevation fallback failed: $e")
                sampled.let { values -> FloatArray(values.size) { values[it]?.toFloat() ?: Float.NaN } }
            }
        }
        val fill = heights.firstOrNull { !it.isNaN() }
            ?: throw StreetViewUnavailableException(unavailableMessage())
        for (i in heights.indices) {
            if (heights[i].isNaN()) heights[i] = fill
        }
        val grid = TerrainGrid(center, cols, rows, eastAxis, northAxis, heights)

        val cellCount = (cols - 1) * (rows - 1)
        val cellPoints = (0 until cellCount).map { index ->
            val row = index / (cols - 1)
            val col = index % (cols - 1)
            val nw = geometry.latLonAt(col, row)
            val se = geometry.latLonAt(col + 1, row + 1)
            GeoPoint((nw.latitude + se.latitude) / 2.0, (nw.longitude + se.longitude) / 2.0)
        }
        val imageryZoom = imageryZoomForDistance(halfSpanMeters, imagery.maxZoom)
        val colors = sampleTiles(
            urlPattern = imagery.urlPattern,
            cachePrefix = imagery.id,
            zoom = imageryZoom,
            tileSizePx = imagery.tileSizePx,
            points = cellPoints,
        ) { r, g, b -> 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b }
        val validColors = colors.filterNotNull()
        val cellColors: IntArray? = if (validColors.size < cellCount * 0.3) {
            null
        } else {
            val avg = averageColor(validColors)
            IntArray(cellCount) { colors[it] ?: avg }
        }

        return StreetViewData(
            grid = grid,
            cellColorsArgb = cellColors,
            imageryAttribution = imagery.attribution,
            terrainAttribution = terrain.attribution,
            elevationFallbackUsed = usedFallback,
        )
    }

    private suspend fun <T> sampleTiles(
        urlPattern: String,
        cachePrefix: String,
        zoom: Int,
        tileSizePx: Int,
        points: List<GeoPoint>,
        decode: (r: Int, g: Int, b: Int) -> T,
    ): List<T?> {
        val byTile = linkedMapOf<Pair<Int, Int>, MutableList<Triple<Int, Int, Int>>>()
        for ((index, point) in points.withIndex()) {
            val sample = tileSample(point, zoom, tileSizePx)
            byTile.getOrPut(sample.tileX to sample.tileY) { mutableListOf() }
                .add(Triple(index, sample.pixelX, sample.pixelY))
        }
        val results = MutableList<T?>(points.size) { null }
        for ((tile, samples) in byTile) {
            val url = streetViewTileUrl(urlPattern, zoom, tile.first, tile.second)
            val diskPath = "$cacheDir/${cachePrefix}_${zoom}_${tile.first}_${tile.second}.tile"
            val bitmap = fetchTile(url, diskPath) ?: continue
            val pixels = bitmap.toPixelMap()
            for ((index, px, py) in samples) {
                if (px >= pixels.width || py >= pixels.height) continue
                val color = pixels[px, py]
                results[index] = decode(
                    (color.red * 255).roundToInt().coerceIn(0, 255),
                    (color.green * 255).roundToInt().coerceIn(0, 255),
                    (color.blue * 255).roundToInt().coerceIn(0, 255),
                )
            }
        }
        return results
    }

    private fun unavailableMessage(): String {
        val detail = failures.distinct().take(3).joinToString(" | ")
        return if (detail.isEmpty()) {
            "Terrain elevation is unavailable (offline or source failed)"
        } else {
            "Terrain elevation is unavailable: $detail"
        }
    }

    private suspend fun fetchTile(url: String, diskPath: String): ImageBitmap? {
        memory[url]?.let { return it }
        val disk = fileSystem.readBytes(diskPath)
        if (disk != null) {
            val bitmap = ImageCodec.decode(disk)
            if (bitmap != null) {
                memory[url] = bitmap
                return bitmap
            }
            failures.add("cached tile could not be decoded")
        }
        val response = try {
            transport.execute(HttpRequest(url, headers = mapOf("User-Agent" to "TrailBook/1.0")))
        } catch (e: Exception) {
            failures.add("tile request failed: $e")
            return null
        }
        if (!response.isSuccessful) {
            failures.add("HTTP ${response.status} for $url")
            return null
        }
        val bitmap = ImageCodec.decode(response.body)
        if (bitmap == null) {
            failures.add("tile image could not be decoded: $url")
            return null
        }
        try {
            fileSystem.writeBytes(diskPath, response.body)
        } catch (e: Exception) {
        }
        memory[url] = bitmap
        return bitmap
    }

    private suspend fun serviceElevations(points: List<GeoPoint>): FloatArray {
        val values = MutableList<Double?>(points.size) { null }
        var offset = 0
        for (chunk in points.chunked(100)) {
            val elevations = elevationService.elevationFor(chunk)
            for ((i, elevation) in elevations.withIndex()) {
                values[offset + i] = elevation
            }
            offset += chunk.size
        }
        return FloatArray(points.size) { values[it]?.toFloat() ?: Float.NaN }
    }

    private fun averageColor(colors: List<Int>): Int {
        var r = 0
        var g = 0
        var b = 0
        for (color in colors) {
            r += (color shr 16) and 0xFF
            g += (color shr 8) and 0xFF
            b += color and 0xFF
        }
        val n = colors.size.coerceAtLeast(1)
        return 0xFF000000.toInt() or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
    }
}
