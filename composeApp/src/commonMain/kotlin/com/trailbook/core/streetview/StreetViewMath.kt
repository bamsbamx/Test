package com.trailbook.core.streetview

import com.trailbook.core.geo.GeoMath
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.geo.TileMath
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)

    fun dot(other: Vec3): Double = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

    fun normalized(): Vec3 {
        val length = kotlin.math.sqrt(x * x + y * y + z * z)
        if (length == 0.0) return this
        return Vec3(x / length, y / length, z / length)
    }
}

data class EnuPoint(val east: Double, val north: Double)

class EnuFrame(val origin: GeoPoint) {
    private val cosLat = cos(origin.latRad)

    fun toEnu(point: GeoPoint): EnuPoint = EnuPoint(
        east = (point.lonRad - origin.lonRad) * GeoMath.EARTH_RADIUS_M * cosLat,
        north = (point.latRad - origin.latRad) * GeoMath.EARTH_RADIUS_M,
    )
}

data class ScreenPoint(val x: Double, val y: Double, val depth: Double)

data class Camera3D(
    val eye: Vec3 = Vec3(0.0, 0.0, 0.0),
    val yawDeg: Double = 0.0,
    val pitchDeg: Double = 0.0,
    val fovYDeg: Double = 60.0,
) {
    fun forward(): Vec3 {
        val yaw = Math.toRadians(yawDeg)
        val pitch = Math.toRadians(pitchDeg)
        return Vec3(cos(pitch) * sin(yaw), cos(pitch) * cos(yaw), sin(pitch))
    }

    fun right(): Vec3 {
        val yaw = Math.toRadians(yawDeg)
        return Vec3(cos(yaw), -sin(yaw), 0.0)
    }

    fun up(): Vec3 = right().cross(forward())

    fun focalPx(heightPx: Double): Double =
        (heightPx / 2.0) / tan(Math.toRadians(fovYDeg.coerceIn(10.0, 120.0)) / 2.0)

    fun project(point: Vec3, widthPx: Double, heightPx: Double): ScreenPoint? {
        val d = point - eye
        val depth = d.dot(forward())
        if (depth < NEAR_PLANE_M) return null
        val focal = focalPx(heightPx)
        return ScreenPoint(
            x = widthPx / 2.0 + focal * d.dot(right()) / depth,
            y = heightPx / 2.0 - focal * d.dot(up()) / depth,
            depth = depth,
        )
    }

    fun horizonY(heightPx: Double): Double =
        heightPx / 2.0 + focalPx(heightPx) * tan(Math.toRadians(pitchDeg.coerceIn(-89.0, 89.0)))

    companion object {
        const val NEAR_PLANE_M = 0.5
    }
}

class TerrainGrid(
    val origin: GeoPoint,
    val cols: Int,
    val rows: Int,
    private val eastAxis: DoubleArray,
    private val northAxis: DoubleArray,
    val heightsMeters: FloatArray,
) {
    constructor(
        origin: GeoPoint,
        cols: Int,
        rows: Int,
        cellSizeMeters: Double,
        heightsMeters: FloatArray,
    ) : this(
        origin,
        cols,
        rows,
        DoubleArray(cols) { (it - (cols - 1) / 2.0) * cellSizeMeters },
        DoubleArray(rows) { ((rows - 1) / 2.0 - it) * cellSizeMeters },
        heightsMeters,
    )

    init {
        require(cols >= 2 && rows >= 2) { "grid needs at least 2x2 vertices" }
        require(eastAxis.size == cols && northAxis.size == rows) { "axis length does not match grid dimensions" }
        require(heightsMeters.size == cols * rows) { "height count does not match grid dimensions" }
    }

    fun heightAt(col: Int, row: Int): Float = heightsMeters[row * cols + col]

    fun localEast(col: Int): Double = eastAxis[col]

    fun localNorth(row: Int): Double = northAxis[row]

    fun cellWidthMeters(col: Int): Double = eastAxis[col + 1] - eastAxis[col]

    fun cellHeightMeters(row: Int): Double = northAxis[row] - northAxis[row + 1]

    fun latLonAt(col: Int, row: Int): GeoPoint {
        val east = localEast(col)
        val north = localNorth(row)
        val distance = hypot(east, north)
        if (distance < 0.001) return origin
        return GeoMath.destination(origin, distance, Math.toDegrees(atan2(east, north)))
    }

    fun centerHeightMeters(): Double = heightAt(cols / 2, rows / 2).toDouble()
}

