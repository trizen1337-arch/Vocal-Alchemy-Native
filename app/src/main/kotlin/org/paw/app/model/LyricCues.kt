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

/** What became of the timing when the words changed. [unclear] are lines of the new text that kept a timing only as a
 *  guess, for whoever wrote them to say; [lost] had one and have no line any more, [lostUnclear] of them because
 *  lines were rewritten and not simply taken out. */
data class CueMatch(val cues: List<LyricCue>, val unclear: List<Int> = emptyList(), val lost: Int = 0, val lostUnclear: Int = 0)

/** The timing for a new text: see [matchCues]. */
internal fun Song.cuesFor(text: String): List<LyricCue> = if (lyricCues.isEmpty() || text == lyrics) lyricCues else matchCues(text).cues

/**
 * Finds the lines of these lyrics again in [text], wherever they are now, and takes their timing along. The order of a
 * song stays, so what was moved up past something else counts as rewritten. Of lines that come more than once, a hook
 * above all, the one with the same lines around it is meant; where two would do as well, it is unclear. A single line
 * rewritten in its place keeps its timing, and so does one that still has half of its words.
 */
internal fun Song.matchCues(text: String): CueMatch {
    if (lyricCues.isEmpty() || text == lyrics) return CueMatch(lyricCues)
    val was = lyrics.lines(); val now = text.lines()
    // Blank lines are only space between the others.
    val a = was.indices.filter { was[it].isNotBlank() }; val b = now.indices.filter { now[it].isNotBlank() }
    val old = a.map { was[it].trim() }; val new = b.map { now[it].trim() }
    val to = IntArray(old.size) { -1 }
    val sure = BooleanArray(old.size)
    // Something as long as a book: only what is around a change is looked at closely.
    var head = 0; var tail = 0
    if (old.size.toLong() * new.size > MOST_PAIRS) {
        val limit = minOf(old.size, new.size)
        while (head < limit && old[head] == new[head]) { to[head] = head; sure[head] = true; head++ }
        while (tail < limit - head && old[old.lastIndex - tail] == new[new.lastIndex - tail]) { to[old.lastIndex - tail] = new.lastIndex - tail; sure[old.lastIndex - tail] = true; tail++ }
    }
    val n = old.size - head - tail; val m = new.size - head - tail
    if (n.toLong() * m <= MOST_PAIRS) align(n, m) { i, k ->
        if (old[head + i] == new[head + k]) 8 else 0
    }.forEach { (i, k, only) -> to[head + i] = head + k; sure[head + i] = only }

    // Between those are the lines that were rewritten, taken out or put in.
    var lostUnclear = 0
    val timed = lyricCues.mapTo(HashSet()) { it.line }
    var i = 0; var k = 0
    while (i < old.size) {
        if (to[i] >= 0) { k = to[i] + 1; i++; continue }
        var end = i; while (end < old.size && to[end] < 0) end++
        val until = if (end < old.size) to[end] else new.size
        rewritten(old, i, end, new, k, until, to, sure)
        if (until > k) for (x in i until end) if (to[x] < 0 && a[x] in timed) {
            // Its place was taken by something else, or there is nothing left for it.
            if ((k until until).any { y -> (i until end).none { to[it] == y } } || (i until end).any { to[it] >= 0 && !sure[it] }) lostUnclear++
        }
        i = end
    }
    val at = a.withIndex().associate { (n, line) -> line to n }
    val cues = ArrayList<LyricCue>(); val unclear = ArrayList<Int>()
    for (cue in lyricCues) {
        val x = at[cue.line] ?: continue
        if (to[x] < 0) continue
        cues += cue.copy(line = b[to[x]])
        if (!sure[x]) unclear += b[to[x]]
    }
    return CueMatch(cues, unclear, lyricCues.size - cues.size, lostUnclear)
}

private const val MOST_PAIRS = 4_000_000L

