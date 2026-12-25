package com.trailbook.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.trailbook.app.AppContainer
import com.trailbook.app.SystemTime
import com.trailbook.app.ui.map.ElevationGrid
import com.trailbook.app.ui.map.markersGeoJson
import com.trailbook.app.ui.map.pointGeoJson
import com.trailbook.app.ui.map.routesGeoJson
import com.trailbook.app.ui.map.trailbookBaseStyle
import com.trailbook.app.ui.map.tracksGeoJson
import com.trailbook.core.geo.CoordinateFormat
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.geo.SunriseSunset
import com.trailbook.core.model.Marker
import com.trailbook.core.model.TrackPoint
import com.trailbook.core.prefs.MapLayer
import com.trailbook.core.prefs.MapStyle
import com.trailbook.core.search.SearchResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.maplibre.compose.MaplibreComposable
import org.maplibre.compose.camera.CameraConstraints
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.camera.CameraUpdate
import org.maplibre.compose.expression.dsl.const
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.layer.CircleLayer
import org.maplibre.compose.layer.FillLayer
import org.maplibre.compose.layer.LineLayer
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.MapSnapshotException
import org.maplibre.compose.map.createMapRuntime
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.source.GeoJsonData
import org.maplibre.compose.source.rememberGeoJsonSource
import org.maplibre.spatialk.geojson.Position