fun gradedAxis(
    halfSpanMeters: Double,
    nearStepMeters: Double,
    growth: Double = 1.25,
    maxStepMeters: Double = Double.POSITIVE_INFINITY,
): DoubleArray {
    require(halfSpanMeters > 0.0 && nearStepMeters > 0.0 && growth > 1.0 && maxStepMeters > 0.0)
    val positive = mutableListOf(0.0)
    var step = nearStepMeters.coerceAtMost(maxStepMeters)
    var position = 0.0
    while (position < halfSpanMeters) {
        position = (position + step).coerceAtMost(halfSpanMeters)
        positive.add(position)
        step = (step * growth).coerceAtMost(maxStepMeters)
    }
    val axis = DoubleArray(positive.size * 2 - 1)
    for (i in positive.indices) {
        axis[positive.size - 1 + i] = positive[i]
        axis[positive.size - 1 - i] = -positive[i]
    }
    return axis
}

fun gradedAxisBounded(
    halfSpanMeters: Double,
    nearStepMeters: Double,
    stepsPerSide: Int = 24,
): DoubleArray {
    require(halfSpanMeters > 0.0 && nearStepMeters > 0.0 && stepsPerSide >= 1)
    if (halfSpanMeters <= nearStepMeters) {
        return doubleArrayOf(-halfSpanMeters, 0.0, halfSpanMeters)
    }
    val positive = mutableListOf(0.0)
    if (nearStepMeters * stepsPerSide >= halfSpanMeters) {
        val uniform = halfSpanMeters / stepsPerSide
        repeat(stepsPerSide) { positive.add(positive.last() + uniform) }
    } else {
        fun distance(ratio: Double): Double {
            var sum = 0.0
            var step = nearStepMeters
            repeat(stepsPerSide) {
                sum += step
                step *= ratio
            }
            return sum
        }
        var low = 1.0
        var high = 2.0
        while (distance(high) < halfSpanMeters && high < 1000.0) high *= 2.0
        repeat(60) {
            val mid = (low + high) / 2.0
            if (distance(mid) < halfSpanMeters) low = mid else high = mid
        }
        val ratio = (low + high) / 2.0
        var step = nearStepMeters
        repeat(stepsPerSide) {
            positive.add(positive.last() + step)
            step *= ratio
        }
    }
    positive[positive.lastIndex] = halfSpanMeters
    val axis = DoubleArray(positive.size * 2 - 1)
    for (i in positive.indices) {
        axis[positive.size - 1 + i] = positive[i]
        axis[positive.size - 1 - i] = -positive[i]
    }
    return axis
}

data class GlobalPixel(val x: Double, val y: Double)

fun globalPixelAt(point: GeoPoint, zoom: Int, tileSizePx: Int): GlobalPixel {
    val scale = (1 shl zoom) * tileSizePx.toDouble()
    return GlobalPixel(
        x = (point.longitude + 180.0) / 360.0 * scale,
        y = TileMath.latToTileY(point.latitude, zoom) * tileSizePx.toDouble(),
    )
}

data class TileSample(val tileX: Int, val tileY: Int, val pixelX: Int, val pixelY: Int)

fun tileSample(point: GeoPoint, zoom: Int, tileSizePx: Int): TileSample {
    val tiles = 1 shl zoom
    val max = tiles - 1e-9
    val worldX = ((point.longitude + 180.0) / 360.0 * tiles).coerceIn(0.0, max)
    val worldY = TileMath.latToTileY(point.latitude, zoom).coerceIn(0.0, max)
    val tileX = floor(worldX).toInt()
    val tileY = floor(worldY).toInt()
    return TileSample(
        tileX = tileX,
        tileY = tileY,
        pixelX = ((worldX - tileX) * tileSizePx).toInt().coerceIn(0, tileSizePx - 1),
        pixelY = ((worldY - tileY) * tileSizePx).toInt().coerceIn(0, tileSizePx - 1),
    )
}

fun normalizeDegrees(deg: Double): Double {
    var d = deg % 360.0
    if (d < 0.0) d += 360.0
    return d
}

fun cardinalDirection(deg: Double): String {
    val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return names[(normalizeDegrees(deg) / 45.0 + 0.5).toInt() % 8]
}
