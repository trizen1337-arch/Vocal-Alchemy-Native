package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.paw.app.ui.Colors

private val FEEDS = listOf("For you", "New", "Following", "Charts")
private val FEED_KEYS = listOf("hot", "new", "following", "charts")

/** Home: the feeds, with search and upload at the top, the way Rap Fame opens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(session: SocialSession) {
    var which by remember { mutableIntStateOf(0) }
    var tracks by remember(which) { mutableStateOf<List<Track>?>(null) }
    var chart by remember(which) { mutableStateOf<List<ChartEntry>?>(null) }
    var contests by remember { mutableStateOf<List<Contest>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(which, reload) {
        session.call {
            try {
                if (which == 3) chart = session.api.charts() else tracks = session.api.feed(FEED_KEYS[which])
            } finally {
                refreshing = false
            }
        }
    }
    LaunchedEffect(reload) { session.call { contests = session.api.contests().filter { it.open } } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Deivox", wordmark = true) {
            IconButton(Glyph.Search, { session.open(Route.Search) })
            IconButton(Glyph.Upload, { session.open(Route.Post(null, "")) })
        }
        Chips(FEEDS, which, { which = it })
        Spacer(Modifier.height(6.dp))
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = { refreshing = true; reload++ }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                contests.firstOrNull()?.let { c -> item(key = "contest") { ContestBanner(c) { session.open(Route.ContestPage(c.id)) } } }
                if (which == 3) {
                    val c = chart
                    when {
                        c == null -> item { Spinner() }
                        c.isEmpty() -> item { Empty(Glyph.Fire, "No chart yet this week", "Charts count judged ratings and plays, and start over every Monday.") }
                        else -> items(c, key = { it.track.id }) { e ->
                            TrackCard(e.track, session, onOpen = { session.open(Route.TrackPage(e.track.id)) },
                                onArtist = { session.open(Route.ProfilePage(e.track.artist.handle)) }, source = "charts", rank = e.rank)
                        }
                    }
                } else {
                    val t = tracks
                    when {
                        t == null -> item { Spinner() }
                        t.isEmpty() && which == 2 -> item {
                            Empty(Glyph.Group, "Nobody followed yet", "Follow artists you like and their new songs land here.", "Find people") { session.open(Route.Search) }
                        }
                        t.isEmpty() -> item {
                            Empty(Glyph.Music, "No songs yet", "Be the first. Upload a song from Deivox's studio or from any other app.", "Upload a song") {
                                session.open(Route.Post(null, ""))
                            }
                        }
                        else -> items(t, key = { it.id }) { track ->
                            TrackCard(track, session, onOpen = { session.open(Route.TrackPage(track.id)) },
                                onArtist = { session.open(Route.ProfilePage(track.artist.handle)) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Spinner() {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(color = Colors.accent, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun ContestBanner(c: Contest, onOpen: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFE5484D), Color(0xFF7C5CFF)))).clickable(onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Weekly contest", style = Type.tiny.copy(color = Color.White.copy(alpha = 0.85f)))
            Text(c.title, style = Type.h2.copy(color = Color.White))
            if (c.prize.isNotBlank()) Text(c.prize, style = Type.small.copy(color = Color.White.copy(alpha = 0.85f)))
        }
        Icon(Glyph.Fire, Color.White, 32.dp)
    }
}

/** One song: big cover and play, the artist, likes, comments, and for its artist the judging results and the free push. */
@Composable
fun TrackPage(session: SocialSession, id: String) {
    var track by remember(id) { mutableStateOf<Track?>(null) }
    var comments by remember(id) { mutableStateOf<List<Comment>>(emptyList()) }
    var artist by remember(id) { mutableStateOf<Profile?>(null) }
    var draft by remember(id) { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var pushFree by remember { mutableStateOf<Boolean?>(null) }
    var reporting by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(id, reload) {
        session.call {
            val t = session.api.track(id)
            track = t
            comments = session.api.comments(id)
            if (t.artist.handle == session.me?.handle) pushFree = session.api.pushStatus().optBoolean("available")
            else artist = session.api.profile(t.artist.handle)
        }
    }
    val t = track
    val mine = t != null && t.artist.handle == session.me?.handle
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar("", onBack = { session.back() }) {
            if (t != null) MoreMenu(
                if (mine) listOf("!Delete from Deivox" to {
                    session.call { session.api.deleteTrack(t.id); session.back(); session.message = "Deleted. It's still in your studio" }
                    Unit
                })
                else listOf("Report song" to { reporting = "track" to t.id }),
            )
        }
        if (t == null) return@Column Spinner()
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val playing = session.player.current == t.id && session.player.playing
                    Cover(t.id, 240.dp, corner = 20.dp, modifier = Modifier.clickable { session.playTrack(t) }) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            Icon(if (playing) Glyph.Pause else Glyph.Play, Color.White, 28.dp)
                        }
                    }
                    if (session.player.current == t.id) {
                        Spacer(Modifier.height(12.dp))
                        Bar(if (session.player.durationMs > 0) session.player.positionMs.toFloat() / session.player.durationMs else 0f)
                        Row(Modifier.fillMaxWidth()) {
                            Text(clock(session.player.positionMs), style = Type.tiny)
                            Spacer(Modifier.weight(1f))
                            Text(clock(t.durationMs), style = Type.tiny)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(t.title, style = Type.h1, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { session.open(Route.ProfilePage(t.artist.handle)) }) {
                        Face(t.artist, 24.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(t.artist.label, style = Type.body.copy(color = Colors.dim))
                    }
                    val a = artist
                    if (!mine && a != null) {
                        Spacer(Modifier.height(10.dp))
                        if (a.youFollow) SecondaryButton("Following", { session.call { session.api.follow(a.handle, false); reload++ } })
                        else PrimaryButton("Follow", { session.call { session.api.follow(a.handle, true); reload++ } })
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        var liked by remember(t.id, t.youLiked) { mutableStateOf(t.youLiked) }
                        var likes by remember(t.id, t.likes) { mutableIntStateOf(t.likes) }
                        Column(
                            Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                                val want = !liked
                                session.call { session.api.like(t.id, want); liked = want; likes += if (want) 1 else -1 }
                            }.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(if (liked) Glyph.HeartFilled else Glyph.Heart, if (liked) Colors.red else Colors.text, 26.dp)
                            Text(compact(likes), style = Type.small)
                        }
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Glyph.Comment, Colors.text, 26.dp)
                            Text(compact(t.comments), style = Type.small)
                        }
                        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Glyph.Play, Colors.text, 24.dp)
                            Text(compact(t.plays), style = Type.small)
                        }
                    }
                    if (t.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(t.description, style = Type.body, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            val r = reporting
            if (r != null) item {
                Box(Modifier.padding(16.dp)) {
                    ReportPicker(onPick = { reason ->
                        session.call { session.api.report(r.first, r.second, reason); session.message = "Reported. Thanks for telling us" }
                        reporting = null
                    }, onCancel = { reporting = null })
                }
            }
            if (mine) item { OwnerCards(session, t, pushFree, onPushed = { pushFree = false }, onChanged = { reload++ }) }
            item { Section("Comments (${comments.size})") }
            if (comments.isEmpty()) item { Text("No comments yet. Say what you think.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
            items(comments, key = { it.id }) { c ->
                CommentRow(session, c, canRemove = mine || c.author?.handle == session.me?.handle,
                    onRemoved = { reload++ }, onReport = { reporting = "comment" to c.id })
            }
        }
        InputBar(draft, { draft = it }, "Add a comment", onSend = {
            val text = draft
            session.call { session.api.comment(t.id, text); draft = ""; reload++ }
        }, maxLength = 500)
    }
}

@Composable
private fun CommentRow(session: SocialSession, c: Comment, canRemove: Boolean, onRemoved: () -> Unit, onReport: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val who = c.author
        if (c.fromJudge || who == null) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Colors.accent.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                Icon(Glyph.Judge, Colors.accent, 18.dp)
            }
        } else {
            Face(who, 36.dp, onClick = { session.open(Route.ProfilePage(who.handle)) })
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (c.fromJudge) "A judge" else who?.label ?: "", style = Type.title)
                Spacer(Modifier.width(6.dp))
                Text(ago(c.at), style = Type.tiny)
            }
            Text(c.body, style = Type.body)
        }
        val mineComment = c.author?.handle == session.me?.handle
        MoreMenu(buildList<Pair<String, () -> Unit>> {
            if (canRemove) add("!Remove" to { session.call { session.api.deleteComment(c.id); onRemoved() }; Unit })
            if (!mineComment) add("Report" to onReport)
        })
    }
}

