package org.paw.app.social

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Something on its way up or down, shown over the tabs until it is there. */
class Posting internal constructor(val title: String, internal val parcel: Parcel? = null) {
    var progress by mutableFloatStateOf(0f)
    var step by mutableStateOf("Getting it ready")
    /** Why it isn't there, once it was given up for now. */
    var failed: String? by mutableStateOf(null)
        internal set
    /** Turned down for what it is: sending the same again is no use, it has to be changed. */
    var refused by mutableStateOf(false)
        internal set
    internal var job: Job? = null
}

/** A song being made small enough to send. */
class Shrink internal constructor(val source: File, val preview: Boolean, private val dir: File, scope: CoroutineScope, work: (File, File, Boolean, (Float) -> Boolean) -> OpusExport.Made) {
    var progress by mutableFloatStateOf(0f)
        private set
    /** Once it is done: how many bytes there are to send, or what is wrong with the song. */
    var size: Long? by mutableStateOf(null)
        private set
    var trouble: String? by mutableStateOf(null)
        private set
    private val stamp = source.lastModified() to source.length()
    internal val made: Deferred<OpusExport.Made> = scope.async(Dispatchers.IO) {
        try {
            work(source, dir, preview) { f -> progress = f; isActive }.also { size = it.song.length() + if (preview) it.preview.length() else 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = when {
                e.message?.contains("ENOSPC") == true -> "There isn't enough free space on this phone"
                e is IOException && e.message != null -> "Couldn't read that song: ${e.message}"
                else -> "Couldn't read that song. Try a WAV or MP3"
            }
            trouble = why
            throw ApiException(-1, "bad_audio", why)
        }
    }

    internal fun fits(file: File, withPreview: Boolean) = file == source && withPreview == preview && stamp == file.lastModified() to file.length() && trouble == null && !made.isCancelled
    internal fun stop() { made.cancel(); dir.deleteRecursively() }
}

/**
 * One post on the phone's disk: what it says, its files, and how far it got.
 * It is written down before anything is sent and crossed off as it goes, so it
 * outlives a lost connection and the app itself, and nothing is sent twice.
 */
internal class Parcel private constructor(val dir: File, private val o: JSONObject) {
    class Part(val name: String, val file: File, val type: String)

    /** song | beat | photo */
    val kind: String = o.getString("kind")
    val title: String = o.getString("title")
    /** What the server is told about it. */
    val body: JSONObject = o.getJSONObject("body")
    val source: File? = o.str("source")?.let(::File)
    val goal: Goal? = goalOf(o)
    val beat: BeatTag? = beatOf(o)
    /** What the beat maker wrote down about a beat. It is handed in once the beat is up. */
    val note: String? = o.str("note")
    val at: Long = o.getLong("at")
    val base: String get() = when (kind) { "beat" -> "/v1/beats"; "verse", "cypher" -> "/v1/cyphers"; else -> "/v1/tracks" }
    val battle: Boolean get() = goal is Goal.CallOut || goal is Goal.Answer
    val ready: Boolean get() = kind == "photo" || body.has("durationMs")

    /** The server's name for it, once it has one. */
    var id: String?
        get() = o.str("id")
        set(v) { o.put("id", v ?: JSONObject.NULL); save() }
    /** Published, whatever else is still to be done with it. */
    var live: Boolean
        get() = o.optBoolean("live")
        set(v) { o.put("live", v); save() }
    var refused: String?
        get() = o.str("refused")
        set(v) { o.put("refused", v ?: JSONObject.NULL); save() }

    val parts: List<Part> get() = listOf(Part("audio", File(dir, "song.opus"), "audio/ogg"), Part("preview", File(dir, "preview.opus"), "audio/ogg"), Part("cover", File(dir, COVER), "image/jpeg")).filter { it.file.exists() }
    private val gone: JSONArray get() = o.optJSONArray("sent") ?: JSONArray().also { o.put("sent", it) }
    fun isSent(p: Part) = (0 until gone.length()).any { gone.getString(it) == p.name }
    fun sent(p: Part) { gone.put(p.name); save() }

