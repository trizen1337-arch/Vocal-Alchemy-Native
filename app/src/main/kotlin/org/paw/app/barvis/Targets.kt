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
