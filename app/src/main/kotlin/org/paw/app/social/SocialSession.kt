package org.paw.app.social

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The bottom tabs of the app's frame, Rap Fame style. Studio is the middle one. */
enum class Tab(val label: String, val glyph: Glyph) {
    Feed("Home", Glyph.Home),
    Judge("Judge", Glyph.Judge),
    Studio("Studio", Glyph.Mic),
    Chat("Chat", Glyph.Chat),
    Me("Me", Glyph.Person),
}

/** Screens pushed over a tab, newest last. */
sealed interface Route {
    data class TrackPage(val id: String) : Route
    data class ProfilePage(val handle: String) : Route
    data class CrewPage(val slug: String) : Route
    data class ContestPage(val id: String) : Route
    data class Post(val file: File?, val title: String) : Route
    data object Messages : Route
    data class Chat(val handle: String) : Route
    data object Collabs : Route
    data class CollabPage(val id: String) : Route
    data object ReviewQueue : Route
    data object StorePage : Route
    data object Account : Route
    data object Settings : Route
    data object EditProfile : Route
    data object Crews : Route
    data object Search : Route
    data class RoomPage(val id: String) : Route
    data class RoomInfo(val id: String) : Route
    data class NewRoom(val kind: String) : Route
    data object NewChat : Route
    data object ChangePassword : Route
    data object AdminReset : Route
    data class Follows(val handle: String, val followers: Boolean) : Route
}

/**
 * Everything the social side keeps between screens: who is signed in, where
 * the server is, which tab is open, and the upload in flight. It lives as
 * long as the activity. Its own preferences file, so the studio's settings
 * are never touched by it.
 */
class SocialSession(context: Context, val scope: CoroutineScope, prefs: SharedPreferences? = null, server: String = BuildDefaults.SERVER) {
    private val prefs: SharedPreferences = prefs ?: context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    init {
        // Earlier previews let people type an address; forget it.
        this.prefs.edit().remove("server").apply()
    }

    /** Where Deivox lives. Built in, never shown: people only ever see "Deivox". */
    val serverUrl: String = server
    var token: String? by mutableStateOf(this.prefs.getString(KEY_TOKEN, null))
        private set
    var me: Profile? by mutableStateOf(null)
    /** Shown once after sign-up or a move, then forgotten. */
    var freshRecoveryCode: String? by mutableStateOf(null)

    /** Signed in, the app opens on the feed, the way Rap Fame does; otherwise on the studio. */
    var tab: Tab by mutableStateOf(if (token != null) Tab.Feed else Tab.Studio)
    var stack: List<Route> by mutableStateOf(emptyList())
        private set
    var message: String? by mutableStateOf(null)
    var offline: Boolean by mutableStateOf(false)

    val api = SocialApi({ serverUrl }, { token })
    val player = SocialPlayer(appContext, scope)

    val signedIn: Boolean get() = token != null

    /** Opens the studio's own settings, from the ones on this side. */
    var studioSettings: (() -> Unit)? = null

    /** The song in the player, for the now-playing bar. */
    var nowPlaying: Track? by mutableStateOf(null)
        private set
    /** Unread chats, for the Chat tab's badge. */
    var unreadChats: Int by mutableStateOf(0)

    /** Plays [track] (or pauses it if it's the one playing) and counts the play. */
    fun playTrack(track: Track, source: String = track.slot ?: "organic") {
        if (player.current == track.id) { player.toggle(); return }
        val path = track.audio ?: return
        nowPlaying = track
        player.play(track.id, api.url(path), api.authHeaders())
        call { api.play(track.id, source) }
    }

    fun stopPlaying() {
        player.release()
        nowPlaying = null
    }

    fun refreshUnread() = call { if (signedIn) unreadChats = api.chats().sumOf { it.unread } }

    fun open(route: Route) { stack = stack + route }
    fun back(): Boolean {
        if (stack.isEmpty()) return false
        stack = stack.dropLast(1)
        return true
    }
    fun select(t: Tab) {
        tab = t
        stack = emptyList()
    }

    private fun keepToken(t: String?) {
        token = t
        prefs.edit().apply { if (t == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, t) }.apply()
    }

