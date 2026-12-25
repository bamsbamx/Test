package com.trailbook.app.ui.map

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class ElevationGrid(
    val centerLat: Double,
    val centerLon: Double,
    val topLat: Double,
    val leftLon: Double,
    val latStep: Double,
    val lonStep: Double,
    val cellSizeMeters: Double,
    val values: List<List<Double?>>,
    val mode: String,
) {
    val minElevation: Double get() = values.flatten().filterNotNull().minOrNull() ?: 0.0
    val maxElevation: Double get() = values.flatten().filterNotNull().maxOrNull() ?: 0.0

    fun slopeAt(row: Int, col: Int): Double {
        val left = values.getOrNull(row)?.getOrNull(col - 1) ?: return 0.0
        val right = values.getOrNull(row)?.getOrNull(col + 1) ?: return 0.0
        val up = values.getOrNull(row - 1)?.getOrNull(col) ?: return 0.0
        val down = values.getOrNull(row + 1)?.getOrNull(col) ?: return 0.0
        val dzdx = (right - left) / (2.0 * cellSizeMeters)
        val dzdy = (down - up) / (2.0 * cellSizeMeters)
        return Math.toDegrees(kotlin.math.atan(kotlin.math.sqrt(dzdx * dzdx + dzdy * dzdy)))
    }

    fun aspectAt(row: Int, col: Int): Double {
        val left = values.getOrNull(row)?.getOrNull(col - 1) ?: return 0.0
        val right = values.getOrNull(row)?.getOrNull(col + 1) ?: return 0.0
        val up = values.getOrNull(row - 1)?.getOrNull(col) ?: return 0.0
        val down = values.getOrNull(row + 1)?.getOrNull(col) ?: return 0.0
        val dzdx = (right - left) / (2.0 * cellSizeMeters)
        val dzdy = (down - up) / (2.0 * cellSizeMeters)
        var aspect = Math.toDegrees(kotlin.math.atan2(-dzdx, dzdy))
        if (aspect < 0) aspect += 360.0
        return aspect
    }

    fun cellColor(row: Int, col: Int): Color? {
        val elevation = values.getOrNull(row)?.getOrNull(col) ?: return null
        val minE = minElevation
        val maxE = maxElevation
        val range = (maxE - minE).coerceAtLeast(1.0)
        return when (mode) {
            "elevation" -> elevationColor((elevation - minE) / range)
            "slope" -> slopeColor(slopeAt(row, col))
            "aspect" -> aspectColor(aspectAt(row, col))
            "flat" -> if (slopeAt(row, col) < 5.0) Color(0xFF4CAF50).copy(alpha = 0.45f) else null
            "minmax" -> when {
                elevation >= maxE - range * 0.05 -> Color(0xFFE53935).copy(alpha = 0.5f)
                elevation <= minE + range * 0.05 -> Color(0xFF1E88E5).copy(alpha = 0.5f)
                else -> null
            }
            else -> null
        }
    }

    /**
     * Groups the grid cells by their display color so each group can be drawn as one
     * [org.maplibre.compose.layer.FillLayer] with a single constant color.
     */
    fun colorGroups(): List<Pair<Color, String>> {
        val groups = linkedMapOf<Color, MutableList<JsonObject>>()
        for (row in values.indices) {
            for (col in values[row].indices) {
                val color = cellColor(row, col) ?: continue
                val lat1 = topLat - row * latStep
                val lat2 = lat1 - latStep
                val lon1 = leftLon + col * lonStep
                val lon2 = lon1 + lonStep
                val ring = listOf(
                    lon1 to lat1, lon2 to lat1, lon2 to lat2, lon1 to lat2, lon1 to lat1,
                )
                val feature = buildJsonObject {
                    put("type", "Feature")
                    putJsonObject("properties") {}
                    putJsonObject("geometry") {
                        put("type", "Polygon")
                        putJsonArray("coordinates") {
                            addJsonArray {
                                for ((lon, lat) in ring) {
                                    addJsonArray {
                                        add(lon)
                                        add(lat)
                                    }
                                }
                            }
                        }
                    }
                }
                groups.getOrPut(color) { mutableListOf() }.add(feature)
            }
        }
        return groups.map { (color, features) ->
            color to buildJsonObject {
                put("type", "FeatureCollection")
                putJsonArray("features") {
                    features.forEach { add(it) }
                }
            }.toString()
        }
    }
}

private fun elevationColor(t: Double): Color = when {
    t < 0.2 -> Color(0xFF81C784).copy(alpha = 0.45f)
    t < 0.4 -> Color(0xFFFFD54F).copy(alpha = 0.45f)
    t < 0.6 -> Color(0xFFFFB74D).copy(alpha = 0.45f)
    t < 0.8 -> Color(0xFFE57373).copy(alpha = 0.45f)
    else -> Color(0xFFBDBDBD).copy(alpha = 0.55f)
}

private fun slopeColor(deg: Double): Color = when {
    deg < 10 -> Color(0xFF66BB6A).copy(alpha = 0.5f)
    deg < 20 -> Color(0xFFFFEE58).copy(alpha = 0.5f)
    deg < 30 -> Color(0xFFFFA726).copy(alpha = 0.5f)
    deg < 40 -> Color(0xFFEF5350).copy(alpha = 0.5f)
    else -> Color(0xFF8E24AA).copy(alpha = 0.55f)
}

private fun aspectColor(deg: Double): Color = when {
    deg < 45 || deg >= 315 -> Color(0xFFEF5350).copy(alpha = 0.5f)
    deg < 135 -> Color(0xFF66BB6A).copy(alpha = 0.5f)
    deg < 225 -> Color(0xFF42A5F5).copy(alpha = 0.5f)
    else -> Color(0xFFFFCA28).copy(alpha = 0.5f)
}
