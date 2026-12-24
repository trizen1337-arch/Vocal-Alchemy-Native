package org.paw.app.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors
import org.paw.app.ui.LabelStyle

/** A finished mixdown the studio left on the phone, offered for posting. */
data class Mixdown(val song: String, val file: File, val modified: Long)

/**
 * The app's frame: Feed, Judge, Studio, Crews and Me along the bottom, the
 * way Rap Fame lays it out. Studio, in the middle with the record dot, is the
 * song list as it always was, and every song still opens full screen. The
 * social tabs need an account and a connection; the studio needs neither.
 */
@Composable
fun SocialShell(
    session: SocialSession,
    mixdowns: () -> List<Mixdown>,
    studio: @Composable () -> Unit,
) {
    BackHandler(enabled = session.stack.isNotEmpty()) { session.back() }
    LaunchedEffect(session.token) { session.refreshMe() }
    val msg = session.message
    LaunchedEffect(msg) {
        if (msg != null) {
            delay(4_000)
            if (session.message == msg) session.message = null
        }
    }

    Column(Modifier.fillMaxSize().background(Colors.bg)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val top = session.stack.lastOrNull()
            when {
                top != null -> RouteScreen(top, session, mixdowns)
                session.tab == Tab.Studio -> studio()
                !session.signedIn -> AccountScreen(session, onDone = {})
                else -> when (session.tab) {
                    Tab.Feed -> FeedScreen(session)
                    Tab.Judge -> JudgeScreen(session)
                    Tab.Crews -> CrewsScreen(session)
                    Tab.Me -> MeScreen(session)
                    Tab.Studio -> studio()
                }
            }
        }
        if (msg != null) {
            Text(
                msg,
                style = LabelStyle.copy(color = Colors.text, fontSize = 13.sp, letterSpacing = 0.sp),
                modifier = Modifier.fillMaxWidth().background(Colors.raised).padding(horizontal = 16.dp, vertical = 10.dp)
                    .clickable { session.message = null },
            )
        }
        TabBar(session)
    }
}

@Composable
private fun TabBar(session: SocialSession) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Colors.panel)
            .border(1.dp, Colors.line)
            .navigationBarsPadding()
            .height(60.dp),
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
                    // The record dot: making music is one tap from anywhere.
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Colors.red.copy(alpha = if (on) 1f else 0.75f))
                            .border(2.dp, if (on) Colors.text else Colors.red, CircleShape),
                    )
                } else {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) Colors.accent else Colors.panel))
                }
                Text(
                    t.label.uppercase(),
                    style = LabelStyle.copy(color = if (on) Colors.text else Colors.dim, fontSize = 10.sp),
                    modifier = Modifier.padding(top = 4.dp),
                )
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
        Route.Messages -> MessagesScreen(session)
        is Route.Chat -> ChatScreen(session, route.handle)
        Route.Collabs -> CollabsScreen(session)
        is Route.CollabPage -> CollabPage(session, route.id)
        Route.ReviewQueue -> ReviewQueueScreen(session)
        Route.StorePage -> StoreScreen(session)
        Route.Account -> AccountScreen(session, onDone = { session.back() })
    }
}
