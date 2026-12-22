package com.trailbook.app.ui.map

import com.trailbook.core.prefs.MapStyle
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.maplibre.compose.style.BaseStyle

fun trailbookBaseStyle(style: MapStyle): BaseStyle.Json = BaseStyle.Json {
    put("version", 8)
    put("name", "TrailBook ${style.label}")
    putJsonObject("sources") {
        putJsonObject("raster") {
            put("type", "raster")
            putJsonArray("tiles") { add(style.urlPattern) }
            put("tileSize", 256)
            put("maxzoom", style.maxZoom)
            put("attribution", style.attribution)
        }
    }
    putJsonArray("layers") {
        addJsonObject {
            put("id", "raster")
            put("type", "raster")
            put("source", "raster")
        }
    }
}
