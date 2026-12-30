package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.withTimeoutOrNull
import org.paw.app.PeakData
import org.paw.app.SongController
import org.paw.app.model.Clip
import org.paw.app.model.SnapGrid
import org.paw.app.model.Song
import org.paw.app.model.barStartFrame
import org.paw.app.model.framesPerBar
import org.paw.app.model.framesPerSongBeat
import org.paw.app.model.runs
import org.paw.app.model.snapFrame
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track

// The timeline: view window, ruler, clip lanes, waveform drawing.

/** Closest and widest zoom, in audio frames per pixel. */
private const val MIN_FRAMES_PER_PX = 6f
private const val MAX_FRAMES_PER_PX = 60_000f

/** How long a seek may take to show up in what the engine reports. */
private const val SEEK_ECHO_MS = 500L

/** What stays clear beside the track names when bar 1 is up against them, so
 *  the line there and the grip of a first clip are whole. */
internal val START_GAP = 8.dp

/**
 * The view over the timeline. [lineFrame] is the frame on the playhead's line,
 * so sliding the song is seeking, and a cut lands where the line is.
 *
 * Bar 1 never comes further in than the track names: at the start of a song
 * the line stands beside them with the whole width ahead of it. Going on, the
 * line walks to the middle of the lanes, and from there it stands still and
 * the song moves under it. Going back, the song moves under it until bar 1 is
 * there again, and only then does the line walk back.
 */
class TimelineState {
    var framesPerPx by mutableFloatStateOf(300f)

    /** Width of the lane viewport, reported by the workspace behind the
     *  lanes in layout (a draw-phase write is not reliably observed). */
    var laneWidthPx by mutableFloatStateOf(0f)

    /** [START_GAP] in pixels, reported with [laneWidthPx]. */
    var gapPx by mutableFloatStateOf(0f)

    private var line by mutableLongStateOf(0L)

    /** How far in the line has walked. Never read by itself, see [lineX]. */
    private var walkedPx by mutableFloatStateOf(Float.MAX_VALUE)

    /** The frame under the line. */
    var lineFrame: Long
        get() = line
        set(frame) {
            // Forward the line walks over a song that stands still, until it is in the middle.
            // Before the lanes have a width there is nowhere to walk: a song that opens further in has its line in the middle.
            walkedPx = if (laneWidthPx <= 0f) Float.MAX_VALUE else if (frame > line) lineX + (frame - line) / framesPerPx else lineX
            line = frame
        }

    /** A finger, or the throw it ended in, has the song: the engine's
     *  playhead waits until it lets go. */
    var held by mutableStateOf(false)

    private var awaited = -1L
    private var awaitedUntil = 0L

    /** Where the line stands: in the middle at most, and with nothing but the gap ahead of bar 1. */
    val lineX: Float get() = minOf(walkedPx, laneWidthPx / 2f, gapPx + lineFrame / framesPerPx)

    fun pxOf(frame: Long): Float = lineX + (frame - lineFrame) / framesPerPx
    fun frameAt(px: Float): Long = lineFrame + ((px - lineX) * framesPerPx).toLong()

    /** Slides the song by [dxPx], as far as a finger went. The song keeps to
     *  the finger, and a line that isn't in the middle yet goes there as fast. */
    fun slide(dxPx: Float) {
        if (dxPx > 0f) {
            lineFrame = (lineFrame - (dxPx * framesPerPx).toLong()).coerceAtLeast(0)
        } else {
            val x = lineX
            val walk = (laneWidthPx / 2f - x).coerceIn(0f, -dxPx)
            line += ((walk - dxPx) * framesPerPx).toLong()
            walkedPx = x + walk
        }
    }

    /** Zoom around the line, so what is being worked on stays put. */
    fun zoom(factor: Float) {
        if (factor <= 0f || factor.isNaN()) return
        framesPerPx = (framesPerPx / factor).coerceIn(MIN_FRAMES_PER_PX, MAX_FRAMES_PER_PX)
    }

    /** Show the whole of a song that is [frames] long. */
    fun fitTo(frames: Long) {
        if (laneWidthPx <= 0f) return
        // All of it from the names on, unless the line is so far in that the middle comes first.
        val width = laneWidthPx - gapPx
        framesPerPx = (maxOf(frames, 2 * lineFrame) * 1.04f / width).coerceIn(MIN_FRAMES_PER_PX, MAX_FRAMES_PER_PX)
        walkedPx = Float.MAX_VALUE
    }

    /** Lets go of the song at [frame], which the engine was asked to seek to.
     *  Until its reports catch up they are of the old place. */
    fun letGoAt(frame: Long, nowMs: Long) {
        lineFrame = frame
        awaited = frame
        awaitedUntil = nowMs + SEEK_ECHO_MS
        held = false
    }

