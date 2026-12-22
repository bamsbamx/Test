package com.trailbook.core.streetview

import kotlin.math.exp

data class SceneCell(
    val corners: List<ScreenPoint>,
    val colorArgb: Int,
    val depth: Double,
    val shade: Float,
    val fog: Float,
    val column: Int,
    val row: Int,
    val column2: Int,
    val row2: Int,
)

object StreetViewRenderer {
    const val EYE_HEIGHT_M = 1.7
    const val SKY_HORIZON_ARGB = 0xFFDCE7F0.toInt()
    const val GROUND_ARGB = 0xFF6E7563.toInt()

    fun exaggerateHeight(base: Double, height: Double, factor: Double): Double =
        base + (height - base) * factor

    fun buildScene(
        grid: TerrainGrid,
        camera: Camera3D,
        widthPx: Double,
        heightPx: Double,
        exaggeration: Double,
        stride: Int = 1,
        fogColorArgb: Int = SKY_HORIZON_ARGB,
    ): List<SceneCell> {
        require(stride >= 1 && (grid.cols - 1) % stride == 0 && (grid.rows - 1) % stride == 0) {
            "stride must evenly divide the cell count"
        }
        val centerHeight = grid.centerHeightMeters()
        val base = if (!centerHeight.isNaN()) {
            centerHeight
        } else {
            grid.heightsMeters.firstOrNull { !it.isNaN() }?.toDouble() ?: 0.0
        }
        fun height(col: Int, row: Int): Double =
            exaggerateHeight(base, grid.heightAt(col, row).toDouble(), exaggeration)

        val projected = arrayOfNulls<ScreenPoint>(grid.cols * grid.rows)
        for (row in 0 until grid.rows) {
            for (col in 0 until grid.cols) {
                if (grid.heightAt(col, row).isNaN()) continue
                val point = Vec3(grid.localEast(col), grid.localNorth(row), height(col, row))
                projected[row * grid.cols + col] = camera.project(point, widthPx, heightPx)
            }
        }

        val cells = mutableListOf<SceneCell>()
        for (row in 0 until grid.rows - 1 step stride) {
            val row2 = row + stride
            for (col in 0 until grid.cols - 1 step stride) {
                val col2 = col + stride
                val p1 = projected[row * grid.cols + col] ?: continue
                val p2 = projected[row * grid.cols + col2] ?: continue
                val p3 = projected[row2 * grid.cols + col2] ?: continue
                val p4 = projected[row2 * grid.cols + col] ?: continue
                val depth = (p1.depth + p2.depth + p3.depth + p4.depth) / 4.0
                val avgHeight = (height(col, row) + height(col2, row) +
                    height(col2, row2) + height(col, row2)) / 4.0
                val shade = shadeFactor(grid, col, row, col2, row2, base, exaggeration)
                val fog = (1.0 - exp(-depth / 3000.0)).coerceAtMost(0.85).toFloat()
                val fallback = applyFog(applyShade(elevationTint(avgHeight, base), shade), depth, fogColorArgb)
                cells.add(
                    SceneCell(
                        corners = listOf(p1, p2, p3, p4),
                        colorArgb = fallback,
                        depth = depth,
                        shade = shade.toFloat(),
                        fog = fog,
                        column = col,
                        row = row,
                        column2 = col2,
                        row2 = row2,
                    )
                )
            }
        }
        return cells.sortedByDescending { it.depth }
    }

    fun shadeFactor(
        grid: TerrainGrid,
        col: Int,
        row: Int,
        col2: Int,
        row2: Int,
        base: Double,
        exaggeration: Double,
    ): Double {
        fun h(c: Int, r: Int): Double =
            exaggerateHeight(base, grid.heightAt(c, r).toDouble(), exaggeration)
        val dx = grid.localEast(col2) - grid.localEast(col)
        val dy = grid.localNorth(row) - grid.localNorth(row2)
        val dzEast = ((h(col2, row) + h(col2, row2)) -
            (h(col, row) + h(col, row2))) / (2.0 * dx)
        val dzNorth = ((h(col, row) + h(col2, row)) -
            (h(col, row2) + h(col2, row2))) / (2.0 * dy)
        val normal = Vec3(-dzEast, -dzNorth, 1.0).normalized()
        val sunAzimuth = Math.toRadians(315.0)
        val sunAltitude = Math.toRadians(45.0)
        val sun = Vec3(
            kotlin.math.cos(sunAltitude) * kotlin.math.sin(sunAzimuth),
            kotlin.math.cos(sunAltitude) * kotlin.math.cos(sunAzimuth),
            kotlin.math.sin(sunAltitude),
        )
        val illumination = normal.dot(sun).coerceIn(0.0, 1.0)
        return 0.55 + 0.45 * illumination
    }

    fun elevationTint(height: Double, base: Double): Int {
        val t = ((height - base) / 400.0 + 0.5).coerceIn(0.0, 1.0)
        val low = intArrayOf(0x76, 0x7D, 0x46)
        val high = intArrayOf(0xE8, 0xE4, 0xDC)
        val r = (low[0] + (high[0] - low[0]) * t).toInt()
        val g = (low[1] + (high[1] - low[1]) * t).toInt()
        val b = (low[2] + (high[2] - low[2]) * t).toInt()
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    fun applyShade(colorArgb: Int, factor: Double): Int {
        val r = (((colorArgb shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((colorArgb shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((colorArgb and 0xFF) * factor).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    fun applyFog(colorArgb: Int, depth: Double, fogColorArgb: Int): Int {
        val t = (1.0 - exp(-depth / 3000.0)).coerceAtMost(0.85)
        fun channel(shift: Int): Int {
            val foreground = (colorArgb shr shift) and 0xFF
            val background = (fogColorArgb shr shift) and 0xFF
            return (foreground + (background - foreground) * t).toInt().coerceIn(0, 255)
        }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
