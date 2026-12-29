package org.paw.app

import org.paw.app.barvis.Ears

/**
 * The browser's own way of writing down speech, which the page around the
 * studio reaches (web/public/js/barvis.js). As on the phone, [quiet] takes the
 * microphone from the studio first and [back] returns it.
 */
class BarvisEars(private val quiet: (() -> Unit) -> Unit, private val back: () -> Unit) : Ears {
    private val ears: dynamic get() = web.page.ears
    override val here: Boolean get() = ears.here as Boolean
    override var language: String
        get() = ears.language as String
        set(value) { ears.language = value }
    override val alternatives: List<String> get() = (ears.alternatives as Array<String>).toList()
    override val note: String? get() = ears.note as String?
    private var turn = 0
    private var lit = false

    override fun listen(part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) {
        stop()
        val mine = ++turn
        lit = true
        quiet {
            if (mine == turn) ears.listen(
                { s: String -> if (mine == turn) part(s) },
                { s: String -> if (mine == turn) { close(); done(s) } },
                { s: String -> if (mine == turn) { close(); trouble(s) } },
            )
        }
    }
    override fun enough() { ears.enough() }
    override fun stop() { turn++; if (lit) { ears.stop(); close() } }
    private fun close() { if (lit) { lit = false; back() } }
}
