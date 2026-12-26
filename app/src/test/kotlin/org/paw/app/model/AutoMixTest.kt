package org.paw.app.model

import kotlin.math.log10
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arithmetic of "Mix for me". On the real engine it is held to by RealSessionTest. */
class AutoMixTest {
    private val s = 144_000L  // three seconds

    private fun track(id: Int, name: String, from: Int = 0, to: Int = 20, backing: Boolean = false, gainDb: Float = 0f, pan: Float = 0f, effects: List<Effect> = listOf(Effect("builtin:paw_comp", listOf(-24f, 3f, 10f, 100f, 0f)))) =
        Track(id = id, name = name, backing = backing, gain = 10f.pow(gainDb / 20f), pan = pan, effects = if (backing) emptyList() else effects,
            clips = listOf(Clip(id, "audio/$id.wav", 0, (to - from) * s, from * s)))

    private fun tone(lufs: Float, from: Int = 0, to: Int = 20, words: Float = -14f) =
        TrackTone(lufs, SongTone.BANDS_HZ.map { hz -> lufs + if (hz in 900f..4100f) words else if (hz < 300f) -4f else -16f }, List(20) { if (it in from until to) lufs else -120f })

    private fun song(vararg t: Track) = Song(name = "s", tracks = t.toList())
    private fun db(g: Float) = 20 * log10(g)
    private fun MixPlan.fader(id: Int) = db(song.track(id)!!.gain)
    private fun MixPlan.move(id: Int, step: MixStep) = moves.find { it.track == id && it.step == step }

    /** Off the middle one side is down. */
    private fun lost(pan: Float) = 10 * log10((1 + (1 - kotlin.math.abs(pan)).pow(2)) / 2)

    private val beat = track(1, "Beat", backing = true, gainDb = -2.5f)
    private val lead = track(2, "Lead", from = 4, to = 16)
    private val two = song(beat, lead)
    private val tones = mapOf(1 to tone(-10f, words = -20f), 2 to tone(-24f, 4, 16))
    private fun plan(song: Song = two, t: Map<Int, TrackTone> = tones, place: VoicePlace = VoicePlace.Even, off: Set<Pair<Int, MixStep>> = emptySet(), roles: Map<Int, MixRole> = guessRoles(song), lower: Float = 0f) =
        mixPlan(song, MixChoice(roles, place, off), t, t, lowerDb = lower)

    @Test
    fun aVoiceUnderTheBeatComesOut() {
        for (place in VoicePlace.entries) {
            val p = plan(place = place)
            assertEquals(place.over, (-24f + p.fader(2)) - (-10f + p.fader(1)), 0.11f)
        }
        val p = plan()
        assertTrue(p.move(2, MixStep.Level)!!.why, "11 dB under" in p.move(2, MixStep.Level)!!.why || "12 dB under" in p.move(2, MixStep.Level)!!.why)
        assertTrue(p.move(1, MixStep.Level)!!.what.endsWith("down"))
        // As loud as it was: the beat gives what the voice takes.
        fun loud(a: Float, b: Float) = 10 * log10(10f.pow((-10 + a) / 10) + 10f.pow((-24 + b) / 10))
        assertEquals(loud(-2.5f, 0f), loud(p.fader(1), p.fader(2)), 1f)
    }

    @Test
    fun aSecondTimeThereIsNothingToDo() {
        val once = plan()
        assertTrue(once.changes)
        assertEquals(emptyList<MixMove>(), plan(once.song).moves)
        val masked = tones + (1 to tone(-10f, words = -10f))
        val room = plan(t = masked)
        assertTrue(room.move(1, MixStep.Room) != null)
        assertEquals(emptyList<MixMove>(), plan(room.song, masked).moves)
    }

    @Test
    fun onlyWhereItSingsCounts() {
        // The beat is quiet under the verse and loud after it.
        val t = tones + (1 to tone(-10f).copy(stretches = List(20) { if (it in 4 until 16) -18f else -6f }))
        val p = plan(t = t)
        assertEquals(1f, (-24f + p.fader(2)) - (-18f + p.fader(1)), 0.11f)
    }

