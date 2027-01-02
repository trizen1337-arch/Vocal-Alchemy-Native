package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.ui.Colors

// People's pages, your own first, and changing yours.

private val LINK_NAMES = linkedMapOf("instagram" to "Instagram", "youtube" to "YouTube", "spotify" to "Spotify", "soundcloud" to "SoundCloud", "tiktok" to "TikTok", "apple" to "Apple Music", "site" to "Website")

@Composable
fun MyPage(session: SocialSession) {
    val load = session.load("me") { Profile.from(session.api.me().getJSONObject("user")).also { session.me = it } }
    val p = session.me ?: load.value
    if (p == null) return Column(Modifier.statusBarsPadding()) { Ready(load, big = true) {} }
    PersonPage(session, p, mine = true, busy = load.busy, again = { load.again() }) {
        Row(Modifier.clip(PillShape).background(Color.Black.copy(alpha = 0.45f)).clickable { session.open(Route.CareerPage) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Gem, Colors.warn, 16.dp); Text("  ${compact(p.credits)}", style = Type.title.copy(color = Colors.warn, fontSize = 14.sp))
        }
        if (p.isTeam) IconButton(Glyph.Shield, "The team", { session.open(Route.Team) }, tint = Colors.warn, back = Color.Black.copy(alpha = 0.45f), badge = p.waiting)
        MoreMenu(buildList {
            add("Settings" to { session.open(Route.Settings) })
            add("Your crews" to { session.open(Route.Crews) })
            add("Collabs" to { session.open(Route.Collabs()) })
            add("Statistics" to { session.open(Route.MyStats) })
            add("What judges said" to { session.open(Route.FeedbackPage()) })
            if (p.canReview) add("Team reviews" to { session.open(Route.ReviewQueue) })
        }, back = Color.Black.copy(alpha = 0.45f))
    }
}

@Composable
fun ProfilePage(session: SocialSession, handle: String) {
    if (handle.equals(session.me?.handle, ignoreCase = true)) return MyPageAsRoute(session)
    val load = session.load("user-$handle") { session.api.profile(handle) }
    LaunchedEffect(session.blockTurn) { if (session.blockTurn > 0) load.again() }
    val p = load.value
    if (p == null) return Page("@$handle", session) { Ready(load, big = true) {} }
    if (p.person.id == "system_barvis") return Page("@BARVIS", session, subtitle = "Official Deivox assistant") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Name(p.person)
            Text(p.bio, style = Type.body)
            Push("News", { session.select(Tab.Feed); session.selectFeedSection(3) })
            TextAction("Block", {
                session.ask("Block @BARVIS?", "Hide BARVIS messages, greetings and posts.", "Block") {
                    session.block(handle, true)
                    session.back()
                }
            })
        }
    }
    PersonPage(session, p, mine = false, busy = load.busy, again = { load.again() }, back = { session.back() }) {
        if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("user", p.person.id) }, tint = Colors.warn, back = Color.Black.copy(alpha = 0.45f))
        MoreMenu(session.personMenu(p), back = Color.Black.copy(alpha = 0.45f))
    }
}

/** Your own page, come to by a tap on your name somewhere. */
@Composable
private fun MyPageAsRoute(session: SocialSession) {
    val p = session.me ?: return
    PersonPage(session, p, mine = true, busy = false, again = { session.refreshMe() }, back = { session.back() }) {}
}

