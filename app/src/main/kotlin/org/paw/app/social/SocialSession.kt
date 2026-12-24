package org.paw.app.social

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The bottom bar, with + between Studio and Discover. */
enum class Tab(val label: String, val glyph: Glyph) {
    Feed("Feed", Glyph.Home),
    Studio("Studio", Glyph.Mic),
    Discover("Discover", Glyph.Search),
    Me("Me", Glyph.Person),
}

/** Screens pushed over a tab, newest last. */
sealed interface Route {
    data class TrackPage(val id: String) : Route
    data class StatsPage(val id: String) : Route
    data class EditTrack(val id: String) : Route
    data class Likers(val id: String) : Route
    data class ProfilePage(val handle: String) : Route
    data class Follows(val handle: String, val followers: Boolean) : Route
    data object EditProfile : Route
    data class CrewPage(val slug: String) : Route
    data object Crews : Route
    data object NewCrew : Route
    data class EditCrew(val slug: String) : Route
    data object Contests : Route
    data class ContestPage(val id: String) : Route
    data object BeatDayPage : Route
    data class Charts(val kind: String = "songs") : Route
    data class Battles(val tab: Int = 0) : Route
    data class BattlePage(val id: String) : Route
    /** Getting a verse for [goal]: record it on a beat, or pick a finished song. */
    data class GetVerse(val goal: Goal, val beat: BeatTag? = null) : Route
    /** The beat library; with [goal], picking one for it. */
    data class Beats(val goal: Goal? = null) : Route
    data class BeatPage(val id: String, val goal: Goal? = null) : Route
    data object PostBeat : Route
    data class Post(val mix: Mixdown? = null, val goal: Goal? = null) : Route
    data object PostPhoto : Route
    data object Judge : Route
    data class FeedbackPage(val track: String? = null) : Route
    data object Activity : Route
    data object CareerPage : Route
    data class Search(val text: String = "") : Route
    data class TagPage(val tag: String) : Route
    data object Featured : Route
    data class PlaylistPage(val id: String) : Route
    data class Playlists(val official: Boolean) : Route
    data object Chats : Route
    data class Chat(val handle: String) : Route
    data class RoomPage(val id: String) : Route
    data class RoomInfo(val id: String) : Route
    data class NewRoom(val kind: String) : Route
    data class AddToRoom(val id: String) : Route
    data object NewChat : Route
    data object Collabs : Route
    data class NewCollab(val handle: String = "") : Route
    data class CollabPage(val id: String) : Route
    data object Account : Route
    data object Settings : Route
    data object Security : Route
    data object TwoStep : Route
    data object NewPassword : Route
    data object Blocked : Route
    data object StorePage : Route
    data object ReviewQueue : Route
    data object Team : Route
    data object Reports : Route
    data object NewContest : Route
    data object NewNews : Route
}

/** What a new song is for, beyond being heard. */
sealed interface Goal {
    /** A verse that calls [handle] out, or anyone when it is null. */
    data class CallOut(val handle: String?) : Goal
    data class Answer(val battle: String, val against: String) : Goal
    data class Enter(val contest: String, val title: String) : Goal
}

/** A finished mix the studio left on the phone, offered for posting. */
data class Mixdown(
    val song: String, val file: File, val modified: Long,
    val lyrics: String = "",
    /** The library beat it was made on, and what it was made for. */
    val beat: BeatTag? = null, val goal: Goal? = null,
)

/** What the studio does for this side. The activity hands one in; the screens never touch the studio themselves. */
interface StudioDoor {
    /** Opens a new song, on [beat] when there is one, that remembers what it is for. */
    fun record(name: String, beat: Beat?, sound: File?, goal: Goal?)
    /** Opens a new song on its lyrics. */
    fun write()
    /** Every exported mix, newest first. Reads the disk. */
    fun mixes(): List<Mixdown>
    fun settings()
}

data class NewSong(
    val file: File, val title: String, val about: String = "", val lyrics: String = "", val genre: String = "", val explicit: Boolean = false,
    val feats: List<String> = emptyList(), val beatId: String? = null, val beatCredit: String = "", val cover: ByteArray? = null, val goal: Goal? = null,
)

data class NewBeat(
    val file: File, val title: String, val about: String = "", val genre: String = "", val bpm: Double? = null, val key: String = "", val cover: ByteArray? = null,
)

