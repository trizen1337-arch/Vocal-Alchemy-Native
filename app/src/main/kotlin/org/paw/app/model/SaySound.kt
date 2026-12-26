package org.paw.app.model

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

// "Cut 300 Hz by 3 dB, compressor 4:1, a little reverb", or "dark and wide": a
// chain of effects from what somebody types. By rules, on the phone. A number
// is set to the letter. Every word is accounted for: it did something, it
// means nothing for a sound, or it is said that it wasn't understood.

data class SaidSound(
    /** A name for the preset, from the words. */
    val name: String,
    val effects: List<Effect>,
    /** What was understood, one line for each thing it does. */
    val heard: List<String>,
    /** What wasn't. */
    val lost: List<String>,
    /** What is asked for and has its place somewhere else in the app. */
    val elsewhere: List<String>,
    /** A level was asked for in dB: takes stay as loud as they were sung. */
    val byLevel: Boolean,
    /** How far the track's fader goes with it. */
    val faderDb: Float,
    /** It was only a mood, so what every voice needs went in under it. */
    val basics: Boolean,
) {
    /** As a preset of its own, with the [words] it came from. */
    fun rack(words: String) = Rack(name, effects, depth = 1f, space = 1f, matchTakes = !byLevel, said = words.trim(), saidDb = faderDb)
}

// ---------------------------------------------------------------- the words --

private val EQ_VERBS = setOf("cut", "boost", "dip", "notch", "raise", "reduce", "add", "remove", "scoop", "lift", "bump", "drop", "lower")

private enum class U { Hz, Db, Ms, Pct, Ratio, Semi, Cents, Bits, Octave, Times, None }

private sealed class Tok { var used = false; abstract val text: String }
private class Word(override val text: String, val w: String) : Tok()
private class Num(override val text: String, val v: Float, val unit: U, val signed: Boolean = false, val to: Float? = null, val note: NoteLength? = null) : Tok()
private enum class Join { Stop, And, With, Then }
private class Clause(val join: Join, val toks: List<Tok>)

/** Spellings of one thing brought to one word, longest first where it matters. */
private val SAME = listOf(
    "de[ -]?ess(er|ing|ed)?" to "deesser", "s sounds|ess sounds" to "deesser", "pre[ -]?delay" to "predelay", "auto[ -]?tun(e|ed|ing)" to "autotune", "pitch[ -]correct(ion|ed)?|t-?pain" to "autotune",
    "(hi|high)[ -]?pass( filter)?|hpf|low[ -]?cut( filter)?" to "lowcut", "low[ -]?pass( filter)?|lpf|(hi|high)[ -]?cut( filter)?" to "highcut",
    "(hi|high|treble|top)[ -]?shelf" to "highshelf", "(low|bass)[ -]?shelf" to "lowshelf", "(low|lower)[ -]?mid(s|range|dle)?" to "lowmids", "(hi|high|upper)[ -]?mid(s|range|dle)?" to "presence",
    "low[ -]?ends?|bottom[ -]?end" to "lows", "(high|top)[ -]?ends?" to "highs", "sub[ -]?bass" to "sub", "ping[ -]?pong" to "pingpong", "slap[ -]?back" to "slapback",
    "gated (reverb|verb|room)" to "big reverb then gate", "lo[ -]?fi|low[ -]fi" to "lofi", "hip[ -]?hop" to "rap", "3rds?" to "third", "5ths?" to "fifth", "6ths?" to "sixth", "4ths?(?! note)" to "fourth", "on top of" to "forward", "shower" to "bathroom", "80'?s|eighties" to "eighties", "90'?s|nineties" to "boombap", "70'?s|seventies" to "vintage", "too (quiet|soft|low in the mix)" to "louder", "too loud" to "quieter",  "old[ -]school|oldies" to "vintage", "auto[ -]?pan(ner|ning|ned)?" to "autopan", "side[ -]?chain(ed|ing)?" to "pumping", "multi[ -]?band" to "multiband",
    "1176|fast comp(ressor)?" to "fet", "la-?2a|opto(ical)? comp(ressor)?" to "opto", "make[ -]?up( gain)?" to "makeup", "bit[ -]?crush(er|ed|ing)?" to "crusher", "(noise )?gated?" to "gate",
    "graphic eq|parametric eq|equali[sz](er|ation)|eq'?d" to "eq", "far away|faraway|far off|in the distance|from afar|in the back(ground)?|way back|next room|down the hall" to "distant",
    "up close|close[ -]up|in (my|your|the) ears?" to "close", "in (your|my|the) face|up[ -]?front|in front|to the front" to "forward", "walkie[ -]?talkie|mega[ -]?phone|bull[ -]?horn" to "radio", "voice ?mail|phone call|cell ?phone|telephone" to "phone",
    "transient (shaper|designer)" to "shaper", "tape (saturation|machine|deck)" to "tape", "tube (saturation|warmth|amp|preamp)" to "tube", "guitar amp(lifier)?|amplifier" to "amp", "voice (changer|shifter)|pitch[ -]?shift(er|ing|ed)?" to "pitch",
    "hard[ -]hitting|hits? hard(er)?" to "punchy", "easy on the ears?" to "smooth", "background noise|room noise|white noise" to "hiss", "cut(s)? through" to "forward", "stand(s)? out" to "forward", "(from )?left (and|to) right|(from )?side to side|back and forth" to "sideways",
    "radio[ -]?ready" to "polished", "hi[ -]?fi" to "polished", "slap(?= echo| delay)" to "slapback", "nothing(?= under| below| over| above)" to "cut",
    "(like|into) an? (girl|woman|female|lady|kid|child)|(higher|high[ -]pitched)( voice)?|voice (sound )?higher" to "highvoice", "(like|into) an? (man|guy|male)|(deeper|lower) voice|voice (sound )?(deeper|lower)" to "deepvoice",
    "get rid of|take out|take off|take away|clean up|clean out" to "remove", "bring up|turn up|bring out" to "boost", "bring down|turn down|pull down|pull back|dial back|roll off|roll(ing)?-off|rolloff" to "cut", "a (little|touch|bit|tad|hint|pinch|dash|drop) (bit )?of|a (little )?(bit|touch|tad|hint|pinch|dash)|a little|kind of|kinda|sort of|somewhat|slight(ly)?|subtl[ey]" to "little",
    "a lot of|lots of|tons of|loads of|a ton of|plenty of|a lot|a whole lot of|a bunch of|whole lotta|lotta|so much" to "lots", "not (too|so|that) much|not a lot( of)?|just enough" to "restrained", "a third|(?<=[a-z] )thirds" to "third", "a fifth" to "fifth", "an octave|one octave" to "1 octave", "two octaves" to "2 octave",
    "do not|don'?t|dont want( any)?|do not want( any)?|get no|zero|w/o" to "no", "w/" to "with", "->|=>|→" to " then ", "in to" to "into", "r ?(n|&|and) ?b" to "rnb", "boom[ -]bap" to "boombap",
).map { (r, w) -> Regex("(?<![a-z0-9])(?:$r)(?![a-z0-9])") to w }

private val SAID_NUMBERS = listOf("zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "hundred" to 100)
private const val UNIT = "khz|kilohertz|hertz|hz|k|decibels?|dbs?|db|milliseconds?|msec|ms|seconds?|secs?|s|percent|pct|%|semi-?tones?|semis?|steps?|st|cents?|bits?|octaves?|times|repeats?|x"
private const val NUMBER = "\\d+(?:\\.\\d+)?"
private val RATIO = Regex("^($NUMBER)\\s*(?::|to)\\s*1(?![\\d.:]|\\s*(?:k|hz|db))")
private val NOTE = Regex("^(dotted )?(?:1\\s*/\\s*(2|4|8|16|32)(?:th|nd|rd)?|(half|quarter|eighth|8th|sixteenth|16th|4th|32nd)(?= notes?| triplets?| delay| echo| dotted|,|$))(?: notes?)?(?:\\s*(t|triplets?|dotted|d)(?![a-z]))?(?: notes?)?(?![a-z0-9])")
private val RANGE = Regex("^($NUMBER)\\s*(khz|hz|k)?\\s*(?:-|–|to|and|through)\\s*($NUMBER)\\s*(khz|hz|k)(?![a-z0-9])")
private val NUM = Regex("^([+\\-−–]\\s*|plus |minus |negative )?($NUMBER)(?:\\s*($UNIT)(?![a-z0-9]))?")

private fun unit(u: String): Pair<U, Float> = when {
    u.isEmpty() -> U.None to 1f
    u.startsWith("k") -> U.Hz to 1000f
    u.startsWith("h") -> U.Hz to 1f
    u.startsWith("d") -> U.Db to 1f
    u.startsWith("m") -> U.Ms to 1f
    u.startsWith("semi") || u.startsWith("st") -> U.Semi to 1f
    u.startsWith("s") -> U.Ms to 1000f
    u.startsWith("p") || u == "%" -> U.Pct to 1f
    u.startsWith("c") -> U.Cents to 1f
    u.startsWith("b") -> U.Bits to 1f
    u.startsWith("o") -> U.Octave to 1f
    else -> U.Times to 1f
}

private fun noteOf(m: MatchResult): NoteLength? {
    val g = m.groupValues
    val how = g[4].ifEmpty { if (g[1].isNotEmpty()) "d" else "" }
    val n = when (g[2].ifEmpty { g[3] }) { "2", "half" -> 2; "4", "quarter", "4th" -> 4; "8", "eighth", "8th" -> 8; "16", "sixteenth", "16th" -> 16; else -> 32 }
    return when {
        how.startsWith("t") -> when (n) { 4 -> NoteLength.QuarterTriplet; 8 -> NoteLength.EighthTriplet; else -> null }
        how.startsWith("d") -> when (n) { 4 -> NoteLength.DottedQuarter; 8 -> NoteLength.DottedEighth; 16 -> NoteLength.DottedSixteenth; else -> null }
        else -> when (n) { 2 -> NoteLength.Half; 4 -> NoteLength.Quarter; 8 -> NoteLength.Eighth; 16 -> NoteLength.Sixteenth; else -> NoteLength.ThirtySecond }
    }
}

private fun clausesOf(text: String): List<Clause> {
    var s = " " + text.lowercase().replace('’', '\'').replace('´', '\'').replace(Regex("(\\d),(\\d{3})(?!\\d)"), "$1$2").replace(Regex("(\\d),(\\d{1,2})(?=\\s*(?:$UNIT)(?![a-z0-9]))"), "$1.$2") + " "
    for ((r, w) in SAME) s = s.replace(r, w)
    for ((w, n) in SAID_NUMBERS) s = s.replace(Regex("(?<![a-z])$w(?=\\s+(?:$UNIT)(?![a-z0-9])|\\s+(?:to|:)\\s+(?:1|one)(?![a-z0-9]))"), "$n")
    s = s.replace(Regex("(?<=\\d) to one(?![a-z])"), ":1").replace(Regex("(?<![a-z])q(?=\\d)"), "q ").replace("'", "")
    val out = ArrayList<Clause>()
    var toks = ArrayList<Tok>()
    var join = Join.Stop
    fun cut(next: Join) {
        // "Compressor, 4:1" and "…, and then": the last word on how it goes on counts.
        if (toks.isNotEmpty()) { out += Clause(join, toks); toks = ArrayList(); join = next } else if (next != Join.Stop || out.isEmpty()) join = next
    }
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == ' ') { i++; continue }
        val rest = s.substring(i)
        val fresh = i == 0 || !s[i - 1].isLetterOrDigit()
        if (fresh) {
            val between = toks.lastOrNull().let { it is Word && it.w in setOf("between", "from") }
            NOTE.find(rest)?.let { m -> noteOf(m)?.let { toks += Num(m.value.trim(), 0f, U.Ms, note = it); i += m.value.length } }?.let { continue }
            RATIO.find(rest)?.let { m -> toks += Num(m.value, m.groupValues[1].toFloat(), U.Ratio); i += m.value.length }?.let { continue }
            RANGE.find(rest)?.takeIf { between || " and " !in it.value }?.let { m ->
                val (_, a, ua, b, ub) = m.groupValues
                val to = b.toFloat() * unit(ub).second
                val from = a.toFloat().let { x -> if (ua.isNotEmpty()) x * unit(ua).second else if (ub.startsWith("k") && x < 20f) x * 1000f else x }
                if (from < to) { toks += Num(m.value, from, U.Hz, to = to); i += m.value.length; true } else null
            }?.let { continue }
            NUM.find(rest)?.let { m ->
                val g = m.groupValues
                val (u, by) = unit(g[3])
                val minus = g[1].trim().let { it.startsWith("-") || it.startsWith("−") || it.startsWith("–") || it == "minus" || it == "negative" }
                toks += Num(m.value.trim(), g[2].toFloat() * by * if (minus) -1 else 1, u, g[1].isNotBlank()); i += m.value.length
            }?.let { continue }
        }
        if (c.isLetter()) {
            val w = rest.takeWhile { it.isLetterOrDigit() }
            i += w.length
            when (w) {
                "and", "plus", "also" -> if (toks.lastOrNull().let { it is Word && it.w == "between" }) toks += Word(w, w) else cut(Join.And)
                "with", "having", "using" -> cut(Join.With)
                "then", "into", "after", "followed" -> cut(Join.Then)
                "but", "while", "though", "except" -> cut(Join.Stop)
                else -> toks += Word(w, w)
            }
            continue
        }
        when (c) { ',', ';', '.', '!', '?', '\n', '(', ')', '/', '|' -> cut(Join.Stop); '&', '+' -> cut(Join.And) }
        i++
    }
    cut(Join.Stop)
    return out.flatMap(::apart)
}