@Composable
private fun PersonPage(session: SocialSession, p: Profile, mine: Boolean, busy: Boolean, again: () -> Unit, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableIntStateOf(0) }
    val songs = session.load("songs-${p.handle}") { session.api.userTracks(p.handle) }
    LaunchedEffect(session.posted.size) { if (session.posted.isNotEmpty() && mine) songs.again() }
    val tabs = if (mine && !session.listener) listOf("Songs", "Battles", "Playlists", "Not posted") else listOf("Songs", "Battles", "Playlists")
    Pull(busy, { again(); songs.again() }) {
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { Head(session, p, mine, back, actions) }
            if (mine || (p.publicProfileUrl != null && !p.youBlocked)) item {
                MenuRow("Share artist profile", Glyph.Share) { session.shareProfile(p) }
            }
            item {
                Tiles {
                    Tile(compact(p.tracks), "songs", Glyph.Music, Color(0xFF9E8CFF))
                    Tile(compact(p.plays), "plays", Glyph.Play, Colors.warn, onClick = if (mine) ({ session.open(Route.MyStats) }) else null)
                    Tile(if (p.battles > 0) "${p.wins}–${p.losses}" else "0", if (p.battles > 0) "won, lost" else "battles", Glyph.Battle, BattleColor, onClick = { tab = 1 })
                    Tile(compact(p.person.judged), "judged", Glyph.Gem, Colors.on, onClick = if (mine) ({ session.open(Route.Judge) }) else null)
                    Tile(compact(p.person.respect), "respect", Glyph.Heart, Color(0xFFEE6BB0))
                    Tile(compact(p.person.crowns), "crowns", Glyph.Crown, Colors.warn, onClick = if (mine) ({ session.open(Route.CareerPage) }) else null)
                    if (p.contestWins > 0) Tile("${p.contestWins}", if (p.contestWins == 1) "contest win" else "contest wins", Glyph.Trophy, Colors.warn)
                    if (p.featured > 0) Tile("${p.featured}", "featured", Glyph.Award, Colors.warn)
                    Tile(day(p.since, "MMM yyyy"), "here since", Glyph.Calendar, FeatColor)
                }
            }
            if (p.bio.isNotBlank()) item { Words(p.bio, session, Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 14.dp), Type.body.copy(textAlign = TextAlign.Center)) }
            if (p.links.isNotEmpty()) item { LinksRow(p.links) }
            item { Tabs(tabs, tab, { tab = it }, Modifier.padding(top = 10.dp)) }
            when (tab) {
                0 -> { songTab(session, p, songs, mine, order) { order = it }; if (p.tracks > 0) item { SoundsLike(session, p.handle) } }
                1 -> item { UserBattles(session, p, mine) }
                2 -> item { UserPlaylists(session, p, mine) }
                else -> item { NotPosted(session) }
            }
        }
    }
}