    /** The engine's playhead, taken unless something else has the song. */
    fun follow(frame: Long, nowMs: Long) {
        if (held) return
        if (awaited >= 0) {
            if (nowMs < awaitedUntil && kotlin.math.abs(frame - awaited) > 9600) return
            awaited = -1
        }
        lineFrame = frame
    }
}

/**
 * Turns playhead reports that arrive in bursts into even motion: the line
 * runs at the song's own speed and is pulled gently toward each report, and
 * jumps only where the song does (a seek, or the loop going round).
 */
internal class PlayheadGlide(private val sampleRate: Int) {
    private var at = Double.NaN

    fun next(reported: Long, dtNanos: Long): Long {
        val run = at + dtNanos * 1e-9 * sampleRate
        val off = reported - run
        at = if (at.isNaN() || kotlin.math.abs(off) > sampleRate * 0.08) reported.toDouble() else run + off * 0.08
        return at.toLong()
    }
}

// -------------------------------------------------------------------- ruler --

private sealed interface RulerMode {
    object Undecided : RulerMode
    object Pan : RulerMode
    object Pinch : RulerMode
    /** Long-press-and-drag paints a fresh loop region. */
    data class Mark(val anchor: Long) : RulerMode
    /** Dragging one edge of the existing region. */
    data class Edge(val left: Boolean, val otherEdge: Long) : RulerMode
}

/**
 * The ruler over the lanes, in bars (or seconds when the clock reads time).
 * Tap brings that point to the line, drag slides the song, pinch zooms. Drag a
 * loop tab to move that edge, or hold anywhere and drag to paint a new region;
 * both land on the snap grid. The ✕ beside the right tab clears the region.
 */
