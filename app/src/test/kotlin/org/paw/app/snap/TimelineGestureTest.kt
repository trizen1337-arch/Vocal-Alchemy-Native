package org.paw.app.snap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.SongController
import org.paw.app.model.SnapGrid
import org.paw.app.ui.SongScreen
import org.paw.app.ui.SongUi
import org.paw.app.ui.TimelineState

/**
 * Fingers on the real song screen. The demo song: Guitar (1) has clips at
 * 0-8 s and 10-20 s, Vox (2) one at 4-16 s, Drums (3) one at 0-20 s, Bass (4)
 * none, then a beat track.
 */
class TimelineGestureTest : SnapshotBase() {
    private val sr = 48_000L
    private lateinit var c: SongController
    private lateinit var tl: TimelineState
    private lateinit var ui: SongUi

    /** The song standing still with the line at [at] seconds, 100 px a second. */
    private fun open(at: Double = 5.0, snap: SnapGrid = SnapGrid.Off) {
        c = demoController(app) {
            ShadowEngine.transport = 0
            ShadowEngine.playheadFrame = (at * sr).toLong()
        }
        c.clearLoop()
        tl = TimelineState()
        ui = SongUi().apply { this.snap = snap }
        content { SongScreen(controller = c, onBack = {}, onOpenSettings = {}, ui = ui, tl = tl) }
        settle()
        tl.framesPerPx = 480f
        compose.waitForIdle()
        assertEquals((at * sr).toLong(), tl.lineFrame)
    }

    /** How far a finger goes before it counts as dragging. */
    private val slop get() = android.view.ViewConfiguration.get(composeRule.activity).scaledTouchSlop.toFloat()
    private val headerPx get() = 128 * 2.625f
    private val laneHPx get() = 82 * 2.625f

    /** Screen x of [seconds] on the timeline. */
    private fun x(seconds: Double) = headerPx + tl.pxOf((seconds * sr).toLong())
    private fun y(lane: Int, part: Float = 0.5f) = laneHPx * (lane + part)

    private fun touch(block: TouchInjectionScope.() -> Unit) {
        compose.onNodeWithTag("lanes").performTouchInput(block)
        settle()
    }

    private fun TouchInjectionScope.drag(from: Offset, to: Offset, steps: Int = 20, hold: Long = 0) {
        down(from)
        if (hold > 0) advanceEventTime(hold)
        // Held still for a moment at the end, so it is put down and not thrown.
        for (i in 1..steps) moveTo(from + (to - from) * (i / steps.toFloat()), delayMillis = 16)
        repeat(8) { moveTo(to, delayMillis = 16) }
        up()
    }

    private fun seconds(frames: Long) = frames / sr.toDouble()
    private fun assertNear(want: Double, got: Double, within: Double = 0.03) = assertTrue("$got, wanted $want", abs(want - got) <= within)

    @Test fun pinchWithFingersOnTwoTracksZoomsAroundTheLine() {
        open()
        val before = tl.framesPerPx
        touch { pinch(Offset(500f, y(0)), Offset(400f, y(0)), Offset(700f, y(1)), Offset(900f, y(2))) }
        assertTrue("${tl.framesPerPx}", tl.framesPerPx < before / 1.5f)
        assertEquals(5 * sr, tl.lineFrame)
        assertNull(c.selectedClip)
        touch { pinch(Offset(400f, y(0)), Offset(560f, y(0)), Offset(900f, y(2)), Offset(640f, y(1))) }
        assertTrue("${tl.framesPerPx}", tl.framesPerPx > before / 2f)
    }

    @Test fun pinchStillWorksWithAFingerOnTheNames() {
        open()
        val before = tl.framesPerPx
        touch { pinch(Offset(250f, y(1)), Offset(80f, y(1)), Offset(600f, y(1)), Offset(900f, y(2))) }
        assertTrue(tl.framesPerPx < before / 1.5f)
    }

    @Test fun fingersOneAboveTheOtherMakeTheTracksTaller() {
        open()
        val before = tl.framesPerPx
        touch { pinch(Offset(700f, y(1)), Offset(700f, y(0)), Offset(720f, y(2)), Offset(720f, y(3))) }
        assertEquals(before, tl.framesPerPx, 0f)
        assertTrue(ui.edit.laneScale > 1.3f)
    }

    @Test fun draggingSlidesTheSongUnderTheLineAndSeeks() {
        open()
        touch { drag(Offset(900f, y(3)), Offset(600f, y(3))) }
        // 300 px at 100 px a second, less what it takes to tell a drag from a tap.
        assertNear(8.0 - slop / 100, seconds(tl.lineFrame))
        assertEquals(tl.lineFrame, ShadowEngine.playheadFrame)
        // It works over a clip too, and moves none of them.
        val clips = c.song.tracks
        touch { drag(Offset(600f, y(0)), Offset(900f, y(0))) }
        assertNear(5.0, seconds(tl.lineFrame), 0.05)
        assertEquals(clips, c.song.tracks)
    }