/** "Boost the bass 2 dB cut the treble 1 dB" are two, comma or not. */
private fun apart(c: Clause): List<Clause> {
    val at = c.toks.indices.firstOrNull { i ->
        val w = (c.toks[i] as? Word)?.w
        w != null && w in EQ_VERBS && i < c.toks.lastIndex && c.toks.subList(0, i).let { b -> b.any { it is Num } && b.any { it is Word && it.w !in MANNERS } } && c.toks.subList(i + 1, c.toks.size).any { it is Num || it is Word && (it.w in REGION || it.w in KIND) }
    } ?: return listOf(c)
    return listOf(Clause(c.join, c.toks.subList(0, at))) + apart(Clause(Join.Stop, c.toks.subList(at, c.toks.size)))
}

// ----------------------------------------------------------- what they mean --

private val LITTLE = setOf("little", "light", "lightly", "gentle", "gently", "mild", "hint", "touch", "bit", "small", "low", "soft", "quiet", "barely", "minimal", "restrained", "tiny", "faint")
private val LOTS = setOf("lots", "much", "heavy", "heavily", "very", "really", "super", "extremely", "extreme", "hella", "mad", "strong", "strongly", "hard", "big", "massive", "crazy", "way", "full", "tons", "deep", "drenched", "soaked", "drowning", "insane", "max", "maximum", "ultra", "too")
private val LESS = setOf("less", "reduce", "reduced", "lower", "cut", "remove", "removed", "tame", "control", "fix", "kill", "minus", "drop", "down", "dip", "scoop", "scooped", "duck", "notch", "decrease", "take", "without", "no", "not", "never", "subtract", "attenuate", "too", "clean", "out", "filter", "trim", "rolled", "stop", "avoid")
private val MORE = setOf("more", "boost", "boosted", "add", "added", "raise", "raised", "up", "lift", "bump", "push", "increase", "increased", "extra", "enhance", "emphasize", "give", "bring", "higher", "plus", "some", "crank", "cranked", "gain")
private val NONE = setOf("no", "without", "never", "zero", "skip", "remove", "not")
/** Nothing to do for these, and nothing to say about them. */
private val MANNERS = ("a an the it its is are be been i im id ive me my mine we you your he she his her they them their this that these those of on in at to by for from as so like want wants wanted would need needs please make makes making made give gives sound sounds sounding sounded " +
    "vocal vocals voice voices vox singing singer rap rapper rapping lead track take takes recording verse hook chorusy adlib adlibs lib libs doubles song beat mix effect effects fx preset chain put set use have has get gets got let lets just maybe can could should will also really quite pretty some any all very too much with and or but if then there here " +
    "feel feels feeling vibe vibes vibey style type kinda sorta thing things something stuff nice good great cool best better amazing perfect dope fire hard one ones own way when where what how do does did not into out up down over under above below around about between through at bit everything part parts whole overall area region frequency frequencies freq range point " +
    "value setting settings knob level levels amount db hz ms tone tonal q same still enough modern fix fixed off sit sits house empty scream screaming scream shout shouting shouted yell yelling whispering talking speaking spoken word words male female guy girl man woman guitar tones synth instrument only instead rather than keep kept stay bring turn apply create generate build design give little lots more less hint touch").split(' ').toSet()

/** A place in the sound with a name. [bad] ones are asked about to be rid of. */
private enum class Region(val title: String, val hz: Float, val q: Float, val bad: Boolean, vararg val words: String) {
    Sub("sub", 60f, 0f, false, "sub", "subs"), Lows("lows", 130f, 0f, false, "bass", "lows", "bottom", "bassy", "weight"),
    LowMids("low mids", 250f, 0.9f, false, "lowmids", "body"), Mids("mids", 1000f, 0.7f, false, "mids", "mid", "midrange"),
    Presence("presence", 3500f, 0.8f, false, "presence", "bite", "definition", "articulation"), Highs("highs", 8000f, 0f, false, "highs", "high", "treble", "top", "hi"),
    Air("air", 12_000f, 0f, false, "air"), Mud("mud", 300f, 1.1f, true, "mud", "muddy", "muddiness", "murky"), Box("boxiness", 500f, 1.4f, true, "boxy", "boxiness", "cardboard", "hollow"),
    Nose("nasal sound", 1000f, 1.6f, true, "nasal", "nasally", "nose", "honk", "honky", "honkiness"), Harsh("harshness", 3500f, 1.2f, true, "harsh", "harshness", "shrill", "piercing", "sharp", "tinny", "painful"),
    Boom("boom", 120f, 0f, true, "boom", "boomy", "boominess", "rumble", "rumbly", "plosives", "plosive", "pops", "popping"), Hiss("noise", 0f, 0f, true, "hiss", "hissy", "noise", "noisy", "hum", "buzz"),
    Ess("sharp S sounds", 0f, 0f, true, "spitty"),
}

/** One setting of an effect: where it is, in what, and by which names it goes. */
private class P(val i: Int, val unit: U, vararg val names: String, val usual: Boolean = false, val under: Boolean = false, val say: String = names.firstOrNull() ?: "")

private class Kind(
    val fx: LibraryEffect, val rank: Int, val title: String, val names: List<String>, val ps: List<P>,
    /** What "a little" and "a lot" turn: each setting from nothing, through where it starts, to a lot. */
    val by: Map<Int, Pair<Float, Float>>,
    /** Words that say which one of these it is to be. */
    val sorts: Map<String, Map<Int, Float>> = emptyMap(),
    /** Where "some of it" is, on a voice, if not where the list starts. */
    val start: Map<Int, Float> = emptyMap(),
)

