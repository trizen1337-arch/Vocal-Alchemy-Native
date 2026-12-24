package org.paw.app.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.ui.AppButton
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors
import org.paw.app.ui.MonoStyle
import org.paw.app.ui.NameStyle
import org.paw.app.ui.ScreenTopBar
import org.paw.app.ui.Segmented

private val FEEDS = listOf("Hot", "New", "Following", "Charts")

@Composable
fun FeedScreen(session: SocialSession) {
    var which by remember { mutableIntStateOf(0) }
    var tracks by remember(which) { mutableStateOf<List<Track>?>(null) }
    var chart by remember(which) { mutableStateOf<List<ChartEntry>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(which, reload) {
        session.call {
            if (which == 3) chart = session.api.charts()
            else tracks = session.api.feed(FEEDS[which].lowercase())
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Heading("Deivox")
            Spacer(Modifier.weight(1f))
            AppButton("Refresh", accent = Colors.dim, onClick = { reload++ })
            Spacer(Modifier.width(8.dp))
            AppButton("Post a song", accent = Colors.accent, filled = true, onClick = { session.open(Route.Post(null, "")) })
        }
        Segmented(FEEDS, which, { which = it }, Modifier.fillMaxWidth())
        Spacer(Modifier.padding(top = 8.dp))
        if (which == 3) {
            val c = chart
            when {
                c == null -> Loading()
                c.isEmpty() -> Note("Nothing on the chart yet this week. Charts count judged ratings and plays, and reset Monday.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(c, key = { it.track.id }) { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("#${e.rank}", style = MonoStyle, modifier = Modifier.width(44.dp))
                            Column(Modifier.weight(1f)) {
                                TrackCard(e.track, session, onOpen = { session.open(Route.TrackPage(e.track.id)) },
                                    onArtist = { session.open(Route.ProfilePage(e.track.artist.handle)) })
                            }
                        }
                    }
                }
            }
        } else {
            val t = tracks
            when {
                t == null -> Loading()
                t.isEmpty() -> Note(
                    when (which) {
                        2 -> "Follow people to see their songs here."
                        else -> "No songs yet. Post the first one from the studio."
                    },
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(t, key = { it.id }) { track ->
                        TrackCard(track, session, onOpen = { session.open(Route.TrackPage(track.id)) },
                            onArtist = { session.open(Route.ProfilePage(track.artist.handle)) })
                    }
                }
            }
        }
    }
}

/** One song: play, comments, and for its artist the judging results, the free push and extra listens. */
@Composable
fun TrackPage(session: SocialSession, id: String) {
    var track by remember(id) { mutableStateOf<Track?>(null) }
    var comments by remember(id) { mutableStateOf<List<Comment>>(emptyList()) }
    var draft by remember(id) { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var pushFree by remember { mutableStateOf<Boolean?>(null) }
    var reporting by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(id, reload) {
        session.call {
            track = session.api.track(id)
            comments = session.api.comments(id)
            if (track?.artist?.handle == session.me?.handle) pushFree = session.api.pushStatus().optBoolean("available")
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = track?.title ?: "Song", onBack = { session.back() })
        val t = track ?: return@Column Loading()
        val mine = t.artist.handle == session.me?.handle
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TrackCard(t, session, onOpen = {}, onArtist = { session.open(Route.ProfilePage(t.artist.handle)) })
            if (t.description.isNotBlank()) Text(t.description, style = BodyStyle)
            val r = reporting
            if (r != null) {
                ReportPicker(onPick = { reason ->
                    session.call {
                        session.api.report(r.first, r.second, reason)
                        session.message = "Reported. Thanks for telling us"
                    }
                    reporting = null
                }, onCancel = { reporting = null })
            }
            if (mine) {
                val j = t.judged
                Card {
                    Text("JUDGING", style = org.paw.app.ui.LabelStyle)
                    if (j != null) {
                        Text(
                            if (j.rating != null) "Rated %.1f from %d judged listens".format(j.rating, j.count)
                            else "Waiting for judged listens",
                            style = NameStyle,
                        )
                        Bar(j.count / j.guaranteed.toFloat().coerceAtLeast(1f))
                        Note("Every new song gets ${j.guaranteed} judged listens within 72 hours. Judges never see who you are, and you never see who judged.")
                        if (j.bonusLeft > 0) Note("${j.bonusLeft} extra listens still coming")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton("Get 5 more listens (5 credits)", accent = Colors.accent, onClick = {
                            session.call {
                                session.api.buyListens(t.id, 5)
                                session.message = "5 more judged listens on the way"
                                reload++
                            }
                        })
                    }
                    Note("You have ${session.me?.credits ?: 0} credits. Judge other songs to earn them.")
                }
                Card {
                    Text("FREE WEEKLY PUSH", style = org.paw.app.ui.LabelStyle)
                    if (pushFree == true) {
                        Note("Put this song in Hot's fresh slots for 24 hours. One a week, and it doesn't carry over.")
                        AppButton("Push this song", accent = Colors.green, filled = true, onClick = {
                            session.call { session.api.push(t.id); pushFree = false; session.message = "Pushed for 24 hours" }
                        })
                    } else {
                        Note("Used this week. A new one comes Monday.")
                    }
                }
                AppButton("Delete from Deivox", accent = Colors.red, onClick = {
                    session.call { session.api.deleteTrack(t.id); session.back(); session.message = "Deleted. The song is still in your studio" }
                })
            } else {
                AppButton("Report song", accent = Colors.dim, onClick = { reporting = "track" to t.id })
            }
            Text("COMMENTS", style = org.paw.app.ui.LabelStyle)
            TextArea(draft, { draft = it }, "Say something about it", 500, minHeight = 48.dp)
            AppButton("Post comment", accent = Colors.accent, enabled = draft.isNotBlank(), onClick = {
                val text = draft
                session.call { session.api.comment(t.id, text); draft = ""; reload++ }
            })
            if (comments.isEmpty()) Note("No comments yet.")
            for (c in comments) {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (c.fromJudge) "A judge" else "@${c.author?.handle}", style = NameStyle, modifier = Modifier.weight(1f))
                        if (c.fromJudge) Tag("Judge", Colors.accent)
                    }
                    Text(c.body, style = BodyStyle)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (mine || c.author?.handle == session.me?.handle) {
                            AppButton("Remove", accent = Colors.dim, onClick = { session.call { session.api.deleteComment(c.id); reload++ } })
                        }
                        if (c.author?.handle != session.me?.handle) {
                            AppButton("Report", accent = Colors.dim, onClick = { reporting = "comment" to c.id })
                        }
                    }
                }
            }
        }
    }
}

