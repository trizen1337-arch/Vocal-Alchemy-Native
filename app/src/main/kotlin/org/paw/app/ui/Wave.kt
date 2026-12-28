package org.paw.app.ui

import org.paw.app.PeakData
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.floor
import kotlin.math.sqrt

// How a take looks: one solid shape with a smooth edge, at any zoom and any
// level. It is made of one line per pixel column, from as far up as the sound
// goes in that column to as far down.

/** Columns to a tile. A tile is worked out once and then only moved about. */
internal const val WAVE_TILE = 512

/** Whether a tile that stays in sight becomes a picture: a few hundred lines a
 *  lane, sixty times a second, are most of what a phone draws while a song
 *  plays, and moving a picture is next to nothing. */
internal const val WAVE_PICTURES = true

/** Room around the lines in that picture: they are wider than their column. */
internal const val WAVE_EDGE = 1

/** The lines of a tile, and once it has been seen for a while the picture of them. */
internal class WaveTile(val lines: FloatArray) {
    var picture: androidx.compose.ui.graphics.ImageBitmap? = null
    var seen = 0
    var drawnAt = 0L
}

/** [lines] as [wavePen] draws them, without their colour. */
internal fun wavePicture(lines: FloatArray, height: Int): androidx.compose.ui.graphics.ImageBitmap {
    val image = androidx.compose.ui.graphics.ImageBitmap(lines.size / 4 + 2 * WAVE_EDGE, height.coerceAtLeast(1), androidx.compose.ui.graphics.ImageBitmapConfig.Alpha8)
    val canvas = androidx.compose.ui.graphics.Canvas(image)
    canvas.translate(WAVE_EDGE.toFloat(), 0f)
    canvas.nativeCanvas.drawLines(lines, wavePen(-1))
    return image
}

/** Half the height of silence, so that it reads as a line and not as a hole. */
private const val HAIR = 0.75f

internal fun wavePen(color: Int) = android.graphics.Paint().apply {
    this.color = color
    isAntiAlias = true
    // Each line laps halfway over the next: no seams, and a soft edge.
    strokeWidth = 2f
}

/**
 * The lines for pixel columns [first] until [first] + [cols] of a clip that
 * is [total] columns wide, for Canvas.drawLines: x runs from 0 at [first].
 * Column c shows the take from frame [srcStart] + c * [perPx] on, and nothing
 * that comes after it.
 */
internal fun waveLines(
    peaks: PeakData,
    srcStart: Long,
    perPx: Double,
    first: Int,
    cols: Int,
    total: Int,
    height: Float,
    margin: Float,
    gain: Float = 1f,
): FloatArray {
    val level = peaks.levelFor(perPx.toFloat())
    // Peaks are square roots of the level, which is about how loud it is to
    // the ear; the clip's volume scales them by its own root.
    val scale = sqrt(gain) / PeakData.FULL
    // One column more on each side, for the edge to look at.
    val up = FloatArray(cols + 2)
    val down = FloatArray(cols + 2)
    for (i in 0 until cols + 2) {
        val c = first + i - 1
        if (c < 0 || c >= total) continue
        up[i] = (level.across(srcStart + c * perPx, perPx, 1) * scale).coerceIn(0f, 1f)
        down[i] = (-level.across(srcStart + c * perPx, perPx, 0) * scale).coerceIn(0f, 1f)
    }
    val mid = height / 2f
    val amp = mid - margin
    val out = FloatArray(cols * 4)
    for (i in 1..cols) {
        val at = 4 * (i - 1)
        out[at] = i - 0.5f
        out[at + 1] = mid - (filled(up, i) * amp).coerceAtLeast(HAIR)
        out[at + 2] = i - 0.5f
        out[at + 3] = mid + (filled(down, i) * amp).coerceAtLeast(HAIR)
    }
    return out
}

/** Where a column falls short of the line between its neighbours it is
 *  brought up to it: the chance of a cycle's peak falling in one pixel or the
 *  next makes a comb of an even note. Peaks themselves stay as they are. */
private fun filled(v: FloatArray, i: Int) = maxOf(v[i], (v[i - 1] + v[i + 1]) / 2f)

/**
 * The highest ([side] 1) or lowest ([side] 0) the take goes over the [n]
 * frames from [from] on. Closer in than one bucket it is the way from one
 * bucket to the next, so zooming in gives slopes and not stairs.
 */
private fun PeakData.across(from: Double, n: Double, side: Int): Float {
    val last = data.size / 2 - 1
    if (last < 0) return 0f
    if (n < bucketFrames) {
        val at = (from + n / 2) / bucketFrames - 0.5
        val b = floor(at).toInt()
        val part = (at - b).toFloat()
        val here = data[2 * b.coerceIn(0, last) + side]
        val next = data[2 * (b + 1).coerceIn(0, last) + side]
        return here + (next - here) * part
    }
    val b0 = (from / bucketFrames).toInt().coerceIn(0, last)
    val b1 = ((from + n - 1) / bucketFrames).toInt().coerceIn(b0, last)
    var most = 0
    for (b in b0..b1) {
        val v = data[2 * b + side].toInt()
        most = if (side == 1) maxOf(most, v) else minOf(most, v)
    }
    return most.toFloat()
}
