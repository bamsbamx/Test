package com.trailbook.core.elevation

import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.net.HttpRequest
import com.trailbook.core.net.HttpTransport

class ElevationService(private val transport: HttpTransport) {

    suspend fun elevationAt(point: GeoPoint): Double? =
        elevationFor(listOf(point)).firstOrNull()

    suspend fun elevationFor(points: List<GeoPoint>): List<Double?> {
        val results = mutableListOf<Double?>()
        for (chunk in points.chunked(50)) {
            val coords = chunk.joinToString("|") { "${it.latitude},${it.longitude}" }
            val url = "https://api.open-meteo.com/v1/elevation?latitude=$coords"
            val response = transport.execute(HttpRequest(url))
            if (!response.isSuccessful) throw HttpTransport.HttpException(response.status, "Elevation request failed: ${response.status}")
            val text = response.text()
            val start = text.indexOf('[')
            val end = text.lastIndexOf(']')
            val parsed = if (start < 0 || end <= start) {
                emptyList()
            } else {
                text.substring(start + 1, end).split(',').map { it.trim().toDoubleOrNull() }
            }
            results.addAll(List(chunk.size) { parsed.getOrNull(it) })
        }
        return results
    }
}
