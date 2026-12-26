package org.paw.app.social

import android.content.SharedPreferences
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Listens on their way to the server. Each stays on the phone until the server
 * has it, so a song heard without a connection counts too, for the day it was
 * heard. The server decides what each counts for: every one is a play, and for
 * the charts one a day for each listener and none for the artist.
 */
class Listens internal constructor(private val prefs: SharedPreferences, private val s: SocialSession) {
    private class One(val id: String, val source: String, val at: Long)
    private var sending: Job? = null

    private fun read(): List<One> = runCatching {
        val a = JSONArray(prefs.getString(KEY, "[]"))
        (0 until a.length()).map(a::getJSONObject).map { One(it.getString("id"), it.getString("source"), it.getLong("at")) }
    }.getOrDefault(emptyList())

    private fun write(all: List<One>) {
        val a = JSONArray()
        for (x in all.takeLast(MOST)) a.put(JSONObject().put("id", x.id).put("source", x.source).put("at", x.at))
        prefs.edit().putString(KEY, a.toString()).apply()
    }

    fun add(t: Track) {
        write(read() + One(t.id, t.slot ?: "organic", System.currentTimeMillis()))
        send()
    }

    /** Tells the server what it doesn't know yet, oldest first. */
    fun send() {
        if (sending?.isActive == true || !s.signedIn) return
        sending = s.scope.launch {
            while (true) {
                val x = read().firstOrNull() ?: break
                // The phone's clock may be off, so it is only asked when the listen is a while ago.
                val late = x.at.takeIf { System.currentTimeMillis() - it > 60_000 }
                val r = try {
                    s.api.post("/v1/tracks/${x.id}/play", "source" to x.source, "at" to late)
                } catch (e: IOException) {
                    if (e !is ApiException || e.passing) break
                    if (e.status == 401) { s.trouble(e); break }
                    null // the song is gone
                }
                write(read().drop(1))
                if (r != null) s.played(x.id, r.optBoolean("counted"), if (r.has("plays")) r.optInt("plays") else null)
            }
        }
    }

    internal companion object {
        const val KEY = "listens"
        private const val MOST = 300
        /** What makes it a listen: this much of it really heard, or half of something shorter than twice that. */
        const val HEARD_MS = 5_000L
    }
}
