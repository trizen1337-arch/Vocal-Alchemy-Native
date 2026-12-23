package org.paw.app.model

import kotlin.math.abs

/** How loud each strength aims to be, integrated. Creative choices rather than
 *  a rule: streaming services turn louder songs down on their own. */
val MasteringStrength.targetLufs: Double
    get() = when (this) {
        MasteringStrength.Light -> -14.0
        MasteringStrength.Normal -> -11.0
        MasteringStrength.Strong -> -9.0
    }

/** The loudness every mix is brought to before the profile shapes it, so a
 *  quiet phone mix and a hot one get the same compression. */
private const val REFERENCE_LUFS = -18.0

/** True peak ceiling of a finished master, and the limiter setting under it
 *  that leaves room for what the 4x measurement can miss. */
const val MASTER_CEILING_DBTP = -1.0
private const val CEILING_START = -1.2

/** Past this the limiter is audible damage, not loudness. */
private const val MAX_DRIVE_DB = 14.0
private const val MAX_PASSES = 7

/** What a measurement may read over the ceiling and still count as on it. */
private const val PEAK_TOLERANCE_DB = 0.05

/** A finished master chain with what it measured. [onTarget] is false when the
 *  mix could not get to [targetLufs] within [MAX_DRIVE_DB] of limiting. */
data class LeveledMaster(
    val effects: List<Effect>,
    val measured: MixMeasurement,
    val targetLufs: Double,
    val onTarget: Boolean,
) {
    /** The measured true peak is at or under the ceiling. Nothing that isn't
     *  is handed out by [levelMaster] or put on a song. */
    val peakSafe: Boolean get() = measured.peakSafe
}

private val MixMeasurement.peakSafe: Boolean
    get() = truePeakDbtp != null && truePeakDbtp <= MASTER_CEILING_DBTP + PEAK_TOLERANCE_DB

/**
 * Finds the settings that take this mix to the strength's loudness without its
 * true peak passing [MASTER_CEILING_DBTP], by trying and measuring. [measure]
 * returns what the whole song measures through a master chain; it is called at
 * most eight times. Only a chain whose own measurement kept under the ceiling
 * is ever returned: when the last try is over it, the closest earlier one that
 * was not. Throws IllegalStateException when there is none, or nothing to level.
 */
suspend fun levelMaster(
    preset: MasteringPreset,
    strength: MasteringStrength,
    measure: suspend (List<Effect>) -> MixMeasurement,
): LeveledMaster {
    val mix = checkNotNull(measure(emptyList()).lufs) { "The mix is silent" }
    val input = (REFERENCE_LUFS - mix).coerceIn(-24.0, 24.0)
    val target = strength.targetLufs
    var drive = target - REFERENCE_LUFS
    var ceiling = CEILING_START
    var pass = 0
    var best: LeveledMaster? = null
    while (true) {
        val effects = preset.leveled(strength, input.toFloat(), drive.toFloat(), ceiling.toFloat())
        val m = measure(effects)
        val lufs = checkNotNull(m.lufs) { "The mix is silent" }
        val miss = target - lufs
        // An unknown peak is no better than one that is too high.
        val over = m.truePeakDbtp?.minus(MASTER_CEILING_DBTP) ?: 1.0
        val tried = LeveledMaster(effects, m, target, abs(miss) <= 0.5)
        if (tried.peakSafe && best.let { it == null || abs(miss) < abs(target - it.measured.lufs!!) }) best = tried
        val settled = tried.peakSafe && abs(miss) <= 0.3
        val stuck = tried.peakSafe && drive >= MAX_DRIVE_DB && miss > 0
        if (settled || stuck || ++pass >= MAX_PASSES)
            return checkNotNull(best) { "Couldn't keep the peaks of this mix under −1 dB. Turn down its loudest track and try again" }
        if (over > 0) ceiling = (ceiling - over).coerceAtLeast(-4.0)
        // Loudness gained per dB of drive shrinks as the limiter works harder.
        drive = (drive + miss * 1.3).coerceIn(0.0, MAX_DRIVE_DB)
    }
}
