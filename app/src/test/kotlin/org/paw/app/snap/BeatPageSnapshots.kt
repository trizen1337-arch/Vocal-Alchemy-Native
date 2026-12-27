package org.paw.app.snap

import android.os.Looper
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.realMillis
import org.paw.app.BeatRoom
import org.paw.app.model.BeatLayer
import org.paw.app.model.BeatRecipe
import org.paw.app.model.BeatStyle
import org.paw.app.model.KitStore
import org.paw.app.model.MixRole
import org.paw.app.model.ProjectStore
import org.paw.app.model.STARTER_ORDER
import org.paw.app.model.barStartFrame
import org.paw.app.model.makeBeat
import org.paw.app.ui.BeatPage
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "Make a beat", from the first beat to the song it becomes. */
class BeatPageSnapshots : SnapshotBase() {
    private lateinit var room: BeatRoom
    private val store by lazy { ProjectStore(app) }
    private var opened = 0

    private fun open(style: BeatStyle = BeatStyle.Trap, seed: Int = 48213) {
        ShadowEngine.reset()
        ShadowEngine.mixdownError = ""
        ShadowEngine.fontPatches = STARTER_ORDER.withIndex().joinToString(",", "[", "]") { (i, n) -> "[0,$i,\"$n\"]" }
        val first = BeatRecipe(style, seed)
        makeBeat(first, KitStore(app)::kit).song.tracks.forEachIndexed { i, t -> ShadowEngine.trackLufs[t.name] = listOf(-12f, -14f, -24f, -20f, -26f, -30f, -27f, -38f)[i] }
        room = BeatRoom(app, store, first)
        content { BeatPage(room, onOpen = { opened++ }, onClose = {}) }
    }

    /** The clock stands still here unless it is pushed, and rendering waits a moment before it starts. */
    private fun made() {
        val end = realMillis() + 30_000
        while (room.making) {
            assertTrue("still making ${room.recipe.name}, playing ${room.controller.renderingNotes} into files", realMillis() < end)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            compose.waitForIdle()
            Thread.sleep(5)
        }
        settle()
    }

    private fun tap(tag: String) { compose.onNodeWithTag(tag).performScrollTo().performClick(); made() }

    @After fun close() = room.close()

    @Test fun make_a_beat_portrait() {
        open()
        made()
        assertEquals(null, room.error)
        assertEquals(null, room.unmixed)
        snap("make-a-beat-portrait")
        val first = room.made!!
        // Mixed: every part has its place, and what plays is the song that would open.
        val now = room.controller.song
        assertEquals(first.song.tracks.map { it.clips.size }, now.tracks.map { it.clips.size })
        assertNotEquals(first.song.tracks.map { it.gain }, now.tracks.map { it.gain })
        assertEquals(MixRole.Drums, now.tracks[0].part)
        // From the hook on, and a tap on the picture goes to another place.
        assertEquals(now.barStartFrame(first.hook.bar), ShadowEngine.playheadFrame)
        compose.onNodeWithTag("beat-picture").performTouchInput { click(centerLeft.copy(x = 2f)) }
        settle()
        assertEquals(0L, ShadowEngine.playheadFrame)

        tap("beat-melody")
        assertTrue(BeatLayer.Melody in room.recipe.fresh)
        assertEquals(first.song.patterns.filter { it.track == 1 }.map { it.hits }, room.made!!.song.patterns.filter { it.track == 1 }.map { it.hits })
        tap("beat-variation")
        assertEquals("Trap 48213 v2", room.recipe.name)
        snap("make-a-beat-variation-portrait")
        compose.onNodeWithTag("beat-back").performClick(); made()
        compose.onNodeWithTag("beat-back").performClick(); made()
        assertEquals(first.fingerprint(), room.made!!.fingerprint())
        assertTrue(!room.canGoBack)
        tap("beat-another")
        assertNotEquals(48213, room.recipe.seed)
        compose.onNodeWithText("Drill").performClick(); made()
        assertEquals(BeatStyle.Drill, room.recipe.style)
        compose.onNodeWithText("Short").performScrollTo().performClick(); made()
        assertEquals(28, room.made!!.sections.sumOf { it.bars })
        snap("make-a-beat-drill-portrait")

        compose.onNodeWithTag("beat-open").assertIsEnabled().performClick()
        assertEquals(1, opened)
        val a = room.keep()!!
        val b = room.keep()!!
        val song = store.load(a)!!
        assertEquals(room.recipe.name, song.name)
        assertEquals(room.recipe.name + ", 2", store.load(b)!!.name)
        assertEquals(room.controller.song.tracks.map { it.gain to it.effects }, song.tracks.map { it.gain to it.effects })
        assertTrue(song.uid.isNotEmpty() && song.tracks.all { it.uid.isNotEmpty() })
        store.delete(a, false); store.delete(b, false)
    }

    /** Tapped again and again before it is done: the last one counts. */
    @Test fun make_a_beat_in_a_hurry() {
        open()
        for (tag in listOf("beat-another", "beat-another", "beat-drums", "beat-another")) compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNodeWithTag("beat-open").assertIsNotEnabled()
        made()
        assertEquals(room.recipe, room.made!!.recipe)
        assertEquals(room.made!!.song.patterns.map { it.hits }, room.controller.song.patterns.map { it.hits })
    }

    @Config(qualifiers = "+land")
    @Test fun make_a_beat_landscape() { open(BeatStyle.Lofi, 7); made(); snap("make-a-beat-landscape") }
}
