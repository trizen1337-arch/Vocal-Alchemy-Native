package org.paw.app.social

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.random.Random

enum class Repeat { Off, All, One }

/**
 * What plays after what: the list, whether it is mixed and whether it goes
 * round. It knows neither phone nor server, and does what the website's player
 * does (web/public/js/player.js).
 */
class PlayQueue(private val random: Random = Random.Default) {
    var songs: List<Track> by mutableStateOf(emptyList())
        private set
    var shuffle: Boolean by mutableStateOf(false)
        private set
    var repeat: Repeat by mutableStateOf(Repeat.Off)
    /** The list as it was before it was mixed. */
    private var before: List<Track>? = null

    fun at(id: String?): Int = songs.indexOfFirst { it.id == id }
    /** What comes after [id], in order. */
    fun after(id: String?): List<Track> = at(id).let { if (it < 0) emptyList() else songs.drop(it + 1) }

    /** A list somebody chose, begun with [first]. */
    fun play(list: List<Track>, first: String) {
        songs = list.filter { it.audio != null }.distinctBy { it.id }
        before = null
        if (shuffle) mix(first)
    }

    /** A line that is mixed already: a station, a battle. */
    fun line(list: List<Track>) {
        songs = list.filter { it.audio != null }.distinctBy { it.id }
        before = null
    }

    private fun mix(first: String?) {
        before = songs
        songs = songs.filter { it.id == first } + songs.filter { it.id != first }.shuffled(random)
    }

    /** Mixes what there is around [current], or puts it back as it was, with what was put in or taken out since. [mixed] is a line that needs none of it. */
    fun mixing(on: Boolean, current: String?, mixed: Boolean = false) {
        if (on == shuffle) return
        shuffle = on
        val was = before
        if (mixed) return
        if (on) mix(current)
        else if (was != null) {
            val here = songs.map { it.id }.toSet()
            val had = was.map { it.id }.toSet()
            songs = was.filter { it.id in here } + songs.filter { it.id !in had }
            before = null
        }
    }

    /** Puts [t] right after [current], or at the end. Somebody chose it, whatever list it was found in. */
    fun add(t: Track, current: String?, soon: Boolean) {
        if (t.audio == null || t.id == current) return
        val rest = songs.filter { it.id != t.id }
        val i = if (soon) rest.indexOfFirst { it.id == current } + 1 else rest.size
        songs = rest.take(i) + t.copy(slot = null) + rest.drop(i)
    }

    fun drop(id: String, current: String?) {
        if (id == current) return
        songs = songs.filter { it.id != id }
        before = before?.filter { it.id != id }
    }

    /** Moves a song that is still to come by so many places, never past [current]. */
    fun move(id: String, by: Int, current: String?) {
        val from = at(id)
        val now = at(current)
        if (from <= now) return
        val to = (from + by).coerceIn(now + 1, songs.size - 1)
        if (to == from) return
        songs = songs.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun clearAfter(current: String?) {
        songs = songs.take(at(current) + 1)
        before = null
    }

    /** More of a station behind what is there. What is long over goes, or a day of radio would all stay. */
    fun more(list: List<Track>, current: String?) {
        val here = songs.map { it.id }.toSet()
        songs = songs.drop((at(current) - 20).coerceAtLeast(0)) + list.filter { it.audio != null && it.id !in here }.distinctBy { it.id }
    }

    fun clear() { songs = emptyList(); before = null }
}
