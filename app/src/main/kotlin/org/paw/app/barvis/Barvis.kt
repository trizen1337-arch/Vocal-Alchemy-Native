package org.paw.app.barvis

// "Let's go to the DAW and drop some bars", "pull up B£NT$", "my voice is
// behind the beat": what somebody types or says, and what is to be done about
// it. On the phone, with nothing sent anywhere. It does what it understood or
// says that it didn't; it never guesses at something that can't be undone.

/** One thing to do. [slot] is who, what or how much, as it was written. */
data class Step(val act: Act, val slot: String = "")

sealed interface Heard {
    /** One after the other; usually one. */
    data class Do(val steps: List<Step>) : Heard
    /** It could be any of these: they are asked which. Each is a [Do] or an [Explain]. */
    data class Which(val any: List<Heard>) : Heard
    data class Explain(val how: HowTo) : Heard
    /** Not in Deivox, or not for Barvis. [what] when it is one that has an answer of its own. */
    data class No(val what: Cannot?) : Heard
    /** Not understood. [near] is what it might have been, to be tapped, never to be done. */
    data class Lost(val near: List<Step>) : Heard
}

/** What was scored for a line, best first. */
class Guess(val id: String, val score: Float, val slot: String)

/** [ear] is the trained part; without it the cues are on their own, and hear less. */
class Barvis(private val ear: SmallEar? = null, internal val hasVst: () -> Boolean = { false }) {
    private class Entry(val id: String, val act: Act?, val how: HowTo?, val cannot: Cannot?, val cues: List<Pair<Cue, Boolean>>)

    private val entries: List<Entry> =
        Act.entries.map { a -> Entry(a.id, a, null, null, a.cues.map { Cue(it, MACROS) to false }) } +
            HowTo.entries.map { h -> Entry("how:" + h.id, null, h, null, h.cues.map { Cue(it.removePrefix("!"), MACROS) to it.startsWith("!") }) } +
            Cannot.entries.map { c -> Entry("cant:" + c.name, null, null, c, c.cues.map { Cue(it, MACROS) to false }) }

    private val reader = Reader(HashMap<String, Int>().also { m -> for (e in entries) for ((c, _) in e.cues) for (w in c.words) if (w.length > 2) m[w] = (m[w] ?: 0) + 1; for (w in TRACK_WORDS) m[w] = (m[w] ?: 0) + 5 })

    internal fun tokens(line: String): List<Tok> = reader.read(line)

    /** What the cues alone make of it, best first. */
    internal fun cued(line: String, where: Where, names: Collection<String> = emptyList(), ts: List<Tok> = reader.read(line)): List<Guess> {
        if (ts.isEmpty()) return emptyList()
        val has = ts.mapTo(HashSet()) { it.w }
        val asked = asked(ts)
        val out = ArrayList<Guess>()
        for (e in entries) {
            var best = -9f; var slot = ""
            for ((cue, problem) in e.cues) {
                val m = cue.match(ts, has, line, TRACK_WORDS) ?: continue
                val s = m.score + when {
                    e.how != null -> if (asked == Asked.How) 1.2f else if (asked == Asked.What) 0.45f else if (problem && ts.size > 3) 0.1f else -1.0f
                    e.cannot != null -> if (asked == Asked.How) -0.5f else 0.1f
                    else -> (if (asked == Asked.How) -1.2f else 0f) + fits(e.act!!, where)
                }
                if (s > best) { best = s; slot = m.slot }
            }
            if (best > 0f) out += Guess(e.id, best, slot)
        }
        known(line, ts, names)?.let { out += Guess(Act.Person.id, 1.6f, it) }
        return out.sortedByDescending { it.score }
    }

    /** A name out of [names] and hardly anything else. */
    private fun known(line: String, ts: List<Tok>, names: Collection<String>): String? {
        if (names.isEmpty()) return null
        val said = plainName(ts.filter { !it.filler }.joinToString("") { line.substring(it.from, it.to) })
        val whole = plainName(line)
        return names.firstOrNull { n -> plainName(n).let { it.length >= 3 && (it == said || it == whole) } }
    }

    private enum class Asked { How, What, No }

    /** Whether it is a question about how something works, or an order. */
    private fun asked(ts: List<Tok>): Asked {
        val w = ts.map { it.w }.dropWhile { it in LEAD }
        val s = " " + w.joinToString(" ") + " "
        return when {
            HOW.any { s.contains(" $it ") } -> Asked.How
            WHAT.any { s.startsWith(" $it ") } -> Asked.What
            else -> Asked.No
        }
    }

    /** What belongs to a song is meant in a song, and the other way round. */
    private fun fits(a: Act, where: Where): Float = when {
        a.inSong && where == Where.App -> -0.55f
        !a.inSong && where == Where.Song && a in ELSEWHERE -> -0.6f
        !a.inSong && where == Where.Song -> -0.15f
        else -> 0.1f
    }

