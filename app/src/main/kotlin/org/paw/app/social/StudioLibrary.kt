package org.paw.app.social

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.paw.app.model.ProjectStore
import org.paw.app.model.SharedLink
import org.paw.app.ui.StudioLibraryProject
import org.paw.app.ui.StudioLibraryState

/** The library reads the same member list and expiring editing lease as Collabs.
 * It never starts a studio lease merely by being displayed. */
@Composable
internal fun studioLibrary(
    context: Context, lifecycle: Lifecycle, session: SocialSession,
    entries: List<ProjectStore.Entry>, open: (String, String) -> Unit,
): StudioLibraryState {
    val token = session.token
    val connectivity = remember(context) { context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    fun connected() = connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    var online by remember(connectivity) { mutableStateOf(connected()) }
    DisposableEffect(connectivity) {
        val handler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { handler.post { online = connected() } }
            override fun onLost(network: Network) { handler.post { online = connected() } }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { handler.post { online = connected() } }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        online = connected()
        onDispose { connectivity.unregisterNetworkCallback(callback); handler.removeCallbacksAndMessages(null) }
    }
    var active by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> active = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var links by remember(entries) { mutableStateOf(emptyMap<java.io.File, String>()) }
    LaunchedEffect(entries) {
        links = withContext(Dispatchers.IO) { entries.mapNotNull { e -> SharedLink.of(e.dir)?.id?.let { e.dir to it } }.toMap() }
    }
    var projects by remember(token, online, active) { mutableStateOf(emptyList<StudioLibraryProject>()) }
    var status by remember(token, online, active) { mutableStateOf<String?>(null) }
    LaunchedEffect(token, online, active) {
        if (token == null || !online || !active) return@LaunchedEffect
        status = "Getting collaborations…"
        while (true) {
            val songs = withTimeoutOrNull(8_000) { session.quietly { session.api.sharedSongs("mine") } }
            if (songs == null) {
                projects = emptyList()
                status = "Shared projects unavailable · local songs still work"
            } else {
                projects = songs.map { song ->
                    val canOpen = song.you == "in" && song.status == "open"
                    val count = (song.people.size - 1).coerceAtLeast(0)
                    val host = song.host?.label ?: "Collaboration"
                    val summary = when {
                        song.you == "asked" -> "Invitation from $host"
                        song.you == "wants" -> "Waiting for approval"
                        song.status == "posted" -> "$host · Published"
                        count == 0 -> host
                        else -> "$host + $count ${if (count == 1) "other" else "others"}"
                    }
                    StudioLibraryProject(song.id, song.title, summary, song.updatedAt,
                        if (canOpen && song.studioLive && !song.youAreIn) song.inStudio?.let { "${it.label} is in Studio" } else null, canOpen, song.yours, song.fresh, song.version)
                }
                status = null
            }
            delay(15_000)
        }
    }
    val visible = token != null && active && online
    return StudioLibraryState(
        localLinks = links, projects = if (visible) projects else emptyList(),
        signedIn = token != null,
        status = when {
            token == null -> "Sign in for collaborations"
            !online -> "Offline · local projects"
            else -> status
        },
        onInvite = { entry -> session.open(Route.NewCollab(localSong = OwnSong(entry.name, entry.lastModified))) },
        onStart = { session.open(if (token == null) Route.Account else Route.NewCollab()) },
        onOpen = { project -> if (project.canOpen && visible) open(project.id, project.title) else session.open(Route.CollabPage(project.id)) },
        onDetails = { id -> session.open(Route.CollabPage(id)) },
    )
}