/**
 * Something a screen does while it is there that talks to the server. It
 * comes back from every call to the main thread, whoever runs the screen;
 * what it then sets is read by layout, which must not be overtaken.
 */
@Composable
fun Work(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) = LaunchedEffect(*keys) { withContext(Dispatchers.Main.immediate, block) }

/** Something on its way up, shown over the tabs until it is there. */
class Posting(val title: String) {
    var progress by mutableFloatStateOf(0f)
    var step by mutableStateOf("Getting it ready")
}

/** Something a screen fetched: null until it is here, [failed] when it couldn't be. */
class Load<T : Any>(start: T?, private val keep: (T) -> Unit) {
    private var held: T? by mutableStateOf(start)
    var value: T?
        get() = held
        set(v) { held = v; if (v != null) keep(v) }
    var failed: String? by mutableStateOf(null)
        internal set
    var busy by mutableStateOf(false)
        internal set
    internal var turn by mutableIntStateOf(0)
    fun again() { turn++ }
}

/** A list that comes in pages; [next] is where the following one starts. */
class Pages<T : Any>(start: List<T>?, internal var next: Long?) {
    var items: List<T>? by mutableStateOf(start)
    var failed: String? by mutableStateOf(null)
        internal set
    var busy by mutableStateOf(false)
        internal set
    internal var turn by mutableIntStateOf(0)
    internal var done = -1
    internal var at = 0L
    internal var appending = false
    val hasMore: Boolean get() = next != null
    fun again() { appending = false; turn++ }
    fun more() { if (!busy && next != null) { appending = true; turn++ } }
}

/**
 * Everything the social side keeps between screens: who is signed in, which
 * screens are open, what is playing, what is on its way up. One for the whole
 * app, so music and uploads go on when the screen goes. It has its own
 * preferences file; the studio's settings are never touched by it.
 */
