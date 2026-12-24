package org.paw.app.model

/**
 * The factory racks. Each is written at full Depth and Space, which is more
 * than most voices want, and is applied at half of both. What they share: the
 * low end is cleaned before anything reacts to it, two gentle stages of
 * compression do the work of one hard one, and none lifts the top octave,
 * where a phone's hiss lives. The recording itself is never touched.
 *
 * The last three are the exception: the musician's own mix and two favourites
 * of his for ad-libs, with the numbers on his BandLab screens. They start at
 * full Depth, and at half Space sit where he had them, with room for more.
 */
enum class VocalRack(val title: String, val description: String, val space: Float = 0.5f, val depth: Float = 0.5f) {
    CleanLead("Clean lead", "Up front and dry. Tidy lows, even level, a little presence"),
    WarmLead("Warm lead", "Fuller and softer on top, with tube colour"),
    Doubles("Doubles", "Thinner and tighter, to sit under a lead. Pan one left, one right"),
    SpaciousAdlibs("Ad-libs", "Small and far back, with echo and room"),
    SouthWicked("South Wicked", "Your BandLab mix, all five effects: weight below, bright on top, light squeeze, short room", depth = 1f),
    Slapback("Slapback", "Your ad-lib pick: one quick echo, squeezed hard, mids forward", depth = 1f),
    SlowPan("Slow pan", "Your ad-lib pick: a dark echo that drifts from side to side", depth = 1f);

    private fun base(): List<Effect> {
        fun lowCut(hz: Float) = Effect("builtin:paw_filter", listOf(1f, hz, 0.707f))
        fun highCut(hz: Float) = Effect("builtin:paw_filter", listOf(0f, hz, 0.707f))
        fun mud(db: Float) = Effect("builtin:paw_mud", listOf(320f, db))
        // Slow: evens out phrases. Then quick: holds down what sticks out.
        fun leveler(ratio: Float) = Effect("builtin:paw_comp", listOf(-24f, ratio, 30f, 500f, 0f))
        fun hold(ratio: Float) = Effect("builtin:paw_comp", listOf(-26f, ratio, 6f, 90f, 0f))
        // 2:1 above the threshold; the mix is how much of that is heard.
        fun deEss(mix: Float) = Effect("builtin:tap_deesser", listOf(-30f, 6300f, 0f, 0f), mix = mix)
        fun tone(low: Float, mid: Float, hz: Float, high: Float) = Effect("builtin:paw_eq3", listOf(low, mid, hz, high))
        fun warmth(drive: Float, mix: Float) = Effect("builtin:tap_tubewarmth", listOf(drive, 2f), mix = mix)
        // All wet inside; how much is heard is the slot's own mix.
        fun room(size: Float, damp: Float, pre: Float, mix: Float) = Effect("builtin:paw_reverb", listOf(size, damp, pre, 100f), mix = mix)
        fun echo(ms: Float, again: Float, mix: Float) = Effect("builtin:paw_delay", listOf(ms, again, 100f), mix = mix)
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
            // The numbers on his own screens, in his order. BandLab's EQ ends
            // at 6.4 kHz, so the last band stays at zero; the room is 11% of
            // the mix at half Space, and Tone 18 is a dark one. The limiter's
            // -4.3 dB is where its output stops, with nothing added after.
            SouthWicked -> listOf(
                Effect("builtin:paw_eq8", listOf(4.9f, 2.5f, 0.2f, -0.8f, 1.9f, 5.3f, 6.4f, 0f, 1.7f)),
                Effect(OPTO_ID, listOf(56f, 8f, 0f)),
                room(18f, 82f, 8f, 0.22f),
                Effect("builtin:tap_deesser", listOf(-29.9f, 6788f, 0f, 0f)),
                Effect("builtin:paw_limiter", listOf(-4.3f, -4.3f, 300f)),
            )
            // Dry 50 and Wet 25 is a third of the mix. His compressor's Input
            // of 10 dB drives a fixed threshold no screen shows, and its
            // Attack 0.9 and Release 2.8 have no unit: these are stand-ins.
            Slapback -> listOf(
                Effect("builtin:paw_gate", listOf(-37.5f, 1f, 0f, 250f)),
                Effect("builtin:paw_comp", listOf(-20f, 8f, 1f, 250f, 0f)),
                Effect("builtin:paw_delay", listOf(145f, 1f, 100f, 450f, 10_052f, 30f), mix = 2f / 3f),
                tone(-4.4f, 9.6f, 1584f, 4.2f),
            )
            // Dry 70 and Wet 20 is two ninths. Speed 0% is as slow as his
            // goes, in Hz unknown: here once around in four seconds.
            SlowPan -> listOf(
                Effect("builtin:paw_delay", listOf(309f, 45f, 100f, 277f, 1500f, 80f), mix = 4f / 9f),
                Effect(TREMOLO_ID, listOf(0.25f, 180f, 89f)),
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
