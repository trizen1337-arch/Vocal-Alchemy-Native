package org.paw.app.barvis

// What stands on the card for a line, the same on the phone and on the website:
// the words, and what the buttons under them do. The screens only draw it.

/** A button under an answer: it does [steps], explains [how], or opens a [tutorial] / [guide]. */
class Choice(
    val label: String,
    val steps: List<Step> = emptyList(),
    val how: HowTo? = null,
    val main: Boolean = false,
    val tutorial: String? = null,
    val guide: String? = null,
)

/** An answer. With [go] there is nothing to read: it is done, and the card closes. */
class Reply(
    val text: String,
    val title: String? = null,
    val buttons: List<Choice> = emptyList(),
    val go: List<Step> = emptyList(),
    /** He had nothing to offer, so the examples stand there again. */
    val examples: Boolean = false,
    /** What he took the line for, in the ids of Acts.kt and HowTo.kt. */
    val took: String,
    val tutorial: String? = null,
    val guide: String? = null,
)

/** The next thing worth doing, from what is in the song or in the studio: why, and one or two ways to do it. */
class Next(val why: String, vararg ways: Pair<String, List<Step>>) { val ways: List<Pair<String, List<Step>>> = ways.toList() }

/** With no song open: go on with the [newest], or begin. */
fun nextOutside(newest: String?): Next = if (newest == null) Next("Nothing in your studio yet. Have a beat made for you, or record straight away.", "Make a beat" to listOf(Step(Act.MakeBeat)), "Record" to listOf(Step(Act.NewSong)))
    else Next("You were working on “$newest”. Go on there, or hear what others made and judge it.", "Open “$newest”" to listOf(Step(Act.OpenSong)), "Judge new music" to listOf(Step(Act.Judge)))

/** One of each kind: a place, a thing to do and a question. */
val EXAMPLES_IN_APP = listOf("Let's go record", "Make a beat", "What did judges say?", "How do I tune my voice?")
val EXAMPLES_IN_SONG = listOf("Turn the voice up", "Mix for me", "Dark with a little echo", "How do I cut the start?")

const val BARVIS_ASKS = "Where to, or what do you need?"
const val BARVIS_LINE = "Say what you want, he opens it"
private val vstFormat = Regex("""\bvst(?:[ -]?[23])?s?\b""", RegexOption.IGNORE_CASE)
private const val WINDOWS_PLUGINS =
    "Windows x64 preview supports trusted stereo VST3s with your user permissions. Stop recording and exporting first. " +
    "Use Effects → + VST3 on audio, return or master, or Keys → VST3 → Instrument. One per strip, four per project. " +
    "No automation, tempo sync or external sidechains. Remove inserts for monitoring. Bypass keeps the delay. " +
    "Settings stay on this PC by project folder. Confirm Load effects on reopen. Share rendered WAV stems, not plug-in state or other DAW projects."

private const val DIDNT_GET = "I didn't get that. Say it another way, or try one of these."

