package org.paw.app.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.paw.app.BuildConfig
import org.paw.app.ui.Colors

/**
 * The question at the door of the copy from Google Play, for as long as Deivox is for grown-ups alone. Where the server says that
 * younger people can have an account (YOUNG_ACCOUNTS there), the door is open and joining asks for a date of birth, as everywhere.
 * Never reuse an earlier signup's 13+ answer. No birthday or ID is collected.
 */
internal object PlayAge {
    private const val FILE = "play_eligibility"
    private const val KEY = "confirmed_18_v1"
    private const val YOUNGER = "younger_may_join"
    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun allowed(context: Context, play: Boolean = BuildConfig.PLAY): Boolean = !play || confirmed(context) || younger(context) || young(context)
    /** They said it on this phone. */
    fun confirmed(context: Context): Boolean = prefs(context).getBoolean(KEY, false)
    /** As the server last said it, so that the app opens without a line too. */
    fun younger(context: Context): Boolean = prefs(context).getBoolean(YOUNGER, false)

    /** Somebody under 18 is signed in here: the server gives them their own few pages, wherever they are. */
    private fun young(context: Context): Boolean = context.getSharedPreferences(SocialSession.FILE, Context.MODE_PRIVATE).getBoolean("flag_$YOUNG", false)

    fun confirm(context: Context) = prefs(context).edit().putBoolean(KEY, true).apply()

    /** Asks the server again. Without an answer everything stays as it was last time, and a hotel's sign-in page isn't one. */
    suspend fun look(context: Context, api: SocialApi) {
        val groups = try { api.get("/v1/features").optJSONObject("ages")?.optJSONArray("groups") } catch (_: java.io.IOException) { null } ?: return
        prefs(context).edit().putBoolean(YOUNGER, groups.length() > 0).apply()
    }
    /** How long the door waits for the server before it asks. */
    const val LOOK_MS = 2_500L
}

/**
 * Whether the app may open. Until it may, this draws what stands in front of it: nothing while the server is asked, then the question.
 * Asked at every start until they said it, in the copy from Google Play alone: whether younger people may be here can change.
 */
@Composable
internal fun throughTheDoor(api: SocialApi, play: Boolean = BuildConfig.PLAY, exit: () -> Unit): Boolean {
    val context = LocalContext.current.applicationContext
    var eligible by remember { mutableStateOf(PlayAge.allowed(context, play)) }
    var looked by remember { mutableStateOf(eligible) }
    if (play && !PlayAge.confirmed(context)) LaunchedEffect(Unit) {
        launch { delay(PlayAge.LOOK_MS); looked = true }
        PlayAge.look(context, api)
        // Nobody is put out in the middle of something: a no counts from the next start.
        if (!eligible) eligible = PlayAge.allowed(context, play)
        looked = true
    }
    when {
        eligible -> Unit
        !looked -> Box(Modifier.fillMaxSize().background(Colors.bg))
        else -> AgeConfirmation(confirm = { PlayAge.confirm(context); eligible = true }, exit = exit)
    }
    return eligible
}

@Composable
internal fun AgeConfirmation(confirm: () -> Unit, exit: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Deivox", style = Type.h2.copy(color = Colors.accent))
            Text("Are you 18 or older?", style = Type.h1)
            Text("You must be at least 18 to use this Google Play version of Deivox. Your answer stays on this device.", style = Type.body)
            Push("I'm 18 or older", confirm, Modifier.fillMaxWidth())
            Push("Exit Deivox", exit, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}