private val MIX = arrayOf("mix", "wet", "blend", "amount")
private val DARKER = "dark darker warm warmer mellow".split(' ')
private val KINDS: List<Kind> = listOf(
    Kind(LibraryEffect.Gate, 0, "Noise gate", listOf("gate"), listOf(P(0, U.Db, "threshold", "thresh", usual = true, under = true), P(1, U.Ms, "attack"), P(2, U.Ms, "hold"), P(3, U.Ms, "release")), mapOf(0 to (-54f to -40f))),
    Kind(LibraryEffect.VoiceShifter, 1, "Voice shifter", listOf("pitch", "formant", "formants", "octave", "octaves"), listOf(P(0, U.Semi, "pitch", usual = true), P(1, U.Semi, "formant", "formants", "singer")), emptyMap(), start = mapOf(0 to 0f, 1 to 0f)),
    Kind(LibraryEffect.DeEsser, 4, "De-esser", listOf("deesser", "sibilance", "sibilant", "esses", "lisp"), listOf(P(0, U.Db, "threshold", "thresh", usual = true, under = true), P(1, U.Hz, "frequency", "freq", usual = true)), mapOf(0 to (-22f to -36f))),
    Kind(LibraryEffect.Leveller, 5, "Leveller", listOf("leveller", "leveler", "leveling", "levelling", "even", "consistent", "steady", "balanced"), listOf(P(0, U.Pct, "amount", usual = true)), mapOf(0 to (30f to 80f))),
    Kind(LibraryEffect.MultiBand, 5, "Multiband compressor", listOf("multiband"), listOf(P(8, U.Ratio, "ratio", usual = true)), mapOf(8 to (1.7f to 4f))),
    Kind(LibraryEffect.Fast, 5, "Fast compressor", listOf("fet"), listOf(P(0, U.Db, "input", usual = true), P(1, U.Db, "output"), P(2, U.Ms, "attack"), P(3, U.Ms, "release"), P(4, U.Ratio, "ratio", usual = true)), mapOf(0 to (6f to 16f), 1 to (-2f to -6f))),
    Kind(LibraryEffect.Opto, 5, "Opto compressor", listOf("opto", "optical"), listOf(P(1, U.Pct, "squeeze", "amount", usual = true), P(0, U.Pct, "gain")), mapOf(1 to (20f to 70f))),
    Kind(
        LibraryEffect.Compressor, 5, "Compressor", listOf("compressor", "compression", "compress", "compressed", "comp", "squash", "squashed", "squeeze", "squeezed", "smash", "smashed", "slam", "slammed", "glue"),
        listOf(P(0, U.Db, "threshold", "thresh", usual = true, under = true), P(1, U.Ratio, "ratio", usual = true), P(2, U.Ms, "attack", usual = true), P(3, U.Ms, "release", usual = true), P(4, U.Db, "makeup", "gain", "output")),
        mapOf(0 to (-20f to -32f), 1 to (2f to 8f)), mapOf("smash" to mapOf(0 to -34f, 1 to 10f), "smashed" to mapOf(0 to -34f, 1 to 10f), "slam" to mapOf(0 to -34f, 1 to 10f), "slammed" to mapOf(0 to -34f, 1 to 10f), "fast" to mapOf(2 to 3f, 3 to 60f), "quick" to mapOf(2 to 3f, 3 to 60f), "slow" to mapOf(2 to 30f, 3 to 300f), "smooth" to mapOf(2 to 20f, 3 to 250f)), start = mapOf(4 to 0f),
    ),
    Kind(LibraryEffect.Shaper, 6, "Shaper", listOf("shaper", "transient", "transients"), listOf(P(0, U.Pct, "attack", usual = true), P(1, U.Pct, "sustain", "tail")), mapOf(0 to (20f to 70f))),
    Kind(LibraryEffect.Exciter, 7, "Exciter", listOf("exciter", "enhancer", "excite", "excitement"), listOf(P(0, U.Hz, "from", "frequency", usual = true), P(1, U.Pct, "amount", usual = true), P(2, U.Pct, "colour", "color")), mapOf(1 to (15f to 55f))),
    Kind(LibraryEffect.Tube, 8, "Tube warmth", listOf("tube", "valve", "saturation", "saturated", "saturate", "saturator", "harmonics"), listOf(P(0, U.None, "drive", usual = true)), mapOf(0 to (1.3f to 6f))),
    Kind(LibraryEffect.Tape, 8, "Tape", listOf("tape", "cassette", "wobble", "wobbly"), listOf(P(0, U.None, "drive", usual = true), P(1, U.Pct, "age", "wear"), P(2, U.Pct, "wobble", "wow", "flutter")), mapOf(0 to (1.5f to 6f), 1 to (10f to 70f))),
    Kind(LibraryEffect.Amp, 8, "Amp and speaker", listOf("amp"), listOf(P(0, U.None, "drive", "gain", usual = true), P(1, U.Db, "bass"), P(2, U.Db, "middle", "mid", "mids"), P(3, U.Db, "treble")), mapOf(0 to (1.5f to 7f))),
    Kind(LibraryEffect.Crusher, 8, "Crusher", listOf("crusher", "crushed", "crush"), listOf(P(0, U.Bits, "bits", "depth", usual = true), P(1, U.Hz, "rate", "sample", usual = true)), mapOf(0 to (11f to 5f))),
    Kind(LibraryEffect.Drive, 8, "Drive", listOf("drive", "distortion", "distorted", "distort", "overdrive", "overdriven", "fuzz", "fuzzy", "clipping", "clipped", "blown"), listOf(P(0, U.None, "drive", "amount", "gain", usual = true), P(1, U.Hz, "tone", usual = true), P(2, U.Db, "level", "output", usual = true)),
        mapOf(0 to (1.2f to 7f)), mapOf("fuzz" to mapOf(0 to 8.5f), "fuzzy" to mapOf(0 to 8.5f), "blown" to mapOf(0 to 8f))),
    Kind(LibraryEffect.Harmony, 9, "Harmony", listOf("harmony", "harmonies", "harmonizer", "harmoniser", "harmonize", "harmonized", "choir"), listOf(P(4, U.Db, "voices", usual = true), P(5, U.Pct, "spread", "width", usual = true)), mapOf(4 to (-10f to -1f)), mapOf("choir" to mapOf(2 to 2f, 3 to -3f, 5 to 100f))),
    Kind(LibraryEffect.Doubler, 10, "Doubler", listOf("doubler", "doubled", "doubling", "double"), listOf(P(0, U.Pct, "depth", "amount", usual = true), P(1, U.Pct, "spread", "width")), mapOf(0 to (12f to 50f))),
    Kind(LibraryEffect.Chorus, 11, "Chorus", listOf("chorus", "chorused", "ensemble"), listOf(P(0, U.Hz, "rate", "speed", usual = true), P(1, U.Pct, "depth"), P(2, U.Pct, *MIX, usual = true)), mapOf(2 to (18f to 65f))),
    Kind(LibraryEffect.Phaser, 11, "Phaser", listOf("phaser", "phase", "phased", "phasing"), listOf(P(0, U.Hz, "rate", "speed", usual = true)), emptyMap(), mapOf("fast" to mapOf(0 to 2f), "slow" to mapOf(0 to 0.12f))),
    Kind(LibraryEffect.Flanger, 11, "Flanger", listOf("flanger", "flange", "flanged", "flanging", "jet"), listOf(P(0, U.Hz, "rate", "speed", usual = true), P(1, U.Pct, "depth"), P(2, U.Pct, "feedback"), P(3, U.Pct, *MIX, usual = true)), mapOf(3 to (25f to 60f))),
    Kind(LibraryEffect.MovingFilter, 11, "Moving filter", listOf("wah", "sweep", "sweeping"), listOf(P(2, U.Hz, "rate", "speed", usual = true)), emptyMap()),
    Kind(LibraryEffect.Vibrato, 11, "Vibrato", listOf("vibrato"), listOf(P(0, U.Hz, "rate", "speed", usual = true), P(1, U.Cents, "depth", usual = true)), mapOf(1 to (12f to 60f))),
    Kind(LibraryEffect.Tremolo, 12, "Tremolo and pan", listOf("tremolo", "autopan", "panning", "pan", "sideways"), listOf(P(0, U.Hz, "rate", "speed", usual = true), P(2, U.Pct, "depth", "amount", usual = true)), mapOf(2 to (25f to 90f)),
        mapOf("tremolo" to mapOf(0 to 5f, 1 to 0f), "autopan" to mapOf(0 to 0.4f, 1 to 180f, 2 to 70f), "sideways" to mapOf(0 to 0.4f, 1 to 180f, 2 to 70f), "slow" to mapOf(0 to 0.25f), "fast" to mapOf(0 to 4f))),
    Kind(LibraryEffect.Gater, 13, "Gater", listOf("gater", "stutter", "stuttering", "chop", "chopped", "choppy", "trance", "glitch", "glitchy"), listOf(P(0, U.Ms, "time", usual = true), P(2, U.Pct, "depth", usual = true)), emptyMap()),
    Kind(LibraryEffect.Pumper, 13, "Pumper", listOf("pumper", "pumping", "pump", "ducking"), listOf(P(0, U.Ms, "time", usual = true), P(1, U.Pct, "depth", usual = true)), mapOf(1 to (30f to 85f))),
    Kind(LibraryEffect.Reverser, 13, "Reverser", listOf("reverser", "reverse", "reversed", "backwards"), listOf(P(0, U.Ms, "time", usual = true), P(1, U.Pct, *MIX, usual = true)), emptyMap()),
    Kind(
        LibraryEffect.Echo, 14, "Delay", listOf("delay", "delays", "delayed", "echo", "echoes", "echoey", "echos", "slapback", "pingpong"),
        listOf(P(0, U.Ms, "time", usual = true), P(1, U.Pct, "feedback", "repeats", "regen"), P(2, U.Pct, *MIX, usual = true), P(3, U.Hz, "lowcut", say = "low cut"), P(4, U.Hz, "highcut", usual = true, say = "high cut"), P(5, U.Pct, "spread", "width")),
        mapOf(2 to (10f to 35f), 1 to (15f to 50f)),
        mapOf("slapback" to mapOf(0 to 110f, 1 to 0f, 2 to 25f, 5 to 0f), "pingpong" to mapOf(5 to 100f, 6 to 1f), "sideways" to mapOf(5 to 100f, 6 to 1f), "bounce" to mapOf(5 to 100f, 6 to 1f), "bouncing" to mapOf(5 to 100f, 6 to 1f), "stereo" to mapOf(5 to 100f), "short" to mapOf(0 to 110f), "tight" to mapOf(0 to 110f), "long" to mapOf(1 to 50f), "wide" to mapOf(5 to 100f), "endless" to mapOf(1 to 80f)) + DARKER.associateWith { mapOf(4 to 2500f) } + mapOf("bright" to mapOf(4 to 12_000f)),
        start = mapOf(2 to 18f),
    ),
    Kind(LibraryEffect.Shimmer, 15, "Shimmer", listOf("shimmer", "shimmery", "shimmering"), listOf(P(0, U.Ms, "decay", "tail", "time", usual = true), P(1, U.Pct, "shine"), P(2, U.Hz, "highcut", usual = true, say = "high cut"), P(3, U.Pct, *MIX, usual = true)), mapOf(3 to (10f to 40f))),
    Kind(LibraryEffect.Spring, 15, "Spring reverb", listOf("spring"), listOf(P(0, U.Ms, "decay", "tail", "time", usual = true), P(1, U.Hz, "tone", usual = true), P(2, U.Pct, *MIX, usual = true)), mapOf(2 to (10f to 38f))),
    Kind(
        LibraryEffect.Plate, 15, "Plate reverb", listOf("plate"),
        listOf(P(0, U.Ms, "decay", "tail", "time", "long"), P(1, U.Ms, "predelay", usual = true), P(2, U.Hz, "lowcut", say = "low cut"), P(3, U.Hz, "highcut", usual = true, say = "high cut"), P(4, U.Pct, "width"), P(5, U.Pct, *MIX, usual = true)), mapOf(5 to (9f to 38f)),
        mapOf("long" to mapOf(0 to 4f), "short" to mapOf(0 to 0.8f), "big" to mapOf(0 to 3.5f), "huge" to mapOf(0 to 5f), "small" to mapOf(0 to 0.9f), "bright" to mapOf(3 to 14_000f)) + DARKER.associateWith { mapOf(3 to 3500f) },
    ),
    Kind(
        LibraryEffect.Room, 15, "Reverb", listOf("reverb", "reverbs", "verb", "reverberation", "room", "roomy", "hall", "church", "cathedral", "cave", "bathroom", "ambience", "wet", "space"),
        listOf(P(0, U.Pct, "size"), P(1, U.Pct, "damping", "damp"), P(2, U.Ms, "predelay", usual = true), P(3, U.Pct, *MIX, usual = true)), mapOf(3 to (9f to 38f)),
        mapOf("hall" to mapOf(0 to 80f, 1 to 45f, 2 to 25f), "church" to mapOf(0 to 92f, 1 to 35f, 2 to 35f), "cathedral" to mapOf(0 to 100f, 1 to 35f, 2 to 45f), "cave" to mapOf(0 to 95f, 1 to 65f, 2 to 40f), "bathroom" to mapOf(0 to 22f, 1 to 10f, 2 to 5f),
            "small" to mapOf(0 to 20f), "tiny" to mapOf(0 to 12f), "short" to mapOf(0 to 18f), "tight" to mapOf(0 to 18f), "medium" to mapOf(0 to 50f), "big" to mapOf(0 to 80f, 2 to 25f), "large" to mapOf(0 to 80f, 2 to 25f), "huge" to mapOf(0 to 95f, 2 to 35f), "massive" to mapOf(0 to 95f, 2 to 35f), "long" to mapOf(0 to 88f), "bright" to mapOf(1 to 15f)) + DARKER.associateWith { mapOf(1 to 85f) },
    ),
    Kind(LibraryEffect.Width, 17, "Width", listOf("width", "stereo"), listOf(P(0, U.Pct, "width", "amount", usual = true)), mapOf(0 to (115f to 170f)), start = mapOf(0 to 135f)),
    Kind(LibraryEffect.Maximizer, 18, "Maximizer", listOf("maximizer", "maximiser", "maximize"), listOf(P(0, U.Db, "drive", usual = true), P(1, U.Db, "ceiling")), mapOf(0 to (2f to 8f))),
    Kind(LibraryEffect.Limiter, 18, "Limiter", listOf("limiter", "limit", "limiting", "limited", "brickwall"), listOf(P(1, U.Db, "ceiling", "output", usual = true, under = true), P(0, U.Db, "threshold", "thresh", under = true), P(2, U.Ms, "release", usual = true)), mapOf(0 to (-2f to -9f))),
    Kind(LibraryEffect.Gain, 19, "Gain", listOf("volume", "louder", "quieter", "gain"), listOf(P(0, U.Db, "gain", "volume", usual = true)), mapOf(0 to (2f to 6f)), start = mapOf(0 to 3f)),
)
private val KIND = KINDS.flatMap { k -> k.names.map { it to k } }.toMap()