/** Answers [line]. [next] is asked for only when somebody wants to know what to do now. */
fun Barvis.reply(line: String, where: Where, names: Collection<String> = emptyList(), next: () -> Next? = { null }, taking: Boolean = false, lessonsOpen: Boolean = true): Reply {
    if (!taking) Tutorials.reply(line, lessonsOpen)?.let { return it }
    // The trained ear can otherwise rank generic Effects or unrelated help
    // above the explicit format, especially in questions.
    val h = if (vstFormat.containsMatchIn(line)) Heard.No(Cannot.Plugins) else hear(line, where, names)
    // While a take runs it is the only thing that matters: stop, and nothing else.
    if (taking) return if (h is Heard.Do && h.steps.size == 1 && h.steps[0].act in STOPS) Reply("", go = listOf(Step(Act.Stop)), took = Act.Stop.id) else Reply("You're recording. Say stop, or tap the red button first", took = h.took())
    if (h is Heard.Do && h.steps.any { it.act == Act.WhatNow }) {
        val n = next() ?: return Reply("You're all set here. Play it back, or start something new.", buttons = listOf(Choice(Act.NewSong.title, listOf(Step(Act.NewSong)))), took = Act.WhatNow.id)
        return Reply(n.why, buttons = n.ways.mapIndexed { i, (label, steps) -> Choice(label, steps, main = i == 0) }, took = Act.WhatNow.id)
    }
    return when (h) {
        // What is theirs to tap is shown before it opens, not run into.
        is Heard.Do -> if (h.steps.none { it.act.kind == Kind.Yours }) Reply("", go = h.steps, took = h.took())
            else Reply("That one is yours to tap. I'll show you where.", buttons = listOf(Choice("Show me", h.steps, main = true)), took = h.took())
        is Heard.Which -> Reply("Which one?", buttons = h.any.mapNotNull { it.choice() }, took = h.took())
        is Heard.Explain -> explain(h.how)
        is Heard.No -> if (h.what == Cannot.Plugins && hasVst()) Reply(WINDOWS_PLUGINS, took = h.took()) else Reply(h.what?.answer ?: "Deivox can't do that, as far as I know.", buttons = listOfNotNull(h.what?.act?.let { Choice(it.button(), listOf(Step(it))) }), took = h.took())
        is Heard.Lost -> if (h.near.isEmpty()) Reply(DIDNT_GET, examples = true, took = h.took())
            else Reply("I didn't get that. Was it one of these?", buttons = h.near.mapNotNull { Heard.Do(listOf(it)).choice() }, took = h.took())
    }
}

fun explain(how: HowTo): Reply = Reply(how.answer, title = how.title, buttons = listOfNotNull(how.act?.let { Choice(it.button(), listOf(Step(it)), main = true) }), took = "how:" + how.id)

/** In short, for a report: ids, never the names or words that were in the line. */
private fun Heard.took(): String = when (this) {
    is Heard.Do -> steps.joinToString("+") { it.act.id }
    is Heard.Explain -> "how:" + how.id
    is Heard.No -> "cant" + (what?.let { ":" + it.name } ?: "")
    is Heard.Which -> "which " + any.joinToString(" or ") { it.took() }
    is Heard.Lost -> "nothing" + if (near.isEmpty()) "" else ", near " + near.joinToString(" or ") { it.act.id }
}

/** What stands on a button: what is theirs to tap is only shown. */
private fun Act.button(): String = if (kind == Kind.Yours) "Show me" else title

private fun Heard.choice(): Choice? = when (this) {
    is Heard.Do -> Choice(steps.joinToString(", then ") { s -> if (s.slot.isNotEmpty() && s.act !in WHOLE_LINE) "${s.act.title}: ${s.slot}" else s.act.title }, steps)
    is Heard.Explain -> Choice("How to: ${how.title.replaceFirstChar { it.lowercase() }}", how = how)
    else -> null
}
private val STOPS = setOf(Act.Stop, Act.Pause, Act.MusicPause)
private val WHOLE_LINE = setOf(Act.SaySound, Act.MixForMe)

// Doing it --------------------------------------------------------------------

/** Acts after which a song is on the screen, a moment later. */
val OPENS_SONG = setOf(Act.NewSong, Act.OpenSong, Act.Write)

/**
 * Does [steps] one after the other with [act]. What needs a song that is only
 * now being opened goes to [later], to be done when it stands there; what
 * belongs outside the open song goes to [elsewhere] with all that follows.
 */
