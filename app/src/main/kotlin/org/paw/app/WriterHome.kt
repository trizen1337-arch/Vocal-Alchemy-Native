package org.paw.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.barvis.Bar
import org.paw.app.barvis.BeatFacts
import org.paw.app.barvis.Writer

/** What came of asking him for bars: some, or why there are none. */
class Written(val bars: List<Bar>, val left: Int?, val trouble: String? = null)

/**
 * Barvis beside whoever writes, once for the whole app. His rhymes are read when
 * somebody first asks him while writing. For whole bars he asks the server, with
 * the lines so far, and only when somebody taps for it.
 */
object WriterHome {
    var writer: Writer? by mutableStateOf(null)
        private set
    /** The way to the server, and whether somebody is signed in there; set by whoever has them. */
    var wire: SharedWire? = null
    var signedIn: () -> Boolean = { false }
    /** What somebody said the style of a song is, by its folder, until the app is closed. */
    val styles = mutableStateMapOf<String, String>()

    suspend fun load() {
        if (writer != null) return
        val context = BarvisHome.context
        val made = withContext(Dispatchers.IO) { runCatching { Writer(context!!.assets.open("barvis/rhymes.txt").use { it.readBytes() }.decodeToString()) }.getOrNull() }
        if (writer == null) writer = made
    }

    /** [want]: "next", "finish" or "start". */
    suspend fun bars(want: String, lines: List<String>, line: String, about: String, beat: BeatFacts, style: String?, part: String?): Written {
        val body = JSONObject().put("want", want).put("lines", JSONArray().also { a -> lines.takeLast(16).forEach { a.put(it) } }).put("line", line).put("about", about).put(
            "beat", JSONObject().put("bpm", beat.bpm).put("lo", beat.room.first).put("hi", beat.room.last).put("style", style ?: "").put("part", part ?: "").put("mood", beat.mood ?: ""),
        )
        return try {
            val r = (wire ?: throw IOException()).call("POST", "/v1/barvis/bars", body)
            val a = r.optJSONArray("bars")
            Written(List(a?.length() ?: 0) { i -> a!!.getJSONObject(i).let { Bar(it.optString("text"), it.optString("why"), it.optInt("syllables"), it.optInt("rhyme")) } }, r.optInt("left"))
        } catch (e: SharedRefusal) {
            // A server from before he could write has no such address.
            Written(emptyList(), null, if (e.code == "not_found") "Barvis can't write bars yet. His rhymes work" else e.message ?: "That didn't work")
        } catch (e: IOException) { Written(emptyList(), null, "Can't reach Barvis right now. His rhymes work without a connection") }
    }
}