@Composable
internal fun Ruler(
    tl: TimelineState,
    motion: TimelineMotion,
    controller: SongController,
    ui: SongUi,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val song = controller.song
    val labels = remember { HashMap<String, TextLayoutResult>() }
    val density = LocalDensity.current
    val edgeGrabPx = with(density) { 22.dp.toPx() }
    // Loop-drag preview; committed on release.
    var loopDrag by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    BoxWithConstraints(modifier.clipToBounds()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .background(Colors.panel)
                .pointerInput(tl, motion) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        motion.halt()
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var movedAt = down.uptimeMillis
                        val slop = viewConfiguration.touchSlop
                        val longPressMs = viewConfiguration.longPressTimeoutMillis
                        var acc = Offset.Zero
                        var mode: RulerMode = RulerMode.Undecided
                        val s = controller.song
                        fun snapped(x: Float) = s.snapFrame(tl.frameAt(x).coerceAtLeast(0), ui.snap)
                        // A finger near a loop edge grabs it once it moves or
                        // holds; a plain tap there still seeks, since the
                        // loop start is just where a musician seeks to.
                        var edge: RulerMode.Edge? = null
                        if (s.loopEnd > s.loopStart) {
                            val dl = kotlin.math.abs(down.position.x - tl.pxOf(s.loopStart))
                            val dr = kotlin.math.abs(down.position.x - tl.pxOf(s.loopEnd))
                            if (dl < edgeGrabPx && dl <= dr) {
                                edge = RulerMode.Edge(left = true, otherEdge = s.loopEnd)
                            } else if (dr < edgeGrabPx) {
                                edge = RulerMode.Edge(left = false, otherEdge = s.loopStart)
                            }
                        }
                        fun grab(e: RulerMode.Edge, x: Float) {
                            mode = e
                            val f = snapped(x)
                            loopDrag = if (e.left) f to e.otherEdge else e.otherEdge to f
                        }
                        val pressStart = down.uptimeMillis

                        while (true) {
                            // Undecided fingers race the long-press clock: the
                            // timeout firing with no movement paints a loop.
                            val event = if (mode is RulerMode.Undecided) {
                                val left = pressStart + longPressMs - android.os.SystemClock.uptimeMillis()
                                withTimeoutOrNull(left.coerceAtLeast(1L)) { awaitPointerEvent() }
                            } else {
                                awaitPointerEvent()
                            }
                            if (event == null) {
                                val e = edge
                                if (e != null) {
                                    grab(e, down.position.x)
                                } else {
                                    val f = snapped(down.position.x)
                                    mode = RulerMode.Mark(f)
                                    loopDrag = f to f
                                }
                                continue
                            }
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                val region = loopDrag?.let { (a, b) -> minOf(a, b) to maxOf(a, b) }
                                when (mode) {
                                    is RulerMode.Undecided -> motion.jumpTo(tl.frameAt(down.position.x))
                                    is RulerMode.Pan -> motion.release(
                                        throwOf(tracker, movedAt, event.changes.maxOf { it.uptimeMillis }),
                                    )
                                    is RulerMode.Mark -> region?.let { (lo, hi) ->
                                        // A hold without a drag marks nothing.
                                        if (hi > lo) controller.setLoopRegion(lo, hi)
                                    }
                                    is RulerMode.Edge -> region?.let { (lo, hi) ->
                                        val cur = controller.song
                                        if (hi - lo < cur.sampleRate) {
                                            controller.message = "Loop needs at least one second"
                                        } else {
                                            controller.setLoop(lo, hi, cur.loopEnabled)
                                        }
                                    }
                                    is RulerMode.Pinch -> motion.settle(magnet = false)
                                }
                                loopDrag = null
                                break
                            }

                            if (pressed.size >= 2 && (mode is RulerMode.Undecided || mode is RulerMode.Pan || mode is RulerMode.Pinch)) {
                                mode = RulerMode.Pinch
                                tl.zoom(event.calculateZoom())
                                event.changes.forEach { it.consume() }
                                continue
                            }

                            val change = pressed.firstOrNull { it.id == down.id } ?: pressed.first()
                            val delta = change.positionChange()
                            val x = change.position.x
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (delta != Offset.Zero) movedAt = change.uptimeMillis
                            when (val m = mode) {
                                is RulerMode.Undecided -> {
                                    acc += delta
                                    if (acc.getDistance() > slop) {
                                        val e = edge
                                        if (e != null) {
                                            change.consume()
                                            grab(e, x)
                                        } else {
                                            mode = RulerMode.Pan
                                        }
                                    }
                                }
                                is RulerMode.Pan -> {
                                    change.consume()
                                    motion.drag(delta.x)
                                }
                                is RulerMode.Mark -> {
                                    change.consume()
                                    loopDrag = m.anchor to snapped(x)
                                }
                                is RulerMode.Edge -> {
                                    change.consume()
                                    val f = snapped(x)
                                    loopDrag = if (m.left) f to m.otherEdge else m.otherEdge to f
                                }
                                else -> {}
                            }
                        }
                    }
                },
        ) {
            // Loop region band (preview while dragging, else the committed one).
            val region = loopDrag?.let { (a, b) -> minOf(a, b) to maxOf(a, b) }
                ?: (song.loopStart to song.loopEnd).takeIf { song.loopEnd > song.loopStart }
            if (region != null) {
                val (ls, le) = region
                val x0 = tl.pxOf(ls)
                val x1 = tl.pxOf(le)
                val on = song.loopEnabled || loopDrag != null
                val band = Colors.green.copy(alpha = if (on) 0.22f else 0.10f)
                val bracket = Colors.green.copy(alpha = if (on) 1f else 0.45f)
                if (x1 > x0) {
                    drawRect(
                        band,
                        topLeft = Offset(x0.coerceAtLeast(0f), 0f),
                        size = Size(x1.coerceAtMost(size.width) - x0.coerceAtLeast(0f), size.height),
                    )
                }
                // A fat tab at each end, so the edges read as grabbable.
                val tabW = 6.dp.toPx()
                drawRect(bracket, Offset(x0 - tabW / 2f, 0f), Size(tabW, size.height))
                drawRect(bracket, Offset(x1 - tabW / 2f, 0f), Size(tabW, size.height))
            }

            // Where a take was cut off: a flag that stays until it is sung on from there.
            controller.cutOff?.let { cut ->
                val x = tl.pxOf(cut.at)
                if (x in 0f..size.width) {
                    drawRect(Colors.red, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(x, size.height * 0.42f); lineTo(x + 11.dp.toPx(), size.height * 0.6f); lineTo(x, size.height * 0.78f); close() }, Colors.red)
                }
            }

            val tickH = 6.dp.toPx()
            // Numbers under the clear button would read as part of it.
            val clearAt = if (loopDrag == null && song.loopEnd > song.loopStart) {
                clearLoopX(tl.pxOf(song.loopEnd), size.width, 40.dp.toPx(), 3.dp.toPx())
            } else null
            fun label(text: String, x: Float, style: androidx.compose.ui.text.TextStyle) {
                if (labels.size > 256) labels.clear()
                val l = labels.getOrPut(text + style.color.value) { measurer.measure(AnnotatedString(text), style) }
                val x0 = x + 5f
                val x1 = x0 + l.size.width
                if (x < 0f) return
                if (clearAt != null && x1 > clearAt && x0 < clearAt + 40.dp.toPx()) return
                if (x1 <= size.width) drawText(l, topLeft = Offset(x0, 2f))
            }
            if (ui.clockAsTime) {
                val sr = song.sampleRate
                val stepFrames = gridStepFrames(tl.framesPerPx, sr)
                var f = (tl.frameAt(0f).coerceAtLeast(0) / stepFrames) * stepFrames
                while (true) {
                    val x = tl.pxOf(f)
                    if (x > size.width) break
                    if (x >= 0f) {
                        drawLine(Colors.dim, Offset(x, size.height - tickH), Offset(x, size.height))
                        label(formatRulerTime(f, sr), x, RulerLabelStyle)
                    }
                    f += stepFrames
                }
            } else {
                forEachBarLine(tl, song, size.width) { frame, bar, beat, kind ->
                    val x = tl.pxOf(frame)
                    when (kind) {
                        LineKind.LabelledBar -> {
                            drawLine(Colors.dim, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f)
                            label("${bar + 1}", x, RulerBarStyle)
                        }
                        LineKind.Bar -> drawLine(Colors.dim, Offset(x, size.height - tickH * 1.4f), Offset(x, size.height))
                        LineKind.Beat -> drawLine(Colors.line, Offset(x, size.height - tickH), Offset(x, size.height), strokeWidth = 1.5f)
                        LineKind.LabelledBeat -> {
                            drawLine(Colors.line, Offset(x, size.height - tickH), Offset(x, size.height), strokeWidth = 1.5f)
                            label("${bar + 1}.${beat + 1}", x, RulerLabelStyle)
                        }
                    }
                }
            }
            drawLine(Colors.line, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f))
            // The line's head: the dot the whole song slides under.
            val r = 4.5.dp.toPx()
            drawCircle(Colors.text, r, Offset(tl.lineX, size.height - r))
        }

        if (loopDrag == null && song.loopEnd > song.loopStart) {
            ClearLoopButton(tl, controller, constraints.maxWidth.toFloat())
        }
    }
}

