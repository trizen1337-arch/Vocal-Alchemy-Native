package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import org.paw.app.SongController
import org.paw.app.model.MIN_NOTE_TICKS
import org.paw.app.model.Note
import org.paw.app.model.NoteGrid
import org.paw.app.model.Pattern
import org.paw.app.model.noteName

// Compose's tap helper can filter secondary mouse presses. Read the
// unconsumed down transition directly for both editable grids.
internal suspend fun AwaitPointerEventScope.awaitGridDown(): PointerInputChange {
    while (true) {
        val event = awaitPointerEvent()
        event.changes.firstOrNull { it.changedToDown() }?.let { return it }
    }
}

/** What part of a roll is in view, and which notes are chosen. */
@Stable
internal class RollState {
    var pxPerTick by mutableFloatStateOf(0f)
    var left by mutableFloatStateOf(0f)      // tick at the left edge of the lanes
    var rowPx by mutableFloatStateOf(0f)
    var top by mutableFloatStateOf(84f)      // pitch over the first row, with a fraction while it scrolls
    var chosen by mutableStateOf(emptySet<Note>())

    /** How long a drawn note is: as the last one was made. */
    var drawLength by mutableStateOf(0)
    internal var fitted = -1

    /** Before the first [fit] a row is nothing high and a tick nothing wide, and there is no end to how many go into a view. */
    val ready: Boolean get() = pxPerTick > 0f && rowPx > 0f

    /** One bar across, the notes that are there in the middle. */
    fun fit(p: Pattern, laneW: Float, laneH: Float, row: Float, home: Int) {
        if (fitted == p.id || laneW <= 0f || laneH <= 0f) return
        fitted = p.id
        // The whole part from low to high, while a finger still finds a row.
        val span = if (p.notes.isEmpty()) 0 else p.notes.maxOf { it.pitch } - p.notes.minOf { it.pitch } + 4
        rowPx = if (span == 0) row else (laneH / span).coerceIn(row * 0.67f, row)
        pxPerTick = laneW / (p.ticksPerBar * if (laneW > laneH * 1.6f) 2f else 1f).coerceAtMost(p.lengthTicks.toFloat())
        val rows = laneH / rowPx
        val middle = if (p.notes.isEmpty()) home.toFloat() else (p.notes.minOf { it.pitch } + p.notes.maxOf { it.pitch }) / 2f
        top = middle + rows / 2
        left = (p.notes.minOfOrNull { it.tick } ?: 0).let { floor(it.toFloat() / p.ticksPerBar) * p.ticksPerBar }
        chosen = emptySet()
        keepIn(p, laneW, laneH)
    }

    fun keepIn(p: Pattern, laneW: Float, laneH: Float) {
        rowPx = rowPx.coerceIn(10f, max(10f, laneH / 6))
        pxPerTick = pxPerTick.coerceIn(laneW / p.lengthTicks.coerceAtLeast(p.ticksPerBar), laneW / 480f)
        left = left.coerceIn(0f, max(0f, p.lengthTicks - laneW / pxPerTick))
        val rows = laneH / rowPx
        top = top.coerceIn(rows.coerceAtMost(128f), 128f)
    }
}

/**
 * The notes of a part, to draw and move with a finger. A tap on an empty spot
 * makes a note, a tap on a note chooses it; a note is dragged by its middle
 * and made longer by its end; anywhere else a drag slides the view and two
 * fingers zoom it. The keys at the left sound when touched. A mouse wheel
 * scrolls pitch (Shift-wheel scrolls time), and right-click removes one note.
 */
