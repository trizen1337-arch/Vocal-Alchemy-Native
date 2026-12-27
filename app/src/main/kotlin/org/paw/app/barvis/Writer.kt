package org.paw.app.barvis

import kotlin.math.roundToInt
import org.paw.app.model.BeatStyle
import org.paw.app.model.Song
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.framesPerBar
import org.paw.app.model.tune

// Barvis beside somebody who writes. Everything here is worked out on the phone,
// without a line, and nothing of what is written goes anywhere. He knows the
// beat, because it is in the song: how fast, in what key, what style, and which
// part is where. And he knows how words sound, from the same list the server
// counts rhymes with (tools/listener/rhymes.py), so both come to the same answer.

/** A stretch of the song with a name: "Hook", from which bar, for how many. */
data class SongPart(val name: String, val bar: Int, val bars: Int)

/** What the song is, as far as whoever writes to it cares. */
data class BeatFacts(
    val bpm: Int, val beatsPerBar: Int, val key: String?, val style: BeatStyle?, val parts: List<SongPart>,
) {
    /** How many syllables sit well in a bar: a voice gets out four to six in a second, and past sixteen a bar has no place left. */
    val room: IntRange get() {
        val seconds = beatsPerBar * 60f / bpm
        val most = (seconds * 6f).roundToInt().coerceIn(4, 4 * beatsPerBar)
        return (seconds * 4f).roundToInt().coerceIn(3, most - 1)..most
    }

    fun partAt(bar: Int): SongPart? = parts.lastOrNull { bar >= it.bar && bar < it.bar + it.bars }

    /** "Trap, 140 BPM, F# minor" */
    val line: String get() = listOfNotNull(style?.title, "$bpm BPM", key).joinToString(", ")
}

private val PARTS = listOf("Intro", "Verse", "Hook", "Chorus", "Bridge", "Break", "Drop", "Outro")

/** Reads the beat out of the song itself: its tempo, the key its voices are tuned to, and the names of its patterns. */
fun Song.beatFacts(): BeatFacts {
    val style = BeatStyle.entries.firstOrNull { name.startsWith(it.title + " ") }
    val bar = framesPerBar
    // Every name a pattern has where it plays; "Hook 2" is a hook.
    val named = tracks.filter { it.kind == TRACK_BEAT || it.kind == TRACK_INSTRUMENT }.flatMap { t ->
        t.clips.mapNotNull { c ->
            val called = patterns.firstOrNull { it.id == c.pattern }?.name ?: return@mapNotNull null
            val part = PARTS.firstOrNull { called.startsWith(it, ignoreCase = true) } ?: return@mapNotNull null
            SongPart(part, (c.start / bar).roundToInt(), (c.length / bar).roundToInt().coerceAtLeast(1))
        }
    }
    val parts = mutableListOf<SongPart>()
    for (p in named.distinct().sortedWith(compareBy({ it.bar }, { -it.bars }))) {
        val last = parts.lastOrNull()
        when {
            last == null || p.bar >= last.bar + last.bars -> if (last != null && last.name == p.name && p.bar == last.bar + last.bars) parts[parts.lastIndex] = last.copy(bars = last.bars + p.bars) else parts += p
            last.name == p.name && p.bar + p.bars > last.bar + last.bars -> parts[parts.lastIndex] = last.copy(bars = p.bar + p.bars - last.bar)
        }
    }
    return BeatFacts(tempoBpm.roundToInt(), beatsPerBar, tracks.firstNotNullOfOrNull { it.tune }?.keyName, style, parts)
}

/** How a word sounds: its vowels front to back, what closes the last one, and which vowel is stressed. */
data class Sounding(val vowels: String, val tail: String, val from: Int)

/** What was found for a word: those that rhyme to the end, and those that only lean on it. */
data class Rhymes(val word: String, val full: List<String>, val near: List<String>)

/** How a line sits on the beat. */
data class Fit(val syllables: Int, val bars: Int, val says: String)

class Writer(list: String) {
    private val words = ArrayList<String>(26_000)
    private val sounds = HashMap<String, Sounding>(52_000)

    init {
        for (l in list.lineSequence()) {
            val at = l.indexOf(':')
            if (at > 0) read(l.substring(at + 1))?.let { words += l.substring(0, at); sounds[l.substring(0, at)] = it }
        }
    }

    private fun read(key: String): Sounding? {
        val back = key.substringAfter('-', "0").toIntOrNull() ?: 0; val body = key.substringBefore('-')
        val vowels = body.substringBefore('.')
        return if (vowels.isEmpty()) null else Sounding(vowels, body.substringAfter('.', ""), (vowels.length - 1 - back).coerceAtLeast(0))
    }

    /** As it is looked up: "goin'" is "going". */
    fun plain(word: String): String {
        val w = word.lowercase().replace('’', '\'').filter { it in 'a'..'z' || it in '0'..'9' || it == '\'' }.trim('\'')
        return (if (w.length > 3 && w.endsWith("in") && w !in sounds) w + "g" else w).replace("'", "")
    }

