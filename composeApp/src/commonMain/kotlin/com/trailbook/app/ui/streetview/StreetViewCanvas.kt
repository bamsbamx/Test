package com.trailbook.app.ui.streetview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import com.trailbook.core.streetview.Camera3D
import com.trailbook.core.streetview.TerrainGrid
import com.trailbook.core.streetview.StreetViewRenderer
import com.trailbook.core.streetview.normalizeDegrees

@Composable
fun StreetViewCanvas(
    grid: TerrainGrid,
    cellColorsArgb: IntArray?,
    camera: Camera3D,
    exaggeration: Double,
    stride: Int = 1,
    onCameraChange: (Camera3D) -> Unit,
    modifier: Modifier = Modifier,
) {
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
        val widthPx = size.width.toDouble()
        val heightPx = size.height.toDouble()
        drawRect(Color(argb(StreetViewRenderer.GROUND_ARGB)))
        val horizon = camera.horizonY(heightPx).coerceIn(0.0, heightPx)
        if (horizon > 0.0) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color(argb(0xFF5C8FD6.toInt())),
                        Color(argb(StreetViewRenderer.SKY_HORIZON_ARGB)),
                    )
                ),
                size = Size(widthPx.toFloat(), horizon.toFloat()),
            )
        }
        val scene = StreetViewRenderer.buildScene(grid, cellColorsArgb, camera, widthPx, heightPx, exaggeration, stride)
        for (cell in scene) {
            val path = Path()
            path.moveTo(cell.corners[0].x.toFloat(), cell.corners[0].y.toFloat())
            for (i in 1 until cell.corners.size) {
                path.lineTo(cell.corners[i].x.toFloat(), cell.corners[i].y.toFloat())
            }
            path.close()
            drawPath(path, Color(argb(cell.colorArgb)))
        }
    }
}

private fun argb(argb: Int): Long = argb.toLong() and 0xFFFFFFFFL
