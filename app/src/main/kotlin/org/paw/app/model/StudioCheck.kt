package org.paw.app.model

import kotlin.math.ceil
import kotlin.math.pow

/** Private, timeline-relative evidence; not a public review or score. */
enum class StudioFindingKind { FullScaleRisk, VocalLevelDip }
data class StudioWindow(val rmsDb: Float, val peakDb: Float)
data class StudioFinding(
    val kind: StudioFindingKind, val from: Long, val to: Long,
    val measuredDb: Float, val referenceDb: Float?, val changeDb: Float,
)
data class StudioEvidence(val sampleRate: Int, val endFrame: Long, val vocals: Set<Int>, val findings: List<StudioFinding>)

/** One second windows, excluding quiet/absent groups and incomplete final
 * windows from comparisons. A local departure, not a target mix ratio. */
fun studioFindings(rate: Int, end: Long, vocal: List<StudioWindow>, rest: List<StudioWindow>, master: List<StudioWindow>): List<StudioFinding> {
    require(rate > 0 && end > 0)
    val count = ceil(end.toDouble() / rate).toInt()
    require(vocal.size == count && rest.size == count && master.size == count)
    require((vocal + rest + master).all { it.rmsDb.isFinite() && it.peakDb.isFinite() })
    val out = mutableListOf<StudioFinding>()
    fun runs(n: Int, yes: (Int) -> Boolean, add: (Int, Int) -> Unit) {
        var i = 0
        while (i < n) {
            if (!yes(i)) { i++; continue }
            val a = i++
            while (i < n && yes(i)) i++
            add(a, i)
        }
    }
    runs(count, { master[it].peakDb >= 0f }) { a, b ->
        val peak = master.subList(a, b).maxOf { it.peakDb }
        out += StudioFinding(StudioFindingKind.FullScaleRisk, a.toLong() * rate, minOf(end, b.toLong() * rate), peak, 0f, -(peak + 1f))
    }
    val complete = (end / rate).toInt()
    val ratios = (0 until complete).map { i ->
        if (vocal[i].rmsDb >= -45f && rest[i].rmsDb >= -45f) vocal[i].rmsDb - rest[i].rmsDb else null
    }
    val sorted = ratios.filterNotNull().sorted()
    if (sorted.size >= 8) {
        val median = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2f
        runs(complete, { i -> ratios[i]?.let { it <= median - 6f } == true }) { a, b ->
            // A sustained dip with at least five other active reference windows.
            if (b - a >= 2 && sorted.size - (b - a) >= 5) {
                val low = ratios.subList(a, b).filterNotNull().average().toFloat()
                out += StudioFinding(StudioFindingKind.VocalLevelDip, a.toLong() * rate, b.toLong() * rate, low, median, 2f)
            }
        }
    }
    return out.sortedWith(compareBy<StudioFinding> { it.kind.ordinal }.thenBy { it.from }).take(20)
}

/** Same existing fader/automation representation; 100 ms ramps inside the
 * finding, never rewrite a pre-existing gain lane. */
fun studioSuggestion(song: Song, vocals: Set<Int>, finding: StudioFinding): Song? {
    if (finding.from < 0 || finding.to > song.endFrame || finding.to <= finding.from) return null
    val factor = 10f.pow(finding.changeDb / 20f)
    if (!factor.isFinite() || factor <= 0f) return null
    return when (finding.kind) {
        StudioFindingKind.FullScaleRisk -> {
            val gain = song.master.gain * factor
            if (gain <= 0f || gain >= song.master.gain) null else song.copy(master = song.master.copy(gain = gain))
        }
        StudioFindingKind.VocalLevelDip -> {
            val tracks = song.tracks.filter { it.id in vocals }
            if (tracks.isEmpty() || tracks.size != vocals.size || tracks.any { it.gainAutomation.isNotEmpty() || it.gain * factor > 2f }) return null
            val ramp = (song.sampleRate / 10).toLong()
            if (finding.to - finding.from <= ramp * 2 || finding.to > Int.MAX_VALUE.toLong()) return null
            // Automation values are a multiplier on the strip fader.
            val lane = listOf(MixPoint(finding.from, 1f), MixPoint(finding.from + ramp, factor),
                MixPoint(finding.to - ramp, factor), MixPoint(finding.to, 1f))
            song.copy(tracks = song.tracks.map { if (it.id in vocals) it.copy(gainAutomation = lane) else it })
        }
    }
}
