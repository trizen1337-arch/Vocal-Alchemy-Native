package org.paw.app.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// The feed, a song's own page with its comments, and its numbers.

/** What the feed is made of. */
sealed interface Item {
    val key: String
    data class Song(val track: Track) : Item { override val key get() = track.id }
    data class Bout(val battle: Battle) : Item { override val key get() = battle.id }
}

/** Battles between the songs: by time where the feed goes by time, else one after every few songs. */
private fun mix(f: Feed, kind: String): List<Item> {
    val songs = f.tracks.map { Item.Song(it) }
    val bouts = f.battles.map { Item.Bout(it) }
    if (kind != "hot") return (songs + bouts).sortedByDescending { if (it is Item.Song) it.track.at else (it as Item.Bout).battle.at }
    val out = ArrayList<Item>()
    val left = bouts.toMutableList()
    songs.forEachIndexed { i, s -> out += s; if (i % 5 == 1 && left.isNotEmpty()) out += left.removeAt(0) }
    return out + left
}

/** Fetches the next page as the end comes near. */
@Composable
fun MoreNearEnd(list: LazyListState, pages: Pages<*>) {
    val near by remember(list) { derivedStateOf { val l = list.layoutInfo; l.totalItemsCount > 0 && (l.visibleItemsInfo.lastOrNull()?.index ?: 0) >= l.totalItemsCount - 4 } }
    LaunchedEffect(near, pages.items?.size) { if (near && pages.failed == null) pages.more() }
}

/** A list pulled down to look for what's new. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Pull(busy: Boolean, again: () -> Unit, content: @Composable () -> Unit) {
    var pulled by remember { mutableStateOf(false) }
    if (!busy) pulled = false
    PullToRefreshBox(isRefreshing = pulled && busy, onRefresh = { pulled = true; again() }, modifier = Modifier.fillMaxSize()) { content() }
}

/** Radio is an artist Feed section, but listeners have their own primary Radio tab. */
@Composable
fun FeedTabs(session: SocialSession) {
    val sections = listOf("Hot", "Recent", "Following", "News")
    Tabs(if (session.listener) sections else sections + "Radio",
        if (session.tab == Tab.Radio) 4 else session.feedSection, session::selectFeedSection)
}

@Composable
fun FeedScreen(session: SocialSession) {
    val tab = session.feedSection
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Push("Judge now", { session.open(Route.Judge) }, look = Look.Fame, icon = Glyph.Gem, height = 32.dp)
            Spacer(Modifier.weight(1f))
            IconButton(Glyph.Bell, "Activity", { session.open(Route.Activity) }, badge = session.unreadActivity, icon = 24.dp)
            IconButton(Glyph.Chat, "Chats", { session.open(Route.Chats) }, badge = session.unreadChats, icon = 23.dp)
        }
        FeedTabs(session)
        NewerRow(session)
        // Accounts from the first day have none, and hang on this one phone.
        if (session.me?.hasPassword == false) Row(Modifier.fillMaxWidth().background(Colors.raised).clickable { session.open(Route.NewPassword) }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Key, Colors.warn, 20.dp)
            Text("Set a password so you can't get locked out", style = Type.title.copy(fontSize = 14.sp), modifier = Modifier.weight(1f).padding(horizontal = 11.dp))
            Icon(Glyph.Right, Colors.dim, 17.dp)
        }
        if (tab != 3) Pinned(session) { session.selectFeedSection(3) }
        when (tab) {
            3 -> NewsList(session)
            else -> {
                val kind = listOf("hot", "new", "following")[tab]
                val pages = session.pages("feed-$kind") { next -> session.api.feed(kind, next).let { mix(it, kind) to it.next } }
                FeedList(session, pages, kind) {
                    if (kind == "following") Empty(Glyph.Follow, "Nobody here yet", "Follow a few artists and what they post shows up here.", "Find artists") { session.select(Tab.Discover) }
                    else if (session.listener) Empty(Glyph.Music, "It's quiet in here", "New songs show up here as soon as somebody posts one.", "Listen") { session.select(Tab.Radio) }
                    else Empty(Glyph.Music, "It's quiet in here", "Be the first. Post a song, and it's up for judging right away.", "Post a song") { session.open(Route.Post()) }
                }
            }
        }
    }
}

