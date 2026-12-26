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

    private fun rolesOf(song: Song) = castOf(song).roles
    /** Between the weighting of a voice and that of the beat: what is measured in dB(A) and set in LU. */
    private fun apart(voice: TrackTone, beat: TrackTone) = aOverK(voice.bandDb) - aOverK(beat.bandDb)
    private val rap = MixStyle.Rap.over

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
    private fun plan(song: Song = two, t: Map<Int, TrackTone> = tones, place: VoicePlace = VoicePlace.Even, off: Set<Pair<Int, MixStep>> = emptySet(), roles: Map<Int, MixRole> = rolesOf(song), lower: Float = 0f, style: MixStyle = MixStyle.Rap, words: String = "") =
        mixPlan(song, MixChoice(roles, place, style, words, off), t, t, lowerDb = lower)

    /** The lead of [two] over its beat in dB(A). */
    private fun MixPlan.over(t: Map<Int, TrackTone> = tones, lead: Float = -24f, beat: Float = -10f) =
        (lead + fader(2)) - (beat + fader(1)) + apart(t.getValue(2), t.getValue(1))

    @Test
    fun aVoiceUnderTheBeatComesOut() {
        for (place in VoicePlace.entries) {
            val p = plan(place = place)
            assertEquals(rap + place.over, p.over(), 0.11f)
        }
        val p = plan()
        assertTrue(p.move(2, MixStep.Level)!!.why, "dB under the beat" in p.move(2, MixStep.Level)!!.why)
        assertTrue(p.move(1, MixStep.Level)!!.what.endsWith("down"))
        // As loud as it was: the beat gives what the voice takes.
        fun loud(a: Float, b: Float) = 10 * log10(10f.pow((-10 + a) / 10) + 10f.pow((-24 + b) / 10))
        assertEquals(loud(-2.5f, 0f), loud(p.fader(1), p.fader(2)), 1.3f)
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
        assertEquals(rap, p.over(t, beat = -18f), 0.11f)
    }

    @Test
    fun whatIsTakenBackStaysAndTheRestGoesByIt() {
        val beatStays = plan(t = tones + (2 to tone(-20f, 4, 16)), off = setOf(1 to MixStep.Level))
        assertEquals(-2.5f, beatStays.fader(1), 1e-3f)
        assertEquals(rap, beatStays.over(lead = -20f), 0.11f)
        assertFalse(beatStays.move(1, MixStep.Level)!!.on)
        val leadStays = plan(off = setOf(2 to MixStep.Level))
        assertEquals(0f, leadStays.fader(2), 1e-3f)
        assertEquals(rap, leadStays.over(), 0.11f)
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
        assertEquals(rap, p.over(lead = -44f), 0.11f)
        val a = plan(); val b = plan(lower = 3f)
        assertEquals(a.fader(1) - 3f, b.fader(1), 0.11f)
        assertEquals(a.fader(2) - 3f, b.fader(2), 0.11f)
    }

    /** What was measured to go over has to come down by just that, whatever the balance would like. */
    @Test
    fun turnedDownItIsTheSameMix() {
        val parts = song(track(1, "Drums", gainDb = -2f, effects = emptyList()), track(2, "808", gainDb = -3f, effects = emptyList()), track(3, "Keys", gainDb = -3f, effects = emptyList()), track(4, "Bells", gainDb = -3f, effects = emptyList()))
        for (off in listOf(0f, 1f, 4f)) {
            val t = mapOf(1 to tone(-14f - off), 2 to tone(-17f), 3 to tone(-20f - off), 4 to tone(-21f))
            val a = plan(parts, t, style = MixStyle.Trap); val b = plan(parts, t, style = MixStyle.Trap, lower = 3f)
            for (id in 1..4) if (a.song.track(id)!!.gain != parts.track(id)!!.gain) assertEquals("track $id, $off", a.fader(id) - 3f, b.fader(id), 0.11f)
        }
    }

    @Test
    fun withoutABeatOnlyTheVoicesAreMeasuredAgainstEachOther() {
        val p = plan(song(lead, track(3, "Hook", from = 16, to = 20)), mapOf(2 to tone(-20f, 4, 16), 3 to tone(-28f, 16, 20)))
        assertEquals(-20f + p.fader(2), -28f + p.fader(3), 0.11f)
        assertEquals(null, p.move(2, MixStep.Room))
        // And without a lead nothing is.
        assertFalse(plan(roles = mapOf(1 to MixRole.Beat, 2 to MixRole.Leave)).changes)
        // One that can't be heard is left alone.
        assertFalse(plan(t = mapOf(1 to tones.getValue(1))).changes)
    }

    @Test
    fun effectsForAVoiceThatHasNone() {
        val bare = track(2, "Lead", from = 4, to = 16, effects = emptyList())
        val s = song(beat, bare)
        val after = bare.withRack(VocalRack.CleanLead.rack().copy(trimDb = 0f))
        val on = mixPlan(s, MixChoice(rolesOf(s)), tones, tones + (2 to tone(-18f, 4, 16)), mapOf(2 to after), mapOf(2 to VocalRack.CleanLead))
        assertEquals(after.effects, on.song.track(2)!!.effects)
        assertEquals(rap, on.over(lead = -18f), 0.11f)
        val off = mixPlan(s, MixChoice(rolesOf(s), off = setOf(2 to MixStep.Effects)), tones, tones, emptyMap(), mapOf(2 to VocalRack.CleanLead))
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
        val roles = rolesOf(song(
            beat, drums, track(2, "Track 2", 0, 16), track(3, "Track 3", 2, 14), track(4, "Track 4", 16, 20), track(5, "Ad-libs"),
            track(6, "Bass line"), track(7, "Track 7", 0, 3).copy(mute = true), track(8, "Track 8").withRack(VocalRack.Slapback.rack()),
        ))
        assertEquals(MixRole.Beat, roles[1]); assertEquals("pads", MixRole.Drums, roles[9]); assertEquals(MixRole.Lead, roles[2])
        assertEquals("under a longer take", MixRole.Double, roles[3]); assertEquals("a part of its own", MixRole.Lead, roles[4])
        assertEquals(MixRole.AdLib, roles[5]); assertEquals(MixRole.Bass, roles[6]); assertEquals(null, roles[7]); assertEquals(MixRole.AdLib, roles[8])
        val named = listOf("Electric Lead Guitar" to MixRole.Melody, "Rap beat" to MixRole.Beat, "Lead vocal loop" to MixRole.Lead, "Lead Vocal Double Tk 2" to MixRole.Double, "Backing Vox" to MixRole.Harmony,
            // As they are really called, and as Mix for me once took them for singers.
            "02_HiHat1" to MixRole.Hats, "04_Claps" to MixRole.Snare, "07_Shakers" to MixRole.Hats, "leadguitar" to MixRole.Melody, "horns" to MixRole.Melody, "05_SFX1" to MixRole.Sounds, "10_Synth2_PitchModulated" to MixRole.Melody,
            "SubBass" to MixRole.Bass, "808" to MixRole.Bass, "KICK (1)" to MixRole.Kick, "Backing track" to MixRole.Beat, "Vocal chops" to MixRole.Melody, "11_Vox_Dry" to MixRole.Lead, "AdLibs 2" to MixRole.AdLib)
        for ((name, role) in named) assertEquals(name, role, rolesOf(song(track(1, name)))[1])
        assertTrue(track(1, "What I said").isVoice && track(1, "Track 2").isVoice)
        assertFalse(track(1, "Bass line").isVoice || beat.isVoice || drums.isVoice)
    }

    /** Bands of four kinds of sound, as real ones came out: share of the lows, low mids, body, bite and air, in dB. */
    private fun real(lufs: Float, low: Float, warm: Float, body: Float, bite: Float, air: Float, side: Float = -60f, from: Int = 0, to: Int = 20) =
        TrackTone(lufs, listOf(low - 6, low - 6, low - 6, low - 6, warm - 3, warm - 3, body - 5, body - 5, body - 5, bite - 5, bite - 5, bite - 5, air - 5, air - 5, air - 5).map { it + lufs }, List(20) { if (it in from until to) lufs else -120f }, sideDb = side)
    private val kick = real(-12f, 0f, -10f, -18f, -16f, -16f)
    private val hats = real(-16f, -50f, -40f, -19f, -4f, -3f)
    private val sub = real(-20f, 0f, -21f, -30f, -45f, -50f)
    private val keys = real(-14f, -22f, -15f, 0f, -18f, -40f)
    private val mouth = real(-22f, -33f, -11f, -1f, -13f, -24f)

    private fun file(id: Int, called: String, name: String = "Track $id") = track(id, name, effects = emptyList()).let { t -> t.copy(clips = t.clips.map { it.copy(take = "audio/import_$called.wav") }) }

    @Test
    fun aStemIsKnownByItsFileOrByItsSound() {
        val files = song(file(1, "Kick_01"), file(2, "HiHat"), file(3, "Vox_Main"))
        assertEquals(mapOf(1 to MixRole.Kick, 2 to MixRole.Hats, 3 to MixRole.Lead), rolesOf(files))
        assertTrue(files.track(3)!!.isVoice && !files.track(2)!!.isVoice)
        val blind = song(file(1, "Audio_1"), file(2, "Audio_2"), file(3, "Audio_3"), file(4, "Audio_4"), file(5, "Audio_5"))
        val cast = castOf(blind)
        assertEquals(setOf(1, 2, 3, 4, 5), cast.unsure)
        val t = mapOf(1 to kick, 2 to hats, 3 to sub, 4 to keys, 5 to mouth)
        assertEquals(mapOf(1 to MixRole.Kick, 2 to MixRole.Hats, 3 to MixRole.Bass, 4 to MixRole.Melody, 5 to MixRole.Lead), hearRoles(blind, cast, t))
        // With a singer in the song already, a stranger has to sound like them.
        val lead = song(track(9, "Lead"), file(5, "Audio_5"), file(4, "Audio_4"))
        assertEquals(MixRole.Double, hearRoles(lead, castOf(lead), t + (9 to mouth))[5])
        assertEquals(MixRole.Melody, hearRoles(lead, castOf(lead), t + (9 to mouth))[4])
        // And one that was sung here isn't the double of a stranger.
        val here = song(file(4, "Audio_4"), track(9, "Track 9", from = 2, to = 18, effects = emptyList()))
        assertEquals(mapOf(4 to MixRole.Melody, 9 to MixRole.Lead), hearRoles(here, castOf(here), t + (9 to mouth)))
        // What was found out is kept with the track, and the next time nobody has to listen.
        val kept = mixPlan(blind, MixChoice(hearRoles(blind, cast, t)), t, t).song
        assertEquals(MixRole.Hats, kept.track(2)!!.part)
        assertTrue(castOf(kept).unsure.isEmpty())
        assertFalse(kept.track(2)!!.isVoice)
    }

    @Test
    fun thePartsOfABeatComeToTheirPlace() {
        val parts = song(track(1, "Kick"), track(2, "Hats", gainDb = 4f), track(3, "808", gainDb = -9f), track(4, "Keys"))
        val t = mapOf(1 to kick, 2 to hats, 3 to sub, 4 to keys)
        val p = plan(parts, t)
        fun MixPlan.at(id: Int) = t.getValue(id).lufs + fader(id)
        assertTrue("hats behind the kick: ${p.at(2)} ${p.at(1)}", p.at(2) < p.at(1) - 6f)
        assertTrue("the 808 beside it: ${p.at(3)} ${p.at(1)}", p.at(3) > p.at(1) - 5f)
        assertTrue(p.move(2, MixStep.Level)!!.why, "over its usual place in rap" in p.move(2, MixStep.Level)!!.why)
        assertEquals(emptyList<MixMove>(), plan(p.song, t).moves)
        // However the faders stood, it ends in the same place, give or take taste.
        val ends = listOf(-12f, -4f, 0f, 6f).map { g -> plan(song(track(1, "Kick"), track(2, "Hats", gainDb = g), track(3, "808"), track(4, "Keys")), t).let { it.at(2) - it.at(1) } }
        assertTrue("$ends", ends.max() - ends.min() < 7f)
        // Within taste nothing is touched.
        plan(song(track(1, "Kick"), track(2, "Hats", gainDb = -5f), track(3, "808", gainDb = 8f), track(4, "Keys", gainDb = 1f)), t).let { assertEquals("${it.moves}", emptyList<MixMove>(), it.moves.filter { m -> m.step == MixStep.Level }) }
        // Two hats share the place of one.
        val both = plan(song(track(1, "Kick"), track(2, "Hats", gainDb = 4f), track(3, "808"), track(4, "Keys"), track(5, "Shaker", gainDb = 4f)), t + (5 to hats))
        assertEquals(-3f, both.at(2) - lost(both.song.track(2)!!.pan) * 0 - plan(song(track(1, "Kick"), track(2, "Hats", gainDb = 4f), track(3, "808"), track(4, "Keys")), t).at(2), 1f)
        // A layer that is quiet on purpose is no mistake.
        assertEquals(null, plan(song(track(1, "Kick"), track(3, "808"), track(4, "Keys"), track(5, "Vinyl noise", gainDb = -20f)), t + (5 to hats)).move(5, MixStep.Level))
    }

    @Test
    fun stylesAndWordsHaveTheirSay() {
        val t = mapOf(1 to kick, 2 to hats, 3 to sub, 4 to keys, 5 to mouth)
        val s = song(track(1, "Kick"), track(2, "Hats"), track(3, "808"), track(4, "Keys"), track(5, "Lead"))
        fun MixPlan.gap(a: Int, b: Int) = fader(a) - fader(b)
        assertTrue(plan(s, t, style = MixStyle.Rap).gap(5, 4) > plan(s, t, style = MixStyle.Rock).gap(5, 4) + 1f)
        val usual = plan(s, t)
        assertEquals(3f, plan(s, t, words = "voice up").gap(5, 1) - usual.gap(5, 1), 0.21f)
        assertEquals(-3f, plan(s, t, words = "softer hats").gap(2, 1) - usual.gap(2, 1), 0.21f)
        assertEquals("You asked for it", plan(s, t, words = "softer hats").move(2, MixStep.Level)!!.why)
        assertEquals(null, plan(s, t, words = "don't touch the hats").moves.find { it.track == 2 })
        val dubs = song(beat, lead, track(3, "Dub 1"), track(4, "Dub 2"))
        val d = tones + mapOf(3 to tone(-20f), 4 to tone(-26f))
        assertTrue(plan(dubs, d, words = "wider").song.track(4)!!.pan > plan(dubs, d).song.track(4)!!.pan)
    }

    @Test
    fun whatIsAskedForIsUnderstoodOrSaidNotToBe() {
        fun of(text: String) = readWish(text)
        assertEquals(mapOf(MixRole.Lead to 3f), of("push vocals forward").nudge)
        assertEquals(mapOf(MixRole.Lead to 2f, MixRole.Hats to -5f), of("Make my voice a little louder and turn the hi-hats way down").nudge)
        assertEquals(mapOf(MixRole.Bass to -3f), of("the bass is too loud").nudge)
        assertEquals(mapOf(MixRole.Kick to 3f), of("I can't hear the kick").nudge)
        assertEquals(mapOf(MixRole.Lead to 3f), of("don't bury the voice").nudge)
        assertEquals(mapOf(MixRole.Lead to 3f, MixRole.Snare to 3f), of("voice and snare up").nudge)
        assertEquals(mapOf(MixRole.Melody to -3f), of("lead synth back").nudge)
        assertEquals("the beat down is the voice up", mapOf(MixRole.Lead to 3f), of("beat down").nudge)
        assertEquals(1, of("more reverb").space); assertEquals(-1, of("less reverb").space)
        assertTrue(of("make it wider").width > 1f && of("narrower").width < 1f && of("clearer words").clear > 0f)
        assertTrue(MixRole.Kick in of("don't touch the drums").hold)
        assertEquals(listOf("make it sparkle"), of("make it sparkle, voice up").lost)
        assertEquals(MixWish(), of("  "))
        // More bass, where the bass is inside a finished beat, can't be had.
        assertEquals(listOf("Voice up 3 dB") to listOf("bass"), of("voice up, more bass").sorted(listOf(MixRole.Beat, MixRole.Lead)))
    }

    @Test
    fun aBeatAloneIsMixedToo() {
        val p = plan(song(track(1, "Kick"), track(2, "Hats", gainDb = 6f), track(4, "Keys")), mapOf(1 to kick, 2 to hats, 4 to keys))
        assertTrue(p.changes)
        assertEquals(null, p.moves.find { it.step == MixStep.Room || it.step == MixStep.Effects })
    }
}
