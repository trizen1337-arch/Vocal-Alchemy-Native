package org.paw.app.listener

/**
 * SongFacts with a seat belt. A song goes up whatever happens in here: nothing
 * is ever thrown out of [add] or [finish], and it gives up when it has worked
 * for [limitMs]. What came of it is written down in a word, so that a measuring
 * that fails is seen and counted instead of just missing.
 *
 * Shared by the phone and the website, like SongFacts itself.
 */
class SongMeasure(private val limitMs: Double = LIMIT_MS, private val clock: () -> Double) {
    companion object {
        /** How long all of the measuring may take. A six-minute song needs two seconds on a computer. */
        const val LIMIT_MS = 45_000.0
        /** Why there is no map. The server knows the same words (listener/map.js). The first two are songs with nothing to measure. */
        const val SHORT = "short"; const val SILENT = "silent"
        const val TIME = "time"; const val MEMORY = "memory"; const val DAMAGED = "damaged"; const val CODE = "code"
        /** Louder than this no recording is: a file that is broken, or isn't sound. */
        private const val ABSURD = 64f
    }

    private var facts: SongFacts? = SongFacts()
    private var spent = 0.0
    private var frames = 0L; private var broken = 0L
    /** Why it can't be had. null: as far as it is, all is well. */
    var why: String? = null
        private set

    /** As SongFacts.add. [stereo] may be changed: what isn't a sound is made silent. */
    fun add(stereo: FloatArray, count: Int) {
        val f = facts ?: return
        try {
            val from = clock()
            for (i in 0 until count * 2) { val x = stereo[i]; if (!(x < ABSURD && x > -ABSURD)) { stereo[i] = 0f; broken++ } }
            frames += count
            f.add(stereo, count)
            spent += clock() - from
            if (spent > limitMs) stop(TIME)
        } catch (e: Throwable) { stop(reason(e)) }
    }

    /** It can't be waited for any longer, or something around it went wrong. */
    fun stop(why: String) { this.why = why; facts = null }

    /** The numbers as they go to the server, or null, and then [why] says so. They can come without the map, and then [why] says that. */
    fun finish(): String? {
        val f = facts ?: return null
        facts = null
        try {
            // A file with a few bad samples is still that song. One with many is noise.
            if (broken > frames * 2 / 100) { why = DAMAGED; return null }
            val out = f.finish()
            if (out == null) { why = if (frames < 5L * SongFacts.RATE) SHORT else SILENT; return null }
            // Half a map is worse than none.
            if (out.map.size == (frames / SongFacts.RATE).toInt()) return out.json()
            why = CODE
            return out.copy(map = emptyList()).json()
        } catch (e: Throwable) { why = reason(e); return null }
    }

    private fun reason(e: Throwable): String = "$e ${e.message}".lowercase().let { if ("memory" in it || "allocation" in it || "array length" in it) MEMORY else CODE }
}