/**
 * Sits just outside the loop's right tab, or just inside it when the tab is
 * near the right edge; gone while that edge is off screen. Placed in the
 * layout phase, so panning moves it without recomposing the ruler.
 */
@Composable
private fun ClearLoopButton(tl: TimelineState, controller: SongController, widthPx: Float) {
    val w = 40.dp
    Box(
        Modifier
            .offset {
                val x = clearLoopX(tl.pxOf(controller.song.loopEnd), widthPx, w.toPx(), 3.dp.toPx())
                IntOffset((x ?: -10_000f).toInt(), 0)
            }
            .width(w)
            .fillMaxHeight()
            .clickable { controller.clearLoop() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .background(Colors.bg, CircleShape)
                .border(1.dp, Colors.green, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(10.dp)) { CloseGlyph(Colors.green) }
        }
    }
}

/** Left edge of the clear button for a loop ending at [xr], or null when
 *  that end is off screen. */
private fun clearLoopX(xr: Float, widthPx: Float, buttonPx: Float, tabPx: Float): Float? = when {
    xr < 0f || xr > widthPx -> null
    xr + tabPx + buttonPx <= widthPx -> xr + tabPx
    else -> xr - tabPx - buttonPx
}

private val RulerLabelStyle = NumberDimStyle.copy(fontSize = 10.sp)
private val RulerBarStyle = NumberStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
private val GridSteps = floatArrayOf(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 15f, 30f, 60f, 120f, 300f)

fun gridStepFrames(framesPerPx: Float, sampleRate: Int): Long {
    val targetPx = 90f
    val targetSec = framesPerPx * targetPx / sampleRate
    val sec = GridSteps.firstOrNull { it >= targetSec } ?: 600f
    return (sec * sampleRate).toLong()
}

internal enum class LineKind { LabelledBar, Bar, LabelledBeat, Beat }

private val BarSteps = intArrayOf(1, 2, 4, 8, 16, 32, 64, 128, 256)

/**
 * Every bar and beat line in view, thinned to what the zoom can show: bars
 * get a number every so many bars, beats appear once they are far enough
 * apart to tell, and get a number of their own when zoomed right in.
 */
