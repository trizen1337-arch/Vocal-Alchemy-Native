package org.paw.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.model.InputDevice
import org.paw.app.model.Packed
import org.paw.app.model.ProjectStore
import org.paw.app.model.SharedLink
import org.paw.app.model.SharedWords
import org.paw.app.model.Song
import org.paw.app.model.importTake
import org.paw.app.model.packTake
import org.paw.app.model.printOf
import org.paw.app.model.sharedSong
import org.paw.app.model.sharedTakes
import org.paw.app.model.sharedText
import org.paw.app.model.unpackTake
import org.paw.app.model.vocalSession
import org.paw.app.model.withUids

/** The way to the server, which the app and the website each have their own of. */
interface SharedWire {
    /** Throws [SharedRefusal] when the server says no, and any other [IOException] when it can't be reached. */
    suspend fun call(method: String, path: String, body: JSONObject? = null): JSONObject
    suspend fun text(path: String): String
    suspend fun fetch(path: String, to: File, progress: (Float) -> Unit)
    /** Makes Opus of [wav] and sends it to [path], in pieces. */
    suspend fun send(path: String, wav: File, progress: (Float) -> Unit): JSONObject
}
class SharedRefusal(val code: String, message: String, val missing: List<String> = emptyList()) : IOException(message)

/** Said when a song made together is to be renamed. */
internal const val NAMED_TOGETHER = "Whoever started it gave this song its name"

/** Somebody in the studio with the song. [you]: oneself, on another device. */
data class InStudio(val who: String, val you: Boolean)

/**
 * A song made together, in the studio. One person at a time is in there and
 * can change it; everybody else can open it, listen and write words. This
 * brings it here, says whose turn it is, and sends what was done. It lives as
 * long as the song is open.
 */