/** What a mood does, at strength k. */
private enum class Mood(val title: String, vararg val words: String, val does: Making.(Float) -> Unit) {
    Dark("Dark", "dark", "darker", "gloomy", "moody", "shadowy", "dim", "sinister", "ominous", does = { k -> shelf(true, 6500f, -4.5f * k); shelf(false, 180f, 1.5f * k); darkens = maxOf(darkens, k) }),
    Bright("Bright", "bright", "brilliant", "shiny", "sparkle", "sparkly", "sparkling", "brighten", does = { k -> shelf(true, 8000f, 3.5f * k); bell(3500f, 1.2f * k, 0.8f) }),
    Warm("Warm", "warm", "warmer", "warmth", "cozy", "rich", "analog", "analogue", does = { k -> shelf(false, 200f, 2f * k); shelf(true, 9000f, -1.2f * k); fx(LibraryEffect.Tube, mapOf(0 to 1f + 1.6f * k)) }),
    Airy("Airy", "airy", "breathy", "light", "delicate", "heavenly", "angelic", does = { k -> shelf(true, 12_000f, 4f * k); lowCut(110f) }),
    Crisp("Crisp", "crisp", "crispy", "clear", "clarity", "articulate", "defined", "intelligible", "crystal", does = { k -> bell(300f, -2.5f * k, 1f); bell(3800f, 2.5f * k, 0.8f); shelf(true, 10_000f, 1.5f * k) }),
    Clean("Clean", "clean", "polished", "professional", "pro", "natural", "studio", "tidy", "expensive", "podcast", does = { k -> lowCut(95f); bell(300f, -2f * k, 1f); fx(LibraryEffect.DeEsser, emptyMap()); fx(LibraryEffect.Compressor, mapOf(0 to -24f, 1 to 1.5f + 1.5f * k)); shelf(true, 10_000f, 1.2f * k) }),
    Thick("Thick", "thick", "fat", "full", "fuller", "heavy", "beefy", "meaty", "chunky", "solid", does = { k -> shelf(false, 180f, 2.5f * k); fx(LibraryEffect.Tape, mapOf(0 to 1f + 2f * k, 1 to 15f)); fx(LibraryEffect.Doubler, mapOf(0 to 15f, 1 to 40f), 0.35f * k) }),
    Thin("Thin", "thin", "small", "skinny", does = { k -> lowCut(180f + 120f * k) }),
    Deep("Deep", "deep", "bassy", does = { k -> shelf(false, 140f, 3.5f * k); bell(300f, -1f * k, 1f) }),
    Wide("Wide", "wide", "widen", "wideness", "surround", "panoramic", "spread", does = { k -> fx(LibraryEffect.Doubler, mapOf(0 to 20f, 1 to 100f), (0.55f * k).coerceAtMost(1f)); fx(LibraryEffect.Width, mapOf(0 to 100f + 30f * k)) }),
    Narrow("Narrow", "narrow", "mono", "centered", "centred", "center", does = { _ -> fx(LibraryEffect.Width, mapOf(0 to 0f)) }),
    Far("Far away", "distant", "far", "faded", "behind", "remote", does = { k -> fx(LibraryEffect.Room, mapOf(0 to 70f, 1 to 60f, 2 to 0f, 3 to 30f + 15f * k)); lowCut(200f); highCut(7500f) }),
    Close("Close", "close", "intimate", "whisper", "whispery", "asmr", "personal", does = { k -> shelf(false, 180f, 1.5f * k); fx(LibraryEffect.Compressor, mapOf(0 to -28f, 1 to 2f + 1.5f * k)); shelf(true, 10_000f, 1.5f * k); bar(ROOMS, "no room around it") }),
    Dry("Dry", "dry", "raw", "bare", "naked", "deadpan", does = { _ -> bar(ROOMS, "no echo and no reverb") }),
    Dreamy("Dreamy", "dreamy", "dream", "ethereal", "ambient", "floating", "floaty", "hazy", "cloudy", "clouds", "hypnotic", "sleepy", "atmospheric", "lush", does = { k ->
        fx(LibraryEffect.Plate, mapOf(0 to 3f + k, 1 to 30f, 3 to 9000f, 5 to 22f + 10f * k)); echo(NoteLength.Quarter, 14f + 5f * k, 35f, true); fx(LibraryEffect.Chorus, mapOf(0 to 0.4f, 1 to 45f, 2 to 25f)); shelf(true, 11_000f, 1.5f * k) }),
    Space("Spacey", "spacey", "spacy", "cosmic", "galactic", "alien", "otherworldly", "astral", does = { k -> fx(LibraryEffect.Shimmer, mapOf(0 to 6f, 1 to 45f, 3 to 16f + 8f * k)); fx(LibraryEffect.Phaser, mapOf(0 to 0.2f)); echo(NoteLength.DottedEighth, 20f, 40f, true) }),
    Dirty("Dirty", "dirty", "gritty", "grit", "rough", "grimy", "grungy", "nasty", "filthy", "crunchy", "crunch", "edgy", "edge", "raspy", "gravelly", does = { k -> fx(LibraryEffect.Drive, mapOf(0 to 1.2f + 2.2f * k, 1 to 5000f, 2 to -2f)); bell(2200f, 1.5f * k, 0.8f) }),
    Angry("Aggressive", "aggressive", "angry", "mean", "intense", "savage", "hype", "energetic", "violent", "hardcore", does = { k -> fx(LibraryEffect.Fast, mapOf(0 to 8f + 5f * k, 1 to -3f - 2f * k, 4 to 6f)); fx(LibraryEffect.Drive, mapOf(0 to 1f + 1.4f * k, 1 to 6000f, 2 to -2f)); bell(3000f, 2f * k, 0.8f) }),
    Smooth("Smooth", "smooth", "silky", "silk", "soft", "mellow", "gentle", "velvety", "velvet", "creamy", "buttery", "sweet", "tender", "relaxed", "chill", "calm", does = { k -> fx(LibraryEffect.Opto, mapOf(0 to 56f, 1 to 25f + 15f * k)); fx(LibraryEffect.DeEsser, mapOf(0 to -28f - 3f * k)); shelf(true, 9000f, -1.5f * k) }),
    Punchy("Punchy", "punchy", "punch", "tight", "snappy", "knock", "slap", "slaps", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -24f, 1 to 2.5f + 2f * k, 2 to 22f, 3 to 90f)); fx(LibraryEffect.Shaper, mapOf(0 to 20f + 20f * k, 1 to -15f, 2 to -2f)) }),
    Forward("Up front", "forward", "loud", "confident", "powerful", "bold", "commanding", "dominant", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -26f, 1 to 3f + 2f * k)); bell(3200f, 2.2f * k, 0.8f); fx(LibraryEffect.Maximizer, mapOf(0 to 2f + 2f * k, 1 to -1f)) }),
    Lofi("Lo-fi", "lofi", "vintage", "old", "retro", "dusty", "nostalgic", "vinyl", "worn", "grainy", "antique", does = { k -> fx(LibraryEffect.Tape, mapOf(0 to 2f + 1.5f * k, 1 to (35f + 25f * k).coerceAtMost(100f), 2 to 12f + 13f * k)); lowCut(150f); highCut(9000f - 3000f * k.coerceAtMost(1.5f)) }),
    Radio("Radio", "radio", "transistor", "broadcast", does = { k -> fx(LibraryEffect.Amp, mapOf(0 to 2f + 1.5f * k, 4 to 4f)) }),
    Phone("Phone", "phone", "call", "voicemail", does = { k -> fx(LibraryEffect.Amp, mapOf(0 to 1.5f + 1.5f * k, 4 to 3f)) }),
    Under("Underwater", "underwater", "muffled", "drowned", "submerged", "water", "blanket", does = { k -> highCut(1500f - 500f * k); fx(LibraryEffect.Chorus, mapOf(0 to 0.6f, 1 to 60f, 2 to 40f)) }),
    Demon("Demon", "demon", "demonic", "evil", "monster", "monstrous", "satanic", "devil", "villain", "giant", "possessed", does = { k -> fx(LibraryEffect.VoiceShifter, mapOf(0 to round(-3f - 2f * k), 1 to round(-2f - k))); fx(LibraryEffect.Drive, mapOf(0 to 1.5f + k, 1 to 4000f, 2 to -2f)); shelf(false, 150f, 2f * k) }),
    DeepVoice("Deeper voice", "deepvoice", does = { k -> fx(LibraryEffect.VoiceShifter, mapOf(0 to round(-3f * k), 1 to round(-2f * k))) }),
    HighVoice("Higher voice", "highvoice", does = { k -> fx(LibraryEffect.VoiceShifter, mapOf(0 to round(3f * k), 1 to round(2f * k))) }),
    Chipmunk("Chipmunk", "nightcore", "chipmunk", "helium", "cartoon", "squeaky", "baby", "elf", does = { k -> fx(LibraryEffect.VoiceShifter, mapOf(0 to round(4f + 2f * k), 1 to round(3f + k))) }),
    Haunted("Haunted", "haunted", "ghost", "ghostly", "eerie", "creepy", "spooky", "horror", "scary", does = { k -> fx(LibraryEffect.Plate, mapOf(0 to 5f, 1 to 0f, 3 to 4500f, 5 to 28f + 10f * k)); fx(LibraryEffect.Vibrato, mapOf(0 to 3.5f, 1 to 14f + 8f * k)); shelf(false, 180f, -2f * k); echo(NoteLength.DottedQuarter, 14f, 45f, true) }),
    Epic("Epic", "epic", "cinematic", "huge", "massive", "stadium", "arena", "anthemic", "grand", "majestic", "big", "enormous", "giantic", does = { k -> fx(LibraryEffect.Room, mapOf(0 to 88f, 1 to 40f, 2 to 35f, 3 to 18f + 8f * k)); echo(NoteLength.Quarter, 12f, 28f, true); fx(LibraryEffect.Width, mapOf(0 to 115f + 10f * k)); shelf(false, 160f, 1.5f * k) }),
    Trippy("Trippy", "trippy", "psychedelic", "wavy", "swirly", "swirling", "dizzy", "drugged", "faded", "woozy", "liquid", does = { k -> fx(LibraryEffect.Phaser, mapOf(0 to 0.3f, 1 to 1f)); fx(LibraryEffect.Chorus, mapOf(0 to 0.8f, 1 to 60f, 2 to 25f + 10f * k)); echo(NoteLength.DottedEighth, 22f, 45f, true); fx(LibraryEffect.Tremolo, mapOf(0 to 0.3f, 1 to 180f, 2 to 30f + 15f * k)) }),
    Icy("Icy", "icy", "cold", "ice", "frozen", "chilly", "glassy", "metallic", does = { k -> shelf(true, 9000f, 3.5f * k); shelf(false, 200f, -2f * k); fx(LibraryEffect.Shimmer, mapOf(0 to 3.5f, 1 to 40f, 2 to 9000f, 3 to 9f + 5f * k)) }),
    Sad("Sad", "sad", "emotional", "melancholic", "melancholy", "lonely", "heartbroken", "pain", "vulnerable", does = { k -> fx(LibraryEffect.Plate, mapOf(0 to 2.8f, 1 to 25f, 3 to 5500f, 5 to 16f + 6f * k)); echo(NoteLength.Quarter, 12f, 28f, false); shelf(true, 9000f, -1.5f * k) }),
    Trap("Trap", "trap", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -26f, 1 to 4f, 2 to 5f, 3 to 80f)); shelf(true, 9000f, 2.5f * k); bell(300f, -2f, 1f); echo(NoteLength.Eighth, 12f, 22f, true); fx(LibraryEffect.Room, mapOf(0 to 30f, 1 to 45f, 3 to 10f)) }),
    Drill("Drill", "drill", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -26f, 1 to 4.5f, 2 to 5f, 3 to 80f)); bell(300f, -2.5f, 1f); bell(3000f, 2f * k, 0.8f); fx(LibraryEffect.Room, mapOf(0 to 40f, 1 to 70f, 3 to 11f)) }),
    BoomBap("Boom bap", "boombap", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -24f, 1 to 3f)); fx(LibraryEffect.Tape, mapOf(0 to 2f + k, 1 to 25f)); fx(LibraryEffect.Room, mapOf(0 to 22f, 1 to 60f, 3 to 8f)) }),
    Rnb("R&B", "rnb", "soul", "soulful", "neosoul", does = { k -> fx(LibraryEffect.Opto, mapOf(0 to 56f, 1 to 38f)); shelf(true, 11_000f, 2f * k); fx(LibraryEffect.Plate, mapOf(0 to 2.2f, 1 to 30f, 5 to 18f)); echo(NoteLength.Quarter, 10f, 25f, true) }),
    Pop("Pop", "pop", "poppy", "radiofriendly", does = { k -> fx(LibraryEffect.Compressor, mapOf(0 to -26f, 1 to 3.5f, 2 to 8f, 3 to 100f)); shelf(true, 10_000f, 3f * k); bell(300f, -2f, 1f); fx(LibraryEffect.Doubler, mapOf(0 to 15f, 1 to 80f), 0.35f); fx(LibraryEffect.Plate, mapOf(0 to 1.6f, 5 to 13f)) }),
    Rock("Rock", "rock", "punk", "metal", "grunge", does = { k -> fx(LibraryEffect.Fast, mapOf(0 to 12f, 1 to -4f, 4 to 6f)); fx(LibraryEffect.Drive, mapOf(0 to 1.5f + 1.5f * k, 1 to 6000f, 2 to -2f)); fx(LibraryEffect.Room, mapOf(0 to 38f, 1 to 40f, 3 to 13f)) }),
    Eighties("Eighties", "eighties", "synthwave", "disco", does = { k -> fx(LibraryEffect.Chorus, mapOf(0 to 0.6f, 1 to 50f, 2 to 30f)); fx(LibraryEffect.Plate, mapOf(0 to 2.4f, 1 to 35f, 5 to 18f)); shelf(true, 9000f, 2f * k) }),
    Phonk("Phonk", "phonk", "memphis", does = { k -> fx(LibraryEffect.Tape, mapOf(0 to 4f + k, 1 to 60f, 2 to 15f)); fx(LibraryEffect.Drive, mapOf(0 to 2f + k, 1 to 4000f, 2 to -2f)); lowCut(140f); highCut(8000f); fx(LibraryEffect.Room, mapOf(0 to 45f, 1 to 65f, 3 to 16f)) }),
}
private val ROOMS = setOf(LibraryEffect.Room, LibraryEffect.Plate, LibraryEffect.Shimmer, LibraryEffect.Spring, LibraryEffect.Echo, LibraryEffect.Roomy)
private val MOOD = Mood.entries.reversed().flatMap { m -> m.words.map { it to m } }.toMap()
private val REGION = Region.entries.flatMap { r -> r.words.map { it to r } }.toMap()
private val PLACE_WORDS = setOf("lowcut", "highcut", "lowshelf", "highshelf", "shelf", "eq", "below", "under", "above", "over", "narrow", "broad", "q", "around", "near", "between", "bell")
private val TUNED = setOf("autotune", "tuned", "tune", "robot", "robotic", "vocoder", "melodyne")
private val HARMONIES = mapOf("third" to 2, "fourth" to 3, "fifth" to 4, "sixth" to 5, "octave" to 7, "octaves" to 7)
private val KNOWN: Set<String> = KIND.keys + MOOD.keys + REGION.keys + PLACE_WORDS + TUNED + HARMONIES.keys + LITTLE + LOTS + LESS + MORE + MANNERS + KINDS.flatMap { k -> k.ps.flatMap { it.names.toList() } + k.sorts.keys }

