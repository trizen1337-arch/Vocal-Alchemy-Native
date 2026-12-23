package org.paw.app.model

/**
 * Original, conservative factory starting points. No proprietary preset
 * data: these address the actual installed LADSPA controls, and all effects
 * remain fully editable and bypassable. Raw recorded audio is untouched.
 */
enum class VocalRack(val title: String, val description: String) {
    CleanLead("Clean lead", "Clarity, gentle sibilance control and compression"),
    WarmLead("Warm lead", "Clean lead with a subtle tube blend"),
    SpaciousAdlibs("Spacious ad-libs", "A lighter vocal chain with delay and room");

    fun effects(): List<Effect> {
        val highPass = Effect("builtin:paw_filter", listOf(1f, 80f, 0.707f))
        val eq = Effect("builtin:paw_eq3", listOf(0f, 1.5f, 2500f, 0.5f))
        // TAP's gain detector is quite strong at 48 kHz. Parallel mix limits
        // how much it can attenuate; keep the sidechain monitor off.
        val deesser = Effect("builtin:tap_deesser", listOf(-18f, 6300f, 0f, 0f), mix = 0.32f)
        val compressor = Effect("builtin:paw_comp", listOf(-18f, 2.5f, 10f, 120f, 0f))
        val warmth = Effect("builtin:tap_tubewarmth", listOf(1.2f, 2f), mix = 0.15f)
        // Pure wet on the plugin, actual Space amount comes from the host wet/dry control.
        val room = Effect("builtin:paw_reverb", listOf(32f, 55f, 24f, 100f), mix = 0.12f)
        val delay = Effect("builtin:paw_delay", listOf(220f, 22f, 24f), mix = 0.65f)
        return when (this) {
            CleanLead -> listOf(highPass, eq, deesser, compressor, warmth.copy(mix = 0f), room.copy(mix = 0f))
            WarmLead -> listOf(highPass, eq, deesser, compressor, warmth, room)
            SpaciousAdlibs -> listOf(highPass, eq, deesser, compressor, warmth.copy(mix = 0f), delay, room.copy(mix = 0.22f))
        }
    }
}

/** The same song schema and mixer as blank projects, with named lanes. */
fun vocalSession(name: String, input: InputDevice): Song = Song(
    name = name,
    tracks = listOf(
        Track(id = 1, name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE, gain = 0.75f, backing = true),
        Track(id = 2, name = "Lead", inputDevice = input, inputMode = INPUT_CH1,
            armed = true, effects = VocalRack.CleanLead.effects()),
        Track(id = 3, name = "Doubles", inputDevice = input, inputMode = INPUT_CH1,
            gain = 0.65f, effects = VocalRack.CleanLead.effects()),
        Track(id = 4, name = "Ad-libs", inputDevice = input, inputMode = INPUT_CH1,
            gain = 0.55f, effects = VocalRack.SpaciousAdlibs.effects()),
    ),
    master = Track(id = MASTER_TRACK_ID, name = "Master", inputMode = INPUT_NONE,
        inputDevice = InputDevice.None, effects = listOf(Effect("builtin:paw_limiter", listOf(0f, -1f, 80f)))),
    nextTrackId = 5,
)
