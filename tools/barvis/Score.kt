package org.paw.app.barvis

import java.io.File

/** score <phrases.jsonl> <ear.bin, or - for the cues alone> [show] [far] */
fun main(a: Array<String>) {
    if (a[0] == "dump") return dump(File(a[1]), File(a[2]))
    // What he takes every kept line for, so the website can be held against it.
    if (a[0] == "heard") return File(a[2]).writeText(heard(Barvis(SmallEar(File(a[1]).readBytes())), a.drop(3).flatMap { phrases(File(it)) }))
    val barvis = Barvis(if (a[1] == "-") null else SmallEar(File(a[1]).readBytes()))
    val all = phrases(File(a[0])).filter { "far" !in a || it.far }
    val marks = all.map { p ->
        val h = barvis.hear(p.text, p.where)
        mark(p, h).also { m ->
            if (m != Mark.Right && "show" in a) println("[${p.where}] ${p.text}\n    wanted ${p.want}, got ${h.id()} | " + barvis.guesses(p.text, p.where).take(3).joinToString { "${it.id} ${(it.score * 100).toInt() / 100f}" })
        }
    }
    println("${all.size} lines: " + Mark.entries.joinToString { m -> "${m.said} ${marks.count { it == m }} (${marks.count { it == m } * 1000 / all.size / 10f}%)" })
}
