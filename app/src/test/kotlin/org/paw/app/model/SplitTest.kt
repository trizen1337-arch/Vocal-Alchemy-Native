package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.SongController
import org.paw.app.snap.ShadowEngine
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A clip that was cut is still one for the ear, until one of the halves is touched. What it sounds like is tools/split_sanity.cpp. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class SplitTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val duo = InputDevice.Usb("M-Track Duo")
    private lateinit var c: SongController
    private val top = Clip(id = 2, take = "audio/top.wav", srcStart = 500, length = 100_000, start = 9_000, fadeIn = 30_000, fadeOut = 40_000, gain = 1.5f)
    private val under = Clip(id = 1, take = "audio/low.wav", srcStart = 0, length = 144_000, start = 0)

    @Before fun setUp() {
        ShadowEngine.reset()
        ShadowEngine.takeFrames["top.wav"] = 200_000; ShadowEngine.takeFrames["low.wav"] = 200_000
        val song = Song(name = "Cut", tracks = listOf(Track(id = 1, name = "Lead", inputDevice = duo, inputMode = INPUT_CH1, clips = listOf(under, top)), Track(id = 2, name = "Other", inputDevice = duo, inputMode = INPUT_CH1)), nextTrackId = 3, nextClipId = 3)
        val store = ProjectStore(context); val dir = store.dirFor("Cut"); dir.deleteRecursively(); store.save(dir, song)
        c = SongController(context, store, dir, song); c.start()
    }
    @After fun tearDown() { c.stop() }
    private val clips get() = c.song.track(1)!!.clips
    private fun run(id: Int) = clips.runs()[clips.indexOfFirst { it.id == id }]
    private val whole = Run(9_000, 109_000, 30_000, 40_000)

    @Test fun aCutInsideAFadeCarriesTheFadeOn() {
        c.splitClip(1, 2, 9_000 + 12_000)
        assertEquals(listOf(30_000L to 0L, 0L to 40_000L), clips.drop(1).map { it.fadeIn to it.fadeOut })
        assertEquals(listOf(null, whole, whole), clips.runs())
        c.splitClip(1, 3, 9_000 + 80_000)
        assertEquals(listOf(null, whole, whole, whole), clips.runs())
        // It is so in a file, too: saved, opened, sent to somebody.
        val back = songFromJson(c.song.toJson())
        assertEquals(clips.map { it.copy(uid = "") }, back.track(1)!!.clips.map { it.copy(uid = "") })
        assertEquals(clips, clips.clampFades())
    }

    @Test fun touchingAHalfGivesBothTheirEdgesBack() {
        fun cut() { c.splitClip(1, 2, 21_000); assertEquals(whole, run(2)) }
        val right = 3
        for ((what, touch) in listOf<Pair<String, () -> Unit>>(
            "moved" to { c.nudgeClip(1, right, 5) }, "trimmed" to { c.trimClipLeft(1, right, 21_500) },
            "louder" to { c.setClipGain(1, right, 2f) }, "faded" to { c.setClipFades(1, right, 480, 0) }, "deleted" to { c.deleteClip(1, right) },
        )) {
            cut(); touch()
            assertNull(what, run(2))
            // What is left of the fade fits the half that has it.
            assertEquals(what, 12_000L, clips.first { it.id == 2 }.fadeIn)
            assertTrue(what, clips.all { it.fadeIn <= it.length && it.fadeOut <= it.length })
            c.undo(); assertEquals(what, whole, run(2))
            c.undo(); assertEquals(listOf(under.id, top.id), clips.map { it.id })
        }
    }

    @Test fun anotherTakeInBetweenIsARealSwitch() {
        val a = top.copy(length = 12_000, fadeIn = 0, fadeOut = 0); val b = a.copy(id = 3, srcStart = 12_500, start = 21_000)
        assertEquals(listOf(true, true), listOf(a, b).runs().map { it != null })
        val over = Clip(id = 4, take = "audio/low.wav", srcStart = 0, length = 4_000, start = 19_000)
        assertEquals(listOf(null, null, null), listOf(a, over, b).runs())
        // On top of both it changes nothing about them.
        assertEquals(listOf(true, true, false), listOf(a, b, over).runs().map { it != null })
        assertNull(listOf(a, b.copy(srcStart = 12_501)).runs()[0])
    }
}
