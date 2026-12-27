package org.paw.app.model

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Duration
import org.junit.After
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

/** A take the app went down under, from the journal beside it to the song. What the engine makes of the file is tools/recovery_sanity.cpp. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class RecoveredTakesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = ProjectStore(context)
    private val dir = store.dirFor("Found")
    private val duo = InputDevice.Usb("M-Track Duo")
    private var c: SongController? = null
    private val take = "take_20261227-120000-abcdef_t1.wav"
    private val back = "take_20261227-120000-abcdefr_t1.wav"
    private val song = Song(
        name = "Found", tracks = listOf(
            Track(id = 1, name = "Lead", inputDevice = duo, inputMode = INPUT_CH1, clips = listOf(Clip(id = 1, take = "audio/kept_t1.wav", srcStart = 0, length = 48_000, start = 0))),
            Track(id = 2, name = "Ad-libs", inputDevice = duo, inputMode = INPUT_CH1),
        ),
        nextTrackId = 3, nextClipId = 2, takeOrigins = mapOf("audio/kept_t1.wav" to 0L),
    )

    private fun until(what: String, test: () -> Boolean) {
        for (i in 0 until 1000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); if (test()) return; Thread.sleep(5) }
        throw AssertionError("never: $what. ${c?.message}")
    }
    private fun audio(name: String) = File(store.audioDir(dir), name)
    private fun journal(start: Long, note: String = """{"delay":480,"gain":2}""") = audio("$take.rec").writeText("deivox take 1\nfile $take\ntrack 1\nstart $start\nnote $note\n")
    private fun open(): SongController = SongController(context, store, dir, store.load(dir)!!).also { it.start(); c = it }

    @Before fun setUp() {
        ShadowEngine.reset()
        dir.deleteRecursively(); store.save(dir, song)
        ShadowEngine.takeFrames["kept_t1.wav"] = 48_000; audio("kept_t1.wav").writeText("kept")
        audio(take).writeText("cut off in the middle")
    }
    @After fun tearDown() { c?.stop() }

    @Test fun itIsOfferedAndNothingChangesByItself() {
        journal(start = 96_480); ShadowEngine.recovered["$take.rec"] = longArrayOf(144_000, 96_480, -1, -1, 1, 0)
        val c = open()
        until("found") { c.foundTakes.isNotEmpty() }
        assertEquals("audio/$back", c.foundTakes.single().rel)
        assertEquals(song.tracks.map { t -> t.clips }, c.song.tracks.map { t -> t.clips.map { it.copy(uid = "") } })
        assertTrue(c.allTakes().any { it.rel == "audio/$back" })
        assertEquals(96_000L, c.originalStartOf("audio/$back"))
        assertFalse("nothing to undo", c.canUndo)
        // The one that was cut off lies with the deleted ones, as it was; the journal goes when the song is saved.
        assertEquals("cut off in the middle", store.trashed(dir).single().readText())
        until("saved") { !audio("$take.rec").exists() }

        c.placeFoundTakes()
        val clip = c.song.track(1)!!.clips.last()
        assertEquals(listOf("audio/$back", 96_000L, 144_000L, 2f), listOf(clip.take, clip.start, clip.length, clip.gain))
        assertEquals(2, c.song.tracks.size)
        c.undo()
        assertEquals(1, c.song.track(1)!!.clips.size)
        // Not again the next time.
        c.stop(); val again = open()
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(5) }
        assertTrue(again.foundTakes.isEmpty()); assertNull(again.message)
        assertTrue(audio(back).exists())
    }

    @Test fun whereSomethingLiesAlreadyItGetsATrackOfItsOwn() {
        journal(start = 24_480); ShadowEngine.recovered["$take.rec"] = longArrayOf(144_000, 24_480, -1, -1, 1, 0)
        val c = open()
        until("found") { c.foundTakes.isNotEmpty() }
        c.placeFoundTakes()
        assertEquals(listOf("Lead", "Lead found", "Ad-libs"), c.song.tracks.map { it.name })
        assertEquals(song.tracks[0].clips.map { it.take to it.start }, c.song.tracks[0].clips.map { it.take to it.start })
        assertEquals(24_000L, c.song.tracks[1].clips.single().start)
    }

    @Test fun roundsOfALoopComeBackAsRounds() {
        journal(start = 0, note = """{"delay":0,"gain":1}"""); ShadowEngine.recovered["$take.rec"] = longArrayOf(240_000, 96_000, 96_000, 192_000, 1, 0)
        val c = open()
        until("found") { c.foundTakes.isNotEmpty() }
        c.placeFoundTakes()
        assertEquals(3, c.song.track(1)!!.clips.size - 1)
    }

    @Test fun oneThatIsWholeIsOfferedAsItIs() {
        // Finished on the disk, and the app went before the song was saved.
        journal(start = 96_480); ShadowEngine.recovered["$take.rec"] = longArrayOf(144_000, 96_480, -1, -1, 1, 1)
        val c = open()
        until("found") { c.foundTakes.isNotEmpty() }
        assertEquals("audio/$take", c.foundTakes.single().rel)
        assertTrue(store.trashed(dir).isEmpty())
    }

    @Test fun withoutRoomNothingIsLost() {
        journal(start = 96_480); ShadowEngine.recovered["$take.rec"] = longArrayOf(-1, 96_480, -1, -1, 1, 0)
        val c = open()
        until("told") { c.message.orEmpty().contains("isn't lost") }
        assertTrue(audio("$take.rec").exists()); assertTrue(audio(take).exists())
        assertTrue(c.foundTakes.isEmpty())
    }

    @Test fun aTakeThatLandedNeedsNoJournalOnceTheSongIsSaved() {
        val c = open()
        c.openStreams(7, 8, duo, "usb:M-Track Duo")
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.selectedTrack = 2; c.toggleRecord()
        assertTrue(ShadowEngine.takeNote, ShadowEngine.takeNote.contains("\"delay\""))
        val mine = "take_20261227-130000-123456_t2.wav"
        audio(mine).writeText("x"); audio("$mine.rec").writeText("deivox take 1\n"); audio(take).delete()
        ShadowEngine.takeFrames[mine] = 96_000
        ShadowEngine.recordResult = longArrayOf(48_000, 0, 1, 1, 2, 96_000) to arrayOf(audio(mine).path)
        until("landed and saved") { c.song.track(2)!!.clips.size == 1 && !audio("$mine.rec").exists() }
    }
}
