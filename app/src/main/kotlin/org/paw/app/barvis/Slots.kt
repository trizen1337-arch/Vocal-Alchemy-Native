package org.paw.app.barvis

// Who, what and how much: taken out of the line once it is clear what is to be
// done, so that it is there whichever way that was found out.

private val OFF = setOf("off", "stop", "no", "unmute", "remove", "kill", "disable", "annoying", "without", "lose", "quit", "raw", "natural", "not", "hate", "less")
private val BACK_ON = setOf("unmute", "back", "on")
private val DOWN = setOf("down", "quieter", "softer", "lower", "less", "loud", "reduce", "drop", "tuck", "drowning", "killing", "overpowering", "covering", "hurting", "behind")
private val UP = setOf("up", "louder", "more", "raise", "boost", "higher", "low", "quiet", "hear", "crank", "forward", "buried", "barely", "bring", "push", "soft")

/** What goes with [a] in this line; [cue] is what a cue took out, if one did. */
internal fun slotOf(a: Act, cue: String, ts: List<Tok>, line: String, reader: Reader): String {
    val ws = ts.map { it.w }
    fun number(range: ClosedFloatingPointRange<Float>): String = ws.indices.firstNotNullOfOrNull { i -> numberAt(ws, i)?.first?.takeIf { it in range } }?.let { if (it % 1f == 0f) it.toInt().toString() else ((it * 10).toInt() / 10f).toString() } ?: ""
    fun track(): String = ws.firstOrNull { it.startsWith("track_") }?.replace('_', ' ') ?: ws.firstOrNull { it in TRACK_WORDS && it != "me" && it != "master" && it != "music" } ?: ws.firstOrNull { it == "music" || it == "me" } ?: ""
    return when (a) {
        // Read in full by what does it: SaySound.kt, MixWish.kt.
        Act.SaySound, Act.MixForMe -> line.trim()
        // How to cut, then the track that was named: "hits drums". Neither has to be there. "out" beside the silence
        // when it is to go, "takes" when the ones underneath are meant as well.
        Act.Chop -> chopMode(ws).let { how ->
            val out = if (how == "silence" && ws.any { it in TAKING_OUT }) "out" else ""
            val named = if (how == "beat") ws.firstOrNull { it in TRACK_WORDS && it != "beat" && it != "me" }.orEmpty() else track().takeIf { it != "me" }.orEmpty()
            listOf(how, out, if ("takes" in ws) "takes" else "", named).filter { it.isNotEmpty() }.joinToString(" ")
        }
        // The same for the pads, "swap" with it when the sounds there are to go: "beat sample swap".
        Act.ToPads -> ws.withoutPads().let { rest ->
            // "My vocal chops" are there already; only somebody who says how, or to do it, wants it cut.
            val how = chopMode(rest).takeIf { m -> m == "beat" || m == "silence" || rest.any { it in CUTTING } }.orEmpty()
            val named = rest.firstOrNull { it.startsWith("track_") }?.replace('_', ' ') ?: rest.firstOrNull { it in TRACK_WORDS && it !in setOf("me", "everything", "master") && !(it == "beat" && how == "beat") }.orEmpty()
            listOf(how, named, if (ws.any { it in SWAPPING }) "swap" else "").filter { it.isNotEmpty() }.joinToString(" ")
        }
        Act.Analyze, Act.EvenOut -> track().takeIf { it != "me" }.orEmpty()
        Act.SetTempo -> number(30f..300f).ifEmpty { if (ws.any { it in setOf("faster", "up", "quicker") }) "faster" else if (ws.any { it in setOf("slower", "slow", "down") }) "slower" else "" }
        Act.CountIn -> if (ws.any { it in OFF }) "off" else number(1f..4f)
        Act.Mute -> track().let { t -> if (ws.contains("unmute") || (ws.contains("back") && ws.any { it in BACK_ON && it != "back" })) "$t on".trim() else t }
        Act.Solo -> track()
        // "Play a dark station": what is left of the line is what kind.
        Act.Radio -> if ("station" in ws) ws.filter { it !in ASKING }.joinToString(" ").replace('_', ' ') else ""
        Act.Volume -> {
            val down = ws.any { it in DOWN } && !ws.any { it == "up" || it == "more" || it == "louder" }
            "${track()} ${if (down) "down" else if (ws.any { it in UP }) "up" else ""}".trim()
        }
        Act.Click, Act.Loop, Act.Monitor, Act.Autotune -> if (ws.any { it in OFF }) "off" else "on"
        Act.Person, Act.Chat, Act.SendMessage, Act.Follow, Act.Block, Act.StartBattle, Act.NewCollab, Act.OpenSong, Act.Search, Act.SongSettings -> {
            // The first run of words that are none of Barvis's, unless a cue knew better.
            val odd = ts.indices.filter { !reader.knows(ts[it].w) }
            if (cue.isNotEmpty()) cue.trim() else if (odd.isEmpty()) "" else { var end = odd.first(); while (end + 1 in odd) end++; line.substring(ts[odd.first()].from, ts[end].to) }
        }
        else -> ""
    }
}

