package org.paw.app.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.Clip
import org.paw.app.model.SnapGrid
import org.paw.app.model.Song
import org.paw.app.model.movedTo
import org.paw.app.model.snapDelta
import org.paw.app.model.snapFrame
import org.paw.app.model.trimmedLeft
import org.paw.app.model.trimmedRight
import org.paw.app.model.withFades

// Everything a finger does to the timeline.
//
//  - drag sideways        slides the song under the line, and it glides on
//  - drag up or down      scrolls the tracks
//  - pinch anywhere       zooms time; two fingers one above the other zoom
//                         the track height
//  - tap a clip           selects it and brings up its tools, again lets go
//  - hold a clip, drag    carries it, along the track or onto another
//  - drag a round grip    trims that edge
//
// One handler on the workspace does all of it. Handlers per lane each saw one
// finger of a pinch that spanned two tracks, and none could hand a clip over.

/** The pages of the tool strip under the timeline. */
enum class ClipTool { Volume, Shift, Fade, Pitch, Stretch, Takes, Chop, Even }

/** A clip under a finger: [clip] is how it will be when it lifts. */
internal sealed interface ClipDrag {
    val fromTrack: Int
    val clip: Clip

    data class Move(override val fromTrack: Int, override val clip: Clip, val toTrack: Int) : ClipDrag
    data class Trim(override val fromTrack: Int, override val clip: Clip, val left: Boolean) : ClipDrag
    data class Fade(override val fromTrack: Int, override val clip: Clip, val left: Boolean) : ClipDrag
}

/** What is being done to clips on screen right now; none of it is saved. */
@Stable
class EditState {
    internal var menuClip: Int? by mutableStateOf(null)
    internal var drag: ClipDrag? by mutableStateOf(null)

    /** Track height against the usual one, from a vertical pinch. */
    var laneScale by mutableFloatStateOf(1f)

    private var tool: Pair<Int, ClipTool>? by mutableStateOf(null)

    /** The open tool page, if it is about this clip. */
    fun toolFor(clipId: Int?): ClipTool? = tool?.takeIf { it.first == clipId }?.second

    fun openTool(clipId: Int, t: ClipTool) {
        tool = clipId to t
    }

    /** What the open Chop page has found, for the timeline to draw. */
    internal var chop: org.paw.app.ChopDesk? by mutableStateOf(null)
    internal var picking: TakePick? by mutableStateOf(null)
    /** How the page is to start; asked again, it starts anew. */
    internal var chopWish = org.paw.app.model.ChopSettings()
        private set
    internal var chopAsk by mutableIntStateOf(0)
        private set

    /** The pieces are wanted on pads: null not, false on free ones, true over the ones that are there. The page asks
     *  which, as soon as it has found them. */
    internal var chopToPads: Boolean? by mutableStateOf(null)

    internal fun openChop(clipId: Int, wish: org.paw.app.model.ChopSettings = org.paw.app.model.ChopSettings(), level: Boolean = false, toPads: Boolean? = null) {
        chopWish = wish
        chopToPads = toPads
        chopAsk++
        openTool(clipId, if (level) ClipTool.Even else ClipTool.Chop)
    }

    fun closeTool() {
        menuClip = null
        tool = null
        chopToPads = null
    }

    fun zoomLanes(factor: Float) {
        laneScale = (laneScale * factor).coerceIn(0.7f, 2.5f)
    }
}

/**
 * Slides the song: by the finger, by the throw a drag ends in, or to a point.
 * It tells the engine where to be once the song comes to rest, because a seek
 * per touch event would restart playback sixty times a second.
 */
