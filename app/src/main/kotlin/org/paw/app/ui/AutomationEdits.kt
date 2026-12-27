package org.paw.app.ui

import kotlin.math.roundToLong
import org.paw.app.model.MAX_MIX_POINTS
import org.paw.app.model.MixPoint
import org.paw.app.model.Track

/** Volume rides the existing fader, pan offsets it, and an automated send
 *  takes over its slider. Clearing a curve always restores its base setting. */
internal sealed class MixLane(val low: Float, val high: Float) {
    object Volume : MixLane(0f, 2f)
    object Pan : MixLane(-2f, 2f)
    data class SendLevel(val bus: Int) : MixLane(0f, 1f)

    fun base(track: Track): Float = when (this) {
        Volume -> 1f
        Pan -> 0f
        is SendLevel -> track.sends.find { it.bus == bus }?.gain ?: 0f
    }

    fun points(track: Track): List<MixPoint> = when (this) {
        Volume -> track.gainAutomation
        Pan -> track.panAutomation
        is SendLevel -> track.sends.find { it.bus == bus }?.automation.orEmpty()
    }

    fun apply(track: Track, points: List<MixPoint>): Track = when (this) {
        Volume -> track.copy(gainAutomation = points)
        Pan -> track.copy(panAutomation = points)
        is SendLevel -> track.copy(sends = track.sends.map { if (it.bus == bus) it.copy(automation = points) else it })
    }

    /** The nearest free frame on this side of the neighbours. A moving
     *  point cannot replace one of them, even on a coarse snap grid. */
    fun move(points: List<MixPoint>, index: Int, frame: Long, value: Float): MixPoint {
        val first = points.getOrNull(index - 1)?.let { it.frame + 1 } ?: 0L
        val last = points.getOrNull(index + 1)?.let { it.frame - 1 } ?: Int.MAX_VALUE.toLong()
        return MixPoint(frame.coerceIn(first, last), value.coerceIn(low, high))
    }
}

/** Upsert for a tap, replace by index for a drag. The cap still allows
 *  selecting or editing a point on a full lane. */
internal fun List<MixPoint>.putPoint(point: MixPoint, moving: Int? = null): List<MixPoint>? {
    val at = moving ?: binarySearchBy(point.frame) { it.frame }
    if (at < 0 && size >= MAX_MIX_POINTS) return null
    return toMutableList().apply {
        if (at >= 0) this[at] = point else add(-at - 1, point)
    }
}

/** Frames remain integral even zoomed far into a long song. */
internal data class MixWindow(val first: Long, val span: Long) {
    val last get() = first + span

    fun keepInside(end: Long): MixWindow {
        val width = span.coerceIn(1, end)
        return MixWindow(first.coerceIn(0, end - width), width)
    }

    fun zoom(center: Long, width: Long, end: Long): MixWindow {
        val newSpan = width.coerceIn(1, end)
        val anchor = (center.coerceIn(first, last) - first).toDouble() / span
        return MixWindow(center - (newSpan * anchor).roundToLong(), newSpan).keepInside(end)
    }

    fun showing(frame: Long, end: Long): MixWindow =
        if (frame in first..last) this else copy(first = frame - span / 2).keepInside(end)
}
