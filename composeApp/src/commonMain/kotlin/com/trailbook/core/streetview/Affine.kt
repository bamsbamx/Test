package com.trailbook.core.streetview

data class Point2(val x: Float, val y: Float)

data class Affine2D(
    val a: Float,
    val b: Float,
    val d: Float,
    val e: Float,
    val tx: Float,
    val ty: Float,
) {
    fun mapX(x: Float, y: Float): Float = a * x + b * y + tx

    fun mapY(x: Float, y: Float): Float = d * x + e * y + ty
}

fun affineFromCorners(
    srcNW: Point2,
    srcNE: Point2,
    srcSW: Point2,
    dstNW: Point2,
    dstNE: Point2,
    dstSW: Point2,
): Affine2D? {
    val du = srcNE.x - srcNW.x
    val dv = srcSW.y - srcNW.y
    if (du == 0f || dv == 0f) return null
    val a = (dstNE.x - dstNW.x) / du
    val d = (dstNE.y - dstNW.y) / du
    val b = (dstSW.x - dstNW.x) / dv
    val e = (dstSW.y - dstNW.y) / dv
    return Affine2D(
        a = a,
        b = b,
        d = d,
        e = e,
        tx = dstNW.x - a * srcNW.x - b * srcNW.y,
        ty = dstNW.y - d * srcNW.x - e * srcNW.y,
    )
}