/** The one news item kept at the top, until it is closed. */
@Composable
private fun Pinned(session: SocialSession, read: () -> Unit) {
    val news = session.load("pinned") { listOfNotNull(session.api.pinnedNews()) }.value?.firstOrNull() ?: return
    var closed by remember(news.id) { mutableStateOf(session.flag("news_${news.id}")) }
    if (closed) return
    Row(Modifier.fillMaxWidth().background(Gold).clickable { if (news.target.isNotEmpty()) session.follow(news.target) else read() }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(news.title, style = Type.title.copy(color = Colors.ink, fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(Glyph.Close, "Close", { closed = true; session.flag("news_${news.id}", true) }, tint = Colors.ink, size = 42.dp, icon = 17.dp)
    }
}

@Composable
private fun FeedList(session: SocialSession, pages: Pages<Item>, name: String, empty: @Composable () -> Unit) {
    val list = rememberSaveable(name, saver = LazyListState.Saver) { LazyListState() }
    MoreNearEnd(list, pages)
    val items = pages.items?.filter { it.key !in session.gone }
    Pull(pages.busy, { pages.again() }) {
        LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (items == null) item { if (pages.failed != null && !pages.busy) Empty(Glyph.Refresh, "Didn't load", pages.failed ?: "", "Try again", Look.Quiet) { pages.again() } else Waiting(big = true) }
            else if (items.isEmpty()) item { empty() }
            else {
                val songs = items.mapNotNull { (it as? Item.Song)?.track }
                items(items, key = { it.key }) { if (it is Item.Song) SongCard(it.track, session, songs) else BattleCard((it as Item.Bout).battle, session) }
            }
        }
    }
}

@Composable
private fun NewsList(session: SocialSession) {
    val news = session.load("news") { session.api.news() }
    Pull(news.busy, { news.again() }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val list = news.value
            if (list == null) item { Ready(news) {} }
            else if (list.isEmpty()) item { Empty(Glyph.News, "No news yet", "Contests, winners and what's new in Deivox will be here.") }
            else items(list, key = { it.id }) { n ->
                Panel(onClick = if (n.target.isEmpty()) null else ({ session.follow(n.target) })) {
                    if (n.picture != null) Picture(n.picture, Modifier.fillMaxWidth().aspectRatio(2.4f).clip(RoundedCornerShape(12.dp)).background(Colors.raised))
                    Text(n.title, style = Type.h2)
                    if (n.body.isNotBlank()) Words(n.body, session, style = Type.body.copy(color = Colors.dim))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(day(n.at), style = Type.tiny, modifier = Modifier.weight(1f))
                        if (n.target.isNotEmpty()) Text("Take a look", style = Type.title.copy(color = Colors.accent, fontSize = 14.sp))
                        if (session.me?.isAdmin == true) MoreMenu(listOf("!Delete" to { session.call { session.api.delete("/v1/admin/news/${n.id}"); news.again() } }), Glyph.Dots, Colors.dim, 36.dp)
                    }
                }
            }
        }
    }
}

@Composable
fun TagScreen(session: SocialSession, tag: String) {
    val pages = session.pages<Item>("tag-$tag") { next ->
        val r = session.api.get("/v1/feed/tag/${SocialApi.q(tag)}" + (next?.let { "?before=$it" } ?: ""))
        r.list("tracks") { Item.Song(Track.from(it)) } to if (r.isNull("next")) null else r.optLong("next")
    }
    Page("#$tag", session) { FeedList(session, pages, "tag-$tag") { Empty(Glyph.Tag, "Nothing with #$tag yet", "Write it in a song's description and it shows up here.") } }
}

@Composable
fun FeaturedPage(session: SocialSession) {
    val pages = session.pages<Item>("featured") { next ->
        val r = session.api.get("/v1/feed/featured" + (next?.let { "?before=$it" } ?: ""))
        r.list("tracks") { Item.Song(Track.from(it)) } to if (r.isNull("next")) null else r.optLong("next")
    }
    Page("Featured", session, "Picked by the team") { FeedList(session, pages, "featured") { Empty(Glyph.Award, "Nothing featured yet", "The team picks songs worth everyone's time. They'll be here.") } }
}