    @Test fun aSongBeginsBesideTheTrackNames() {
        open(at = 0.0)
        val gap = tl.pxOf(0)
        assertTrue("$gap", gap in 0f..(12 * 2.625f))
        assertEquals(gap, tl.lineX, 0.5f)
        // Everything but the gap shows what comes after bar 1.
        assertTrue(seconds(tl.frameAt(tl.laneWidthPx)) * 100 > tl.laneWidthPx * 0.94f)
        // A first drag to the left moves the song with the finger at once.
        val under = tl.frameAt(700f - headerPx)
        touch { drag(Offset(700f, y(3)), Offset(500f, y(3))) }
        assertEquals(500f + slop, headerPx + tl.pxOf(under), 6f)
        assertTrue(tl.lineX <= tl.laneWidthPx / 2 + 0.5f)
        // Back to the start, bar 1 is back beside them.
        compose.onNodeWithContentDescription("Back to the start").performClick()
        settle()
        assertEquals(0L, tl.lineFrame)
        assertEquals(gap, tl.pxOf(0), 0.5f)
    }

    @Test fun aClipAtTheStartIsTrimmedAndCarriedWithoutMovingTheLine() {
        open(at = 0.0)
        c.selectedClip = 1 to 1
        compose.waitForIdle()
        touch { drag(Offset(x(0.0) + 2f, y(0)), Offset(x(0.5) + 2f, y(0))) }
        val a = c.song.track(1)!!.clips.first { it.id == 1 }
        assertNear(0.5, seconds(a.start)); assertNear(0.5, seconds(a.srcStart))
        assertEquals(0L, tl.lineFrame)
        // Held and carried back against the names it goes to bar 1 and no further.
        c.selectedClip = null
        compose.waitForIdle()
        touch { drag(Offset(x(2.0), y(0)), Offset(x(1.0), y(0)), hold = 700) }
        assertEquals(0L, c.song.track(1)!!.clips.first { it.id == 1 }.start)
        assertEquals(0L, tl.lineFrame)
    }

    @Test fun aThrowGlidesOnAndATouchStopsIt() {
        open()
        touch {
            down(Offset(900f, y(3)))
            repeat(6) { moveBy(Offset(-60f, 0f), delayMillis = 10) }
            up()
        }
        val thrown = seconds(tl.lineFrame)
        assertTrue("$thrown", thrown > 10.0)
        assertEquals(tl.lineFrame, ShadowEngine.playheadFrame)
        // It never goes ahead of bar 1.
        touch {
            down(Offset(400f, y(3)))
            repeat(8) { moveBy(Offset(80f, 0f), delayMillis = 8) }
            up()
        }
        assertTrue(tl.lineFrame in 0..(thrown * sr).toLong())
    }

    @Test fun theMagnetPutsTheLineOnTheBeat() {
        open(at = 5.0, snap = SnapGrid.Beat)
        val beat = 60.0 / 112
        // Aim a few pixels beside a beat line.
        val target = beat * 12
        val from = 700f
        touch { drag(Offset(from, y(3)), Offset(from - ((target - 5.0) * 100).toFloat() - slop + 5f, y(3))) }
        assertEquals(12.0, seconds(tl.lineFrame) / beat, 0.001)
    }

    @Test fun tapSelectsShowsTheToolsAndTapsAgainToLetGo() {
        open()
        touch { click(Offset(x(5.5), y(0))) }
        assertEquals(1 to 1, c.selectedClip)
        assertEquals(1, c.selectedTrack)
        compose.onNodeWithTag("clip-toolbar").assertExists()
        touch { click(Offset(x(5.5), y(0))) }
        assertNull(c.selectedClip)
        compose.onNodeWithTag("clip-toolbar").assertDoesNotExist()
        // An empty spot chooses the track alone.
        touch { click(Offset(x(5.5), y(3))) }
        assertNull(c.selectedClip)
        assertEquals(4, c.selectedTrack)
    }

    @Test fun splitCutsAtTheLineAndTheNextCutFollows() {
        open(at = 3.217)
        touch { click(Offset(x(4.0), y(0))) }
        compose.onNodeWithContentDescription("Split").performClick()
        settle()
        val at = (3.217 * sr).toLong()
        val clips = c.song.track(1)!!.clips
        assertEquals(3, clips.size)
        assertEquals(at, clips[0].end)
        assertEquals(at, clips[1].start)
        assertEquals(at, clips[1].srcStart)
        assertEquals(1 to clips[1].id, c.selectedClip)
        // Slide on, cut again, bin the middle: how a breath comes out.
        touch { drag(Offset(900f, y(3)), Offset(850f, y(3))) }
        compose.onNodeWithTag("lanes")
        c.selectedClip = 1 to clips[1].id
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Split").performClick()
        settle()
        assertEquals(4, c.song.track(1)!!.clips.size)
        // With the line off the clip nothing is cut.
        val n = c.song.track(1)!!.clips.size
        c.selectedClip = 1 to 2
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Split").performClick()
        settle()
        assertEquals(n, c.song.track(1)!!.clips.size)
        assertNotNull(c.message)
    }

