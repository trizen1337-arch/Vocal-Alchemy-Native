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

/** Whether this device was last used by somebody who only listens, for before the server has answered. */
private const val LISTENER = "listener"
internal const val YOUNG = "young"
/** Somebody had an account on this device. Then signing in comes before joining. */
private const val BEEN = "been"

/** What can stand behind the bottom bar. Which of them it shows is [forArtists] or [forListeners], the first two before the +. Radio is for everybody. */
enum class Tab(val label: String, val glyph: Glyph) {
    Feed("Feed", Glyph.Home),
    Studio("Studio", Glyph.Mic),
    Radio("Radio", Glyph.Radio),
    Discover("Discover", Glyph.Search),
    Me("Me", Glyph.Person),
    /** Only in the bar of somebody under 18: the one filtered chat. */
    Chat("Chat", Glyph.Chat);

    companion object {
        val forArtists = listOf(Feed, Studio, Discover, Me)
        val forListeners = listOf(Radio, Feed, Discover, Me)
        fun home(listener: Boolean) = if (listener) Radio else Feed
    }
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
    data object Titles : Route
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
    data class NewCollab(val handle: String = "", val beat: String? = null, val sourceId: String? = null, val sourceTitle: String = "", val localSong: OwnSong? = null) : Route
    data class CollabPage(val id: String) : Route
    data object Account : Route
    data object Settings : Route
    data object Security : Route
    data object TwoStep : Route
    data object NewPassword : Route
    data object Blocked : Route
    data object YoungPost : Route
    data object YoungChat : Route
    data object YoungPeople : Route
    data object Shelf : Route
    data object QuietPages : Route
    data class QuietPageRoute(val id: String) : Route
    data class QuietSongRoute(val page: String) : Route
    data object QuietPeople : Route
    data object MembershipPage : Route
    data object ReviewQueue : Route
    data object Team : Route
    data object Reports : Route
    data object TeamLog : Route
    data object Helpers : Route
    data class HelperPage(val handle: String) : Route
    data object Money : Route
    data object Radio : Route
    /** A station by its key: "you", "mood:dark", "song:t_1". */
    data class StationPage(val key: String) : Route
    data object Playing : Route
    data class Explore(val facet: String = "sound") : Route
    data class WordPage(val facet: String, val term: String) : Route
    data object Liked : Route
    data object History : Route
    data object Listening : Route
    /** Beats that go with a song, or with a beat; with what one makes when [of] is null. */
    data class BeatsLike(val of: String? = null) : Route
    data object RadioPicks : Route
    data object NewContest : Route
    data object NewNews : Route
    data object Problem : Route
    data object Credits : Route
    data class Lessons(val first: String? = null) : Route
    data object Problems : Route
    data object NewRelease : Route
}

/** What a new song is for, beyond being heard. */
sealed interface Goal {
    /** A verse that calls [handle] out, or anyone when it is null. It is blind, heard by nobody until it is answered, unless it is [visible]. */
    data class CallOut(val handle: String?, val matchup: String? = null, val round: Int = 0, val visible: Boolean = false) : Goal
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
    /** Opens the first-recording guide over the studio, or says it cannot. */
    fun openGuide(id: String): Boolean = false
}

data class NewSong(
    val file: File, val title: String, val about: String = "", val lyrics: String = "", val kind: SongKind = SongKind(), val explicit: Boolean = false,
    val feats: List<String> = emptyList(), val guests: List<String> = emptyList(), val beat: BeatTag? = null, val beatCredit: String = "", val cover: ByteArray? = null, val goal: Goal? = null,
)