internal inline fun DrawScope.forEachBarLine(
    tl: TimelineState,
    song: Song,
    widthPx: Float,
    line: (frame: Long, bar: Int, beat: Int, kind: LineKind) -> Unit,
) {
    val fpBar = song.framesPerBar
    if (fpBar <= 0.0) return
    val barPx = (fpBar / tl.framesPerPx).toFloat()
    val labelEvery = BarSteps.firstOrNull { barPx * it >= 44.dp.toPx() } ?: 512
    val lineEvery = BarSteps.firstOrNull { barPx * it >= 12.dp.toPx() } ?: 512
    val bpb = song.beatsPerBar.coerceAtLeast(1)
    val beatPx = barPx / bpb
    val beats = beatPx >= 10.dp.toPx()
    val beatLabels = beatPx >= 34.dp.toPx()
    val first = Math.floor(tl.frameAt(0f) / fpBar).toInt().coerceAtLeast(0)
    var bar = first - first % lineEvery
    while (true) {
        val f = song.barStartFrame(bar)
        if (tl.pxOf(f) > widthPx) break
        if (bar % lineEvery == 0) {
            line(f, bar, 0, if (bar % labelEvery == 0) LineKind.LabelledBar else LineKind.Bar)
        }
        if (beats) {
            for (b in 1 until bpb) {
                val bf = Math.round(bar * fpBar + b * song.framesPerSongBeat)
                line(bf, bar, b, if (beatLabels) LineKind.LabelledBeat else LineKind.Beat)
            }
        }
        bar += if (beats) 1 else lineEvery
    }
}

/** The grid behind the lanes: bars and beats, or seconds when the clock
 *  reads time. */
fun DrawScope.drawGrid(tl: TimelineState, song: Song, asTime: Boolean) {
    if (asTime) {
        val step = gridStepFrames(tl.framesPerPx, song.sampleRate)
        var f = (tl.frameAt(0f).coerceAtLeast(0) / step) * step
        while (true) {
            val x = tl.pxOf(f)
            if (x > size.width) break
            if (x >= 0f) drawLine(Colors.line.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height))
            f += step
        }
    } else {
        forEachBarLine(tl, song, size.width) { frame, _, _, kind ->
            val x = tl.pxOf(frame)
            if (x >= 0f) {
                val alpha = when (kind) {
                    LineKind.LabelledBar -> 0.6f
                    LineKind.Bar -> 0.4f
                    else -> 0.18f
                }
                drawLine(Colors.line.copy(alpha = alpha), Offset(x, 0f), Offset(x, size.height))
            }
        }
    }
    drawLine(Colors.line, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f))
}

// -------------------------------------------------------------------- lanes --

private val CLIP_CORNER = 8.dp

/** Radius of the round grips on a selected clip's edges. */
internal val GRIP_R = 11.dp

/**
 * One track's clips, drawn. Touch lives on the workspace around the lanes
 * ([timelineGestures]), because a pinch rarely has both fingers on one track
 * and a clip can be carried from one to another.
 */
