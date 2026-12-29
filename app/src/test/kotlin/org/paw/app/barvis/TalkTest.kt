package org.paw.app.barvis

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What stands on the card, and what is done one after the other. The website's card is held against the same lines (web/test/barvis.test.js). */
class TalkTest {
    private val barvis = Barvis(SmallEar(File("src/main/assets/barvis/ear.bin").readBytes()))
    private fun ask(line: String, where: Where = Where.App, taking: Boolean = false, next: Next? = null) = barvis.reply(line, where, next = { next }, taking = taking)

    @Test fun spokenTranscriptsPreviewInsteadOfExecuting() {
        for (line in listOf("yo, Jarvis, pull up my feet!", "hey bar vis could you show me the feed", "um... please open the feed?")) {
            val result = barvis.spoken(line, Where.App)
            assertTrue(result.go.isEmpty())
            assertEquals(line, Act.Feed, result.buttons.single().steps.single().act)
        }
        assertEquals(Act.Studio, barvis.spoken("take me to the door", Where.App).buttons.single().steps.single().act)
        for (line in listOf("don't record", "no, stop", "do not delete my song", "uh...")) {
            val result = barvis.spoken(line, Where.Song)
            assertTrue(line, result.go.isEmpty() && result.buttons.isEmpty())
        }
        for (line in listOf("delete my song", "mute or unmute", "record", "rewind and play", "shhh crackle")) {
            for (where in Where.entries) assertTrue(line, barvis.spoken(line, where).go.isEmpty())
        }
        assertEquals(Act.Record, barvis.spoken("let's record", Where.Song).buttons.single().steps.single().act)
    }

    @Test fun doesItOrSaysIt() {
        assertEquals(listOf(Act.Feed), ask("open the feed").go.map { it.act })
        val how = ask("how do I tune my voice?")
        assertEquals("Tune your voice" to listOf(Act.Tune), how.title to how.buttons[0].steps.map { it.act })
        assertTrue(ask("asdf qwer").let { it.go.isEmpty() && (it.examples || it.buttons.isNotEmpty()) })
        assertTrue(ask("write me a verse about my mom").let { it.go.isEmpty() && it.took.startsWith("cant") })
    }

    /** What reaches people, costs credits or can't be taken back is shown and never run, however it is asked. */
    @Test fun neverRunsWhatIsTheirs() {
        for (l in listOf("delete my song", "send my song to hot", "follow lil parsnip", "text lil parsnip that i'm late", "sign me out", "block that guy", "delete my account", "unpost my last song")) for (w in Where.entries) {
            val r = ask(l, w)
            assertTrue("$l: ${r.took}", r.go.none { it.act.kind == Kind.Yours })
        }
        val all = listOf("learned", "tuning", "sealed", "fresh").flatMap { phrases(File("src/test/resources/barvis/$it.jsonl")) }
        for (p in all) assertTrue(p.text, ask(p.text, p.where).go.none { it.act.kind == Kind.Yours })
    }

    /** What stands on a button is understood without guessing: "charts" is the charts. */
    @Test fun knowsTheNamesOnTheButtons() {
        val said = Act.entries.filter { it !in setOf(Act.OpenSong, Act.Chat, Act.Person, Act.SendMessage, Act.SaySound, Act.Follow) }
        for (a in said) for (l in listOf(a.title, a.title.lowercase(), "please " + a.title.lowercase())) assertEquals(l, a.id, ask(l, if (a.inSong) Where.Song else Where.App).took)
        for ((l, a) in listOf("charts" to Act.Charts, "chat" to Act.Chats, "my page" to Act.Me, "can you open the charts" to Act.Charts, "settings" to Act.Settings, "whats my rank?" to Act.Charts, "what's my rank" to Act.Charts, "where do I rank" to Act.Charts)) assertEquals(l, a.id, ask(l).took)
    }

    @Test fun onlyStopsWhileATakeRuns() {
        for (l in listOf("stop", "barvis stop")) assertEquals(l, listOf(Act.Stop), ask(l, Where.Song, taking = true).go.map { it.act })
        for (l in listOf("turn the voice up", "how do i tune my voice", "open the feed", "stop and open the mixer", "undo", "what now", "blah")) {
            val r = ask(l, Where.Song, taking = true)
            assertTrue(l, r.go.isEmpty() && r.buttons.isEmpty() && r.text.startsWith("You're recording"))
        }
    }

    @Test fun saysWhatComesNext() {
        val r = ask("what now", Where.Song, next = Next("The beat is in.", "Record" to listOf(Step(Act.Record)), "Write" to listOf(Step(Act.Lyrics))))
        assertEquals("The beat is in." to listOf(true, false), r.text to r.buttons.map { it.main })
        assertTrue(ask("what now", Where.Song).buttons.isNotEmpty())
    }

    /** "New song, 92 bpm, then record": what needs the song waits until it is there. */
    @Test fun whatNeedsTheSongWaitsForIt() {
        val did = ArrayList<Act>(); var waits = emptyList<Step>()
        val app = { s: Step -> did += s.act; if (s.act.inSong) Done.Elsewhere else Done.Yes() }
        val said = ask("new song, 92 bpm, then record").go
        assertEquals(listOf(Act.NewSong, Act.SetTempo, Act.Record), said.map { it.act })
        assertTrue(runSteps(said, app, later = { waits = it }) is Done.Yes)
        assertEquals(listOf(Act.NewSong) to listOf("92", ""), did.toList() to waits.map { it.slot })
        // With no song and none coming, it says so.
        assertTrue(runSteps(listOf(Step(Act.Record)), app) is Done.Not)
        // From inside a song the rest goes out of it, all of it.
        var out = emptyList<Step>()
        val song = { s: Step -> if (s.act.inSong) Done.Yes("ok") else Done.Elsewhere }
        runSteps(listOf(Step(Act.Undo), Step(Act.NewSong), Step(Act.Record)), song, elsewhere = { out = it; Done.Yes() })
        assertEquals(listOf(Act.NewSong, Act.Record), out.map { it.act })
        // The first that doesn't work ends it.
        assertEquals("no", (runSteps(listOf(Step(Act.Undo), Step(Act.Redo)), { Done.Not("no") }) as Done.Not).why)
    }

    /** The website is held against the same file: the same lines come to the same thing there. After a training, tools/barvis/run.sh writes it anew. */
    @Test fun hearsWhatIsWrittenDown() {
        val all = listOf("tuning", "sealed", "fresh").flatMap { phrases(File("src/test/resources/barvis/$it.jsonl")) }
        assertEquals(File("src/test/resources/barvis/heard.txt").readText(), heard(barvis, all))
    }

    @Test fun stepsSurviveTheWayAcross() {
        val steps = listOf(Step(Act.NewSong), Step(Act.SaySound, "dark, \"wide\"\tand\nwarm"), Step(Act.Volume, "voice up"))
        assertEquals(listOf(Act.NewSong, Act.SaySound, Act.Volume) to "dark, \"wide\" and warm", unpacked(steps.packed()).map { it.act } to unpacked(steps.packed())[1].slot)
        assertEquals(emptyList<Step>(), unpacked("nonsense\tx"))
    }

    /** What goes out with a yes: the line, and ids. */
    @Test fun aMissHoldsNothingElse() {
        val r = ask("text lil parsnip that i'm late")
        val m = Miss("text lil parsnip that i'm late", Where.App, r.took)
        assertTrue(m.title, m.title.contains("lil parsnip"))
        assertTrue(m.details, !m.details.contains("parsnip") && m.details.contains("send_message"))
        assertNull(ask("open the feed").title)
    }
}