/** The word as it is known: "darker" is dark, "compresser" a compressor. */
private fun rooted(w: String): String {
    if (w in KNOWN) return w
    val tries = ArrayList<String>()
    for (end in listOf("ness", "iest", "ier", "ish", "est", "er", "ly", "ed", "ing", "y", "s", "es")) if (w.length - end.length >= 3 && w.endsWith(end)) {
        val stem = w.dropLast(end.length)
        tries += if (end.startsWith("i") && end != "ish" && end != "ing") listOf(stem + "y") else listOf(stem, stem + "e", if (stem.length > 3 && stem[stem.length - 1] == stem[stem.length - 2]) stem.dropLast(1) else stem, if (stem.endsWith("i")) stem.dropLast(1) + "y" else stem)
    }
    tries.firstOrNull { it in KNOWN && it !in MANNERS }?.let { return it }
    if (w.length < 5) return w
    val far = if (w.length >= 8) 2 else 1
    return KNOWN.filter { it.length >= 4 && it[0] == w[0] && abs(it.length - w.length) <= far && it !in MANNERS }.map { it to apart(it, w) }.filter { it.second <= far }.minByOrNull { it.second }?.first ?: w
}

/** Letters to change, leave out, put in or swap to get from [a] to [b]. */
private fun apart(a: String, b: String): Int {
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
    }
    return d[a.length][b.length]
}

// ---------------------------------------------------------------- the chain --

private class Slot(val kind: LibraryEffect, val rank: Int, val values: MutableList<Float>, var mix: Float = 1f, var note: NoteLength? = null) {
    /** Settings somebody gave a number for: nothing else moves them. */
    val fixed = HashSet<Int>()
    var named = false
    var at = 0
}

private class Bell(val hz: Float, var db: Float, var q: Float, val exact: Boolean, var open: Boolean = false, var line: Int = -1)

private class Making(val portsOf: (String) -> List<PluginPort>?, val bpm: Float) {
    val slots = ArrayList<Slot>()
    val heard = ArrayList<String>(); val lost = ArrayList<String>(); val elsewhere = ArrayList<String>()
    val moods = ArrayList<String>()
    val barred = HashSet<LibraryEffect>()
    val bells = ArrayList<Bell>()
    var low: Bell? = null; var high: Bell? = null; var lowCut: Float? = null; var highCut: Float? = null
    var cutsExact = HashSet<Boolean>()
    /** Louder or softer is the fader's: a preset is as loud as the voice was without it. */
    var faderDb = 0f
    var darkens = 0f; var byLevel = false; var ordered = false; var exact = false
    private var count = 0

    fun startOf(fx: LibraryEffect): MutableList<Float> {
        val k = KINDS.find { it.fx == fx }
        val ports = portsOf(fx.id)
        val n = ports?.size ?: fx.start.size
        return MutableList(n) { i -> k?.start?.get(i) ?: fx.start.getOrNull(i) ?: ports!![i].def }
    }
    fun rankOf(fx: LibraryEffect) = KINDS.find { it.fx == fx }?.rank ?: 5

    /** The one of its kind that is there, or a new one. */
    fun slot(fx: LibraryEffect, fresh: Boolean = false): Slot {
        if (!fresh) slots.lastOrNull { it.kind == fx }?.let { return it }
        return Slot(fx, rankOf(fx), startOf(fx), note = null).also { it.at = count++; slots += it }
    }

    /** What a mood wants of an effect. What somebody named keeps what they said of it. */
    fun fx(kind: LibraryEffect, set: Map<Int, Float>, mix: Float = 1f) {
        if (kind in barred) return
        // One room is enough: the one asked for, or the first.
        if (kind in ROOMS && kind != LibraryEffect.Echo && slots.any { it.kind in ROOMS && it.kind != LibraryEffect.Echo && it.kind != kind }) return
        val comps = setOf(LibraryEffect.Compressor, LibraryEffect.Fast, LibraryEffect.Opto, LibraryEffect.Leveller, LibraryEffect.MultiBand)
        if (kind in comps && slots.any { it.kind in comps && it.kind != kind }) return
        val there = slots.lastOrNull { it.kind == kind }
        val s = there ?: slot(kind).also { it.mix = mix }
        if (there?.named == true) return
        for ((i, v) in set) if (i !in s.fixed) s.values[i] = if (there != null && kind == LibraryEffect.VoiceShifter) v else if (there != null) maxOf(s.values[i], v).takeIf { v >= 0f } ?: minOf(s.values[i], v) else v
    }
    fun echo(note: NoteLength, mix: Float, again: Float, bounce: Boolean) {
        if (LibraryEffect.Echo in barred || slots.any { it.kind == LibraryEffect.Echo }) return
        fx(LibraryEffect.Echo, mapOf(1 to again, 2 to mix, 5 to if (bounce) 80f else 0f, 6 to if (bounce) 1f else 0f))
        slot(LibraryEffect.Echo).note = note
    }
    fun bar(which: Set<LibraryEffect>, @Suppress("UNUSED_PARAMETER") why: String) { barred += which; slots.removeAll { it.kind in which && !it.named } }

    fun shelf(top: Boolean, hz: Float, db: Float, exact: Boolean = false) {
        val now = if (top) high else low
        // An exact one stands; a mood beside it goes in as a wide bell.
        if (now != null && now.exact) { if (exact) bells += Bell(hz.coerceIn(80f, 12_000f), db, 0.6f, true) else bell(hz.coerceIn(80f, 12_000f), db * 0.7f, 0.6f); return }
        val next = if (now == null || exact) Bell(hz, db, 0f, exact) else Bell(sqrt(now.hz * hz), (now.db + db).coerceIn(-9f, 9f), 0f, false)
        if (top) high = next else low = next
        if (now != null && exact) bell(now.hz.coerceIn(80f, 12_000f), now.db * 0.7f, 0.6f)
    }
    fun bell(hz: Float, db: Float, q: Float) {
        val near = bells.firstOrNull { !it.exact && maxOf(it.hz / hz, hz / it.hz) < 1.35f }
        if (near != null) near.db = (near.db + db).coerceIn(-9f, 9f)
        else if (bells.none { it.exact && maxOf(it.hz / hz, hz / it.hz) < 1.35f }) bells += Bell(hz, db, q, false)
    }
    fun lowCut(hz: Float) { if (true !in cutsExact) lowCut = maxOf(lowCut ?: 0f, hz) }
    fun highCut(hz: Float) { if (false !in cutsExact) highCut = minOf(highCut ?: 20_000f, hz) }

    /** [v] as far as the knob goes, and whether that was far enough. */
    fun fit(fx: LibraryEffect, i: Int, v: Float): Pair<Float, Boolean> {
        val p = portsOf(fx.id)?.getOrNull(i) ?: return v to true
        val w = v.coerceIn(p.min, p.max).let { if (p.integer) round(it) else it }
        return w to (abs(w - v) < 0.0005f * maxOf(1f, abs(v)) || p.integer && abs(w - v) <= 0.5f)
    }

    fun eqs(): List<Slot> {
        if (bells.isEmpty() && low == null && high == null && lowCut == null && highCut == null) return emptyList()
        val all = bells.sortedByDescending { it.exact }.filter { it.exact || abs(it.db) >= 0.4f }
        return all.chunked(3).ifEmpty { listOf(emptyList()) }.mapIndexed { n, some ->
            val s = Slot(LibraryEffect.PictureEq, 2, startOf(LibraryEffect.PictureEq))
            val v = s.values
            v[0] = if (n == 0) lowCut?.let { fit(LibraryEffect.PictureEq, 0, it).first } ?: 20f else 20f
            v[14] = if (n == 0) highCut?.let { fit(LibraryEffect.PictureEq, 14, it).first } ?: 20_000f else 20_000f
            if (n == 0) low?.let { v[1] = fit(LibraryEffect.PictureEq, 1, it.hz).first; v[2] = fit(LibraryEffect.PictureEq, 2, tenth(it.db, it.exact)).first }
            if (n == 0) high?.let { v[12] = fit(LibraryEffect.PictureEq, 12, it.hz).first; v[13] = fit(LibraryEffect.PictureEq, 13, tenth(it.db, it.exact)).first }
            some.sortedBy { it.hz }.forEachIndexed { b, bell -> val at = 3 + b * 3; v[at] = fit(LibraryEffect.PictureEq, at, bell.hz).first; v[at + 1] = fit(LibraryEffect.PictureEq, at + 1, tenth(bell.db, bell.exact)).first; v[at + 2] = fit(LibraryEffect.PictureEq, at + 2, bell.q).first }
            s
        }
    }
    private fun tenth(db: Float, exact: Boolean) = if (exact) db else round(db * 10f) / 10f
}

private fun neat(v: Float): String { val r = round(v * 100f) / 100f; return if (r == round(r)) "${r.toInt()}" else "${(round(r * 100f)).toInt() / 100.0}" }
private fun hz(v: Float) = if (v >= 1000f) "${neat(v / 1000f)} kHz" else "${neat(v)} Hz"
private fun db(v: Float) = "${neat(v).replace('-', '−')} dB"
private fun said(p: P, v: Float, note: NoteLength?): String = when (p.unit) {
    U.Hz -> hz(v); U.Db -> db(v); U.Pct -> "${neat(v)}%"; U.Ratio -> "${neat(v)}:1"; U.Semi -> "${if (v > 0) "+" else ""}${neat(v).replace('-', '−')} semitones"; U.Cents -> "${neat(v)} cents"; U.Bits -> "${neat(v)} bits"
    U.Ms -> note?.title ?: if (v >= 1000f) "${neat(v / 1000f)} s" else "${neat(v)} ms"
    else -> neat(v)
}

/** Decay is in seconds in the engine, all other times in ms. */
private fun inSeconds(fx: LibraryEffect, i: Int) = i == 0 && (fx == LibraryEffect.Plate || fx == LibraryEffect.Shimmer || fx == LibraryEffect.Spring)

/**
 * What [text] asks for, as a chain. [portsOf] tells what an effect's knobs can
 * do; [basics] puts under a mood what every voice needs.
 */
fun readSound(text: String, bpm: Float, portsOf: (String) -> List<PluginPort>?, basics: Boolean = true): SaidSound {
    val m = Making(portsOf, bpm)
    val clauses = clausesOf(text).map { c -> Clause(c.join, c.toks.map { t -> if (t is Word) Word(t.text, rooted(t.w)) else t }) }
    val reader = Reader(m)
    for (c in clauses) reader.read(c)
    reader.done()

    // Only a mood: under it goes what every voice needs. Who names effects or numbers gets those and nothing else.
    var under = false
    if (basics && m.moods.any { it != Mood.Narrow.title } && !m.exact && m.slots.none { it.named }) {
        under = true
        m.lowCut(90f)
        m.fx(LibraryEffect.DeEsser, mapOf(0 to -29f))
        m.fx(LibraryEffect.Compressor, mapOf(0 to -24f, 1 to 3f))
        m.bell(300f, -1.5f, 1f)
    }
    if (m.darkens > 0f) for (s in m.slots) when (s.kind) {
        LibraryEffect.Room -> if (1 !in s.fixed) s.values[1] = maxOf(s.values[1], 70f)
        LibraryEffect.Plate -> if (3 !in s.fixed) s.values[3] = minOf(s.values[3], 4000f)
        LibraryEffect.Echo -> if (4 !in s.fixed) s.values[4] = minOf(s.values[4], 3000f)
        else -> {}
    }
    val eqs = m.eqs()
    var all = eqs + m.slots
    all = if (m.ordered) all.sortedBy { if (it.kind == LibraryEffect.PictureEq) reader.eqAt else it.at } else all.sortedBy { it.rank }
    val effects = all.map { s -> Effect(s.kind.id, s.values.mapIndexed { i, v -> m.fit(s.kind, i, v).first }, mix = s.mix, note = s.note).inTime(bpm) }
    return SaidSound(nameOf(m, all), effects, m.heard, m.lost, m.elsewhere, m.byLevel, m.faderDb, under)
}

