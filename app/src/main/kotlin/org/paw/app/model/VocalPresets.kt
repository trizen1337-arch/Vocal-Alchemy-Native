package org.paw.app.model

/**
 * The factory racks. Each is written at full Depth and Space, which is more
 * than most voices want, and is applied at half of both. What they share: the
 * low end is cleaned before anything reacts to it, two gentle stages of
 * compression do the work of one hard one, and none lifts the top octave,
 * where a phone's hiss lives. The recording itself is never touched.
 *
 * [his] are the exception: the musician's own mix and the presets he used
 * most, with the numbers on his BandLab screens. They start at full Depth, and
 * at half Space sit where he had them, with room for more. Where a knob there
 * has no unit, what it does here is a reading of it: see ALPHA15.md.
 */
enum class VocalRack(val title: String, val description: String, val his: Boolean = false, val space: Float = 0.5f, val depth: Float = if (his) 1f else 0.5f) {
    CleanLead("Clean lead", "Up front and dry. Tidy lows, even level, a little presence"),
    WarmLead("Warm lead", "Fuller and softer on top, with tube colour"),
    Doubles("Doubles", "Thinner and tighter, to sit under a lead. Pan one left, one right"),
    SpaciousAdlibs("Ad-libs", "Small and far back, with echo and room"),
    SouthWicked("South Wicked", "Your own mix: weight below, bright on top, light squeeze, short room", his = true),
    CleanRap("Clean rap", "Even and bright, small room, a hint of bouncing echo", his = true),
    PunchyRap("Punchy rap", "A slow, firm squeeze that lets the consonants hit. Dry", his = true),
    Slapback("Slapback", "Ad-libs: one quick echo, squeezed hard, mids forward", his = true),
    SlowPan("Slow pan", "Ad-libs: a dark echo that drifts from side to side", his = true),
    EchoDoubler("Echo doubler", "Ad-libs: a tight 60 ms double in a big, wide room", his = true),
    Cosmic("Cosmic vocals", "Doubled, swirling and far away, with an echo on the off-beat", his = true),
    Fuzz("Fuzz", "Ad-libs: distorted and forward, with a quiet echo on the beat", his = true);

