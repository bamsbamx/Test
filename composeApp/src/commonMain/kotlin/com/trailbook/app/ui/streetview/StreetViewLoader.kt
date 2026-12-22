package com.trailbook.app.ui.streetview

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.trailbook.core.elevation.ElevationService
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.geo.TileMath
import com.trailbook.core.net.HttpRequest
import com.trailbook.core.net.HttpTransport
import com.trailbook.core.streetview.StreetViewImagery
import com.trailbook.core.streetview.StreetViewTerrain
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.gradedAxisBounded
import com.trailbook.core.streetview.imageryZoomForDistance
import com.trailbook.core.streetview.streetViewTileUrl
import com.trailbook.core.streetview.terrainZoomForDistance
import com.trailbook.core.streetview.tileSample
import com.trailbook.platform.AppFileSystem
import com.trailbook.platform.ImageCodec
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class StreetViewUnavailableException(message: String) : Exception(message)

class ImageryTile(
    val bitmap: ImageBitmap,
    val zoom: Int,
    val tileX: Int,
    val tileY: Int,
    val tileSizePx: Int,
)

class StreetViewData(
    val grid: TerrainGrid,
    val imageryTiles: List<ImageryTile>,
    val imageryTilesExpected: Int,
    val imageryAttribution: String,
    val terrainAttribution: String,
    val elevationFallbackUsed: Boolean,
    val complete: Boolean,
)

private sealed interface LoadTask {
    val distance: Double
}

private data class TerrainTask(
    override val distance: Double,
    val tx: Int,
    val ty: Int,
    val samples: List<Triple<Int, Int, Int>>,
) : LoadTask

private data class ImageryTask(
    override val distance: Double,
    val tx: Int,
    val ty: Int,
) : LoadTask

private sealed interface FetchResult

private data class TerrainFetch(val samples: List<Pair<Int, Float>>) : FetchResult

private data class ImageryFetch(val tile: ImageryTile?) : FetchResult