    /** The converted song moves in, and the server gets to know its length and shape. */
    fun take(made: OpusExport.Made, app: String = "") {
        fun move(from: File, to: String) { if (!from.renameTo(File(dir, to))) { from.copyTo(File(dir, to), overwrite = true); from.delete() } }
        move(made.song, "song.opus")
        if (kind == "song") move(made.preview, "preview.opus")
        body.put("durationMs", made.durationMs).put("peaks", made.peaks)
        if (made.hits.isNotEmpty()) body.put("hits", made.hits)
        made.facts?.let { runCatching { body.put("facts", JSONObject(it)) } }
        // Whether the sound map came out, for the count of how often it does. Nothing of the song is in it.
        if (made.measured > 0) body.put("mapped", JSONObject().put("why", made.mapless ?: "").put("tries", made.measured).put("app", app).put("on", "android"))
        body.put("bytes", parts.sumOf { it.file.length() })
        save()
    }

    /** As if nothing had been sent yet. */
    fun startOver() { o.put("sent", JSONArray()); o.put("live", false); id = null }

    private fun save() {
        val part = File(dir, "$NAME.part")
        part.writeText(o.toString())
        part.renameTo(File(dir, NAME))
    }

    companion object {
        private const val NAME = "post.json"
        const val COVER = "cover.jpg"

        fun create(folder: File, kind: String, title: String, body: JSONObject, source: File?, picture: ByteArray?, goal: Goal?, beat: BeatTag? = null, note: String? = null): Parcel {
            val dir = File(folder, System.nanoTime().toString()).apply { mkdirs() }
            if (picture != null) File(dir, COVER).writeBytes(picture)
            val o = JSONObject().put("kind", kind).put("title", title).put("body", body).put("source", source?.path ?: JSONObject.NULL).put("at", System.currentTimeMillis())
            note?.let { o.put("note", it) }
            goal?.write(o)
            beat?.write(o)
            return Parcel(dir, o).also { it.save() }
        }

        /** What was still on its way when the app was last here, oldest first. */
        fun all(folder: File): List<Parcel> = folder.listFiles().orEmpty().mapNotNull { d ->
            runCatching { Parcel(d, JSONObject(File(d, NAME).readText())) }.getOrElse { d.deleteRecursively(); null }
        }.sortedBy { it.at }
    }
}

/**
 * Everything on its way up, one after the other. A lost connection is waited
 * out for [patience]; after that, or after the app was closed, it goes on from
 * where it was the next time the app is opened. [UploadService] keeps the
 * phone from putting the app to sleep meanwhile.
 */
class Uploads internal constructor(private val context: Context, private val s: SocialSession) {
    private val folder = File(context.filesDir, "outbox")
    private val scratch = File(context.cacheDir, "social-upload")
    private val net = context.getSystemService(ConnectivityManager::class.java)
    private var line: Job? = null

    val all = mutableStateListOf<Posting>()
    /** The one that is being sent, or is next. */
    val current: Posting? get() = all.firstOrNull { it.failed == null }

    // Stood in for by tests, which have no codecs and little time.
    internal var work: (File, File, Boolean, (Float) -> Boolean) -> OpusExport.Made = OpusExport::make
    internal var patience = 5 * 60_000L
    internal var firstWait = 1_000L

    // Getting ready ---------------------------------------------------------------

    /** The song on the open form. It starts when the song is picked, so it is mostly done by the time the words are written. */
    var shrink: Shrink? by mutableStateOf(null)
        private set

    fun prepare(file: File, preview: Boolean) {
        if (shrink?.fits(file, preview) == true) return
        shrink?.stop()
        shrink = start(file, preview)
    }

    /** The form is closed: a song that isn't done yet needn't be. */
    fun leave(file: File) { shrink?.takeIf { it.source == file && !it.made.isCompleted }?.let { it.stop(); shrink = null } }

    private fun start(file: File, preview: Boolean) = Shrink(file, preview, File(scratch, System.nanoTime().toString()), s.scope, work)

    // Posting -----------------------------------------------------------------------

    fun post(song: NewSong): Posting {
        val body = JSONObject().put("title", song.title)
        song.about.ifBlank { null }?.let { body.put("description", it) }
        song.lyrics.ifBlank { null }?.let { body.put("lyrics", it) }
        if (song.kind.sound.isNotEmpty()) body.put("sound", JSONArray(song.kind.sound))
        if (song.kind.writing.isNotEmpty()) body.put("writing", JSONArray(song.kind.writing))
        song.kind.goingFor.trim().ifEmpty { null }?.let { body.put("goingFor", it) }
        song.kind.details.json()?.let { body.put("music", it) }
        if (!song.kind.barvis) body.put("barvis", false)
        body.put("explicit", song.explicit)
        song.beat?.id?.ifEmpty { null }?.let { body.put("beatId", it) }
        song.beatCredit.ifBlank { null }?.let { body.put("beatCredit", it) }
        if (song.feats.isNotEmpty()) body.put("feats", JSONArray(song.feats))
        if (song.guests.isNotEmpty()) body.put("guests", JSONArray(song.guests))
        (song.goal as? Goal.Cypher)?.let { body.put("cypherId", it.cypher.id) }
        (song.goal as? Goal.Shared)?.let { body.put("sharedId", it.id) }
        (song.goal as? Goal.Enter)?.let { body.put("contestId", it.contest) }
        if (song.goal is Goal.CallOut || song.goal is Goal.Answer) body.put("battle", true)
        return add(Parcel.create(folder, "song", song.title, body, song.file, song.cover, song.goal, song.beat))
    }