private fun nameOf(m: Making, all: List<Slot>): String {
    fun list(x: List<String>) = if (x.size < 2) x.joinToString("") else x.dropLast(1).joinToString(", ") + " and " + x.last()
    val moods = m.moods.distinct()
    val parts = if (moods.isNotEmpty()) moods.take(3).mapIndexed { i, s -> if (i == 0 || s == "R&B") s else s.lowercase() }
    else all.map { s -> if (s.kind == LibraryEffect.PictureEq) "EQ" else KINDS.first { it.fx == s.kind }.title }.distinct().take(3).mapIndexed { i, s -> if (i == 0 || s == "EQ") s else s.lowercase() }
    return list(parts).take(40).ifEmpty { "My sound" }
}

private class Reader(private val m: Making) {
    var eqAt = 0
    private var last: Pair<Kind, Slot>? = null
    private var lastLine = -1
    private var lastSign = 0
    private var after = false
    private var things = 0
    private val pending = ArrayList<Bell>()
    /** What each effect was given in words and numbers, for its line. */
    private val lines = ArrayList<Pair<Slot, LinkedHashMap<Int, String>>>()

    fun read(c: Clause) {
        val t = c.toks
        val words = t.filterIsInstance<Word>()
        fun has(set: Set<String>) = words.any { !it.used && it.w in set }
        fun take(set: Set<String>) { for (w in words) if (w.w in set) w.used = true }
        after = after && c.join != Join.Stop || c.join == Join.With
        // Tuning is no effect of this chain.
        if (has(TUNED)) {
            val off = has(NONE)
            take(TUNED + if (off) NONE else emptySet())
            if (!off && m.elsewhere.isEmpty()) m.elsewhere += "Tuning has its own place: Tune, under the tracks"
        }
        if (c.join == Join.Then && things > 0) m.ordered = true
        // "…, Q 2": how wide the one before it is.
        val alone = t.filterIsInstance<Num>().singleOrNull()
        if (words.size == 1 && words[0].w == "q" && alone != null) m.bells.lastOrNull { it.exact }?.let { b ->
            b.q = m.fit(LibraryEffect.PictureEq, 5, alone.v).first
            if (b.line in m.heard.indices) m.heard[b.line] += ", Q ${neat(b.q)}"
            words[0].used = true; alone.used = true
            return
        }

        val too = has(setOf("too"))
        val complaint = words.any { it.w in setOf("sibilance", "sibilant", "esses", "lisp") } || words.any { it.w == "deesser" } && has(setOf("remove"))
        val none = has(NONE) && !complaint && !(has(setOf("not")) && has(LITTLE + LOTS + setOf("too")))
        val less = has(LESS) || too
        val k = if (has(setOf("not")) && has(LOTS)) 0.5f else if (has(LITTLE)) 0.5f else if (has(LOTS) && !too) 1.6f else 1f
        val nums = t.filterIsInstance<Num>()

        // "Threshold −18, ratio 3" can only be a compressor's.
        val known = last?.first?.ps?.flatMap { it.names.toList() }.orEmpty()
        val implied = if (nums.isEmpty() || words.any { it.w in KIND || it.w in known }) null else words.firstNotNullOfOrNull { IMPLIED[it.w] }?.let { KIND.getValue(it) }
        // "1/8 echo, left to right": the echo's, as nothing else is in between.
        val swings = last?.takeIf { (o, _) -> o.fx == LibraryEffect.Echo && words.any { it.w == "sideways" } && words.none { it.w in KIND && it.w != "sideways" } }
        if (swings != null) { swings.second.values[5] = 100f; swings.second.values[6] = 1f; take(setOf("sideways")); lineOf(swings.second)[6] = "from side to side" }
        val named = if (swings != null) emptyList() else if (implied != null) listOf(-1 to implied) else t.withIndex().filter { (_, x) -> x is Word && x.w in KIND && !(x.w == "gain" && nums.none { it.unit == U.Db }) }.map { (i, x) -> i to KIND.getValue((x as Word).w) }
        val first = named.firstOrNull { (_, k2) -> k2.fx != LibraryEffect.Gain } ?: named.firstOrNull()
        val paramOf = last?.takeIf { first == null && (after || c.join != Join.Stop || nums.isNotEmpty()) && belongs(it.first, t) }
        // "Cut 300 by 3 dB": a number that big can only be Hz there.
        val bare = nums.any { it.unit == U.None && abs(it.v) >= 20f } && (nums.any { it.unit == U.Db } || has(EQ_VERBS) || has(setOf("below", "under", "above", "over")))
        val places = bare || nums.any { it.unit == U.Hz } || has(setOf("lowcut", "highcut", "lowshelf", "highshelf"))
        val region = words.firstOrNull { it.w in REGION && !(it.w in setOf("attack", "low", "high") && (first != null || paramOf != null)) }
        val eqish = first == null && paramOf == null && (places || region != null && (nums.any { it.unit == U.Db } || region.w !in MOOD) || nums.any { it.unit == U.Db } && c.join == Join.And && pending.isNotEmpty())

        when {
            first != null && none -> {
                for ((i, kind) in named) { (t.getOrNull(i) as? Word)?.used = true; m.barred += kindred(kind.fx); m.slots.removeAll { it.kind in kindred(kind.fx) }; say("No ${kind.title.lowercase()}") }
                take(NONE)
            }
            first != null -> { effects(t, named, k, words); things++ }
            paramOf != null && paramOf.first.fx == LibraryEffect.Harmony && words.any { it.w in HARMONIES } -> { harmony(paramOf.second, words, t, second = true); tell(paramOf.first, paramOf.second, 1f, true) }
            paramOf != null -> { for (w in words) if (w.w in paramOf.first.sorts) { w.used = true; for ((i, v) in paramOf.first.sorts.getValue(w.w)) if (i !in paramOf.second.fixed) paramOf.second.values[i] = v; lineOf(paramOf.second)[HOW] = listOfNotNull(lineOf(paramOf.second)[HOW], w.w).joinToString(", ") }; bind(paramOf.first, paramOf.second, t, words); tell(paramOf.first, paramOf.second, 1f, false) }
            eqish -> { eq(c, words, nums, region, less, k); things++ }
        }
        moods(words, t, k, none, too, first?.second ?: paramOf?.first)
        if (has(LITTLE + LOTS + LESS + MORE) ) for (w in words) if (w.w in LITTLE || w.w in LOTS || w.w in LESS || w.w in MORE) if (t.any { it.used && it !== w }) w.used = true

        // What is left over was not understood.
        val run = ArrayList<String>()
        fun flush() { if (run.isNotEmpty()) m.lost += run.joinToString(" "); run.clear() }
        for (x in t) if (x.used || x is Word && x.w in MANNERS || x is Word && x.w in PLACE_WORDS && t.any { it.used }) flush() else run += x.text
        flush()
    }

    fun done() {
        for ((slot, set) in lines) {
            val kind = KINDS.first { it.fx == slot.kind }
            if (slot !in m.slots) continue
            m.heard += kind.title + if (set.isEmpty()) "" else ": " + (listOfNotNull(set[HOW]) + set.filterKeys { it != HOW }.values).joinToString(", ")
        }
    }

    private fun say(s: String) { if (s !in m.heard) m.heard += s }

    private fun kindred(fx: LibraryEffect): Set<LibraryEffect> = when (fx) {
        LibraryEffect.Room, LibraryEffect.Plate -> setOf(LibraryEffect.Room, LibraryEffect.Plate, LibraryEffect.Shimmer, LibraryEffect.Spring)
        LibraryEffect.Compressor -> setOf(LibraryEffect.Compressor, LibraryEffect.Fast, LibraryEffect.Opto, LibraryEffect.MultiBand)
        LibraryEffect.Drive -> setOf(LibraryEffect.Drive, LibraryEffect.Tape, LibraryEffect.Tube, LibraryEffect.Crusher)
        else -> setOf(fx)
    }

    /** Whether this is about the effect before it: "…, attack 10 ms". */
    private fun belongs(kind: Kind, t: List<Tok>): Boolean {
        val names = kind.ps.flatMap { it.names.toList() }
        val words = t.filterIsInstance<Word>().map { it.w }
        if (kind.fx == LibraryEffect.Harmony && words.any { it in HARMONIES }) return true
        if (words.any { it in names && !(it in REGION && t.none { n -> n is Num }) }) return true
        // "Plate 2 s, 20%": nothing but a number that fits.
        val nums = t.filterIsInstance<Num>()
        val plain = nums.filter { it.unit in setOf(U.Pct, U.Ms, U.Ratio) }
        if (nums.size == 1 && nums[0].unit == U.Db && nums[0].signed && nums[0].v < 0 && words.all { it in MANNERS } && kind.ps.any { it.under && it.unit == U.Db }) return true
        if (plain.isNotEmpty() && words.all { it in MANNERS } && plain.all { n -> kind.ps.any { it.usual && it.unit == n.unit } }) return true
        if (t.any { it is Num && it.unit == U.Times } && "repeats" in names) return true
        if (after && t.filterIsInstance<Num>().any { n -> kind.ps.any { it.unit == n.unit } }) return words.none { it in REGION || it in LESS }
        if (after && words.any { it in kind.sorts }) return true
        return t.filterIsInstance<Num>().any { n -> n.unit == U.Ratio && kind.ps.any { it.unit == U.Ratio } || n.note != null && kind.fx in TIMES }
    }

    // ---- effects by their names ----

    private fun effects(t: List<Tok>, named: List<Pair<Int, Kind>>, k: Float, words: List<Word>) {
        val fresh = words.any { it.w in setOf("another", "second", "extra", "again") }.also { f -> if (f) for (w in words) if (w.w in setOf("another", "second", "again")) w.used = true }
        // "Plate reverb", "slapback delay": one thing with two names.
        val kinds = ArrayList<Pair<Int, Kind>>()
        for ((i, kind) in named) {
            val w = (t.getOrNull(i) as? Word)?.also { it.used = true }?.w
            // "Stereo delay", "an echo from left to right": the delay's own.
            if ((w == "sideways" || w == "stereo") && named.any { (_, o) -> o.fx == LibraryEffect.Echo } || w == "stereo" && named.size > 1) continue
            val before = kinds.lastOrNull()
            if (before != null && before.second.fx == kind.fx) continue
            if (before != null && before.second.fx in ROOMS && kind.fx == LibraryEffect.Room) continue
            if (before != null && before.second.fx == LibraryEffect.Room && kind.fx in ROOMS && kind.fx != LibraryEffect.Echo) { kinds[kinds.lastIndex] = before.first to kind; continue }
            if (before != null && kind.fx == LibraryEffect.Compressor && before.second.rank == 5) continue
            if (before != null && kind.fx == LibraryEffect.Gain) continue
            kinds += i to kind
        }
        for ((n, one) in kinds.withIndex()) {
            var kind = one.second
            val part = t.subList(if (n == 0) 0 else one.first, if (n == kinds.lastIndex) t.size else kinds[n + 1].first)
            val w = part.filterIsInstance<Word>()
            // Seconds of reverb are a plate's: a room only knows its size.
            if (kind.fx == LibraryEffect.Room && part.any { it is Num && it.unit == U.Ms && it.v >= 300f }) kind = KIND.getValue("plate")
            if (kind.fx == LibraryEffect.Gain) { fader(part, w, k); continue }
            val again = m.slots.lastOrNull { it.kind == kind.fx }?.takeIf { !fresh }
            val s = again ?: m.slot(kind.fx, fresh)
            s.named = true
            m.exact = true
            // The sort first, then how much, then the numbers: each goes over the one before.
            val sorts = t.filterIsInstance<Word>().filter { it.w in kind.sorts && (kinds.size == 1 || it in w) && !(it.w in SPEEDS && kind.ps.any { p -> p.unit == U.Ms && (t.getOrNull(t.indexOf(it) + 1) as? Word)?.w in p.names }) }
            for (x in sorts) { x.used = true; for ((i, v) in kind.sorts.getValue(x.w)) if (i !in s.fixed) s.values[i] = v }
            val amount = k.takeIf { sorts.none { x -> x.w in LITTLE || x.w in LOTS } } ?: 1f
            if (amount != 1f) for ((i, ends) in kind.by) if (i !in s.fixed) s.values[i] = if (amount < 1f) ends.first else ends.second
            if (kind.fx == LibraryEffect.Harmony) harmony(s, w, part)
            if (kind.fx in TIMES && s.note == null && sorts.none { 0 in kind.sorts.getValue(it.w) }) s.note = LibraryEffect.Echo.note.takeIf { kind.fx == LibraryEffect.Echo } ?: LibraryEffect.of(kind.fx.id)?.note
            if (sorts.any { 0 in kind.sorts.getValue(it.w) } && kind.fx in TIMES) s.note = null
            bind(kind, s, part, w)
            if (kind.fx == LibraryEffect.VoiceShifter) pitch(s, part, w, amount)
            last = kind to s
            tell(kind, s, amount, true, sorts.map { it.w })
        }
        // "Half of it", "parallel": how much of the whole effect is heard.
        words.find { it.w == "parallel" }?.let { it.used = true; last?.second?.mix = 0.5f }
    }

