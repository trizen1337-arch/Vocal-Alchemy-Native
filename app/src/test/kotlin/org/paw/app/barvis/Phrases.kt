package org.paw.app.barvis

import java.io.File

// Lines people could say, and what each should come to. Used by the tests and
// by tools/barvis, so both count the same way.

/** [want] is an act, "how:" and a topic, "cant", "none", or two acts with a + between them; [also] would be fine too. */
class Phrase(val text: String, val where: Where, val want: String, val also: List<String>, val slot: String, val far: Boolean) {
    fun fits(id: String): Boolean = id == want || id in also
}

fun phrases(file: File): List<Phrase> = file.readLines().filter { it.isNotBlank() }.map { l ->
    fun s(k: String) = Regex("\"$k\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(l)?.groupValues?.get(1)?.replace("\\\"", "\"").orEmpty()
    val also = Regex("\"also\"\\s*:\\s*\\[(.*?)]").find(l)?.groupValues?.get(1)?.split(',')?.map { it.trim().trim('"') }?.filter { it.isNotEmpty() }.orEmpty()
    Phrase(s("text"), if (s("where") == "song") Where.Song else Where.App, s("want"), also, s("slot"), s("far") == "yes")
}

/** One line for each phrase: where it was said, what, and what he took it for. In heard.txt, which the website's test reads too. */
fun heard(barvis: Barvis, all: List<Phrase>): String = all.joinToString("\n", postfix = "\n") { p -> barvis.reply(p.text, p.where).let { r -> listOf(p.where.name, p.text, r.took, r.go.joinToString("+") { it.slot }).joinToString("\t") } }

fun Heard.id(): String = when (this) {
    is Heard.Do -> steps.joinToString("+") { it.act.id }
    is Heard.Explain -> "how:" + how.id
    is Heard.No -> "cant"
    is Heard.Lost -> "none"
    is Heard.Which -> "which"
}

enum class Mark(val said: String) { Right("right"), Asked("asked, with the right one there"), AskedWrong("asked, without it"), Lost("didn't get it"), Wrong("wrong") }

fun mark(p: Phrase, h: Heard): Mark = when {
    p.fits(h.id()) -> Mark.Right
    h is Heard.Which -> if (h.any.any { p.fits(it.id()) }) Mark.Asked else Mark.AskedWrong
    h is Heard.Lost -> Mark.Lost
    else -> Mark.Wrong
}
