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
    val cellSizeMeters: Double,
    val heightsMeters: FloatArray,
) {
    init {
        require(cols >= 2 && rows >= 2) { "grid needs at least 2x2 vertices" }
        require(heightsMeters.size == cols * rows) { "height count does not match grid dimensions" }
    }

    fun heightAt(col: Int, row: Int): Float = heightsMeters[row * cols + col]

    fun localEast(col: Int): Double = (col - (cols - 1) / 2.0) * cellSizeMeters

    fun localNorth(row: Int): Double = ((rows - 1) / 2.0 - row) * cellSizeMeters

    fun latLonAt(col: Int, row: Int): GeoPoint {
        val east = localEast(col)
        val north = localNorth(row)
        val distance = hypot(east, north)
        if (distance < 0.001) return origin
        return GeoMath.destination(origin, distance, Math.toDegrees(atan2(east, north)))
    }

    fun centerHeightMeters(): Double = heightAt(cols / 2, rows / 2).toDouble()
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
