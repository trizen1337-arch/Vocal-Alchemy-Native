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

/** The bottom tabs of the app's frame. Studio is the middle one. */
enum class Tab(val label: String) { Feed("Feed"), Judge("Judge"), Studio("Studio"), Crews("Crews"), Me("Me") }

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
}

/**
 * Everything the social side keeps between screens: who is signed in, where
 * the server is, which tab is open, and the upload in flight. It lives as
 * long as the activity. Its own preferences file, so the studio's settings
 * are never touched by it.
 */
class SocialSession(context: Context, val scope: CoroutineScope, prefs: SharedPreferences? = null) {
    private val prefs: SharedPreferences = prefs ?: context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    var serverUrl: String by mutableStateOf(this.prefs.getString(KEY_SERVER, BuildDefaults.SERVER) ?: "")
        private set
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

    fun setServer(url: String) {
        serverUrl = url.trim()
        prefs.edit().putString(KEY_SERVER, serverUrl).apply()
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

    fun refreshMe() = call { if (signedIn) me = Profile.from(api.me().getJSONObject("user")) }

    fun signup(handle: String, name: String, invite: String, ageOk: Boolean, done: () -> Unit) = call {
        val r = api.signup(handle, name, invite, ageOk)
        keepToken(r.getString("token"))
        freshRecoveryCode = r.optString("recoveryCode")
        me = Profile.from(r.getJSONObject("user"))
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
        player.release()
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
                val made = withContext(Dispatchers.IO) {
                    OpusExport.make(mixdown, work) { p -> uploadProgress = p * 0.7f; true }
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
        private const val KEY_SERVER = "server"
        private const val KEY_TOKEN = "token"
    }
}

/** The deployed social backend. It can be changed in Me > Account. */
object BuildDefaults {
    const val SERVER = "https://deivox-social.risingsunresell.workers.dev"
}
