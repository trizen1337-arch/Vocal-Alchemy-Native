package org.paw.app.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.ui.ClipEdge
import org.paw.app.ui.PlayheadGlide
import org.paw.app.ui.carried
import org.paw.app.ui.gripAt
import org.paw.app.ui.magnetFrame
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The arithmetic behind the touch editing and the edited copies. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClipEditsTest {
    private val sr = 48_000L

    @Test fun aRecipeMapsBothWays() {
        val r = Render("a.wav", srcFrom = 1_000, srcLength = 200_000, stretch = 1.5f, semitones = 2f)
        assertEquals(300_000L, r.frames)
        val (s, l) = r.fromSource(51_000, 100_000)
        assertEquals(75_000L to 150_000L, s to l)
        assertEquals(51_000L to 100_000L, r.toSource(s, l))
        val b = r.copy(reversed = true)
        val (bs, bl) = b.fromSource(51_000, 100_000)
        assertEquals(300_000L - 75_000 - 150_000 to 150_000L, bs to bl)
        assertEquals(51_000L to 100_000L, b.toSource(bs, bl))
    }

    @Test fun aRecipeNeverPointsOutsideItsFile() {
        for (stretch in listOf(0.5f, 0.77f, 1.33f, 2f)) for (reversed in listOf(false, true)) {
            val r = Render("a.wav", srcFrom = 777, srcLength = 99_991, stretch = stretch, reversed = reversed)
            for ((s, l) in listOf(777L to 99_991L, 777L to 480L, 100_287L to 481L)) {
                val (a, n) = r.fromSource(s, l)
                assertTrue("$a+$n of ${r.frames}", a >= 0 && n > 0 && a + n <= r.frames)
                val (s2, l2) = r.toSource(a, n)
                assertTrue(abs(s2 - s) <= 2 && abs(l2 - l) <= 2)
            }
        }
    }

    @Test fun recipesSurviveSaving() {
        val r = Render("audio/x.wav", 10, 20_000, -3f, 1.25f, natural = true, reversed = true, cleaned = true)
        val song = Song(name = "s", renders = mapOf("audio/edit-1.wav" to r))
        assertEquals(song.renders, songFromJson(song.toJson()).renders)
        assertEquals(emptyMap<String, Render>(), songFromJson(Song(name = "s").toJson()).renders)
    }

    @Test fun editedCopiesAreKnownByName() {
        assertTrue(isRenderedTake("audio/edit-20261223-181500-ab12cd34.wav"))
        assertTrue(isRenderedTake("audio/import_edit-20261223-181500-ab12cd34.wav"))
        assertTrue(!isRenderedTake("audio/import_my-edit-of-the-beat.wav"))
        assertTrue(!isRenderedTake("audio/take_20261223-181500-123abcd_t2.wav"))
    }

    @Test fun gripsReachOutwardAndLeaveTheMiddle() {
        assertEquals(ClipEdge.Left, gripAt(100f, 900f, 80f, 60f))
        assertEquals(ClipEdge.Left, gripAt(100f, 900f, 130f, 60f))
        assertNull(gripAt(100f, 900f, 200f, 60f))
        assertEquals(ClipEdge.Right, gripAt(100f, 900f, 950f, 60f))
        assertNull(gripAt(100f, 900f, 970f, 60f))
        // A clip 60 px wide still has a middle to be picked up by.
        assertNull(gripAt(100f, 160f, 130f, 60f))
    }

    @Test fun theMagnetPrefersAnEdgeAndLetsGoOutOfReach() {
        val clip = Clip(id = 1, take = "a", srcStart = 0, length = 47_000, start = 0)
        val song = Song(name = "s", tempoBpm = 60f, tracks = listOf(Track(id = 1, name = "t", clips = listOf(clip))))
        assertEquals(47_000L, magnetFrame(song, 1, 47_600, SnapGrid.Beat, 1_500))
        assertEquals(48_000L, magnetFrame(song, null, 47_600, SnapGrid.Beat, 1_500))
        assertEquals(40_000L, magnetFrame(song, 1, 40_000, SnapGrid.Beat, 1_500))
    }

    @Test fun aCarriedTakeKeepsItsFeel() {
        val song = Song(name = "s", tempoBpm = 60f)
        val take = Clip(id = 1, take = "a", srcStart = 0, length = 9_000, start = 1_234)
        assertEquals(1_234L + sr, carried(take, sr + 5_000, song, SnapGrid.Beat).start)
        assertEquals(1_234L + 5_000, carried(take, 5_000, song, SnapGrid.Off).start)
        assertEquals(0L, carried(take, -99_999, song, SnapGrid.Off).start)
    }

    @Test fun theLineGlidesBetweenLumpyReports() {
        val glide = PlayheadGlide(48_000)
        val frame = 1e9 / 60
        var t = 0.0
        var last = -1L
        val steps = mutableListOf<Long>()
        for (i in 0 until 240) {
            // The engine moves in bursts of 960 frames.
            val reported = (t * 48_000 / 1e9).toLong() / 960 * 960
            val at = glide.next(reported, if (i == 0) 0 else frame.toLong())
            if (i > 60) steps += at - last
            last = at
            t += frame
        }
        assertTrue("${steps.min()}..${steps.max()}", steps.min() > 700 && steps.max() < 900)
        // A seek or the loop going round is followed at once.
        assertEquals(1_000_000L, glide.next(1_000_000, frame.toLong()))
    }
}
