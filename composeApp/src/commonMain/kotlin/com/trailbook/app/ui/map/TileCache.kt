package com.trailbook.app.ui.map

import androidx.compose.ui.graphics.ImageBitmap
import com.trailbook.core.geo.TileMath
import com.trailbook.core.net.HttpRequest
import com.trailbook.core.net.HttpTransport
import com.trailbook.core.prefs.MapStyle
import com.trailbook.platform.AppFileSystem
import com.trailbook.platform.ImageCodec
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.pow

class TileCache(
    private val transport: HttpTransport,
    private val fileSystem: AppFileSystem,
    private val diskCacheDir: String,
) {
    private val memory = LinkedHashMap<String, ImageBitmap>()
    private val inFlight = mutableMapOf<String, Boolean>()
    private val mutex = Mutex()

    suspend fun tile(style: MapStyle, zoom: Int, x: Int, y: Int): ImageBitmap? {
        val key = "${style.id}/$zoom/$x/$y"
        mutex.withLock {
            val cached = memory[key]
            if (cached != null) return cached
            if (inFlight[key] == true) return null
            inFlight[key] = true
        }
        try {
            val diskPath = "$diskCacheDir/${style.id}_${zoom}_${x}_$y.png"
            val disk = fileSystem.readBytes(diskPath)
            if (disk != null) {
                val bitmap = ImageCodec.decode(disk)
                if (bitmap != null) {
                    remember(key, bitmap)
                    return bitmap
                }
            }
            if (zoom > style.maxZoom || x < 0 || y < 0 || x >= (1 shl zoom) || y >= (1 shl zoom)) return null
            val url = style.urlPattern
                .replace("{z}", zoom.toString())
                .replace("{x}", x.toString())
                .replace("{y}", y.toString())
            val response = try {
                transport.execute(HttpRequest(url, headers = mapOf("User-Agent" to "TrailBook/1.0")))
            } catch (e: Exception) {
                return null
            }
            if (!response.isSuccessful) return null
            val bitmap = ImageCodec.decode(response.body) ?: return null
            try {
                fileSystem.writeBytes(diskPath, response.body)
            } catch (e: Exception) {
            }
            remember(key, bitmap)
            return bitmap
        } finally {
            mutex.withLock { inFlight.remove(key) }
        }
    }

    @Synchronized
    private fun remember(key: String, bitmap: ImageBitmap) {
        memory[key] = bitmap
        while (memory.size > 256) {
            val eldest = memory.keys.firstOrNull() ?: break
            memory.remove(eldest)
        }
    }
}

data class MapCamera(
    val centerLat: Double = 47.3769,
    val centerLon: Double = 8.5417,
    val zoom: Double = 12.0,
) {
    val zoomInt: Int get() = zoom.toInt().coerceIn(2, 20)
}

data class MapProjection(
    val camera: MapCamera,
    val widthPx: Float,
    val heightPx: Float,
) {
    val z: Int = camera.zoomInt
    val tileScale: Float = 2.0.pow(camera.zoom - z).toFloat()
    val centerTileX: Double = TileMath.lonToTileX(camera.centerLon, z)
    val centerTileY: Double = TileMath.latToTileY(camera.centerLat, z)

    fun project(lat: Double, lon: Double): androidx.compose.ui.geometry.Offset {
        val dx = (TileMath.lonToTileX(lon, z) - centerTileX) * TileMath.TILE_SIZE * tileScale
        val dy = (TileMath.latToTileY(lat, z) - centerTileY) * TileMath.TILE_SIZE * tileScale
        return androidx.compose.ui.geometry.Offset(
            widthPx / 2f + dx.toFloat(),
            heightPx / 2f + dy.toFloat(),
        )
    }

    fun unproject(x: Float, y: Float): Pair<Double, Double> {
        val tileX = (x - widthPx / 2f) / tileScale / TileMath.TILE_SIZE + centerTileX
        val tileY = (y - heightPx / 2f) / tileScale / TileMath.TILE_SIZE + centerTileY
        return TileMath.tileYToLat(tileY, z) to TileMath.tileXToLon(tileX, z)
    }

    fun metersPerPixel(lat: Double): Double = TileMath.metersPerPixel(lat, z) / tileScale

    fun visibleTileXRange(): IntRange {
        val tilePx = TileMath.TILE_SIZE * tileScale
        val x0 = kotlin.math.floor(centerTileX - (widthPx / 2f) / tilePx).toInt()
        val x1 = kotlin.math.ceil(centerTileX + (widthPx / 2f) / tilePx).toInt()
        return x0..x1
    }

    fun visibleTileYRange(): IntRange {
        val tilePx = TileMath.TILE_SIZE * tileScale
        val y0 = kotlin.math.floor(centerTileY - (heightPx / 2f) / tilePx).toInt()
        val y1 = kotlin.math.ceil(centerTileY + (heightPx / 2f) / tilePx).toInt()
        return y0..y1
    }

    fun tileDest(tx: Int, ty: Int): TileDest {
        val tilePx = TileMath.TILE_SIZE * tileScale
        val left = kotlin.math.floor(widthPx / 2f + ((tx - centerTileX) * tilePx).toFloat()).toInt()
        val top = kotlin.math.floor(heightPx / 2f + ((ty - centerTileY) * tilePx).toFloat()).toInt()
        val right = kotlin.math.ceil(widthPx / 2f + ((tx + 1 - centerTileX) * tilePx).toFloat()).toInt()
        val bottom = kotlin.math.ceil(heightPx / 2f + ((ty + 1 - centerTileY) * tilePx).toFloat()).toInt()
        return TileDest(
            offset = androidx.compose.ui.unit.IntOffset(left, top),
            size = androidx.compose.ui.unit.IntSize(
                (right - left).coerceAtLeast(1),
                (bottom - top).coerceAtLeast(1),
            ),
        )
    }
}

data class TileDest(
    val offset: androidx.compose.ui.unit.IntOffset,
    val size: androidx.compose.ui.unit.IntSize,
)