@Composable
internal fun NoteEditor(
    controller: SongController,
    trackId: Int,
    pattern: Pattern,
    state: RollState,
    grid: NoteGrid,
    color: Color,
    inKey: (Int) -> Boolean,
    home: Int,
    playTick: () -> Int,
    modifier: Modifier = Modifier,
) {
    val p by rememberUpdatedState(pattern)
    val g by rememberUpdatedState(grid)
    // What a finger is doing to the chosen notes, before it lets go.
    var shift by remember { mutableStateOf<Triple<Int, Int, Int>?>(null) }  // ticks, semitones, length
    val density = LocalDensity.current
    val gutter = with(density) { 46.dp.toPx() }
    val ruler = with(density) { 24.dp.toPx() }
    val row = with(density) { 24.dp.toPx() }
    val grip = with(density) { 16.dp.toPx() }

    fun moved(n: Note, by: Triple<Int, Int, Int>): Note = n.copy(
        tick = (n.tick + by.first).coerceIn(0, p.lengthTicks - 1),
        pitch = (n.pitch + by.second).coerceIn(0, 127),
        length = (n.length + by.third).coerceIn(MIN_NOTE_TICKS, p.lengthTicks),
    )

    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    fun fit() = state.fit(pattern, box.width - gutter, box.height - ruler, row, home)
    remember(pattern.id, box) { fit() }
    Canvas(
        // Fitted as soon as the size is known: this frame is drawn before anything is composed again.
        modifier.fillMaxSize().onSizeChanged { box = it; fit() }
            .pointerInput(pattern.id, trackId) {
                // Scroll is not a down/up gesture. Keep it separate so a wheel
                // never draws a note or interferes with touch panning/pinching.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll || !state.ready ||
                            size.width <= gutter || size.height <= ruler || event.changes.any { it.pressed }) continue
                        val delta = event.changes.firstOrNull { it.scrollDelta != Offset.Zero }?.scrollDelta ?: continue
                        val across = if (event.keyboardModifiers.isShiftPressed && delta.x == 0f) delta.y else delta.x
                        val vertical = if (event.keyboardModifiers.isShiftPressed) 0f else delta.y
                        // Wheel units vary between platforms; bound a single event
                        // so a physical wheel cannot jump past the entire part.
                        state.top -= vertical.coerceIn(-4f, 4f) * 3f
                        state.left += across.coerceIn(-4f, 4f) * (size.width - gutter) / state.pxPerTick / 12f
                        state.keepIn(p, size.width - gutter, size.height - ruler)
                        event.changes.forEach { it.consume() }
                    }
                }
            }.pointerInput(pattern.id, trackId) {
            fun laneW() = size.width - gutter
            fun laneH() = size.height - ruler
            fun tickAt(x: Float) = state.left + (x - gutter) / state.pxPerTick
            fun pitchAt(y: Float) = floor(state.top - (y - ruler) / state.rowPx).toInt()
            fun hit(at: Offset): Note? {
                val pitch = pitchAt(at.y)
                val slack = 6f / state.pxPerTick
                // The one on top of the others is the one drawn last.
                return p.notes.lastOrNull { it.pitch == pitch && tickAt(at.x) >= it.tick - slack && tickAt(at.x) < max(it.end.toFloat(), it.tick + grip / state.pxPerTick) + slack }
            }
            fun snap(ticks: Float): Int = if (g == NoteGrid.Free) ticks.roundToInt() else (ticks / g.ticks).roundToInt() * g.ticks

            awaitEachGesture {
                val first = awaitGridDown()
                val start = first.position
                first.consume()
                if (!state.ready) return@awaitEachGesture
                // Do not let a secondary press fall through to the tap-to-draw
                // or keyboard logic. An empty right-click does nothing.
                if (currentEvent.buttons.isSecondaryPressed) {
                    if (start.x >= gutter && start.y > ruler) hit(start)?.let { note ->
                        controller.editNotes(p.id) { it - note }
                        state.chosen = state.chosen - note
                    }
                    return@awaitEachGesture
                }
                if (start.x < gutter && start.y > ruler) {
                    // The keys: one finger plays up and down them.
                    var pitch = pitchAt(start.y).coerceIn(0, 127)
                    controller.keyDown(trackId, pitch, 96, first.uptimeMillis)
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == first.id } ?: break
                        c.consume()
                        if (!c.pressed) break
                        val now = pitchAt(c.position.y).coerceIn(0, 127)
                        if (now != pitch) {
                            controller.keyUp(pitch, c.uptimeMillis)
                            controller.keyDown(trackId, now, 96, c.uptimeMillis)
                            pitch = now
                        }
                    }
                    controller.keyUp(pitch)
                    return@awaitEachGesture
                }
                val note = hit(start)
                // The end of a note stretches it, but a short note stays movable.
                val byEnd = note != null && note.length * state.pxPerTick > grip * 1.6f &&
                    start.x > gutter + (note.end - state.left) * state.pxPerTick - grip
                var dragging = false
                var pinching = false
                var sounded = note?.pitch ?: -1
                var last = start
                while (true) {
                    val e = awaitPointerEvent()
                    val down = e.changes.filter { it.pressed }
                    if (down.size >= 2) {
                        // Two fingers: what is between them stays between them.
                        if (dragging && note != null) { shift = null; dragging = false }
                        pinching = true
                        val a = down[0]
                        val b = down[1]
                        val was = (a.previousPosition + b.previousPosition) / 2f
                        val now = (a.position + b.position) / 2f
                        val spanX0 = abs(a.previousPosition.x - b.previousPosition.x)
                        val spanY0 = abs(a.previousPosition.y - b.previousPosition.y)
                        val spanX = abs(a.position.x - b.position.x)
                        val spanY = abs(a.position.y - b.position.y)
                        val tick = tickAt(was.x)
                        val pitch = state.top - (was.y - ruler) / state.rowPx
                        if (spanX0 > spanY0 && spanX0 > 1f) state.pxPerTick *= (spanX / spanX0).coerceIn(0.5f, 2f)
                        else if (spanY0 > 1f) state.rowPx *= (spanY / spanY0).coerceIn(0.5f, 2f)
                        state.keepIn(p, laneW(), laneH())
                        state.left = tick - (now.x - gutter) / state.pxPerTick
                        state.top = pitch + (now.y - ruler) / state.rowPx
                        state.keepIn(p, laneW(), laneH())
                        e.changes.forEach { it.consume() }
                        continue
                    }
                    val c = e.changes.firstOrNull { it.id == first.id } ?: e.changes.first()
                    if (!c.pressed) {
                        c.consume()
                        if (e.changes.none { it.pressed }) break
                        continue
                    }
                    if (pinching) { last = c.position; c.consume(); continue }
                    if (!dragging && hypot(c.position.x - start.x, c.position.y - start.y) > viewConfiguration.touchSlop) {
                        dragging = true
                        if (note != null && note !in state.chosen) state.chosen = setOf(note)
                    }
                    if (dragging && c.positionChanged()) {
                        if (note == null) {
                            state.left -= (c.position.x - last.x) / state.pxPerTick
                            state.top += (c.position.y - last.y) / state.rowPx
                            state.keepIn(p, laneW(), laneH())
                        } else {
                            val dx = (c.position.x - start.x) / state.pxPerTick
                            shift = if (byEnd) {
                                val end = if (g == NoteGrid.Free) note.end + dx.roundToInt() else snap(note.end + dx)
                                Triple(0, 0, max(end - note.end, MIN_NOTE_TICKS - note.length))
                            } else {
                                // The note under the finger lands on the grid; the others keep their distance from it.
                                val to = snap(note.tick + dx).coerceIn(0, p.lengthTicks - 1)
                                val least = state.chosen.minOf { it.tick }
                                val by = max(to - note.tick, -least)
                                val semis = (pitchAt(c.position.y) - pitchAt(start.y)).coerceIn(-state.chosen.minOf { it.pitch }, 127 - state.chosen.maxOf { it.pitch })
                                if (note.pitch + semis != sounded) {
                                    sounded = note.pitch + semis
                                    controller.touchNote(trackId, sounded, note.velocity)
                                }
                                Triple(by, semis, 0)
                            }
                        }
                        c.consume()
                    }
                    last = c.position
                }
                val by = shift
                shift = null
                if (pinching) return@awaitEachGesture
                if (dragging) {
                    if (note != null && by != null && by != Triple(0, 0, 0)) {
                        val picked = state.chosen
                        val next = picked.associateWith { moved(it, by) }
                        if (by.third != 0) state.drawLength = next[note]?.length ?: state.drawLength
                        controller.editNotes(p.id) { all -> all.map { next[it] ?: it } }
                        state.chosen = next.values.toSet()
                    }
                    return@awaitEachGesture
                }
                // A tap.
                if (note != null) {
                    state.chosen = if (note in state.chosen) state.chosen - note else state.chosen + note
                    if (note in state.chosen) controller.touchNote(trackId, note.pitch, note.velocity)
                } else if (start.y > ruler) {
                    if (state.chosen.isNotEmpty()) {
                        state.chosen = emptySet()
                        return@awaitEachGesture
                    }
                    val pitch = pitchAt(start.y)
                    val step = if (g == NoteGrid.Free) 120 else g.ticks
                    val tick = floor(tickAt(start.x) / step).toInt() * step
                    if (pitch !in 0..127 || tick < 0 || tick >= p.lengthTicks) return@awaitEachGesture
                    val length = (if (state.drawLength > 0) state.drawLength else max(step, 240)).coerceAtMost(p.lengthTicks - tick)
                    val new = Note(tick, length, pitch, 100)
                    controller.editNotes(p.id) { it + new }
                    controller.touchNote(trackId, pitch, 100)
                }
            }
        },
    ) {
        if (!state.ready) return@Canvas
        val laneW = size.width - gutter
        val laneH = size.height - ruler
        val px = state.pxPerTick
        fun xOf(tick: Float) = gutter + (tick - state.left) * px
        fun yOf(pitch: Int) = ruler + (state.top - pitch - 1) * state.rowPx
        val lowest = floor(state.top - laneH / state.rowPx).toInt().coerceAtLeast(0)
        val highest = state.top.toInt().coerceAtMost(127)

        clipRect(gutter, ruler, size.width, size.height) {
            for (n in lowest..highest) {
                val y = yOf(n)
                val black = n.mod(12) in setOf(1, 3, 6, 8, 10)
                drawRect(if (black) Colors.bg else Colors.panel, Offset(gutter, y), Size(laneW, state.rowPx - 1f))
                if (n.mod(12) == 0) drawRect(Colors.line, Offset(gutter, y + state.rowPx - 1f), Size(laneW, 1f))
                if (!inKey(n)) drawRect(Color.Black.copy(alpha = 0.28f), Offset(gutter, y), Size(laneW, state.rowPx - 1f))
            }
            // Lines no closer than a finger can tell apart.
            var step = if (grid == NoteGrid.Free) pattern.ticksPerBeat else grid.ticks
            while (step * px < 7f && step < pattern.lengthTicks) step *= 2
            var t = floor(state.left / step).toInt() * step
            while (t <= pattern.lengthTicks && xOf(t.toFloat()) <= size.width) {
                val a = if (t % pattern.ticksPerBar == 0) 0.9f else if (t % pattern.ticksPerBeat == 0) 0.5f else 0.2f
                drawLine(Colors.dim.copy(alpha = a * 0.6f), Offset(xOf(t.toFloat()), ruler), Offset(xOf(t.toFloat()), size.height), if (a > 0.8f) 2f else 1f)
                t += step
            }
            val r = CornerRadius(4.dp.toPx())
            fun draw(n: Note, on: Boolean) {
                val x = xOf(n.tick.toFloat())
                val w = max(n.length * px - 1f, 4f)
                val y = yOf(n.pitch) + 1f
                val h = state.rowPx - 3f
                drawRoundRect(color.copy(alpha = 0.35f + 0.65f * n.velocity / 127f), Offset(x, y), Size(w, h), r)
                if (on) {
                    drawRoundRect(Colors.text, Offset(x, y), Size(w, h), r, style = Stroke(2.dp.toPx()))
                    if (w > grip * 1.6f) drawRoundRect(Colors.text.copy(alpha = 0.8f), Offset(x + w - 6.dp.toPx(), y + h * 0.25f), Size(2.5.dp.toPx(), h * 0.5f), r)
                }
            }
            val by = shift
            for (n in pattern.notes) if (n !in state.chosen) draw(n, false)
            for (n in pattern.notes) if (n in state.chosen) draw(if (by != null) moved(n, by) else n, true)
            val now = playTick()
            if (now >= 0) drawLine(Colors.text, Offset(xOf(now.toFloat()), ruler), Offset(xOf(now.toFloat()), size.height), 2.dp.toPx())
        }

        // Bars over the lanes.
        drawRect(Colors.panel, Offset.Zero, Size(size.width, ruler))
        val text = android.graphics.Paint().apply { isAntiAlias = true; textSize = 11.dp.toPx(); this.color = android.graphics.Color.argb(200, 200, 200, 205) }
        clipRect(gutter, 0f, size.width, ruler) {
            var b = floor(state.left / pattern.ticksPerBeat).toInt()
            while (b * pattern.ticksPerBeat < pattern.lengthTicks && xOf((b * pattern.ticksPerBeat).toFloat()) < size.width) {
                val bar = b / pattern.beats + 1
                val beat = b % pattern.beats + 1
                val wide = pattern.ticksPerBeat * px > 34.dp.toPx()
                if (beat == 1 || wide) drawContext.canvas.nativeCanvas.drawText(if (beat == 1) "$bar" else "$bar.$beat", xOf((b * pattern.ticksPerBeat).toFloat()) + 4f, ruler - 7.dp.toPx(), text)
                b++
            }
        }
        // The keys at the left.
        clipRect(0f, ruler, gutter, size.height) {
            for (n in lowest..highest) {
                val y = yOf(n)
                val black = n.mod(12) in setOf(1, 3, 6, 8, 10)
                drawRect(if (black) Color(0xFF1B1C20) else Color(0xFFDAD9D4), Offset(0f, y), Size(gutter - 1f, state.rowPx - 1f))
                if (n.mod(12) == 0) {
                    text.color = android.graphics.Color.argb(255, 30, 30, 34)
                    drawContext.canvas.nativeCanvas.drawText(noteName(n.toFloat()), 6.dp.toPx(), y + state.rowPx * 0.5f + text.textSize * 0.35f, text)
                }
            }
        }
    }
}