/** For the song's own artist: judging so far, extra listens, and the free weekly push. */
@Composable
private fun OwnerCards(session: SocialSession, t: Track, pushFree: Boolean?, onPushed: () -> Unit, onChanged: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val j = t.judged
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Judge, Colors.accent, 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Judging", style = Type.title, modifier = Modifier.weight(1f))
                if (j?.rating != null) Text("%.1f".format(j.rating), style = Type.h2.copy(color = Colors.accent))
            }
            if (j != null) {
                Text(
                    if (j.rating != null) "From ${j.count} judged listens" else "${j.count} of ${j.guaranteed} judged listens so far",
                    style = Type.small,
                )
                Bar(j.count / j.guaranteed.toFloat().coerceAtLeast(1f))
                if (j.bonusLeft > 0) Text("${j.bonusLeft} extra listens still coming", style = Type.small)
            }
            Text("Every new song gets 10 judged listens within 72 hours. Judges don't see who you are, and you don't see who judged.", style = Type.tiny)
            SecondaryButton("Get 5 more listens · 5 credits", {
                session.call { session.api.buyListens(t.id, 5); session.message = "5 more judged listens on the way"; onChanged() }
            }, color = Colors.accent)
            Text("You have ${session.me?.credits ?: 0} credits. Judge songs to earn more.", style = Type.tiny)
        }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Fire, Colors.green, 20.dp)
                Spacer(Modifier.width(8.dp))
                Text("Free weekly push", style = Type.title)
            }
            if (pushFree == true) {
                Text("Puts this song in For you's fresh spots for 24 hours. One a week.", style = Type.small)
                PrimaryButton("Push this song", {
                    session.call { session.api.push(t.id); onPushed(); session.message = "Pushed for 24 hours" }
                }, color = Colors.green)
            } else {
                Text("Used this week. A new one comes Monday.", style = Type.small)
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
        Text("What's wrong?", style = Type.title)
        for (row in REASONS.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for ((code, label) in row) SecondaryButton(label, { onPick(code) }, modifier = Modifier.weight(1f))
            }
        }
        SecondaryButton("Cancel", onCancel, color = Colors.dim)
    }
}

/** Find people by name. */
@Composable
fun SearchScreen(session: SocialSession) {
    var text by remember { mutableStateOf("") }
    var people by remember { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(text) {
        if (text.length >= 2) {
            kotlinx.coroutines.delay(300)
            session.call { people = session.api.search(text) }
        } else {
            people = emptyList()
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Search", onBack = { session.back() })
        Box(Modifier.padding(horizontal = 16.dp)) { Input(text, { text = it.trim().removePrefix("@") }, "Artists by name", lead = Glyph.Search, maxLength = 30) }
        Spacer(Modifier.height(8.dp))
        LazyColumn {
            items(people, key = { it.handle }) { p -> PersonRow(p) { session.open(Route.ProfilePage(p.handle)) } }
            if (text.length >= 2 && people.isEmpty()) item { Text("Nobody by that name yet.", style = Type.small, modifier = Modifier.padding(16.dp)) }
        }
    }
}

@Composable
fun PersonRow(p: Person, detail: String? = null, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Face(p, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.label, style = Type.title)
            Text(detail ?: "@${p.handle}", style = Type.small)
        }
        trailing()
    }
}