    fun post(beat: NewBeat): Posting {
        val body = JSONObject().put("title", beat.title).put("rightsOk", true)
        beat.about.ifBlank { null }?.let { body.put("about", it) }
        beat.genre.ifBlank { null }?.let { body.put("genre", it) }
        beat.bpm?.let { body.put("bpm", it) }
        beat.key.ifBlank { null }?.let { body.put("key", it) }
        return add(Parcel.create(folder, "beat", beat.title, body, beat.file, beat.cover, null, note = beat.note))
    }

    /** The voice for a cypher. It goes to the cypher itself and is no post. */
    fun sendVerse(file: File, goal: Goal.Verse): Posting = add(Parcel.create(folder, "verse", goal.cypher.title, JSONObject(), file, null, goal))

    /** A cypher on a beat of one's own, which goes up right after. */
    fun startCypher(body: JSONObject, beat: File): Posting = add(Parcel.create(folder, "cypher", body.getString("title"), body, beat, null, null))

    fun postPhoto(about: String, jpeg: ByteArray): Posting {
        val body = JSONObject().put("kind", "photo").put("bytes", jpeg.size)
        about.ifBlank { null }?.let { body.put("description", it) }
        return add(Parcel.create(folder, "photo", "Photo", body, null, jpeg, null))
    }

    private fun add(x: Parcel): Posting {
        val p = Posting(x.title, x)
        all += p
        go()
        return p
    }

    fun again(p: Posting) {
        p.failed = null
        p.refused = false
        p.parcel?.refused = null
        go()
    }

    /** The app is in front again: whatever the connection held up gets another try. */
    fun resume() {
        for (p in all) if (p.failed != null && !p.refused) p.failed = null
        go()
    }

    /** What the last visit left behind. A post from days ago waits for a word first. */
    fun restore() {
        s.scope.launch {
            if (shrink == null && current == null) withContext(Dispatchers.IO) { scratch.deleteRecursively() }
            if (!s.signedIn) return@launch
            val now = System.currentTimeMillis()
            for (x in withContext(Dispatchers.IO) { Parcel.all(folder) }) {
                if (all.any { it.parcel?.dir == x.dir }) continue
                all += Posting(x.title, x).also { p ->
                    p.refused = x.refused != null
                    p.failed = x.refused ?: if (now - x.at > 24 * 3600_000L) "It was still waiting to be sent" else null
                }
            }
            go()
        }
    }

    /** Off the list, with nothing on the server to clear up. */
    internal fun forget(p: Posting) {
        all.remove(p)
        p.parcel?.dir?.deleteRecursively()
    }

    /** Takes it away, and what the server has of it so far. */
    fun drop(p: Posting) {
        all.remove(p)
        p.job?.cancel()
        val x = p.parcel ?: return
        s.scope.launch {
            withContext(Dispatchers.IO) { x.dir.deleteRecursively() }
            if (x.kind != "verse" && (!x.live || x.battle)) x.id?.let { s.quietly { s.api.delete("${x.base}/$it") } }
        }
    }

    /** Signed out: nothing of this account stays on its way. */
    fun clear() {
        for (p in all) p.job?.cancel()
        all.clear()
        shrink?.stop()
        shrink = null
        folder.deleteRecursively()
    }

    // Sending -------------------------------------------------------------------------

    private fun go() {
        if (line?.isActive == true || current == null) return
        UploadService.follow(context)
        line = s.scope.launch {
            while (true) {
                val p = current ?: break
                val job = launch { send(p) }
                p.job = job
                job.join()
                // Cancelled halfway, by the X or by signing out, it is off the list already.
                if (p.failed == null) all.remove(p)
            }
        }.also { it.invokeOnCompletion { UploadService.follow(context) } }
    }