/** The best way to lay one row of lines beside another in order, by what each pair is worth (0: never) and with
 *  lines that stay together staying together; and whether each pair is the only one that is as good. */
private inline fun align(n: Int, m: Int, worth: (Int, Int) -> Int): List<Triple<Int, Int, Boolean>> {
    if (n == 0 || m == 0) return emptyList()
    val w = m + 2
    // Up to and with this pair, and the best up to here; then the same from the other side.
    val pair = IntArray((n + 2) * w); val upTo = IntArray((n + 2) * w)
    val from = IntArray((n + 2) * w); val rest = IntArray((n + 2) * w)
    val value = IntArray((n + 2) * w)
    for (i in 1..n) for (k in 1..m) {
        val at = i * w + k; val v = worth(i - 1, k - 1); value[at] = v
        if (v > 0) pair[at] = v + maxOf(upTo[at - w - 1], if (pair[at - w - 1] > 0) pair[at - w - 1] + TOGETHER else 0)
        upTo[at] = maxOf(upTo[at - w], upTo[at - 1], pair[at])
    }
    for (i in n downTo 1) for (k in m downTo 1) {
        val at = i * w + k; val v = value[at]
        if (v > 0) from[at] = v + maxOf(rest[at + w + 1], if (from[at + w + 1] > 0) from[at + w + 1] + TOGETHER else 0)
        rest[at] = maxOf(rest[at + w], rest[at + 1], from[at])
    }
    val best = rest[w + 1]
    val out = ArrayList<Triple<Int, Int, Boolean>>()
    var sum = 0; var last = 0; var lastLine = -1
    for (i in 1..n) {
        var first = 0; var count = 0; var gets = 0
        for (k in 1..m) {
            val at = i * w + k
            if (value[at] <= 0) continue
            if (pair[at] + from[at] - value[at] == best) count++
            val next = if (lastLine == i - 1 && last == k - 1 && lastLine > 0) TOGETHER else 0
            if (first == 0 && k > last && sum + next + from[at] == best) { first = k; gets = next + value[at] }
        }
        if (first == 0) continue
        sum += gets; last = first; lastLine = i
        out += Triple(i - 1, first - 1, count == 1)
    }
    return out
}
private const val TOGETHER = 3

/** Lines [i] until [end] of the old text against [k] until [until] of the new one, none of them the same. */
private fun rewritten(old: List<String>, i: Int, end: Int, new: List<String>, k: Int, until: Int, to: IntArray, sure: BooleanArray) {
    val n = end - i; val m = until - k
    if (n == 0 || m == 0) return
    if (n.toLong() * m <= MOST_PAIRS) {
        val x = List(n) { words(old[i + it]) }; val y = List(m) { words(new[k + it]) }
        align(n, m) { p, q -> alike(x[p], y[q]) }.forEach { (p, q, _) -> to[i + p] = k + q; sure[i + p] = true }
    }
    // What has nothing in common, in the order it stands there: one for one is a line said another way.
    var p = i; var q = k
    while (p < end) {
        if (to[p] >= 0) { q = to[p] + 1; p++; continue }
        var stop = p; while (stop < end && to[stop] < 0) stop++
        val room = (if (stop < end) to[stop] else until) - q
        for (r in 0 until minOf(stop - p, room)) { to[p + r] = q + r; sure[p + r] = stop - p == 1 && room == 1 }
        p = stop
    }
}

private val WORDS = Regex("[^\\p{L}\\p{N}']+")
private fun words(line: String): List<String> = line.lowercase().split(WORDS).filter { it.isNotEmpty() }
/** How much two lines have in common, from half of their words up; else 0. */
private fun alike(a: List<String>, b: List<String>): Int {
    if (a.isEmpty() || b.isEmpty()) return 0
    val left = a.toMutableList()
    val same = b.count { left.remove(it) }
    return if (4 * same >= a.size + b.size) 200 * same / (a.size + b.size) else 0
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
