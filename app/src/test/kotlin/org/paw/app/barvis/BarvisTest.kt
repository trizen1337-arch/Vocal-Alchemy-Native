package org.paw.app.barvis

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarvisTest {
    private val barvis = Barvis(SmallEar(File("src/main/assets/barvis/ear.bin").readBytes()))
    private val said = File("src/test/resources/barvis")

    private fun does(line: String, where: Where = Where.App, names: List<String> = emptyList()): List<Step> =
        (barvis.hear(line, where, names) as? Heard.Do)?.steps ?: throw AssertionError("“$line” came to ${barvis.hear(line, where, names)}")
    private fun does(line: String, act: Act, slot: String? = null, where: Where = Where.App) {
        val s = does(line, where)
        assertEquals(line, listOf(act), s.map { it.act })
        if (slot != null) assertEquals(line, slot, s[0].slot.lowercase())
    }

    @Test fun takesPeopleWhereTheySay() {
        does("let's go to the DAW and record", Act.NewSong)
        does("let's go to the DAW and record, drop some bars", Act.NewSong)
        does("lets drop some bars", Act.NewSong)
        does("make me a trap beat at 140", Act.MakeBeat)
        does("pull up somebody's page", Act.Person)
        does("what did judges say", Act.Feedback)
    }

    @Test fun aStationOfWhatTheySay() {
        does("open the radio", Act.Radio, "")
        does("open the station", Act.Radio, "")
        does("play a trap station", Act.Radio, "trap")
        does("play me a late night station", Act.Radio, "late night")
    }

    @Test fun findsNamesHoweverTheyAreWritten() {
        does("pull up B£NT$", Act.Person)
        assertEquals("bents", plainName(does("pull up B£NT$")[0].slot))
        assertEquals("bents", plainName(does("pull up B£NT$ page")[0].slot))
        assertEquals(Act.Person, does("lil parsnip", names = listOf("Lil Parsnip"))[0].act)
    }

    @Test fun readsNumbersAndTracks() {
        does("set it to 92 bpm", Act.SetTempo, "92", Where.Song)
        does("turn my voice up", Act.Volume, "voice up", Where.Song)
        does("dark with a little echo", Act.SaySound, null, Where.Song)
    }

    /** What was asked for with AutoChop, word for word, and that asking how is still answered instead of done. */
    @Test fun chopsLooksAndEvensOut() {
        does("Chop my vocals.", Act.Chop, "phrases vocals", Where.Song)
        does("Split this recording into phrases.", Act.Chop, "phrases", Where.Song)
        does("Find the silent parts.", Act.Chop, "silence", Where.Song)
        does("Slice this sample on the beat.", Act.Chop, "beat sample", Where.Song)
        does("Chop this drum loop.", Act.Chop, "hits drum", Where.Song)
        does("Analyze this recording.", Act.Analyze, "", Where.Song)
        does("Find inconsistent volume.", Act.EvenOut, "", Where.Song)
        does("Show me where the recording changes.", Act.Analyze, "", Where.Song)
        does("take out all the silence", Act.Chop, "silence out", Where.Song)
        assertTrue(barvis.hear("how do i chop a sample", Where.Song) is Heard.Explain)
        assertTrue(barvis.hear("split this song into stems", Where.Song) is Heard.No)
        // None of them changes the song by itself: they open a page with the buttons on it.
        for (a in listOf(Act.Chop, Act.Analyze, Act.EvenOut)) assertEquals(Kind.Go, a.kind)
    }

    /** From pieces to pads: how to cut, which track, and whether the sounds there are to go. It opens a page too. */
    @Test fun putsPiecesOnPads() {
        does("Put the chops on my pads.", Act.ToPads, "", Where.Song)
        does("chop my vocals onto the pads", Act.ToPads, "phrases vocals", Where.Song)
        does("put my vocal chops on the drum pads", Act.ToPads, "vocals", Where.Song)
        does("replace my pads with these chops", Act.ToPads, "swap", Where.Song)
        does("chop this drum loop and put it on pads", Act.ToPads, "hits drum", Where.Song)
        does("slice this loop on the beat and load it on the pads", Act.ToPads, "beat", Where.Song)
        does("open the pads", Act.Pads, null, Where.Song)
        does("chop my vocals", Act.Chop, null, Where.Song)
        assertEquals(Kind.Go, Act.ToPads.kind)
    }

    /** With a song open it is this song that is recorded, unless another one is asked for. */
    @Test fun recordsTheSongThatIsOpen() {
        does("let's record", Act.Record, null, Where.Song)
        does("start a new song", Act.NewSong, null, Where.Song)
    }

    /** What reaches people, costs credits or can't be taken back never comes as a part of something else. */
    @Test fun whatIsTheirsIsNeverRunInARow() {
        val all = listOf("learned", "tuning", "sealed").flatMap { phrases(File(said, "$it.jsonl")) }
        for (p in all) {
            val h = barvis.hear(p.text, p.where)
            if (h is Heard.Do && h.steps.size > 1) assertTrue(p.text, h.steps.none { it.act.kind == Kind.Yours })
        }
        assertEquals(Kind.Yours, does("delete my song")[0].act.kind)
    }

    @Test fun saysSoWhenItIsNotForHim() {
        assertTrue(barvis.hear("order me a pizza", Where.App) is Heard.Lost)
        assertTrue(barvis.hear("", Where.App) is Heard.Lost)
        assertTrue(barvis.hear("?!", Where.Song) is Heard.Lost)
        assertTrue(barvis.hear("write me a verse about my mom", Where.App) is Heard.No)
    }

    /** Anything at all may be typed. */
    @Test fun neverTrips() {
        val r = kotlin.random.Random(3)
        val bits = listOf("record", "'", "$", "£", "🔥", " ", ",", "and", "then", "99999999999999999999", "bpm", "\"", "(", "[", "\\", "ß", "İ", "voice up", "-", ".", "@", "#", "\n")
        repeat(3000) { barvis.hear((0..r.nextInt(9)).joinToString(if (r.nextBoolean()) " " else "") { bits.random(r) }, if (r.nextBoolean()) Where.App else Where.Song) }
    }

    /**
     * The marks on lines that nothing was learned from or set by. They fall
     * when a cue or a word changes and the ear isn't trained anew
     * (tools/barvis/run.sh train), or when a new cue takes over from others.
     */
    @Test fun hearsAsWellAsItDid() {
        val all = phrases(File(said, "sealed.jsonl"))
        val marks = all.map { mark(it, barvis.hear(it.text, it.where)) }
        val right = marks.count { it == Mark.Right } * 100 / all.size
        val wrong = marks.count { it == Mark.Wrong } * 100 / all.size
        assertTrue("$right of 100 right", right >= 83)
        assertTrue("$wrong of 100 wrong", wrong <= 6)
    }

    /** Every act and topic is one the ear knows, so a new one isn't forgotten there. */
    @Test fun theEarKnowsThemAll() {
        val head = File("src/main/assets/barvis/ear.bin").readBytes().let { b -> String(b, 0, b.indexOf('\n'.code.toByte()), Charsets.UTF_8) }
        val known = head.split('\t')[4].split(' ').toSet()
        assertEquals("train the ear: tools/barvis/run.sh train", emptyList<String>(), (Act.entries.map { it.id } + HowTo.entries.map { "how:" + it.id }).filter { it !in known })
    }
}