class StreetViewLoader(
    private val transport: HttpTransport,
    private val fileSystem: AppFileSystem,
    private val cacheDir: String,
    private val elevationService: ElevationService,
) {
    private val memory = mutableMapOf<String, ImageBitmap>()
    private val failures = mutableListOf<String>()
    private val mutex = Mutex()

    suspend fun load(
        center: GeoPoint,
        imagery: StreetViewImagery,
        terrain: StreetViewTerrain,
        halfSpanMeters: Double = 500.0,
        nearStepMeters: Double = 1.5,
        onData: (StreetViewData) -> Unit,
    ) {
        failures.clear()
        val eastAxis = gradedAxisBounded(halfSpanMeters, nearStepMeters)
        val cols = eastAxis.size
        val rows = cols
        val northAxis = DoubleArray(rows) { eastAxis[cols - 1 - it] }
        val geometry = TerrainGrid(center, cols, rows, eastAxis, northAxis, FloatArray(cols * rows))
        val heights = FloatArray(cols * rows) { Float.NaN }
        val vertices = (0 until cols * rows).map { index ->
            geometry.latLonAt(index % cols, index / cols)
        }
        val distances = DoubleArray(cols * rows) { index ->
            hypot(eastAxis[index % cols], northAxis[index / cols])
        }

        val terrainZoom = terrainZoomForDistance(halfSpanMeters, terrain.maxZoom)
        val imageryZoom = imageryZoomForDistance(halfSpanMeters, imagery.maxZoom)

        val terrainGroups = linkedMapOf<Pair<Int, Int>, MutableList<Triple<Int, Int, Int>>>()
        for ((index, point) in vertices.withIndex()) {
            val sample = tileSample(point, terrainZoom, terrain.tileSizePx)
            terrainGroups.getOrPut(sample.tileX to sample.tileY) { mutableListOf() }
                .add(Triple(index, sample.pixelX, sample.pixelY))
        }
        val terrainTasks = terrainGroups.map { (tile, samples) ->
            TerrainTask(
                distance = samples.minOf { (index, _, _) -> distances[index] },
                tx = tile.first,
                ty = tile.second,
                samples = samples,
            )
        }

        val centerCol = cols / 2
        val centerRow = rows / 2
        val north = geometry.latLonAt(centerCol, 0)
        val south = geometry.latLonAt(centerCol, rows - 1)
        val west = geometry.latLonAt(0, centerRow)
        val east = geometry.latLonAt(cols - 1, centerRow)
        val nw = tileSample(
            GeoPoint(maxOf(north.latitude, south.latitude), minOf(west.longitude, east.longitude)),
            imageryZoom, imagery.tileSizePx,
        )
        val se = tileSample(
            GeoPoint(minOf(north.latitude, south.latitude), maxOf(west.longitude, east.longitude)),
            imageryZoom, imagery.tileSizePx,
        )
        val imageryTasks = (nw.tileY..se.tileY).flatMap { ty ->
            (nw.tileX..se.tileX).map { tx ->
                val tileCenter = GeoPoint(
                    TileMath.tileYToLat(ty + 0.5, imageryZoom),
                    TileMath.tileXToLon(tx + 0.5, imageryZoom),
                )
                ImageryTask(center.distanceTo(tileCenter), tx, ty)
            }
        }
        val expectedImageryTiles = imageryTasks.size
        val tasks = (terrainTasks + imageryTasks).sortedBy { it.distance }

        val imageryTiles = mutableListOf<ImageryTile>()
        var usedFallback = false

        fun snapshot(complete: Boolean): StreetViewData = StreetViewData(
            grid = TerrainGrid(center, cols, rows, eastAxis, northAxis, heights.copyOf()),
            imageryTiles = imageryTiles.toList(),
            imageryTilesExpected = expectedImageryTiles,
            imageryAttribution = imagery.attribution,
            terrainAttribution = terrain.attribution,
            elevationFallbackUsed = usedFallback,
            complete = complete,
        )

        suspend fun fetch(task: LoadTask): FetchResult = when (task) {
            is TerrainTask -> {
                val url = streetViewTileUrl(terrain.urlPattern, terrainZoom, task.tx, task.ty)
                val diskPath = "$cacheDir/${terrain.id}_${terrainZoom}_${task.tx}_${task.ty}.tile"
                val bitmap = fetchTile(url, diskPath) ?: return TerrainFetch(emptyList())
                val pixels = bitmap.toPixelMap()
                val samples = task.samples.mapNotNull { (index, px, py) ->
                    if (px >= pixels.width || py >= pixels.height) return@mapNotNull null
                    val color = pixels[px, py]
                    index to terrain.encoding.decode(
                        (color.red * 255).roundToInt().coerceIn(0, 255),
                        (color.green * 255).roundToInt().coerceIn(0, 255),
                        (color.blue * 255).roundToInt().coerceIn(0, 255),
                    ).toFloat()
                }
                TerrainFetch(samples)
            }
            is ImageryTask -> {
                val url = streetViewTileUrl(imagery.urlPattern, imageryZoom, task.tx, task.ty)
                val diskPath = "$cacheDir/${imagery.id}_${imageryZoom}_${task.tx}_${task.ty}.tile"
                val bitmap = fetchTile(url, diskPath)
                val tile = if (bitmap == null) null else {
                    ImageryTile(bitmap, imageryZoom, task.tx, task.ty, imagery.tileSizePx)
                }
                ImageryFetch(tile)
            }
        }

        coroutineScope {
            for (batch in tasks.chunked(4)) {
                val results = batch.map { task ->
                    async(Dispatchers.IO) { fetch(task) }
                }.awaitAll()
                for (result in results) {
                    when (result) {
                        is TerrainFetch -> result.samples.forEach { (index, elevation) ->
                            heights[index] = elevation
                        }
                        is ImageryFetch -> result.tile?.let { imageryTiles.add(it) }
                    }
                }
                onData(snapshot(complete = false))
            }
        }

        if (heights.count { !it.isNaN() } < vertices.size / 2) {
            try {
                val serviceValues = serviceElevations(vertices)
                for (i in heights.indices) {
                    if (heights[i].isNaN() && !serviceValues[i].isNaN()) heights[i] = serviceValues[i]
                }
                usedFallback = true
            } catch (e: Exception) {
                failures.add("elevation fallback failed: $e")
            }
        }
        val fill = heights.firstOrNull { !it.isNaN() }
            ?: throw StreetViewUnavailableException(unavailableMessage())
        for (i in heights.indices) {
            if (heights[i].isNaN()) heights[i] = fill
        }
        onData(snapshot(complete = true))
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
        mutex.withLock {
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
        }
        val response = try {
            transport.execute(HttpRequest(url, headers = mapOf("User-Agent" to "TrailBook/1.0")))
        } catch (e: Exception) {
            mutex.withLock { failures.add("tile request failed: $e") }
            return null
        }
        if (!response.isSuccessful) {
            mutex.withLock { failures.add("HTTP ${response.status} for $url") }
            return null
        }
        val bitmap = ImageCodec.decode(response.body)
        if (bitmap == null) {
            mutex.withLock { failures.add("tile image could not be decoded: $url") }
            return null
        }
        mutex.withLock {
            try {
                fileSystem.writeBytes(diskPath, response.body)
            } catch (e: Exception) {
            }
            memory[url] = bitmap
        }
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
}