// A song's page --------------------------------------------------------------

@Composable
fun TrackPage(session: SocialSession, id: String) {
    val load = session.load("track-$id") { session.fresh(session.api.track(id)) }
    val talk = rememberComments(session, "/v1/tracks/$id/comments")
    val t = load.value
    Page(if (t?.isPhoto == true) "Photo" else "Song", session, actions = {
        if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("track", id) }, tint = Colors.warn)
        if (t != null) IconButton(Glyph.Share, "Share", { session.share(t) })
    }) {
        if (t == null) Ready(load, big = true) {}
        else {
            val mine = session.isMe(t.artist)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = talk.list) {
                if (t.status != "live") item { Notice(if (t.status == "hidden") "Hidden until the team has decided about it" else "This one isn't out yet") }
                if (t.asksYou) item { Box(Modifier.padding(vertical = 10.dp)) { AskedOn(session, t, song = false) { load.again() } } }
                item { SongCard(t, session, whole = true) }
                t.collabId?.let { project ->
                    item { Lead(Glyph.Handshake, if (mine) "Manage collaboration" else "Collaborate on this song") { session.open(Route.CollabPage(project)) } }
                }
                if (mine && t.canLinkProject) item {
                    if (t.collabId == null) Lead(Glyph.Mic, "Link a Studio project") {
                        session.projectLinks(t) { load.again() }
                    } else TextAction("Unlink project", {
                        session.ask("Remove the project link?", "This removes the button from this post. The project and its members stay. Manage join requests in the collaboration.", "Unlink") {
                            session.call {
                                session.api.patch("/v1/tracks/$id", "collabId" to org.json.JSONObject.NULL)
                                load.again()
                            }
                        }
                    })
                }
                if (t.battleId != null) item { Lead(Glyph.Battle, "Hear the battle it's from") { session.open(Route.BattlePage(t.battleId)) } }
                if (t.contestId != null) item { Lead(Glyph.Trophy, "See the contest it's in") { session.open(Route.ContestPage(t.contestId)) } }
                if (mine && t.judged != null && !t.isPhoto && !t.battleOnly) item { JudgedCard(session, t) }
                if ((mine || t.feats.any { session.isMe(it) }) && !t.isPhoto && !t.battleOnly && t.status == "live") item { ListenedCard(session, t.id) }
                if (t.lyrics.isNotBlank()) item { LyricsCard(t.lyrics) }
                if (!t.isPhoto && !t.battleOnly && t.status == "live") item { MusicCard(session, t) }
                comments(talk, session, artist = t.artist, pinned = t.pinnedComment)
                if (!t.isPhoto && !t.battleOnly && t.status == "live") item { GoesWith(session, t.id) }
            }
            CommentBar(talk, session, if (mine) "Say something to your listeners" else "Write to ${t.artist.label}") { session.commented(t, 1) }
        }
    }
}

@Composable
private fun Notice(text: String) = Text(text, style = Type.small.copy(color = Colors.ink), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(Colors.warn).padding(10.dp))

@Composable
private fun Lead(g: Glyph, text: String, onClick: () -> Unit) {
    Box(Modifier.padding(top = 10.dp)) { Panel(onClick = onClick) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(g, Colors.warn, 20.dp); Spacer(Modifier.width(12.dp)); Text(text, style = Type.title, modifier = Modifier.weight(1f)); Icon(Glyph.Right, Colors.dim, 18.dp) } } }
}

/** For the artist alone: how far judging has come. */
@Composable
private fun JudgedCard(session: SocialSession, t: Track) {
    val j = t.judged ?: return
    Box(Modifier.padding(top = 10.dp)) {
        Panel(onClick = { session.open(Route.FeedbackPage(t.id)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Gem, Colors.on, 22.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (j.count == 0) "Judges are on their way" else "${count(j.count, "judge")} heard it", style = Type.title)
                    Text(
                        if (j.count - j.feedbackOnly < j.guaranteed) "New songs get priority for their first ${j.guaranteed} free reviews while judges are available." else if (j.bonusLeft > 0) "${j.bonusLeft} more on the way" else "Only you see this. Judges stay hidden.",
                        style = Type.small,
                    )
                }
                if (j.rating != null) Text("%.1f".format(j.rating), style = Type.h1.copy(color = Colors.warn))
            }
            if (j.feedbackOnly > 0) Text("${count(j.feedbackOnly, "extra review")} for you alone, not in your score", style = Type.small)
            if (j.count - j.feedbackOnly < j.guaranteed) Bar((j.count - j.feedbackOnly).toFloat() / j.guaranteed, color = Colors.on)
        }
    }
}

