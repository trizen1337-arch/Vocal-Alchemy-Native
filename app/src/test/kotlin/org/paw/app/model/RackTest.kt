package org.paw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RackTest {
    private fun Rack.at(depth: Float) = copy(depth = depth).effects().dropLast(1)

    @Test fun fullDepthIsTheRackItself() {
        for (r in VocalRack.entries) {
            val rack = r.rack().copy(space = 1f)
            assertEquals(r.name, rack.base, rack.at(1f))
        }
    }

    @Test fun noDepthLeavesTheVoiceAlone() {
        for (r in VocalRack.entries) for (e in r.rack().copy(space = 0f).at(0f)) when (e.pluginId) {
            "builtin:paw_eq3" -> assertTrue(e.values[0] == 0f && e.values[1] == 0f && e.values[3] == 0f)
            "builtin:paw_eq8" -> assertTrue(e.values.all { it == 0f })
            "builtin:paw_mud" -> assertEquals(0f, e.values[1])
            "builtin:paw_comp" -> assertEquals(1f, e.values[1])
            TREMOLO_ID -> assertEquals(0f, e.values[2])
            OPTO_ID -> assertEquals(listOf(50f, 0f), e.values.take(2))
            FET_ID -> assertTrue(e.values[0] == 0f && e.values[1] == 0f && e.values[4] == 1f)
            "builtin:paw_limiter" -> assertEquals(listOf(0f, 0f), e.values.take(2))
            "builtin:paw_filter" -> assertEquals(if (e.values[0] == 1f) 40f else 20_000f, e.values[1], 0.5f)
            else -> assertEquals(0f, e.mix)
        }
    }

    /** More Depth is more of everything, with no turning point on the way. */
    @Test fun depthOnlyEverGoesOneWay() {
        for (r in VocalRack.entries) {
            val steps = (0..20).map { r.rack().at(it / 20f) }
            for (unit in steps[0].indices) {
                fun oneWay(v: List<Float>) = v.zipWithNext().all { (a, b) -> b >= a - 1e-4f } || v.zipWithNext().all { (a, b) -> b <= a + 1e-4f }
                assertTrue(oneWay(steps.map { it[unit].mix }))
                for (p in steps[0][unit].values.indices) assertTrue("$r $unit $p", oneWay(steps.map { it[unit].values[p] }))
            }
        }
    }

    /** What the racks promise: lows cleaned first, two gentle stages, no lift
     *  of the top, doubles thinner than a lead. */
    @Test fun theRacksKeepTheirPromises() {
        for (r in VocalRack.entries.filterNot { it.his }) {
            val chain = r.rack().effects()
            assertEquals("builtin:paw_filter", chain[0].pluginId)
            assertEquals(2, chain.count { it.pluginId == "builtin:paw_comp" })
            assertTrue(chain.filter { it.pluginId == "builtin:paw_comp" }.all { it.values[1] <= 3.1f })
            assertTrue(chain.single { it.pluginId == "builtin:paw_eq3" }.values[3] <= 0f)
        }
        fun lowCut(r: VocalRack) = r.rack().effects()[0].values[1]
        assertTrue(lowCut(VocalRack.Doubles) > lowCut(VocalRack.CleanLead))
        fun room(r: VocalRack) = r.rack().effects().single { it.pluginId == "builtin:paw_reverb" }.mix
        assertTrue(room(VocalRack.CleanLead) < room(VocalRack.Doubles) && room(VocalRack.Doubles) < room(VocalRack.SpaciousAdlibs))
    }

    /** The numbers on his BandLab screens, in his order. */
    @Test fun southWickedIsHisMix() {
        val (eq, opto, room, deEss, limit) = VocalRack.SouthWicked.rack().effects().dropLast(1)
        assertEquals("builtin:paw_eq8" to listOf(4.9f, 2.5f, 0.2f, -0.8f, 1.9f, 5.3f, 6.4f, 0f, 1.7f), eq.pluginId to eq.values)
        assertEquals(OPTO_ID to listOf(56f, 8f, 0f), opto.pluginId to opto.values)
        assertEquals("builtin:paw_reverb" to 18f, room.pluginId to room.values[0])
        assertEquals(0.11f, room.mix, 1e-4f)
        assertEquals("builtin:tap_deesser" to listOf(-29.9f, 6788f), deEss.pluginId to deEss.values.take(2))
        assertEquals("builtin:paw_limiter" to listOf(-4.3f, -4.3f), limit.pluginId to limit.values.take(2))
        assertEquals(5, VocalRack.SouthWicked.rack().base.size)
    }

    @Test fun hisAdlibPicksAreAsOnHisScreens() {
        val (gate, squeeze, slap, tone) = VocalRack.Slapback.rack().effects().dropLast(1)
        assertEquals("builtin:paw_gate" to listOf(-37.5f, 1f, 0f, 250f), gate.pluginId to gate.values)
        assertEquals(FET_ID to listOf(10f, 8f), squeeze.pluginId to listOf(squeeze.values[0], squeeze.values[4]))
        assertEquals(DELAY_ID to listOf(145f, 1f, 100f, 450f, 10_052f, 30f, 0f), slap.pluginId to slap.values)
        assertEquals(25f / (50f + 25f), slap.mix, 1e-4f)
        assertEquals("builtin:paw_eq3" to listOf(-4.4f, 9.6f, 1584f, 4.2f), tone.pluginId to tone.values)
        val (echo, pan) = VocalRack.SlowPan.rack().effects().dropLast(1)
        assertEquals(DELAY_ID to listOf(309f, 45f, 100f, 277f, 1500f, 80f, 0f), echo.pluginId to echo.values)
        assertEquals(20f / (70f + 20f), echo.mix, 1e-4f)
        assertEquals(TREMOLO_ID to listOf(180f, 89f), pan.pluginId to pan.values.drop(1))
        // Depth is how far it swings, Space how much echo there is.
        val less = VocalRack.SlowPan.rack().copy(depth = 0.5f).effects()
        assertEquals(44.5f, less[1].values[2], 1e-3f)
        assertEquals(echo, less[0])
    }

    @Test fun theOtherPresetsAreAsOnHisScreens() {
        fun chain(r: VocalRack) = r.rack().effects().dropLast(1)
        val (ess, _, eq, ess2, bounce, room) = chain(VocalRack.CleanRap)
        assertEquals(listOf(-7.8f, 9324f), ess.values.take(2))
        assertEquals(listOf(6.6f, 2.1f, 1.3f, 4.2f, 1.8f, 6f, 6.7f, 0f, -7.6f), eq.values)
        assertEquals(listOf(-12f, 3325f), ess2.values.take(2))
        assertEquals(NoteLength.Sixteenth to 0.05f, bounce.note to bounce.mix)
        assertEquals(listOf(15f, 100f, 20f, 1757f, 58f, 1f), bounce.values.drop(1))
        assertEquals(listOf(14f, 20f) to 0.2f, room.values.take(2) to room.mix)
        val (squeeze, gate) = chain(VocalRack.PunchyRap)
        assertEquals(listOf(5.7f, 18f, 751f, 6f), squeeze.values.drop(1))
        assertEquals(listOf(-40.6f, 30f, 0f, 490f), gate.values)
        val (tone, _, double, hall) = chain(VocalRack.EchoDoubler)
        assertEquals(listOf(-4f, 0f, 2000f, 1f), tone.values)
        assertEquals(listOf(60f, 12f) to 0.3f, double.values.take(2) to double.mix)
        assertEquals(88f to 0.2f, hall.values[0] to hall.mix)
        val (fuzzGate, limit, fuzzEq, drive, _, quiet) = chain(VocalRack.Fuzz)
        assertEquals(listOf(-44f, 20f, 0f, 200f), fuzzGate.values)
        assertEquals(listOf(66f, 56f, 1f), limit.values)
        assertEquals(listOf(1f, -2f, -1f, 2f, 7f, 5f, 5f, 0f, 0f), fuzzEq.values)
        assertEquals(3261f, drive.values[1])
        assertEquals(NoteLength.Quarter, quiet.note)
        assertEquals(6f / 56f, quiet.mix, 1e-4f)
        val (cosmicGate, doubler, _, echo, phaser, space) = chain(VocalRack.Cosmic)
        assertEquals(listOf(-30f, 5f, 0f, 200f), cosmicGate.values)
        assertEquals(listOf(25f, 100f), doubler.values)
        assertEquals(NoteLength.Eighth to 0.4f, echo.note to echo.mix)
        assertEquals(0f, phaser.values[1])
        assertEquals(listOf(25f, 10f) to 0.5f, space.values.take(2) to space.mix)
    }

    private operator fun <T> List<T>.component6() = this[5]

    @Test fun notesKeepTime() {
        assertEquals(500f, NoteLength.Quarter.ms(120f), 1e-3f)
        // A half at 40 is 3 s: halved, it is still on the beat.
        assertEquals(1500f, NoteLength.Half.ms(40f), 1e-3f)
        for (bpm in listOf(30f, 90f, 140f, 300f)) for (n in NoteLength.entries) assertTrue("$n $bpm", n.ms(bpm) in 20f..2000f)
        assertEquals(NoteLength.DottedEighth, NoteLength.nearest(370f, 120f))
    }

    @Test fun racksSurviveSaving() {
        val racks = VocalRack.entries.map { it.rack().copy(depth = 0.37f, space = 0.81f, trimDb = 1.3f) }
        for (r in racks) {
            assertEquals(r, rackFromJson(r.toJson()))
            val t = Track(id = 1, name = "V").withRack(r)
            assertEquals(t, songFromJson(Song(name = "s", tracks = listOf(t)).toJson()).tracks.single())
        }
        assertEquals(racks.map { it.copy(trimDb = null) }, racksFromJson(racksToJson(racks)))
        assertNull(runCatching { racksFromJson("{}") }.getOrNull())
    }

    /** An app that doesn't know racks changed the chain: the chain wins. */
    @Test fun aChainChangedElsewhereIsKeptAsItIs() {
        val t = Track(id = 1, name = "V").withRack(VocalRack.CleanLead.rack())
        val o = Song(name = "s", tracks = listOf(t)).toJson()
        o.getJSONArray("tracks").getJSONObject(0).getJSONArray("effects").remove(2)
        val back = songFromJson(o).tracks.single()
        assertNull(back.rack)
        assertEquals(t.effects.size - 1, back.effects.size)
        assertEquals(back.effects, back.shownEffects)
        assertNotNull(t.rack)
        assertFalse(back.effects == t.effects)
    }

    @Test fun notesReadLikeNotes() {
        assertEquals("A4", noteName(69f)); assertEquals("C4 -20", noteName(59.8f, cents = true)); assertEquals("", noteName(0f))
        assertEquals("F#3", noteName(54.2f))
        for (ms in listOf(4f, 40f, 400f)) assertEquals(ms, Tune.speedAt(Tune.posOf(ms)), 0.01f)
        assertEquals(0.5f, Tune.posOf(Tune().speedMs), 1e-4f)
        val t = Tune(on = false, key = 11, scale = TuneScale.Harmonic, speedMs = 7f, amount = 0.4f, a4 = 432f)
        assertEquals(t, Track(id = 1, name = "V").withTune(t).tune)
    }
}
