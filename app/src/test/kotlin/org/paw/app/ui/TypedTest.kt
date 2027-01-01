package org.paw.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.PluginPort
import org.paw.app.model.Tune
import org.paw.app.model.Typed
import kotlin.math.roundToInt

/** A typed value: what is read from the words, and that the knob then shows it. */
class TypedTest {
    private fun port(unit: String, min: Float, max: Float, log: Boolean = false, whole: Boolean = false): Pair<PluginPort, Typed> {
        val p = PluginPort("", min, min, max, log, whole, false)
        return p to Typed(unit, min, max) { portToPos(p, it) }
    }

    /** Typed, put on the knob, and read off it again. */
    private fun Pair<PluginPort, Typed>.shows(text: String, now: String = ""): String? {
        val v = second.read(text, now) ?: return null
        return formatPortValue(first, posToPort(first, second.place(v)), second.unit)
    }

    @Test fun frequencies() {
        val hz = port("Hz", 20f, 20000f, log = true)
        for (t in listOf("20 Hz", "80 Hz", "440 Hz", "1.5 kHz", "3.2 kHz", "12 kHz", "20 kHz")) assertEquals(t, hz.shows(t))
        assertEquals("800 Hz", hz.shows("800", "440 Hz"))
        assertEquals("in the unit it stands in", "3.0 kHz", hz.shows("3", "2.0 kHz"))
        assertEquals("unless that can't be", "800 Hz", hz.shows("800", "2.0 kHz"))
        assertEquals("2.5 kHz", hz.shows("2,5k", "440 Hz"))
        assertEquals("2.5 kHz", hz.shows("2,500", "440 Hz"))
        assertEquals("20 Hz", hz.shows("3", "440 Hz"))
        assertEquals("20 kHz", hz.shows("99999"))
        val slow = port("Hz", 0.05f, 10f, log = true)
        assertEquals("0.25 Hz", slow.shows("0,25", "1.00 Hz"))
        assertEquals("0.25 Hz", slow.shows(".25hz"))
    }

    @Test fun times() {
        val ms = port("ms", 0.1f, 2000f, log = true)
        for (t in listOf("0.50 ms", "5.0 ms", "35 ms", "250 ms")) assertEquals(t, ms.shows(t))
        assertEquals("1500 ms", ms.shows("1.5 s"))
        assertEquals("250 ms", port("ms", 1f, 2000f).shows("0.25s"))
        val s = port("s", 0.1f, 10f)
        assertEquals("2.5 s", s.shows("2.5"))
        assertEquals("0.8 s", s.shows("800 ms"))
        // The fades of a pad say seconds from a thousand on.
        val fade = Typed("ms", 0f, 3000f) { timeToPos(it, 3000f) }
        fun shown(t: String, now: String) = formatMs(posToTime(fade.place(fade.read(t, now)!!), 3000f))
        for (t in listOf("0 ms", "1 ms", "120 ms", "999 ms", "1.25 s", "3.00 s")) assertEquals(t, shown(t, "0 ms"))
        assertEquals("2.00 s", shown("2", "1.25 s"))
        assertEquals("200 ms", shown("200", "1.25 s"))
        val speed = Typed("ms", Tune.FASTEST, Tune.SLOWEST) { Tune.posOf(it) }
        for (v in listOf(4, 18, 35, 120, 400)) assertEquals(v, Tune.speedAt(speed.place(speed.read("$v")!!)).roundToInt())
    }

    @Test fun levels() {
        val gain = port("dB", -12f, 12f)
        for (t in listOf("-6.0 dB", "0.0 dB", "4.5 dB")) assertEquals(t, gain.shows(t))
        assertEquals("the minus of another keyboard", "-3.0 dB", gain.shows("−3"))
        assertEquals("3.0 dB", gain.shows("+3db"))
        assertEquals("12.0 dB", gain.shows("40"))
        assertEquals("-12.0 dB", gain.shows("-40"))
        val threshold = port("dB", -60f, 0f)
        assertEquals("all of it is below zero", "-18.0 dB", threshold.shows("18"))
        assertEquals("-18.0 dB", threshold.shows("-18"))
        assertEquals("0.0 dB", threshold.shows("+18"))
        val volume = Typed("dB", -60f, 12f) { (it + 60f) / 72f }
        fun shown(t: String) = formatDb(posToGain(volume.place(volume.read(t)!!)))
        for (t in listOf("-inf", "-6.0 dB", "+3.5 dB", "+12.0 dB")) assertEquals(t, shown(t))
        assertEquals("-inf", shown("−∞"))
    }

    @Test fun shares_ratios_and_plain_numbers() {
        assertEquals("35%", port("%", 0f, 100f).shows("35"))
        assertEquals("35%", port("%", 0f, 100f).shows("35 %"))
        assertEquals("4.0:1", port(":1", 1f, 20f).shows("4:1"))
        assertEquals("4.0:1", port(":1", 1f, 20f).shows("4"))
        assertEquals("90°", port("deg", 0f, 180f).shows("90°"))
        assertEquals("1.4", port("Q", 0.1f, 10f, log = true).shows("1.4"))
        assertEquals("7.5", port("", 0f, 10f).shows("7.5"))
        assertEquals("-5 semitones", port("semitones", -12f, 12f, whole = true).shows("-5"))
        assertEquals("25 cents", port("cents", 0f, 50f, whole = true).shows("25 cents"))
        assertEquals(93f, Typed("BPM", 30f, 300f) { it }.read("93 bpm"))
    }

    @Test fun left_and_right() {
        fun shown(t: String, now: String = "C") = TypedPan.read(t, now)?.let { formatPan(TypedPan.place(it) * 2f - 1f) }
        for (t in listOf("L20", "R35", "C", "L100", "R100")) assertEquals(t, shown(t))
        assertEquals("R30", shown("30"))
        assertEquals("a bare number stays on its side", "L30", shown("30", "L20"))
        assertEquals("R30", shown("+30", "L20"))
        assertEquals("L30", shown("-30", "R20"))
        assertEquals("L30", shown("30 left"))
        assertEquals("R100", shown("r400"))
        assertEquals("C", shown("0", "L20"))
        assertEquals("R30", TypedPan.flipped("30", "L20"))
        assertEquals("L45", TypedPan.flipped("R45", "L20"))
    }

    @Test fun what_is_no_number_is_nothing() {
        val hz = Typed("Hz", 20f, 20000f) { it }
        for (t in listOf("", " ", "-", "loud", "20 dB", "1.2.3", "5 apples", "k")) assertNull(t, hz.read(t, "440 Hz"))
        for (t in listOf("", "L", "up", "L20 Hz")) assertNull(t, TypedPan.read(t, "C"))
        assertEquals(20000f, hz.read("9".repeat(60)))
    }

    @Test fun the_field_starts_with_the_number() {
        val db = Typed("dB", -12f, 12f) { it }
        assertEquals("2.5", db.number("+2.5 dB")); assertEquals("-6.0", db.number("-6.0 dB")); assertEquals("", db.number("-inf"))
        assertEquals("dB", db.unitShown("-inf"))
        assertEquals("kHz", Typed("Hz", 20f, 20000f) { it }.unitShown("2.0 kHz"))
        assertEquals("BPM", Typed("BPM", 30f, 300f) { it }.unitShown("120"))
        assertEquals("-4", db.flipped("4", "")); assertEquals("4", db.flipped("-4", ""))
        assertEquals("From 20 Hz to 20 kHz", Typed("Hz", 20f, 20000f) { it }.ends)
        assertEquals("From L100 to R100, C in the middle", TypedPan.ends)
        assertTrue(db.signed)
    }
}