/** The banner with who it is over it: picture, name, place, crew, and what can be done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Head(session: SocialSession, p: Profile, mine: Boolean, back: (() -> Unit)?, actions: @Composable RowScope.() -> Unit) {
    val (a, b) = coverColors(p.handle)
    Box(Modifier.fillMaxWidth()) {
        Picture(p.banner, Modifier.matchParentSize().background(Brush.linearGradient(listOf(a.copy(alpha = 0.55f), Colors.bg, b.copy(alpha = 0.35f)))))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent, 1f to Colors.bg)))
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (back != null) IconButton(Glyph.Back, "Back", back, back = Color.Black.copy(alpha = 0.45f))
                if (mine) IconButton(Glyph.Chart, "Statistics", { session.open(Route.MyStats) }, back = Color.Black.copy(alpha = 0.45f))
                Text("@${p.handle}", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
                actions()
            }
            Spacer(Modifier.height(74.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
                // A member's wave stands out around the picture, and needs the room.
                // So does a title.
                Box(if (p.person.title?.yearly == true) Modifier.padding(start = 14.dp, end = 18.dp, bottom = 18.dp) else if (p.person.title != null) Modifier.padding(start = 10.dp, end = 14.dp, bottom = 14.dp) else if (p.person.member) Modifier.padding(start = 4.dp, end = 8.dp, bottom = 6.dp) else Modifier) {
                    Face(if (mine) p.person.copy(online = false) else p.person, 100.dp, ring = Colors.accent, onClick = if (mine) ({ session.open(Route.EditProfile) }) else null)
                    if (p.crew != null && p.person.title == null) Emblem(p.crew.picture, p.crew.name, 34.dp, Modifier.align(Alignment.TopEnd).clip(CircleShape).clickable { session.open(Route.CrewPage(p.crew.slug)) })
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (p.city.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Place, Colors.text, 13.dp); Text(" ${p.city}", style = Type.small.copy(color = Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Name(p.person, style = Type.h1)
                    if (p.person.staff != null) Standing(p.person)
                    TitleTags(p.tags)
                    if (p.crew != null) Row(Modifier.clickable { session.open(Route.CrewPage(p.crew.slug)) }, verticalAlignment = Alignment.CenterVertically) {
                        if (p.person.title != null) { Emblem(p.crew.picture, p.crew.name, 22.dp); Spacer(Modifier.width(6.dp)) }
                        Text(p.crew.name, style = Type.small.copy(color = Colors.warn, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (p.crew.hiring) { Spacer(Modifier.width(7.dp)); Tag("Hiring", Color(0xFFBE93FF), Glyph.Group) }
                    } else if (p.person.rookie) Text("New here", style = Type.small.copy(color = Colors.green))
                }
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Row {
                    // With you in it from the moment you tap Follow.
                    val you = if (mine) 0 else (if (session.following(p.person.copy(youFollow = p.youFollow)) == true) 1 else 0) - (if (p.youFollow) 1 else 0)
                    for ((n, label, followers) in listOf(Triple(p.person.followers + you, "followers", true), Triple(p.following, "following", false))) Column(
                        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).clickable { session.open(Route.Follows(p.handle, followers)) }.padding(end = 22.dp, top = 2.dp, bottom = 2.dp),
                    ) { Text(compact(n), style = Type.stat); Text(label, style = Type.small) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (mine) {
                        IconButton(Glyph.Edit, "Edit your page", { session.open(Route.EditProfile) }, back = Colors.up, size = 44.dp, icon = 19.dp)
                        Spacer(Modifier.width(8.dp))
                        IconButton(Glyph.Bell, "Activity", { session.open(Route.Activity) }, back = Colors.up, badge = session.unreadActivity, size = 44.dp)
                        Spacer(Modifier.width(8.dp))
                        IconButton(Glyph.Chat, "Chats", { session.open(Route.Chats) }, back = Colors.up, badge = session.unreadChats, size = 44.dp)
                    } else {
                        val following = session.following(p.person.copy(youFollow = p.youFollow)) == true
                        IconButton(Glyph.Battle, "Call to battle", { session.open(Route.GetVerse(Goal.CallOut(p.handle))) }, back = Colors.up, tint = Color(0xFFFF8A8F), size = 44.dp)
                        Spacer(Modifier.width(8.dp))
                        IconButton(Glyph.Chat, "Message", { session.open(Route.Chat(p.handle)) }, back = Colors.up, size = 44.dp)
                        Spacer(Modifier.width(8.dp))
                        FollowButton(following, height = 44.dp) { session.follow(p.person, !following) }
                    }
                }
            }
            if (p.followsYou && !mine) Text("Follows you", style = Type.tiny, modifier = Modifier.padding(start = 16.dp, bottom = 10.dp))
            if (p.youBlocked) Text("You blocked them. Neither of you sees the other anywhere else.", style = Type.small.copy(color = Colors.warn), modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun LinksRow(links: List<Link>) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (l in links) Row(Modifier.clip(PillShape).background(Colors.raised).clickable { openLink(context, l.url) }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Link, Colors.on, 14.dp); Text("  ${LINK_NAMES[l.kind] ?: l.kind}", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.SemiBold)) } }
    }
}

private fun LazyListScope.songTab(session: SocialSession, p: Profile, songs: Load<List<Track>>, mine: Boolean, order: Int, onOrder: (Int) -> Unit) {
    val all = songs.value?.filter { it.id !in session.gone }
    if (all == null) { item { Ready(songs) {} }; return }
    if (all.isEmpty()) {
        item { if (mine && session.listener) Empty(Glyph.Heart, "Songs you like are under Radio", "Your page shows who you are and who you follow.", "Songs you like") { session.open(Route.Liked) } else if (mine) Empty(Glyph.Music, "Nothing posted yet", "Export a mix in the studio, or pick a file from any app.", "Post a song") { session.open(Route.Post()) } else Empty(Glyph.Music, "Nothing posted yet", "${p.person.label} hasn't put anything up.") }
        return
    }
    p.pinned?.let { pin -> item { Column(Modifier.padding(top = 8.dp)) { Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Pin, Colors.warn, 13.dp); Text("  At the top", style = Type.tiny.copy(color = Colors.warn)) }; SongRow(pin, session, all, trail = { SongEnd(pin, session) }) } } }
    if (all.size > 3) item { Chips(listOf("Newest", "Most played", "Most liked"), order, onOrder, Modifier.padding(vertical = 10.dp)) } else item { Spacer(Modifier.height(8.dp)) }
    val sorted = when (order) { 1 -> all.sortedByDescending { it.plays }; 2 -> all.sortedByDescending { it.likes }; else -> all }.filter { it.id != p.pinned?.id }
    items(sorted, key = { it.id }) { t -> SongRow(t, session, sorted, about = if (t.status != "live") (if (t.status == "hidden") "Hidden while someone looks at a report" else "Not out") else if (t.battleOnly) "Battle verse  ·  ${ago(t.at)}" else "${count(t.plays, "play")}  ·  ${ago(t.at)}", trail = { SongEnd(t, session) }) }
}

@Composable
private fun SongEnd(t: Track, session: SocialSession) {
    val now = session.now(t)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (now.youLiked) Glyph.LikeFilled else Glyph.Like, if (now.youLiked) Colors.accent else Colors.dim, 16.dp)
        Text(" ${compact(now.likes)}", style = Type.small)
        MoreMenu(session.trackMenu(t), Glyph.Dots, Colors.dim, 38.dp)
    }
}

@Composable
private fun UserBattles(session: SocialSession, p: Profile, mine: Boolean) {
    val load = session.load("battles-of-${p.handle}") { session.api.userBattles(p.handle) }
    Ready(load) { list ->
        Column {
            if (list.isEmpty()) Empty(Glyph.Battle, "No battles yet", if (mine) "Call someone out from their page, or open one to anyone." else "Be the first to call ${p.person.label} out.", if (mine) "Start a battle" else "Call to battle") { session.open(Route.GetVerse(Goal.CallOut(if (mine) null else p.handle))) }
            for (b in list) BattleRow(b, session)
        }
    }
}

@Composable
private fun UserPlaylists(session: SocialSession, p: Profile, mine: Boolean) {
    val load = session.load("lists-of-${p.handle}") { if (mine) session.api.myPlaylists() else session.api.userPlaylists(p.handle) }
    Ready(load) { list ->
        Column(Modifier.padding(top = 6.dp)) {
            if (mine) MenuRow("New playlist", Glyph.Plus) { session.newPlaylist() }
            if (list.isEmpty() && !mine) Empty(Glyph.List, "No playlists", "${p.person.label} hasn't made one yet.")
            for (x in list) PlaylistRow(x) { session.open(Route.PlaylistPage(x.id)) }
        }
    }
}

/** Mixes that are on the phone and nowhere else. */
@Composable
private fun NotPosted(session: SocialSession) {
    val mixes = rememberMixes(session)
    Column(Modifier.padding(top = 6.dp)) {
        if (mixes == null) Waiting(3)
        else if (mixes.isEmpty()) Empty(Glyph.Mic, "No mixes yet", "Export a song in the studio and it waits here until you post it.", "Open the studio") { session.select(Tab.Studio) }
        else {
            Text("Mixes from your studio. Only you have these.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            for (x in mixes.take(40)) MixRow(x) { session.open(Route.Post(x)) }
        }
    }
}

@Composable
fun FollowsPage(session: SocialSession, handle: String, start: Boolean) {
    var followers by rememberSaveable { mutableStateOf(start) }
    val load = session.load("follows-$handle-$followers") { session.api.follows(handle, followers) }
    Page("@$handle", session) {
        Tabs(listOf("Followers", "Following"), if (followers) 0 else 1, { followers = it == 0 })
        LazyColumn(Modifier.fillMaxSize()) {
            val list = load.value
            if (list == null) item { Ready(load) {} }
            else if (list.isEmpty()) item { Empty(Glyph.Person, if (followers) "No followers yet" else "Not following anyone", if (followers) "Judging and battling is how people find you." else "Find artists in Discover.") }
            else items(list, key = { it.handle }) { PersonRow(it, session) }
        }
    }
}

// Changing your page ---------------------------------------------------------

@Composable
fun EditProfilePage(session: SocialSession) {
    val p = session.me ?: return
    var name by rememberSaveable { mutableStateOf(p.person.displayName) }
    var bio by rememberSaveable { mutableStateOf(p.bio) }
    var city by rememberSaveable { mutableStateOf(p.city) }
    val links = remember { androidx.compose.runtime.mutableStateMapOf<String, String>().apply { p.links.forEach { put(it.kind, it.url) } } }
    var adding by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val savePicture: suspend (String, ByteArray) -> Unit = { path, bytes ->
        session.me = Profile.from(session.api.picture(path, bytes).getJSONObject("user"))
        session.message = "Changed"
    }
    Page("Your page", session, close = true, actions = {
        TextAction(if (saving) "Saving" else "Save", {
            if (!saving && name.isNotBlank()) {
                saving = true
                session.call {
                    try {
                        val list = org.json.JSONArray(links.filterValues { it.isNotBlank() }.map { (k, v) -> org.json.JSONObject().put("kind", k).put("url", v.trim()) })
                        session.api.patch("/v1/me", "displayName" to name.trim(), "bio" to bio.trim(), "city" to city.trim(), "links" to list)
                        session.me = Profile.from(session.api.me().getJSONObject("user"))
                        session.back()
                        session.message = "Saved"
                    } finally { saving = false }
                }
            }
        })
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.fillMaxWidth().height(200.dp)) {
                PicturePick(session, Frame.Banner, null, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(144.dp), now = p.banner, label = "Banner", save = { savePicture("/v1/me/banner", it) })
                Box(Modifier.align(Alignment.BottomCenter).size(112.dp).clip(CircleShape).background(Colors.bg).padding(5.dp)) { PicturePick(session, Frame.Face, null, Modifier.fillMaxSize(), now = p.person.avatar, label = "Picture", save = { savePicture("/v1/me/avatar", it) }) }
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Labeled("Artist name", name, { name = it }, maxLength = 40, capitals = true)
                Labeled("Motto", bio, { bio = it }, "What should people know?", maxLength = 300, lines = 2)
                Labeled("Where you're from", city, { city = it }, "City or hood", maxLength = 40, capitals = true)
                Text("Links", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
                for ((kind, label) in LINK_NAMES) if (links[kind] != null || adding) Input(links[kind] ?: "", { links[kind] = it }, "$label address", maxLength = 200, lead = Glyph.Link)
                if (!adding) Push("Add a link", { adding = true }, look = Look.Quiet, icon = Glyph.Plus, height = 42.dp)
                if (p.person.avatar != null) TextAction("Take my picture off", { session.call { session.api.delete("/v1/me/avatar"); session.refreshMe(); session.message = "It's off" } }, color = Colors.dim)
                if (p.banner != null) TextAction("Take the banner off", { session.call { session.api.delete("/v1/me/banner"); session.refreshMe(); session.message = "It's off" } }, color = Colors.dim)
            }
        }
    }
}
