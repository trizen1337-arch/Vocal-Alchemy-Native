package org.paw.app.model

import kotlin.math.roundToLong
import org.json.JSONArray
import org.json.JSONObject

/** Line numbers include blank lines. Timing stays with audio when the tempo changes.
 *  An open end follows the next cue, or one bar for the last line. */
data class LyricCue(val line: Int, val start: Long, val end: Long = 0)

/** A half-open range of timeline frames. */
data class VocalPhrase(val start: Long, val end: Long) {
    val length: Long get() = end - start
    /** Give fast lines enough room to repeat. Only the marked words are
     *  placed on the track, even when the transport loops more audio. */
    fun loopRange(rate: Int): VocalPhrase {
        if (length >= rate) return this
        val from = (start - (rate - length) / 2).coerceIn(0L, LAST_FRAME - rate)
        return VocalPhrase(from, from + rate)
    }
}

private const val LAST_FRAME = 12L * 3600 * SAMPLE_RATE
private const val MAX_CUES = 10_000

internal fun Song.validLyricCues(): Boolean {
    if (lyricCues.isEmpty()) return true
    if (lyricCues.size > MAX_CUES) return false
    val lines = lyrics.lines()
    var line = -1
    var earliest = 0L
    for (cue in lyricCues) {
        if (cue.line <= line || lines.getOrNull(cue.line).isNullOrBlank()) return false
        if (cue.start !in earliest..(LAST_FRAME - MIN_CLIP_FRAMES)) return false
        if (cue.end != 0L && cue.end !in (cue.start + MIN_CLIP_FRAMES)..LAST_FRAME) return false
        earliest = maxOf(cue.start + MIN_CLIP_FRAMES, cue.end)
        line = cue.line
    }
    return true
}

internal fun LyricCue.toJson() = JSONArray().put(line).put(start).put(end)

internal fun JSONObject.readLyricCues(): List<LyricCue> {
    if (!has("lyricCues")) return emptyList()
    val cues = getJSONArray("lyricCues")
    require(cues.length() <= MAX_CUES)
    return List(cues.length()) { i ->
        val row = cues.getJSONArray(i)
        require(row.length() == 3)
        fun frame(n: Int): Long {
            val value = (row.get(n) as Number).toDouble()
            require(value >= 0 && value <= LAST_FRAME.toDouble() && value == value.toLong().toDouble())
            return value.toLong()
        }
        LyricCue(frame(0).toInt(), frame(1), frame(2))
    }
}

/** Keep cue positions on a rewrite of one line. Across inserts/deletes keep
 *  the unchanged prefix and suffix. Don't assign a deleted line to its neighbour. */
internal fun Song.cuesFor(text: String): List<LyricCue> {
    if (lyricCues.isEmpty() || text == lyrics) return lyricCues
    val old = lyrics.lines()
    val new = text.lines()
    val limit = minOf(old.size, new.size)
    var head = 0
    var tail = 0
    while (head < limit && old[head] == new[head]) head++
    while (tail < limit - head && old[old.lastIndex - tail] == new[new.lastIndex - tail]) tail++
    return lyricCues.mapNotNull { cue ->
        when {
            cue.line < head -> cue
            cue.line >= old.size - tail -> cue.copy(line = cue.line + new.size - old.size)
            old.size == new.size && old.size - head - tail == 1 && new[cue.line].isNotBlank() -> cue
            else -> null
        }
    }
}

internal fun Song.fourBarsFrom(start: Long): VocalPhrase? {
    val end = start + (4 * framesPerBar).roundToLong()
    return if (start >= 0 && end <= LAST_FRAME && end - start >= MIN_CLIP_FRAMES) VocalPhrase(start, end) else null
}

internal fun Song.lyricPhrases(): Map<Int, VocalPhrase> {
    val bar = framesPerBar.roundToLong().coerceAtLeast(sampleRate.toLong())
    return lyricCues.mapIndexed { i, cue ->
        val end = cue.end.takeIf { it > 0 } ?: lyricCues.getOrNull(i + 1)?.start
            ?: (cue.start + bar).coerceAtMost(LAST_FRAME)
        cue.line to VocalPhrase(cue.start, end)
    }.toMap()
}

/** Keep separate passes in the same WAV distinct. Once a selection has been
 *  laid on top, its source is still the same choice in the take list. */
internal fun Track.phraseTakes(phrase: VocalPhrase): List<Clip> {
    if (backing || kind != TRACK_AUDIO) return emptyList()
    // A split take can have two independently usable pieces with the same
    // source offset. Only suppress a slice covered by an earlier choice.
    val spans = mutableMapOf<Triple<String, Long, Float>, MutableList<VocalPhrase>>()
    return clips.filter { clip ->
        val part = clip.overlapWith(phrase)
        if (clip.isPattern || part.length < MIN_CLIP_FRAMES) return@filter false
        val key = Triple(clip.take, clip.srcStart - clip.start, clip.gain)
        val seen = spans.getOrPut(key) { mutableListOf() }
        if (seen.any { it.start <= part.start && it.end >= part.end }) return@filter false
        seen.add(part)
    }
}

internal fun Clip.overlapWith(phrase: VocalPhrase) =
    VocalPhrase(maxOf(phrase.start, start), minOf(phrase.end, end))

/** A comp is a window over an existing recording. The original stack remains
 *  intact. TimelineRenderer crossfades a new edge against the clip underneath
 *  in playback and in the mixdown. Keep user fades only at their original edge. */
internal fun Song.compPhrase(trackId: Int, clipId: Int, phrase: VocalPhrase): Track? {
    if (phrase.start < 0 || phrase.end > LAST_FRAME || phrase.length < MIN_CLIP_FRAMES) return null
    val t = track(trackId) ?: return null
    if (t.kind != TRACK_AUDIO || t.backing || t.id == MASTER_TRACK_ID) return null
    val source = t.clips.find { it.id == clipId && !it.isPattern && it.start <= phrase.start && it.end >= phrase.end } ?: return null
    val slice = source.copy(
        id = nextClipId, uid = "", start = phrase.start, length = phrase.length,
        srcStart = source.srcStart + (phrase.start - source.start),
        fadeIn = if (phrase.start == source.start) source.fadeIn else 0,
        fadeOut = if (phrase.end == source.end) source.fadeOut else 0,
    ).clampFades()
    val top = t.clips.lastOrNull { it.start < phrase.end && it.end > phrase.start }
    if (top != null && top.copy(id = slice.id, uid = "") == slice) return t
    return t.copy(clips = t.clips + slice)
}

/** The first latency-compensated pass can start before the punched line. Trim
 *  its reference, leaving the source and the preceding words alone. */
internal fun Pass.inPhrase(phrase: VocalPhrase): Pass? {
    val from = maxOf(start, phrase.start)
    val frames = minOf(start + length, phrase.end) - from
    return if (frames < MIN_CLIP_FRAMES) null else Pass(srcStart + (from - start), frames, from)
}