    @Test
    fun whatIsTakenBackStaysAndTheRestGoesByIt() {
        val beatStays = plan(t = tones + (2 to tone(-20f, 4, 16)), off = setOf(1 to MixStep.Level))
        assertEquals(-2.5f, beatStays.fader(1), 1e-3f)
        assertEquals(1f, (-20f + beatStays.fader(2)) - (-10f - 2.5f), 0.11f)
        assertFalse(beatStays.move(1, MixStep.Level)!!.on)
        val leadStays = plan(off = setOf(2 to MixStep.Level))
        assertEquals(0f, leadStays.fader(2), 1e-3f)
        assertEquals(1f, -24f - (-10f + leadStays.fader(1)), 0.11f)
        val none = plan(off = setOf(1 to MixStep.Level, 2 to MixStep.Level))
        assertEquals(two.tracks.map { it.gain }, none.song.tracks.map { it.gain })
        assertFalse("${none.moves}", none.changes)
    }

    @Test
    fun theOthersStandBehindTheLeadAndAroundIt() {
        val all = song(beat, lead, track(3, "Dub 1"), track(4, "dub 2"), track(5, "Adlibs"), track(6, "Harmony"))
        val t = tones + mapOf(3 to tone(-20f), 4 to tone(-26f), 5 to tone(-22f), 6 to tone(-24f))
        val p = plan(all, t)
        val at = -24f + p.fader(2)
        for ((id, lufs, under) in listOf(Triple(3, -20f, 7f), Triple(4, -26f, 7f), Triple(5, -22f, 5f), Triple(6, -24f, 8f))) assertEquals("$id", at - under, lufs + p.fader(id) + lost(p.song.track(id)!!.pan), 0.11f)
        fun pan(id: Int) = p.song.track(id)!!.pan
        assertEquals(-pan(3), pan(4), 0f)
        assertTrue(pan(3) < -0.5f && pan(5) > 0.2f && pan(6) < -0.2f && pan(2) == 0f)
        assertEquals(emptyList<MixMove>(), plan(p.song, t).moves)
        // Somebody has placed them already.
        val placed = plan(song(beat, lead, track(3, "Dub 1", pan = 0.2f), track(4, "Dub 2")), t)
        assertEquals(listOf(0.2f, 0f), listOf(3, 4).map { placed.song.track(it)!!.pan })
        // A single double stays in the middle.
        assertEquals(null, plan(song(beat, lead, track(3, "Double")), t).move(3, MixStep.Pan))
    }

    @Test
    fun theBeatMakesRoomOnlyWhereItIsInTheWay() {
        assertEquals(null, plan().move(1, MixStep.Room))
        val p = plan(t = tones + (1 to tone(-10f, words = -10f)))
        val fx = p.song.track(1)!!.effects.single()
        assertEquals(MAKE_ROOM_ID, fx.pluginId)
        assertTrue("$fx", fx.values[0] in 2f..5f && fx.values[1] in 1000f..4000f)
        assertEquals(RACK_VOICE_DB - 12f, fx.values[2], 0.6f)
        // What was on it stays, and goes before it.
        val gate = Effect("builtin:paw_gate", listOf(-48f, 1f, 120f, 200f))
        val own = plan(song(beat.copy(effects = listOf(gate)), lead), tones + (1 to tone(-10f, words = -10f)))
        assertEquals(listOf(gate.pluginId, MAKE_ROOM_ID), own.song.track(1)!!.effects.map { it.pluginId })
        assertTrue(plan(t = tones + (1 to tone(-10f, words = -10f)), off = setOf(1 to MixStep.Room)).song.track(1)!!.effects.isEmpty())
    }

    @Test
    fun nothingGoesOverTheEndOfAFader() {
        val p = plan(t = tones + (2 to tone(-44f, 4, 16)))
        assertTrue("${p.fader(2)}", p.fader(2) <= MAX_FADER_DB + 0.01f)
        assertEquals(1f, (-44f + p.fader(2)) - (-10f + p.fader(1)), 0.11f)
        val a = plan(); val b = plan(lower = 3f)
        assertEquals(a.fader(1) - 3f, b.fader(1), 0.11f)
        assertEquals(a.fader(2) - 3f, b.fader(2), 0.11f)
    }

