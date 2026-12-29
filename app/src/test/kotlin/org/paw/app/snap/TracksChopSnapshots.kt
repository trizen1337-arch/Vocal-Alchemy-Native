package org.paw.app.snap

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.ChopDesk
import org.paw.app.SongController
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Step
import org.paw.app.model.ChopMode
import org.paw.app.model.ChopSettings
import org.paw.app.model.Clip
import org.paw.app.model.ProjectStore
import org.paw.app.model.Song
import org.paw.app.ui.ClipTool
import org.paw.app.ui.SongUi
import org.paw.app.ui.barvis

/** AutoChop from the menu and from Barvis to the song and back. The sounds are made by tools/autochop, none was recorded. */
class TracksChopSnapshots : SnapshotBase() {
    private val vox = 2 to 3
    private val drums = 3 to 4

    private fun map(name: String): FloatArray = File("src/test/resources/autochop/$name.map").readBytes().let { b ->
        val cut = b.indexOf('\n'.code.toByte())
        FloatArray(b.size - cut - 1) { (b[cut + 1 + it].toInt() and 255) * 146f / 255f - 140f }
    }

    private fun songOf(voice: String = "rap-clean"): SongController = controller().also { c ->
        ShadowEngine.soundMaps["take_20260805-142605_t2.wav"] = map(voice)
        ShadowEngine.soundMaps["take_20260805-143120_t3.wav"] = map("drum-loop")
        c.selectedTrack = vox.first
        c.selectedClip = vox
    }