    fun sound(word: String): Sounding? {
        val w = plain(word)
        sounds[w]?.let { return it }
        if (w.endsWith("s")) sounds[w.dropLast(1)]?.let { return it.copy(tail = it.tail + "s") }
        if (w.endsWith("ing")) (sounds[w.dropLast(3)] ?: sounds[w.dropLast(3) + "e"])?.let { return Sounding(it.vowels + "i", "n", it.from) }
        return guess(w)
    }

    /** By spelling, for what no list has. */
    private fun guess(w: String): Sounding? {
        if (w.any { it.isDigit() }) return null
        val runs = Regex("[aeiouy]+").findAll(w).toMutableList()
        if (runs.isEmpty()) return null
        val parts = runs.map { (SPELLED[it.value] ?: SPELLED[it.value.take(1)])!! }.toMutableList()
        if (parts.size > 1 && Regex("[^aeiouy]e$").containsMatchIn(w)) {
            parts.removeAt(parts.lastIndex); runs.removeAt(runs.lastIndex)
            parts[parts.lastIndex] = when (parts.last()) { 'A' -> 'E'; 'i' -> 'I'; 'o' -> 'O'; 'a' -> 'U'; 'e' -> 'y'; else -> parts.last() }
        }
        val end = runs.last()
        var tail = w.substring(end.range.last + 1).removeSuffix("e")
        for ((from, to) in CLOSED) tail = tail.replace(from, to)
        return Sounding(parts.joinToString(""), tail, parts.size - 1)
    }

    fun syllables(line: String): Int = line.split(BETWEEN).map(::plain).filter { it.isNotEmpty() }.sumOf { sound(it)?.vowels?.length ?: 1 }

    /** The word a line ends on, or null for an empty one. */
    fun lastWord(line: String): String? = line.split(BETWEEN).lastOrNull { plain(it).isNotEmpty() }?.let(::plain)

    /** From the stressed vowel on it is the same sound. */
    private fun full(a: Sounding, b: Sounding) = a.vowels.substring(a.from) == b.vowels.substring(b.from) && a.tail == b.tail

    /** The loose rhyme rap lives on: "path" and "match", "provided" and "hiding". As in words.js. */
    private fun leans(a: Sounding, b: Sounding): Boolean {
        if (a.vowels[a.from] != b.vowels[b.from] || a.vowels.length - a.from != b.vowels.length - b.from) return false
        if (a.vowels.length - a.from > 1) return a.vowels.last() == b.vowels.last()
        val k = kind(a.tail); val l = kind(b.tail)
        return k == l || k != "n" && k != "l" && l != "n" && l != "l" && !(k == "open" && a.tail.isEmpty() && l == "closed") && !(l == "open" && b.tail.isEmpty() && k == "closed")
    }
    private fun kind(t: String) = if (t.isEmpty() || t == "s" || t == "ts") "open" else if (t[0] == 'n' || t[0] == 'l') t.take(1) else "closed"

    /** Words that go with [word], those people know first. [not]: ends of lines around it, which are there already. */
    fun rhymes(word: String, not: Set<String> = emptySet(), most: Int = 12): Rhymes {
        val w = plain(word); val s = sound(w) ?: return Rhymes(w, emptyList(), emptyList())
        val full = ArrayList<String>(); val near = ArrayList<String>()
        for (o in words) {
            if (o == w || o in not || o.length < 2 || full.size >= most && near.size >= most) continue
            // "run" and "runs" is one word twice.
            if (o == w + "s" || w == o + "s") continue
            // Nor does a list full of "cities" and "theories" help who ends on "city".
            if (!w.endsWith("s") && o.endsWith("s") && (o.dropLast(1) in sounds || o.endsWith("ies"))) continue
            val t = sounds.getValue(o)
            if (full(s, t)) { if (full.size < most) full += o } else if (near.size < most && leans(s, t)) near += o
        }
        return Rhymes(w, full, near)
    }

    /** Whether a line has room on this beat. */
    fun fit(line: String, beat: BeatFacts): Fit? {
        val n = syllables(line)
        if (n == 0) return null
        val room = beat.room
        val bars = if (n <= room.last) 1 else (n + room.last - 1) / room.last
        val beats = if (n == 1) "1 syllable" else "$n syllables"
        return Fit(n, bars, when {
            n < room.first -> "$beats. Room for more, or for a breath"
            n <= room.last -> "$beats. Sits well in one bar"
            bars == 2 -> "$beats. Too much for one bar here: take two, or cut it to ${room.last}"
            else -> "$beats. That's $bars bars' worth. Split it"
        })
    }

    private companion object {
        val BETWEEN = Regex("[\\s\\-–—/]+")
        val SPELLED = mapOf("a" to 'A', "e" to 'e', "i" to 'i', "o" to 'o', "u" to 'a', "y" to 'y', "ee" to 'y', "ea" to 'y', "ie" to 'y', "oo" to 'U', "ou" to 'w', "ow" to 'w', "ai" to 'E', "ay" to 'E', "oa" to 'O', "ey" to 'y')
        val CLOSED = listOf(Regex("[td]+") to "t", Regex("[kgcq]+") to "k", Regex("[pb]+") to "p", Regex("[sz]+") to "s", Regex("[mn]+") to "n", Regex("[fv]+") to "f")
    }
}
