package org.paw.app.model

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

// Which segments of a recording are much louder or softer than the ones around
// them, and what little could be done about it. Only suggestions: they become
// the gain of a piece in AutoChop.kt when somebody says so. AutoLevel starts here.

data class LevelSettings(
    /** Differences up to this are how somebody performs, dB. */
    val leaveDb: Float = 4f,
    /** How much of the rest is made up for, 0 to 1. */
    val share: Float = 0.6f,
    /** Never more than this either way, dB. */
    val mostDb: Float = 6f,
)

/** One segment that is much louder or softer than its neighbours: by how much, and what to do about it, dB. */
data class LevelHint(val segment: Int, val offDb: Float, val gainDb: Float, val held: LevelHeld? = null)

/** Why a level isn't raised as far as it would be. */
enum class LevelHeld { Noise, Headroom }

/**
 * What could be done about segments that stick out. Each is held against the ones around it, not against one number for
 * the song: a soft verse stays soft and a build-up builds. Only what is far off its neighbours is brought part of the
 * way back. Nothing is raised into its own noise or up to full scale. [gain] is the clip's own level.
 */
fun levelHints(all: List<Segment>, s: LevelSettings = LevelSettings(), gain: Float = 1f): List<LevelHint> {
    val own = if (gain > 0f) 20 * log10(gain) else return emptyList()
    val heard = all.withIndex().filter { (_, g) -> g.kind == SegmentKind.Sound && g.length * g.sounding >= SAMPLE_RATE / 4 && g.loudDb > -100f }
    if (heard.size < 3) return emptyList()
    return heard.mapIndexedNotNull { n, (i, g) ->
        val near = heard.indices.filter { it != n }.sortedBy { abs(it - n) }.map { heard[it].value.loudDb }
        fun middle(l: List<Float>) = l.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2] + it[it.size / 2 - 1]) / 2 }
        // Off from the closest four and the closest eight: at the edge of a verse only one of them is.
        val off = listOf(4, 8).map { g.loudDb - middle(near.take(it)) }.minBy { abs(it) }
        val past = abs(off) - s.leaveDb
        if (past <= 0f) return@mapIndexedNotNull null
        // Between a softer and a louder neighbour it is on its way from one to the other.
        val a = heard.getOrNull(n - 1)?.value?.loudDb; val b = heard.getOrNull(n + 1)?.value?.loudDb
        if (a != null && b != null && g.loudDb > minOf(a, b) - 1f && g.loudDb < maxOf(a, b) + 1f) return@mapIndexedNotNull null
        // The first and the last have one neighbour; a step from it as small as this may be the start of something.
        if ((a == null || b == null) && abs(g.loudDb - (a ?: b ?: 0f)) <= s.leaveDb) return@mapIndexedNotNull null
        var by = ((past + s.leaveDb / 2) * s.share).coerceAtMost(s.mostDb) * if (off > 0) -1 else 1
        var held: LevelHeld? = null
        if (by > 0) {
            val room = -1f - (g.peakDb + own)
            // Its noise comes up with it: 12 dB under the voice it is still covered.
            val clean = g.loudDb - g.noiseDb - 12f
            if (clean < by) { by = clean; held = LevelHeld.Noise }
            if (room < by) { by = room; held = LevelHeld.Headroom }
        }
        by = (by * 2).roundToInt() / 2f
        if (by > 0 && by < 1f || by < 0 && by > -1f || by == 0f || by > 0 != off < 0) if (held == null) null else LevelHint(i, off, 0f, held)
        else LevelHint(i, off, by, held)
    }
}