class SocialSession(context: Context, val scope: CoroutineScope, prefs: SharedPreferences? = null, server: String = BuildDefaults.SERVER) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = prefs ?: appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Where Deivox lives. Built in, never shown: people only ever see "Deivox". */
    val serverUrl: String = server
    var token: String? by mutableStateOf(this.prefs.getString(KEY_TOKEN, null))
        private set
    var me: Profile? by mutableStateOf(null)

    val api = SocialApi({ serverUrl }, { token })
    val player = SocialPlayer(appContext, scope)
    val pictures = Pictures(appContext) { api.url(it) }

    val signedIn: Boolean get() = token != null
    fun isMe(p: Person?) = p != null && p.handle.equals(me?.handle, ignoreCase = true)

    var studio: StudioDoor? = null

    init {
        player.onNext = { skip(1) }
        player.onPrevious = { if (player.positionMs > 4_000) player.seekTo(0) else skip(-1) }
        player.onChange = { PlaybackService.follow(appContext, player) }
        player.onFail = { message = it }
    }

    // Where we are --------------------------------------------------------------

    /** Signed in, the app opens on the feed; otherwise on the studio. */
    var tab: Tab by mutableStateOf(if (token != null) Tab.Feed else Tab.Studio)
    var stack: List<Route> by mutableStateOf(emptyList())
        private set
    var message: String? by mutableStateOf(null)
    var offline: Boolean by mutableStateOf(false)
    /** A sheet over whatever is open; it gets the function that closes it. */
    var sheet: (@Composable (close: () -> Unit) -> Unit)? by mutableStateOf(null)
        private set
    fun show(content: @Composable (close: () -> Unit) -> Unit) { sheet = content }
    fun hideSheet() { sheet = null }

    fun open(route: Route) {
        hideSheet()
        if (stack.lastOrNull() != route) stack = stack + route
    }
    /** Opens [route] in place of the screen on top. */
    fun swap(route: Route) { hideSheet(); stack = stack.dropLast(1) + route }
    fun back(): Boolean {
        if (sheet != null) { hideSheet(); return true }
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        return true
    }
    fun select(t: Tab) {
        hideSheet()
        tab = t
        stack = emptyList()
    }

    /** Opens what a notification, a news item or a deivox:// link points at: "track:t_1", "beatday". */
    fun follow(target: String) {
        val kind = target.substringBefore(':')
        val id = target.substringAfter(':', "")
        when (kind) {
            "track" -> open(Route.TrackPage(id))
            "battle" -> open(Route.BattlePage(id))
            "contest" -> open(Route.ContestPage(id))
            "playlist" -> open(Route.PlaylistPage(id))
            "beat" -> open(Route.BeatPage(id))
            "crew" -> open(Route.CrewPage(id))
            "user" -> open(Route.ProfilePage(id))
            "room" -> open(Route.RoomPage(id))
            "chat" -> open(Route.Chat(id))
            "collab" -> open(Route.CollabPage(id))
            "beatday" -> open(Route.BeatDayPage)
            "clash" -> open(Route.Charts("crews"))
            "top" -> open(Route.Charts())
            "judge" -> open(Route.Judge)
            "chats" -> open(Route.Chats)
            "activity" -> open(Route.Activity)
            "feedback" -> open(Route.FeedbackPage(id))
            "devices" -> open(Route.Security)
            "me" -> select(Tab.Me)
        }
    }

    // Asking the server ---------------------------------------------------------

    private fun trouble(e: IOException): String {
        if (e is ApiException) {
            if (e.code == "signed_out" && signedIn) {
                forgetAccount()
                message = e.message
            }
            if (e.status == 0) offline = true
            return e.message ?: "Something went wrong"
        }
        offline = true
        return "Can't reach Deivox right now. The studio still works offline"
    }

    /** Runs [block], turning failures into [message]. */
    fun call(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
            offline = false
        } catch (e: IOException) {
            message = trouble(e)
        }
    }

    /** For polling: null on any failure, without a message. */
    suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block().also { offline = false }
    } catch (e: IOException) {
        trouble(e)
        null
    }

    /** Runs something the server wants the password for again, asking for it when it does. */
    fun guarded(block: suspend () -> Unit): Job = call {
        try {
            block()
        } catch (e: ApiException) {
            if (e.code != "confirm_first") throw e
            show { close -> ConfirmSheet(this@SocialSession, close) { call(block) } }
        }
    }

    suspend fun confirm(password: String) {
        val h = me?.handle ?: throw ApiException(401, "signed_out", "Signed out. Sign in again")
        api.post("/v1/me/confirm", "key" to PasswordKey.of(h, password))
    }

    /** What screens fetched lately, so going back shows it at once while it is fetched again. */
    private val kept = object : LinkedHashMap<String, Any>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>) = size > 80
    }

    @Suppress("UNCHECKED_CAST")
    @Composable
    fun <T : Any> load(key: String, fetch: suspend () -> T): Load<T> {
        val l = remember(key) { Load(kept[key] as T?) { kept[key] = it } }
        val latest by rememberUpdatedState(fetch)
        Work(key, l.turn) {
            l.busy = true
            l.failed = null
            try {
                l.value = latest()
                offline = false
            } catch (e: IOException) {
                l.failed = trouble(e)
            } finally {
                l.busy = false
            }
        }
        return l
    }

    @Suppress("UNCHECKED_CAST")
    @Composable
    fun <T : Any> pages(key: String, fetch: suspend (Long?) -> Pair<List<T>, Long?>): Pages<T> {
        val p = remember(key) { (kept[key] as Pages<T>?) ?: Pages<T>(null, null).also { kept[key] = it } }
        val latest by rememberUpdatedState(fetch)
        Work(key, p.turn) {
            // Coming back to a list finds it as it was left, unless that was a while ago.
            if (p.items != null && p.done == p.turn && System.currentTimeMillis() - p.at < 5 * 60_000) return@Work
            val from = if (p.appending) p.next else null
            p.appending = false
            p.busy = true
            p.failed = null
            try {
                val (list, next) = latest(from)
                p.items = if (from == null) list else p.items.orEmpty() + list
                p.next = next
                p.done = p.turn
                p.at = System.currentTimeMillis()
                offline = false
            } catch (e: IOException) {
                p.failed = trouble(e)
            } finally {
                p.busy = false
            }
        }
        return p
    }

    // Songs, the same on every screen -------------------------------------------

    /** Deleted here: out of every list at once. */
    val gone = mutableStateListOf<String>()
    /** Goes up when someone was blocked or unblocked, so open pages look again. */
    var blockTurn by mutableIntStateOf(0)

    /** What was tapped here and may be newer than what a list says. */
    private val touched = mutableStateMapOf<String, Track>()
    private val follows = mutableStateMapOf<String, Boolean>()

    /** The song as it stands now: likes and reactions just given included. */
    fun now(t: Track): Track {
        val x = touched[t.id] ?: return t
        return t.copy(youLiked = x.youLiked, likes = x.likes, reactions = x.reactions, yourReactions = x.yourReactions, comments = maxOf(t.comments, x.comments), link = x.link)
    }

    /** A fresh copy from the server beats what was tapped before. */
    fun fresh(t: Track): Track { touched[t.id] = t; return t }

    fun like(t: Track) {
        val was = now(t)
        val on = !was.youLiked
        touched[t.id] = was.copy(youLiked = on, likes = (was.likes + if (on) 1 else -1).coerceAtLeast(0))
        call { undoing({ touched[t.id] = was }) { api.set("/v1/tracks/${t.id}/like", on) } }
    }

    fun react(t: Track, kind: String) {
        val was = now(t)
        val on = kind !in was.yourReactions
        val n = ((was.reactions[kind] ?: 0) + if (on) 1 else -1).coerceAtLeast(0)
        touched[t.id] = was.copy(
            reactions = if (n > 0) was.reactions + (kind to n) else was.reactions - kind,
            yourReactions = if (on) was.yourReactions + kind else was.yourReactions - kind,
        )
        call { undoing({ touched[t.id] = was }) { api.set("/v1/tracks/${t.id}/react/$kind", on) } }
    }

    private suspend fun undoing(undo: () -> Unit, block: suspend () -> Unit) {
        try { block() } catch (e: IOException) { undo(); throw e }
    }

    fun commented(t: Track, by: Int) { touched[t.id] = now(t).let { it.copy(comments = (it.comments + by).coerceAtLeast(0)) } }

    fun following(p: Person): Boolean? = follows[p.handle] ?: p.youFollow
    fun follow(p: Person, on: Boolean) {
        val was = following(p)
        follows[p.handle] = on
        call { undoing({ if (was != null) follows[p.handle] = was else follows.remove(p.handle) }) { api.set("/v1/users/${SocialApi.q(p.handle)}/follow", on) } }
    }

    // Playing -------------------------------------------------------------------

    /** The song in the player and the ones around it. */
    var nowPlaying: Track? by mutableStateOf(null)
        private set
    private var queue: List<Track> = emptyList()

    /** Plays [t], or pauses it if it is the one playing. The rest of [from] follows. */
    fun play(t: Track, from: List<Track> = listOf(t)) {
        if (player.current == t.id) return player.toggle()
        queue = from.filter { it.audio != null }
        start(t)
    }

    private fun start(t: Track) {
        val path = t.audio ?: return
        nowPlaying = t
        player.play(t.id, api.url(path), api.authHeaders(), NowPlaying(t.title, t.people.joinToString(", ") { it.label }, t.cover, t.durationMs)) { skip(1, ended = true) }
        // Counted once it was really listened to, not for a tap past it.
        scope.launch {
            delay(5_000)
            if (player.current == t.id && signedIn) quietly { api.post("/v1/tracks/${t.id}/play", "source" to (t.slot ?: "organic")) }
        }
    }

    fun skip(by: Int, ended: Boolean = false) {
        val at = queue.indexOfFirst { it.id == player.current }
        val next = queue.getOrNull(at + by)
        if (at >= 0 && next != null) start(next) else if (ended) player.pause()
    }
    val hasNext: Boolean get() = queue.indexOfFirst { it.id == nowPlaying?.id }.let { it >= 0 && it < queue.size - 1 }

    /** A beat, listened to where it is shown. */
    fun play(b: Beat) {
        val path = b.audio ?: return
        nowPlaying = null
        player.play("beat:${b.id}", api.url(path), api.authHeaders(), NowPlaying(b.title, b.by.label, b.cover, b.durationMs))
    }

    /** Anything else with a sound: something sent in a chat. */
    fun play(a: Attachment) {
        val path = a.audio ?: return
        val key = if (a.kind == "beat") "beat:${a.id}" else a.id
        nowPlaying = if (a.kind == "track") Track(a.id, a.title, a.by ?: Person(""), a.durationMs, audio = path, cover = a.cover) else null
        player.play(key, api.url(path), api.authHeaders(), NowPlaying(a.title, a.by?.label ?: "", a.cover, a.durationMs))
    }

    // Battles -------------------------------------------------------------------

    private val bouts = mutableStateMapOf<String, Battle>()
    private var hearing: Job? = null

    /** The battle as it stands: what was heard and voted on this phone included. */
    fun now(b: Battle): Battle {
        val x = bouts[b.id] ?: return b
        return b.copy(
            yourVote = b.yourVote ?: x.yourVote, byShare = b.byShare ?: x.byShare, votes = maxOf(b.votes, x.votes), comments = maxOf(b.comments, x.comments),
            heardBy = maxOf(b.heardBy, x.heardBy), heardTo = maxOf(b.heardTo, x.heardTo), needBy = maxOf(b.needBy, x.needBy), needTo = maxOf(b.needTo, x.needTo),
        )
    }

    /** Plays one verse; the other follows. What was heard is told to the server, which counts votes only from ears. */
    fun playVerse(b: Battle, side: String) {
        val t = (if (side == "by") b.by else b.to) ?: return
        if (player.current == t.id) return player.toggle()
        queue = listOfNotNull(b.by, b.to)
        start(t)
        if (!b.live || b.yourSide != null || now(b).yourVote != null || !signedIn) return
        hearing?.cancel()
        hearing = scope.launch {
            var said = ""
            var since = 0
            while (isActive) {
                val at = when (player.current) { b.by?.id -> "by"; b.to?.id -> "to"; else -> return@launch }
                if (at != said || (player.playing && since >= 3)) {
                    said = at
                    since = 0
                    quietly { api.post("/v1/battles/${b.id}/heard", "side" to at, "ms" to player.positionMs) }?.let { r ->
                        val x = now(b)
                        bouts[b.id] = if (at == "by") x.copy(heardBy = r.optLong("heardMs"), needBy = r.optLong("needMs")) else x.copy(heardTo = r.optLong("heardMs"), needTo = r.optLong("needMs"))
                    }
                }
                delay(1_000)
                since++
            }
        }
    }

    fun vote(b: Battle, side: String) = call { bouts[b.id] = Battle.from(api.post("/v1/battles/${b.id}/vote", "side" to side).getJSONObject("battle")) }

    fun stopPlaying() {
        player.release()
        nowPlaying = null
        queue = emptyList()
    }

    // The account ---------------------------------------------------------------

    /** Shown until it is written down: after joining, or after getting back in. */
    var freshRecoveryCode: String? by mutableStateOf(this.prefs.getString(KEY_RECOVERY, null))
        private set

    private fun keepRecovery(code: String?) {
        freshRecoveryCode = code
        prefs.edit().apply { if (code == null) remove(KEY_RECOVERY) else putString(KEY_RECOVERY, code) }.apply()
    }
    fun recoveryWritten() = keepRecovery(null)

    private fun arrive(r: JSONObject) {
        kept.clear()
        token = r.getString("token")
        prefs.edit().putString(KEY_TOKEN, token).apply()
        r.str("recoveryCode")?.let(::keepRecovery)
        me = Profile.from(r.getJSONObject("user"))
        select(Tab.Feed)
        PulseJob.schedule(appContext)
    }

    private fun forgetAccount() {
        token = null
        me = null
        unreadChats = 0
        unreadActivity = 0
        kept.clear()
        touched.clear()
        follows.clear()
        bouts.clear()
        player.songs.clear()
        keepRecovery(null)
        prefs.edit().remove(KEY_TOKEN).apply()
        PulseJob.cancel(appContext)
    }

    private val device: String get() = "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"

    suspend fun signup(handle: String, name: String, invite: String, ageOk: Boolean, password: String) =
        arrive(api.signup(handle, name, invite, ageOk, PasswordKey.of(handle, password), device))
    suspend fun login(handle: String, password: String, code: String?) = arrive(api.login(handle, PasswordKey.of(handle, password), code, device))
    suspend fun claim(handle: String, password: String, code: String) = arrive(api.claim(handle, PasswordKey.of(handle, password), code, device))
    suspend fun newPassword(password: String) {
        val h = me?.handle ?: return
        // The first one an account gets comes with a recovery code to write down.
        api.post("/v1/me/password", "key" to PasswordKey.of(h, password)).str("recoveryCode")?.let(::keepRecovery)
        refreshMe()
    }
    fun newRecoveryCode() = guarded { api.post("/v1/me/recovery-code").str("recoveryCode")?.let(::keepRecovery) }

    fun signout() = call {
        quietly { api.post("/v1/signout") }
        stopPlaying()
        forgetAccount()
        select(Tab.Studio)
    }
    fun deleteAccount() = guarded {
        api.delete("/v1/me")
        stopPlaying()
        forgetAccount()
        select(Tab.Studio)
        message = "Your account and everything you posted is deleted. Your songs in the studio are still here"
    }

    /** Fetched again beside whatever is open, which says for itself when there is no connection. */
    fun refreshMe(): Job = scope.launch { quietly { if (signedIn) me = Profile.from(api.me().getJSONObject("user")) } }

    // The badges ----------------------------------------------------------------

    var unreadChats: Int by mutableIntStateOf(0)
    var unreadActivity: Int by mutableIntStateOf(0)

    suspend fun pulse() {
        val p = quietly { api.get("/v1/pulse") } ?: return
        unreadChats = p.optInt("chats")
        unreadActivity = p.optInt("activity")
        me = me?.copy(credits = p.optInt("credits", me?.credits ?: 0))
    }

    // Small choices that stay on this phone -------------------------------------

    fun flag(name: String): Boolean = prefs.getBoolean("flag_$name", false)
    fun flag(name: String, on: Boolean) { prefs.edit().putBoolean("flag_$name", on).apply() }

    // Going up ------------------------------------------------------------------

    var posting: Posting? by mutableStateOf(null)
        private set
    private var postingJob: Job? = null
    /** What just went up, for the screens that want to celebrate it. */
    val posted = mutableStateListOf<String>()

    private fun goUp(title: String, work: suspend (Posting) -> Unit) {
        if (posting != null) { message = "One upload at a time. ${posting?.title} is still going up"; return }
        val p = Posting(title)
        posting = p
        postingJob = call { try { work(p) } finally { posting = null } }
    }

    fun cancelPosting() { postingJob?.cancel(); posting = null }

    private suspend fun shrink(file: File, p: Posting, preview: Boolean): OpusExport.Made = try {
        withContext(Dispatchers.IO) { OpusExport.make(file, File(appContext.cacheDir, "social-upload"), preview) { f -> p.progress = f * 0.6f; posting === p } }
    } catch (e: IOException) {
        // A file problem, not a connection problem: say so.
        throw ApiException(-1, "bad_audio", e.message?.let { "Couldn't read that song: $it" } ?: "Couldn't read that song")
    } catch (e: IllegalStateException) {
        throw ApiException(-1, "bad_audio", "Couldn't read that song. Try a WAV or MP3")
    }

    /** Shrinks the song, sends it and publishes it, and brings it where it was meant to go. The file itself is only read. */
    fun post(song: NewSong) = goUp(song.title) { p ->
        // No use sending a verse to a battle that closed in the meantime.
        (song.goal as? Goal.Answer)?.let { if (api.battle(it.battle).status != "open") throw ApiException(409, "battle_closed", "This battle isn't open any more") }
        val made = shrink(song.file, p, preview = true)
        p.step = "Sending"
        val battle = song.goal is Goal.CallOut || song.goal is Goal.Answer
        val id = api.post(
            "/v1/tracks", "title" to song.title, "durationMs" to made.durationMs, "description" to song.about.ifBlank { null }, "lyrics" to song.lyrics.ifBlank { null },
            "genre" to song.genre.ifBlank { null }, "explicit" to song.explicit, "peaks" to made.peaks, "beatId" to song.beatId, "beatCredit" to song.beatCredit.ifBlank { null },
            "feats" to song.feats.ifEmpty { null }, "contestId" to (song.goal as? Goal.Enter)?.contest, "battle" to (if (battle) true else null),
            "bytes" to made.song.length() + made.preview.length() + (song.cover?.size ?: 0),
        ).getString("id")
        try {
            api.upload("/v1/tracks/$id/audio", made.song, "audio/ogg") { p.progress = 0.6f + it * 0.32f }
            api.upload("/v1/tracks/$id/preview", made.preview, "audio/ogg") { p.progress = 0.92f + it * 0.04f }
            song.cover?.let { api.picture("/v1/tracks/$id/cover", it) }
            p.progress = 0.98f
            val done = api.post("/v1/tracks/$id/publish")
            val next = when (val goal = song.goal) {
                is Goal.CallOut -> Route.BattlePage(api.post("/v1/battles", "trackId" to id, "to" to goal.handle).getJSONObject("battle").getString("id"))
                is Goal.Answer -> { api.post("/v1/battles/${goal.battle}/answer", "trackId" to id); Route.BattlePage(goal.battle) }
                is Goal.Enter -> { message = if (done.optBoolean("enteredContest")) "You're in ${goal.title}" else "Posted, but ${goal.title} is closed"; Route.ContestPage(goal.contest) }
                null -> { message = "Posted, and up for judging"; Route.TrackPage(id) }
            }
            posted += id
            if (song.goal != null) SongNote.reached(song.file)
            made.song.delete()
            made.preview.delete()
            refreshMe()
            arriveAt(next)
        } catch (e: IOException) {
            // A verse without its battle would sit there with nowhere to go.
            if (battle) quietly { api.delete("/v1/tracks/$id") }
            throw e
        }
    }

    fun postPhoto(about: String, jpeg: ByteArray) = goUp("Photo") { p ->
        p.step = "Sending"
        val id = api.post("/v1/tracks", "kind" to "photo", "description" to about.ifBlank { null }, "bytes" to jpeg.size).getString("id")
        p.progress = 0.3f
        api.picture("/v1/tracks/$id/cover", jpeg)
        p.progress = 0.9f
        api.post("/v1/tracks/$id/publish")
        message = "Posted"
        arriveAt(Route.TrackPage(id))
    }

    fun postBeat(beat: NewBeat) = goUp(beat.title) { p ->
        val made = shrink(beat.file, p, preview = false)
        p.step = "Sending"
        val id = api.post(
            "/v1/beats", "title" to beat.title, "durationMs" to made.durationMs, "about" to beat.about.ifBlank { null }, "genre" to beat.genre.ifBlank { null }, "bpm" to beat.bpm,
            "key" to beat.key.ifBlank { null }, "peaks" to made.peaks, "rightsOk" to true, "bytes" to made.song.length() + (beat.cover?.size ?: 0),
        ).getString("id")
        api.upload("/v1/beats/$id/audio", made.song, "audio/ogg") { p.progress = 0.6f + it * 0.36f }
        beat.cover?.let { api.picture("/v1/beats/$id/cover", it) }
        api.post("/v1/beats/$id/publish")
        made.song.delete()
        message = "Your beat is up. You'll hear when someone gets on it"
        arriveAt(Route.BeatPage(id))
    }

    /** After an upload: to what came of it, unless the person has gone on to something else. */
    private fun arriveAt(route: Route) {
        when (stack.lastOrNull()) {
            is Route.Post, is Route.PostPhoto, is Route.PostBeat, is Route.GetVerse -> stack = stack.filterNot { it is Route.Post || it is Route.PostPhoto || it is Route.PostBeat || it is Route.GetVerse || it is Route.Beats } + route
            null -> if (tab != Tab.Studio) open(route)
            else -> {}
        }
    }

    /** Fetches a beat and opens a new song in the studio on it. */
    fun recordOn(beat: Beat, goal: Goal? = null, ext: String = "opus") = goUp(beat.title) { p ->
        p.step = "Getting the beat"
        // The studio reads the tempo out of the name.
        val safe = beat.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Beat" }
        val file = File(appContext.cacheDir, "social-beats/$safe${beat.bpm?.let { " ${Math.round(it)}bpm" } ?: ""}.$ext")
        api.download(beat.audio ?: throw ApiException(404, "no_beat", "That beat isn't there any more"), file) { p.progress = it }
        if (beat.id.isNotEmpty()) scope.launch { quietly { api.post("/v1/beats/${beat.id}/take") } }
        player.release()
        studio?.record(beat.title, beat.takeIf { it.id.isNotEmpty() }, file, goal)
    }

    /** A new song in the studio without a beat. */
    fun recordBare(goal: Goal?) {
        player.release()
        studio?.record("Acapella", null, null, goal)
    }

    companion object {
        const val FILE = "social"
        internal const val KEY_TOKEN = "token"
        private const val KEY_RECOVERY = "recovery"

        /** The app's one session, made when it is first asked for. */
        var current: SocialSession? = null
            private set
        fun shared(context: Context): SocialSession = current ?: SocialSession(context.applicationContext, MainScope()).also { current = it }

        /** Puts [session] in its place, so a test can run the app against a server of its own. */
        internal fun use(session: SocialSession) { current = session }
    }
}

/** The deployed social backend. Built into the app; there is no setting for it. */
object BuildDefaults {
    const val SERVER = "https://deivox-social.risingsunresell.workers.dev"
}