@Composable
private fun LyricsCard(lyrics: String) {
    var all by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.padding(top = 10.dp)) {
        Panel(onClick = { all = !all }) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Lyrics, Colors.dim, 18.dp); Spacer(Modifier.width(9.dp)); Text("Lyrics", style = Type.title, modifier = Modifier.weight(1f)); Icon(if (all) Glyph.Up else Glyph.Down, Colors.dim, 18.dp) }
            Text(lyrics, style = Type.body.copy(lineHeight = 24.sp), maxLines = if (all) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Comments -------------------------------------------------------------------

/** Comments under a song or a battle, and what is being written. */
class Comments(val path: String, val load: Load<List<Comment>>, val list: LazyListState) {
    var text by mutableStateOf("")
    var replyTo by mutableStateOf<Comment?>(null)
    var sending by mutableStateOf(false)
}

@Composable
fun rememberComments(session: SocialSession, path: String): Comments {
    val load = session.load(path) { session.api.comments(path) }
    val list = rememberLazyListState()
    return remember(path) { Comments(path, load, list) }
}

fun LazyListScope.comments(c: Comments, session: SocialSession, artist: Person?, pinned: String?) {
    val all = c.load.value
    item { Section(if (all.isNullOrEmpty()) "Comments" else "Comments  ${all.size}") }
    if (all == null) { item { Ready(c.load) {} }; return }
    if (all.isEmpty()) { item { Text("Nobody has said anything yet.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }; return }
    val roots = all.filter { it.parentId == null || all.none { p -> p.id == it.parentId } }.sortedByDescending { if (it.id == pinned) Long.MAX_VALUE else it.at }
    for (root in roots) {
        item(key = root.id) { CommentRow(root, c, session, artist, root.id == pinned) }
        items(all.filter { it.parentId == root.id }.sortedBy { it.at }, key = { it.id }) { Row { Spacer(Modifier.width(44.dp)); CommentRow(it, c, session, artist, false) } }
    }
    item { Spacer(Modifier.height(20.dp)) }
}

@Composable
private fun CommentRow(x: Comment, c: Comments, session: SocialSession, artist: Person?, pinned: Boolean) {
    var liked by remember(x.id, x.youLiked) { mutableStateOf(x.youLiked) }
    val likes = x.likes + (if (liked) 1 else 0) - (if (x.youLiked) 1 else 0)
    val yours = session.isMe(artist)
    val reload = { c.load.again() }
    if (x.author?.id == "system_barvis") {
        Column(Modifier.padding(16.dp)) {
            Name(x.author)
            Text(x.body, style = Type.small)
            if (yours) TextAction("Remove", { session.call { session.api.delete("/v1/comments/${x.id}"); reload() } })
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
        if (x.author != null) Face(x.author, 38.dp) { session.open(Route.ProfilePage(x.author.handle)) }
        else Box(Modifier.size(38.dp).clip(CircleShape).background(Gold), contentAlignment = Alignment.Center) { Icon(Glyph.Gem, Colors.ink, 19.dp) }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (x.author != null && artist != null && x.author.handle == artist.handle) Text(x.author.label, style = Type.small.copy(color = Colors.ink, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).clip(PillShape).background(Colors.accent).padding(horizontal = 9.dp, vertical = 1.dp))
                else if (x.author != null) Name(x.author, Modifier.weight(1f, fill = false), Type.small.copy(color = Colors.text, fontWeight = FontWeight.SemiBold))
                else Text(earName(x.rank) ?: "A judge", style = Type.small.copy(color = Colors.warn, fontWeight = FontWeight.SemiBold))
                Text("  ${ago(x.at)}", style = Type.tiny)
                if (pinned) { Spacer(Modifier.width(6.dp)); Icon(Glyph.Pin, Colors.dim, 13.dp) }
            }
            if (x.bars != null && x.delivery != null && x.impression != null) Text("Bars ${word(x.bars)}  ·  Delivery ${word(x.delivery)}  ·  Impression ${word(x.impression)}", style = Type.tiny.copy(color = Colors.warn), modifier = Modifier.padding(top = 2.dp))
            if (x.body.isNotBlank()) Words(x.body, session, Modifier.padding(top = 2.dp))
            if (session.signedIn) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reply", style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(PillShape).clickable { c.replyTo = x }.padding(vertical = 8.dp).padding(end = 16.dp))
                if (x.artistLiked && artist != null) { Face(artist, 18.dp); Icon(Glyph.HeartFilled, Colors.red, 11.dp); Spacer(Modifier.width(10.dp)) }
                if (yours && x.fromJudge && x.mark == 0) {
                    TextAction("Helpful", { session.mark(x.id, true, reload) }, color = Colors.on)
                    TextAction("Generic", { session.mark(x.id, false, reload) }, color = Colors.dim)
                } else if (yours && x.fromJudge) Text(if (x.mark > 0) "You found it helpful" else "You found it generic", style = Type.tiny)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = session.signedIn) { liked = !liked; session.call { session.api.set("/v1/comments/${x.id}/like", liked) } }.padding(horizontal = 9.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(if (liked) Glyph.HeartFilled else Glyph.Heart, if (liked) Colors.red else Colors.dim, 18.dp)
                if (likes > 0) Text(compact(likes), style = Type.tiny)
            }
            if (session.signedIn) MoreMenu(buildList {
                if (yours && x.parentId == null) add((if (pinned) "Unpin" else "Pin to the top") to { session.call { session.api.set("/v1/comments/${x.id}/pin", !pinned); reload(); session.message = if (pinned) "Unpinned" else "Pinned" } })
                if (!session.isMe(x.author)) add("Report" to { session.report("comment", x.id) })
                if (yours || session.isMe(x.author)) add("!Delete" to { session.call { session.api.delete("/v1/comments/${x.id}"); reload() } })
                if (session.me?.isTeam == true && !session.isMe(x.author)) add("Team tools" to { session.teamTools("comment", x.id, reload) })
            }, Glyph.Dots, Colors.dim, 34.dp)
        }
    }
}

/** Whether a judge's words were worth something. The judge earns a credit for helping. */
fun SocialSession.mark(comment: String, helpful: Boolean, then: () -> Unit) = call { api.post("/v1/comments/$comment/mark", "helpful" to helpful); then() }

@Composable
fun CommentBar(c: Comments, session: SocialSession, placeholder: String, sent: () -> Unit) {
    if (!session.signedIn) return
    c.replyTo?.let { r ->
        Row(Modifier.fillMaxWidth().background(Colors.panel).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Reply, Colors.dim, 16.dp)
            Text("  Replying to ${r.author?.label ?: "a judge"}", style = Type.small, modifier = Modifier.weight(1f))
            IconButton(Glyph.Close, "Not a reply", { c.replyTo = null }, tint = Colors.dim, size = 40.dp, icon = 16.dp)
        }
    }
    InputBar(c.text, { c.text = it }, placeholder, {
        val body = c.text.trim()
        val parent = c.replyTo
        c.sending = true
        session.scope.launch {
            try {
                session.api.post(c.path, "body" to body, "parentId" to (parent?.parentId ?: parent?.id))
                c.text = ""
                c.replyTo = null
                sent()
                c.load.again()
            } catch (e: IOException) { session.message = e.message } finally { c.sending = false }
        }
    }, enabled = !c.sending, maxLength = 1000)
}

@Composable
fun LikersPage(session: SocialSession, id: String) {
    val people = session.load("likers-$id") { session.api.get("/v1/tracks/$id/likes").list("users") { Person.from(it) } }
    Page("Likes", session) {
        LazyColumn(Modifier.fillMaxSize()) {
            val list = people.value
            if (list == null) item { Ready(people) {} } else if (list.isEmpty()) item { Empty(Glyph.Like, "No likes yet", "They'll show up here.") } else items(list, key = { it.handle }) { PersonRow(it, session) }
        }
    }
}

// A song's numbers -----------------------------------------------------------

private val SOURCES = listOf("organic" to "Feed, charts and pages", "link" to "Shared links", "push" to "While it was in Hot", "crew" to "Crew push", "boost" to "Boosts", "radio" to "Deivox Radio", "spotlight" to "Discover spotlight", "again" to "Played again", "own" to "You")

@Composable
fun StatsPage(session: SocialSession, id: String) {
    val load = session.load("stats-$id") { session.api.stats(id) }
    Page("Numbers", session, load.value?.track?.title) {
        Ready(load) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((n, label) in listOf(s.track.plays to "plays", s.listeners to "listeners", s.track.likes to "likes", s.track.comments to "comments")) Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Colors.panel).padding(vertical = 13.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    ) { Text(compact(n), style = Type.h2); Text(label, style = Type.tiny) }
                }
                Panel {
                    PlaysByDay(s.days)
                    Text("Every listen of five seconds counts, yours too. Charts count each listener once a day, and never your own.", style = Type.small)
                }
                if (s.nextMilestone != null) Panel {
                    Text("${compact(s.nextMilestone - s.track.plays)} more to reach ${"%,d".format(s.nextMilestone)} plays", style = Type.title)
                    Bar(s.track.plays.toFloat() / s.nextMilestone, color = Colors.warn, height = 7.dp)
                }
                val from = SOURCES.mapNotNull { (k, label) -> s.sources[k]?.takeIf { it > 0 }?.let { label to it } }.sortedByDescending { it.second }
                if (from.isNotEmpty()) Panel {
                    Text("Where people heard it", style = Type.title)
                    val most = from.maxOf { it.second }
                    for ((label, n) in from) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row { Text(label, style = Type.small.copy(color = Colors.text), modifier = Modifier.weight(1f)); Text(compact(n), style = Type.small.copy(color = Colors.text, fontFeatureSettings = "tnum")) }
                        Bar(n.toFloat() / most, height = 7.dp)
                    }
                }
                if (s.judged > 0) Panel(onClick = { session.open(Route.FeedbackPage(id)) }) {
                    Text("What ${count(s.judged, "judge")} thought", style = Type.title)
                    for ((label, v) in listOf("Bars" to s.bars, "Delivery" to s.delivery, "Impression" to s.impression)) if (v != null) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row { Text(label, style = Type.small.copy(color = Colors.text), modifier = Modifier.weight(1f)); Text("${word(Math.round(v).toInt())}  %.1f".format(v), style = Type.small.copy(color = Colors.text, fontFeatureSettings = "tnum")) }
                        Bar(v.toFloat() / 10, color = Colors.warn, height = 7.dp)
                    }
                    Text("Read what they said", style = Type.title.copy(color = Colors.accent, fontSize = 14.sp))
                }
            }
        }
    }
}

