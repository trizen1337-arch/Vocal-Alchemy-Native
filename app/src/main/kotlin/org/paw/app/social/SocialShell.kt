package org.paw.app.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

/** A finished mixdown the studio left on the phone, offered for posting. */
data class Mixdown(val song: String, val file: File, val modified: Long)

/**
 * The app's frame: Home, Judge, Studio, Chat and Me along the bottom, the
 * way Rap Fame lays it out. Studio, in the middle with the record button, is
 * the song list as it always was, and every song still opens full screen.
 * The social tabs need an account and a connection; the studio needs neither.
 */
@Composable
fun SocialShell(
    session: SocialSession,
    mixdowns: () -> List<Mixdown>,
    studio: @Composable () -> Unit,
) {
    BackHandler(enabled = session.stack.isNotEmpty()) { session.back() }
    LaunchedEffect(session.token) { session.refreshMe() }
    // The Chat badge: a light look every half minute while signed in.
    LaunchedEffect(session.token) {
        while (session.signedIn) {
            session.refreshUnread()
            delay(30_000)
        }
    }
    val msg = session.message
    LaunchedEffect(msg) {
        if (msg != null) {
            delay(4_000)
            if (session.message == msg) session.message = null
        }
    }

    Column(Modifier.fillMaxSize().background(Colors.bg)) {
        // The tabs stand on the phone's own bar, so a screen above them has
        // nothing left to keep clear of but the keyboard, less their height.
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .consumeWindowInsets(WindowInsets.navigationBars).consumeWindowInsets(PaddingValues(bottom = TAB_BAR)),
        ) {
            val top = session.stack.lastOrNull()
            when {
                top != null -> RouteScreen(top, session, mixdowns)
                session.tab == Tab.Studio -> studio()
                !session.signedIn -> AccountScreen(session, onDone = {})
                else -> when (session.tab) {
                    Tab.Feed -> FeedScreen(session)
                    Tab.Judge -> JudgeScreen(session)
                    Tab.Chat -> ChatListScreen(session)
                    Tab.Me -> MeScreen(session)
                    Tab.Studio -> studio()
                }
            }
            if (msg != null) {
                Text(
                    msg,
                    style = Type.body,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(Colors.up)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .clickable { session.message = null },
                )
            }
        }
        NowPlayingBar(session)
        TabBar(session)
    }
}

private val TAB_BAR = 64.dp

/** What's playing, above the tabs, so a song keeps going while you look around. */
@Composable
private fun NowPlayingBar(session: SocialSession) {
    val t = session.nowPlaying ?: return
    val player = session.player
    if (player.current != t.id) return
    Column(Modifier.fillMaxWidth().background(Colors.raised)) {
        val f = if (player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f
        Box(Modifier.fillMaxWidth().height(2.dp).background(Colors.line)) {
            Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).height(2.dp).background(Colors.accent))
        }
        Row(
            Modifier.fillMaxWidth().clickable { session.open(Route.TrackPage(t.id)) }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(t.id, 40.dp, corner = 8.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artist.label, style = Type.small, maxLines = 1)
            }
            IconButton(if (player.playing) Glyph.Pause else Glyph.Play, { player.toggle() })
            IconButton(Glyph.Close, { session.stopPlaying() }, tint = Colors.dim)
        }
    }
}

@Composable
private fun TabBar(session: SocialSession) {
    Column(Modifier.fillMaxWidth().background(Colors.panel)) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(TAB_BAR),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (t in Tab.entries) {
                val on = session.tab == t && session.stack.isEmpty()
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { session.select(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (t == Tab.Studio) {
                        // The record button: making music is one tap from anywhere.
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(Colors.red)
                                .border(3.dp, if (on) Colors.text else Colors.red.copy(alpha = 0.4f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Glyph.Mic, Color.White, 24.dp) }
                    } else {
                        val tint = if (on) Colors.text else Colors.dim
                        Box {
                            Icon(t.glyph, tint, 24.dp)
                            if (t == Tab.Chat && session.unreadChats > 0) {
                                Badge(session.unreadChats, Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp))
                            }
                        }
                        Text(t.label, style = Type.tiny.copy(color = tint), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteScreen(route: Route, session: SocialSession, mixdowns: () -> List<Mixdown>) {
    when (route) {
        is Route.TrackPage -> TrackPage(session, route.id)
        is Route.ProfilePage -> ProfilePage(session, route.handle)
        is Route.CrewPage -> CrewPage(session, route.slug)
        is Route.ContestPage -> ContestPage(session, route.id)
        is Route.Post -> PostScreen(session, route.file, route.title, mixdowns)
        Route.Messages -> ChatListScreen(session, pushed = true)
        is Route.Chat -> ChatScreen(session, route.handle)
        Route.Collabs -> CollabsScreen(session)
        is Route.CollabPage -> CollabPage(session, route.id)
        Route.ReviewQueue -> ReviewQueueScreen(session)
        Route.StorePage -> StoreScreen(session)
        Route.Account -> AccountScreen(session, onDone = { session.back() })
        Route.Settings -> SettingsScreen(session)
        Route.EditProfile -> EditProfileScreen(session)
        Route.Crews -> CrewsScreen(session)
        Route.Search -> SearchScreen(session)
        is Route.RoomPage -> RoomScreen(session, route.id)
        is Route.RoomInfo -> RoomInfoScreen(session, route.id)
        is Route.NewRoom -> NewRoomScreen(session, route.kind)
        Route.NewChat -> NewChatScreen(session)
        is Route.Follows -> FollowsScreen(session, route.handle, route.followers)
        Route.ChangePassword -> ChangePasswordScreen(session)
        Route.AdminReset -> AdminResetScreen(session)
    }
}