@Composable
fun MapScreen(container: AppContainer) {
    val settings by container.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var selectedPoint by remember { mutableStateOf<TrackPoint?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<com.trailbook.core.search.PlaceResult>>(emptyList()) }
    var searchStatus by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showLayers by remember { mutableStateOf(false) }
    var elevationGrid by remember { mutableStateOf<ElevationGrid?>(null) }
    var elevationLookup by remember { mutableStateOf<Double?>(null) }
    var sunTimes by remember { mutableStateOf<com.trailbook.core.geo.SunTimes?>(null) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }
    var snapshotMessage by remember { mutableStateOf<String?>(null) }

    val mapStyle = MapStyle.byId(settings.mapStyleId)
    val baseStyle = remember(mapStyle) { trailbookBaseStyle(mapStyle) }

    val tracks = remember(settings.showTracksOnMap) {
        if (settings.showTracksOnMap) container.trackRepository.getAll() else emptyList()
    }
    val routes = remember(settings.showRoutesOnMap) {
        if (settings.showRoutesOnMap) container.routeRepository.getAll() else emptyList()
    }
    val markers = remember(settings.showMarkersOnMap) {
        if (settings.showMarkersOnMap) container.markerRepository.getAll() else emptyList()
    }

    val tracksData = remember(tracks) { tracksGeoJson(tracks) }
    val routesData = remember(routes) { routesGeoJson(routes) }
    val markersData = remember(markers) { markersGeoJson(markers) }
    val selectedData = remember(selectedPoint) { pointGeoJson(selectedPoint) }
    val gridGroups = remember(elevationGrid) { elevationGrid?.colorGroups().orEmpty() }

    val mapRuntime = remember {
        createMapRuntime { userAgent = "TrailBook/1.0 (https://github.com/bamsbamx/Test)" }
    }
    DisposableEffect(mapRuntime) { onDispose { mapRuntime.close() } }

    val mapContent: @Composable @MaplibreComposable () -> Unit = {
        val tracksSource = rememberGeoJsonSource(GeoJsonData.JsonString(tracksData))
        LineLayer(id = "tracks-casing", source = tracksSource) {
            color = const(Color.White)
            width = const(6.dp)
        }
        LineLayer(id = "tracks", source = tracksSource) {
            color = const(Color(0xFF1565C0))
            width = const(4.dp)
        }
        val routesSource = rememberGeoJsonSource(GeoJsonData.JsonString(routesData))
        LineLayer(id = "routes-casing", source = routesSource) {
            color = const(Color.White)
            width = const(6.dp)
        }
        LineLayer(id = "routes", source = routesSource) {
            color = const(Color(0xFF6A1B9A))
            width = const(4.dp)
        }
        val markersSource = rememberGeoJsonSource(GeoJsonData.JsonString(markersData))
        CircleLayer(id = "markers", source = markersSource) {
            color = const(Color(0xFFD32F2F))
            radius = const(6.dp)
            strokeColor = const(Color.White)
            strokeWidth = const(2.dp)
        }
        val selectedSource = rememberGeoJsonSource(GeoJsonData.JsonString(selectedData))
        CircleLayer(id = "selected-point", source = selectedSource) {
            color = const(Color(0xFFFFA000))
            radius = const(8.dp)
            strokeColor = const(Color.White)
            strokeWidth = const(2.dp)
        }
        for ((index, group) in gridGroups.withIndex()) {
            val (color, data) = group
            val source = rememberGeoJsonSource(GeoJsonData.JsonString(data))
            FillLayer(id = "elevation-grid-$index", source = source) {
                this.color = const(color)
            }
        }
    }

    val mapState = rememberMapState(
        runtime = mapRuntime,
        baseStyle = baseStyle,
        initialCameraPosition = CameraPosition(
            center = Position(latitude = 47.3769, longitude = 8.5417),
            zoom = 12.0,
        ),
        content = mapContent,
    )

    val snapshotter = remember(mapRuntime, baseStyle) {
        mapRuntime.createSnapshotter(baseStyle = baseStyle, content = mapContent)
    }
    DisposableEffect(snapshotter) { onDispose { snapshotter.close() } }

    val screenDensity = LocalDensity.current
    val screenLayoutDirection = LocalLayoutDirection.current

    fun onMapTap(lat: Double, lon: Double) {
        selectedPoint = TrackPoint(lat, lon, null, SystemTime.now())
        elevationLookup = null
        sunTimes = SunriseSunset.compute(lat, lon, SystemTime.now())
        lookupJob?.cancel()
        lookupJob = scope.launch {
            elevationLookup = try {
                container.elevationService.elevationAt(GeoPoint(lat, lon))
            } catch (e: Exception) {
                null
            }
        }
        if (settings.enabledLayers.isNotEmpty()) {
            lookupJob?.invokeOnCompletion {
                scope.launch {
                    elevationGrid = loadElevationGrid(container, lat, lon, mapState.cameraPosition.zoom.toInt(), settings.enabledLayers.first())
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        MaplibreMap(
            state = mapState,
            modifier = Modifier.fillMaxSize(),
            cameraConstraints = CameraConstraints {
                minZoom = 2.0
                maxZoom = mapStyle.maxZoom.toDouble()
            },
            interactions = MapInteractions {
                onClick { event ->
                    event.position?.let { pos -> onMapTap(pos.latitude, pos.longitude) }
                    ClickResult.Pass
                }
            },
        )

        Row(
            Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AssistChip(
                onClick = { showSearch = !showSearch },
                label = { Text("Search") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            )
            AssistChip(
                onClick = { showLayers = !showLayers },
                label = { Text("Layers") },
                leadingIcon = { Icon(Icons.Filled.Layers, contentDescription = null) },
            )
        }

        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End) {
            FloatingActionButton(onClick = {
                scope.launch {
                    mapState.animateCamera(CameraUpdate(zoom = mapState.cameraPosition.zoom + 1.0))
                }
            }) { Icon(Icons.Filled.Add, contentDescription = "Zoom in") }
            FloatingActionButton(onClick = {
                scope.launch {
                    mapState.animateCamera(CameraUpdate(zoom = mapState.cameraPosition.zoom - 1.0))
                }
            }, modifier = Modifier.padding(top = 8.dp)) { Icon(Icons.Filled.Remove, contentDescription = "Zoom out") }
        }

        if (showSearch) {
            ElevatedCard(Modifier.align(Alignment.TopCenter).padding(top = 52.dp).width(360.dp)) {
                Column(Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Place name or coordinates (DD / DM / UTM)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row {
                        TextButton(onClick = {
                            searching = true
                            searchStatus = null
                            scope.launch {
                                when (val result = container.geocodingService.search(searchQuery)) {
                                    is SearchResult.Places -> {
                                        searchResults = result.results
                                        if (result.results.isEmpty()) searchStatus = "No results"
                                    }
                                    is SearchResult.Coordinates -> {
                                        container.recentSearches.record(searchQuery, SystemTime.now())
                                        mapState.moveCamera(
                                            CameraUpdate(
                                                center = Position(latitude = result.point.latitude, longitude = result.point.longitude),
                                                zoom = 14.0,
                                            )
                                        )
                                        selectedPoint = TrackPoint(result.point.latitude, result.point.longitude, null, SystemTime.now())
                                        searchStatus = result.formatted
                                        searchResults = emptyList()
                                    }
                                    is SearchResult.Failure -> searchStatus = result.message
                                }
                                searching = false
                            }
                        }) { Text("Search") }
                        if (searching) CircularProgressIndicator(Modifier.padding(8.dp))
                    }
                    if (searchStatus != null) Text(searchStatus!!, style = MaterialTheme.typography.bodySmall)
                    if (searchResults.isNotEmpty()) {
                        LazyColumn(Modifier.width(336.dp)) {
                            items(searchResults) { place ->
                                TextButton(onClick = {
                                    container.recentSearches.record(searchQuery, SystemTime.now())
                                    mapState.moveCamera(
                                        CameraUpdate(
                                            center = Position(latitude = place.latitude, longitude = place.longitude),
                                            zoom = 14.0,
                                        )
                                    )
                                    selectedPoint = TrackPoint(place.latitude, place.longitude, null, SystemTime.now())
                                    showSearch = false
                                }) {
                                    Column {
                                        Text(place.name, style = MaterialTheme.typography.bodyMedium)
                                        Text(place.detail, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    val recents = container.recentSearches.all()
                    if (recents.isNotEmpty()) {
                        Text("Recent", style = MaterialTheme.typography.labelSmall)
                        Row {
                            for (recent in recents.take(3)) {
                                AssistChip(onClick = { searchQuery = recent.query }, label = { Text(recent.query, maxLines = 1) })
                            }
                        }
                    }
                }
            }
        }

        if (showLayers) {
            ElevatedCard(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 8.dp).width(260.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Map style", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (style in MapStyle.entries) {
                            FilterChip(
                                selected = settings.mapStyleId == style.id,
                                onClick = { container.updateSettings { it.copy(mapStyleId = style.id) } },
                                label = { Text(style.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Text("Terrain layers", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    for (layer in MapLayer.entries) {
                        val enabled = layer.id in settings.enabledLayers
                        FilterChip(
                            selected = enabled,
                            onClick = {
                                container.updateSettings { s ->
                                    s.copy(enabledLayers = if (enabled) s.enabledLayers - layer.id else s.enabledLayers + layer.id)
                                }
                                elevationGrid = null
                            },
                            label = { Text(layer.label) },
                        )
                        if (layer == MapLayer.AVALANCHE_RISK && enabled) {
                            Text(
                                "No free avalanche-bulletin data source is available; this overlay is a documented limitation.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        selectedPoint?.let { point ->
            ElevatedCard(Modifier.align(Alignment.BottomStart).padding(12.dp).width(340.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Selected location", style = MaterialTheme.typography.titleSmall)
                    Text(
                        CoordinateFormat.format(GeoPoint(point.latitude, point.longitude), settings.coordinateFormat),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val elevation = elevationLookup
                    Text(
                        if (elevation != null) "Elevation: ${com.trailbook.core.format.NumFormat.fixed(elevation, 0)} m"
                        else "Elevation: unavailable (offline or lookup failed)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    sunTimes?.let { times ->
                        Text(
                            when {
                                times.polarDay -> "Polar day: sun does not set"
                                times.polarNight -> "Polar night: sun does not rise"
                                else -> "Sunrise ${times.sunriseEpochMillis?.let { formatClock(it) } ?: "--"} - Sunset ${times.sunsetEpochMillis?.let { formatClock(it) } ?: "--"}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row {
                        TextButton(onClick = {
                            val marker = Marker(
                                id = com.trailbook.app.Ids.next(),
                                name = "Marker " + com.trailbook.core.format.NumFormat.fixed(point.latitude, 3),
                                latitude = point.latitude,
                                longitude = point.longitude,
                                elevation = elevationLookup,
                                createdAt = SystemTime.now(),
                                listId = settings.defaultMarkerListId,
                            )
                            container.markerRepository.save(marker)
                            snapshotMessage = "Marker saved"
                        }) { Text("Add marker") }
                        TextButton(onClick = {
                            scope.launch {
                                snapshotMessage = try {
                                    val image = snapshotter.capture(DpSize(1024.dp, 768.dp)) {
                                        cameraPosition = mapState.cameraPosition
                                        density = screenDensity
                                        layoutDirection = screenLayoutDirection
                                        textLocale = mapState.textLocale
                                    }
                                    val png = com.trailbook.platform.ImageCodec.encodePng(image)
                                    if (png != null && container.fileSharer.saveToDownloads("trailbook-map.png", png)) {
                                        "Map snapshot saved as trailbook-map.png"
                                    } else {
                                        "Snapshot could not be written"
                                    }
                                } catch (e: MapSnapshotException) {
                                    "Snapshot failed: ${e.message}"
                                } catch (e: Exception) {
                                    "Snapshot failed: ${e.message}"
                                }
                            }
                        }) { Text("Snapshot") }
                    }
                    if (snapshotMessage != null) {
                        Text(snapshotMessage!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

private suspend fun loadElevationGrid(
    container: AppContainer,
    lat: Double,
    lon: Double,
    zoom: Int,
    mode: String,
): ElevationGrid? = try {
    val spanDeg = when {
        zoom >= 14 -> 0.02
        zoom >= 12 -> 0.08
        zoom >= 10 -> 0.3
        else -> 1.0
    }
    val n = 10
    val topLat = lat + spanDeg / 2
    val leftLon = lon - spanDeg / 2
    val latStep = spanDeg / n
    val lonStep = spanDeg / n
    val points = mutableListOf<GeoPoint>()
    for (row in 0..n) {
        for (col in 0..n) {
            points.add(GeoPoint(topLat - row * latStep, leftLon + col * lonStep))
        }
    }
    val elevations = container.elevationService.elevationFor(points)
    val values = (0..n).map { row ->
        (0..n).map { col -> elevations.getOrNull(row * (n + 1) + col) }
    }
    val cellSize = com.trailbook.core.geo.GeoMath.haversineMeters(
        GeoPoint(topLat, leftLon), GeoPoint(topLat - latStep, leftLon)
    )
    ElevationGrid(lat, lon, topLat, leftLon, latStep, lonStep, cellSize, values, mode)
} catch (e: Exception) {
    null
}

internal fun formatClock(epochMillis: Long): String {
    val instant = kotlin.time.Instant.fromEpochMilliseconds(epochMillis)
    return com.trailbook.core.format.Str.fmt(
        "%02d:%02d",
        (instant.epochSeconds / 3600) % 24,
        (instant.epochSeconds / 60) % 60,
    )
}
