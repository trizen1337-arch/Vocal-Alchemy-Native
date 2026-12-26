package org.paw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Say the sound": numbers to the letter, moods as something, and every word accounted for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SaySoundTest {
    private val ports = parseEffectCatalog(javaClass.getResource("/effects.json")!!.readText()).associate { it.id to it.ports }
    private fun say(text: String, bpm: Float = 120f) = readSound(text, bpm, { ports[it] })
    private fun SaidSound.of(fx: LibraryEffect) = effects.filter { it.pluginId == fx.id }
    private fun SaidSound.one(fx: LibraryEffect) = of(fx).also { assertEquals("$fx in $heard", 1, it.size) }.single()
    private fun SaidSound.kinds() = effects.map { LibraryEffect.of(it.pluginId) }

    /** The bells of the Picture EQ, as Hz to dB. */
    private fun Effect.bells() = listOf(3, 6, 9).map { values[it] to values[it + 1] }.filter { it.second != 0f }

    @Test fun hisOwnExample() {
        val s = say("cut 300 Hz by 3 dB, compressor 4:1, a little reverb")
        assertEquals(listOf(LibraryEffect.PictureEq, LibraryEffect.Compressor, LibraryEffect.Room), s.kinds())
        assertEquals(listOf(300f to -3f), s.one(LibraryEffect.PictureEq).bells())
        assertEquals(4f, s.one(LibraryEffect.Compressor).values[1], 0f)
        assertEquals(9f, s.one(LibraryEffect.Room).values[3], 0f)
        assertEquals(listOf("Cut 300 Hz by 3 dB", "Compressor: 4:1", "Reverb: a little"), s.heard)
        assertTrue(s.lost.isEmpty() && !s.basics)
        assertEquals("EQ, compressor and reverb", s.name)
    }

    @Test fun moodsAreChainsToo() {
        val s = say("dark and wide")
        assertEquals("Dark and wide", s.name)
        assertTrue(s.basics && s.lost.isEmpty())
        val eq = s.one(LibraryEffect.PictureEq).values
        assertTrue("the top goes down: $eq", eq[13] < -3f)
        assertTrue(s.one(LibraryEffect.Width).values[0] > 110f)
        // Who names a number or an effect gets that and nothing else.
        assertFalse(say("dark, compressor 4:1").basics)
        // Every mood there is does something, and turned up it does more of it or the same.
        for (m in listOf("dark", "bright", "warm", "airy", "crisp", "clean", "thick", "thin", "deep", "wide", "mono", "distant", "close", "dreamy", "cosmic", "gritty", "aggressive", "smooth", "punchy", "loud", "lofi", "radio", "telephone", "underwater", "demonic", "chipmunk", "haunted", "epic", "trippy", "icy", "sad", "trap", "drill", "boom bap", "r&b", "pop", "rock", "80s", "phonk", "deeper voice")) {
            val one = say(m)
            assertTrue(m, one.effects.isNotEmpty() && one.lost.isEmpty() && one.heard.size == 1)
            assertTrue(m, say("very $m").let { it.effects.isNotEmpty() && it.lost.isEmpty() })
        }
    }

    /** The number that is typed is the number on the knob. */
    @Test fun numbersToTheLetter() {
        val c = say("compressor 4:1 threshold -20 dB attack 10 ms release 100 ms makeup 3 dB")
        assertEquals(listOf(-20f, 4f, 10f, 100f, 3f), c.one(LibraryEffect.Compressor).values)
        assertTrue("a level was asked for", c.byLevel && !c.rack("x").matchTakes)
        for (same in listOf("compressor with a 4:1 ratio, 10 ms attack and 100 ms release", "comp 4 to 1 10ms 100ms", "Compressor: ratio 4, attack 10, release 100", "compression, four to one, attack of 10 ms, release of 0.1 s"))
            assertEquals(same, listOf(4f, 10f, 100f), say(same).one(LibraryEffect.Compressor).values.slice(1..3))
        assertEquals(listOf(80f), say("hpf 80hz").one(LibraryEffect.PictureEq).values.take(1))
        for (same in listOf("cut 300hz 3db, boost 10k 2 db", "-3 dB @ 300 Hz, +2 dB @ 10 kHz", "300 -3db, 10k +2db", "cut 300 by 3 dB and boost 10 khz by 2 db", "Dip 300 Hz by three dB; raise 10,000 Hz by 2 dB"))
            assertEquals(same, listOf(300f to -3f, 10_000f to 2f), say(same).one(LibraryEffect.PictureEq).bells())
        assertEquals(listOf(300f to -3f, 500f to -3f), say("cut 300 and 500 hz by 3 db").one(LibraryEffect.PictureEq).bells())
        assertEquals(listOf(250f, 1.5f), say("+1.5 dB at 250 Hz, Q 2").one(LibraryEffect.PictureEq).values.slice(3..4))
        assertEquals(2f, say("+1.5 dB at 250 Hz, Q 2").one(LibraryEffect.PictureEq).values[5], 0f)
        val p = say("plate reverb 2.5 seconds, 20% mix, predelay 30 ms").one(LibraryEffect.Plate).values
        assertEquals(listOf(2.5f, 30f, 20f), listOf(p[0], p[1], p[5]))
        val d = say("delay 300ms, feedback 40%, mix 15%, low cut 300, high cut 4k").one(LibraryEffect.Echo)
        assertEquals(listOf(300f, 40f, 15f, 300f, 4000f), d.values.take(5))
        assertEquals(null, d.note)
        assertEquals(-3f, say("pitch down 3 semitones").one(LibraryEffect.VoiceShifter).values[0], 0f)
        assertEquals(-12f, say("octave down").one(LibraryEffect.VoiceShifter).values[0], 0f)
        assertEquals(8f, say("bitcrusher 8 bits").one(LibraryEffect.Crusher).values[0], 0f)
    }

    @Test fun moreThanThreePlacesGetASecondEq() {
        val s = say("cut 200 by 2 dB, cut 400 by 3 dB, boost 2k by 1 dB, boost 5k by 2 dB, low cut 90")
        assertEquals(2, s.of(LibraryEffect.PictureEq).size)
        assertEquals(setOf(200f to -2f, 400f to -3f, 2000f to 1f, 5000f to 2f), s.of(LibraryEffect.PictureEq).flatMap { it.bells() }.toSet())
        // A mood beside them moves none of it.
        assertEquals(listOf(300f to -3f), say("cut 300 Hz by 3 dB, crisp").one(LibraryEffect.PictureEq).bells().filter { it.first == 300f })
    }

    @Test fun notesAreInTimeWithTheSong() {
        val s = say("1/8 delay ping pong", 100f).one(LibraryEffect.Echo)
        assertEquals(NoteLength.Eighth, s.note)
        assertEquals(300f, s.values[0], 0.01f)
        assertEquals(1f, s.values[6], 0f)
        assertEquals(NoteLength.DottedEighth, say("dotted eighth delay").one(LibraryEffect.Echo).note)
        assertEquals(NoteLength.QuarterTriplet, say("quarter triplet delay").one(LibraryEffect.Echo).note)
        assertEquals("the song's own tempo", 500f, say("1/4 echo", 120f).one(LibraryEffect.Echo).values[0], 0.01f)
    }

    @Test fun whatCantBeIsSaid() {
        val far = say("cut 300 hz by 30 db, 20:1 compression")
        assertEquals(listOf(300f to -15f), far.one(LibraryEffect.PictureEq).bells())
        assertTrue(far.heard.toString(), far.heard.count { "as far as it goes" in it } == 2)
        assertEquals(listOf("drake"), say("make my voice sound like Drake").lost)
        assertEquals(listOf("asdf qwer"), say("asdf qwer").lost)
        assertTrue(say("high pass at 100 hz, 24 db").lost == listOf("24 db"))
        assertTrue(say("autotune hard, dreamy").elsewhere.single().contains("Tune"))
        assertTrue(say("").effects.isEmpty() && say("hello there").effects.isEmpty())
    }

    @Test fun noMeansNo() {
        val s = say("dreamy but no reverb")
        assertTrue(s.of(LibraryEffect.Plate).isEmpty() && s.of(LibraryEffect.Room).isEmpty())
        assertTrue(say("dry, epic").effects.none { it.pluginId == LibraryEffect.Room.id || it.pluginId == LibraryEffect.Echo.id })
        assertEquals("only what is wanted", listOf(LibraryEffect.Compressor), say("dont add reverb, just compression").kinds())
        assertTrue("a complaint is no ban", say("no sibilance").of(LibraryEffect.DeEsser).size == 1)
        assertTrue(say("too muddy").one(LibraryEffect.PictureEq).bells().single().second < 0)
    }

    @Test fun spellingAndSlang() {
        assertEquals(listOf(LibraryEffect.Compressor, LibraryEffect.Room), say("compresser 3:1 and revreb").kinds())
        assertEquals(listOf(LibraryEffect.Compressor, LibraryEffect.Room), say("some compresion n reverbb".replace(" n ", " & ")).kinds())
        assertEquals("Dark and warm", say("darker and warmest").name)
        assertEquals(listOf(LibraryEffect.Fast), say("1176").kinds())
        assertEquals(listOf(LibraryEffect.Opto), say("la-2a").kinds())
    }

    /** "Then" is an order; without it things stand where they do on a voice. */
    @Test fun theOrderIsTheUsualOneOrTheirs() {
        assertEquals(listOf(LibraryEffect.PictureEq, LibraryEffect.Compressor, LibraryEffect.Room), say("reverb, compressor, cut 300 by 3 db").kinds())
        assertEquals(listOf(LibraryEffect.Room, LibraryEffect.Drive), say("reverb into distortion").kinds())
        assertEquals(listOf(LibraryEffect.Compressor, LibraryEffect.Compressor), say("compressor 2:1, then another compressor 6:1").kinds())
    }

    /** Louder is the fader's: a preset is as loud as the voice was. */
    @Test fun louderIsTheFaders() {
        assertEquals(3f, say("louder").faderDb, 0f)
        assertEquals(-2f, say("volume down 2 db, warm").faderDb, 0f)
        assertEquals(-2f, say("volume down 2 db, warm").rack("w").saidDb, 0f)
    }

    /** Whatever is typed: nothing breaks, every knob is where it can be, and no word goes missing in silence. */
    @Test fun anythingCanBeTyped() {
        val words = ("cut boost 300 hz 3 db 4:1 compressor reverb plate delay 1/8 dark wide no not too very little lots a the and with then , . -20 +3 ms 10 attack release % 50 low high shelf voice 808 q 2 dotted octave down up harmony third echo less more " +
            "bass mids highs 5k 2-4k between x — 😀 é ö / // :: 0 0:1 1:0 99999999 -0 .5 5. k").split(' ')
        val dice = java.util.Random(7)
        repeat(3000) {
            val text = List(1 + dice.nextInt(12)) { words[dice.nextInt(words.size)] }.joinToString(if (dice.nextBoolean()) " " else ", ")
            val s = say(text)
            for (e in s.effects) {
                val own = ports.getValue(e.pluginId)
                assertEquals(text, own.size, e.values.size)
                e.values.forEachIndexed { i, v -> assertTrue("$text: ${own[i].name} $v", v.isFinite() && v >= own[i].min - 1e-3f && v <= own[i].max + 1e-3f) }
                assertTrue(text, e.mix in 0f..1f)
            }
            assertTrue(text, s.name.isNotBlank() && s.name.length <= 40)
        }
    }

    @Test fun theWordsStayWithThePreset() {
        val r = say("dark and wide").rack(" dark and wide ")
        val back = racksFromJson(racksToJson(listOf(r))).single()
        assertEquals("dark and wide", back.said)
        assertEquals(r.base, back.base)
        assertEquals("nothing is scaled: what was typed is what plays", r.base, r.effects().dropLast(1))
    }
}
