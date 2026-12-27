package org.paw.app.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Preferences are local. A song only needs ordinary clips, effects and automation. */
data class VocalProfile(
    val level: Boolean = true,
    val align: Boolean = true,
    val quiet: Boolean = false,
    val wide: Boolean = true,
    val room: Boolean = false,
) {
    fun encode() = listOf(level, align, quiet, wide, room).joinToString("") { if (it) "1" else "0" }
    companion object {
        fun decode(s: String?): VocalProfile {
            if (s == null || s.length != 5 || s.any { it != '0' && it != '1' }) return VocalProfile()
            return VocalProfile(s[0] == '1', s[1] == '1', s[2] == '1', s[3] == '1', s[4] == '1')
        }
    }
}

internal const val STACK_STEP = 240L  // five ms at the project sample rate
internal data class VocalRead(val clip: Clip, val levelDb: Float, val peak: Float, val envelope: FloatArray) {
    fun gain(): Float {
        if (!levelDb.isFinite() || levelDb <= -100f || !peak.isFinite() || peak <= 0f || clip.gain <= 0f) return clip.gain
        val goal = 10f.pow((RACK_VOICE_DB - levelDb) / 20f)
        // Don't magnify a barely audible take by more than 9 dB. Leave peak headroom.
        return minOf(goal.coerceIn(clip.gain / 2.82f, clip.gain * 2.82f), .92f / peak, 64f)
    }
}

/** Compare attacks, so the level of a sustained note and differences in
 *  pitch have little influence. Reject ambiguous or very weak matches.
 *  A positive offset means the second performance must move later. */
internal fun alignVocal(lead: FloatArray, other: FloatArray): Long {
    val n = min(lead.size, other.size)
    if (n < 52) return 0
    fun attacks(v: FloatArray) = FloatArray(n) { i -> if (i < 2) 0f else max(0f, v[i] - v[i - 2]) }
    val x = attacks(lead)
    val y = attacks(other)
    val power = sqrt(x.sumOf { it.toDouble() * it } * y.sumOf { it.toDouble() * it })
    if (power < 1e-8) return 0
    fun corr(shift: Int): Double {
        var dot = 0.0
        for (i in max(0, shift) until min(n, n + shift)) dot += x[i].toDouble() * y[i - shift]
        return dot / power
    }
    val scores = (-13..13).associateWith(::corr)
    val best = scores.maxBy { it.value }
    val second = scores.filterKeys { abs(it - best.key) > 2 }.values.max()
    if (best.value < .45 || best.value - second < .08 || best.value - scores.getValue(0) < .08) return 0
    return best.key * STACK_STEP
}

/** Soften sustained low-level gaps, including soft breaths, by up to 9 dB.
 *  Leave consonants room on both sides. Never erase a manually written node. */
internal fun quietGaps(line: List<MixPoint>, read: VocalRead, range: VocalPhrase, shift: Long): List<MixPoint> {
    val env = read.envelope
    val loud = env.maxOrNull() ?: return line
    if (loud < .0001f || line.any { it.frame in range.start..range.end }) return line
    val floor = env.sorted()[env.size / 10]
    val threshold = max(loud * .035f, min(loud * .095f, floor * 2.5f))
    val first = range.start + shift
    val added = mutableListOf<MixPoint>()
    fun add(at: Long, gain: Float) {
        added += MixPoint(at, line.valueAt(at, 1f) * gain)
    }
    var i = 0
    while (i < env.size) {
        if (env[i] > threshold) { i++; continue }
        val from = i
        while (i < env.size && env[i] <= threshold) i++
        val a = max(range.start, first + from * STACK_STEP) + 4 * STACK_STEP
        val b = min(range.end, first + i * STACK_STEP) - 4 * STACK_STEP
        if (b - a < 14 * STACK_STEP) continue
        add(a, 1f)
        add(a + 5 * STACK_STEP, .355f)
        add(b - 5 * STACK_STEP, .355f)
        add(b, 1f)
        if (added.size + line.size > MAX_MIX_POINTS) return line
    }
    return if (added.isEmpty()) line else (line + added).sortedBy { it.frame }
}

/** Put a real pass on top and up to two different performances beside it.
 *  No pasted duplicate of the lead. Clip offsets never reach into another lap. */
internal fun Song.buildVocalStack(id: Int, range: VocalPhrase, reads: List<VocalRead>, profile: VocalProfile): Song? {
    val t = track(id) ?: return null
    if (t.kind != TRACK_AUDIO || t.backing || id == MASTER_TRACK_ID || reads.size !in 1..3 ||
        tracks.size + reads.size - 1 > 500 || range.length < MIN_CLIP_FRAMES ||
        reads.any { it.clip !in t.clips || it.clip.isPattern || it.clip.overlapWith(range) != range } ||
        reads.distinctBy { it.clip.take to it.clip.srcStart - it.clip.start }.size != reads.size) return null
    val lead = reads.first()
    var next = nextClipId
    fun slice(read: VocalRead, shift: Long): Clip {
        val c = read.clip
        val a = range.start + max(0L, shift)
        val len = range.length - abs(shift)
        return c.copy(id = next++, uid = "", start = a, length = len,
            srcStart = c.srcStart + range.start - c.start + max(0L, -shift),
            gain = if (profile.level) read.gain() else c.gain,
            fadeIn = if (read !== lead) 240 else if (a == c.start) c.fadeIn else 0,
            fadeOut = if (read !== lead) 240 else if (a + len == c.end) c.fadeOut else 0).clampFades()
    }
    val main = t.copy(clips = t.clips + slice(lead, 0),
        gainAutomation = if (profile.quiet) quietGaps(t.gainAutomation, lead, range, 0) else t.gainAutomation)
    val layers = reads.drop(1).mapIndexed { i, read ->
        val shift = if (profile.align) alignVocal(lead.envelope, read.envelope) else 0L
        val width = if (profile.wide) .64f else .28f
        val pan = if (reads.size < 3) 0f else if (i == 0) -width else width
        val name = if (reads.size < 3) "Double" else if (i == 0) "Layer L" else "Layer R"
        Track(nextTrackId + i, "$name · ${t.name}".take(24), clips = listOf(slice(read, shift)),
            output = t.output, inputDevice = InputDevice.None, inputMode = INPUT_NONE, pan = pan,
            gain = t.gain * if (reads.size < 3) .40f else .30f,
            gainAutomation = if (profile.quiet) quietGaps(emptyList(), read, range, shift) else emptyList())
    }
    val mixed = tracks.map { strip ->
        when {
            strip.id == id -> main
            profile.room && strip.backing && strip.kind == TRACK_AUDIO && strip.effects.size < 64 &&
                strip.effects.none { it.pluginId == MAKE_ROOM_ID } ->
                strip.withShownEffects(strip.shownEffects + Effect(MAKE_ROOM_ID, listOf(3f, 2000f, -36f)))
            else -> strip
        }
    }
    return copy(tracks = mixed + layers, nextClipId = next, nextTrackId = nextTrackId + layers.size)
}
