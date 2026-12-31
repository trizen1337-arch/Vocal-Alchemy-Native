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

    private fun open(style: BeatStyle = BeatStyle.Trap, seed: Int = 48213, engine: Int = 1) {
        ShadowEngine.reset()
        ShadowEngine.mixdownError = ""
        ShadowEngine.fontPatches = STARTER_ORDER.withIndex().joinToString(",", "[", "]") { (i, n) -> "[0,$i,\"$n\"]" }
        val first = BeatRecipe(style, seed, engine = engine)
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

    /** Shared as a beat right from here: a file, what is known of it, and the song stays in the studio. */
    @Test fun make_a_beat_and_share_it_as_one() {
        ShadowEngine.reset(); ShadowEngine.mixdownError = ""
        ShadowEngine.fontPatches = STARTER_ORDER.withIndex().joinToString(",", "[", "]") { (i, n) -> "[0,$i,\"$n\"]" }
        room = BeatRoom(app, store, BeatRecipe(BeatStyle.Drill, 48213, engine = 1))
        var got: org.paw.app.BeatToShare? = null
        content { BeatPage(room, onOpen = { opened++ }, onClose = {}, onShare = { room.share { got = it } }) }
        made()
        snap("make-a-beat-share-portrait")
        compose.onNodeWithTag("beat-share").assertIsEnabled().performClick()
        val end = realMillis() + 20_000
        while (got == null) { assertTrue("never got its file: ${room.unmixed}", realMillis() < end); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); compose.waitForIdle(); Thread.sleep(5) }
        val b = got!!
        assertEquals(listOf("Drill 48213", room.made!!.song.tempoBpm.toInt(), "drill"), listOf(b.title, b.bpm, b.genre))
        assertTrue(b.key, b.key.length in 1..12)
        assertTrue(b.file.path, b.file.isFile && b.file.name == "Drill 48213.wav")
        val dir = b.file.parentFile!!.parentFile!!
        assertEquals("Drill 48213", store.load(dir)!!.name)
        // Nobody is asked what to do with an export, and the page is free again.
        assertEquals(null, room.controller.lastExport)
        assertTrue(!room.sharing && opened == 0)
        store.delete(dir, false)
        assertEquals(listOf("C# phrygian", "C#", "A# minor"), listOf("C# phrygian", "C# phrygian dominant", "A# harmonic minor").map { BeatRoom.shortKey(it) })
        // The maker of before writes no note the server could read; the one of now does, and it is about this beat.
        assertEquals(null, b.note)
        val now = org.paw.app.model.makeBeat(BeatRecipe(BeatStyle.Country, 2026, engine = 2), KitStore(app)::kit)
        assertEquals(now.recipe, org.paw.app.model.beatRecipeOf(org.json.JSONObject(BeatRoom.noteOf(now)!!).getString("recipe")))
        for (s in BeatStyle.entries) assertTrue(s.name, org.paw.app.social.GENRES.any { it.first == BeatRoom.genreOf(s) })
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

    /** The new maker, all that can be turned, and a lock that holds until somebody says otherwise. */
    @Test fun make_a_beat_shaped() {
        open(engine = 2); made()
        val first = room.made!!
        fun bass() = room.made!!.song.let { s -> s.track(2)!!.clips.map { it.start to s.pattern(it.pattern)!!.notes.map { n -> listOf(n.tick, n.pitch, n.length, n.velocity) } } }
        fun drums() = room.made!!.song.let { s -> s.track(1)!!.clips.map { it.start to s.pattern(it.pattern)!!.hits } }
        compose.onNodeWithTag("beat-shape").performScrollTo().performClick(); settle()
        snap("make-a-beat-shape-portrait")
        val low = bass()
        compose.onNodeWithTag("beat-lock-Bass").performScrollTo().performClick(); settle()
        assertEquals(setOf(BeatLayer.Bass), room.recipe.locks)
        assertTrue("a lock makes nothing new", !room.making && room.made!!.song === first.song)
        compose.onNodeWithTag("beat-new-Bass").assertIsNotEnabled()
        tap("beat-another")
        assertEquals(low, bass()); assertNotEquals(48213, room.recipe.seed)
        // What the bass stands on is asked about, and no is no.
        val recipe = room.recipe
        compose.onNodeWithTag("beat-key").performScrollTo(); val other = org.paw.app.model.NOTE_NAMES[(room.made!!.key.substringBefore(' ').let { org.paw.app.model.NOTE_NAMES.indexOf(it) } + 5) % 12]
        compose.runOnUiThread { room.shape(room.recipe.shape.copy(key = org.paw.app.model.NOTE_NAMES.indexOf(other))) }; settle()
        assertEquals(setOf(BeatLayer.Bass), room.asking!!.locked)
        snap("make-a-beat-asks-portrait")
        compose.onNodeWithTag("beat-asks-no").performClick(); settle()
        assertEquals(null, room.asking); assertEquals(recipe, room.recipe); assertEquals(low, bass())
        compose.runOnUiThread { room.shape(room.recipe.shape.copy(key = org.paw.app.model.NOTE_NAMES.indexOf(other))) }; settle()
        compose.onNodeWithTag("beat-asks-yes").performClick(); made()
        assertNotEquals(low, bass()); assertTrue(room.made!!.key, room.made!!.key.startsWith(other))
        // One part new, the others as they were.
        val was = drums(); val chords = room.made!!.chords
        tap("beat-new-Melody"); assertEquals(was, drums()); assertEquals(chords, room.made!!.chords)
        // Back, and forward again.
        val here = room.made!!.fingerprint()
        compose.onNodeWithTag("beat-back").performClick(); made(); assertNotEquals(here, room.made!!.fingerprint())
        compose.onNodeWithTag("beat-on").performClick(); made(); assertEquals(here, room.made!!.fingerprint()); assertTrue(!room.canGoOn)
        // The other maker, and a number of it is its beat.
        compose.runOnUiThread { room.engine(1) }; made()
        assertEquals(makeBeat(BeatRecipe(BeatStyle.Trap, room.recipe.seed), KitStore(app)::kit).fingerprint(), room.made!!.fingerprint())
    }

    @Config(qualifiers = "+land")
    @Test fun make_a_beat_landscape() { open(BeatStyle.Lofi, 7); made(); snap("make-a-beat-landscape") }
}