data class NewBeat(
    val file: File, val title: String, val about: String = "", val genre: String = "", val bpm: Double? = null, val key: String = "", val cover: ByteArray? = null,
    /** What the beat maker wrote down about it, as it goes to the server. */
    val note: String? = null,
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
class SocialSession(context: Context, val scope: CoroutineScope, prefs: SharedPreferences? = null, server: String = BuildDefaults.SERVER, private val storeAge: StoreAge = OurStoreAge()) {
    internal val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = prefs ?: appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Where Deivox lives. Built in, never shown: people only ever see "Deivox". */
    val serverUrl: String = server
    var token: String? by mutableStateOf(this.prefs.getString(KEY_TOKEN, null))
        private set
    private var mine: Profile? by mutableStateOf(null)
    var me: Profile?
        get() = mine
        set(p) {
            val before = mine
            mine = p
            if (p != null) { flag(LISTENER, p.hereFor == "listen"); flag(YOUNG, p.young != null) }
            if (p?.young != before?.young) {
                stopPlaying()
                player.songs.clear()
                kept.clear()
                hideSheet()
                stack = emptyList()
                if (p?.young != null) {
                    uploads.clear()
                    listening?.cancel()
                    unreadChats = 0
                    unreadActivity = 0
                    PulseJob.cancel(appContext)
                    if (tab != Tab.Studio) tab = Tab.Feed
                }
            }
        }
    val young get() = me?.young
    val plain get() = me?.plain == true || young != null
    /**
     * This phone last knew the account as somebody under 18's, and the server hasn't said anything yet since the app started: it stays
     * with their few pages. Nobody else waits for that: without a line, or a moment after the start, a grown-up's app is what it was.
     */
    val unsure: Boolean get() = signedIn && mine == null && flag(YOUNG)
    /** Here to listen and be around people: a simpler app, without the studio. As it was last time until the server has said. */
    val listener: Boolean get() = young == null && signedIn && (mine?.let { it.hereFor == "listen" } ?: flag(LISTENER))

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

    /** Artists start on Feed, listeners on Radio; signed-out creators keep the studio. */
    var tab: Tab by mutableStateOf(if (token != null) Tab.home(listener) else Tab.Studio)
    private var pickedTab = false
    var feedSection by mutableIntStateOf(0)
        private set
    fun selectFeedSection(index: Int) {
        if (index == 4 && !listener) select(Tab.Radio)
        else if (index in 0..3) {
            feedSection = index
            if (tab != Tab.Feed) select(Tab.Feed)
        }
    }
    var stack: List<Route> by mutableStateOf(emptyList())
        private set
    var message: String? by mutableStateOf(null)
    var offline: Boolean by mutableStateOf(false)
    /** A sheet over whatever is open; it gets the function that closes it. */
    var sheet: (@Composable (close: () -> Unit) -> Unit)? by mutableStateOf(null)
        private set
    fun show(content: @Composable (close: () -> Unit) -> Unit) { sheet = content }
    fun hideSheet() { sheet = null }

    /** The same default-off switch the picture lessons already use. */
    fun lessonsAvailable(): Boolean = young == null && org.paw.app.social.Lessons.shown(appContext)

    /** Opens a registered tutorial, or explains safely when it is switched off here. */
    fun openTutorial(id: String): Boolean {
        val t = org.paw.app.barvis.Tutorials.byId(id) ?: return false
        if (!t.available(lessonsAvailable())) {
            message = "“${t.title}” isn't switched on in this build."
            return false
        }
        return when (val d = t.destination) {
            is org.paw.app.barvis.TutorialDestination.Lesson -> { open(Route.Lessons(d.id)); true }
            is org.paw.app.barvis.TutorialDestination.Guide -> openGuide(d.id)
        }
    }

    /** Opens the guided first recording inside the studio. */
    fun openGuide(id: String): Boolean {
        val t = org.paw.app.barvis.Tutorials.byId(id) ?: return false
        val d = t.destination
        if (d !is org.paw.app.barvis.TutorialDestination.Guide) return false
        val opened = studio?.openGuide(id) ?: false
        if (!opened) message = "Open Studio to start the first-recording guide."
        return opened
    }

    fun open(route: Route) {
        if (route is Route.Post && young != null) {
            if (young?.canPost == true) open(Route.YoungPost) else message = "Posting songs is off for this account"
            return
        }
        if (!youngAllows(young, route) || (unsure && route !in setOf(Route.Account, Route.Problem, Route.Credits, Route.Shelf))) return
        if (route == Route.Radio) return select(Tab.Radio)
        hideSheet()
        if (stack.lastOrNull() != route) stack = stack + route
    }
    /** Opens [route] in place of the screen on top. */
    fun swap(route: Route) { if (!youngAllows(young, route) || (unsure && route !in setOf(Route.Account, Route.Problem, Route.Credits, Route.Shelf))) return; hideSheet(); stack = stack.dropLast(1) + route }
    fun back(): Boolean {
        if (sheet != null) { hideSheet(); return true }
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        return true
    }
    fun select(t: Tab) {
        pickedTab = true
        hideSheet()
        tab = if ((young != null || unsure) && t !in listOfNotNull(Tab.Feed, Tab.Studio, Tab.Me, Tab.Chat.takeIf { young?.canChat == true })) Tab.Feed else t
        stack = emptyList()
    }

    var pendingReferral by mutableStateOf<String?>(null)
        private set

    /** Opens what a notification, a news item or a deivox:// link points at: "track:t_1", "beatday". */
    fun follow(target: String) {
        if (young != null) return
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
            "radio", "listen" -> open(Route.Radio)
            "station" -> open(Route.StationPage(id))
            "reports" -> open(Route.Reports)
            "team" -> open(Route.Team)
            "career" -> open(Route.CareerPage)
            "titles" -> open(Route.Titles)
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

    /** Whatever was kept under [key] is fetched anew the next time. */
    internal fun forgetKept(key: String) { kept.remove(key) }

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
    val queue = PlayQueue().apply {
        mixing(this@SocialSession.prefs.getBoolean(KEY_SHUFFLE, false), null)
        repeat = Repeat.entries.firstOrNull { it.name == this@SocialSession.prefs.getString(KEY_REPEAT, null) } ?: Repeat.Off
    }
    /** When a list is over, whether songs like the last one follow. */
    var goOn: Boolean by mutableStateOf(this.prefs.getBoolean(KEY_GO_ON, true))
        private set
    /** A line that stops where it ends, whatever is chosen: the two verses of a battle. */
    private var closed = false
    /** The station that is on. Null for the one line that is the same for everybody. */
    var station: StationInfo? by mutableStateOf(null)
        private set
    /** Why a song is on, by its id, as the server says it. */
    var why: Map<String, Why> by mutableStateOf(emptyMap())
        private set
    /** What was on lately, and what was skipped after a moment. Both stay here and go along with the next question, so that a station doesn't repeat itself. */
    private var heard: List<String> = emptyList()
    private var jumped: List<String> = emptyList()
    private var asked = 0

    /** Plays [t], or pauses it if it is the one playing. The rest of [from] follows. */
    fun play(t: Track, from: List<Track> = listOf(t)) {
        if (young != null || unsure) return
        if (player.current == t.id) return player.toggle()
        battleStation = false
        offAir()
        closed = t.artist.handle.isBlank()
        queue.play(from, t.id)
        start(t)
    }
    private fun offAir() { onAir = false; station = null; why = emptyMap(); closed = false; asked++ }

    fun shuffle(on: Boolean) { queue.mixing(on, player.current, mixed = onAir || battleStation); prefs.edit().putBoolean(KEY_SHUFFLE, on).apply() }
    /** Off, the whole list, one song, and off again. */
    fun repeat() { queue.repeat = Repeat.entries[(queue.repeat.ordinal + 1) % Repeat.entries.size]; prefs.edit().putString(KEY_REPEAT, queue.repeat.name).apply() }
    fun goOn(on: Boolean) { goOn = on; prefs.edit().putBoolean(KEY_GO_ON, on).apply() }

    /** Puts [t] right after what is on, or at the end. With nothing on, it plays. */
    fun queueUp(t: Track, soon: Boolean) {
        if (t.audio == null || t.id == player.current) return
        if (nowPlaying == null) return play(t)
        queue.add(t, player.current, soon)
        message = if (soon) "${t.title} plays next" else "${t.title} is in the queue"
    }
    /** Goes to a song of the list. */
    fun jumpTo(t: Track) { if (player.current == t.id) player.toggle() else start(t) }

    /** Plays [t] from so many [seconds] on. */
    fun playAt(t: Track, seconds: Double) {
        if (player.current != t.id) play(t) else if (!player.playing) player.resume()
        if (player.current == t.id) player.seekTo((seconds * 1000).toLong())
    }

    /** Whether what's playing is Deivox Radio, which goes on by itself. */
    var onAir: Boolean by mutableStateOf(false)
        private set

    /** Tunes in, or pauses. Starts with what is on now, or with [from] of the [line]. */
    fun tuneIn(line: List<Track>, from: Track? = null, why: Map<String, Why> = emptyMap()) {
        if (young != null || unsure) return
        val songs = line.filter { it.audio != null }
        val first = from ?: songs.firstOrNull() ?: return
        if (onAir && station == null && (from == null || player.current == first.id)) return player.toggle()
        battleStation = false
        offAir()
        onAir = true
        this.why = why
        queue.line(songs)
        if (player.current == first.id) { if (!player.playing) player.toggle() } else start(first)
    }

    /** Tunes in to a station, or pauses it. [got] is what the server gave for it, if a page has that already. */
    fun tuneTo(key: String, got: Station? = null, from: Track? = null) {
        if (young != null || unsure) return
        if (onAir && station?.key == key && (from == null || player.current == from.id)) return player.toggle()
        val turn = ++asked
        call {
            val r = got ?: api.station(key)
            if (turn != asked) return@call
            val songs = r.line.filter { it.audio != null }
            val first = from ?: songs.firstOrNull() ?: return@call run { message = "Nothing to play on this one yet" }
            battleStation = false
            offAir()
            onAir = true
            station = r.station
            why = r.why
            heard = emptyList()
            jumped = emptyList()
            queue.line(songs)
            if (player.current == first.id) { if (!player.playing) player.toggle() } else start(first)
        }
    }

    private var coming: Job? = null
    /** More of what is on, put after what is there. Asked for ahead of time, so that no gap is heard. */
    private fun ahead(): Job? {
        if (!onAir) return null
        coming?.takeIf { it.isActive }?.let { return it }
        if (queue.at(player.current) < queue.songs.size - 3) return null
        val on = station
        return scope.launch {
            val r = quietly { if (on == null) api.radio() else api.station(on.key, (heard + queue.songs.map { it.id }).distinct().takeLast(60), jumped) } ?: return@launch
            if (!onAir || station?.key != on?.key) return@launch
            why = why + r.why
            queue.more(r.line, player.current)
        }.also { coming = it }
    }

    /** The line is played: what is on by now comes after it. */
    private fun stayTuned() {
        val from = player.current
        val more = ahead()
        scope.launch {
            more?.join()
            if (!onAir || player.current != from) return@launch
            val next = queue.after(from).firstOrNull() ?: queue.songs.firstOrNull { it.id != from } ?: return@launch player.pause()
            start(next)
        }
    }

    /** The list is over: goes on with songs like the last one, when that is wanted. */
    private fun onward() {
        val t = nowPlaying ?: return player.pause()
        val turn = ++asked
        scope.launch {
            val done = queue.songs.map { it.id }
            val r = quietly { api.station("song:${t.id}", done.takeLast(60)) }
            if (turn != asked || player.current != t.id) return@launch
            val more = r?.line.orEmpty().filter { it.audio != null && it.id !in done }
            if (r == null || more.isEmpty()) { player.pause(); return@launch }
            onAir = true
            station = r.station
            why = r.why
            heard = done.takeLast(60)
            jumped = emptyList()
            queue.more(more, t.id)
            start(more.first())
        }
    }

    private fun start(t: Track) {
        if (young != null) return
        val path = t.audio ?: return
        if (onAir) heard = (heard - t.id + t.id).takeLast(60)
        nowPlaying = t
        player.play(t.id, api.url(path), api.authHeaders(), NowPlaying(t.title, t.names(), t.cover, t.durationMs)) {
            val heard = player.lastHeardMs
            if (!plain && t.canFinish && (t.slot == null || t.slot == "organic") && t.durationMs > 0 && heard * 10 >= t.durationMs * 9 && signedIn) {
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
        if (ended && plain) { player.pause(); return }
        if (young != null) return
        val songs = queue.songs
        val at = queue.at(player.current)
        val next = songs.getOrNull(at + by)
        val round = queue.repeat == Repeat.All && !onAir && !battleStation
        // Gone within half a minute, a station takes it as "not like this, for now".
        if (onAir && !ended && by > 0) player.current?.takeIf { player.positionMs < 30_000 }?.let { jumped = (jumped - it + it).takeLast(5) }
        when {
            // Played again, it counts again.
            ended && at >= 0 && !battleStation && (queue.repeat == Repeat.One || (round && songs.size == 1)) -> { player.resume(); nowPlaying?.let(::listenTo) }
            at >= 0 && next != null -> { start(next); ahead() }
            battleStation && by > 0 -> nextBattleBlock()
            onAir && by > 0 -> stayTuned()
            at >= 0 && round && songs.size > 1 -> start(if (by > 0) songs.first() else songs.last())
            at >= 0 && by > 0 && goOn && !closed && !round && signedIn -> onward()
            ended -> { player.pause(); nowPlaying?.let(::listenTo) }
        }
    }
    val hasNext: Boolean get() = battleStation || onAir || queue.at(nowPlaying?.id).let { it >= 0 && (it < queue.songs.size - 1 || queue.repeat == Repeat.All || (goOn && !closed)) }

    /** A beat, listened to where it is shown. */
    fun play(b: Beat) {
        if (young != null || unsure) return
        val path = b.audio ?: return
        battleStation = false
        offAir()
        nowPlaying = null
        player.play("beat:${b.id}", api.url(path), api.authHeaders(), NowPlaying(b.title, b.by.label, b.cover, b.durationMs))
    }

    /** Anything else with a sound: something sent in a chat. */
    fun play(a: Attachment) {
        if (young != null || unsure) return
        val path = a.audio ?: return
        // A song is a song wherever it is played from.
        if (a.kind == "track") return play(Track(a.id, a.title, a.by ?: Person(""), a.durationMs, audio = path, cover = a.cover))
        val key = if (a.kind == "beat") "beat:${a.id}" else a.id
        battleStation = false
        offAir()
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
        if (young != null || unsure) return
        val pairs = line.filter { it.by?.audio != null && it.to?.audio != null }
        val first = pairs.firstOrNull()?.by ?: return
        battleStation = true
        offAir()
        queue.line(pairs.flatMap { listOfNotNull(it.by, it.to) })
        start(first)
        followBattles(pairs)
    }

    /** Plays one verse; the other follows. What was heard is told to the server, which counts votes only from ears. */
    fun playVerse(b: Battle, side: String) {
        if (young != null || unsure) return
        val t = (if (side == "by") b.by else b.to) ?: return
        if (player.current == t.id) return player.toggle()
        battleStation = false
        offAir()
        closed = true
        queue.line(listOfNotNull(b.by, b.to))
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

    /** What somebody under 18 has on: one song, and nothing after it. */
    internal var youngSong: YoungSong? by mutableStateOf(null)

    fun stopPlaying() {
        youngSong = null
        player.release()
        nowPlaying = null
        battleStation = false
        offAir()
        hearing?.cancel()
        queue.clear()
    }

    // The account ---------------------------------------------------------------

    /** Shown until it is written down: after joining, or after getting back in. */
    var freshRecoveryCode: String? by mutableStateOf(this.prefs.getString(KEY_RECOVERY, null))
        private set

    private fun keepRecovery(code: String?) {
        freshRecoveryCode = code
        if (code == null) emailOff = null
        prefs.edit().apply { if (code == null) remove(KEY_RECOVERY) else putString(KEY_RECOVERY, code) }.apply()
    }
    fun recoveryWritten() = keepRecovery(null)
    /** Getting back in ended signing in by email: the address and the password just typed, while the recovery code is on the screen. Never stored. */
    var emailOff: Pair<String, String>? by mutableStateOf(null)
        private set

    private fun arrive(r: JSONObject) {
        pendingReferral = null
        // The store is asked again for whoever this is.
        prefs.edit().remove(KEY_AGE_ASKED).apply()
        // A logged-out recipient sees sign-in over the song route.
        val sharedSong = stack.lastOrNull() as? Route.TrackPage
        kept.clear()
        token = r.getString("token")
        prefs.edit().putString(KEY_TOKEN, token).apply()
        keepRecovery(r.str("recoveryCode"))
        me = Profile.from(r.getJSONObject("user"))
        feedSection = 0
        select(Tab.home(listener))
        sharedSong?.let(::open)
        if (young == null) PulseJob.schedule(appContext)
    }

    val knownHere: Boolean get() = flag(BEEN)
    private fun forgetAccount() {
        rulesNeeded = false
        uploads.clear()
        token = null
        me = null
        flag(YOUNG, false)
        flag(BEEN, true)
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

    suspend fun signup(handle: String, name: String, invite: String, dateOfBirth: String, password: String, referral: String = "", hereFor: String = "make", email: String? = null, emailCode: String? = null) =
        arrive(api.signup(handle, name, invite, dateOfBirth, PasswordKey.of(handle, password), device, referral, hereFor, ageSignal(), email, emailCode, email?.let { PasswordKey.forEmail(it, password) }))
    suspend fun finishGoogle(flow: JSONObject, code: String, signup: JSONObject?, link: Boolean): JSONObject {
        signup?.put("ageSignal", ageSignal())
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
    suspend fun claim(handle: String, password: String, code: String) {
        val r = api.claim(handle, PasswordKey.of(handle, password), code, device)
        arrive(r)
        emailOff = r.str("emailOff")?.let { it to password }
    }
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
        flag(BEEN, false)
        select(Tab.Studio)
        message = "Your account and everything you posted is deleted. Your songs in the studio are still here"
    }

    /** Fetched again beside whatever is open, which says for itself when there is no connection. */
    fun refreshMe(): Job = scope.launch {
        val requested = token ?: return@launch
        val result = quietly { api.me() } ?: return@launch
        // Don't put an old account back on the screen after sign-out or a switch.
        if (token == requested) result.optJSONObject("user")?.let {
            val was = listener
            me = Profile.from(it)
            // Only when the first screen was the wrong one for them: an artist on Radio stays there.
            if (listener != was && !pickedTab && stack.isEmpty() && tab == Tab.home(was)) tab = Tab.home(listener)
        }
    }

    // How old the store says --------------------------------------------------------

    /** Held only while the app runs; what is kept on the phone is when it was asked, never what it said. */
    private var ageSaid: AgeSaid? = null
    private fun ageSignal(): JSONObject? = ageSaid?.lower?.let { JSONObject().put("source", storeAge.source).put("lower", it) }

    /**
     * Asks the store for the person's age range, when this copy can and the server wants it, and tells the server for
     * whoever is signed in. Nothing waits for it, and whatever goes wrong leaves everything as it was.
     */
    suspend fun askAge(activity: android.app.Activity) {
        if (!storeAge.here) return
        try {
            if (api.get("/v1/features").optJSONObject("ages")?.optBoolean("ask") != true) return
            if (ageSaid == null) {
                if (System.currentTimeMillis() - prefs.getLong(KEY_AGE_ASKED, 0) in 0 until AGE_EVERY) return
                ageSaid = storeAge.ask(activity) ?: return
                prefs.edit().putLong(KEY_AGE_ASKED, System.currentTimeMillis()).apply()
            }
            val signal = ageSignal() ?: return
            if (!signedIn) return
            api.post("/v1/me/age-signal", "source" to signal.getString("source"), "lower" to signal.getInt("lower"))
            refreshMe()
        } catch (e: IOException) { /* the next time the app opens */ }
    }

    // Paying --------------------------------------------------------------------

    val till: Till = OurTill()
    /** What was just paid for, or is about to be. */
    var payment: Payment? by mutableStateOf(null)

    // The badges ----------------------------------------------------------------

    var unreadChats: Int by mutableIntStateOf(0)
    var unreadActivity: Int by mutableIntStateOf(0)

    suspend fun pulse() {
        if (young != null || unsure) { refreshMe().join(); return }
        val p = quietly { api.get("/v1/pulse?barvis=1&cypher=1&shared=1&feedback=1&titles=1") } ?: return
        unreadChats = p.optInt("chats")
        unreadActivity = p.optInt("activity")
        me = me?.copy(credits = p.optInt("credits", me?.credits ?: 0))
        if (p.optInt("titles") > 0) congratulate()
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

    /** The form for a beat that was made here, filled in with what is known. That it is theirs to share is for them to say. */
    fun shareBeat(b: org.paw.app.BeatToShare) {
        if (young != null || unsure) return
        tidyDrafts()
        drafts[Route.PostBeat] = BeatDraft().apply { use(PickedSound(b.file, b.file.name)); title = b.title.take(80); bpm = b.bpm?.toString() ?: ""; key = b.key; genre = b.genre; note = b.note }
        open(Route.PostBeat)
    }

    /** After an upload: to what came of it, unless the person has gone on to something else. */
    internal fun arriveAt(route: Route) {
        if (young != null || unsure) return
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
        youngSong = null
        studio?.record("Acapella", null, null, goal)
    }

    companion object {
        const val FILE = "social"
        internal const val KEY_TOKEN = "token"
        internal const val KEY_AGE_ASKED = "age_asked"
        /** Somebody who said no to sharing isn't asked at every start. */
        private const val AGE_EVERY = 30L * 24 * 60 * 60 * 1000
        private const val KEY_RECOVERY = "recovery"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat"
        private const val KEY_GO_ON = "go_on"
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
    val SERVER = when {
        org.paw.app.BuildConfig.OFFLINE_PREVIEW -> ""
        org.paw.app.BuildConfig.FOUNDER_TEST -> "https://deivox-social-founder.risingsunresell.workers.dev"
        org.paw.app.BuildConfig.STAGING_PREVIEW -> "https://deivox-social-staging.risingsunresell.workers.dev"
        else -> "https://deivox-social.risingsunresell.workers.dev"
    }
}
