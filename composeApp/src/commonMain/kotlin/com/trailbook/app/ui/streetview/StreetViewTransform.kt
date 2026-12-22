package com.trailbook.app.ui.streetview

import androidx.compose.ui.graphics.Matrix
import com.trailbook.core.streetview.Affine2D

fun Affine2D.toComposeMatrix(): Matrix {
    val matrix = Matrix(FloatArray(16))
    matrix[0, 0] = a
    matrix[1, 0] = b
    matrix[3, 0] = tx
    matrix[0, 1] = d
    matrix[1, 1] = e
    matrix[3, 1] = ty
    matrix[2, 2] = 1f
    matrix[3, 3] = 1f
    return matrix
}
