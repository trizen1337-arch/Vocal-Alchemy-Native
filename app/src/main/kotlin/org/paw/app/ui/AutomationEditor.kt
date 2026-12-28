package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong
import org.paw.app.SongController
import org.paw.app.model.*

@Composable
private fun Tools(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun AutomationEditor(controller: SongController, track: Track, lane: MixLane,
                              select: (MixLane) -> Unit, modifier: Modifier) {
    val song = controller.song
    val color = trackColor(track)
    val points = lane.points(track)
    val base = lane.base(track)
    val beat = song.framesPerSongBeat
    val rate = song.sampleRate
    val limit = Int.MAX_VALUE.toLong()
    // Asked for where it is needed: the page itself doesn't follow the song.
    fun head() = controller.playheadFrame.coerceIn(0L, limit)
    val end = remember(song.tracks, beat, song.beatsPerBar, song.loopEnd, lane) {
        maxOf(song.endFrame, song.loopEnd, (song.framesPerBar * 4).roundToLong(),
            points.lastOrNull()?.frame ?: 0L, androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { head() }).coerceAtMost(limit)
    }
    var view by remember(track.id) { mutableStateOf(MixWindow(0, end)) }
    val window = view.keepInside(end)
    var snap by remember { mutableStateOf(false) }
    var clear by remember(lane) { mutableStateOf(false) }
    var selected by remember(lane) { mutableStateOf<Long?>(null) }
    var draft by remember(lane, points) { mutableStateOf<List<MixPoint>?>(null) }
    val line = draft ?: points
    val index = line.indexOfFirst { it.frame == selected }
    val point = line.getOrNull(index)
    fun value(v: Float) = if (lane == MixLane.Pan) formatPan((track.pan + v).coerceIn(-1f, 1f)) else formatDb(v)
    fun commit(next: List<MixPoint>) = controller.setMixRouting(lane.apply(track, next))
    fun full() { controller.message = "This lane holds up to $MAX_MIX_POINTS points" }
    fun nudge(frames: Long, delta: Float) {
        if (point == null) return
        val moved = lane.move(line, index, point.frame + frames, point.value + delta)
        selected = moved.frame
        view = window.showing(moved.frame, maxOf(end, moved.frame))
        line.putPoint(moved, index)?.let(::commit)
    }

    PanelBody(modifier) {
        Tools {
            fun label(title: String, key: MixLane) = title + if (key.points(track).isEmpty()) "" else " •"
            @Composable fun choice(title: String, key: MixLane) {
                AppButton(label(title, key), { select(key) }, accent = color, filled = lane == key, padding = 10.dp)
            }
            choice("Volume", MixLane.Volume)
            choice("Pan", MixLane.Pan)
            for (send in track.sends) choice("Send · " + song.track(send.bus)?.name, MixLane.SendLevel(send.bus))
        }
        Standing(if (point == null) "Playhead" else "Point ${index + 1} / ${line.size}", color) {
            val position = point?.frame ?: head()
            formatTime(position, rate) to value(point?.value ?: line.valueAt(position, base))
        }
        // Preview by replacing the engine snapshot. A finger lift writes one
        // undo entry. Navigation or a cancelled gesture restores the saved mix.
        Canvas(Modifier.fillMaxWidth().height(154.dp).background(Colors.well, RoundedCornerShape(12.dp))
            .testTag("mix-curve").semantics { contentDescription = "Automation curve, tap to add or drag a point" }
            .pointerInput(track, lane, window, snap, beat) {
                val pad = 12.dp.toPx()
                val w = (size.width - 2 * pad).coerceAtLeast(1f)
                val h = (size.height - 2 * pad).coerceAtLeast(1f)
                fun xy(p: MixPoint) = Offset(pad + (p.frame - window.first).toFloat() / window.span * w,
                    pad + (lane.high - p.value) / (lane.high - lane.low) * h)
                fun at(pos: Offset): MixPoint {
                    val t = window.first + (pos.x - pad).toDouble() / w * window.span
                    val whenAt = if (snap) (t / beat).roundToLong() * beat else t
                    val v = lane.high - (pos.y - pad) / h * (lane.high - lane.low)
                    return MixPoint(whenAt.roundToLong().coerceIn(window.first, window.last), v.coerceIn(lane.low, lane.high))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val hit = points.indices.filter { points[it].frame in window.first..window.last }
                        .minByOrNull { (xy(points[it]) - down.position).getDistance() }
                        ?.takeIf { (xy(points[it]) - down.position).getDistance() <= 20.dp.toPx() }
                    val anchor = hit?.let { xy(points[it]) } ?: down.position
                    var dragging = false
                    var saved = false
                    try {
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (finger.isConsumed) break
                            finger.consume()
                            val delta = finger.position - down.position
                            dragging = dragging || delta.getDistance() >= viewConfiguration.touchSlop
                            if (!dragging && finger.pressed) continue
                            val target = at(anchor + delta)
                            val p = when {
                                hit == null -> target
                                !dragging -> points[hit]
                                else -> lane.move(points, hit, target.frame, target.value)
                            }
                            val next = points.putPoint(p, hit)
                            if (next == null) { full(); break }
                            selected = p.frame
                            if (!finger.pressed) {
                                if (next != points || draft != null) commit(next)
                                saved = true
                                break
                            }
                            if (draft != next) {
                                draft = next
                                controller.previewMixRouting(lane.apply(track, next))
                            }
                        }
                    } finally {
                        if (!saved && draft != null) controller.restoreMix(track.id)
                        draft = null
                    }
                }
            }) {
            val pad = 12.dp.toPx()
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            fun x(frame: Long) = pad + (frame - window.first).toFloat() / window.span * w
            fun y(v: Float) = pad + (lane.high - v) / (lane.high - lane.low) * h
            fun vertical(frame: Long, play: Boolean) {
                drawLine(if (play) Colors.on else Colors.line, Offset(x(frame), pad), Offset(x(frame), pad + h),
                    if (play) 1.5.dp.toPx() else 1f)
            }
            var grid = beat
            if (window.span > beat * 24) grid = song.framesPerBar
            while (window.span > grid * 32) grid *= 2
            var tick = (window.first / grid).toLong()
            while (tick * grid <= window.last) {
                val f = (tick++ * grid).roundToLong()
                if (f >= window.first) vertical(f, false)
            }
            drawLine(Colors.dim, Offset(pad, y(base)), Offset(pad + w, y(base)))
            var prev = Offset(pad, y(line.valueAt(window.first, base)))
            for (p in line) if (p.frame in window.first..window.last) {
                val pos = Offset(x(p.frame), y(p.value))
                drawLine(color, prev, pos, 2.dp.toPx())
                drawCircle(color, 5.dp.toPx(), pos)
                if (p.frame == selected) drawCircle(Colors.on, 8.dp.toPx(), pos)
                prev = pos
            }
            drawLine(color, prev, Offset(pad + w, y(line.valueAt(window.last, base))), 2.dp.toPx())
            val here = head()
            if (here in window.first..window.last) vertical(here, true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(window.first, rate), style = NumberDimStyle)
            Text(formatTime(window.last, rate), style = NumberDimStyle)
        }
        Tools {
            AppButton("+ At playhead", {
                val here = head()
                val p = MixPoint(here, points.valueAt(here, base))
                val next = points.putPoint(p)
                if (next == null) full() else {
                    selected = here
                    view = window.showing(here, maxOf(here, end))
                    commit(next)
                }
            }, Modifier.testTag("mix-add-point"), accent = color, padding = 9.dp)
            Toggle("Beat", snap, color, { snap = !snap })
            AppButton("Delete point", {
                commit(points.filterNot { it.frame == selected })
                selected = null
            }, enabled = point != null, padding = 9.dp)
            AppButton("Clear", { clear = true }, enabled = line.isNotEmpty(), accent = Colors.red)
        }
        if (clear) ConfirmRow("Clear this lane?", "Clear", {
            commit(emptyList())
            selected = null
            clear = false
        }, { clear = false })
        if (point != null) Tools {
            val step = if (snap) beat.roundToLong() else rate / 100L
            val unit = if (snap) "beat" else "10 ms"
            AppButton("− $unit", { nudge(-step, 0f) }, padding = 9.dp)
            AppButton("+ $unit", { nudge(step, 0f) }, padding = 9.dp)
            AppButton("− 1%", { nudge(0, -.01f) }, padding = 9.dp)
            AppButton("+ 1%", { nudge(0, .01f) }, padding = 9.dp)
            AppButton("Base", { nudge(0, base - point.value) })
        }
        Tools {
            val middle = window.first + window.span / 2
            fun center() = (point?.frame ?: head()).takeIf { it in window.first..window.last } ?: middle
            val step = maxOf(1L, window.span / 2)
            AppButton("‹", { view = window.copy(first = window.first - step).keepInside(end) }, enabled = window.first > 0)
            AppButton("Zoom +", { view = window.zoom(center(), step, end) }, enabled = window.span > rate / 5, padding = 8.dp)
            AppButton("Zoom −", { view = window.zoom(center(), window.span * 2, end) }, enabled = window.span < end, padding = 8.dp)
            AppButton("›", { view = window.copy(first = window.first + step).keepInside(end) }, enabled = window.last < end)
            AppButton("Fit", { view = MixWindow(0, end) })
        }
        Text("Tap to add a point. Drag to move it. " + when (lane) {
            MixLane.Volume -> "Volume rides the fader."
            MixLane.Pan -> "Pan shifts the existing balance."
            is MixLane.SendLevel -> "The curve controls the send level."
        }, style = DimStyle)
    }
}

/** What the curve is at, here or at the chosen point; alone in following the song. */
@Composable
private fun Standing(what: String, color: androidx.compose.ui.graphics.Color, at: () -> Pair<String, String>) {
    val (time, level) = at()
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(what, style = DimStyle)
        Text(time, style = NumberDimStyle)
        Text(level, style = NumberStyle.copy(color = color))
    }
}