    private fun fader(part: List<Tok>, w: List<Word>, k: Float) {
        val n = part.filterIsInstance<Num>().find { it.unit == U.Db }?.also { it.used = true }
        val less = n?.signed != true && w.any { it.w == "quieter" || it.w in LESS && it.w != "clean" }
        m.faderDb = (n?.v ?: if (k < 1f) 1.5f else if (k > 1f) 6f else 3f).coerceIn(-24f, 12f) * if (less) -1 else 1
        for (x in w) if (x.w in LESS || x.w in MORE) x.used = true
        m.heard.removeAll { it.startsWith("The track ") }
        say("The track ${if (m.faderDb < 0) "down" else "up"} ${neat(abs(m.faderDb))} dB, at its fader")
    }

    private val TIMES = setOf(LibraryEffect.Echo, LibraryEffect.Gater, LibraryEffect.Pumper, LibraryEffect.Reverser)

    private fun harmony(s: Slot, w: List<Word>, whole: List<Tok>, second: Boolean = false) {
        val steps = w.mapNotNull { x -> HARMONIES[x.w]?.let { x to it } } + whole.filter { it is Num && it.unit == U.Octave }.map { it to 7 }
        val down = w.any { it.w in setOf("down", "below", "lower", "under") }.also { d -> if (d) for (x in w) if (x.w in setOf("down", "below", "lower", "under")) x.used = true }
        for ((i, one) in steps.take(2).withIndex()) { one.first.used = true; s.values[if (second) 3 else 2 + i] = one.second.toFloat() * if (down) -1 else 1; if (i == 0 && !second) s.values[3] = 0f }
        for (x in w) if (x.w == "up" || x.w == "above") x.used = true
    }

    private fun pitch(s: Slot, part: List<Tok>, w: List<Word>, amount: Float) {
        val down = w.any { it.w in LESS || it.w in setOf("deep", "deeper", "low", "below") }
        for (x in w) if (x.w in setOf("deep", "low", "high", "up", "down", "higher", "lower", "below", "octave", "octaves")) x.used = true
        val formant = w.any { it.w.startsWith("formant") }
        val at = if (formant && w.none { it.w == "pitch" }) 1 else 0
        part.filterIsInstance<Num>().find { it.unit == U.Octave }?.let { n -> n.used = true; s.values[at] = 12f * abs(n.v); s.fixed += at }
        if (at !in s.fixed) s.values[at] = if (w.any { it.w.startsWith("octave") }) 12f else if (amount < 1f) 2f else if (amount > 1f) 7f else 4f
        val signed = part.filterIsInstance<Num>().any { it.signed }
        if (!signed) s.values[at] = abs(s.values[at]) * if (down) -1 else 1
    }

    /** Gives every number in [part] to the setting it was said for. */
    private fun bind(kind: Kind, s: Slot, part: List<Tok>, words: List<Word>) {
        val names = kind.ps.flatMap { p -> p.names.map { it to p } }.toMap()
        fun paramAt(i: Int): P? = (part.getOrNull(i) as? Word)?.let { names[it.w] }
        val spots = part.indices.filter { paramAt(it) != null && !(paramAt(it)!!.i == 0 && (part[it] as Word).w in kind.names) }
        val numbers = part.indices.filter { part[it] is Num && !part[it].used }
        // "Attack 10 ms" or "10 ms attack": as the first of them goes, so go the rest.
        val told = numbers.firstOrNull { i -> spots.any { paramAt(it)!!.unit == (part[i] as Num).unit } } ?: numbers.firstOrNull()
        val nameFirst = spots.isNotEmpty() && told != null && spots.first() < told
        val claimed = HashSet<Int>()
        for ((n, i) in numbers.withIndex()) {
            val num = part[i] as Num
            fun fits(p: P) = p.unit == num.unit || num.unit == U.None || num.note != null && p.unit == U.Ms && p.i == 0 || num.unit == U.Pct && p.unit == U.None || num.unit == U.Times && p.names.contains("repeats") || num.unit == U.None && p.unit == U.Pct
            val from = if (n == 0) 0 else numbers[n - 1] + 1; val until = if (n == numbers.lastIndex) part.size else numbers[n + 1]
            val near = if (nameFirst) spots.lastOrNull { it in from until i && it !in claimed } ?: spots.firstOrNull { it in i + 1 until until && it !in claimed && n == numbers.lastIndex }
            else spots.firstOrNull { it in i + 1 until until && it !in claimed } ?: spots.lastOrNull { it in from until i && it !in claimed }
            var p = near?.let { paramAt(it) }?.takeIf(::fits)
            if (p != null) { claimed += near!!; (part[near] as Word).used = true }
            // "3 dB of compression": how far loud words are held down, worked back to where it starts.
            if (p == null && kind.fx == LibraryEffect.Compressor && num.unit == U.Db && num.v > 0f) {
                num.used = true
                for (w in words) if (w.w in setOf("reduction", "gain", "off")) w.used = true
                val ratio = s.values[1].coerceAtLeast(1.5f)
                s.values[0] = round(LOUD_WORDS - num.v / (1 - 1 / ratio)); s.fixed += 0
                lineOf(s)[0] = "about ${neat(num.v)} dB off loud words"
                continue
            }
            if (p == null && num.unit == U.Times) p = kind.ps.find { "repeats" in it.names }
            // A long time is a tail, a short one what comes before it.
            if (p == null && inSeconds(kind.fx, 0) && num.unit == U.Ms && num.v >= 300f) p = kind.ps[0]
            if (p == null) p = kind.ps.firstOrNull { it.usual && it.i !in s.fixed && it.unit == num.unit } ?: kind.ps.firstOrNull { it.usual && it.i !in s.fixed && fits(it) } ?: kind.ps.firstOrNull { it.usual && fits(it) }
            if (p == null) {
                // A percentage is something every effect has.
                if (num.unit == U.Pct && kind.ps.none { it.unit == U.Pct }) { num.used = true; s.mix = (num.v / 100f).coerceIn(0f, 1f); lineOf(s)[MIXED] = "${neat(num.v)}% of it"; m.exact = true }
                continue
            }
            num.used = true
            m.exact = true
            var v = num.v
            if (num.note != null) {
                if (kind.fx in TIMES) { s.note = num.note; s.fixed += p.i; lineOf(s)[p.i] = num.note.title; continue }
                v = num.note.ms(m.bpm)
            }
            if (num.unit == U.Times) v = 100f * 0.1f.pow(1f / v.coerceAtLeast(1f))
            if (num.unit == U.Pct && p.unit == U.None) v /= 10f
            if (p.under && v > 0f) v = -v
            if (inSeconds(kind.fx, p.i) && (num.unit == U.Ms)) v /= 1000f
            if (p.i == 0 && kind.fx in TIMES) s.note = null
            val (w, whole) = m.fit(kind.fx, p.i, v)
            s.values[p.i] = w
            s.fixed += p.i
            if (p.under && kind.fx != LibraryEffect.Limiter) m.byLevel = true
            // A limiter's push goes along with its ceiling.
            if (kind.fx == LibraryEffect.Limiter && p.i == 1 && 0 !in s.fixed) s.values[0] = minOf(s.values[0], w)
            val shown = said(p, if (inSeconds(kind.fx, p.i)) w * 1000f else w, null)
            val name = when { p.unit == U.Ratio || p.usual && p.unit != U.Ms && p.unit != U.None && kind.ps.count { it.unit == p.unit } == 1 -> ""; kind.fx == LibraryEffect.Compressor && p.i == 0 -> "from "; else -> p.say + " " }
            if (num.unit == U.Times) { lineOf(s)[p.i] = "${neat(num.v)} repeats"; continue }
            lineOf(s)[p.i] = if (whole) name + shown else "$name$shown, as far as it goes"
        }
        // "Fast attack": a word for a number.
        for (i in part.indices) {
            val w = part[i] as? Word ?: continue
            if (w.used) continue
            val p = paramAt(i + 1)?.takeIf { it.unit == U.Ms && it.i !in s.fixed } ?: continue
            val v = SPEEDS[w.w]?.let { if (p.names.contains("release") || p.names.contains("decay")) it.second else it.first } ?: continue
            w.used = true; part[i + 1].used = true
            s.values[p.i] = v; s.fixed += p.i; lineOf(s)[p.i] = "${w.w} ${p.say}"
        }
    }

    private fun lineOf(s: Slot) = lines.find { it.first === s }?.second ?: LinkedHashMap<Int, String>().also { lines += s to it }

    private fun tell(kind: Kind, s: Slot, amount: Float, named: Boolean, sorts: List<String> = emptyList()) {
        val line = lineOf(s)
        val how = sorts.filter { it !in kind.names || it in setOf("slapback", "pingpong", "hall", "church", "cathedral", "cave", "fuzz", "choir", "bathroom") }.map { if (it == "pingpong") "ping pong" else if (it.startsWith("bounc") || it == "sideways") "from side to side" else it }.distinct()
        if (named) {
            val text = (how + (if (amount < 1f) listOf("a little") else if (amount > 1f) listOf("a lot") else emptyList())).joinToString(", ")
            if (text.isNotEmpty()) line[HOW] = text
            if (kind.fx == LibraryEffect.VoiceShifter) { for (i in 0..1) if (s.values[i] != 0f) line[i] = (if (i == 1) "singer " else if (s.values[1] != 0f) "pitch " else "") + said(kind.ps[i], s.values[i], null) }
            if (kind.fx == LibraryEffect.Harmony) line[2] = listOf(s.values[2], s.values[3]).filter { it != 0f }.joinToString(" and ") { stepName(it.toInt()) }
        }
    }

    // ---- places in the sound ----

