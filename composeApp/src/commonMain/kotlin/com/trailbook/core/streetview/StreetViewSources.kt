package com.trailbook.core.streetview

enum class TerrainEncoding {
    TERRARIUM,
    MAPBOX;

    fun decode(r: Int, g: Int, b: Int): Double = when (this) {
        TERRARIUM -> r * 256.0 + g + b / 256.0 - 32768.0
        MAPBOX -> -10000.0 + (r * 65536.0 + g * 256.0 + b) * 0.1
    }
}

enum class StreetViewImagery(
    val id: String,
    val label: String,
    val urlPattern: String,
    val maxZoom: Int,
    val attribution: String,
    val licenseNotice: String? = null,
) {
    ESRI(
        "esri",
        "Esri satellite",
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
        19,
        "Imagery © Esri, Maxar, Earthstar Geographics",
    ),
    GOOGLE(
        "google",
        "Google satellite",
        "https://mt1.google.com/vt/lyrs=s&x={x}&y={y}&z={z}",
        20,
        "Imagery © Google",
        "Direct use of Google tile endpoints requires a Google Maps Platform license; the official Google Maps SDK is the production-compliant option.",
    ),
    ;

    companion object {
        fun byId(id: String?): StreetViewImagery = entries.firstOrNull { it.id == id } ?: ESRI
    }
}

enum class StreetViewTerrain(
    val id: String,
    val label: String,
    val urlPattern: String,
    val encoding: TerrainEncoding,
    val maxZoom: Int,
    val attribution: String,
    val requiresApiKey: Boolean = false,
) {
    AWS(
        "aws_terrarium",
        "AWS terrain (Terrarium)",
        "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png",
        TerrainEncoding.TERRARIUM,
        15,
        "Terrain © Mapzen / AWS open data",
    ),
    MAPTILER(
        "maptiler",
        "MapTiler terrain RGB",
        "https://api.maptiler.com/tiles/terrain-rgb/{z}/{x}/{y}.png?key={key}",
        TerrainEncoding.MAPBOX,
        14,
        "Terrain © MapTiler",
        requiresApiKey = true,
    ),
    ;

    companion object {
        fun byId(id: String?): StreetViewTerrain = entries.firstOrNull { it.id == id } ?: AWS
    }
}

fun streetViewTileUrl(pattern: String, z: Int, x: Int, y: Int, apiKey: String = ""): String = pattern
    .replace("{z}", z.toString())
    .replace("{x}", x.toString())
    .replace("{y}", y.toString())
    .replace("{key}", apiKey)