    private suspend fun send(p: Posting) {
        val x = p.parcel ?: return
        try {
            val lead = if (x.ready) 0f else ready(p, x)
            val arrived = deliver(p, x, lead)
            withContext(Dispatchers.IO) { x.dir.deleteRecursively() }
            if (x.goal != null) x.source?.let(SongNote::reached)
            all.remove(p)
            s.message = arrived.words
            x.id?.let { if (x.kind == "song") s.posted += it }
            if (!s.visible) UploadService.tell(context, "${x.title} is up", arrived.words, arrived.target)
            s.refreshMe()
            s.arriveAt(arrived.route)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Anything but a refusal is the line's fault, an answer that makes no sense too.
            val why = s.trouble(e as? IOException ?: IOException(e))
            // Signed out on the way: gone with the account.
            if (p !in all) { s.message = why; return }
            val no = e is ApiException && !e.passing
            p.refused = no
            p.failed = if (no) why else "The connection was lost"
            if (no) {
                // Nothing half done stays on the server, and no verse without its battle.
                if (x.kind != "verse" && (!x.live || x.battle)) x.id?.let { s.quietly { s.api.delete("${x.base}/$it") } }
                x.startOver()
                x.refused = why
                s.refused(p)
            }
            if (!s.visible) UploadService.tell(context, "${x.title} didn't go up", if (no) why else "Open Deivox to try again", null)
        }
    }

    /** Waits for the converted song, and says how much of the bar that took. */
    private suspend fun ready(p: Posting, x: Parcel): Float {
        val file = x.source
        if (file == null || !file.exists()) throw ApiException(-1, "no_file", "The song isn't on this phone any more")
        val preview = x.kind == "song"
        val it = shrink?.takeIf { it.fits(file, preview) }?.also { shrink = null } ?: start(file, preview)
        val lead = if (it.made.isCompleted) 0f else 0.5f
        p.step = "Getting it ready"
        try {
            while (!it.made.isCompleted) { p.progress = it.progress * lead; delay(60) }
            val made = it.made.await()
            if ((x.goal as? Goal.CallOut)?.matchup != null && made.durationMs > 90_000L) throw ApiException(400, "long_verse", "Trim this verse to 90 seconds or less.")
            withContext(Dispatchers.IO) { x.take(made, runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()) }
        } finally {
            it.stop()
        }
        return lead
    }

    private class Arrived(val route: Route, val target: String, val words: String)

    private suspend fun deliver(p: Posting, x: Parcel, lead: Float): Arrived {
        p.step = "Sending"
        p.progress = lead
        val goal = x.goal
        // No use sending a verse to a battle that closed in the meantime.
        if (goal is Goal.Answer && !x.live && patiently(p) { s.api.battle(goal.battle) }.status != "open") throw ApiException(409, "battle_closed", "This battle isn't open any more")
        try {
            put(p, x, lead)
        } catch (e: ApiException) {
            // The server clears away what was left half sent for a day.
            if (e.code != "no_track" && e.code != "no_beat") throw e
            x.startOver()
            put(p, x, lead)
        }
        val id = x.id!!
        return when {
            x.kind == "verse" -> Arrived(Route.CypherPage(id), "cypher:$id", "Your verse is in")
            x.kind == "cypher" -> Arrived(Route.CypherPage(id), "cypher:$id", "Your cypher is open")
            goal is Goal.Shared -> Arrived(Route.TrackPage(id), "track:$id", "It is out, on everybody's page")
            goal is Goal.Cypher -> Arrived(Route.TrackPage(id), "track:$id", "The cypher is up, on everybody's page")
            x.kind == "photo" -> Arrived(Route.TrackPage(id), "track:$id", "Posted")
            x.kind == "beat" -> Arrived(Route.BeatPage(id), "beat:$id", "Your beat is up. You'll hear when someone gets on it")
            goal is Goal.CallOut && goal.matchup != null -> {
                patiently(p) { s.api.post("/v1/matches/${goal.matchup}/verse", "trackId" to id, "round" to goal.round) }
                Arrived(Route.Battles(4), "leagues", "Round ${goal.round} submitted")
            }
            goal is Goal.CallOut -> callOut(p, id, goal).let {
                val said = if (goal.handle != null) "@${goal.handle} has been called out" else "Your battle is open"
                // A server from before blind battles puts it up for everybody to hear, and that has to be said.
                Arrived(Route.BattlePage(it.id), "battle:${it.id}", if (goal.visible || it.blind) said else "$said. People can hear your verse")
            }
            goal is Goal.Answer -> { answer(p, id, goal); Arrived(Route.BattlePage(goal.battle), "battle:${goal.battle}", "Your answer is in. Voting is open") }
            goal is Goal.Enter -> {
                val inIt = patiently(p) { s.api.track(id) }.contestId == goal.contest
                Arrived(Route.ContestPage(goal.contest), "contest:${goal.contest}", if (inIt) "You're in ${goal.title}" else "Posted, but ${goal.title} is closed")
            }
            else -> Arrived(Route.TrackPage(id), "track:$id", "Posted, and up for judging")
        }
    }