    /** Runs [block], turning failures into [message]. Signed-out answers clear the token. */
    fun call(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
            offline = false
        } catch (e: ApiException) {
            if (e.code == "signed_out") keepToken(null).also { me = null }
            if (e.status == 0 || e.code == "no_server") offline = true
            message = e.message
        } catch (e: java.io.IOException) {
            offline = true
            message = "Can't reach Deivox right now. The studio still works offline"
        }
    }

    /** For polling: runs [block] in the caller's coroutine and returns null on any failure, without a message. */
    suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block().also { offline = false }
    } catch (e: ApiException) {
        if (e.code == "signed_out") { keepToken(null); me = null }
        null
    } catch (e: java.io.IOException) {
        offline = true
        null
    }

    fun refreshMe() = call { if (signedIn) me = Profile.from(api.me().getJSONObject("user")) }

    fun signup(handle: String, name: String, invite: String, ageOk: Boolean, password: String, done: () -> Unit) = call {
        val r = api.signup(handle, name, invite, ageOk, password)
        keepToken(r.getString("token"))
        me = Profile.from(r.getJSONObject("user"))
        tab = Tab.Feed
        done()
    }

    fun login(handle: String, password: String, done: () -> Unit) = call {
        val r = api.login(handle, password)
        keepToken(r.getString("token"))
        me = Profile.from(r.getJSONObject("user"))
        tab = Tab.Feed
        done()
    }

    /** For an account made before passwords, inside a reset the Deivox team opened. */
    fun claimPassword(handle: String, password: String, code: String, done: () -> Unit) = call {
        val r = api.claimPassword(handle, password, code)
        keepToken(r.getString("token"))
        me = Profile.from(r.getJSONObject("user"))
        tab = Tab.Feed
        done()
    }

    fun signin(handle: String, recovery: String, done: () -> Unit) = call {
        val r = api.signin(handle, recovery)
        keepToken(r.getString("token"))
        freshRecoveryCode = r.optString("recoveryCode")
        me = Profile.from(r.getJSONObject("user"))
        done()
    }

    fun signout() = call {
        runCatching { api.signout() }
        stopPlaying()
        keepToken(null)
        me = null
        select(Tab.Studio)
    }

    // ---------------------------------------------------------------- upload --

    var uploadProgress by mutableFloatStateOf(0f)
        private set
    var uploading by mutableStateOf(false)
        private set
    private var uploadJob: Job? = null

    /**
     * Encodes [mixdown] to Opus, uploads song and preview, and publishes it.
     * The mixdown itself is only read; it stays where the studio put it.
     */
    fun post(mixdown: File, title: String, description: String, done: (Track) -> Unit) {
        if (uploading) return
        uploading = true
        uploadProgress = 0f
        uploadJob = call {
            try {
                val work = File(appContext.cacheDir, "social-upload")
                val made = try {
                    withContext(Dispatchers.IO) {
                        OpusExport.make(mixdown, work) { p -> uploadProgress = p * 0.7f; true }
                    }
                } catch (e: java.io.IOException) {
                    // A file problem, not a connection problem: say so.
                    throw ApiException(-1, "bad_audio", e.message?.let { "Couldn't read that song: $it" } ?: "Couldn't read that song")
                } catch (e: IllegalStateException) {
                    throw ApiException(-1, "bad_audio", "Couldn't read that song. Try a WAV or MP3")
                }
                val id = api.createTrack(title, description, made.durationMs)
                api.uploadAudio(id, made.song)
                uploadProgress = 0.9f
                api.uploadPreview(id, made.preview)
                val track = api.publish(id)
                uploadProgress = 1f
                made.song.delete()
                made.preview.delete()
                done(track)
            } finally {
                uploading = false
            }
        }
    }

    fun cancelUpload() {
        uploadJob?.cancel()
        uploading = false
    }

    companion object {
        const val FILE = "social"
        private const val KEY_TOKEN = "token"
    }
}

/** The deployed social backend. Built into the app; there is no setting for it. */
object BuildDefaults {
    const val SERVER = "https://deivox-social.risingsunresell.workers.dev"
}
