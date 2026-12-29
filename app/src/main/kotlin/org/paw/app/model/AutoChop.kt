package org.paw.app.model

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow

// AutoChop's side of the song: a clip becomes the pieces between some cuts, and
// the pieces a little louder or softer. Only what a clip has always had is used
// (its window, fades and gain), so a chopped song opens in every version there
// is, and the recording itself is never touched.
//
// Cuts alone are not heard: pieces that carry on one another play as if they had
// never been cut (List<Clip>.runs), bit for bit, until one of them is moved.

/** What is done with one piece: [gainDb] on top of its clip's own level, or taken [out]. */
data class PieceEdit(val gainDb: Float = 0f, val out: Boolean = false)

/** The song after it, and the ids of the pieces the clip became, in order; null for those taken off the timeline. */
class Chopped(val song: Song, val pieces: List<Int?>)

/** The frames of the timeline where [frames] of the recording of this clip lie. */
fun Clip.onTimeline(frame: Long): Long = start + (frame - srcStart)
fun Clip.inRecording(frame: Long): Long = srcStart + (frame - start)

/** The song's own bars and beats, as frames of the recording this clip plays; [perBeat] lines to a beat. */
fun Song.gridOver(clip: Clip, perBeat: Float): BeatGrid {
    val step = framesPerSongBeat / perBeat
    return BeatGrid(clip.srcStart - clip.start.toDouble(), step, 1.0 / perBeat)
}

/** The older clips under [clip] on its track. */
fun Track.layersUnder(clip: Clip): List<Clip> = if (kind != TRACK_AUDIO) emptyList() else clips.subList(0, clips.indexOfFirst { it.id == clip.id }.coerceAtLeast(0)).filter { !it.isPattern && it.start < clip.end && clip.start < it.end }

/**
 * Cuts a clip at [cuts], frames of the timeline inside it, and does to the piece before the first, between them and
 * after the last what [edits] says (nothing, where the list is shorter).
 *
 * Everything stays where it was: no gap is closed. A piece that is taken out leaves its place empty; where older takes
 * lie under it, it stays there without sound instead, or the older take would speak up in the pause. With [under] those
 * takes are cut at the same places too, so that one can be chosen phrase by phrase. They are all kept.
 */
fun Song.chopped(trackId: Int, clipId: Int, cuts: List<Long>, edits: List<PieceEdit> = emptyList(), under: Boolean = false, fade: Long = 0, fadeAll: Boolean = false, attacks: Set<Long> = emptySet()): Chopped? {
    val track = track(trackId) ?: return null
    if (track.kind != TRACK_AUDIO) return null
    val index = track.clips.indexOfFirst { it.id == clipId }
    val clip = track.clips.getOrNull(index)?.takeIf { !it.isPattern } ?: return null
    val at = ArrayList<Long>()
    for (c in cuts.sorted()) if (c - (at.lastOrNull() ?: clip.start) >= MIN_CLIP_FRAMES && clip.end - c >= MIN_CLIP_FRAMES) at += c
    if (at.size != cuts.size && edits.isNotEmpty()) return null
    if (at.size >= MAX_PIECES) return null
    val edges = listOf(clip.start) + at + clip.end
    fun edit(i: Int) = edits.getOrNull(i) ?: PieceEdit()
    if (at.isEmpty() && edit(0) == PieceEdit()) return Chopped(this, listOf(clipId))
    val layers = track.layersUnder(clip)
    val covered = layers.isNotEmpty()
    // Where what is heard changes at a cut, an older take under it must not be let through: it gets an edge there too.
    val real = at.filterIndexed { i, _ -> edit(i) != edit(i + 1) }
    var next = nextClipId
    val ids = ArrayList<Int?>()
    fun pieces(): List<Clip> = (0 until edges.size - 1).mapNotNull { i ->
        val e = edit(i)
        val gone = e.out && !covered
        val id = when { gone -> null; ids.none { it != null } -> clip.id; else -> next++ }
        ids += id
        if (id == null) return@mapNotNull null
        val a = edges[i]; val b = edges[i + 1]
        val first = i == 0; val last = i == edges.size - 2
        // Fades beside a gap. Over an older take they would let it be heard, so there the engine's own millisecond does it.
        fun beside(other: Int) = !covered && edit(other).out || fadeAll
        val into = if (first) clip.fadeIn else if (!beside(i - 1)) 0 else if (a in attacks) min(fade, SAMPLE_RATE / 1000L) else fade
        val out = if (last) clip.fadeOut else if (!beside(i + 1)) 0 else fade
        val half = (b - a) / 2
        clip.copy(
            id = id, uid = if (id == clip.id) clip.uid else "", start = a, length = b - a, srcStart = clip.srcStart + (a - clip.start),
            fadeIn = if (first) into else min(into, half), fadeOut = if (last) out else min(out, half),
            gain = if (e.out) 0f else if (e.gainDb == 0f) clip.gain else (clip.gain * 10f.pow(e.gainDb / 20f)).coerceIn(0f, MAX_CLIP_GAIN),
        )
    }
    val top = pieces()
    val into = if (under) at else real
    val out = track.clips.flatMapIndexed { i, c ->
        when {
            i == index -> top
            c !in layers || i > index -> listOf(c)
            else -> c.cutAt(into) { next++ }
        }
    }
    val updated = track.copy(clips = out.clampFades())
    return Chopped(withTrack(updated).copy(nextClipId = next), ids)
}