    /** The post itself, its files side by side, and then live. Each step that was done before is skipped. */
    private suspend fun put(p: Posting, x: Parcel, lead: Float) {
        val id = x.id ?: (if (x.kind == "verse") (x.goal as Goal.Verse).cypher.id else patiently(p) { s.api.post(x.base, x.body) }.let { it.optJSONObject("cypher") ?: it }.getString("id")).also { x.id = it }
        val total = x.parts.sumOf { it.file.length() }.coerceAtLeast(1).toFloat()
        val moved = java.util.concurrent.ConcurrentHashMap<String, Float>()
        fun show() { p.progress = lead + (1 - lead) * 0.96f * moved.values.sum() / total }
        // One after the other: on a slow line two at once only make each other late.
        for (part in x.parts) {
            val size = part.file.length()
            val at = "${x.base}/$id/" + when (x.kind) { "verse" -> "verse?ms=${x.body.getLong("durationMs")}"; "cypher" -> "beat"; else -> part.name }
            val on = { f: Float -> moved[part.name] = f * size; show() }
            if (x.isSent(part)) { on(1f); continue }
            if (part.name == "cover") patiently(p) { s.api.upload(at, part.file, part.type, on) } else s.api.inPieces(at, part.file, part.type, on) { patiently(p, it) }
            x.sent(part)
        }
        if (x.kind == "verse" || x.kind == "cypher") x.live = true  // there with its file
        if (!x.live) {
            try { patiently(p) { s.api.post("${x.base}/$id/publish") } } catch (e: ApiException) {
                // It went live and only the answer was lost.
                if (e.code != "already_published") throw e
            }
            x.live = true
        }
        // The beat is up either way: a server that can't read the note, or doesn't know of any, does without.
        x.note?.takeIf { x.kind == "beat" }?.let { n ->
            try { patiently(p) { s.api.put("/v1/beats/$id/music", "made" to JSONObject(n)) } } catch (e: ApiException) { if (e.passing) throw e }
        }
        p.progress = 0.98f
    }

    private suspend fun callOut(p: Posting, id: String, goal: Goal.CallOut): Battle = try {
        patiently(p) { s.api.post("/v1/battles", "trackId" to id, "to" to goal.handle, "blind" to !goal.visible) }.getJSONObject("battle").let(Battle::from)
    } catch (e: ApiException) {
        // Called out already, on a try whose answer was lost.
        if (e.code != "track_in_battle") throw e
        s.api.battles("mine").first.firstOrNull { it.by?.id == id } ?: throw e
    }

    private suspend fun answer(p: Posting, id: String, goal: Goal.Answer) = try {
        patiently(p) { s.api.post("/v1/battles/${goal.battle}/answer", "trackId" to id) }
    } catch (e: ApiException) {
        if (e.code != "battle_closed" || s.api.battle(goal.battle).to?.id != id) throw e
        null
    }

    /** Tries [block] again as long as only the connection stands in its way. */
    private suspend fun <T> patiently(p: Posting, block: suspend () -> T): T {
        val since = System.nanoTime()
        var wait = firstWait
        while (true) {
            try {
                return block().also { p.step = "Sending" }
            } catch (e: IOException) {
                if (e is ApiException && !e.passing || (System.nanoTime() - since) / 1_000_000 > patience) throw e
                p.step = if (net.activeNetwork == null) "Waiting for a connection" else "Trying again"
                val before = net.activeNetwork
                val end = System.nanoTime() + wait * 1_000_000
                // A new connection ends the wait.
                while (System.nanoTime() < end && net.activeNetwork.let { it == null || it == before }) delay(minOf(wait, 300L))
                wait = (wait * 2).coerceAtMost(20_000)
            }
        }
    }
}

/** Whether the same request can go through a moment later: the server had a bad moment, or wasn't reached. */
internal val ApiException.passing: Boolean get() = status == 0 || status == 408 || (status in 500..599 && status != 507)