    private fun eq(c: Clause, words: List<Word>, nums: List<Num>, region: Word?, less: Boolean, k: Float) {
        if (eqAt == 0) eqAt = things
        fun has(vararg w: String) = words.any { it.w in w }
        for (w in words) if (w.w in PLACE_WORDS) w.used = true
        // Without a unit, a big number beside a place is Hz and a small one dB.
        var at = nums.find { it.unit == U.Hz }
        var by = nums.find { it.unit == U.Db }
        for (n in nums) if (n.unit == U.None && n !== at && n !== by) { if (at == null && abs(n.v) >= 20f) at = n else if (by == null && abs(n.v) <= 24f && !has("q")) by = n }
        val q = words.indexOfFirst { it.w == "q" }.takeIf { it >= 0 }?.let { nums.find { n -> n.unit == U.None && n !== at && n !== by } }
        at?.used = true; by?.used = true; q?.used = true
        val own = words.any { it.w in LESS || it.w in MORE } || by?.signed == true
        val down = if (by?.signed == true) by.v < 0 else if (own) less && !(has("boost", "add", "more", "raise", "increase") && !has("no", "not", "too")) else if (c.join == Join.And && lastSign != 0) lastSign < 0 else false
        if (own) lastSign = if (down) -1 else 1
        for (w in words) if (w.w in LESS || w.w in MORE || w.w in LITTLE || w.w in LOTS) w.used = true
        val asked = by?.v?.let { abs(it) }
        val far = m.fit(LibraryEffect.PictureEq, 4, asked ?: 0f)
        val size = asked?.let { far.first } ?: 0f
        val most = if (asked != null && !far.second) ", as far as it goes" else ""
        val sign = if (down) -1 else 1
        fun move(what: String, db: Float) = "${if (db < 0) "Cut" else "Boost"} $what by ${neat(abs(db))} dB$most"

        if (has("lowcut", "highcut")) by?.used = false  // how steep it is can't be set
        val hz = at?.v
        if (at != null || by != null) m.exact = true
        when {
            has("lowcut") || hz != null && by == null && less && region?.w?.let { REGION[it] } in setOf(Region.Lows, Region.Sub, Region.Boom) || hz != null && by == null && has("below", "under") && (less || !own) -> { val (f, whole) = m.fit(LibraryEffect.PictureEq, 0, hz ?: if (k < 1f) 80f else if (k > 1f) 160f else 100f); m.lowCut = f; m.cutsExact += true; m.exact = true; say("Nothing below ${hz(f)}" + if (whole) "" else ", as far as it goes"); region?.used = true }
            has("highcut") || hz != null && by == null && less && region?.w?.let { REGION[it] } in setOf(Region.Highs, Region.Air) || hz != null && by == null && has("above", "over") && (less || !own) -> { val (f, whole) = m.fit(LibraryEffect.PictureEq, 14, hz ?: if (k < 1f) 12_000f else if (k > 1f) 5000f else 8000f); m.highCut = f; m.cutsExact += false; m.exact = true; say("Nothing above ${hz(f)}" + if (whole) "" else ", as far as it goes"); region?.used = true }
            has("highshelf") || has("shelf") && (hz ?: 8000f) >= 1000f || hz != null && region?.w?.let { REGION[it] } in setOf(Region.Highs, Region.Air) || hz != null && has("above", "over") || hz != null && hz > 12_000f && at?.to == null -> { val f = m.fit(LibraryEffect.PictureEq, 12, hz ?: 8000f).first; val d = sign * (if (by != null) size else 3f * k); m.shelf(true, f, d, true); region?.used = true; say(move("everything above ${hz(f)}", d)) }
            has("lowshelf") || has("shelf") || hz != null && region?.w?.let { REGION[it] } in setOf(Region.Lows, Region.Sub) || hz != null && has("below", "under") || hz != null && hz < 80f -> { val f = m.fit(LibraryEffect.PictureEq, 1, hz ?: 150f).first; val d = sign * (if (by != null) size else 3f * k); m.shelf(false, f, d, true); region?.used = true; say(move("everything below ${hz(f)}", d)) }
            hz != null -> {
                val to = at!!.to
                val mid = if (to != null) sqrt(hz * to) else hz
                val wide = when { q != null -> q.v; to != null -> (mid / (to - hz)).coerceIn(0.3f, 10f); has("notch", "narrow", "tight", "surgical") -> 5f; has("broad", "wide", "gentle") -> 0.6f; else -> 1f }
                for (w in words) if (w.w in setOf("notch", "narrow", "tight", "surgical", "broad", "wide", "gentle", "small") || w.w in REGION) w.used = true
                val d = sign * (if (by != null) size else if (has("notch")) 9f else 3f * k)
                // Two or three places with one number after the last of them.
                if (by != null && c.join == Join.And) for (b in pending) { b.db = d; m.heard[b.line] = move(hz(b.hz), d) }
                pending.clear()
                val b = Bell(mid.coerceIn(80f, 12_000f), d, wide, true, line = m.heard.size)
                m.bells += b
                if (by == null) pending += b
                m.heard += move(if (to != null) "${hz(hz)} to ${hz(to)}" else hz(mid), d) + if (q != null) ", Q ${neat(q.v)}" else ""
            }
            region != null -> region(REGION.getValue(region.w), words, by != null, if (by != null) size else 0f, own, down, k, most)
            by != null && pending.isNotEmpty() -> { for (b in pending) { b.db = sign * size; m.heard[b.line] = move(hz(b.hz), b.db) }; pending.clear() }
            else -> { by?.used = false; at?.used = false; q?.used = false }
        }
        if (hz == null) pending.clear()
    }

    private fun region(r: Region, words: List<Word>, counted: Boolean, size: Float, own: Boolean, down: Boolean, k: Float, most: String) {
        for (w in words) if (REGION[w.w] == r) w.used = true
        // Nobody asks for mud: named alone it is a complaint.
        val minus = words.any { it.w == "restrained" } || if (r.bad) !(own && !down && words.any { it.w in setOf("more", "add", "boost") }) else own && down
        val d = (if (minus) -1 else 1) * if (counted) size else 3f * k
        val what = if (r.bad) r.title else "the ${r.title}"
        when (r) {
            Region.Ess -> { val s = m.slot(LibraryEffect.DeEsser); s.named = true; if (counted) s.values[0] = -28f - size; say("Softer S sounds") }
            Region.Hiss -> { val s = m.slot(LibraryEffect.Gate); s.named = true; say("Silence between the words, against noise. It stays under them: Clean noise takes it out of the recording") }
            Region.Boom -> if (counted) { m.shelf(false, r.hz, d, true); say("Cut boom by ${neat(size)} dB$most") } else { m.lowCut(if (k > 1f) 140f else 110f); m.shelf(false, 160f, -2f * k); say("Less boom") }
            else -> {
                if (r.q == 0f) m.shelf(r.hz > 1000f, r.hz, d, counted) else if (counted) m.bells += Bell(r.hz, d, r.q, true) else m.bell(r.hz, d, r.q)
                say(if (counted) "${if (d < 0) "Cut" else "Boost"} $what by ${neat(abs(d))} dB$most" else "${if (d < 0) "Less" else "More"} ${r.title}")
            }
        }
        if (!counted) m.exact = m.exact || true
    }

    // ---- moods ----

    private fun moods(words: List<Word>, t: List<Tok>, k: Float, none: Boolean, too: Boolean, kind: Kind?) {
        val some = words.filter { !it.used && it.w in MOOD && (kind == null || it.w !in LITTLE && it.w !in LOTS) }
        for ((n, w) in some.withIndex()) {
            val mood = MOOD.getValue(w.w)
            // "Really heavy" is heavy a lot; "small room" was the room's.
            if (some.size > 1 && (w.w in LOTS || w.w in LITTLE) && n < some.lastIndex) continue
            w.used = true
            val alone = words.count { (it.w in LITTLE || it.w in LOTS) && it !== w }
            val strong = if (alone == 0) 1f else k
            if (none || too || words.any { it.w == "less" }) {
                // The other way round, where there is one.
                val turned = OTHER[mood]
                when {
                    mood == Mood.Dry -> { say("Not dry: a little room"); m.fx(LibraryEffect.Room, mapOf(3 to 12f)) }
                    turned != null -> { turned(m, strong); say("Less ${mood.title.lowercase()}") }
                    else -> { w.used = false }
                }
                continue
            }
            mood.does(m, strong)
            m.moods += mood.title
            say(mood.title + (if (strong < 1f) ", a little" else if (strong > 1f) ", a lot" else "") + ": " + WHAT.getValue(mood))
            things++
        }
        for (w in words) if (w.used && w.w in MOOD) for (x in words) if ((x.w in NONE || x.w in LITTLE || x.w in LOTS) && some.isNotEmpty()) x.used = true
    }

    private companion object {
        val IMPLIED = mapOf("threshold" to "compressor", "thresh" to "compressor", "ratio" to "compressor", "makeup" to "compressor", "feedback" to "delay", "repeats" to "delay", "predelay" to "plate", "decay" to "plate", "damping" to "reverb")
        const val HOW = -2
        const val MIXED = 90

        /** Where the louder words of a voice brought to [RACK_VOICE_DB] stand. */
        const val LOUD_WORDS = -14f
        val SPEEDS = mapOf("fast" to (3f to 50f), "quick" to (3f to 50f), "short" to (3f to 50f), "slow" to (30f to 400f), "long" to (30f to 400f), "medium" to (10f to 120f))
        val OTHER: Map<Mood, (Making, Float) -> Unit> = mapOf(
            Mood.Dark to { m, k -> m.shelf(true, 8000f, 3f * k) }, Mood.Bright to { m, k -> m.shelf(true, 8000f, -3f * k) }, Mood.Warm to { m, k -> m.shelf(false, 200f, -2f * k) },
            Mood.Thin to { m, k -> m.shelf(false, 180f, 3f * k) }, Mood.Thick to { m, k -> m.shelf(false, 180f, -3f * k) }, Mood.Deep to { m, k -> m.shelf(false, 140f, -3f * k) },
            Mood.Wide to { m, _ -> m.fx(LibraryEffect.Width, mapOf(0 to 60f)) }, Mood.Narrow to { m, _ -> m.fx(LibraryEffect.Width, mapOf(0 to 130f)) }, Mood.Airy to { m, k -> m.shelf(true, 12_000f, -3f * k) },
            Mood.Under to { m, k -> m.shelf(true, 6000f, 4f * k); m.bell(300f, -2f, 1f) }, Mood.Far to { m, _ -> m.bar(ROOMS, "") }, Mood.Dirty to { m, _ -> m.bar(setOf(LibraryEffect.Drive, LibraryEffect.Tape, LibraryEffect.Tube, LibraryEffect.Crusher), "") },
            Mood.Forward to { m, _ -> m.shelf(true, 6000f, -1.5f) },
        )
        /** The mood's line: what it comes to, so that nobody has to guess. */
        val WHAT: Map<Mood, String> = mapOf(
            Mood.Dark to "softer top, more weight", Mood.Bright to "more top and presence", Mood.Warm to "fuller lows, tube colour", Mood.Airy to "a lift over 12 kHz, no rumble", Mood.Crisp to "less mud, clearer words", Mood.Clean to "tidy lows, an even level, softer S sounds",
            Mood.Thick to "more lows, tape, a quiet double", Mood.Thin to "the lows cut away", Mood.Deep to "more weight below", Mood.Wide to "a second take on each side, wider stereo", Mood.Narrow to "all in the middle", Mood.Far to "a big room, softer edges", Mood.Close to "even and full, no room around it",
            Mood.Dry to "no echo, no reverb", Mood.Dreamy to "a long plate, echoes, a soft chorus", Mood.Space to "shimmer, a slow phaser, echoes", Mood.Dirty to "drive and bite", Mood.Angry to "squeezed hard, an edge of drive", Mood.Smooth to "a slow compressor, softer S sounds and top", Mood.Punchy to "a tight compressor that lets the start of words through",
            Mood.Forward to "an even level, presence, a firm push", Mood.Lofi to "worn tape, a narrow sound", Mood.Radio to "through an old radio", Mood.Phone to "through a phone", Mood.Under to "the top gone, slightly swaying", Mood.Demon to "pitched down, a bigger singer, drive", Mood.Chipmunk to "pitched up, a smaller singer", Mood.DeepVoice to "pitched down, a bigger singer", Mood.HighVoice to "pitched up a little, a smaller singer",
            Mood.Haunted to "a long dark tail, a slight sway, echoes", Mood.Epic to "a hall, an echo on the beat, wider", Mood.Trippy to "phaser, chorus, echoes from side to side", Mood.Icy to "a cold top, less body, a little shimmer", Mood.Sad to "a dark plate and one echo", Mood.Trap to "tight and bright, 1/8 echoes, a small room",
            Mood.Drill to "tight and forward, a dark room", Mood.BoomBap to "tape and a small room", Mood.Rnb to "a smooth compressor, air, a plate", Mood.Pop to "bright, even, a quiet double, a short plate", Mood.Rock to "squeezed, driven, a live room", Mood.Eighties to "a chorus and a big plate", Mood.Phonk to "hot tape, drive, a narrow sound",
        )
    }
}