/** Plays a day for the last two weeks. A tap on a day says its number; without one it is the best day's. */
@Composable
internal fun PlaysByDay(days: List<Pair<String, Int>>, title: String = "Plays by day", none: String = "Nothing in the last two weeks.") {
    val best = days.maxByOrNull { it.second }
    if (best == null || best.second == 0) { Text(title, style = Type.title); Text(none, style = Type.small); return }
    var picked by remember { mutableStateOf<Int?>(null) }
    val shown = picked?.let { days.getOrNull(it) } ?: best
    fun name(d: String) = runCatching { java.time.LocalDate.parse(d).format(java.time.format.DateTimeFormatter.ofPattern("d MMM")) }.getOrDefault(d)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Type.title, modifier = Modifier.weight(1f))
        Text((if (picked == null) "Best: " else "") + "${name(shown.first)}, ${count(shown.second, "play")}", style = Type.small.copy(color = Colors.text))
    }
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).pointerInput(days) { detectTapGestures { p -> picked = (p.x / size.width * days.size).toInt().coerceIn(0, days.size - 1).takeIf { it != picked } } }
            .semantics { contentDescription = "Plays by day. Best day ${name(best.first)} with ${best.second}" },
    ) {
        val step = size.width / days.size
        val gap = 2.dp.toPx()
        val round = CornerRadius(minOf(4.dp.toPx(), (step - gap) / 2))
        days.forEachIndexed { i, (_, n) ->
            val h = (size.height - 1.dp.toPx()) * n / best.second
            if (n > 0) drawPath(
                Path().apply { addRoundRect(RoundRect(Rect(i * step + gap / 2, size.height - 1.dp.toPx() - h.coerceAtLeast(3f), (i + 1) * step - gap / 2, size.height - 1.dp.toPx()), topLeft = round, topRight = round)) },
                if (picked == null || picked == i) Colors.accent else Colors.accent.copy(alpha = 0.4f),
            )
        }
        drawLine(Colors.up, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
    Row { Text(name(days.first().first), style = Type.tiny, modifier = Modifier.weight(1f)); Text(name(days.last().first), style = Type.tiny) }
}

@Composable
fun EditTrackPage(session: SocialSession, id: String) {
    val load = session.load("edit-$id") { session.api.track(id).let { it to if (it.isPhoto) SongDetails() else session.api.music(id).own } }
    Page("Edit", session, close = true) {
        Ready(load) { (t, said) ->
            var title by rememberSaveable { mutableStateOf(t.title) }
            var about by rememberSaveable { mutableStateOf(t.description) }
            var lyrics by rememberSaveable { mutableStateOf(t.lyrics) }
            var kind by remember { mutableStateOf(SongKind.of(t).copy(details = said)) }
            var explicit by rememberSaveable { mutableStateOf(t.explicit) }
            var cover by remember { mutableStateOf<ByteArray?>(null) }
            var who by remember { mutableStateOf(OnSong.of(t)) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!t.isPhoto) {
                    PicturePick(session, Frame.Cover, cover, now = t.cover, seed = t.id, label = "Change the cover", modifier = Modifier.align(Alignment.CenterHorizontally).size(200.dp)) { cover = it }
                    Labeled("Name", title, { title = it }, maxLength = 80, capitals = true)
                }
                Labeled("About it", about, { about = it }, "#tags and @names work here", maxLength = 1000, lines = 3)
                if (!t.isPhoto) {
                    Labeled("Lyrics", lyrics, { lyrics = it }, maxLength = 6000, lines = 5)
                    SongKinds(session, kind) { kind = it }
                    SwitchRow("Rough words in it", explicit, about = "Marks it with an E") { explicit = it }
                }
                WhoElse(session, who) { who = it }
                Push("Save", {
                    session.call {
                        session.fresh(Track.from(session.api.patch("/v1/tracks/$id", "feats" to who.handles, "guests" to who.guests, "title" to if (t.isPhoto) null else title.trim(), "description" to about.trim(), "lyrics" to if (t.isPhoto) null else lyrics, "sound" to if (t.isPhoto) null else kind.sound, "writing" to if (t.isPhoto) null else kind.writing, "goingFor" to if (t.isPhoto) null else kind.goingFor.trim(), "barvis" to if (t.isPhoto) null else kind.barvis, "music" to kind.details.json(), "explicit" to explicit).getJSONObject("track")))
                        cover?.let { session.api.picture("/v1/tracks/$id/cover", it) }
                        for (k in listOf("edit", "music", "related", "barvis")) session.forgetKept("$k-$id")
                        session.back()
                        session.message = "Saved"
                    }
                }, Modifier.fillMaxWidth(), enabled = t.isPhoto || title.isNotBlank())
            }
        }
    }
}

@Composable
fun GenrePick(value: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Genre", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
        Chips(GENRES.map { it.second }, GENRES.indexOfFirst { it.first == value }, { onPick(if (GENRES[it].first == value) "" else GENRES[it].first) }, inset = 0.dp)
    }
}

/** What a mark out of ten says in words. */
fun word(n: Int): String = when {
    n <= 2 -> "Weak"
    n <= 4 -> "Rough"
    n == 5 -> "Okay"
    n == 6 -> "Decent"
    n == 7 -> "Solid"
    n == 8 -> "Strong"
    n == 9 -> "Fire"
    else -> "Perfect"
}
