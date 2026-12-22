package com.trailbook.app.ui.streetview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trailbook.app.AppContainer
import com.trailbook.core.format.NumFormat
import com.trailbook.core.geo.CoordinateFormat
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.streetview.Camera3D
import com.trailbook.core.streetview.StreetViewImagery
import com.trailbook.core.streetview.StreetViewTerrain
import com.trailbook.core.streetview.Vec3
import com.trailbook.core.streetview.cardinalDirection
import com.trailbook.core.streetview.normalizeDegrees
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StreetViewScreen(
    container: AppContainer,
    latitude: Double,
    longitude: Double,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by container.settings.collectAsState()
    val imagery = settings.streetViewImagery
    val terrain = settings.streetViewTerrain
    val exaggeration = settings.streetViewExaggeration.coerceIn(0.2f, 3.0f)
    var camera by remember(latitude, longitude) { mutableStateOf(Camera3D(pitchDeg = -8.0)) }
    var data by remember(latitude, longitude) { mutableStateOf<StreetViewData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    var interacting by remember { mutableStateOf(false) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var renderDistance by remember { mutableStateOf(settings.streetViewRenderDistanceMeters) }
    var loadedDistance by remember { mutableStateOf(settings.streetViewRenderDistanceMeters) }

    LaunchedEffect(latitude, longitude, imagery.id, terrain.id, loadedDistance, reloadTick) {
        error = null
        data = null
        try {
            withContext(Dispatchers.IO) {
                StreetViewLoader(
                    container.httpTransport,
                    container.fileSystem,
                    container.dataDir + "/streetview-tiles",
                    container.elevationService,
                ).load(
                    GeoPoint(latitude, longitude),
                    imagery,
                    terrain,
                    halfSpanMeters = loadedDistance.toDouble(),
                    onData = { newData -> scope.launch { data = newData } },
                )
            }
        } catch (e: Exception) {
            error = e.message ?: "3D view failed to load"
        }
    }

    val loaded = data
    val baseElevation = loaded?.grid?.centerHeightMeters()?.takeIf { !it.isNaN() } ?: 0.0
    val eyeHeight = settings.streetViewEyeHeightMeters.coerceIn(0.5f, 100.0f).toDouble()
    val renderCamera = camera.copy(
        eye = Vec3(0.0, 0.0, baseElevation + eyeHeight)
    )

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close 3D view")
                }
                Column {
                    Text("3D view", style = MaterialTheme.typography.titleLarge)
                    Text(
                        CoordinateFormat.format(GeoPoint(latitude, longitude), settings.coordinateFormat),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (loaded != null) {
                    StreetViewCanvas(
                        grid = loaded.grid,
                        imageryTiles = loaded.imageryTiles,
                        camera = renderCamera,
                        exaggeration = exaggeration.toDouble(),
                        stride = if (interacting) 2 else 1,
                        onCameraChange = { newCamera ->
                            camera = newCamera
                            interacting = true
                            settleJob?.cancel()
                            settleJob = scope.launch {
                                delay(250)
                                interacting = false
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        Modifier.align(Alignment.TopCenter).padding(8.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            "${cardinalDirection(camera.yawDeg)} ${normalizeDegrees(camera.yawDeg).roundToInt()}° · drag to look around, pinch to zoom",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                } else if (error != null) {
                    Column(
                        Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(error!!, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { reloadTick += 1 }) { Text("Retry") }
                    }
                } else {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Text(
                            "Loading 3D terrain…",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                if (loaded != null && !loaded.complete) {
                    Text(
                        "Loading nearest terrain and imagery…",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    )
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    "Terrain exaggeration ×${NumFormat.fixed(exaggeration.toDouble(), 1)}",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = exaggeration,
                    onValueChange = { value -> container.updateSettings { s -> s.copy(streetViewExaggeration = value) } },
                    valueRange = 0.2f..3.0f,
                    steps = 13,
                )
                Text(
                    "Rendering distance: ${NumFormat.fixed(renderDistance.toDouble(), 0)} m",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Slider(
                    value = renderDistance,
                    onValueChange = { value ->
                        renderDistance = value
                        container.updateSettings { s -> s.copy(streetViewRenderDistanceMeters = value) }
                    },
                    onValueChangeFinished = { loadedDistance = renderDistance },
                    valueRange = 100f..2000f,
                    steps = 18,
                )
                Text(
                    "Camera height above ground: ${NumFormat.fixed(settings.streetViewEyeHeightMeters.toDouble(), 1)} m",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Slider(
                    value = settings.streetViewEyeHeightMeters.coerceIn(0.5f, 100.0f),
                    onValueChange = { value -> container.updateSettings { s -> s.copy(streetViewEyeHeightMeters = value) } },
                    valueRange = 0.5f..100f,
                    steps = 198,
                )
                Text("Satellite imagery", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (source in StreetViewImagery.entries) {
                        FilterChip(
                            selected = settings.streetViewImageryId == source.id,
                            onClick = { container.updateSettings { it.copy(streetViewImageryId = source.id) } },
                            label = { Text(source.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                imagery.licenseNotice?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    "Terrain elevation",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (source in StreetViewTerrain.entries) {
                        FilterChip(
                            selected = settings.streetViewTerrainId == source.id,
                            onClick = { container.updateSettings { it.copy(streetViewTerrainId = source.id) } },
                            label = { Text(source.label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                loaded?.let { loadedData ->
                    val attribution = buildList {
                        add(loadedData.imageryAttribution)
                        add(loadedData.terrainAttribution)
                        if (loadedData.elevationFallbackUsed) add("Elevation: Open-Meteo fallback")
                        if (!loadedData.complete) {
                            add("Loading ${loadedData.imageryTiles.size}/${loadedData.imageryTilesExpected} imagery tiles")
                        } else if (loadedData.imageryTiles.size < loadedData.imageryTilesExpected) {
                            add("Imagery incomplete: ${loadedData.imageryTiles.size}/${loadedData.imageryTilesExpected} tiles")
                        }
                        if (loadedData.imageryTiles.isEmpty()) add("Imagery unavailable: elevation tint used")
                    }.joinToString(" · ")
                    Text(attribution, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}