fun runSteps(steps: List<Step>, act: (Step) -> Done, later: (List<Step>) -> Unit = {}, elsewhere: ((List<Step>) -> Done)? = null): Done {
    if (steps.count { it.act in mixEdits } > 1)
        return Done.Not("Ask for one mixer change at a time so you can check and undo each one.")
    val history = mutableListOf<String>()
    fun report(reason: String) = Done.Not((history + reason).joinToString(" "))
    for ((i, s) in steps.withIndex()) {
        val rest = steps.drop(i + 1)
        if (s.act in OPENS_SONG && rest.any { !it.act.inSong })
            return report("Ask for the outside steps separately. I didn't open a song.")
        if (rest.isNotEmpty() && s.act in setOf(Act.Record, Act.Retake, Act.AddBeat, Act.Export))
            return report("Ask for ${s.act.title} separately or last. I stopped before that step.")
        when (val d = act(s)) {
            is Done.Yes -> {
                if (s.act in OPENS_SONG && rest.isNotEmpty()) {
                    later(rest)
                    return Done.Yes((history + "Requested ${s.act.title}. The next steps need the song to open.").joinToString(" "))
                }
                if (d.say != null) history += d.say
                else if (steps.size > 1) history += "Requested ${s.act.title}."
            }
            is Done.Not -> return report(d.why)
            Done.Elsewhere -> {
                val out = elsewhere?.invoke(steps.drop(i))
                return when (out) {
                    is Done.Not -> report(out.why)
                    is Done.Yes -> Done.Yes((history + listOfNotNull(out.say)).joinToString(" ").ifBlank { null })
                    else -> report(if (s.act.inSong) "Open a song first, then I can do that" else "That's outside this song")
                }
            }
        }
    }
    return Done.Yes(history.joinToString(" ").ifBlank { null })
}

/** Steps as one line of text, for handing them from one side of the website to the other. */
fun List<Step>.packed(): String = joinToString("\n") { it.act.id + "\t" + it.slot.replace('\n', ' ').replace('\t', ' ') }
fun unpacked(text: String): List<Step> = text.split('\n').map { line ->
    if ('\t' !in line) return emptyList()
    val act = Act.byId[line.substringBefore('\t')] ?: return emptyList()
    Step(act, line.substringAfter('\t'))
}

/** Never choose the first of multiple songs that share a name or prefix. */
fun <T> List<T>.songNamed(name: String, title: (T) -> String): T? {
    if (name.isBlank()) return firstOrNull()
    val said = plainName(name)
    if (said.isEmpty()) return null
    val exact = filter { plainName(title(it)) == said }
    return if (exact.isNotEmpty()) exact.singleOrNull()
    else if (said.length >= 3) singleOrNull { plainName(title(it)).startsWith(said) } else null
}

// Learning from what people really say ------------------------------------------------

/** What goes out when somebody says "That's not what I meant" and then "Send it": the line and what he made of it, and nothing else. */
class Miss(val line: String, val where: Where, val took: String) {
    val title: String get() = "Barvis misheard: “${line.take(200)}”"
    val details: String get() = "Barvis\nAsked ${if (where == Where.Song) "in a song" else "outside a song"}\nTook it for: $took"
}

// Match only at the command boundary. Names, lyrics and message bodies stay intact.
private val leadIn = Regex("""^(?:(?:hey|yo|okay|ok|uh|um|barvis|jarvis|bar vis|could you|can you|would you|please|go ahead and|do me a favor and)\b[\s,.!?-]+)+""", RegexOption.IGNORE_CASE)
private val negated = Regex("""\b(?:don['’]?t|do not|never|no|instead|cancel|not)\b""", RegexOption.IGNORE_CASE)
private val studioRequest = Regex("""(?:open|launch|take me to|pull up) (?:the )?(?:d a w|daw|door|doll|dog|studio)""", RegexOption.IGNORE_CASE)
private val feedRequest = Regex("""(?:open|show me|pull up|take me to) (?:the |my )?(?:feed|feet)""", RegexOption.IGNORE_CASE)

/** Speech has no reliable cross-provider confidence scale. Preview every action. */
fun Barvis.spoken(line: String, where: Where, names: Collection<String> = emptyList(), next: () -> Next? = { null }, taking: Boolean = false, lessonsOpen: Boolean = true): Reply {
    val request = line.trim().replaceFirst(leadIn, "").trimEnd('.', ',', '!', '?')
    if (negated.containsMatchIn(request) || request.isBlank()) {
        return Reply("Please say or type one action you want me to take.", took = "nothing")
    }
    val command = when {
        studioRequest.matches(request) -> "open the studio"
        feedRequest.matches(request) -> "open the feed"
        else -> request
    }
    val answer = reply(command, where, names, next, taking, lessonsOpen)
    if (answer.go.isEmpty()) return answer
    val choice = Heard.Do(answer.go).choice() ?: return Reply(DIDNT_GET, took = "nothing")
    return Reply("Is this what you meant?", buttons = listOf(choice), took = answer.took)
}
