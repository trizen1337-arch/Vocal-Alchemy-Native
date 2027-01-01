package org.paw.app.barvis

/** Only a unique exact name can outrank a role. An explicit name never falls back to selection. */
internal fun <T> List<T>.target(word: String, selected: Int?, id: (T) -> Int, name: (T) -> String, matchesRole: (T) -> Boolean): T? {
    if (word.isBlank()) return singleOrNull { id(it) == selected }
    val exact = filter { name(it).trim().equals(word.removePrefix("="), ignoreCase = true) }
    if (exact.isNotEmpty() || word.startsWith("=")) return exact.singleOrNull()
    return singleOrNull(matchesRole)
}

private val namedSwitch = Regex("""^(mute|unmute|solo) (?:the |my )?(.+)$""")
private val namedVolume = Regex("""^turn (?:the |my )?(.+) (up|down)$""")

/** Retain literal names that the role vocabulary would otherwise drop or shorten. */
internal fun explicitMix(line: String): Step? {
    val text = line.trim().lowercase().trimEnd('.', '!', '?')
    val toggle = namedSwitch.matchEntire(text)
    val match = toggle ?: namedVolume.matchEntire(text) ?: return null
    val (verb, raw) = match.destructured
    val volume = toggle == null
    val name = if (volume) verb else raw
    if (name.isBlank() || name in setOf("this", "it", "this track", "that track", "selected track", "track", "me") ||
        name in TRACK_WORDS || name == "lead vocal" || name.matches(Regex("track (one|two|three|[1-4])"))) return null
    val literal = "=" + name.removeSurrounding("\"")
    return when {
        volume -> Step(Act.Volume, "$literal $raw")
        verb == "solo" -> Step(Act.Solo, literal)
        verb == "unmute" -> Step(Act.Mute, "$literal on")
        else -> Step(Act.Mute, literal)
    }
}

internal fun nextInSong(empty: Boolean, vocal: Boolean, accompaniment: Boolean): Next {
    fun one(a: Act) = listOf(Step(a))
    return when {
        empty -> Next("Start with a beat or a recording.", "Add a beat" to one(Act.AddBeat), "Make drums" to one(Act.AddDrums), "Record" to one(Act.Record))
        !vocal -> Next("Listen to the arrangement, or check the balance in the mixer.", "Play" to one(Act.Play), "Mixer" to one(Act.Mixer))
        !accompaniment -> Next("Listen to the vocal on its own or add a backing track.", "Play" to one(Act.Play), "Add a beat" to one(Act.AddBeat))
        else -> Next("Check how the voice sits with the music before exporting.", "Mixer" to one(Act.Mixer), "Mastering" to one(Act.Mastering), "Export" to one(Act.Export))
    }
}

internal val mixEdits = setOf(Act.Mute, Act.Solo, Act.Volume)

/** A partial parse must not redirect a named edit onto the selected track. */
internal fun checkMixRequest(line: String, steps: List<Step>): String? {
    val edit = steps.singleOrNull { it.act in mixEdits } ?: return null
    val text = line.trim().lowercase()
    if (Regex("""\b(?:do not|don['’]?t|never|cancel)\b""").containsMatchIn(text))
        return "No change. Ask for the edit you want."
    if (steps.size == 1 && Regex("""\b(?:and|or|then|both|all)\b|,""").containsMatchIn(text))
        return "Which track? Ask for one edit at a time."
    if (edit.act == Act.Volume && Regex("""\d\s*(?:db|decibels?|%)""").containsMatchIn(text))
        return "I move the fader in 3 dB steps. Use the mixer for an exact value."
    val implicit = edit.slot in setOf("", "on", "up", "down")
    if (implicit && !Regex("""\b(?:this|that|it|selected|current)\b""").containsMatchIn(text) &&
        text !in setOf("mute", "unmute", "solo", "volume up", "volume down", "louder", "quieter"))
        return "Which track? Select it, then ask about this track."
    return null
}