    /** Everything the line could mean, best first: what the cues say and what the trained part thinks, added up. */
    fun guesses(line: String, where: Where, names: Collection<String> = emptyList()): List<Guess> {
        val ts = reader.read(line)
        if (ts.isEmpty()) return emptyList()
        val cued = cued(line, where, names, ts)
        if (ear == null) return cued.map { it.filled(ts, line) }
        val seen = HashSet<String>()
        val all = ArrayList<Guess>()
        val weighed = ear.weigh(Pieces.of(ts, line, where))
        for (g in cued) {
            val group = if (g.id.startsWith("cant")) "cant" else g.id
            if (seen.add(group)) all += Guess(g.id, minOf(g.score, MOST) + EAR * (weighed[group] ?: 0f), g.slot)
        }
        for ((id, p) in weighed) if (id !in seen && p > 0.05f) all += Guess(id, EAR * p, "")
        return all.sortedByDescending { it.score }.map { it.filled(ts, line) }
    }

    private fun Guess.filled(ts: List<Tok>, line: String): Guess = Act.byId[id]?.let { Guess(id, score, slotOf(it, slot, ts, line, reader)) } ?: this

    fun hear(line: String, where: Where, names: Collection<String> = emptyList()): Heard {
        if (where == Where.Song && !AND_THEN.containsMatchIn(line)) {
            explicitMix(line)?.let { return Heard.Do(listOf(it)) }
        }
        val heard = listen(line, where, names)
        if (where == Where.App || reader.read(line).any { it.w in ANEW }) return heard
        // "Let's record" with a song open is that song, not another one.
        fun here(h: Heard): Heard = when (h) {
            is Heard.Do -> Heard.Do(h.steps.map { if (it.act == Act.NewSong) Step(Act.Record, "") else it }.distinct())
            is Heard.Which -> h.any.map(::here).distinct().let { if (it.size == 1) it[0] else Heard.Which(it) }
            is Heard.Lost -> Heard.Lost(h.near.map { if (it.act == Act.NewSong) Step(Act.Record, "") else it }.distinct())
            else -> h
        }
        return here(heard)
    }

    private fun listen(line: String, where: Where, names: Collection<String>): Heard {
        val ts = reader.read(line)
        // What stands on a button is what it is called: nothing to guess there.
        CALLED[called(line)]?.firstOrNull { if (where == Where.App) !it.inSong else it.inSong || it !in ELSEWHERE }?.let { return Heard.Do(listOf(Step(it, slotOf(it, "", ts, line, reader)))) }
        // Somebody they know, called by a name that means nothing else.
        known(line, ts, names)?.takeIf { ts.any { t -> t.fixed || !reader.knows(t.w) } }?.let { return Heard.Do(listOf(Step(Act.Person, it))) }
        val all = guesses(line, where, names)
        val top = all.firstOrNull() ?: return Heard.Lost(emptyList())
        // In a message or a wish an "and" is part of it.
        if (top.id !in ONE_PIECE) parts(line, where)?.let { return Heard.Do(it) }
        if (top.id == NONE || top.score < if (ear == null) MAYBE else HEARD) return Heard.Lost(all.mapNotNull { g -> Act.byId[g.id]?.let { Step(it, g.slot) } }.take(3))
        val next = all.getOrNull(1)
        val sure = ear == null || top.score >= SURE && (next == null || top.score - next.score >= APART)
        if (sure) return named(top)
        // Two that are close: which one is theirs to say. Up to three, "none" and "can't" left out.
        val near = all.filter { it.id != NONE && !it.id.startsWith("cant") && it.score > NEAR }.take(3).map(::named)
        return if (near.size < 2) named(top) else Heard.Which(near)
    }

    private fun named(g: Guess): Heard = when {
        g.id.startsWith("how:") -> Heard.Explain(HOW_BY_ID.getValue(g.id))
        g.id.startsWith("cant") -> Heard.No(Cannot.entries.firstOrNull { "cant:" + it.name == g.id })
        else -> Act.byId[g.id]?.let { Heard.Do(listOf(Step(it, g.slot))) } ?: Heard.Lost(emptyList())
    }

