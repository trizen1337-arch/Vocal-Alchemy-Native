package org.paw.app.model

/** Original factory mastering profiles using the same stereo bus engine as
 * the detailed FX mixer. Strength changes actual DSP, not display labels.
 * The ceiling is a sample-peak ceiling, not a measured true-peak guarantee. */
enum class MasteringStrength(val title: String, val amount: Float) {
    Light("Light", 0.55f), Normal("Normal", 1f), Strong("Strong", 1.4f)
}

enum class MasteringPreset(val title: String, val description: String,
    private val low: Float, private val mid: Float, private val freq: Float,
    private val high: Float, private val ratio: Float, private val threshold: Float,
    private val drive: Float, private val warmth: Float) {
    Balanced("Balanced", "A little polish without changing the character", 0.4f, -0.5f, 350f, 0.7f, 1.5f, -14f, 3f, 0f),
    Punch("Punch", "Punchy drums and forward rap vocals", 1.2f, -0.6f, 250f, 0.8f, 2f, -16f, 5f, 0f),
    Clarity("Clarity", "Less muddiness, more vocal detail", -0.5f, -1.2f, 400f, 1.5f, 1.5f, -13f, 3f, 0f),
    Warm("Warm", "Rounded highs and a gentle tube blend", 0.7f, 0.4f, 450f, -0.9f, 1.8f, -15f, 3.5f, 0.12f),
    Natural("Natural", "Subtle limiting with dynamics intact", 0f, 0f, 500f, 0.2f, 1.2f, -12f, 1.5f, 0f);

    fun effects(strength: MasteringStrength): List<Effect> {
        val s = strength.amount
        val eq = Effect("builtin:paw_eq3", listOf(low*s, mid*s, freq, high*s))
        val comp = Effect("builtin:paw_comp", listOf(threshold,
            1f+(ratio-1f)*s, if (this == Punch) 28f else 18f, 160f, 0f))
        val tape = Effect("builtin:tap_tubewarmth", listOf(1.1f, 1.5f), mix = warmth*s)
        // The existing linked stereo peak limiter maps threshold to ceiling;
        // lowering threshold provides makeup drive while bounding samples.
        val limiter = Effect("builtin:paw_limiter", listOf(-1.5f-drive*s, -1.5f, 100f))
        return listOf(eq, comp) + (if (warmth > 0f) listOf(tape) else emptyList()) + limiter
    }

    /** The same profile between a fixed input level and a true peak limiter
     *  with [drive] dB of gain into [ceiling]. See [levelMaster]. */
    fun leveled(strength: MasteringStrength, input: Float, drive: Float, ceiling: Float): List<Effect> =
        listOf(Effect("builtin:paw_gain", listOf(input))) + effects(strength).dropLast(1) +
            Effect("builtin:paw_tplimiter", listOf(ceiling - drive, ceiling, 100f))
}
