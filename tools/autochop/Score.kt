package org.paw.app.model

import java.io.File

// tools/autochop/run.sh score: every mode on every sound, at the usual setting.
fun main(args: Array<String>) {
    val s = args.getOrNull(1)?.toFloat() ?: 0.5f
    for (f in File(args[0]).listFiles()!!.filter { it.extension == "map" }.sorted()) {
        val x = chopSound(f); val r = x.read
        println("%-22s %5.1f s  span %4.1f  limit %s".format(x.name, x.seconds, r.span, r.threshold(s)?.let { "%.1f".format(it) } ?: "none"))
        for (m in listOf(ChopMode.Phrases, ChopMode.Silence, ChopMode.Hits, ChopMode.Auto)) {
            val set = ChopSettings(m, s)
            val cuts = r.cuts(set); val seg = r.segments("audio/x.wav", cuts, x.frames, null, s)
            println("    %-8s %-24s %3d cuts  %s".format(m, x.score(cuts, m), cuts.size, chopSummary(m, seg)) + if (args.getOrNull(2) == "show") "  " + cuts.joinToString(" ") { "%.2f%s".format(it.at.toDouble() / x.map.rate, it.why.name.first()) } else "")
        }
        val phrases = r.segments("audio/x.wav", r.cuts(ChopSettings(ChopMode.Phrases, s)), x.frames)
        val hints = levelHints(phrases)
        if (hints.isNotEmpty()) println("    levels   " + hints.joinToString { "%.1fs off %+.1f: %+.1f%s".format(phrases[it.segment].start.toDouble() / x.map.rate, it.offDb, it.gainDb, it.held?.let { h -> " ($h)" } ?: "") })
        if (x.bpm > 0) { val step = 60.0 / x.bpm * x.map.rate; val laid = r.lay(step, 1.0); println("    beat     fits %.2f on its own, %.2f at a tenth more, first line %.3f s".format(r.fits(laid), r.fits(r.lay(step * 1.1, 1.0)), laid.first / x.map.rate)) }
    }
}
