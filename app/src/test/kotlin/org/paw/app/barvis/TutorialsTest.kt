package org.paw.app.barvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TutorialsTest {
    @Test fun registryHasStableLessonIdsAndTheGuide() {
        val all = Tutorials.all
        assertEquals(21, all.size)
        assertEquals(21, all.map { it.id }.toSet().size)
        assertEquals(Tutorials.guide, Tutorials.byId("first_recording"))
        for (i in 1..20) {
            val t = Tutorials.byId("lesson_$i")
            assertNotNull("lesson_$i", t)
            assertTrue(t!!.title.isNotBlank() && t.description.isNotBlank() && t.aliases.isNotEmpty())
            assertTrue(t.platforms.containsAll(TutorialPlatform.entries))
            assertTrue(t.steps.isNotEmpty())
            assertEquals(TutorialDestination.Lesson(i.toString()), t.destination)
            assertTrue(t.needsLessonsGate)
            assertFalse(t.available(false))
            assertTrue(t.available(true))
        }
        assertTrue(Tutorials.guide.available(false))
        assertTrue(Tutorials.guide.steps.contains("Start recording"))
        assertEquals(TutorialDestination.Guide("first_recording"), Tutorials.guide.destination)
        assertTrue(Tutorials.guide.permissions.any { "Microphone" in it })
    }

    @Test fun unavailableLessonsAreNotAdvertised() {
        val off = Tutorials.available(false)
        assertEquals(listOf("first_recording"), off.map { it.id })
        val offList = Tutorials.reply("show lessons", false)!!
        assertEquals("tutorial:list", offList.took)
        assertTrue(offList.buttons.all { it.tutorial == null && it.guide == "first_recording" })
        val blocked = Tutorials.reply("open lesson 2", false)!!
        assertEquals("tutorial:unavailable", blocked.took)
        assertNull(blocked.tutorial)
        assertTrue(blocked.buttons.none { it.tutorial != null })
    }

    @Test fun naturalLanguageSelectsTutorialAndLeavesOrdinaryTalkAlone() {
        val onOpen = Tutorials.reply("open lesson 2", true)!!
        assertEquals("lesson_2", onOpen.tutorial)
        assertNull(onOpen.guide)
        val select = Tutorials.reply("tutorial for voice sound good", true)!!
        assertEquals("lesson_3", select.took.removePrefix("tutorial:"))
        assertEquals("Open lesson", select.buttons.single().label)
        assertEquals("lesson_3", select.buttons.single().tutorial)
        val guide = Tutorials.reply("start first recording guide", false)!!
        assertEquals("first_recording", guide.guide)
        assertNull(guide.tutorial)
        assertNotNull(Tutorials.reply("what lessons are there", true))
        assertNull(Tutorials.reply("walk me through it", true))
        assertNull(Tutorials.reply("how do I tune my voice?", true))
        assertNull(Tutorials.reply("open the feed", true))
    }

    @Test fun barvisUsesTheSameGate() {
        val b = Barvis()
        val on = b.reply("open lesson 2", Where.App, lessonsOpen = true)
        assertEquals("lesson_2", on.tutorial)
        val off = b.reply("open lesson 2", Where.App, lessonsOpen = false)
        assertEquals("tutorial:unavailable", off.took)
        assertNull(off.tutorial)
        val inSong = b.reply("lesson 2", Where.Song, lessonsOpen = true)
        assertEquals("lesson_2", inSong.tutorial)
        assertNull(inSong.guide)
    }

    @Test fun firstRecordingGuideAdvancesOnlyFromFacts() {
        val start = FirstRecordingGuideState()
        assertEquals(FirstRecordingStep.Project, start.step)

        val opened = start.observe(FirstRecordingFacts(hasSong = true, hasVoiceTrack = true))
        assertEquals(FirstRecordingStep.Microphone, opened.step)
        assertEquals(FirstRecordingStep.Monitor, opened.observe(FirstRecordingFacts(
            hasSong = true, hasVoiceTrack = true, microphonePermission = true, inputReady = true,
        )).step)

        val atMonitor = FirstRecordingGuideState(step = FirstRecordingStep.Monitor)
        assertEquals(FirstRecordingStep.Record, atMonitor.observe(FirstRecordingFacts(hasSong = true, hasVoiceTrack = true, monitorOn = true)).step)
        assertEquals(FirstRecordingStep.Record, atMonitor.skipMonitor().observe(FirstRecordingFacts(hasSong = true, hasVoiceTrack = true)).step)

        val atRecord = FirstRecordingGuideState(step = FirstRecordingStep.Record)
        val recording = atRecord.observe(FirstRecordingFacts(recording = true))
        assertEquals(FirstRecordingStep.Stop, recording.step)
        assertTrue(recording.recordingStarted)
        // Seeing a take stop does not stop anything by itself; it just moves on once a take exists.
        val stopped = recording.observe(FirstRecordingFacts(hasTake = true))
        assertEquals(FirstRecordingStep.Playback, stopped.step)
        assertTrue(stopped.recordingStopped)
        val played = stopped.observe(FirstRecordingFacts(hasTake = true, playing = true))
        assertEquals(FirstRecordingStep.Save, played.step)
        assertTrue(played.playbackSeen)
    }

    @Test fun guideCanMinimizeResumeCancelAndFinish() {
        val atMonitor = FirstRecordingGuideState(step = FirstRecordingStep.Monitor)
        val minimized = atMonitor.minimize()
        assertTrue(minimized.minimized)
        assertTrue(minimized.active)
        // Facts keep folding while minimized, so the place is not lost.
        assertEquals(FirstRecordingStep.Record, minimized.observe(FirstRecordingFacts(monitorOn = true)).step)
        assertTrue(minimized.resume().let { !it.minimized })
        val cancelled = atMonitor.cancel()
        assertTrue(cancelled.cancelled)
        assertFalse(cancelled.active)
        assertEquals(cancelled, cancelled.observe(FirstRecordingFacts(hasSong = true, recording = true)))
        val finished = atMonitor.finish()
        assertTrue(finished.finished)
        assertFalse(finished.active)
    }
}
