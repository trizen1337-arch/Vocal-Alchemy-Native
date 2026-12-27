package org.paw.app.snap

import androidx.compose.ui.test.*
import org.junit.Assert.*
import org.junit.Test
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.MixPoint
import org.paw.app.model.VocalPhrase
import org.paw.app.model.Send
import org.paw.app.ui.InspectorTab
import org.paw.app.ui.SongMode
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongUi

class VocalMixSnapshots : SnapshotBase() {
    @Test fun vocalBusRemovalAndUndo() {
        val c = controller()
        val bus = c.addBus("Vocals")
        val fx = c.addBus("Space")
        val t = c.song.track(2)!!
        c.setMixRouting(t.copy(output = bus, sends = listOf(Send(fx, .25f))))
        c.removeTrack(bus)
        assertEquals(MASTER_TRACK_ID, c.song.track(2)!!.output)
        assertEquals(fx, c.song.track(2)!!.sends.single().bus)
        c.undo()
        assertEquals(bus, c.song.track(2)!!.output)
        c.selectedTrack = 2
        songWith(c, SongUi(SongMode.Mix).apply { open(SongPanel.Inspector(2, InspectorTab.Routing)) })
        snap("vocal-routing")
        compose.onNodeWithTag("automate-send-$fx").performScrollTo().performClick()
        compose.onNodeWithTag("mix-curve").assertIsDisplayed().performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1, c.song.track(2)!!.sends.single().automation.size)
            c.undo()
            assertTrue(c.song.track(2)!!.sends.single().automation.isEmpty())
        }
    }

    @Test fun drawAndMoveAutomation() {
        val c = controller()
        c.selectedTrack = 2
        val points = listOf(MixPoint(0, 1f), MixPoint(132_000, .4f), MixPoint(192_000, 1f), MixPoint(552_000, .85f))
        c.setMixRouting(c.song.track(2)!!.copy(gainAutomation = points))
        songWith(c, SongUi(SongMode.Mix).apply { open(SongPanel.Inspector(2, InspectorTab.Automation)) })
        snap("vocal-automation")
        compose.onNodeWithTag("mix-curve").performTouchInput { click(center) }
        val afterTap = compose.runOnIdle { c.song.track(2)!!.gainAutomation }
        assertEquals(5, afterTap.size)
        compose.onNodeWithTag("mix-curve").performTouchInput { swipe(center, center.copy(y = height * .8f)) }
        compose.runOnIdle {
            assertNotEquals(afterTap, c.song.track(2)!!.gainAutomation)
            c.undo()
            assertEquals(afterTap, c.song.track(2)!!.gainAutomation)
            c.undo()
            assertEquals(points, c.song.track(2)!!.gainAutomation)
        }
    }

    @Test fun compareAndKeepOnlySelectedLine() {
        val c = controller()
        c.selectedTrack = 2
        c.setLyrics("First line of the verse\nAnd a second after it\n\nThe hook")
        assertTrue(c.setLyricCue(0, 240_000))
        assertTrue(c.setLyricCue(1, 336_000))
        val before = c.song.track(2)!!.clips
        songWith(c, SongUi().apply { open(SongPanel.Lyrics) })
        compose.onNodeWithText("Line by line").performClick()
        snap("vocal-lines")
        compose.onNodeWithTag("lyric-takes").performClick()
        snap("vocal-comp")
        compose.onNodeWithTag("comp-hear-3").performClick()
        compose.runOnIdle {
            assertEquals(before, c.song.track(2)!!.clips)
            assertEquals(before.size + 1, ShadowEngine.clipsOf[2]!!.size)
        }
        compose.onNodeWithTag("comp-current").performClick()
        compose.runOnIdle { assertEquals(before.size, ShadowEngine.clipsOf[2]!!.size) }
        compose.onNodeWithTag("comp-keep-3").performClick()
        compose.runOnIdle {
            val after = c.song.track(2)!!.clips
            assertEquals(before.size + 1, after.size)
            assertEquals(240_000L, after.last().start)
            assertEquals(96_000L, after.last().length)
            c.undo()
            assertEquals(before, c.song.track(2)!!.clips)
        }
    }

    @Test fun finiteRunStopsAfterFiveLoops() {
        val c = emptyController(app)
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.recordLyric(1, VocalPhrase(24_000, 120_000), 5)
        assertEquals(96_000L, c.passFrames)
        assertEquals(5, c.passGoal)
        assertEquals(1, c.currentPass)
        assertTrue(ShadowEngine.recordLimit in 480_000L..528_000L)
    }

    @Test fun advanceByLineAndPrepareStack() {
        val c = controller()
        c.selectedTrack = 2
        c.setLyrics("First line of the verse\nAnd a second after it")
        assertTrue(c.setLyricCue(0, 240_000))
        assertTrue(c.setLyricCue(1, 336_000, 432_000))
        val before = c.song.track(2)!!.clips
        songWith(c, SongUi().apply { open(SongPanel.Lyrics) })
        compose.onNodeWithText("Line by line").performClick()
        compose.onNodeWithTag("lyric-bars").performClick()
        compose.onNodeWithTag("lyric-takes").performClick()
        compose.onNodeWithTag("comp-line-0").performClick()
        compose.onNodeWithText("Keep & next").assertExists()
        snap("vocal-verse")
        compose.onNodeWithTag("comp-keep-3").performClick()
        compose.runOnIdle {
            assertEquals(before.size + 1, c.song.track(2)!!.clips.size)
            assertEquals(336_000L, c.song.track(2)!!.clips.last().end)
        }
        compose.onNodeWithText("Vocal stack").performClick()
        compose.onNodeWithTag("stack-pick-3").performScrollTo().performClick()
        snap("vocal-stack")
        compose.onNodeWithTag("stack-apply").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(336_000L, c.song.track(2)!!.clips.last().start)
            c.undo()
            assertEquals(before.size + 1, c.song.track(2)!!.clips.size)
            c.undo()
            assertEquals(before, c.song.track(2)!!.clips)
        }
    }

    @Test fun chooseThreeDifferentPassesFromFiveAndUndoOnce() {
        val c = fiveVocals(app)
        c.setLyrics("I catch the last train\nEvery window holds a light\nI write my name in rain\nAnd let it ride into the night")
        repeat(4) { assertTrue(c.setLyricCue(it, it * 96_000L)) }
        songWith(c, SongUi().apply { open(SongPanel.Lyrics) })
        compose.onNodeWithText("Line by line").performClick()
        compose.onNodeWithTag("lyric-bars").performClick()
        snap("vocal-four-bars")
        compose.onNodeWithTag("lyric-takes").performClick()
        compose.onNodeWithTag("comp-line-1").performClick()
        compose.onNodeWithText("Vocal stack").performClick()
        for (i in 5 downTo 3) {
            compose.onNodeWithTag("stack-pick-$i").performScrollTo().performClick()
            settle()
        }
        compose.onNodeWithTag("stack-apply").performScrollTo().assertIsEnabled()
        snap("vocal-layers")
        compose.onNodeWithTag("stack-apply").performClick()
        compose.runOnIdle {
            assertEquals(3, c.song.tracks.size)
            assertEquals(6, c.song.track(1)!!.clips.size)
            assertEquals(3, c.song.tracks.map { it.clips.last().srcStart }.distinct().size)
            assertTrue(c.song.tracks.all { it.clips.last().start >= 96_000 && it.clips.last().end <= 192_000 })
            c.undo()
            assertEquals(5, c.song.tracks.single().clips.size)
        }
    }

    @Test fun recordLineOnChosenTrack() {
        val c = emptyController(app)
        c.selectedTrack = 1
        c.setLyrics("Start here\nAnd carry on")
        assertTrue(c.setLyricCue(1, 18_000))
        songWith(c, SongUi().apply { open(SongPanel.Lyrics) })
        compose.onNodeWithText("Time lines").performClick()
        compose.onNodeWithTag("lyric-mark").performClick()
        compose.onNodeWithTag("lyric-line-0").performClick()
        compose.onNodeWithText("Line by line").performClick()
        compose.onNodeWithTag("lyric-record").performClick()
        compose.runOnIdle {
            assertEquals(setOf(1), ShadowEngine.recordRequests.single())
            assertTrue(c.song.loopEnabled)
            assertEquals(48_000L, c.song.loopEnd - c.song.loopStart)
        }
    }
}