    /** "Open the mixer and turn the voice up": two things, if both halves stand on their own. */
    private fun parts(line: String, where: Where): List<Step>? {
        val halves = line.split(AND_THEN).map { it.trim() }.filter { it.isNotEmpty() }
        if (halves.size !in 2..4) return null
        var at = where
        val steps = ArrayList<Step>()
        for (h in halves) {
            val literal = if (at == Where.Song) explicitMix(h) else null
            if (literal != null) { steps += literal; continue }
            val g = guesses(h, at).firstOrNull() ?: return null
            val a = Act.byId[g.id]?.takeIf { it.kind != Kind.Yours } ?: return null
            if (g.score < if (ear == null) 1.25f else 2.6f) return null
            steps += Step(a, g.slot)
            if (a in OPENS_SONG) at = Where.Song
        }
        // The studio, and in it a recording, is one thing: a new song.
        val out = ArrayList<Step>()
        for (s in steps) {
            val last = out.lastOrNull()
            if (last != null && last.act == s.act && (s.slot.isEmpty() || s.slot == last.slot)) continue
            if (last?.act == Act.Studio && s.act in OPENS_SONG) out.removeAt(out.lastIndex)
            if (last?.act == Act.NewSong && s.act in setOf(Act.Record, Act.NewSong)) continue
            // "Chop it on the beat and put it on the pads" is one page, and how to cut is in the whole line.
            if (last?.act == Act.Chop && s.act == Act.ToPads) { out[out.lastIndex] = Step(s.act, slotOf(s.act, "", reader.read(line), line, reader)); continue }
            out += s
        }
        return out.takeIf { it.size > 1 || steps.size > 1 && it.size == 1 && it[0].act in setOf(Act.NewSong, Act.ToPads) }
    }

    companion object {
        /** How much the trained part counts for, and how much a cue can at most. Set on 191 lines kept for it; see docs/barvis.md. */
        private const val EAR = 3f
        private const val MOST = 3.5f
        /** Heard at all; sure enough; and clear of the next best. */
        private const val HEARD = 1.0f
        private const val SURE = 1.2f
        private const val APART = 0.8f
        private const val NEAR = 0.3f
        /** The same without the trained part. */
        private const val MAYBE = 0.75f
        private const val NONE = "none"
        private val AND_THEN = Regex(",|\\band then\\b|\\bthen\\b|\\band\\b|\\bn\\b|\\bafter that\\b|\\bplus\\b", RegexOption.IGNORE_CASE)
        private val HOW_BY_ID = HowTo.entries.associateBy { "how:" + it.id }
        private val ONE_PIECE = setOf(Act.SendMessage, Act.SaySound, Act.MixForMe, Act.Chat, Act.Judge, Act.NewCollab, Act.CreditsPage, Act.Discover).map { it.id }.toSet()
        private val OPENS_SONG = setOf(Act.NewSong, Act.OpenSong, Act.Write)
        /** Words with another meaning in a song, where the song's is meant. */
        private val ELSEWHERE = setOf(Act.MusicPlay, Act.MusicPause, Act.MusicNext, Act.NewSong, Act.Search, Act.Judge, Act.Write, Act.Beats, Act.DeletePost, Act.Settings, Act.Studio)
        /** Another song is meant, also with one open. */
        private val ANEW = setOf("new", "fresh", "another", "brand_new", "blank", "empty", "over", "scrap", "different", "song", "songs", "project", "session")
        /** The names on the buttons, for whoever says just that. "That song" and "them" are no names. */
        private val CALLED: Map<String, List<Act>> by lazy { Act.entries.filter { it !in setOf(Act.OpenSong, Act.Chat, Act.Person, Act.SendMessage, Act.SaySound, Act.Follow) }.groupBy { called(it.title) } + ("chat" to listOf(Act.Chats)) }
        private val ASKING = Regex("^(can|could|would|will) (you|u|i|we) (please |just )?(?=(open|see|show|go|get|bring|pull|take|have|check)\\b)|^(please|just|barvis|yo|hey|ok|okay) ")
        private val OPENING = Regex("^(open up|open|go to|go into|go|show me|show|take me to|get me to|get to|bring up|pull up|see|check out|check|have) ")
        private val POINTING = Regex("\\b(the|a|an|my|your|please) |( please| page| screen)$")
        private fun called(line: String): String {
            var s = line.lowercase().replace('’', '\'').replace(Regex("[^a-z0-9' -]"), " ").replace(Regex("\\s+"), " ").trim()
            repeat(2) { s = s.replace(ASKING, "").trim() }
            return s.replace(OPENING, "").replace(POINTING, "").replace(POINTING, "").trim()
        }
        private val LEAD = setOf("yo", "um", "uh", "so", "hey", "ok", "okay", "barvis", "please", "bro", "and", "but", "well", "hi", "like", "wait", "man")
        private val HOW = listOf("how do", "how does", "how to", "how can", "how could", "how would", "how should", "how come", "how you", "how i", "how we", "how it", "why", "what does", "what do", "what happens", "what are", "what is the difference", "way to", "figure out", "possible to", "explain", "teach me", "tutorial", "confused", "dont understand", "do not understand", "not understand", "no idea how", "dont know how", "do not know how", "not know how", "help me with", "what if", "supposed to", "where do i", "where can i", "where do", "do you have to", "does it", "does this", "does that", "do i need", "do i have to", "is it possible", "am i able", "how long", "how much", "how many", "how loud", "how often", "can people", "can someone", "can other", "can he", "can she", "can they", "can my", "is there a way", "will it", "how fast", "how 2", "am i doing wrong", "show me how", "tell me how", "how")
        private val WHAT = listOf("what", "who", "when", "where", "which", "is", "can i", "can", "does", "do", "are", "will", "am i", "if")
    }
}