@Composable
internal fun ClipLane(
    track: Track,
    controller: SongController,
    ui: SongUi,
    tl: TimelineState,
    peaks: Map<String, PeakData>,
    scroll: ScrollState,
    laneTop: Float,
    viewportPx: Int,
    trackSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val selected = controller.selectedClip
    val density = LocalDensity.current
    // A silenced track goes grey, so the ear and the eye agree.
    val silent = track.mute || !track.solo && controller.song.tracks.any { it.solo }
    val color = if (silent) Colors.dim else trackColor(track)
    val wavePaint = remember(color) { wavePen(color.toArgb()) }
    val waveTint = remember(color) { ColorFilter.tint(color) }
    val labelPaint = remember(density) {
        android.graphics.Paint().apply {
            this.color = android.graphics.Color.argb(230, 236, 234, 228)
            textSize = with(density) { 11.sp.toPx() }
            isAntiAlias = true
        }
    }
    val waveCache = remember { WaveCache() }

    Canvas(
        modifier
            .clipToBounds()
            .background(Colors.bg)
            .then(if (trackSelected) Modifier.background(color.copy(alpha = 0.13f)) else Modifier),
    ) {
        // The lane list isn't lazy, so a scrolled-away lane would still run its
        // whole draw under the parent's clip.
        if (viewportPx > 0) {
            val top = scroll.value
            if (laneTop + size.height <= top || laneTop >= top + viewportPx) return@Canvas
        }
        drawGrid(tl, controller.song, ui.clockAsTime)

        // What a finger is doing to a clip is drawn from the same clip that
        // will be committed, so nothing moves when it lifts.
        val drag = ui.edit.drag
        // Once for the lane: a chopped clip can be hundreds of pieces.
        val runs = if (drag == null && track.clips.any { it.fadeIn > 0 || it.fadeOut > 0 }) track.clips.runs() else null
        val chop = ui.edit.chop?.takeIf { drag == null && it.trackId == track.id }
        fun draw(clip: Clip, carried: Boolean, index: Int = -1) {
            val x0 = tl.pxOf(clip.start)
            val x1 = tl.pxOf(clip.end)
            if (x1 < 0f || x0 > size.width) return
            val isSel = carried || selected == track.id to clip.id
            val top = 2.dp.toPx()
            val bot = size.height - 2.dp.toPx()
            val corner = CornerRadius(minOf(CLIP_CORNER.toPx(), (x1 - x0) / 3f))
            val box = Offset(x0, top)
            val boxSize = Size((x1 - x0).coerceAtLeast(1.5f), bot - top)
            drawRoundRect(Colors.bg, box, boxSize, corner)
            drawRoundRect(color.copy(alpha = if (isSel) 0.42f else 0.30f), box, boxSize, corner)
            if (clip.isPattern) {
                drawPatternClip(controller.song, track, clip, tl, top, bot, color, labelPaint)
            } else {
                drawWaveform(waveCache, peaks[clip.take], clip, x0, x1, tl.framesPerPx, wavePaint, waveTint)
            }

            // The part a fade takes away is shaded, so it reads as a region
            // and not a stray diagonal.
            // One that was cut through goes on in the next piece.
            val run = runs?.getOrNull(index)
            val fadeIn = run?.fadeIn ?: clip.fadeIn
            val fadeOut = run?.fadeOut ?: clip.fadeOut
            val inAt = if (run == null) x0 else tl.pxOf(run.start)
            val outAt = if (run == null) x1 else tl.pxOf(run.end)
            val fxL = inAt + fadeIn / tl.framesPerPx
            val fxR = outAt - fadeOut / tl.framesPerPx
            val shade = Colors.bg.copy(alpha = 0.5f)
            if (fadeIn > 0 && fxL > x0) clipRect(x0, top, x1, bot) { drawPath(
                Path().apply { moveTo(inAt, top); lineTo(fxL, top); lineTo(inAt, bot); close() }, shade,
            ) }
            if (fadeOut > 0 && fxR < x1) clipRect(x0, top, x1, bot) { drawPath(
                Path().apply { moveTo(outAt, top); lineTo(fxR, top); lineTo(outAt, bot); close() }, shade,
            ) }
            chop?.takeIf { it.clipId == clip.id }?.let { drawChop(it, tl, x0, x1, top, bot) }
            // A hairline where one clip meets the next: a cut has to show.
            drawRoundRect(Colors.bg, box, boxSize, corner, style = Stroke(1.dp.toPx()))
            if (!isSel) return
            if (fadeIn > 0 && fxL > x0) clipRect(x0, top, x1, bot) { drawLine(Colors.text, Offset(inAt, bot), Offset(fxL, top), strokeWidth = 1.5.dp.toPx()) }
            if (fadeOut > 0 && fxR < x1) clipRect(x0, top, x1, bot) { drawLine(Colors.text, Offset(fxR, top), Offset(outAt, bot), strokeWidth = 1.5.dp.toPx()) }
            drawRoundRect(Colors.text, box, boxSize, corner, style = Stroke(2.dp.toPx()))
            if (drag is ClipDrag.Move) return
            val cy = (top + bot) / 2f
            for (x in floatArrayOf(x0, x1)) drawCircle(Colors.text, GRIP_R.toPx(), Offset(x, cy))
            // Handles on the ramps, while the fade page is open.
            if (!clip.isPattern && ui.edit.toolFor(clip.id) == ClipTool.Fade) {
                val r = 7.dp.toPx()
                for (x in floatArrayOf(fxL, fxR)) {
                    drawCircle(Colors.text, r, Offset(x, top + r))
                    drawCircle(color, r * 0.55f, Offset(x, top + r))
                }
            }
        }
        for ((i, clip) in track.clips.withIndex()) {
            when {
                drag == null || drag.clip.id != clip.id || drag.fromTrack != track.id -> draw(clip, false, i)
                drag is ClipDrag.Move -> Unit
                else -> draw(drag.clip, false)
            }
        }
        // A carried clip rides above everything, in whichever lane it is over.
        if (drag is ClipDrag.Move && drag.toTrack == track.id) draw(drag.clip, true)

        // Live recording region on armed tracks. recFrames is read only inside
        // this branch, so an idle lane doesn't recompose with it.
        val status = controller.status
        if (status.recording && track.armed && status.recStartFrame >= 0) {
            // Over the loop a take starts again at the region's start each
            // time around, so the box follows the pass being sung now.
            val s = controller.song
            val end = status.recStartFrame + controller.recFrames
            val around = s.loopEnabled && status.recStartFrame < s.loopEnd && end > s.loopEnd
            val x0 = tl.pxOf(if (around) s.loopStart else status.recStartFrame)
            val x1 = maxOf(tl.lineX, x0)
            if (x1 >= 0f && x0 <= size.width) {
                val corner = CornerRadius(CLIP_CORNER.toPx())
                val box = Offset(x0, 2.dp.toPx())
                val boxSize = Size(x1 - x0, size.height - 4.dp.toPx())
                drawRoundRect(Colors.red.copy(alpha = 0.32f), box, boxSize, corner)
                drawRoundRect(Colors.red, box, boxSize, corner, style = Stroke(1.5.dp.toPx()))
            }
        }

        drawLine(Colors.text, Offset(tl.lineX, 0f), Offset(tl.lineX, size.height), strokeWidth = 1.5.dp.toPx())
    }
}