/** This clip in pieces that sound as it did. */
private fun Clip.cutAt(frames: List<Long>, newId: () -> Int): List<Clip> {
    val at = ArrayList<Long>()
    for (f in frames) if (f - (at.lastOrNull() ?: start) >= MIN_CLIP_FRAMES && end - f >= MIN_CLIP_FRAMES) at += f
    if (at.isEmpty()) return listOf(this)
    val edges = listOf(start) + at + end
    return (0 until edges.size - 1).map { i ->
        copy(
            id = if (i == 0) id else newId(), uid = if (i == 0) uid else "", start = edges[i], length = edges[i + 1] - edges[i], srcStart = srcStart + (edges[i] - start),
            fadeIn = if (i == 0) fadeIn else 0, fadeOut = if (i == edges.size - 2) fadeOut else 0,
        )
    }
}

/**
 * Cuts that suit several takes of one part. A cut where the chosen take rests can be in the middle of a word of
 * another, so each is moved, by no more than [reach] seconds, to where the loudest of them is quietest. [reads] hold,
 * for every take, its curves and what to add to a frame of the timeline to get one of its recording.
 */
fun sharedCuts(cuts: List<Long>, reads: List<Pair<SoundRead, Long>>, reach: Double = 0.25): List<Long> {
    if (reads.size < 2) return cuts
    val first = reads.first().first.map
    val step = first.hop.toLong(); val steps = (reach * first.rate / step).toInt()
    val out = ArrayList<Long>()
    for ((i, c) in cuts.withIndex()) {
        val lo = maxOf((out.lastOrNull() ?: Long.MIN_VALUE / 2) + MIN_CLIP_FRAMES * 4, cuts.getOrNull(i - 1)?.let { (it + c) / 2 } ?: Long.MIN_VALUE)
        val hi = cuts.getOrNull(i + 1)?.let { (it + c) / 2 } ?: Long.MAX_VALUE
        var best = c; var low = Float.MAX_VALUE
        for (k in -steps..steps) {
            val f = c + k * step
            if (k != 0 && (f < lo || f > hi)) continue
            // As far above its own background as a take is there, against how far it gets.
            var most = 0f
            for ((r, off) in reads) {
                val h = f + off - r.map.from
                if (h < 0 || h >= r.map.hops * step) continue
                most = maxOf(most, r.above[(h / step).toInt()] / maxOf(r.span, 12f))
            }
            val x = most + 0.12f * abs(k) / steps
            if (x < low) { low = x; best = f }
        }
        out += best
    }
    return out
}
