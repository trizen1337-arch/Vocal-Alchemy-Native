package org.paw.app.social

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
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
    data object MyStats : Route
    data class EditTrack(val id: String) : Route
    /** What Barvis said about a song. */
    data class Listened(val id: String) : Route
    data object Styles : Route
    data class StylePage(val key: String, val name: String) : Route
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
    data class CypherPage(val id: String) : Route
    data class NewCypher(val beat: String? = null, val with: String = "") : Route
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
    /** Judges, the team and Barvis: every way to be heard, for one song. */
    data class GetFeedback(val id: String) : Route
    data class WriteReview(val id: String) : Route
    data object ShopPage : Route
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
    /** 0 what one could join, 1 one's own. Cyphers are among them. */
    data class Collabs(val tab: Int = 1) : Route
    data class NewCollab(val handle: String = "", val beat: String? = null, val sourceId: String? = null, val sourceTitle: String = "") : Route
    data class CollabPage(val id: String) : Route
    data object Account : Route
    data object Settings : Route
    data object Security : Route
    data object TwoStep : Route
    data object NewPassword : Route
    data object Blocked : Route
    data object MembershipPage : Route
    data object ReviewQueue : Route
    data object Team : Route
    data object Reports : Route
    data object TeamLog : Route
    data object Helpers : Route
    data class HelperPage(val handle: String) : Route
    data object Money : Route
    data object Radio : Route
    data object RadioPicks : Route
    data object NewContest : Route
    data object NewNews : Route
    data object Problem : Route
    data object Credits : Route
    data object Problems : Route
    data object NewRelease : Route
}

/** What a new song is for, beyond being heard. */
sealed interface Goal {
    /** A verse that calls [handle] out, or anyone when it is null. */
    data class CallOut(val handle: String?, val matchup: String? = null, val round: Int = 0) : Goal
    data class Answer(val battle: String, val against: String) : Goal
    data class Enter(val contest: String, val title: String) : Goal
    /** One verse for a cypher, and the song its host makes of everybody's. */
    data class Verse(val cypher: org.paw.app.model.CypherPlan) : Goal
    data class Cypher(val cypher: org.paw.app.model.CypherPlan) : Goal
    /** A song made together, for whoever started it to publish. */
    data class Shared(val id: String, val title: String) : Goal
}

/** A finished mix the studio left on the phone, offered for posting. */
data class Mixdown(
    val song: String, val file: File, val modified: Long,
    val lyrics: String = "",
    /** The library beat it was made on, and what it was made for. */
    val beat: BeatTag? = null, val goal: Goal? = null,
)

/** A song in the studio on this phone, by the name of its folder. */
data class OwnSong(val name: String, val modified: Long)

/** What the studio does for this side. The activity hands one in; the screens never touch the studio themselves. */
interface StudioDoor {
    /** Opens a new song, on [beat] when there is one, that remembers what it is for. */
    fun record(name: String, beat: Beat?, sound: File?, goal: Goal?)
    /** Opens everybody's verse on the beat as one song. [verses] are who, and the file. */
    fun assemble(name: String, beat: BeatTag?, sound: File, verses: List<Pair<String, File>>, goal: Goal.Cypher) {}
    /** Opens a song made together. It can begin with a song [from] the studio, or on [sound]. */
    fun together(id: String, title: String, from: OwnSong?, sound: File?) {}
    /** One's own songs, newest first; those made together already aren't among them. */
    fun songs(): List<OwnSong> = emptyList()
    /** Opens a new song on its lyrics. */
    fun write()
    /** Opens "Make a beat". */
    fun makeBeat() {}
    /** Every exported mix, newest first. Reads the disk. */
    fun mixes(): List<Mixdown>
    fun settings()
    /** Opens a song of theirs that is called [name], or the newest when it is empty; false when there is none. */
    fun openSong(name: String): Boolean = false
    /** Does these inside the song that is opening, once it stands there. */
    fun later(steps: List<org.paw.app.barvis.Step>) {}
    /** The next thing worth doing, from the songs there are. */
    fun whatNext(): org.paw.app.barvis.Next? = null
    /** Null where nothing can be spoken. */
    val ears: org.paw.app.barvis.Ears? get() = null
}

