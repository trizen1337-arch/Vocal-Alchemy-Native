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
        Act.SetTempo -> number(30f..300f).ifEmpty { if (ws.any { it in setOf("faster", "up", "quicker") }) "faster" else if (ws.any { it in setOf("slower", "slow", "down") }) "slower" else "" }
        Act.CountIn -> if (ws.any { it in OFF }) "off" else number(1f..4f)
        Act.Mute -> track().let { t -> if (ws.contains("unmute") || (ws.contains("back") && ws.any { it in BACK_ON && it != "back" })) "$t on".trim() else t }
        Act.Solo -> track()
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