    private fun Song.clip(at: Pair<Int, Int>): Clip = track(at.first)!!.clips.first { it.id == at.second }
    private fun SongController.clips(at: Pair<Int, Int> = vox) = song.track(at.first)!!.clips
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (true) { compose.waitForIdle(); if (compose.runOnIdle { ok() }) return; assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(20) } }
    private fun desk(ui: SongUi): ChopDesk { until("it found something") { ui.edit.chop?.let { it.progress == null } == true }; return ui.edit.chop!! }

    @Test fun chop_shows_applies_and_is_undone() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        val before = c.song
        compose.runOnIdle { ui.edit.openChop(vox.second) }
        val d = desk(ui)
        assertTrue(d.summary, d.view!!.cuts.size >= 5)
        snap("chop-phrases")
        assertEquals("Looking changes nothing", before, c.song)
        val pieces = d.view!!.segments.size
        compose.onNodeWithTag("chop-apply").assertIsEnabled().performClick(); settle()
        assertEquals(pieces, c.clips().size)
        // End to end, in the same place, from the same recording, with the fades at the outer edges.
        val was = before.clip(vox); val now = c.clips()
        assertEquals(was.start, now.first().start); assertEquals(was.end, now.last().end)
        now.zipWithNext { a, b -> assertEquals(a.end, b.start); assertEquals(a.srcStart + a.length, b.srcStart) }
        assertEquals(was.fadeIn to was.fadeOut, now.first().fadeIn to now.last().fadeOut)
        assertNull("the page is gone", ui.edit.toolFor(c.selectedClip?.second))
        snap("chop-applied")
        // Kept and read again as it is, and one step takes all of it back, and one brings it again.
        val chopped = c.song
        compose.runOnIdle { c.undo() }; assertEquals(before.tracks, c.song.tracks)
        compose.runOnIdle { c.redo() }; assertEquals(chopped.tracks, c.song.tracks)
        val store = ProjectStore(app); store.save(c.projectDir, c.song)
        assertEquals(chopped.tracks.map { it.clips }, store.load(c.projectDir)!!.tracks.map { it.clips })
        // The tools there were still work on a piece.
        val second = c.clips()[1]
        compose.runOnIdle { c.splitClip(vox.first, second.id, second.start + second.length / 2) }
        assertEquals(pieces + 1, c.clips().size)
        compose.runOnIdle { c.undo(); c.deleteClip(vox.first, second.id) }
        assertEquals(pieces - 1, c.clips().size)
        c.stop()
    }

    @Test fun cancel_and_hearing_leave_the_song_alone() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        val before = c.song; val sent = ShadowEngine.clipsOf[vox.first]
        compose.runOnIdle { ui.edit.openChop(vox.second, ChopSettings(ChopMode.Silence, takeOut = true)) }
        val d = desk(ui)
        assertTrue(d.silent > 0)
        snap("chop-silence")
        compose.onNodeWithTag("chop-hear").performClick(); settle()
        assertEquals(ChopDesk.ALL, d.hearing)
        val song = ShadowEngine.clipsOf[vox.first]
        compose.runOnIdle { c.playPause() }; settle()
        assertNull("the play button stops it", d.hearing); assertEquals(sent, ShadowEngine.clipsOf[vox.first])
        compose.onNodeWithTag("chop-hear").performClick(); settle(); assertEquals(song, ShadowEngine.clipsOf[vox.first])
        assertTrue("the engine plays it without the silent parts", ShadowEngine.clipsOf[vox.first]!!.size > 1)
        assertEquals(before, c.song)
        compose.runOnIdle { d.hear(1) }
        assertEquals("one piece by itself", 1, ShadowEngine.clipsOf[vox.first]!!.size)
        compose.onNodeWithText("Cancel").performClick(); settle()
        assertEquals(before, c.song)
        assertEquals("the engine has the song's own clips again", sent, ShadowEngine.clipsOf[vox.first])
        assertNull(ui.edit.chop)
        c.stop()
    }

    @Test fun silence_goes_and_nothing_moves() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        val was = c.song.clip(vox)
        compose.runOnIdle { ui.edit.openChop(vox.second, ChopSettings(ChopMode.Silence, takeOut = true)) }
        val d = desk(ui); val silent = d.silent
        val gone = d.view!!.let { v -> v.segments.indices.filter { d.edit(it).out }.map { v.from(it) to v.to(it) } }
        compose.runOnIdle { assertTrue(d.apply()) }; settle()
        assertEquals(silent, gone.size)
        for (p in c.clips()) {
            assertEquals("a piece still plays what stood there", was.srcStart - was.start, p.srcStart - p.start)
            assertTrue(gone.none { (a, b) -> p.start < b && a < p.end })
        }
        c.stop()
    }

    @Test fun drums_and_the_beat() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        compose.runOnIdle { c.selectedClip = drums; ui.edit.openChop(drums.second, ChopSettings(ChopMode.Hits)) }
        assertTrue(desk(ui).view!!.cuts.size > 25)
        snap("chop-hits")
        // The loop keeps 92, the song 112: it is cut on its own beat, and that can be changed.
        ShadowEngine.tempos["take_20260805-143120_t3.wav"] = floatArrayOf(92f, 0.9f)
        compose.runOnIdle { ui.edit.chop!!.set(ui.edit.chop!!.settings.copy(mode = ChopMode.Beat)) }
        val d = desk(ui)
        assertTrue("its own beat", d.ownBeat && d.onOwnBeat)
        assertEquals(48000 * 60.0 / 92, d.view!!.cuts.zipWithNext { a, b -> (b - a).toDouble() }.average(), 60.0)
        snap("chop-beat")
        compose.runOnIdle { d.useOwnBeat(false) }
        assertTrue(!desk(ui).onOwnBeat)
        assertEquals(48000 * 60.0 / 112, desk(ui).view!!.cuts.zipWithNext { a, b -> (b - a).toDouble() }.average(), 400.0)
        c.stop()
    }

    @Test fun evening_out_is_a_suggestion() {
        val c = songOf("rap-one-soft-line"); val ui = SongUi(); songWith(c, ui)
        val before = c.song
        compose.runOnIdle { ui.edit.openChop(vox.second, level = true) }
        val d = desk(ui)
        assertTrue(d.summary, d.view!!.hints.isNotEmpty())
        snap("chop-even-out")
        val h = d.view!!.hints.first(); val at = d.view!!.from(h.segment)
        // Switched off, there is nothing left to do.
        compose.runOnIdle { d.view!!.hints.forEach { d.take(it.segment, false) } }
        compose.onNodeWithTag("chop-apply").assertIsNotEnabled()
        compose.runOnIdle { d.take(h.segment, true); assertTrue(d.apply()) }; settle()
        val was = before.clip(vox)
        val changed = c.clips().filter { it.gain != was.gain }
        assertEquals("only that part", 1, changed.size)
        assertEquals(at, changed[0].start)
        assertEquals(h.gainDb.toDouble(), 20 * kotlin.math.log10(changed[0].gain / was.gain.toDouble()), 0.01)
        compose.runOnIdle { c.undo() }; assertEquals(before.tracks, c.song.tracks)
        c.stop()
    }

    @Test fun takes_under_it_are_cut_alike_and_picked_piece_by_piece() {
        val c = songOf(); val ui = SongUi()
        ShadowEngine.takeFrames["older.wav"] = 48000L * 14; ShadowEngine.soundMaps["older.wav"] = map("rap-noisy")
        val top = c.song.clip(vox)
        val older = top.copy(id = 90, uid = "", take = "audio/older.wav", fadeIn = 0, fadeOut = 0)
        File(c.projectDir, "audio/older.wav").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(44)) }
        c.updateTrack(vox.first) { it.copy(clips = listOf(older) + it.clips) }
        songWith(c, ui)
        val before = c.song
        compose.runOnIdle { ui.edit.openChop(vox.second) }
        desk(ui)
        compose.onNodeWithTag("chop-takes").performScrollTo().performClick()
        until("the picker is there") { ui.edit.picking != null }; settle()
        assertEquals(2, ui.edit.picking!!.takes.size)
        snap("chop-takes")
        val first = ui.edit.picking!!.pieces.first()
        compose.onNodeWithTag("comp-keep-90").performScrollTo().performClick(); settle()
        val on = c.clips().last()
        assertEquals("the older take plays the first piece", listOf("audio/older.wav", first.start, first.end), listOf(on.take, on.start, on.end))
        assertTrue("every take is still there", c.clips().containsAll(before.track(vox.first)!!.clips))
        assertNotNull("and the next piece waits", ui.edit.picking)
        compose.runOnIdle { ui.edit.picking = null; c.undo() }
        assertEquals(before.tracks, c.song.tracks)
        // Chopped together, both have their cuts in the same places.
        compose.runOnIdle { c.selectedClip = vox; ui.edit.openChop(vox.second, ChopSettings(under = true)) }
        val d = desk(ui)
        compose.runOnIdle { assertTrue(d.apply()) }; settle()
        val (a, b) = c.clips().partition { it.take == "audio/older.wav" }
        assertEquals(b.map { it.start to it.end }, a.map { it.start to it.end })
        c.stop()
    }

    /** A long recording is read bit by bit, can be left at any time, and never holds up a take. */
    @Test fun a_long_one_can_be_left() {
        val c = songOf(); val ui = SongUi()
        val name = "take_20260805-142605_t2.wav"; val one = map("rap-clean")
        ShadowEngine.takeFrames[name] = 48000L * 1800
        ShadowEngine.soundMaps[name] = FloatArray(1800 * 1000) { one[it % one.size] }
        ShadowEngine.soundMapMs = 150
        c.updateTrack(vox.first) { t -> t.copy(clips = t.clips.map { it.copy(length = 48000L * 1700) }) }
        songWith(c, ui)
        val before = c.song
        compose.runOnIdle { ui.edit.openChop(vox.second) }
        until("it has begun") { ShadowEngine.soundMapReads.get() > 2 }
        val d = ui.edit.chop!!
        assertTrue(d.progress!! < 1f && !d.ready)
        compose.onNodeWithText("Cancel").performClick(); settle()
        val read = ShadowEngine.soundMapReads.get(); Thread.sleep(500)
        assertTrue("it stopped", ShadowEngine.soundMapReads.get() <= read + 1)
        assertEquals(before, c.song)
        c.stop()
    }

    private fun beats(c: SongController, t: Int) = c.song.track(t)!!.samples

    /** Hits of a drum loop onto the pads of a new beat track: heard first, chosen, put there, played and undone. */
    @Test fun hits_go_on_pads() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        compose.runOnIdle { c.selectedClip = drums; ui.edit.openChop(drums.second, ChopSettings(ChopMode.Hits)) }
        val d = desk(ui); val before = c.song; val sent = ShadowEngine.clipsOf[drums.first]
        val v = d.view!!
        compose.onNodeWithTag("chop-pads").performScrollTo().performClick(); settle()
        compose.onNodeWithTag("pads-on-new").performScrollTo().performClick(); settle()
        snap("chop-pads-new")
        // One piece by itself, as its pad will play it; then the engine has the song's clips again.
        compose.onNodeWithTag("pad-pieces").performScrollToNode(hasTestTag("hear-1"))
        compose.onNodeWithTag("hear-1").performClick(); settle()
        assertTrue(c.tryingOut)
        ShadowEngine.clipsOf[drums.first]!!.let { assertEquals(1, it.size) }
        compose.onNodeWithTag("hear-1").performClick(); settle()
        assertTrue(!c.tryingOut); assertEquals(sent, ShadowEngine.clipsOf[drums.first])
        assertEquals("nothing is changed by listening", before, c.song)
        // There are more than fit. The rest can be chosen by itself; then all again, without the second.
        val pieces = d.padPieces(); val wanted = pieces.filterIndexed { i, _ -> i != 1 }.map { it.sound }
        assertEquals(v.segments.size, pieces.size); assertTrue("${pieces.size} pieces", wanted.size > 32)
        val choice = pieces.count { it.kind != org.paw.app.model.SegmentKind.Silent }
        compose.onNodeWithTag("pads-apply").assertTextContains("Put 32 on pads")
        compose.onNodeWithTag("pads-rest").performClick(); settle()
        compose.onNodeWithTag("pads-apply").assertTextContains("Put ${choice - 32} on pads")
        compose.onNodeWithTag("pad-pieces").performScrollToNode(hasTestTag("hear-0"))
        compose.onNodeWithText("All").performClick(); settle()
        compose.onNodeWithTag("piece-1").performClick(); settle()
        compose.onNodeWithTag("pads-apply").assertIsEnabled().performClick(); settle()
        val on = ui.beatsTrack!!
        assertEquals(before.tracks.size + 1, c.song.tracks.size)
        assertEquals(wanted.take(32).map { it.srcStart to it.length }, beats(c, on).map { it.srcStart to it.length })
        assertEquals("the recording's own clip is as it was", before.clip(drums), c.song.clip(drums))
        assertEquals(org.paw.app.ui.SongMode.Beats, ui.mode); assertEquals(org.paw.app.ui.BeatsTab.Pads, ui.beatsTab)
        snap("chop-pads-done")
        val store = ProjectStore(app); store.save(c.projectDir, c.song)
        assertEquals(beats(c, on), store.load(c.projectDir)!!.track(on)!!.samples)
        compose.runOnIdle { c.undo() }; assertEquals(before.tracks, c.song.tracks)
        c.stop()
    }

    /** Over pads that are there: only the marked ones, and only with the button. */
    @Test fun phrases_replace_pads_and_barvis_shows_the_way() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        val t = compose.runOnIdle { c.addBeatTrack() }; compose.runOnIdle { ui.beatsTrack = t }
        val before = c.song
        fun ask(slot: String): Done { val d = compose.runOnIdle { c.barvis(Step(Act.ToPads, slot), ui, {}) }; compose.waitForIdle(); return d }
        assertTrue(ask("phrases vocals swap") is Done.Yes)
        until("the pieces are there") { ui.edit.chop?.view != null && ui.edit.chop?.progress == null }; settle()
        val d = ui.edit.chop!!
        assertEquals(vox.second, d.clipId); assertEquals(ChopMode.Phrases, d.settings.mode)
        val sung = d.padPieces().filter { it.kind != org.paw.app.model.SegmentKind.Silent }.map { it.sound }
        snap("chop-pads-replace")
        val kit = beats(c, t)
        // The first pad is to stay.
        compose.onNodeWithTag("over-${kit[0].id}").performClick(); settle()
        assertEquals("he only showed it", before, c.song)
        compose.onNodeWithTag("pads-apply").assertIsEnabled().performClick(); settle()
        val now = beats(c, t)
        assertEquals(kit[0], now[0])
        val got = now.filter { it.take == sung[0].take }
        assertEquals(sung.map { it.srcStart }, got.map { it.srcStart }); assertEquals(sung.map { it.gain to it.fadeIn }, got.map { it.gain to it.fadeIn })
        assertEquals("the pads keep their places", kit.map { it.id }, now.take(kit.size).map { it.id })
        assertEquals("one more on a free pad", kit.size + 1, now.size)
        compose.runOnIdle { c.undo() }; assertEquals(before.tracks, c.song.tracks)
        // Cut up first: then those pieces are meant, on free pads, all of them, through Sample to kit.
        compose.runOnIdle { ui.mode = org.paw.app.ui.SongMode.Tracks; c.selectedClip = vox; ui.edit.openChop(vox.second) }
        val again = desk(ui); compose.runOnIdle { assertTrue(again.apply()); ui.edit.closeTool() }; settle()
        val cut = c.clips().size
        assertTrue(ask("vocals") is Done.Yes); settle()
        assertTrue(ui.panel is org.paw.app.ui.SongPanel.SampleToKit)
        snap("chop-pads-pieces")
        compose.onNodeWithTag("pads-apply").performClick(); settle()
        assertEquals(kit, beats(c, t).take(kit.size)); assertEquals(kit.size + minOf(cut, 16), beats(c, t).size)
        assertEquals("the timeline stays cut as it was", cut, c.clips().size)
        c.stop()
    }

    @Test fun barvis_opens_it_and_waits_for_the_tap() {
        val c = songOf(); val ui = SongUi(); songWith(c, ui)
        val before = c.song
        fun ask(a: Act, slot: String): Done { val d = compose.runOnIdle { c.barvis(Step(a, slot), ui, {}) }; compose.waitForIdle(); return d }
        c.selectedClip = null
        assertTrue(ask(Act.Chop, "phrases vocals") is Done.Yes)
        assertEquals(vox, c.selectedClip); assertEquals(ChopMode.Phrases, desk(ui).settings.mode)
        assertTrue(ask(Act.Chop, "silence out") is Done.Yes)
        assertTrue(desk(ui).settings.let { it.mode == ChopMode.Silence && it.takeOut })
        assertTrue(ask(Act.Chop, "hits drums") is Done.Yes)
        until("on the drums") { ui.edit.chop?.clipId == drums.second }; assertEquals(ChopMode.Hits, desk(ui).settings.mode)
        c.selectedClip = vox
        assertTrue(ask(Act.Analyze, "") is Done.Yes)
        until("back on the voice") { ui.edit.chop?.clipId == vox.second }; assertEquals(ChopMode.Auto, desk(ui).settings.mode)
        assertTrue(ask(Act.EvenOut, "") is Done.Yes)
        until("levels") { ui.edit.chop?.level == true }; assertEquals(ClipTool.Even, ui.edit.toolFor(vox.second))
        assertEquals("he only showed it", before, c.song)
        c.stop()
        val none = emptyController(app)
        assertTrue(compose.runOnIdle { none.barvis(Step(Act.Chop, ""), SongUi(), {}) } is Done.Not)
        none.stop()
        assertTrue(compose.onAllNodesWithTag("barvis").fetchSemanticsNodes().isEmpty())
    }
}
