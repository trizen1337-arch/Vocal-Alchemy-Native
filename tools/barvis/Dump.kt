package org.paw.app.barvis

import java.io.File
import kotlin.random.Random

// What tools/barvis/train.py learns from: the written lines, and nine lines
// made up from every cue, each with the numbers of its pieces.

private val NAMES = "B£NT$|Hennessy Beats|lil kay|MC Trey|Ju\$ice|Big Dre 313|night owl|dee money|sadie x|K9|yung sosa|the prophet".split('|')
private val WORDS = "midnight|rent money|no sleep|blue sky|for my mama|lofi|detroit|late nights|test 3".split('|')
private val SOUNDS = "dark with some echo|warm|like an old radio|wide and airy|gritty|in a church|dreamy|crisp and bright".split('|')
private val BEFORE = listOf("", "", "", "", "yo ", "can you ", "please ", "i wanna ", "um ")
/** How many lines are made from a wording. Nine that count a third each: with three, chance moved the marks by three points. */
private const val TIMES = 9
private val ASKING = listOf("how do i ", "how to ", "how do you ", "what ", "why ", "can i ")

fun dump(learned: File, out: File) {
    val r = Random(7)
    val barvis = Barvis()
    val rows = ArrayList<String>()
    fun row(kind: String, text: String, where: Where, want: String) {
        rows += listOf(kind, want, Pieces.of(barvis.tokens(text), text, where).joinToString(" ")).joinToString("\t")
    }
    fun made(cue: String): String = cue.trimStart('+', '-', '!').split(' ').mapNotNull { e ->
        when (e) {
            "^", "$", "" -> null
            "*", "**" -> if (r.nextInt(3) == 0) listOf("the", "my", "this", "please", "it").random(r) else null
            "{p}" -> NAMES.random(r)
            "{w}" -> WORDS.random(r)
            "{s}" -> SOUNDS.random(r)
            "{b}" -> (60..180).random(r).toString()
            "{n}" -> listOf("1", "2", "4").random(r)
            "{t}" -> TRACK_WORDS.random(r)
            else -> if (e.endsWith("?") && r.nextInt(2) == 0) null else e.removeSuffix("?").split('|').flatMap { x -> if (x.startsWith("@")) MACROS.getValue(x.drop(1)).split('|') else listOf(x) }.random(r).replace('_', ' ')
        }
    }.joinToString(" ")
    fun either() = if (r.nextBoolean()) Where.Song else Where.App
    for (p in phrases(learned)) if ('+' !in p.want) row("said", p.text, p.where, p.want)
    for (x in Act.entries) for (c in x.cues) repeat(TIMES) { row("made", (if (r.nextInt(2) == 0) BEFORE.random(r) else "") + made(c), if (x.inSong) Where.Song else if (r.nextInt(8) == 0) Where.Song else Where.App, x.id) }
    for (x in HowTo.entries) for (c in x.cues) repeat(TIMES) { row("made", (if (c.startsWith("!")) "" else ASKING.random(r)) + made(c), either(), "how:" + x.id) }
    for (x in Cannot.entries) for (c in x.cues) repeat(TIMES) { row("made", made(c), either(), "cant") }
    out.writeText(rows.joinToString("\n") + "\n")
    println("${rows.size} lines to learn from")
}