    @Test fun holdAndReleaseOffersAnAlignedIndependentDouble() {
        open()
        val before = c.song.tracks
        touch {
            down(Offset(x(6.0), y(0)))
            advanceEventTime(700)
            up()
        }
        compose.onNodeWithText("Duplicate clip").assertExists()
        compose.onNodeWithText("Duplicate track").performClick()
        settle()
        val copy = c.song.tracks[1]
        assertEquals(before.size + 1, c.song.tracks.size)
        assertEquals(before.first().clips.map { it.take to it.start }, copy.clips.map { it.take to it.start })
        assertNotEquals(before.first().clips.first().id, copy.clips.first().id)
        assertEquals(copy.id, c.selectedTrack)
        c.undo()
        assertEquals(before, c.song.tracks)
    }

    @Test fun holdAndDragCarriesAClipToAnotherTrackInOneUndoStep() {
        open()
        val before = c.song.tracks
        touch { drag(Offset(x(6.0), y(0)), Offset(x(7.0), y(3)), hold = 700) }
        assertTrue(c.song.track(1)!!.clips.none { it.id == 1 })
        val moved = c.song.track(4)!!.clips.single()
        assertEquals(1, moved.id)
        assertNear(1.0, seconds(moved.start))
        assertEquals(4 to 1, c.selectedClip)
        assertEquals(before.first().clips.first().take, moved.take)
        c.undo()
        assertEquals(before.map { it.clips }, c.song.tracks.map { it.clips })
        assertNull(ui.edit.toolFor(1))
    }

    @Test fun anAudioClipIsNotDroppedOnABeatTrack() {
        open()
        touch { drag(Offset(x(6.0), y(2)), Offset(x(6.0), y(4)), hold = 700) }
        assertEquals(1, c.song.track(5)!!.clips.size)
        // It stays with the last track that could take it.
        assertEquals(4, c.song.tracks.count { it.clips.any { clip -> clip.id == 4 } } * 4)
    }

    @Test fun theRoundGripsTrimWithoutHolding() {
        open()
        c.selectedClip = 1 to 1
        compose.waitForIdle()
        touch { drag(Offset(x(8.0), y(0)), Offset(x(7.0), y(0))) }
        assertNear(7.0, seconds(c.song.track(1)!!.clips[0].end))
        assertEquals(5 * sr, tl.lineFrame)
        // The left edge of the second clip, brought beside the line first.
        c.selectedClip = 1 to 2
        tl.lineFrame = 10 * sr
        compose.waitForIdle()
        touch { drag(Offset(x(10.0), y(0)), Offset(x(10.5), y(0))) }
        val b = c.song.track(1)!!.clips[1]
        assertNear(10.5, seconds(b.start))
        assertNear(1.5, seconds(b.srcStart))
        assertNear(20.0, seconds(b.end))
    }

    @Test fun draggingUpScrollsAndLeavesTheSongAlone() {
        open()
        val before = c.song.tracks
        touch { drag(Offset(700f, y(4)), Offset(690f, y(1))) }
        assertEquals(5 * sr, tl.lineFrame)
        assertEquals(before, c.song.tracks)
        assertNull(c.selectedClip)
    }

    @Test fun copyThenAnEmptySpotOffersPasteAtTheLine() {
        open()
        c.selectedClip = 1 to 1
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Copy").performClick()
        settle()
        touch { click(Offset(x(6.0), y(3))) }
        compose.onNodeWithText("Paste").performClick()
        settle()
        val pasted = c.song.track(4)!!.clips.single()
        assertEquals(5 * sr, pasted.start)
        assertEquals(c.song.track(1)!!.clips[0].take, pasted.take)
        assertNotEquals(c.song.track(1)!!.clips[0].uid, pasted.uid)
        assertEquals(4 to pasted.id, c.selectedClip)
    }

    @Test fun nothingMovesTheLineDuringATake() {
        c = demoController(app) {
            ShadowEngine.transport = org.paw.app.TRANSPORT_RECORDING
            ShadowEngine.recording = true
            ShadowEngine.recStartFrame = 2 * sr
            ShadowEngine.playheadFrame = 5 * sr
        }
        tl = TimelineState()
        ui = SongUi()
        content { SongScreen(controller = c, onBack = {}, onOpenSettings = {}, ui = ui, tl = tl) }
        settle()
        tl.framesPerPx = 480f
        compose.waitForIdle()
        val before = c.song.tracks
        touch { drag(Offset(900f, y(0)), Offset(500f, y(0))) }
        touch { drag(Offset(700f, y(0)), Offset(900f, y(2)), hold = 700) }
        assertEquals(5 * sr, tl.lineFrame)
        assertEquals(5 * sr, ShadowEngine.playheadFrame)
        assertEquals(before, c.song.tracks)
        // Zooming is only looking.
        touch { pinch(Offset(500f, y(0)), Offset(400f, y(0)), Offset(700f, y(1)), Offset(900f, y(2))) }
        assertTrue(tl.framesPerPx < 480f)
    }
}