@Stable
class SharedDesk(
    private val context: Context, private val store: ProjectStore, val id: String, private val wire: SharedWire,
    /** What has to be done before a song's files can be read; a browser has them in its storage. */
    private val ready: suspend (File) -> Unit = {},
) {
    private val seat = AppPrefs.of(context).seat
    private val at = "/v1/shared/$id"
    private val scratch = File(context.cacheDir, "together")

    var title: String by mutableStateOf("")
        private set
    /** Whether it is this person's to publish. */
    var yours: Boolean by mutableStateOf(false)
        private set
    /** True while this is the one in the studio. */
    var turn: Boolean by mutableStateOf(false)
        private set
    var busy: InStudio? by mutableStateOf(null)
        private set
    /** Words that go into the song with the next save. */
    var waiting: List<SharedWords> by mutableStateOf(emptyList())
        private set
    var version: Int by mutableIntStateOf(0)
        private set
    /** Somebody saved while this one was only looking. */
    var newer: Boolean by mutableStateOf(false)
        private set
    /** What is going on, for the bar and while it opens and closes. */
    var step: String? by mutableStateOf(null)
        private set
    var progress: Float by mutableFloatStateOf(0f)
        private set
    /** Why the last thing didn't work. */
    var trouble: String? by mutableStateOf(null)
    /** Said once when somebody else is in there. */
    var warned: Boolean by mutableStateOf(false)
    /** Whether anything was done since it was last sent. */
    var changed: Boolean by mutableStateOf(false)
        private set
    /** The song is out or called off. */
    var over: Boolean by mutableStateOf(false)
        private set
    /** Asked for a turn, and it was passed on. */
    var asked: Boolean by mutableStateOf(false)
        private set

    private var dir: File? = null
    private var controller: SongController? = null
    private var pulse: Job? = null
    private var mixed = 0

    // Opening ------------------------------------------------------------------------

    /**
     * Goes in, or only looks when somebody else is there, and brings the song
     * here. Returns its folder. What was done here and never got through is
     * kept: as it is if nobody saved since, else as a song beside it.
     */
    suspend fun open(input: InputDevice, look: Boolean = false, force: Boolean = false): File {
        step = "Opening the song"
        progress = 0f
        trouble = null
        try {
            val s = wire.call("POST", "$at/studio", JSONObject().put("token", seat).put("look", look).put("force", force))
            heard(s)
            turn = s.getBoolean("turn")
            val host = s.optString("host")
            val there = withContext(Dispatchers.IO) { store.list().map { it.dir }.firstOrNull { SharedLink.of(it)?.id == id } }
            val folder = there ?: withContext(Dispatchers.IO) { store.createFrom(vocalSession(title.ifBlank { "Song" }, input)).also { SharedLink(id, title).write(it) } }
            dir = folder
            ready(folder)
            bring(folder, s, input, host)
            return folder
        } catch (e: Exception) {
            if (turn) leaveQuietly()
            turn = false
            throw e
        } finally {
            step = null
        }
    }

    /** Makes the song in [folder] the server's, unless there is something here that hasn't been sent. */
    private suspend fun bring(folder: File, s: JSONObject, input: InputDevice, host: String) {
        val link = withContext(Dispatchers.IO) { SharedLink.of(folder) } ?: SharedLink(id, title)
        val mine = withContext(Dispatchers.IO) { store.load(folder) }
        val now = s.getInt("version")
        val touched = mine != null && link.print.isNotEmpty() && printOf(mine.sharedText(link.title)) != link.print ||
            mine != null && link.print.isEmpty() && mine.tracks.any { it.clips.isNotEmpty() }
        version = link.version
        if (now == link.version || now == 0) {
            withContext(Dispatchers.IO) { link.copy(title = title, yours = yours, host = host).write(folder) }
            changed = touched
            return
        }
        if (touched) {
            withContext(Dispatchers.IO) { putAside(folder, mine!!) }
            trouble = "What you did here before others saved is kept as a song of its own"
        }
        val files = s.getJSONArray("files").let { a -> List(a.length()) { a.getJSONObject(it) } }.filter { it.optBoolean("needed") }
        val audio = store.audioDir(folder)
        val missing = files.filter { !File(audio, it.getString("name")).isFile }
        val all = missing.sumOf { it.getLong("bytes") }.coerceAtLeast(1).toDouble()
        var done = 0.0
        withContext(Dispatchers.IO) { scratch.deleteRecursively(); scratch.mkdirs() }
        try {
            for ((i, f) in missing.withIndex()) {
                step = if (missing.size == 1) "Getting 1 recording" else "Getting recording ${i + 1} of ${missing.size}"
                val part = f.getLong("bytes") / all
                val squeezed = File(scratch, "came.opus")
                wire.fetch(f.getString("path"), squeezed) { progress = (done + part * it).toFloat() }
                withContext(Dispatchers.IO) {
                    val into = File(scratch, "wav").apply { mkdirs() }
                    val raw = importTake(context, Uri.fromFile(squeezed), into)
                    unpackTake(raw, File(audio, f.getString("name")), Packed(f.getLong("frames"), f.getInt("channels"), f.getDouble("gain").toFloat()))
                    raw.delete()
                    squeezed.delete()
                }
                done += part
                progress = done.toFloat()
            }
            step = "Opening the song"
            val text = wire.text(s.getString("project"))
            withContext(Dispatchers.IO) {
                val here = audio.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".wav") }.mapTo(HashSet()) { "audio/" + it.name }
                val song = sharedSong(text, here, mine, input, store.usualBoost).copy(name = folder.name).withUids()
                store.save(folder, song)
                SharedLink(id, title, now, printOf(song.sharedText(title)), yours, host).write(folder)
            }
            version = now
            changed = false
            newer = false
        } finally {
            withContext(Dispatchers.IO) { scratch.deleteRecursively() }
        }
    }

    /** A copy of the song in [folder] as it is, which is nobody else's. */
    private fun putAside(folder: File, song: Song) {
        val to = store.createFrom(song.copy(name = "$title, my copy"))
        File(folder, "audio").listFiles()?.forEach { if (it.isFile) it.copyTo(File(store.audioDir(to), it.name), overwrite = true) }
    }

    private fun heard(s: JSONObject) {
        title = s.optString("title").ifBlank { title }
        yours = s.optBoolean("yours")
        waiting = s.optJSONArray("words")?.let { a -> List(a.length()) { a.getJSONObject(it) }.map { w -> SharedWords(w.getString("id"), nameOf(w.optJSONObject("who")), w.getString("heading"), w.getString("body")) } } ?: emptyList()
        busy = s.optJSONObject("busy")?.let { InStudio(nameOf(it.optJSONObject("who")), it.optBoolean("you")) }
        over = s.optString("status", "open").let { it.isNotEmpty() && it != "open" }
    }
    private fun nameOf(o: JSONObject?): String = o?.let { it.optString("displayName").ifBlank { "@" + it.optString("handle") } } ?: "Somebody"

    /** The song is on the screen now. */
    fun attach(c: SongController, scope: CoroutineScope) {
        controller = c
        c.shared = this
        c.lookOnly = if (turn) null else (busy?.let { if (it.you) "Your other device" else it.who } ?: "Somebody else")
        warned = turn
        mixed = 0
        pulse?.cancel()
        pulse = scope.launch {
            var since = 0L
            while (isActive) {
                delay(2_000)
                if (turn) withContext(Dispatchers.Default) { look() }
                since += 2
                if (since < (if (turn) 40 else 15) || step != null) continue
                since = 0
                try { beat() } catch (e: CancellationException) { throw e } catch (_: IOException) { /* later, then */ }
            }
        }
    }

    private var lookedAt: Song? = null
    /** Whether the song is another than the one everybody has. */
    private fun look() {
        val c = controller ?: return
        val s = c.song
        if (s === lookedAt) return
        lookedAt = s
        // When in doubt it is sent: saying it is safe when it isn't would lose somebody's work.
        changed = runCatching { printOf(s.sharedText(title)) != (dir?.let { SharedLink.of(it) }?.print ?: "") }.getOrDefault(true)
    }

    /** Still here, or: is it free yet? */
    private suspend fun beat() {
        val c = controller ?: return
        if (turn) {
            val s = wire.call("POST", "$at/studio/beat", JSONObject().put("token", seat).put("version", version))
            if (step != null) return
            heard(s)
            if (!s.getBoolean("turn") && !c.status.recording) {
                turn = false
                warned = false
                c.lookOnly = busy?.let { if (it.you) "Your other device" else it.who } ?: "Somebody else"
                newer = s.getInt("version") > version
            }
        } else {
            val s = wire.call("GET", "$at/studio")
            if (step != null) return
            heard(s)
            newer = s.getInt("version") > version
            busy?.let { c.lookOnly = if (it.you) "Your other device" else it.who }
        }
    }

    // Working on it --------------------------------------------------------------------

    /** What only looked goes in, with the song as it is by now. */
    suspend fun takeTurn(input: InputDevice, force: Boolean = false) = change { c, folder ->
        val s = wire.call("POST", "$at/studio", JSONObject().put("token", seat).put("force", force))
        heard(s)
        turn = s.getBoolean("turn")
        bringOpen(c, folder, s, input)
        if (turn) { c.lookOnly = null; asked = false; warned = true; c.message = "You're in. Everybody else can listen and write" }
        else { warned = false; c.lookOnly = busy?.who ?: "Somebody else" }
    }

    /** The newest there is, for somebody who only looks. */
    suspend fun catchUp(input: InputDevice) = change { c, folder ->
        val s = wire.call("GET", "$at/studio")
        heard(s)
        bringOpen(c, folder, s, input)
    }

    private suspend fun bringOpen(c: SongController, folder: File, s: JSONObject, input: InputDevice) {
        if (s.getInt("version") == version) return
        bring(folder, s, input, s.optString("host"))
        withContext(Dispatchers.IO) { store.load(folder) }?.let { c.follow(it) }
        lookedAt = null
    }

    suspend fun askForTurn() = change { _, _ -> if (wire.call("POST", "$at/studio/ask").optBoolean("free")) busy = null else asked = true }

    /** What was being written, in case the sheet is closed over it. */
    var draft = ""
    var draftKind = "Verse"

    /** Sends words that wait for the next save. Null when they are there, else why not. */
    suspend fun write(heading: String, body: String): String? = try {
        wire.call("PUT", "$at/words", JSONObject().put("heading", heading).put("body", body))
        draft = ""
        // One's own go in with one's own next save as well.
        if (turn) runCatching { beat() }
        controller?.message = busy?.takeIf { !it.you && !turn }?.let { "They go in when ${it.who} saves" } ?: "They go in with the next save"
        null
    } catch (e: IOException) { said(e) }

    private suspend fun change(work: suspend (SongController, File) -> Unit) {
        val c = controller ?: return
        val folder = dir ?: return
        if (step != null) return
        step = "One moment"
        trouble = null
        try { work(c, folder) } catch (e: CancellationException) { throw e } catch (e: IOException) { trouble = said(e) } finally { step = null }
    }

    /**
     * Sends the song as it is to everybody, with the words that were waiting
     * in it. With [leave] the studio is free afterwards. False, with [trouble]
     * saying why, when it didn't get through; nothing is lost then.
     */
    suspend fun save(leave: Boolean = false): Boolean {
        val c = controller ?: return false
        val folder = dir ?: return false
        if (!turn || step != null) return false
        step = "Saving for everybody"
        progress = 0f
        trouble = null
        try {
            val s = wire.call("POST", "$at/studio/beat", JSONObject().put("token", seat).put("version", version))
            heard(s)
            if (!s.getBoolean("turn")) throw SharedRefusal("moved_on", "")
            val words = waiting
            if (words.isNotEmpty()) c.addWords(words)
            val text = c.song.sharedText(title)
            val link = withContext(Dispatchers.IO) { SharedLink.of(folder) } ?: SharedLink(id, title)
            if (printOf(text) == link.print && words.isEmpty() && version > 0) {
                if (leave) leaveQuietly()
                changed = false
                return true
            }
            val there = s.getJSONArray("files").let { a -> (0 until a.length()).mapTo(HashSet()) { a.getJSONObject(it).getString("name") } }
            send(folder, c.song.sharedTakes().filter { it !in there })
            val body = JSONObject().put("token", seat).put("base", version).put("project", text).put("words", JSONArray(words.map { it.id })).put("leave", false)
            val r = try { wire.call("POST", "$at/versions", body) } catch (e: SharedRefusal) {
                if (e.code != "files_missing" || e.missing.isEmpty()) throw e
                send(folder, e.missing)
                wire.call("POST", "$at/versions", body)
            }
            version = r.getInt("version")
            withContext(Dispatchers.IO) { link.copy(title = title, version = version, print = printOf(text), yours = yours).write(folder) }
            waiting = waiting.filter { w -> words.none { it.id == w.id } }
            lookedAt = null
            changed = false
            sound(c)
            if (leave) leaveQuietly()
            c.message = if (words.isEmpty()) "Saved for everybody" else "Saved, with the lyrics from ${words.map { it.who }.distinct().joinToString(" and ")}"
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (e is SharedRefusal && e.code in setOf("moved_on", "not_your_turn")) {
                turn = false
                c.lookOnly = busy?.who ?: "Somebody else"
                trouble = "Somebody else went in while you were away. Yours is kept as a song of its own when you open theirs"
            } else trouble = said(e)
            return false
        } finally {
            step = null
        }
    }

    /** The recordings nobody else has yet. */
    private suspend fun send(folder: File, names: List<String>) {
        val audio = store.audioDir(folder)
        val all = names.map { File(audio, it) }.filter { it.isFile }
        val size = all.sumOf { it.length() }.coerceAtLeast(1).toDouble()
        var done = 0.0
        try {
            for ((i, f) in all.withIndex()) {
                step = if (all.size == 1) "Sending your recording" else "Sending recording ${i + 1} of ${all.size}"
                val ready = File(scratch.apply { mkdirs() }, "sending.wav")
                val p = withContext(Dispatchers.IO) { packTake(f, ready) }
                val part = f.length() / size
                wire.send("$at/files/${inAddress(f.name)}?token=$seat&frames=${p.frames}&channels=${p.channels}&gain=${p.gain}", ready) { progress = (done + part * it).toFloat() }
                done += part
                progress = done.toFloat()
            }
        } finally {
            withContext(Dispatchers.IO) { scratch.deleteRecursively() }
            step = "Saving for everybody"
        }
    }

    /** How it sounds now, for the others to hear on its page. Without it the song is saved all the same. */
    private suspend fun sound(c: SongController) {
        val now = c.mixPrint()
        if (now == mixed || c.status.recording) return
        step = "Making a mix to listen to"
        progress = 0f
        try {
            val wav = File(scratch.apply { mkdirs() }, "mix.wav")
            if (c.mixInto(wav)) {
                val ms = c.song.endFrame * 1000 / c.song.sampleRate
                wire.send("$at/mix?version=$version&ms=${ms.coerceAtLeast(1)}", wav) { progress = it }
                mixed = now
            }
        } catch (_: IOException) {
            // The last one stays.
        } finally {
            withContext(Dispatchers.IO) { scratch.deleteRecursively() }
        }
    }

    // Leaving ----------------------------------------------------------------------------

    /** Saves and gives the studio free. False when it didn't get through. */
    suspend fun close(): Boolean {
        if (!turn) { pulse?.cancel(); return true }
        withContext(Dispatchers.Default) { look() }
        val ok = if (changed || waiting.isNotEmpty() && version > 0) save(leave = true) else { leaveQuietly(); true }
        if (ok) { turn = false; pulse?.cancel() }
        return ok
    }

    /** Away without sending: it is still here the next time, and the studio is free. */
    suspend fun drop() { leaveQuietly(); turn = false; pulse?.cancel() }
    fun forget() { pulse?.cancel(); controller = null }

    private suspend fun leaveQuietly() { runCatching { wire.call("POST", "$at/studio/leave", JSONObject().put("token", seat)) } }
    private fun said(e: IOException) = if (e is SharedRefusal) e.message ?: "That didn't work" else "Can't reach Deivox. Your song is safe on this device"
}

/** A file's name as a piece of an address. */
internal fun inAddress(name: String): String = buildString {
    for (b in name.encodeToByteArray()) {
        val c = b.toInt() and 255
        if (c < 128 && (Char(c).isLetterOrDigit() || Char(c) in "-_.~")) append(Char(c)) else append('%').append(c.toString(16).uppercase().padStart(2, '0'))
    }
}
