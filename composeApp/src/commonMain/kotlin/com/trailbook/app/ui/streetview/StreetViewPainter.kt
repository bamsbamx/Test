package com.trailbook.app.ui.streetview

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.streetview.Camera3D
import com.trailbook.core.streetview.Point2
import com.trailbook.core.streetview.SceneCell
import com.trailbook.core.streetview.StreetViewRenderer
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.affineFromCorners
import com.trailbook.core.streetview.globalPixelAt
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

class StreetViewPainter(
    private val grid: TerrainGrid,
    private val imageryTiles: List<ImageryTile>,
) {
    private val geoCache = HashMap<Int, List<GeoPoint>>()
    private val tileMap = imageryTiles.associateBy { it.tileX to it.tileY }
    private val zoom = imageryTiles.firstOrNull()?.zoom
    private val tileSizePx = imageryTiles.firstOrNull()?.tileSizePx ?: 256

    fun draw(
        drawScope: DrawScope,
        camera: Camera3D,
        exaggeration: Double,
        stride: Int,
        widthPx: Float,
        heightPx: Float,
    ) = with(drawScope) {
        drawRect(Color(argb(StreetViewRenderer.GROUND_ARGB)))
        val horizon = camera.horizonY(heightPx.toDouble()).coerceIn(0.0, heightPx.toDouble())
        if (horizon > 0.0) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color(argb(0xFF5C8FD6.toInt())),
                        Color(argb(StreetViewRenderer.SKY_HORIZON_ARGB)),
                    )
                ),
                size = Size(widthPx, horizon.toFloat()),
            )
        }
        val scene = StreetViewRenderer.buildScene(
            grid, camera, widthPx.toDouble(), heightPx.toDouble(), exaggeration, stride
        )
        for (cell in scene) {
            val path = Path()
            path.moveTo(cell.corners[0].x.toFloat(), cell.corners[0].y.toFloat())
            for (i in 1 until cell.corners.size) {
                path.lineTo(cell.corners[i].x.toFloat(), cell.corners[i].y.toFloat())
            }
            path.close()
            if (!drawTexturedCell(cell, path)) {
                drawPath(path, Color(argb(cell.colorArgb)))
            } else {
                if (cell.shade < 0.999f) {
                    drawPath(path, Color.Black.copy(alpha = ((1f - cell.shade) * 0.55f).coerceIn(0f, 0.6f)))
                }
                if (cell.fog > 0.001f) {
                    drawPath(path, Color(argb(StreetViewRenderer.SKY_HORIZON_ARGB)).copy(alpha = cell.fog))
                }
            }
        }
    }

    private fun DrawScope.drawTexturedCell(cell: SceneCell, path: Path): Boolean {
        val z = zoom ?: return false
        val geo = geoCache.getOrPut(cell.row * grid.cols + cell.column) {
            listOf(
                grid.latLonAt(cell.column, cell.row),
                grid.latLonAt(cell.column2, cell.row),
                grid.latLonAt(cell.column2, cell.row2),
                grid.latLonAt(cell.column, cell.row2),
            )
        }
        val global = geo.map { globalPixelAt(it, z, tileSizePx) }
        val minGx = global.minOf { it.x }
        val maxGx = global.maxOf { it.x }
        val minGy = global.minOf { it.y }
        val maxGy = global.maxOf { it.y }
        val tx0 = floor(minGx / tileSizePx).toInt()
        val tx1 = floor(maxGx / tileSizePx).toInt()
        val ty0 = floor(minGy / tileSizePx).toInt()
        val ty1 = floor(maxGy / tileSizePx).toInt()
        val needed = mutableListOf<Triple<Int, Int, ImageryTile>>()
        for (ty in ty0..ty1) {
            for (tx in tx0..tx1) {
                val tile = tileMap[tx to ty] ?: return false
                needed.add(Triple(tx, ty, tile))
            }
        }
        val dstNW = Point2(cell.corners[0].x.toFloat(), cell.corners[0].y.toFloat())
        val dstNE = Point2(cell.corners[1].x.toFloat(), cell.corners[1].y.toFloat())
        val dstSW = Point2(cell.corners[3].x.toFloat(), cell.corners[3].y.toFloat())
        for ((tx, ty, tile) in needed) {
            val originX = tx * tileSizePx.toDouble()
            val originY = ty * tileSizePx.toDouble()
            val ix0 = max(minGx, originX)
            val iy0 = max(minGy, originY)
            val ix1 = min(maxGx, originX + tileSizePx)
            val iy1 = min(maxGy, originY + tileSizePx)
            if (ix1 <= ix0 || iy1 <= iy0) continue
            val srcNW = Point2((global[0].x - originX).toFloat(), (global[0].y - originY).toFloat())
            val srcNE = Point2((global[1].x - originX).toFloat(), (global[1].y - originY).toFloat())
            val srcSW = Point2((global[3].x - originX).toFloat(), (global[3].y - originY).toFloat())
            val affine = affineFromCorners(srcNW, srcNE, srcSW, dstNW, dstNE, dstSW) ?: return false
            val srcX = floor(ix0 - originX).toInt().coerceIn(0, tile.bitmap.width - 1)
            val srcY = floor(iy0 - originY).toInt().coerceIn(0, tile.bitmap.height - 1)
            val srcW = (ix1 - ix0).toInt().coerceAtLeast(1).coerceIn(1, tile.bitmap.width - srcX)
            val srcH = (iy1 - iy0).toInt().coerceAtLeast(1).coerceIn(1, tile.bitmap.height - srcY)
            val matrix = Matrix(FloatArray(16))
            matrix[0, 0] = affine.a
            matrix[1, 0] = affine.b
            matrix[3, 0] = affine.tx
            matrix[0, 1] = affine.d
            matrix[1, 1] = affine.e
            matrix[3, 1] = affine.ty
            matrix[2, 2] = 1f
            matrix[3, 3] = 1f
            withTransform({
                clipPath(path)
                transform(matrix)
            }) {
                drawImage(
                    image = tile.bitmap,
                    srcOffset = IntOffset(srcX, srcY),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(srcX, srcY),
                    dstSize = IntSize(srcW, srcH),
                )
            }
        }
        return true
    }
}

private fun argb(argb: Int): Long = argb.toLong() and 0xFFFFFFFFL
