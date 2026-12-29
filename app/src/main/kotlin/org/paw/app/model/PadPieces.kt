package org.paw.app.model

import kotlin.math.min

// Pieces of a recording on their way to the pads of a beat track: what
// AutoChop found, or the clips a recording was already cut into. A pad plays a
// slice of the recording itself, as it always did (Sample), so nothing is
// copied, nothing new is saved in a song, and the clips on the timeline stay.

/** Pads a beat track has room for. */
const val MAX_PADS = 32

/** The longest sound a pad holds. */
const val MAX_PAD_FRAMES = 30L * SAMPLE_RATE

/** Pads play from memory, so a song's own recordings on them may not come to more than this: about 90 MB. */
const val MAX_PADS_FRAMES = 240L * SAMPLE_RATE

/** As much as a project file allows a pad. */
const val MAX_PAD_GAIN = 64f

/** The shortest fades a slice out of the middle of a sound gets. Without any, it begins and ends with a click. */
private const val SOFT_IN_MS = 1f
private const val SOFT_OUT_MS = 5f

/** One piece as a pad would get it. [sound] has no id yet. */
class PadPiece(
    val sound: Sample,
    /** Where it lies in the song. */
    val start: Long,
    /** Its own length, which can be more than a pad holds. */
    val length: Long,
    /** Only the room is heard in it, or next to nothing. */
    val kind: SegmentKind = SegmentKind.Sound,
) {
    val tooLong: Boolean get() = length > sound.length
}

private fun ms(frames: Long): Float = frames * 1000f / SAMPLE_RATE

/** "Vocals 3": the number stays whole however long the name is. */
private fun numbered(name: String, n: Int): String = " $n".let { name.trim().ifEmpty { "Piece" }.take(24 - it.length).trimEnd() + it }

private fun soundOf(clip: Clip, from: Long, to: Long, name: String, fadeIn: Float, fadeOut: Float): Sample {
    val length = min(to - from, MAX_PAD_FRAMES)
    val half = ms(length) / 2
    return Sample(
        id = 0, name = name, take = clip.take, srcStart = clip.srcStart + (from - clip.start), length = length,
        gain = clip.gain.coerceIn(0f, MAX_PAD_GAIN), fadeIn = min(fadeIn, half), fadeOut = min(if (to - from > length) SOFT_OUT_MS else fadeOut, half),
    )
}

/**
 * What lies between [cuts] of [clip], frames of the timeline, as sounds for pads, the first one first. Each has the
 * clip's level. The outer edges keep the clip's own fades. At a cut there is a fade of [fadeMs], but only a
 * millisecond before something that is struck, or it would lose its start.
 */
fun padPieces(clip: Clip, cuts: List<Long>, attacks: Set<Long>, kinds: List<SegmentKind>, name: String, fadeMs: Int): List<PadPiece> {
    val edges = listOf(clip.start) + cuts + clip.end
    return (0 until edges.size - 1).map { i ->
        val a = edges[i]; val b = edges[i + 1]
        val into = if (a in attacks) SOFT_IN_MS else maxOf(fadeMs.toFloat(), SOFT_IN_MS)
        val out = maxOf(fadeMs.toFloat(), SOFT_OUT_MS)
        PadPiece(
            soundOf(clip, a, b, numbered(name, i + 1), if (i == 0) maxOf(ms(clip.fadeIn), SOFT_IN_MS) else into, if (i == edges.size - 2) maxOf(ms(clip.fadeOut), SOFT_OUT_MS) else out),
            start = a, length = b - a, kind = kinds.getOrElse(i) { SegmentKind.Sound },
        )
    }
}

/** The clips on this track that play the same recording as [clipId], in the order they stand in: what is left of a
 *  chopped one, with the levels and fades each has by now. A piece that was copied counts once. */
fun Track.cutPieces(clipId: Int): List<PadPiece> {
    if (kind != TRACK_AUDIO) return emptyList()
    val take = clips.find { it.id == clipId && !it.isPattern }?.take ?: return emptyList()
    // One made silent over an older take is there for the timeline's sake only.
    return clips.filter { !it.isPattern && it.take == take && it.gain > 0f }.sortedBy { it.start }.distinctBy { it.srcStart to it.length }.mapIndexed { i, c ->
        PadPiece(soundOf(c, c.start, c.end, numbered(name, i + 1), maxOf(ms(c.fadeIn), SOFT_IN_MS), maxOf(ms(c.fadeOut), SOFT_OUT_MS)), c.start, c.length)
    }
}

/** What becomes of sounds that go to pads. */
class PadFill(
    /** The pads afterwards, and the ids of those that got a sound, in the order of the sounds. */
    val pads: List<Sample>, val got: List<Int>,
    /** How many of [got] were there before. */
    val replaced: Int,
    /** How many of the sounds found no pad, and whether it was for want of memory. */
    val left: Int, val heavy: Boolean, val nextId: Int,
)

/**
 * Puts [sounds] on these pads in their order: first in the place of those in [over], as they stand, then on free ones
 * behind the last. A pad that is replaced keeps its place and its steps; its old sound and settings go. What doesn't
 * fit is left off, always from the end. [elsewhere] is what the song's other pads hold of its recordings, in frames.
 */
fun List<Sample>.filledWith(sounds: List<Sample>, over: Set<Int>, nextId: Int, elsewhere: Long = 0): PadFill {
    val places = filter { it.id in over }
    val room = places.size + (MAX_PADS - size).coerceAtLeast(0)
    var held = elsewhere + filterNot { it.take.startsWith(KIT_PREFIX) }.sumOf { it.length }
    var fit = 0
    while (fit < minOf(sounds.size, room)) {
        val was = places.getOrNull(fit)?.takeUnless { it.take.startsWith(KIT_PREFIX) }?.length ?: 0
        if (held - was + sounds[fit].length > MAX_PADS_FRAMES) break
        held += sounds[fit].length - was
        fit++
    }
    val pads = toMutableList()
    val got = ArrayList<Int>()
    var next = nextId
    for ((i, s) in sounds.take(fit).withIndex()) {
        val was = places.getOrNull(i)
        val pad = s.copy(id = was?.id ?: next++, place = -1, uid = was?.uid ?: "")
        if (was != null) pads[indexOfFirst { it.id == was.id }] = pad else pads += pad
        got += pad.id
    }
    return PadFill(pads, got, minOf(fit, places.size), sounds.size - fit, fit < minOf(sounds.size, room), next)
}

/** Frames of the song's own recordings on pads, but for those of [trackId]. */
fun Song.padFrames(trackId: Int?): Long = tracks.filter { it.kind == TRACK_BEAT && it.id != trackId }.sumOf { t -> t.samples.filterNot { it.take.startsWith(KIT_PREFIX) }.sumOf { it.length } }