    @Test
    fun withoutABeatOnlyTheVoicesAreMeasuredAgainstEachOther() {
        val p = plan(song(lead, track(3, "Hook", from = 16, to = 20)), mapOf(2 to tone(-20f, 4, 16), 3 to tone(-28f, 16, 20)))
        assertEquals(-20f + p.fader(2), -28f + p.fader(3), 0.11f)
        assertEquals(null, p.move(2, MixStep.Room))
        // And without a lead nothing is.
        assertFalse(plan(roles = mapOf(1 to MixRole.Music, 2 to MixRole.Leave)).changes)
        // One that can't be heard is left alone.
        assertFalse(plan(t = mapOf(1 to tones.getValue(1))).changes)
    }

    @Test
    fun effectsForAVoiceThatHasNone() {
        val bare = track(2, "Lead", from = 4, to = 16, effects = emptyList())
        val s = song(beat, bare)
        val after = bare.withRack(VocalRack.CleanLead.rack().copy(trimDb = 0f))
        val on = mixPlan(s, MixChoice(guessRoles(s)), tones, tones + (2 to tone(-18f, 4, 16)), mapOf(2 to after), mapOf(2 to VocalRack.CleanLead))
        assertEquals(after.effects, on.song.track(2)!!.effects)
        assertEquals(1f, (-18f + on.fader(2)) - (-10f + on.fader(1)), 0.11f)
        val off = mixPlan(s, MixChoice(guessRoles(s), off = setOf(2 to MixStep.Effects)), tones, tones, emptyMap(), mapOf(2 to VocalRack.CleanLead))
        assertTrue(off.song.track(2)!!.effects.isEmpty())
        assertFalse(off.move(2, MixStep.Effects)!!.on)
        fun lit(top: Float) = TrackTone(-24f, SongTone.BANDS_HZ.map { if (it > 3000f) top else -30f }, emptyList())
        assertEquals(VocalRack.CleanLead, rackFor(MixRole.Lead, lit(-50f)))
        assertEquals(VocalRack.WarmLead, rackFor(MixRole.Lead, lit(-36f)))
        assertEquals(VocalRack.Doubles, rackFor(MixRole.Double, null))
    }

    @Test
    fun whoIsWho() {
        val drums = Track(id = 9, name = "Beat 1", kind = TRACK_BEAT, clips = listOf(Clip(9, "", 0, 20 * s, 0, pattern = 1)))
        val roles = guessRoles(song(
            beat, drums, track(2, "Track 2", 0, 16), track(3, "Track 3", 2, 14), track(4, "Track 4", 16, 20), track(5, "Ad-libs"),
            track(6, "Bass line"), track(7, "Track 7", 0, 3).copy(mute = true), track(8, "Track 8").withRack(VocalRack.Slapback.rack()),
        ))
        assertEquals(MixRole.Music, roles[1]); assertEquals(MixRole.Music, roles[9]); assertEquals(MixRole.Lead, roles[2])
        assertEquals("under a longer take", MixRole.Double, roles[3]); assertEquals("a part of its own", MixRole.Lead, roles[4])
        assertEquals(MixRole.AdLib, roles[5]); assertEquals(MixRole.Music, roles[6]); assertEquals(null, roles[7]); assertEquals(MixRole.AdLib, roles[8])
        val named = listOf("Electric Lead Guitar" to MixRole.Music, "Rap beat" to MixRole.Music, "Lead vocal loop" to MixRole.Lead, "Lead Vocal Double Tk 2" to MixRole.Double, "Backing Vox" to MixRole.Harmony)
        for ((name, role) in named) assertEquals(name, role, guessRoles(song(track(1, name)))[1])
        assertTrue(track(1, "What I said").isVoice && track(1, "Track 2").isVoice)
        assertFalse(track(1, "Bass line").isVoice || beat.isVoice || drums.isVoice)
    }
}