data class NewSong(
    val file: File, val title: String, val about: String = "", val lyrics: String = "", val kind: SongKind = SongKind(), val explicit: Boolean = false,
    val feats: List<String> = emptyList(), val guests: List<String> = emptyList(), val beat: BeatTag? = null, val beatCredit: String = "", val cover: ByteArray? = null, val goal: Goal? = null,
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
    internal val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = prefs ?: appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Where Deivox lives. Built in, never shown: people only ever see "Deivox". */
    val serverUrl: String = server
    var token: String? by mutableStateOf(this.prefs.getString(KEY_TOKEN, null))
        private set
    var me: Profile? by mutableStateOf(null)

    var rulesNeeded by mutableStateOf(false)
    val api = SocialApi({ serverUrl }, { token }).apply {
        onRulesRequired = { from -> scope.launch { if (from != null && from == token) rulesNeeded = true } }
    }
    val player = SocialPlayer(appContext, scope)
    val pictures = Pictures(appContext, { api.url(it) }, { api.authHeaders() })

    val signedIn: Boolean get() = token != null
    fun isMe(p: Person?) = p != null && p.handle.equals(me?.handle, ignoreCase = true)

    var studio: StudioDoor? = null

    init {
        player.onNext = { skip(1) }
        player.onPrevious = { if (player.positionMs > 4_000) player.seekTo(0) else skip(-1) }
        player.onChange = { PlaybackService.follow(appContext, player) }
        player.onFail = { message = it }
        player.watched = { visible }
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

    var pendingReferral by mutableStateOf<String?>(null)
        private set

    /** Opens what a notification, a news item or a deivox:// link points at: "track:t_1", "beatday". */
    fun follow(target: String) {
        val kind = target.substringBefore(':')
        val id = target.substringAfter(':', "")
        when (kind) {
            "referral" -> if (!signedIn && Regex("R-[0-9A-F]{14}").matches(id.uppercase())) {
                pendingReferral = id.uppercase()
                open(Route.Account)
            }
            "track" -> open(Route.TrackPage(id))
            "battle" -> open(Route.BattlePage(id))
            "cypher" -> open(Route.CypherPage(id))
            "shared" -> open(Route.CollabPage(id))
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
            "getfeedback" -> open(Route.GetFeedback(id))
            "teamreviews" -> open(Route.ReviewQueue)
            "shop" -> open(Route.ShopPage)
            // Back from the page to pay on. Whether it was paid is asked, not believed.
            "paid" -> {
                if (payment == null && id.isNotEmpty()) { payment = Payment(id, ""); scope.launch { quietly { till.settle(this@SocialSession) } } }
                if (stack.lastOrNull() != Route.ShopPage && stack.lastOrNull() !is Route.GetFeedback) open(Route.ShopPage)
            }
            // Back without having paid.
            "unpaid" -> if (payment?.done == null) payment = null
            "listened" -> open(Route.Listened(id))
            "devices" -> open(Route.Security)
            "me" -> select(Tab.Me)
            "stats" -> open(Route.MyStats)
            "problems" -> open(Route.Problems)
            "membership" -> open(Route.MembershipPage)
            "radio" -> open(Route.Radio)
            "reports" -> open(Route.Reports)
            "team" -> open(Route.Team)
            "career" -> open(Route.CareerPage)
            "rules" -> openLink(appContext, api.url("/rules"))
        }
    }

    // Asking the server ---------------------------------------------------------

    internal fun trouble(e: IOException): String {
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

    /** A song as it was left here, and since when the server's own numbers are the newer ones: from just after it heard of the change. */
    private class Touch(val t: Track, val until: Long)
    private val touched = mutableStateMapOf<String, Touch>()
    private val follows = mutableStateMapOf<String, Boolean>()
    /** Plays as the server last counted them, for the songs heard here. */
    private val plays = mutableStateMapOf<String, Int>()

    /** The song as it stands now: likes and reactions just given included, and whichever numbers are the latest. */
    fun now(t: Track): Track {
        val n = plays[t.id]?.takeIf { it > t.plays }
        val x = touched[t.id]?.takeIf { t.seen < it.until }?.t ?: return if (n != null) t.copy(plays = n) else t
        return t.copy(youLiked = x.youLiked, likes = x.likes, reactions = x.reactions, yourReactions = x.yourReactions, comments = x.comments, link = x.link, plays = maxOf(t.plays, x.plays, n ?: 0))
    }

    /** A fresh copy from the server beats what was tapped before, and every older list. */
    fun fresh(t: Track): Track { touched[t.id] = Touch(t, t.seen); return t }

    /** The server has counted a listen, or had it already. */
    internal fun played(id: String, counted: Boolean, all: Int?) {
        val n = all ?: if (counted) (plays[id] ?: nowPlaying?.takeIf { it.id == id }?.plays ?: return) + 1 else return
        plays[id] = n
    }

    /** Shows [next] at once and keeps it until the server has heard of it; [was] comes back if it won't. A list asked for in between may not know yet, so its word counts a moment later. */
    private fun change(was: Track, next: Track, tell: suspend () -> Unit) {
        touched[was.id] = Touch(next, Long.MAX_VALUE)
        call {
            undoing({ touched[was.id] = Touch(was, System.nanoTime()) }, tell)
            if (touched[was.id]?.t === next) touched[was.id] = Touch(next, System.nanoTime() + SETTLED_NS)
        }
    }

    fun like(t: Track) {
        val was = now(t)
        val on = !was.youLiked
        change(was, was.copy(youLiked = on, likes = (was.likes + if (on) 1 else -1).coerceAtLeast(0))) { api.set("/v1/tracks/${t.id}/like", on) }
    }

    fun react(t: Track, kind: String) {
        val was = now(t)
        val on = kind !in was.yourReactions
        val n = ((was.reactions[kind] ?: 0) + if (on) 1 else -1).coerceAtLeast(0)
        change(was, was.copy(reactions = if (n > 0) was.reactions + (kind to n) else was.reactions - kind, yourReactions = if (on) was.yourReactions + kind else was.yourReactions - kind)) {
            api.set("/v1/tracks/${t.id}/react/$kind", on)
        }
    }

    private suspend fun undoing(undo: () -> Unit, block: suspend () -> Unit) {
        try { block() } catch (e: IOException) { undo(); throw e }
    }

    /** Said once the server has it. */
    fun commented(t: Track, by: Int) { touched[t.id] = Touch(now(t).let { it.copy(comments = (it.comments + by).coerceAtLeast(0)) }, System.nanoTime() + SETTLED_NS) }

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
        battleStation = false
        onAir = false
        queue = from.filter { it.audio != null }
        start(t)
    }

    /** Plays [t] from so many [seconds] on. */
    fun playAt(t: Track, seconds: Double) {
        if (player.current != t.id) play(t) else if (!player.playing) player.resume()
        if (player.current == t.id) player.seekTo((seconds * 1000).toLong())
    }

    /** Whether what's playing is Deivox Radio, which goes on by itself. */
    var onAir: Boolean by mutableStateOf(false)
        private set

    /** Tunes in, or pauses. Starts with what is on now, or with [from] of the [line]. */
    fun tuneIn(line: List<Track>, from: Track? = null) {
        val songs = line.filter { it.audio != null }
        val first = from ?: songs.firstOrNull() ?: return
        if (onAir && (from == null || player.current == first.id)) return player.toggle()
        battleStation = false
        onAir = true
        queue = songs
        if (player.current == first.id) { if (!player.playing) player.toggle() } else start(first)
    }

    /** The line is played: what is on by now comes after it. */
    private fun stayTuned() = call {
        val more = api.radio().line.filter { it.audio != null && it.id != player.current }
        if (!onAir) return@call
        if (more.isEmpty()) return@call player.pause()
        queue = more
        start(more.first())
    }

    private fun start(t: Track) {
        val path = t.audio ?: return
        nowPlaying = t
        player.play(t.id, api.url(path), api.authHeaders(), NowPlaying(t.title, t.names(), t.cover, t.durationMs)) {
            val heard = player.lastHeardMs
            if (t.canFinish && (t.slot == null || t.slot == "organic") && t.durationMs > 0 && heard * 10 >= t.durationMs * 9 && signedIn) {
                scope.launch { quietly { api.post("/v1/tracks/${t.id}/finish", "heardMs" to heard) } }
            }
            skip(1, ended = true)
        }
        listenTo(t)
    }

    private fun listenTo(t: Track) {
        // Counted once it was really heard, not for a tap past it, a pause or a slow line.
        val enough = if (t.durationMs in 1 until 2 * Listens.HEARD_MS) t.durationMs / 2 else Listens.HEARD_MS
        listening?.cancel()
        listening = scope.launch {
            while (player.current == t.id && player.heardMs < enough) delay(250)
            if (player.current == t.id && signedIn) listens.add(t)
        }
    }
    val listens = Listens(this.prefs, this)
    private var listening: Job? = null

    fun skip(by: Int, ended: Boolean = false) {
        val at = queue.indexOfFirst { it.id == player.current }
        val next = queue.getOrNull(at + by)
        if (at >= 0 && next != null) start(next) else if (battleStation && by > 0) nextBattleBlock() else if (onAir && by > 0) stayTuned() else if (ended) { player.pause(); nowPlaying?.let(::listenTo) } // played again, it counts again
    }
    val hasNext: Boolean get() = battleStation || onAir || queue.indexOfFirst { it.id == nowPlaying?.id }.let { it >= 0 && it < queue.size - 1 }

    /** A beat, listened to where it is shown. */
    fun play(b: Beat) {
        val path = b.audio ?: return
        battleStation = false
        onAir = false
        nowPlaying = null
        player.play("beat:${b.id}", api.url(path), api.authHeaders(), NowPlaying(b.title, b.by.label, b.cover, b.durationMs))
    }

    /** Anything else with a sound: something sent in a chat. */
    fun play(a: Attachment) {
        val path = a.audio ?: return
        // A song is a song wherever it is played from.
        if (a.kind == "track") return play(Track(a.id, a.title, a.by ?: Person(""), a.durationMs, audio = path, cover = a.cover))
        val key = if (a.kind == "beat") "beat:${a.id}" else a.id
        battleStation = false
        onAir = false
        nowPlaying = null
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

    var battleStation by mutableStateOf(false)
        private set

    private fun nextBattleBlock() = call {
        val last = player.current
        val next = quietly { api.get("/v1/battle-radio").list("battles", Battle::from) }.orEmpty()
            .filter { it.by?.audio != null && it.to?.audio != null && it.by.id != last && it.to.id != last }
        if (!battleStation || last != player.current) return@call
        if (next.isEmpty()) {
            battleStation = false
            player.pause()
        } else playBattleRadio(next)
    }

    fun playBattleRadio(line: List<Battle>) {
        val pairs = line.filter { it.by?.audio != null && it.to?.audio != null }
        val first = pairs.firstOrNull()?.by ?: return
        battleStation = true
        onAir = false
        queue = pairs.flatMap { listOfNotNull(it.by, it.to) }.distinctBy { it.id }
        start(first)
        followBattles(pairs)
    }

    /** Plays one verse; the other follows. What was heard is told to the server, which counts votes only from ears. */
    fun playVerse(b: Battle, side: String) {
        val t = (if (side == "by") b.by else b.to) ?: return
        if (player.current == t.id) return player.toggle()
        battleStation = false
        onAir = false
        queue = listOfNotNull(b.by, b.to)
        start(t)
        followBattles(listOf(b))
    }

    private fun followBattles(line: List<Battle>) {
        hearing?.cancel()
        hearing = scope.launch {
            var said = ""
            var since = 0
            while (isActive) {
                val b = line.firstOrNull { player.current == it.by?.id || player.current == it.to?.id } ?: return@launch
                if (!b.live || b.yourSide != null || now(b).yourVote != null || !signedIn) {
                    delay(1000)
                    continue
                }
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
        battleStation = false
        onAir = false
        hearing?.cancel()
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
        pendingReferral = null
        // A logged-out recipient sees sign-in over the song route.
        val sharedSong = stack.lastOrNull() as? Route.TrackPage
        kept.clear()
        token = r.getString("token")
        prefs.edit().putString(KEY_TOKEN, token).apply()
        keepRecovery(r.str("recoveryCode"))
        me = Profile.from(r.getJSONObject("user"))
        select(Tab.Feed)
        sharedSong?.let(::open)
        PulseJob.schedule(appContext)
    }

    private fun forgetAccount() {
        rulesNeeded = false
        uploads.clear()
        token = null
        me = null
        unreadChats = 0
        unreadActivity = 0
        kept.clear()
        touched.clear()
        plays.clear()
        listening?.cancel()
        prefs.edit().remove(Listens.KEY).apply()
        follows.clear()
        bouts.clear()
        player.songs.clear()
        keepRecovery(null)
        prefs.edit().remove(KEY_TOKEN).apply()
        PulseJob.cancel(appContext)
    }

    private val device: String get() = "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"

    suspend fun signup(handle: String, name: String, invite: String, dateOfBirth: String, password: String, referral: String = "") =
        arrive(api.signup(handle, name, invite, dateOfBirth, PasswordKey.of(handle, password), device, referral))
    suspend fun finishGoogle(flow: JSONObject, code: String, signup: JSONObject?, link: Boolean): JSONObject {
        val result = api.post("/v1/google/finish", "state" to flow.getString("state"),
            "poll" to flow.getString("poll"), "code" to code, "signup" to signup, "device" to device)
        if (!result.optBoolean("pending") && !result.optBoolean("signupRequired")) {
            if (link && !result.optBoolean("linked") || !link && !result.has("token"))
                throw ApiException(502, "incomplete", "Could not confirm Google sign-in. Try again.")
            if (!link) arrive(result)
        }
        return result
    }
    suspend fun login(handle: String, password: String, code: String?) {
        val result = if ('@' in handle && !handle.startsWith("@")) {
            val email = handle.trim().lowercase(java.util.Locale.ROOT)
            api.loginByEmail(email, PasswordKey.forEmail(email, password), code, device)
        } else {
            api.login(handle, PasswordKey.of(handle, password), code, device)
        }
        arrive(result)
    }
    suspend fun enableEmailSignIn(email: String, password: String) {
        val handle = me?.handle ?: throw IOException("Sign in again")
        val key = PasswordKey.of(handle, password)
        api.post("/v1/me/confirm", "key" to key)
        api.put("/v1/me/email", "email" to email, "key" to key, "emailKey" to PasswordKey.forEmail(email, password))
    }
    suspend fun claim(handle: String, password: String, code: String) = arrive(api.claim(handle, PasswordKey.of(handle, password), code, device))
    suspend fun newPassword(password: String) {
        val h = me?.handle ?: return
        // The first one an account gets comes with a recovery code to write down.
        val identity = try { api.get("/v1/me/identity") }
        catch (e: ApiException) { if (e.status == 404) null else throw e }
        val email = identity?.takeIf { it.optBoolean("emailSignIn") }?.str("verifiedEmail")
        api.post("/v1/me/password", "key" to PasswordKey.of(h, password), "email" to email,
            "emailKey" to email?.let { PasswordKey.forEmail(it, password) }).str("recoveryCode")?.let(::keepRecovery)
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

    // Paying --------------------------------------------------------------------

    val till: Till = OurTill()
    /** What was just paid for, or is about to be. */
    var payment: Payment? by mutableStateOf(null)

    // The badges ----------------------------------------------------------------

    var unreadChats: Int by mutableIntStateOf(0)
    var unreadActivity: Int by mutableIntStateOf(0)

    suspend fun pulse() {
        val p = quietly { api.get("/v1/pulse?barvis=1&cypher=1&shared=1&feedback=1") } ?: return
        unreadChats = p.optInt("chats")
        unreadActivity = p.optInt("activity")
        me = me?.copy(credits = p.optInt("credits", me?.credits ?: 0))
        // There is a line: whatever was heard without one goes out now.
        listens.send()
    }

    // Small choices that stay on this phone -------------------------------------

    fun flag(name: String): Boolean = prefs.getBoolean("flag_$name", false)
    fun flag(name: String, on: Boolean) { prefs.edit().putBoolean("flag_$name", on).apply() }

    private val hitsOf = mutableMapOf<String, List<Hit>>()
    private val measuring = mutableMapOf<String, Deferred<String>>()
    /** When a song hits, for its cover to move with. Asked for once. A song from before anybody measured that is measured by whoever may. */
    suspend fun hits(id: String): List<Hit> {
        hitsOf[id]?.let { return it }
        val said = quietly { api.get("/v1/tracks/$id/hits") } ?: return emptyList()
        var text = said.optString("hits")
        if (text.isEmpty() && said.optBoolean("measure")) text = measuring.getOrPut(id) { scope.async { quietly { measureHits(id) }.orEmpty() } }.await()
        if (hitsOf.size > 60) hitsOf.clear()
        return Hits.read(text).also { hitsOf[id] = it }
    }
    private suspend fun measureHits(id: String): String {
        val dir = File(appContext.cacheDir, "hits").apply { mkdirs() }
        val song = File(dir, "$id.opus")
        val pcm = File(dir, "$id.pcm")
        try {
            api.download("/v1/media/$id/audio", song)
            val text = withContext(Dispatchers.IO) {
                pcm.outputStream().buffered(1 shl 16).use { OpusExport.decode(song, it) }
                Hits.of(pcm)
            }
            if (text.isNotEmpty()) api.put("/v1/tracks/$id/hits", "hits" to text)
            return text
        } catch (e: IllegalStateException) {
            // The phone's own decoder gave up on it. Its cover stays still. A stop comes through here as well.
            if (e is kotlinx.coroutines.CancellationException) throw e
            return ""
        } finally {
            song.delete()
            pcm.delete()
        }
    }

    /** What went wrong, on its way to whoever can fix it. */
    val problems = Problems(appContext, api)

    /** A newer Deivox than this one, as far as the server has said. */
    var newer: Release? by mutableStateOf(newerThanThis(this.prefs.getString(KEY_NEWEST, null)))

    private fun newerThanThis(known: String?): Release? = known?.let { runCatching { Release.from(JSONObject(it)) }.getOrNull() }
        ?.takeIf { it.code > appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode }

    /** Asks for the newest version, twice a day at most unless [now]. */
    suspend fun lookForNewer(now: Boolean = false) {
        // The copy from Google Play is brought up to date by Google Play, and by nothing else.
        if (org.paw.app.BuildConfig.PLAY) return
        val at = System.currentTimeMillis()
        if (!now && at - prefs.getLong(KEY_NEWEST_AT, 0L) in 0 until 12 * 3600_000L) return
        val said = quietly { api.get("/v1/app") } ?: return
        val newest = said.optJSONObject("newest")?.toString()
        prefs.edit().putLong(KEY_NEWEST_AT, at).putString(KEY_NEWEST, newest).apply()
        newer = newerThanThis(newest)
    }

    // Going up ------------------------------------------------------------------

    val uploads = Uploads(appContext, this)
    /** A beat on its way to the studio. */
    var fetching: Posting? by mutableStateOf(null)
        private set
    /** What is moving right now. */
    val posting: Posting? get() = uploads.current ?: fetching
    /** What just went up, for the screens that want to celebrate it. */
    val posted = mutableStateListOf<String>()
    /** Whether anyone is looking at the app. */
    private val seen = kotlinx.coroutines.flow.MutableStateFlow(true)
    var visible: Boolean
        get() = seen.value
        set(v) { seen.value = v }
    /** Waits until somebody is. Asking the server again and again is only for a screen that is looked at: a chat left open asked every three seconds, all through a song that played on. */
    suspend fun whenSeen() { seen.first { it } }

    /** The app is in front again: what a lost connection held up goes on. */
    fun cameBack() {
        visible = true
        uploads.resume()
        listens.send()
        scope.launch { problems.sendAll() }
        // What was paid in another app's window, or while this one was gone.
        scope.launch { quietly { till.settle(this@SocialSession) } }
    }

    /** Makes the song small enough to send, sends it and publishes it, and brings it where it was meant to go. The file itself is only read. */
    fun post(song: NewSong): Posting = uploads.post(song)
    fun postBeat(beat: NewBeat): Posting = uploads.post(beat)
    fun postPhoto(about: String, jpeg: ByteArray): Posting = uploads.postPhoto(about, jpeg)

    /** The X on something that is on its way. */
    fun cancel(p: Posting) {
        if (p === fetching) { p.job?.cancel(); fetching = null } else uploads.drop(p)
    }

    private val drafts = HashMap<Route, PostDraft>()
    /** What is being written on the form at [route]. It stays as long as that screen is open, whatever is opened over it. */
    @Suppress("UNCHECKED_CAST")
    fun <T : PostDraft> draft(route: Route, make: () -> T): T = drafts.getOrPut(route, make) as T
    internal fun tidyDrafts() { drafts.keys.retainAll(stack.toSet()) }

    /** The server won't have [p] as it is. With its form still open, that is where to change it. */
    internal fun refused(p: Posting) {
        if (drafts.values.none { it.posting === p }) return
        message = p.failed
        uploads.forget(p)
    }

    /** Puts something that was turned down back on its form, as it was written. */
    fun reopen(p: Posting) {
        val x = p.parcel ?: return
        val (route, draft) = draftOf(x)
        tidyDrafts()
        drafts[route] = draft
        uploads.forget(p)
        open(route)
    }

    /** After an upload: to what came of it, unless the person has gone on to something else. */
    internal fun arriveAt(route: Route) {
        when (stack.lastOrNull()) {
            is Route.Post, is Route.PostPhoto, is Route.PostBeat, is Route.GetVerse, is Route.NewCypher -> stack = stack.filterNot { it is Route.NewCypher || it is Route.Post || it is Route.PostPhoto || it is Route.PostBeat || it is Route.GetVerse || it is Route.Beats } + route
            null -> if (tab != Tab.Studio) open(route)
            else -> {}
        }
    }

    /** Fetches a beat and opens a new song in the studio on it. */
    fun recordOn(beat: Beat, goal: Goal? = null, ext: String = "opus") {
        fetching?.let { message = "Still getting ${it.title}"; return }
        withBeat(beat, ext) { file -> studio?.record(beat.title, beat.takeIf { it.id.isNotEmpty() }, file, goal) }
    }

    private fun withBeat(beat: Beat, ext: String = "opus", then: (File) -> Unit) {
        val p = Posting(beat.title).apply { step = "Getting the beat" }
        fetching = p
        p.job = call {
            try {
                // The studio reads the tempo out of the name.
                val safe = beat.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Beat" }
                val file = File(appContext.cacheDir, "social-beats/$safe${beat.bpm?.let { " ${Math.round(it)}bpm" } ?: ""}.$ext")
                api.download(beat.audio ?: throw ApiException(404, "no_beat", "That beat isn't there any more"), file) { p.progress = it }
                if (beat.id.isNotEmpty()) scope.launch { quietly { api.post("/v1/beats/${beat.id}/take") } }
                player.release()
                then(file)
            } finally { if (fetching === p) fetching = null }
        }
    }

    /** Opens a song made together in the studio, on [beat] or [sound], or with a song [from] the studio, when it is only beginning. */
    fun together(id: String, title: String, from: OwnSong? = null, beat: Beat? = null, sound: File? = null) {
        fetching?.let { message = "Still getting ${it.title}"; return }
        if (beat != null) return withBeat(beat) { studio?.together(id, title, null, it) }
        player.release()
        studio?.together(id, title, from, sound)
    }

    /** Opens a song for a verse: the cypher's beat, with two bars to come in on. */
    fun recordVerse(c: Cypher) = recordOn(
        Beat(c.beatId ?: "", c.title, c.beatBy ?: Person(""), "", "", null, "", 0, null, "", 0, 0, 0, 0, c.beatAudio, youSaved = false, yours = false), Goal.Verse(c.plan),
    )

    /** Fetches the beat and every verse, and opens them as one song, in the order they have. */
    fun assemble(c: Cypher) {
        fetching?.let { message = "Still getting ${it.title}"; return }
        val p = Posting(c.title).apply { step = "Getting the verses" }
        fetching = p
        p.job = call {
            try {
                val dir = File(appContext.cacheDir, "cypher").apply { deleteRecursively(); mkdirs() }
                val all = c.people.filter { it.verse != null }
                val files = (listOf(c.beatAudio) + all.map { it.verse!! }).mapIndexed { i, path ->
                    File(dir, if (i == 0) "beat.opus" else "verse-$i.opus").also { f -> api.download(path, f) { p.progress = (i + it) / (all.size + 1) } }
                }
                player.release()
                studio?.assemble(c.title, c.beatTag, files[0], all.mapIndexed { i, x -> x.who.label to files[i + 1] }, Goal.Cypher(c.plan))
            } finally { if (fetching === p) fetching = null }
        }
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
        private const val KEY_NEWEST = "newest"
        private const val KEY_NEWEST_AT = "newest_at"
        private const val SETTLED_NS = 3_000_000_000L

        /** The app's one session, made when it is first asked for. */
        var current: SocialSession? = null
            private set
        fun shared(context: Context): SocialSession = current ?: SocialSession(context.applicationContext, MainScope()).also { current = it; it.uploads.restore(); it.listens.send(); it.scope.launch { it.problems.sendAll() } }

        /** Puts [session] in its place, so a test can run the app against a server of its own. */
        internal fun use(session: SocialSession) { current = session }
    }
}

/** The deployed social backend. Built into the app; there is no setting for it. */
object BuildDefaults {
    val SERVER = if (org.paw.app.BuildConfig.OFFLINE_PREVIEW) "" else "https://deivox-social.risingsunresell.workers.dev"
}