internal class TimelineMotion(
    private val tl: TimelineState,
    private val controller: SongController,
    private val ui: SongUi,
    private val scope: CoroutineScope,
    private val density: Density,
) {
    private var fling: Job? = null

    /** A take is running or about to: the line belongs to it. */
    private val locked: Boolean
        get() = controller.status.recording || controller.status.recPending || controller.startingRecord

    private fun now() = android.os.SystemClock.uptimeMillis()

    /** Stops a glide where it is. True if there was one. */
    fun halt(): Boolean {
        val f = fling ?: return false
        fling = null
        f.cancel()
        settle(magnet = false)
        return true
    }

    fun drag(dxPx: Float) {
        if (locked || dxPx == 0f) return
        tl.held = true
        tl.slide(dxPx)
    }

    /** The finger is off; [velocity] is in pixels a second, see [throwOf]. */
    fun release(velocity: Float) {
        if (!tl.held) return
        val throwAt = with(density) { 120.dp.toPx() }
        // While it plays, the song picks up from where the finger left it.
        if (controller.status.transport != TRANSPORT_STOPPED || abs(velocity) < throwAt) {
            settle(magnet = abs(velocity) < throwAt)
            return
        }
        fling = scope.launch {
            var last = 0f
            AnimationState(0f, velocity).animateDecay(splineBasedDecay(density)) {
                val before = tl.lineFrame
                drag(value - last)
                last = value
                if (tl.lineFrame == 0L && before == 0L) cancelAnimation()
            }
            fling = null
            settle(magnet = true)
        }
    }

    fun jumpTo(frame: Long) {
        if (locked) return
        fling?.cancel()
        fling = null
        rest(frame.coerceAtLeast(0))
    }

    /**
     * Comes to rest. With the magnet on, a line that stops a hair from the
     * edge of a clip on this track, or from the grid, goes onto it.
     */
    fun settle(magnet: Boolean) {
        if (!tl.held) return
        val at = tl.lineFrame
        val reach = (with(density) { 7.dp.toPx() } * tl.framesPerPx).toLong()
        rest(if (magnet && ui.snap != SnapGrid.Off) magnetFrame(controller.song, controller.selectedTrack, at, ui.snap, reach) else at)
    }

    private fun rest(frame: Long) {
        controller.seek(frame)
        tl.letGoAt(frame, now())
    }
}

/** The clip edge or grid line within [reach] of [at], or [at] itself. Edges
 *  first: a join between two takes matters more than the beat beside it. */
internal fun magnetFrame(song: Song, trackId: Int?, at: Long, grid: SnapGrid, reach: Long): Long {
    val edge = song.tracks.find { it.id == trackId }?.clips
        ?.flatMap { listOf(it.start, it.end) }?.minByOrNull { abs(it - at) }
    if (edge != null && abs(edge - at) <= reach) return edge
    val line = song.snapFrame(at, grid)
    return if (abs(line - at) <= reach) line else at
}

/** A finger this long still has stopped. */
private const val STILL_MS = 60L

/**
 * How fast a finger was going when it lifted. Android reports nothing while a
 * finger rests, so a drag that stops before it lifts still looks fast to the
 * tracker; the time since the last movement is what tells them apart.
 */
internal fun throwOf(tracker: VelocityTracker, movedAt: Long, liftedAt: Long): Float =
    if (liftedAt - movedAt > STILL_MS) 0f else tracker.calculateVelocity().x

internal enum class ClipEdge { Left, Right }

/**
 * The grip of a clip drawn from [x0] to [x1] that a finger at [x] is on. It
 * reaches further outside the clip than in, and a narrow clip keeps its
 * middle third for being picked up.
 */
internal fun gripAt(x0: Float, x1: Float, x: Float, reach: Float): ClipEdge? {
    val inside = minOf(reach * 0.7f, (x1 - x0) / 3f)
    val left = x >= x0 - reach && x <= x0 + inside
    val right = x <= x1 + reach && x >= x1 - inside
    return when {
        left && right -> if (abs(x - x0) <= abs(x - x1)) ClipEdge.Left else ClipEdge.Right
        left -> ClipEdge.Left
        right -> ClipEdge.Right
        else -> null
    }
}

/** Where a carried clip lands: a take keeps its own feel and moves by whole
 *  grid steps, a pattern sits on the grid itself. */
internal fun carried(clip: Clip, delta: Long, song: Song, grid: SnapGrid): Clip =
    clip.movedTo(if (clip.isPattern) song.snapFrame(clip.start + delta, grid) else clip.start + song.snapDelta(delta, grid))

