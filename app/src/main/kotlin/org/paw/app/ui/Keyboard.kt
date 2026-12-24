package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.paw.app.model.noteName

// A keyboard to play with the fingers. Every finger has its own key; one that
// slides onto the next plays it; low on a key is loud and high on it soft.

private val WHITE = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private fun isBlack(pitch: Int) = pitch % 12 !in WHITE

/** Where one row of keys starts and how wide a white one is. */
internal class KeyRow(val first: Int, val whites: Int, val width: Float, val top: Float, val height: Float) {
    private val key = width / whites
    private fun whitePitch(i: Int) = first + 12 * (i / 7) + WHITE[i % 7]

    /** The key at a point, black ones first: they lie on top. */
    fun at(x: Float, y: Float): Int? {
        if (y < top || y >= top + height || x < 0f || x >= width) return null
        val i = (x / key).toInt().coerceIn(0, whites - 1)
        if (y < top + height * BLACK_H) {
            for (p in listOf(whitePitch(i) - 1, whitePitch(i) + 1)) if (isBlack(p)) blackRect(p)?.let { (l, r) -> if (x in l..r) return p }
        }
        return whitePitch(i)
    }

    fun whiteRects(): List<Triple<Int, Float, Float>> = (0 until whites).map { Triple(whitePitch(it), it * key, (it + 1) * key) }

    fun blackRect(pitch: Int): Pair<Float, Float>? {
        // Between the white key under it and the one over it.
        val i = (0 until whites).firstOrNull { whitePitch(it) == pitch - 1 } ?: return null
        if (i == whites - 1) return null
        val mid = (i + 1) * key
        return mid - key * 0.31f to mid + key * 0.31f
    }

    val blacks: List<Int> get() = (first until first + 12 * ((whites + 6) / 7)).filter { isBlack(it) && blackRect(it) != null }

    companion object { const val BLACK_H = 0.6f }
}

/** Keys from [lowest] (a C) up, in [rows] rows, the higher octaves on top. */
@Composable
internal fun Keyboard(
    lowest: Int,
    rows: Int,
    octaves: Int,
    color: Color,
    inKey: (Int) -> Boolean,
    onDown: (pitch: Int, velocity: Int, atMs: Long) -> Unit,
    onUp: (pitch: Int, atMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val held = remember { mutableStateMapOf<PointerId, Int>() }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val low by rememberUpdatedState(lowest)
    fun layout(w: Float, h: Float) = (0 until rows).map { r ->
        KeyRow(low + 12 * octaves * (rows - 1 - r), 7 * octaves, w, r * h / rows, h / rows - 2f)
    }
    // The keys must not stay down when the screen goes.
    DisposableEffect(Unit) {
        onDispose {
            for (p in held.values.toSet()) up(p, android.os.SystemClock.uptimeMillis())
            held.clear()
        }
    }
    Canvas(
        modifier.pointerInput(rows, octaves) {
            awaitEachGesture {
                fun velocity(row: KeyRow, y: Float): Int = (52 + 75 * ((y - row.top) / row.height).coerceIn(0f, 1f)).toInt()
                fun press(id: PointerId, at: Offset, ms: Long) {
                    val row = layout(size.width.toFloat(), size.height.toFloat()).firstOrNull { it.at(at.x, at.y) != null }
                    val pitch = row?.at(at.x, at.y)?.takeIf { it in 0..127 }
                    val was = held[id]
                    if (pitch == was) return
                    if (was != null) {
                        held.remove(id)
                        if (was !in held.values) up(was, ms)
                    }
                    if (pitch != null && row != null) {
                        held[id] = pitch
                        down(pitch, velocity(row, at.y), ms)
                    }
                }
                fun lift(id: PointerId, ms: Long) {
                    val was = held.remove(id) ?: return
                    if (was !in held.values) up(was, ms)
                }
                try {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    first.consume()
                    press(first.id, first.position, first.uptimeMillis)
                    do {
                        val event = awaitPointerEvent()
                        for (c in event.changes) {
                            if (c.pressed) press(c.id, c.position, c.uptimeMillis) else lift(c.id, c.uptimeMillis)
                            c.consume()
                        }
                    } while (event.changes.any { it.pressed })
                } finally {
                    // Also when the gesture is taken away.
                    for (id in held.keys.toList()) lift(id, android.os.SystemClock.uptimeMillis())
                }
            }
        },
    ) {
        val lit = held.values.toSet()
        for (row in layout(size.width, size.height)) drawKeys(row, lit, color, inKey)
    }
}

private val WhiteKey = Color(0xFFE9E8E3)
private val WhiteKeyOut = Color(0xFFB9B8B4)
private val BlackKey = Color(0xFF1B1C20)
private val BlackKeyOut = Color(0xFF3A3B40)

private fun DrawScope.drawKeys(row: KeyRow, lit: Set<Int>, color: Color, inKey: (Int) -> Boolean) {
    val r = CornerRadius(6.dp.toPx())
    val gap = 1.5f
    val label = android.graphics.Paint().apply {
        isAntiAlias = true
        this.color = android.graphics.Color.argb(150, 20, 20, 24)
        textSize = 12.dp.toPx()
        textAlign = android.graphics.Paint.Align.CENTER
    }
    for ((pitch, l, right) in row.whiteRects()) {
        val c = if (pitch in lit) color else if (inKey(pitch)) WhiteKey else WhiteKeyOut
        // Square at the top, where the black keys come out; round below.
        drawRect(c, Offset(l + gap, row.top), Size(right - l - 2 * gap, row.height * 0.5f))
        drawRoundRect(c, Offset(l + gap, row.top), Size(right - l - 2 * gap, row.height), r)
        if (pitch % 12 == 0) drawContext.canvas.nativeCanvas.drawText(noteName(pitch.toFloat()), (l + right) / 2, row.top + row.height - 12.dp.toPx(), label)
    }
    for (pitch in row.blacks) {
        val (l, right) = row.blackRect(pitch) ?: continue
        val c = if (pitch in lit) color else if (inKey(pitch)) BlackKey else BlackKeyOut
        drawRect(c, Offset(l, row.top), Size(right - l, row.height * KeyRow.BLACK_H * 0.5f))
        drawRoundRect(c, Offset(l, row.top), Size(right - l, row.height * KeyRow.BLACK_H), r)
    }
}
