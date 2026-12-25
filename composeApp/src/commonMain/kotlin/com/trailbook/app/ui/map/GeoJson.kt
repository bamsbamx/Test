package com.trailbook.app.ui.map

import com.trailbook.core.model.Marker
import com.trailbook.core.model.Route
import com.trailbook.core.model.Track
import com.trailbook.core.model.TrackPoint
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

fun tracksGeoJson(tracks: List<Track>): String = featureCollection(
    tracks.filter { it.points.size >= 2 }.map { track ->
        lineFeature(track.points.map { it.latitude to it.longitude })
    },
)

fun routesGeoJson(routes: List<Route>): String = featureCollection(
    routes.filter { it.points.size >= 2 }.map { route ->
        lineFeature(route.points.map { it.latitude to it.longitude })
    },
)

fun markersGeoJson(markers: List<Marker>): String = featureCollection(
    markers.map { marker ->
        pointFeature(marker.latitude, marker.longitude) {
            put("name", marker.name)
        }
    },
)

fun pointGeoJson(point: TrackPoint?): String = featureCollection(
    point?.let { listOf(pointFeature(it.latitude, it.longitude)) } ?: emptyList(),
)

private fun featureCollection(features: List<JsonObject>): String = buildJsonObject {
    put("type", "FeatureCollection")
    putJsonArray("features") {
        features.forEach { add(it) }
    }
}.toString()

private fun lineFeature(points: List<Pair<Double, Double>>): JsonObject = buildJsonObject {
    put("type", "Feature")
    putJsonObject("properties") {}
    putJsonObject("geometry") {
        put("type", "LineString")
        putJsonArray("coordinates") {
            for ((lat, lon) in points) {
                addJsonArray {
                    add(lon)
                    add(lat)
                }
            }
        }
    }
}

private fun pointFeature(
    lat: Double,
    lon: Double,
    properties: JsonObjectBuilder.() -> Unit = {},
): JsonObject = buildJsonObject {
    put("type", "Feature")
    putJsonObject("properties", properties)
    putJsonObject("geometry") {
        put("type", "Point")
        putJsonArray("coordinates") {
            add(lon)
            add(lat)
        }
    }
}