private enum class Doing { Undecided, Slide, Scroll, Pinch, PinchLanes, Clip, Nothing }

/**
 * [headerPx] is the width of the track headers, whose own buttons work as
 * usual under this. [laneHPx] is read on every touch, long after the first
 * composition, so it must read state rather than capture a value.
 */
internal fun Modifier.timelineGestures(
    tl: TimelineState,
    motion: TimelineMotion,
    controller: SongController,
    ui: SongUi,
    laneScroll: ScrollState,
    headerPx: Float,
    laneHPx: () -> Float,
    onPickUp: () -> Unit,
    onSelectTrack: (Int) -> Unit,
): Modifier = pointerInput(tl, motion, controller, headerPx) {
    val edit = ui.edit
    val reach = 26.dp.toPx()
    val rim = 40.dp.toPx()

    fun trackAt(y: Float) = controller.song.tracks.getOrNull(Math.floorDiv((y + laneScroll.value).toInt(), laneHPx().toInt().coerceAtLeast(1)))
    fun selectedOn(trackId: Int?): Clip? {
        val (t, c) = controller.selectedClip ?: return null
        return if (t == trackId) controller.song.track(t)?.clips?.find { it.id == c } else null
    }
    // The topmost clip under the finger, or a sliver of one right beside it.
    fun clipAt(trackId: Int?, x: Float): Clip? {
        val clips = controller.song.track(trackId ?: return null)?.clips ?: return null
        val f = tl.frameAt(x)
        return clips.lastOrNull { f >= it.start && f < it.end }
            ?: clips.lastOrNull { (it.length / tl.framesPerPx) < reach / 2 && abs(tl.pxOf(it.start) - x) < reach / 2 }
    }

    awaitEachGesture {
        // The outer pass comes first, so a decision made here keeps the
        // buttons and the scrolling inside from acting on the same finger.
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val mouse = down.type == PointerType.Mouse
        if (mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val stoppedGlide = motion.halt()
        val onButton = awaitPointerEvent(PointerEventPass.Main).changes.any { it.id == down.id && it.isConsumed }
        val x0 = down.position.x - headerPx
        val inLanes = x0 >= 0f
        val track = if (inLanes) trackAt(down.position.y) else null
        val busy = controller.status.recording || controller.status.recPending || controller.startingRecord
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)

        val selected = selectedOn(track?.id)
        val laneY = track?.let { Math.floorMod((down.position.y + laneScroll.value).toInt(), laneHPx().toInt().coerceAtLeast(1)) / laneHPx() } ?: 0f
        // What the finger is on already, if it is one of the handles.
        val handle: ClipDrag? = if (selected == null || onButton || busy) null else {
            val a = tl.pxOf(selected.start)
            val b = tl.pxOf(selected.end)
            val fadeL = a + selected.fadeIn / tl.framesPerPx
            val fadeR = b - selected.fadeOut / tl.framesPerPx
            val fading = !selected.isPattern && edit.toolFor(selected.id) == ClipTool.Fade
            when {
                fading && abs(x0 - fadeL) < reach && (laneY < 0.45f || selected.fadeIn > 0 && abs(x0 - a) > reach) &&
                    abs(x0 - fadeL) <= abs(x0 - fadeR) -> ClipDrag.Fade(track!!.id, selected, left = true)
                fading && abs(x0 - fadeR) < reach && (laneY < 0.45f || selected.fadeOut > 0 && abs(x0 - b) > reach) ->
                    ClipDrag.Fade(track!!.id, selected, left = false)
                else -> gripAt(a, b, x0, reach)?.let { ClipDrag.Trim(track!!.id, selected, left = it == ClipEdge.Left) }
            }
        }
        val under = if (inLanes && !onButton && !busy) clipAt(track?.id, x0) else null

        var heldStill = false
        var doing = Doing.Undecided
        var mayHold = under != null && !mouse
        var moved = Offset.Zero
        var finger = down.position
        var pointer: PointerId = down.id
        var lastTime = down.uptimeMillis
        var movedAt = down.uptimeMillis
        val grabbed = tl.frameAt(x0)

        fun follow() {
            val d = edit.drag ?: return
            val song = controller.song
            val delta = tl.frameAt(finger.x - headerPx) - grabbed
            val base = song.track(d.fromTrack)?.clips?.find { it.id == d.clip.id } ?: return
            edit.drag = when (d) {
                is ClipDrag.Move -> {
                    val over = trackAt(finger.y)
                    // Patterns play their own track's sounds, so they stay on it.
                    val ok = over != null && (over.id == d.fromTrack || !base.isPattern && over.kind == song.track(d.fromTrack)?.kind)
                    d.copy(clip = carried(base, delta, song, ui.snap), toTrack = if (ok) over!!.id else d.toTrack)
                }
                is ClipDrag.Trim -> d.copy(
                    clip = if (d.left) base.trimmedLeft(song.snapFrame(base.start + delta, ui.snap))
                    else base.trimmedRight(
                        song.snapFrame(base.end + delta, ui.snap),
                        if (base.isPattern) Long.MAX_VALUE else controller.takeFramesCached(base.take),
                    ),
                )
                is ClipDrag.Fade -> d.copy(
                    clip = if (d.left) base.withFades(base.fadeIn + delta, base.fadeOut)
                    else base.withFades(base.fadeIn, base.fadeOut - delta),
                )
            }
        }

        // A clip held against the side of the lanes draws the song along.
        fun creep() {
            if (edit.drag is ClipDrag.Fade) return
            val x = finger.x - headerPx
            val gone = finger - down.position
            val push = when {
                x < rim && gone.x < 0 -> (rim - x) / rim
                x > tl.laneWidthPx - rim && gone.x > 0 -> -(x - tl.laneWidthPx + rim) / rim
                else -> 0f
            }.coerceIn(-1.4f, 1.4f)
            // With bar 1 there already nothing is left to draw along but the line, which stays.
            val more = push < 0f || tl.frameAt(tl.gapPx) > 0
            if (push != 0f && more && controller.status.transport == TRANSPORT_STOPPED) motion.drag(push * 9.dp.toPx())
            val up = finger.y - rim
            val low = finger.y - (size.height - rim)
            if (edit.drag is ClipDrag.Move) {
                if (up < 0 && gone.y < 0) laneScroll.dispatchRawDelta(up * 0.2f)
                if (low > 0 && gone.y > 0) laneScroll.dispatchRawDelta(low * 0.2f)
            }
            follow()
        }

        try {
            while (true) {
                val wait = when {
                    doing == Doing.Undecided && mayHold ->
                        (viewConfiguration.longPressTimeoutMillis - (lastTime - down.uptimeMillis)).coerceAtLeast(1L)
                    doing == Doing.Clip -> 16L
                    else -> null
                }
                val event = if (wait == null) awaitPointerEvent(PointerEventPass.Initial)
                else withTimeoutOrNull(wait) { awaitPointerEvent(PointerEventPass.Initial) }
                if (event == null) {
                    if (doing == Doing.Clip) {
                        if (!heldStill) creep()
                    } else {
                        // Held still long enough: the clip comes off the track.
                        mayHold = false
                        val clip = under ?: continue
                        doing = Doing.Clip
                        controller.selectedClip = track!!.id to clip.id
                        onSelectTrack(track.id)
                        edit.closeTool()
                        edit.drag = ClipDrag.Move(track.id, clip, track.id)
                        heldStill = true
                        onPickUp()
                    }
                    continue
                }

                // The system took the touch away (a call, a back swipe).
                if (event.changes.isNotEmpty() && event.changes.all { !it.pressed && it.isConsumed }) {
                    doing = Doing.Nothing
                    motion.settle(magnet = false)
                    break
                }
                val pressed = event.changes.filter { it.pressed }
                event.changes.maxOfOrNull { it.uptimeMillis }?.let { lastTime = it }

                if (pressed.isEmpty()) {
                    when (doing) {
                        Doing.Undecided -> if (inLanes && !onButton && !stoppedGlide) {
                            val clip = under ?: clipAt(track?.id, x0)
                            val now = clip?.let { track!!.id to it.id }
                            edit.closeTool()
                            controller.selectedClip = now.takeIf { it != controller.selectedClip }
                            track?.let { onSelectTrack(it.id) }
                        }
                        Doing.Slide -> motion.release(throwOf(tracker, movedAt, lastTime))
                        Doing.Pinch, Doing.PinchLanes -> motion.settle(magnet = false)
                        Doing.Clip -> {
                            event.changes.forEach { it.consume() }
                            edit.drag?.let {
                                if (heldStill) edit.menuClip = it.clip.id
                                else controller.commitDrag(it)
                            }
                            motion.settle(magnet = false)
                        }
                        Doing.Scroll, Doing.Nothing -> Unit
                    }
                    break
                }

                if (pressed.size >= 2 && doing != Doing.Clip) {
                    if (doing != Doing.Pinch && doing != Doing.PinchLanes) {
                        val apart = pressed[0].position - pressed[1].position
                        doing = if (abs(apart.y) > 2.5f * abs(apart.x)) Doing.PinchLanes else Doing.Pinch
                    }
                    val zoom = event.calculateZoom()
                    if (doing == Doing.Pinch) tl.zoom(zoom) else edit.zoomLanes(zoom)
                    event.changes.forEach { it.consume() }
                    continue
                }

                val change = pressed.firstOrNull { it.id == pointer } ?: pressed.first().also { pointer = it.id }
                val delta = change.positionChange()
                finger = change.position
                if (delta != Offset.Zero) movedAt = change.uptimeMillis
                tracker.addPosition(change.uptimeMillis, change.position)
                when (doing) {
                    Doing.Undecided -> {
                        moved += delta
                        val slop = if (mouse) 3.dp.toPx() else viewConfiguration.touchSlop
                        val far = moved.getDistance()
                        if (far > slop) {
                            doing = when {
                                handle != null && abs(moved.x) >= abs(moved.y) * 0.6f -> {
                                    edit.drag = handle
                                    follow()
                                    Doing.Clip
                                }
                                // The clip body follows a primary mouse drag immediately.
                                // Touch keeps long-press pickup and swipe navigation.
                                mouse && under != null && track != null && handle == null -> {
                                    controller.selectedClip = track.id to under.id
                                    onSelectTrack(track.id)
                                    edit.closeTool()
                                    edit.drag = ClipDrag.Move(track.id, under, track.id)
                                    follow()
                                    Doing.Clip
                                }
                                abs(moved.y) > abs(moved.x) -> Doing.Scroll
                                inLanes -> Doing.Slide
                                else -> Doing.Nothing
                            }
                            if (doing == Doing.Clip || doing == Doing.Slide) change.consume()
                            // Past the threshold already: a quick first move
                            // must not leave the song behind the finger.
                            if (doing == Doing.Slide) motion.drag(moved.x * (1 - slop / far))
                        }
                    }
                    Doing.Slide -> {
                        change.consume()
                        motion.drag(delta.x)
                    }
                    Doing.Clip -> {
                        change.consume()
                        if ((finger - down.position).getDistance() > viewConfiguration.touchSlop) heldStill = false
                        if (!heldStill) follow()
                    }
                    // One finger of a pinch is left over: it does nothing more.
                    Doing.Pinch, Doing.PinchLanes -> change.consume()
                    Doing.Scroll, Doing.Nothing -> Unit
                }
            }
        } finally {
            edit.drag = null
        }
    }
}

/** Puts a finished drag into the song, as one step to undo. */
private fun SongController.commitDrag(d: ClipDrag) {
    when (d) {
        is ClipDrag.Move -> placeClip(d.fromTrack, d.clip.id, d.toTrack, d.clip.start)
        is ClipDrag.Trim -> if (d.left) trimClipLeft(d.fromTrack, d.clip.id, d.clip.start) else trimClipRight(d.fromTrack, d.clip.id, d.clip.end)
        is ClipDrag.Fade -> setClipFades(d.fromTrack, d.clip.id, d.clip.fadeIn, d.clip.fadeOut)
    }
}