/** What the Chop page would do: a line at each cut, what would go in the dark, what would be louder or softer tinted. */
private fun DrawScope.drawChop(desk: org.paw.app.ChopDesk, tl: TimelineState, x0: Float, x1: Float, top: Float, bot: Float) {
    val v = desk.view ?: return
    val l = maxOf(x0, 0f); val r = minOf(x1, size.width)
    if (r <= l) return
    clipRect(l, top, r, bot) {
        for ((i, g) in v.segments.withIndex()) {
            val a = tl.pxOf(v.from(i)); val b = tl.pxOf(v.to(i))
            if (b < l || a > r) continue
            val e = desk.edit(i)
            val tint = if (e.out) Colors.bg.copy(alpha = 0.75f) else if (e.gainDb != 0f) (if (e.gainDb > 0) Colors.on else Colors.red).copy(alpha = 0.22f)
                else if (!desk.level && g.kind == org.paw.app.model.SegmentKind.Silent) Colors.bg.copy(alpha = 0.35f) else null
            if (tint != null) drawRect(tint, Offset(a, top), Size(b - a, bot - top))
            if (desk.hearing == i) drawRect(Colors.text.copy(alpha = 0.16f), Offset(a, top), Size(b - a, bot - top))
            if (i > 0 && !desk.level) drawLine(Colors.accent, Offset(a, top), Offset(a, bot), strokeWidth = 1.5.dp.toPx())
        }
    }
}

// ------------------------------------------------------------ pattern clips --

/**
 * A pattern clip: its name, a faint line where each repeat starts, and a mark
 * per hit, one row per sample of the track's kit, the way the step grid has
 * them.
 */
private fun DrawScope.drawPatternClip(
    song: Song,
    track: Track,
    clip: Clip,
    tl: TimelineState,
    top: Float,
    bot: Float,
    color: Color,
    labelPaint: android.graphics.Paint,
) {
    val p = song.pattern(clip.pattern) ?: return
    val len = song.framesOf(p.lengthTicks)
    if (len <= 0) return
    val x0 = tl.pxOf(clip.start)
    val x1 = tl.pxOf(clip.end)
    val labelH = labelPaint.textSize + 6f
    drawContext.canvas.nativeCanvas.apply {
        save()
        clipRect(x0, top, x1, bot)
        drawText(p.name, x0 + 6f, top + labelPaint.textSize + 2f, labelPaint)
        restore()
    }

    // Repeat boundaries.
    var rep = len - Math.floorMod(clip.srcStart, len)
    if (rep == len) rep = 0
    while (rep < clip.length) {
        val x = tl.pxOf(clip.start + rep)
        if (rep > 0 && x in 0f..size.width) drawLine(color.copy(alpha = 0.5f), Offset(x, top), Offset(x, bot))
        rep += len
    }

    if (track.kind == TRACK_INSTRUMENT) return drawNotes(song, clip, p, tl, top + labelH, bot - 4f, color)

    val rows = track.samples.size
    if (rows == 0) return
    val rowH = (bot - top - labelH - 4f) / rows
    val stepPx = song.framesOf(p.ticksPerStep) / tl.framesPerPx
    val markW = (stepPx * 0.6f).coerceIn(2f, 10f)
    val visStart = tl.frameAt(0f)
    val visEnd = tl.frameAt(size.width)
    for (h in p.hits) {
        if (h.tick >= p.lengthTicks) continue
        val row = track.samples.indexOfFirst { it.id == h.sample }
        if (row < 0) continue
        val y = top + labelH + row * rowH
        var pos = Math.floorMod(song.framesOf(h.tick) - clip.srcStart, len)
        while (pos < clip.length) {
            val f = clip.start + pos
            if (f > visEnd) break
            if (f >= visStart - len) {
                val x = tl.pxOf(f)
                drawRect(color, Offset(x, y + 1f), Size(markW, (rowH - 2f).coerceAtLeast(1f)))
            }
            pos += len
        }
    }
}