private val REASONS = listOf(
    "spam" to "Spam", "harassment" to "Harassment", "hate" to "Hate", "sexual" to "Sexual content",
    "violence" to "Violence", "copyright" to "Uses my work", "self_harm" to "Self-harm", "other" to "Something else",
)

@Composable
fun ReportPicker(onPick: (String) -> Unit, onCancel: () -> Unit) {
    Card {
        Text("WHAT'S WRONG?", style = org.paw.app.ui.LabelStyle)
        for (row in REASONS.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for ((code, label) in row) AppButton(label, onClick = { onPick(code) }, modifier = Modifier.weight(1f))
            }
        }
        AppButton("Cancel", accent = Colors.dim, onClick = onCancel)
    }
}

/** Someone's page: their songs, follow, message, block and report. */
@Composable
fun ProfilePage(session: SocialSession, handle: String) {
    var profile by remember(handle) { mutableStateOf<Profile?>(null) }
    var tracks by remember(handle) { mutableStateOf<List<Track>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var reporting by remember { mutableStateOf(false) }
    LaunchedEffect(handle, reload) {
        session.call {
            profile = session.api.profile(handle)
            tracks = session.api.userTracks(handle)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "@$handle", onBack = { session.back() })
        val p = profile ?: return@Column Loading()
        val mine = p.handle == session.me?.handle
        LazyColumn(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(Person(p.handle, p.displayName), size = 64.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.displayName.ifBlank { p.handle }, style = org.paw.app.ui.TitleStyle)
                        Note("${p.followers} followers · ${p.following} following · ${p.tracks} songs")
                        if (p.followsYou) Note("Follows you")
                    }
                }
            }
            if (p.bio.isNotBlank()) item { Text(p.bio, style = BodyStyle) }
            if (!mine) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(if (p.youFollow) "Following" else "Follow", accent = Colors.accent, filled = !p.youFollow, onClick = {
                        session.call { session.api.follow(handle, !p.youFollow); reload++ }
                    })
                    AppButton("Message", onClick = { session.open(Route.Chat(handle)) })
                    AppButton(if (p.youBlocked) "Unblock" else "Block", accent = Colors.red, onClick = {
                        session.call { session.api.block(handle, !p.youBlocked); reload++ }
                    })
                    AppButton("Report", accent = Colors.dim, onClick = { reporting = true })
                }
            }
            if (reporting) item {
                ReportPicker(onPick = { reason ->
                    session.call { session.api.report("user", p.id, reason); session.message = "Reported. Thanks for telling us" }
                    reporting = false
                }, onCancel = { reporting = false })
            }
            items(tracks, key = { it.id }) { t ->
                TrackCard(t, session, onOpen = { session.open(Route.TrackPage(t.id)) }, onArtist = {})
            }
        }
    }
}
