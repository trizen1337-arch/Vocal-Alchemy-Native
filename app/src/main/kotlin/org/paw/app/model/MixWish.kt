package org.paw.app.model

// "Voice up, softer hats, more space": what somebody would like of the mix, in
// their own words. Nothing leaves the phone, and nothing is guessed at: what
// was understood is shown, and so is what wasn't.

data class MixWish(
    /** In dB, on top of where each would go. */
    val nudge: Map<MixRole, Float> = emptyMap(),
    /** Not to be touched. */
    val hold: Set<MixRole> = emptySet(),
    /** How far to the sides, against the usual. */
    val width: Float = 1f,
    /** Room around the voices, -2..2. */
    val space: Int = 0,
    /** More room for the words in the beat, in dB. */
    val clear: Float = 0f,
    /** What was understood, in the app's words, and what it takes to do it: any of these. */
    val heard: List<Pair<String, List<MixRole>>> = emptyList(),
    /** What wasn't. */
    val lost: List<String> = emptyList(),
) {
    fun of(role: MixRole): Float = nudge[role] ?: 0f

    /** What can be done in a song with these [roles], and what has no track of its own there. */
    fun sorted(roles: Collection<MixRole>): Pair<List<String>, List<String>> =
        heard.partition { (_, any) -> any.isEmpty() || any.any { it in roles } }.let { (can, cant) -> can.map { it.first } to cant.map { it.first.substringBefore(" up ").substringBefore(" down ").substringBefore(" left ").lowercase() }.distinct() }
}

private class Target(val title: String, val roles: List<MixRole>, vararg val words: String)

private val DRUMS = listOf(MixRole.Drums, MixRole.Kick, MixRole.Snare, MixRole.Hats)
private val VOICES = MixRole.entries.filter { it.voice }
private val ALL_MUSIC = MixRole.entries.filter { it.music }

/** Longer ones first, so that the "lead synth" is no lead and the "vocal chops" no vocal. */
private val TARGETS = listOf(
    Target("Melody", listOf(MixRole.Melody), "lead synth", "lead guitar", "vocal chop", "melod", "piano", "keys", "guitar", "synth", "pads", "pad", "strings", "sample", "horn", "chords", "bells", "flute", "organ"),
    Target("Ad-libs", listOf(MixRole.AdLib), "ad lib", "adlib"),
    Target("Doubles", listOf(MixRole.Double), "double", "dubs", "dub", "stacks"),
    Target("Harmonies", listOf(MixRole.Harmony), "backing vocal", "background vocal", "backing vox", "harmon", "backing", "choir"),
    Target("Kick", listOf(MixRole.Kick), "bass drum", "kick"),
    Target("Snare", listOf(MixRole.Snare), "snare", "clap"),
    Target("Hats", listOf(MixRole.Hats), "hi hat", "hihat", "hats", "hat", "cymbal", "shaker", "percussion"),
    Target("Bass", listOf(MixRole.Bass), "low end", "808s", "808", "bass", "lows", "sub"),
    Target("Drums", DRUMS, "drum"),
    Target("Sounds", listOf(MixRole.Sounds), "sound effect", "effects", "fx", "riser"),
    Target("Voice", listOf(MixRole.Lead), "lead vocal", "vocal", "voice", "vox", "lead", "words", "lyrics", "singer", "singing", "rapper", "rapping", "my rap", "bars", "me"),
    Target("Beat", ALL_MUSIC, "whole beat", "beat", "instrumental", "music", "instruments", "track"),
)

private val UP = listOf("too quiet", "too low", "too soft", "cant hear", "can not hear", "hard to hear", "gets lost", "is lost", "buried", "louder", "loud", "up front", "upfront", "forward", "in front", "turn up", "raise",
    "boost", "bring out", "stand out", "stands out", "bigger", "stronger", "heavier", "heavy", "more", "higher", "push", "up", "harder")
private val DOWN = listOf("too loud", "too much", "too high", "too big", "not so loud", "not as loud", "less loud", "quieter", "quiet", "softer", "soft", "lower", "turn down", "behind", "further back", "farther back", "back",
    "bury", "tuck", "duck", "smaller", "reduce", "less", "down", "calmer", "low")
private val NOT = listOf("dont", "do not", "not", "without", "never", "no")
private val HOLD = listOf("dont touch", "do not touch", "leave", "dont change", "do not change")
private val AS_IS = listOf("as it is", "as they are", "as is", "the same", "where it is", "where they are", "alone")
private val LITTLE = listOf("a little", "a bit", "slightly", "a touch", "a tad", "bit")
private val LOTS = listOf("a lot", "much", "way", "really", "very", "super", "far", "tons", "loads")

private val WIDE = listOf("wide", "wider", "widen", "width", "stereo", "spread", "sides")
private val NARROW = listOf("narrow", "mono", "center", "centre", "in the middle")
private val SPACE_WORDS = listOf("space", "spacious", "depth", "deep", "reverb", "echo", "wet", "atmospher", "roomy", "distant", "dream", "airy")
private val DRY = listOf("dry", "drier", "dryer", "intimate", "close up")
private val CLEAR = listOf("clear", "clarity", "understand", "crisp", "cut through", "room for")
private val PUNCH = listOf("punch", "hit harder", "hits harder", "knock", "slap", "bang", "bounce")
private val MANNERS = setOf("please", "make", "it", "the", "a", "an", "and", "i", "want", "would", "like", "with", "my", "bit", "to", "of", "in", "on", "mix", "song", "sound", "so", "that", "is", "are", "be", "some", "little", "can", "you", "for", "this", "give", "let", "all", "not", "too", "much", "but", "keep", "have", "need")