private val ASKING = setOf("station", "radio", "deivox", "open", "play", "turn", "put", "listen", "lisen", "start", "hear", "want", "wanna", "need", "find", "give", "get", "show", "go", "let", "lets", "can", "could", "would", "will", "you", "u", "i", "me", "my", "we", "a", "an", "the", "some", "to", "on", "up", "in", "of", "for", "with", "that", "this", "is", "like", "please", "pls", "yo", "hey", "barvis", "music", "songs", "back", "now", "just", "good", "nice")
private val SWAPPING = setOf("replace", "swap", "overwrite", "instead", "change")
private val CUTTING = setOf("chop", "slice", "split", "cut", "dice", "flip", "phrase", "phrases", "line", "lines", "sentence", "sentences", "hit", "hits", "transient", "transients")
private val PADS = setOf("pads", "pad", "sampler", "mpc", "machine", "kit")

/** Where it goes says nothing about what is cut: "drum pads" are no drums. */
private fun List<String>.withoutPads(): List<String> = filterIndexed { i, w -> w !in PADS && !(getOrNull(i + 1) in PADS && w in setOf("drum", "drums", "beat", "beats")) }

private val QUIET = setOf("silent", "silence", "silences", "silents", "gap", "gaps", "pauses", "empty", "dead_air", "quiet", "air")
private val TAKING_OUT = setOf("take", "cut", "remove", "strip", "clean", "get", "delete", "get_rid_of", "kill", "lose")
private val STRUCK = setOf("drum", "drums", "kick", "kicks", "snare", "snares", "hats", "clap", "claps", "hit", "hits", "transient", "transients", "percussion", "break", "loop", "808", "notes")
private val SPOKEN = setOf("phrase", "phrases", "line", "lines", "sentence", "sentences", "breath", "breaths", "words", "verse", "vocals", "voice", "adlibs", "freestyle", "hook")

/** Which way of cutting is meant: a word the Chop page knows, or nothing. */
private fun chopMode(ws: List<String>): String {
    fun on(vararg what: String) = ws.withIndex().any { (i, w) -> w in what && ws.subList(maxOf(0, i - 3), i).any { it in setOf("on", "to", "by", "every", "each", "with", "into", "in", "at") } }
    return when {
        ws.any { it in STRUCK } && !on("beat", "beats", "bar", "bars", "grid", "tempo") -> "hits"
        on("beat", "beats", "bar", "bars", "grid", "tempo", "measure", "measures") -> "beat"
        ws.any { it in TAKING_OUT || it in setOf("find", "show", "where", "mark", "detect") } && ws.any { it in QUIET } -> "silence"
        ws.any { it in SPOKEN } -> "phrases"
        ws.any { it in QUIET } -> "silence"
        else -> ""
    }
}
