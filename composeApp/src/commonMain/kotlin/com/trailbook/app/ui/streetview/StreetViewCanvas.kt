package com.trailbook.app.ui.streetview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.trailbook.core.streetview.Camera3D
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.normalizeDegrees

@Composable
fun StreetViewCanvas(
    grid: TerrainGrid,
    imageryTiles: List<ImageryTile>,
    camera: Camera3D,
    exaggeration: Double,
    stride: Int = 1,
    onCameraChange: (Camera3D) -> Unit,
    modifier: Modifier = Modifier,
) {
    val painter = remember(grid, imageryTiles) { StreetViewPainter(grid, imageryTiles) }
    val currentCamera by rememberUpdatedState(camera)
    val currentOnChange by rememberUpdatedState(onCameraChange)
    Canvas(
        modifier = modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                val cam = currentCamera
                val degreesPerPx = cam.fovYDeg / size.height.coerceAtLeast(1)
                currentOnChange(
                    cam.copy(
                        yawDeg = normalizeDegrees(cam.yawDeg - pan.x * degreesPerPx),
                        pitchDeg = (cam.pitchDeg + pan.y * degreesPerPx).coerceIn(-85.0, 85.0),
                        fovYDeg = (cam.fovYDeg / zoom).coerceIn(25.0, 90.0),
                    )
                )
            }
        }
    ) {
        painter.draw(this, camera, exaggeration, stride, size.width.toFloat(), size.height.toFloat())
    }
}