/** The notes of a part, high ones on top, in the room between [top] and [bot]. */
private fun DrawScope.drawNotes(song: Song, clip: Clip, p: org.paw.app.model.Pattern, tl: TimelineState, top: Float, bot: Float, color: Color) {
    if (p.notes.isEmpty()) return
    val len = song.framesOf(p.lengthTicks)
    // An octave at least, so two notes a step apart look like that.
    val highest = p.notes.maxOf { it.pitch }
    val lowest = p.notes.minOf { it.pitch }
    val span = maxOf(highest - lowest + 1, 12)
    val from = highest + (span - (highest - lowest + 1)) / 2
    val rowH = (bot - top) / span
    val barH = (rowH * 0.85f).coerceIn(2f, 8.dp.toPx())
    val visStart = tl.frameAt(0f)
    val visEnd = tl.frameAt(size.width)
    for (n in p.notes) {
        if (n.tick >= p.lengthTicks) continue
        val y = top + (from - n.pitch) * rowH + (rowH - barH) / 2
        val long = song.framesOf(n.length)
        var pos = Math.floorMod(song.framesOf(n.tick) - clip.srcStart, len)
        while (pos < clip.length) {
            val f = clip.start + pos
            if (f > visEnd) break
            if (f + long >= visStart) {
                val x = tl.pxOf(f)
                val end = tl.pxOf(minOf(f + long, clip.end))
                drawRect(color.copy(alpha = 0.45f + 0.55f * n.velocity / 127f), Offset(x, y), Size((end - x - 1f).coerceAtLeast(1.5f), barH))
            }
            pos += len
        }
    }
}

// ----------------------------------------------------------------- waveform --

private data class WaveKey(val take: String, val srcStart: Long, val length: Long, val gain: Float, val tile: Int)

/**
 * The tiles in view, in the clip's own pixels, so a moving timeline only moves
 * them. Zoom and lane height are part of their shape: a change in either
 * starts over.
 */
private class WaveCache {
    private val tiles = HashMap<WaveKey, WaveTile>()
    private var framesPerPx = -1f
    private var laneH = -1f

    fun get(key: WaveKey, framesPerPx: Float, laneH: Float, build: () -> FloatArray): WaveTile {
        // The size guard catches trim drags, whose key moves every frame.
        if (framesPerPx != this.framesPerPx || laneH != this.laneH || tiles.size > 256) {
            tiles.clear()
            this.framesPerPx = framesPerPx
            this.laneH = laneH
        }
        return tiles.getOrPut(key) { WaveTile(build()) }
    }

    /** The picture of a tile that has been in sight for some frames, or null while its lines are drawn. */
    fun picture(tile: WaveTile, laneH: Float): ImageBitmap? {
        tile.drawnAt = ++draws
        tile.picture?.let { return it }
        if (!WAVE_PICTURES || ++tile.seen < STEADY_FRAMES) return null
        // One at a time, whichever lane it is for, so that no frame has to wait for many.
        val now = System.nanoTime()
        if (now - lastMade < PICTURE_EVERY_NS) return null
        lastMade = now
        // Only what is about to be drawn again is worth its memory.
        val kept = tiles.values.filter { it.picture != null }
        if (kept.size >= MOST_PICTURES) kept.minByOrNull { it.drawnAt }?.picture = null
        return wavePicture(tile.lines, kotlin.math.ceil(laneH).toInt()).also { tile.picture = it }
    }

    private var draws = 0L

    private companion object {
        const val STEADY_FRAMES = 4
        const val MOST_PICTURES = 6
        const val PICTURE_EVERY_NS = 10_000_000L
        var lastMade = 0L
    }
}

/** The waveform of a clip whose left edge is at [x0], as far as it is in view. */
private fun DrawScope.drawWaveform(
    cache: WaveCache,
    peaks: PeakData?,
    clip: Clip,
    x0: Float,
    x1: Float,
    framesPerPx: Float,
    paint: android.graphics.Paint,
    tint: ColorFilter,
) {
    peaks ?: return
    val total = (x1 - x0).toInt()
    if (peaks.data.size < 2 || total < 1) return
    // On whole pixels, so that nothing shimmers while it slides.
    val left = kotlin.math.floor(x0)
    val from = (-left / WAVE_TILE).toInt().coerceAtLeast(0)
    val to = ((minOf(left + total, size.width) - left - 1) / WAVE_TILE).toInt()
    for (tile in from..to) {
        val first = tile * WAVE_TILE
        val part = cache.get(WaveKey(clip.take, clip.srcStart, clip.length, clip.gain, tile), framesPerPx, size.height) {
            waveLines(peaks, clip.srcStart, framesPerPx.toDouble(), first, minOf(WAVE_TILE, total - first), total, size.height, 6f, clip.gain)
        }
        val picture = cache.picture(part, size.height)
        if (picture != null) drawImage(picture, Offset(left + first - WAVE_EDGE, 0f), colorFilter = tint)
        else withTransform({ translate(left = left + first) }) {
            drawContext.canvas.nativeCanvas.drawLines(part.lines, paint)
        }
    }
}