// Short ones only as words of their own: "me" is in "melody", "up" in "upper".
private fun String.has(words: List<String>): String? = words.firstOrNull { w ->
    if (w.length > 4) startsWith(w) || contains(" $w") else Regex("(^| )${Regex.escape(w)}( |$)").containsMatchIn(this)
}

fun readWish(text: String): MixWish {
    val nudge = HashMap<MixRole, Float>()
    val hold = HashSet<MixRole>()
    var width = 1f; var space = 0; var clear = 0f
    val heard = ArrayList<Pair<String, List<MixRole>>>(); val lost = ArrayList<String>()
    fun say(s: String, of: List<MixRole> = emptyList()) { if (heard.none { it.first == s }) heard += s to of }

    val plain = text.lowercase().replace("’", "'").replace("'", "").replace(Regex("hi[- ]?hat"), "hihat").replace("ad-lib", "ad lib")
    val clauses = plain.split(Regex("[,.;:!?\\n&]+|\\b(?:and|but|then|while|plus|also|with)\\b")).map { it.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim() }.filter { it.isNotEmpty() }

    var last = 0f  // which way the clause before went
    val waiting = ArrayList<Target>()  // "voice and snare up": the voice has to wait for the "up"
    fun turn(t: Target, db: Float) {
        // The beat down is the voice up: the song is as loud either way.
        if (t.roles === ALL_MUSIC) nudge[MixRole.Lead] = ((nudge[MixRole.Lead] ?: 0f) - db).coerceIn(-9f, 9f)
        else for (r in t.roles) nudge[r] = ((nudge[r] ?: 0f) + db).coerceIn(-9f, 9f)
        say("${t.title} ${if (db > 0) "up" else "down"} %.0f dB".format(kotlin.math.abs(db)), if (t.roles === ALL_MUSIC) listOf(MixRole.Lead) else t.roles)
    }
    for (c in clauses) {
        val size = if (c.has(LOTS) != null) 5f else if (c.has(LITTLE) != null) 2f else 3f
        // What is named is taken out as it is found: the "bass drum" is no bass.
        var rest = c
        val named = ArrayList<Target>()
        val spots = TARGETS.flatMap { t -> t.words.map { it to t } }.sortedByDescending { it.first.length }
        for ((w, t) in spots) {
            val at = Regex("(^| )${Regex.escape(w)}${if (w.length <= 4) "s?( |$)" else ""}").find(rest) ?: continue
            if (t !in named) named += t
            rest = rest.removeRange(at.range.first, minOf(rest.length, at.range.first + at.value.trimEnd().length)).let { if (it.startsWith(" ")) it else " $it" }
        }
        rest = rest.trim()
        val down = c.has(DOWN); val up = c.has(UP)
        val not = c.has(NOT) != null && down !in listOf("not so loud", "not as loud")
        var way = when {
            // "Too loud" has a "loud" in it: the longer one was meant.
            down != null && (up == null || down.length > up.length) -> -1f
            up != null -> 1f
            else -> 0f
        }
        if (not && way != 0f) way = -way
        val less = c.has(listOf("less", "no", "without", "not", "dont")) != null || way < 0f
        var got = false
        val clearly = c.has(CLEAR) != null

        if ((c.has(HOLD) != null || (c.has(listOf("keep")) != null && c.has(AS_IS) != null)) && named.isNotEmpty() && way == 0f && !clearly) {
            for (t in named) { hold += t.roles; say("${t.title} left alone", t.roles) }
            waiting.clear(); continue
        }
        if (c.has(NARROW) != null || (c.has(WIDE) != null && less)) { width = 0.4f; say("Narrower"); got = true }
        else if (c.has(WIDE) != null) { width = if (size > 3f) 1.8f else 1.4f; say("Wider"); got = true }
        if (c.has(DRY) != null || (c.has(SPACE_WORDS) != null && less)) { space = (space - 1).coerceAtLeast(-2); say("Drier", VOICES); got = true }
        else if (c.has(SPACE_WORDS) != null) { space = (space + if (size > 3f) 2 else 1).coerceAtMost(2); say("More space", VOICES); got = true }
        if (c.has(PUNCH) != null && named.none { it.roles[0].voice }) { val d = Target("Kick and snare", listOf(MixRole.Kick, MixRole.Snare, MixRole.Drums)); turn(d, if (less) -2f else 2f); got = true }
        if (clearly && !less) {
            if (named.isEmpty() || named.any { it.roles[0] == MixRole.Lead }) { clear = 2f; say("More room for the words", listOf(MixRole.Lead)) } else { (waiting + named).distinct().forEach { turn(it, 2f) }; waiting.clear() }
            got = true
        }
        if (!got || (way != 0f && named.isNotEmpty() && c.has(SPACE_WORDS) == null && c.has(WIDE) == null && !clearly && c.has(PUNCH) == null)) {
            if (named.isNotEmpty()) {
                if (way == 0f && last != 0f) way = last
                if (way != 0f) { (waiting + named).distinct().forEach { turn(it, way * size) }; waiting.clear(); got = true } else { waiting += named; got = true }
            } else if (way != 0f && waiting.isNotEmpty()) { waiting.distinct().forEach { turn(it, way * size) }; waiting.clear(); got = true }
        }
        if (way != 0f) last = way
        if (!got && c.split(" ").any { it !in MANNERS }) lost += c
    }
    for (t in waiting) lost += t.title.lowercase()
    return MixWish(nudge.filterValues { it != 0f }, hold, width, space, clear, heard, lost)
}
