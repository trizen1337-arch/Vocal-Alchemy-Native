package org.paw.app.social

import kotlin.math.abs

const val MAX_PICTURE_ZOOM = 6f

data class CropState(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f, val turn: Int = 0)

data class CropView(
    val turn: Int,
    val zoom: Float,
    val rw: Float,
    val rh: Float,
    val sw: Float,
    val sh: Float,
    val x: Float,
    val y: Float,
    val cx: Float,
    val cy: Float,
)

private data class CropDims(val rw: Float, val rh: Float, val sw: Float, val sh: Float)

private fun pictureTurn(turn: Int) = ((turn % 4) + 4) % 4

private fun turnedSize(width: Float, height: Float, turn: Int) = if (pictureTurn(turn) % 2 == 1) height to width else width to height

private fun dimsOf(sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float, turn: Int, zoom: Float): CropDims {
    val (rw, rh) = turnedSize(sourceWidth, sourceHeight, turn)
    val base = minOf(rw / frameWidth, rh / frameHeight)
    return CropDims(rw, rh, frameWidth * base / zoom, frameHeight * base / zoom)
}

fun cropView(state: CropState, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropView {
    val turn = pictureTurn(state.turn)
    val zoom = state.zoom.coerceIn(1f, MAX_PICTURE_ZOOM)
    val d = dimsOf(sourceWidth, sourceHeight, frameWidth, frameHeight, turn, zoom)
    val roomX = maxOf(0f, d.rw - d.sw)
    val roomY = maxOf(0f, d.rh - d.sh)
    val x = (state.x.coerceIn(0f, 1f) * d.rw - d.sw / 2f).coerceIn(0f, roomX)
    val y = (state.y.coerceIn(0f, 1f) * d.rh - d.sh / 2f).coerceIn(0f, roomY)
    return CropView(turn, zoom, d.rw, d.rh, d.sw, d.sh, x, y, x + d.sw / 2f, y + d.sh / 2f)
}

fun settleCrop(state: CropState, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropState {
    val v = cropView(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    return CropState(v.zoom, v.cx / v.rw, v.cy / v.rh, v.turn)
}

fun moveCrop(state: CropState, dx: Float, dy: Float, boxWidth: Float, boxHeight: Float, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropState {
    val v = cropView(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val cur = settleCrop(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val cx = v.cx - dx * v.sw / maxOf(1f, boxWidth)
    val cy = v.cy - dy * v.sh / maxOf(1f, boxHeight)
    return settleCrop(cur.copy(x = cx / v.rw, y = cy / v.rh), sourceWidth, sourceHeight, frameWidth, frameHeight)
}

fun zoomCrop(state: CropState, zoom: Float, anchorX: Float, anchorY: Float, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropState {
    val v = cropView(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val z = zoom.coerceIn(1f, MAX_PICTURE_ZOOM)
    val ax = anchorX.coerceIn(0f, 1f)
    val ay = anchorY.coerceIn(0f, 1f)
    val pointX = v.x + ax * v.sw
    val pointY = v.y + ay * v.sh
    val d = dimsOf(sourceWidth, sourceHeight, frameWidth, frameHeight, v.turn, z)
    return settleCrop(CropState(z, (pointX + (0.5f - ax) * d.sw) / d.rw, (pointY + (0.5f - ay) * d.sh) / d.rh, v.turn), sourceWidth, sourceHeight, frameWidth, frameHeight)
}

fun gestureCrop(state: CropState, fromX: Float, fromY: Float, toX: Float, toY: Float, factor: Float, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropState {
    val v = cropView(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val z = (v.zoom * factor).coerceIn(1f, MAX_PICTURE_ZOOM)
    val ax = fromX.coerceIn(0f, 1f)
    val ay = fromY.coerceIn(0f, 1f)
    val bx = toX.coerceIn(0f, 1f)
    val by = toY.coerceIn(0f, 1f)
    val pointX = v.x + ax * v.sw
    val pointY = v.y + ay * v.sh
    val d = dimsOf(sourceWidth, sourceHeight, frameWidth, frameHeight, v.turn, z)
    return settleCrop(CropState(z, (pointX + (0.5f - bx) * d.sw) / d.rw, (pointY + (0.5f - by) * d.sh) / d.rh, v.turn), sourceWidth, sourceHeight, frameWidth, frameHeight)
}

private fun fromTurn(qx: Float, qy: Float, turn: Int): Pair<Float, Float> = when (turn) {
    1 -> qy to -qx
    2 -> -qx to -qy
    3 -> -qy to qx
    else -> qx to qy
}

private fun intoTurn(ox: Float, oy: Float, turn: Int): Pair<Float, Float> = when (turn) {
    1 -> -oy to ox
    2 -> -ox to -oy
    3 -> oy to -ox
    else -> ox to oy
}

fun rotateCrop(state: CropState, direction: Int, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): CropState {
    val v = cropView(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val step = if (direction < 0) -1 else 1
    val nextTurn = pictureTurn(v.turn + step)
    val (ox, oy) = fromTurn(v.cx - v.rw / 2f, v.cy - v.rh / 2f, v.turn)
    val (qx, qy) = intoTurn(ox, oy, nextTurn)
    val (rw, rh) = turnedSize(sourceWidth, sourceHeight, nextTurn)
    return settleCrop(CropState(v.zoom, (rw / 2f + qx) / rw, (rh / 2f + qy) / rh, nextTurn), sourceWidth, sourceHeight, frameWidth, frameHeight)
}

fun cropUnchanged(state: CropState, sourceWidth: Float, sourceHeight: Float, frameWidth: Float, frameHeight: Float): Boolean {
    val a = settleCrop(state, sourceWidth, sourceHeight, frameWidth, frameHeight)
    val b = settleCrop(CropState(), sourceWidth, sourceHeight, frameWidth, frameHeight)
    return a.turn == b.turn && abs(a.zoom - b.zoom) < 1e-6f && abs(a.x - b.x) < 1e-6f && abs(a.y - b.y) < 1e-6f
}