    private fun base(): List<Effect> {
        fun lowCut(hz: Float) = Effect("builtin:paw_filter", listOf(1f, hz, 0.707f))
        fun highCut(hz: Float) = Effect("builtin:paw_filter", listOf(0f, hz, 0.707f))
        fun mud(db: Float) = Effect("builtin:paw_mud", listOf(320f, db))
        // Slow: evens out phrases. Then quick: holds down what sticks out.
        fun leveler(ratio: Float) = Effect("builtin:paw_comp", listOf(-24f, ratio, 30f, 500f, 0f))
        fun hold(ratio: Float) = Effect("builtin:paw_comp", listOf(-26f, ratio, 6f, 90f, 0f))
        // 2:1 above the threshold; the mix is how much of that is heard.
        fun deEss(mix: Float) = Effect("builtin:tap_deesser", listOf(-30f, 6300f, 0f, 0f), mix = mix)
        // All wet inside; how much is heard is the slot's own mix.
        fun room(size: Float, damp: Float, pre: Float, mix: Float) = Effect("builtin:paw_reverb", listOf(size, damp, pre, 100f), mix = mix)
        fun gate(db: Float, open: Float, close: Float) = Effect("builtin:paw_gate", listOf(db, open, 0f, close))
        fun squeeze(db: Float, ratio: Float, attack: Float, release: Float, gain: Float = 0f) =
            Effect("builtin:paw_comp", listOf(db, ratio, attack, release, gain))
        // As far down again after as it was pushed in: the trim does the rest.
        fun fast(push: Float, ratio: Float) = Effect(FET_ID, listOf(push, -10f, 1f, 250f, ratio))
        fun essAt(hz: Float, db: Float) = Effect("builtin:tap_deesser", listOf(db, hz, 0f, 0f))
        // His screens' Tone is how bright, Damping how dark. [mix] is what he
        // had, which is where half Space puts it.
        fun studio(mix: Float, tone: Float, size: Float) = room(size, 100f - tone, 8f, 2 * mix)
        fun echoes(mix: Float, again: Float, low: Float, high: Float, spread: Float, bounce: Float = 0f, ms: Float = 0f, note: NoteLength? = null) =
            Effect(DELAY_ID, listOf(note?.ms(120f) ?: ms, again, 100f, low, high, spread, bounce), mix = 2 * mix, note = note)
        fun tone(low: Float, mid: Float, hz: Float, high: Float) = Effect("builtin:paw_eq3", listOf(low, mid, hz, high))
        fun warmth(drive: Float, mix: Float) = Effect("builtin:tap_tubewarmth", listOf(drive, 2f), mix = mix)
        fun echo(ms: Float, again: Float, mix: Float) = Effect(DELAY_ID, listOf(ms, again, 100f), mix = mix)
        return when (this) {
            CleanLead -> listOf(
                lowCut(130f), mud(6f), leveler(2f), deEss(0.8f), hold(4f),
                tone(0f, 3f, 3000f, 0f), warmth(1.2f, 0.14f), room(28f, 55f, 22f, 0.14f),
            )
            WarmLead -> listOf(
                lowCut(110f), mud(4f), leveler(2.2f), deEss(0.9f), hold(3.5f),
                tone(2.5f, 1.5f, 2500f, -3f), warmth(1.8f, 0.4f), room(36f, 65f, 18f, 0.2f),
            )
            Doubles -> listOf(
                lowCut(240f), highCut(7000f), mud(8f), leveler(3f), deEss(1f), hold(5f),
                tone(0f, -3f, 2800f, 0f), warmth(1.8f, 0.3f), room(30f, 60f, 10f, 0.22f),
            )
            SpaciousAdlibs -> listOf(
                lowCut(300f), highCut(6500f), mud(6f), leveler(2.5f), deEss(1f), hold(4.5f),
                tone(0f, 2f, 1800f, 0f), warmth(1.8f, 0.2f), echo(250f, 28f, 0.36f), room(60f, 55f, 30f, 0.44f),
            )
            // BandLab's EQ ends at 6.4 kHz, so the last band stays at zero.
            // The limiter's -4.3 dB is where its output stops, with nothing
            // added after.
            SouthWicked -> listOf(
                Effect("builtin:paw_eq8", listOf(4.9f, 2.5f, 0.2f, -0.8f, 1.9f, 5.3f, 6.4f, 0f, 1.7f)),
                Effect(OPTO_ID, listOf(56f, 8f, 0f)),
                studio(0.11f, 18f, 18f),
                essAt(6788f, -29.9f),
                Effect("builtin:paw_limiter", listOf(-4.3f, -4.3f, 300f)),
            )
            // His compander's Expand stands at -86.5 dB, under anything a
            // phone hears, so a compressor does the same.
            CleanRap -> listOf(
                essAt(9324f, -7.8f), squeeze(-24.9f, 3f, 10f, 150f, 3f),
                Effect("builtin:paw_eq8", listOf(6.6f, 2.1f, 1.3f, 4.2f, 1.8f, 6f, 6.7f, 0f, -7.6f)),
                essAt(3325f, -12f),
                echoes(0.05f, 15f, 20f, 1757f, 58f, bounce = 1f, note = NoteLength.Sixteenth),
                studio(0.2f, 80f, 14f),
            )
            PunchyRap -> listOf(squeeze(-20f, 5.7f, 18f, 751f, 6f), gate(-40.6f, 30f, 490f))
            // Dry 50 and Wet 25 is a third of the mix.
            Slapback -> listOf(
                gate(-37.5f, 1f, 250f), fast(10f, 8f),
                echoes(25f / 75f, 1f, 450f, 10_052f, 30f, ms = 145f),
                tone(-4.4f, 9.6f, 1584f, 4.2f),
            )
            SlowPan -> listOf(
                echoes(20f / 90f, 45f, 277f, 1500f, 80f, ms = 309f),
                Effect(TREMOLO_ID, listOf(0.25f, 180f, 89f)),
            )
            // Its Input is 1.1 dB over Slapback's.
            EchoDoubler -> listOf(
                tone(-4f, 0f, 2000f, 1f), fast(11.1f, 8f),
                echoes(0.3f, 12f, 20f, 16_000f, 0f, ms = 60f),
                studio(0.2f, 45f, 88f),
            )
            // The chorus' Bass and Treble stand in the middle and do nothing.
            Cosmic -> listOf(
                gate(-30f, 5f, 200f), Effect("builtin:paw_doubler", listOf(25f, 100f)),
                Effect("builtin:paw_chorus", listOf(0.8f, 40f, 100f), mix = 0.7f),
                echoes(0.4f, 15f, 20f, 14_000f, 0f, note = NoteLength.Eighth),
                Effect("builtin:paw_phaser", listOf(0.25f, 0f)),
                studio(0.5f, 90f, 25f),
            )
            // His Drive says 1.8 and has no unit. The voice comes out of the
            // limit at some -29 dBFS, where 1.8 of ours would be no fuzz.
            Fuzz -> listOf(
                gate(-44f, 20f, 200f), Effect(OPTO_ID, listOf(66f, 56f, 1f)),
                Effect("builtin:paw_eq8", listOf(1f, -2f, -1f, 2f, 7f, 5f, 5f, 0f, 0f)),
                Effect("builtin:paw_drive", listOf(3.5f, 3261f, 0f)),
                Effect("builtin:paw_chorus", listOf(0.5f, 25f, 100f), mix = 0.8f),
                echoes(6f / 56f, 24f, 324f, 2258f, 70f, note = NoteLength.Quarter),
            )
        }
    }

    fun rack(): Rack = Rack(title, base(), depth = depth, space = space)
}

/** The same song schema and mixer as blank projects, with named lanes. */
fun vocalSession(name: String, input: InputDevice): Song = Song(
    name = name,
    tracks = listOf(
        Track(id = 1, name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE, gain = 0.75f, backing = true),
        Track(id = 2, name = "Lead", inputDevice = input, inputMode = INPUT_CH1, armed = true)
            .withRack(VocalRack.CleanLead.rack()),
        Track(id = 3, name = "Doubles", inputDevice = input, inputMode = INPUT_CH1, gain = 0.65f)
            .withRack(VocalRack.Doubles.rack()),
        Track(id = 4, name = "Ad-libs", inputDevice = input, inputMode = INPUT_CH1, gain = 0.55f)
            .withRack(VocalRack.SpaciousAdlibs.rack()),
    ),
    master = Track(id = MASTER_TRACK_ID, name = "Master", inputMode = INPUT_NONE,
        inputDevice = InputDevice.None, effects = listOf(Effect("builtin:paw_limiter", listOf(0f, -1f, 80f)))),
    nextTrackId = 5,
)
