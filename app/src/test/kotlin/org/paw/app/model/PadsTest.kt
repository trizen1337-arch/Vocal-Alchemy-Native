package org.paw.app.model

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.SongController
import org.paw.app.snap.ShadowEngine
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// Kits, pads and playing them in.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class PadsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var c: SongController

    @Before
    fun setUp() {
        ShadowEngine.reset()
        val store = ProjectStore(context)
        val dir = store.dirFor("Pads")
        dir.deleteRecursively()
        // 120 bpm: a sixteenth is 6000 frames, a bar 96000.
        val song = Song(
            name = "Pads", tempoBpm = 120f, nextTrackId = 3, nextClipId = 1, nextPatternId = 1, nextSampleId = 1,
            tracks = listOf(Track(id = 1, name = "Vox", inputDevice = InputDevice.Mic, inputMode = INPUT_CH1)),
        )
        store.save(dir, song)
        c = SongController(context, store, dir, song)
        c.start()
        org.paw.app.AppPrefs.of(context).lastKit = FIRST_KIT
    }

    @After fun tearDown() = c.stop()

    private fun idle(ms: Long = 100) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done()) {
            assertTrue("waited for $what", System.currentTimeMillis() < end)
            idle(20)
            Thread.sleep(5)
        }
    }
    private fun pads(id: Int) = c.song.track(id)!!.samples

    /** What is promised about every sound is what is in the app. */
    @Test fun everyKitIsWhole() {
        assertEquals(8, c.kits.kits.size)
        for (kit in c.kits.kits) {
            assertEquals(Place.entries.size, kit.sounds.size)
            assertTrue(kit.name, kit.line.isNotEmpty())
            for (place in Place.entries.indices) {
                val head = c.kits.file(kit.take(place)).readBytes()
                fun int(at: Int, n: Int) = (0 until n).sumOf { (head[at + it].toInt() and 0xff) shl (8 * it) }
                assertEquals("RIFF", head.decodeToString(0, 4))
                assertEquals(48000, int(24, 4))
                assertEquals("${kit.id} $place", kit.frames[place], int(40, 4).toLong() / (2 * int(22, 2)))
            }
        }
        assertFalse(c.kits.file("kit/../../databases/x").exists())
    }

    /** Every instrument that comes with the app stands in the list, once. */
    @Test fun everyInstrumentHasItsKind() {
        val font = context.assets.open("starter.sf2").use { it.readBytes() }
        val tag = "phdr".toByteArray()
        val at = (0 until font.size - 8).first { i -> tag.indices.all { font[i + it] == tag[it] } }
        val size = (0 until 4).sumOf { (font[at + 4 + it].toInt() and 0xff) shl (8 * it) }
        val names = (0 until size / 38 - 1).map { font.decodeToString(at + 8 + 38 * it, at + 28 + 38 * it).substringBefore('\u0000') }
        assertEquals(54, names.size)
        assertEquals(names.sorted(), org.paw.app.ui.InstrumentKind.entries.flatMap { it.sounds.toList() }.sorted())
        // Songs name a sound by its number.
        assertEquals(listOf("Piano", "Soft keys", "808", "808 hard", "Sub bass", "Pluck", "Nylon guitar", "Bells", "Music box", "Strings", "Choir pad", "Brass", "Organ", "Lead", "Flute"), names.take(15))
    }

    @Test fun aNewBeatTrackIsReadyToPlay() {
        val before = c.song
        val id = c.addBeatTrack()
        assertEquals(Place.entries.map { it.group }, pads(id).map { it.group })
        assertEquals("Trap", c.kitOf(c.song.track(id)!!)!!.name)
        assertTrue(pads(id)[8].cutsItself)
        until("the kit") { ShadowEngine.bankSize == 16 }
        assertTrue(ShadowEngine.bankPaths[0].endsWith("kits/trap-1/00.wav"))
        c.undo()
        assertEquals(before.tracks, c.song.tracks)
        // The next one begins with the kit chosen last.
        val other = c.addBeatTrack()
        c.setKit(other, "lofi-1")
        val third = c.addBeatTrack()
        assertEquals("Lo-fi", c.kitOf(c.song.track(third)!!)!!.name)
    }

    @Test fun stepsLevelsAndOwnSoundsOutliveAKit() {
        val id = c.addBeatTrack()
        val snare = pads(id)[1]
        c.changePad(id, snare.copy(gain = 0.5f, pitch = 3f))
        val own = c.placePads(id, listOf(Sample(0, "Mine", "audio/mine.wav", 0, 9000)), null).single()
        c.removeSample(id, pads(id)[2].id)
        val p = c.newPattern(id)
        c.setStep(p, snare.id, 4, true)
        val before = c.song
        c.setKit(id, "drill-1")
        val now = pads(id)
        assertEquals(17, now.size)
        assertEquals((0..15).toList() + -1, now.map { it.place })
        assertEquals(now.size, now.map { it.id }.toSet().size)
        assertEquals(snare.id, now[1].id)
        assertEquals("kit/drill-1/01.wav", now[1].take)
        assertEquals(0.5f, now[1].gain)
        assertEquals(0f, now[1].pitch)
        assertEquals(own, now.last().id)
        assertEquals(before.pattern(p), c.song.pattern(p))
        c.undo()
        assertEquals(before.tracks, c.song.tracks)
        // A sound swapped by hand goes with the next kit, one added stays.
        c.swapSound(id, snare.id, c.kits.kit("live-1")!!, 5)
        assertEquals("kit/live-1/05.wav" to 1, pads(id).first { it.id == snare.id }.let { it.take to it.place })
        val added = c.addSound(id, c.kits.kit("hands-1")!!, 14)!!
        c.setKit(id, "club-1")
        assertEquals("Triangle", pads(id).first { it.id == added }.name)
        assertEquals("kit/club-1/01.wav", pads(id).first { it.id == snare.id }.take)
        while (pads(id).size < 32) c.addSound(id, c.kits.kit("hands-1")!!, 0)
        assertNull(c.addSound(id, c.kits.kit("hands-1")!!, 0))
    }

    @Test fun aPadsSettingsAreKeptAndHeard() {
        val id = c.addBeatTrack()
        until("the kit") { ShadowEngine.bankSize == 16 }
        val pad = pads(id)[4]
        val turned = pad.copy(pitch = 12f, from = 0.25f, to = 0.75f, fadeIn = 10f, fadeOut = 100f, pan = -0.5f, gain = 0.5f, reverse = true, hold = true, group = 2)
        val before = c.song
        c.previewPad(id, turned)
        assertEquals(before, c.song)
        val length = pad.length.toFloat()
        val shape = floatArrayOf(0.5f, -0.5f, 2f, 0.25f * length, 0.75f * length, 480f, 4800f, 1f, 0f, 1f, 2f)
        fun now() = ShadowEngine.bankShapes.copyOfRange(4 * SHAPE_STRIDE, 5 * SHAPE_STRIDE)
        until("the knob to be heard") { now().contentEquals(shape) }
        c.changePad(id, turned)
        assertEquals(turned, pads(id)[4])
        assertEquals(c.song.tracks, songFromJson(c.song.toJson()).tracks)
        c.undo()
        until("the old sound") { now()[0] == 1f }
        assertArrayEquals(pad.shape(), now(), 0f)
        assertEquals((length / 4).toLong(), turned.sounds)
        // A pad nothing was done to is written as it always was.
        val plain = Sample(1, "Kick", "audio/k.wav", 0, 4800)
        val keys = Song(name = "x", tracks = listOf(Track(1, "B", kind = TRACK_BEAT, samples = listOf(plain)))).toJson()
            .getJSONArray("tracks").getJSONObject(0).getJSONArray("samples").getJSONObject(0).keys().asSequence().toSet()
        assertEquals(setOf("id", "name", "take", "srcStart", "length", "gain"), keys)
    }

    @Test fun aHitBelongsToTheNearestStep() {
        val p = Pattern(1, "P")
        assertEquals(listOf(0, 0, 1, 1, 0), listOf(0, 119, 120, 359, 3839).map { p.stepOf(it) })
        val perTick = 25.0  // 120 bpm
        assertEquals(240, p.tapTick(5000, perTick, true))
        assertEquals(200, p.tapTick(5000, perTick, false))
        assertEquals(0, p.tapTick(95000, perTick, true))
        assertEquals(3800, p.tapTick(95000, perTick, false))
    }

    /** Taps [index] while the engine is at [engine] frames of the loop. */
    private fun tap(track: Int, index: Int, engine: Long) {
        ShadowEngine.previewPos = engine
        c.padDown(track, pads(track)[index].id, SystemClock.uptimeMillis())
    }

    @Test fun whatIsTappedJoinsThePattern() {
        val id = c.addBeatTrack()
        val before = c.song
        ShadowEngine.outputLatency = 1000
        c.setCountIn(1)
        c.selectedTrack = id
        c.padsOpen = id to null
        c.toggleRecord()
        assertEquals(id, c.recordingPads)
        val pattern = c.partToShow!!
        assertEquals(2, c.song.pattern(pattern)!!.bars)
        until("the loop") { ShadowEngine.preview?.loop == 192000L }
        ShadowEngine.preview!!.let {
            assertEquals(96000L, it.lead)
            assertEquals(24000.0, it.clickFrames, 0.0)
            assertTrue(it.clickAlong)  // nothing to play along to yet
        }
        // Counting in: a stray tap is only heard, one just before the start is it.
        ShadowEngine.previewPos = -48001
        idle()
        assertEquals(2, c.padCountIn)
        tap(id, 0, -48001)
        assertTrue(c.song.pattern(pattern)!!.hits.isEmpty())
        tap(id, 0, -2001)
        fun hits() = c.song.pattern(pattern)!!.hits.map { h -> pads(id).indexOfFirst { it.id == h.sample } to h.tick }
        assertEquals(listOf(0 to 0), hits())
        // Heard a little late, struck a little early: the second beat.
        tap(id, 1, 24000 - 500)
        assertEquals(listOf(0 to 0, 1 to 960), hits())
        // The loop has yet to come to it: it would be heard twice. The kick is behind it.
        until("the kick to join") { ShadowEngine.preview!!.frames == listOf(0L) }
        ShadowEngine.previewPos = 30000
        until("the snare to join") { ShadowEngine.preview!!.frames.sorted() == listOf(0L, 24000L) }
        // At the very end it means the next round's start; the same again is no second hit.
        tap(id, 0, 191500)
        assertEquals(2, hits().size)
        c.tidyNotes = false
        tap(id, 3, 48000 + 1000 + 500)
        assertEquals(3 to 1940, hits().last())
        c.tidyNotes = true
        c.toggleRecord()
        assertNull(c.recordingPads)
        assertEquals("4 hits in Pattern 1", c.message)
        // It goes on without the click, and a second go is a step of its own.
        assertEquals(pattern, c.previewing)
        until("the click to go") { ShadowEngine.preview!!.clickFrames == 0.0 }
        c.padsOpen = id to pattern
        val first = c.song
        c.toggleRecord()
        until("the click") { ShadowEngine.preview!!.clickFrames > 0 }
        assertFalse(ShadowEngine.preview!!.clickAlong)
        tap(id, 2, 73000)
        tap(id, 2, 97000)
        assertEquals(5, hits().size)
        c.stopPreview()
        assertNull(c.recordingPads)
        c.undo()
        assertEquals(first.patterns, c.song.patterns)
        c.undo()
        assertEquals(before.patterns, c.song.patterns)
    }

    @Test fun aHeldPadIsWrittenDownAsLongAsItWasHeld() {
        val id = c.addBeatTrack()
        ShadowEngine.outputLatency = 1000
        c.changePad(id, pads(id)[8].copy(hold = true))
        c.setCountIn(0)
        c.padsOpen = id to null
        c.toggleRecord()
        val pattern = c.partToShow!!
        until("the loop") { ShadowEngine.preview != null }
        ShadowEngine.triggers.clear()
        tap(id, 8, 1000)
        ShadowEngine.previewPos = 1000 + 11000
        c.padUp(id, pads(id)[8].id, SystemClock.uptimeMillis())
        assertEquals(listOf(8 to 1f, 8 to -1f), ShadowEngine.triggers.toList())
        assertEquals(480, c.song.pattern(pattern)!!.hits.single().length)
        assertEquals(c.song.patterns, songFromJson(c.song.toJson()).patterns)
        until("the length") { ShadowEngine.preview!!.held == listOf(12000) }
        // One that isn't held has nothing to let go of.
        c.padUp(id, pads(id)[0].id)
        assertEquals(2, ShadowEngine.triggers.size)
    }

    @Test fun recordNeedsSounds() {
        val id = c.addBeatTrack(kit = null)
        c.padsOpen = id to null
        c.toggleRecord()
        assertNull(c.recordingPads)
        assertTrue(c.song.patterns.isEmpty())
        assertEquals("Choose a kit first", c.message)
    }
}
