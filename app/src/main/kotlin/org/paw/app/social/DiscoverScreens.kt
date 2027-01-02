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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Finding things: the front page of everything, search, playlists, and the
// steps of someone's career.

@Composable
fun DiscoverScreen(session: SocialSession) {
    val load = session.load("discover") { session.api.discover() }
    val d = load.value
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).clip(PillShape).background(Colors.raised).clickable { session.open(Route.Search()) }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically,
        ) { Icon(Glyph.Search, Colors.dim, 19.dp); Text("   Artists, songs and more", style = Type.body.copy(color = Colors.dim)) }
        Pull(load.busy, { load.again() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                OnAir(session)
                if (d != null) DiscoveryShelves(d, session)
                if (!session.listener) {
                Section("Get recognized")
                val prize = d?.contests?.firstOrNull()
                Lead(Glyph.Trophy, "Contests", Colors.warn, if (prize != null) if (d.contests.size == 1) prize.prize.ifBlank { "1 open" } else "${d.contests.size} open" else null) { session.open(Route.Contests) }
                Lead(Glyph.Calendar, "Beat of the day", Color(0xFFFF6F61), d?.beatDay?.title) { session.open(Route.BeatDayPage) }
                Lead(Glyph.Group, "Crew clash", FeatColor, d?.clashLeader?.let { "$it leads" }) { session.open(Route.Charts("crews")) }
                Lead(Glyph.Chart, "Charts", Colors.accent) { session.open(Route.Charts()) }
                Lead(Glyph.Rocket, "Your career", Colors.on, session.me?.let { count(it.credits, "credit") }) { session.open(Route.CareerPage) }
                }
                Section("Connect")
                if (session.listener) Lead(Glyph.Chart, "Charts", Colors.accent) { session.open(Route.Charts()) }
                Lead(Glyph.Gem, "Judge new music", Colors.warn) { session.open(Route.Judge) }
                Lead(Glyph.Battle, "Battles", BattleColor, d?.let { if (it.liveBattles > 0) "${it.liveBattles} on now" else if (it.openCalls > 0) "${it.openCalls} open" else null }) { session.open(Route.Battles()) }
                if (!session.listener) Lead(Glyph.Handshake, "Collabs", Colors.accent, d?.openCollabs?.takeIf { it > 0 }?.let { "$it open" }) { session.open(Route.Collabs(0)) }
                Lead(Glyph.Chat, "Chats", Color(0xFF45A6F5), d?.online?.takeIf { it > 1 }?.let { "$it online" }, dot = true) { session.open(Route.Chats) }
                Lead(Glyph.Handshake, "Crews", FeatColor) { session.open(Route.Crews) }
                if (!session.listener) Lead(Glyph.Beat, "Beats", Colors.on, d?.beats?.takeIf { it > 0 }?.let { compact(it) }) { session.open(Route.Beats()) }
                if (d == null) Ready(load) {} else {
                    if (d.top.isNotEmpty()) { Section("Top this week", "Charts", Glyph.Fire, Color(0xFFFF9A4D)) { session.open(Route.Charts()) }; Shelf { for (t in d.top) SongTile(t, session, d.top) } }
                    if (d.battles.isNotEmpty()) { Section("Pick a side", "All", Glyph.Battle, BattleColor) { session.open(Route.Battles()) }; for (b in d.battles.take(3)) BattleRow(b, session) }
                    if (d.featured.isNotEmpty()) { Section("Featured", "All", Glyph.Award) { session.open(Route.Featured) }; Shelf { for (t in d.featured) SongTile(t, session, d.featured) } }
                    if (d.playlists.isNotEmpty()) { Section("Playlists", "All", Glyph.List, Colors.accent) { session.open(Route.Playlists(true)) }; Shelf { for (p in d.playlists) PlaylistTile(p, 148.dp) { session.open(Route.PlaylistPage(p.id)) } } }
                    if (d.artistPlaylists.isNotEmpty()) { Section("Artists' playlists", "All", Glyph.Disc, Colors.on) { session.open(Route.Playlists(false)) }; Shelf { for (p in d.artistPlaylists) PlaylistTile(p, 148.dp) { session.open(Route.PlaylistPage(p.id)) } } }
                    if (d.artists.isNotEmpty()) { Section("Artists to hear", icon = Glyph.Star); Shelf { for (p in d.artists) ArtistTile(p, session) } }
                    if (d.tags.isNotEmpty()) { Section("People are tagging", icon = Glyph.Tag, tint = Colors.dim); Shelf { for ((tag, n) in d.tags) Text("#$tag  $n", style = Type.title.copy(fontSize = 13.sp, color = Colors.on), modifier = Modifier.clip(PillShape).background(Colors.raised).clickable { session.open(Route.TagPage(tag)) }.padding(horizontal = 14.dp, vertical = 11.dp)) } }
                }
            }
        }
    }
}

@Composable
private fun Lead(g: Glyph, text: String, color: Color, detail: String? = null, dot: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.17f)), contentAlignment = Alignment.Center) { Icon(g, color, 20.dp) }
        Spacer(Modifier.width(14.dp))
        Text(text, style = Type.title.copy(fontSize = 16.sp), modifier = Modifier.weight(1f))
        if (detail != null) Row(Modifier.clip(PillShape).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot) { Box(Modifier.size(7.dp).clip(CircleShape).background(Colors.green)); Spacer(Modifier.width(6.dp)) }
            Text(detail, style = Type.tiny.copy(color = Colors.text, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(max = 18.dp))
        }
        Spacer(Modifier.width(6.dp))
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

@Composable
private fun DiscoveryShelves(d: Discover, session: SocialSession) {
    if (d.spotlights.isNotEmpty()) {
        Section("Featured artists", icon = Glyph.Star)
        val queue = d.spotlights.map { it.track }
        Shelf {
            for (pick in d.spotlights) {
                val artist = pick.track.artist
                Column(Modifier.width(300.dp).clip(RoundedCornerShape(16.dp)).background(Colors.raised).padding(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ArtistTile(artist, session)
                        SongTile(pick.track, session, queue, 144.dp)
                    }
                    Text("Team pick, ${left(pick.endsAt)} left", style = Type.small.copy(color = Colors.accent), modifier = Modifier.padding(top = 8.dp))
                    Text(pick.note, style = Type.body)
                }
            }
        }
    }
    if (d.firstListen.isNotEmpty()) {
        Section("First listens", "Judge new music", Glyph.Gem) { session.open(Route.Judge) }
        Text("New songs that fewer than ten people have heard.", style = Type.small, modifier = Modifier.padding(16.dp, 4.dp))
        Shelf { for (t in d.firstListen) SongTile(t, session, d.firstListen) }
    }
    if (d.emerging.isNotEmpty()) {
        Section("Emerging artists", icon = Glyph.Chart)
        Text("Artists under 500 followers, picked by how often listeners finish, return and like.", style = Type.small, modifier = Modifier.padding(16.dp, 4.dp))
        Shelf { for (t in d.emerging) SongTile(t, session, d.emerging) }
    }
}

@Composable
private fun ArtistTile(p: Person, session: SocialSession) {
    Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // A member's with its wave is as large as the others without, and a ribbon keeps off the name under it.
        Face(p, if (p.member || p.title != null) 76.dp else 96.dp, if (p.title != null) Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 16.dp) else if (p.member) Modifier.padding(10.dp) else Modifier) { session.open(Route.ProfilePage(p.handle)) }
        Name(p, Modifier.padding(top = 8.dp, bottom = 8.dp), Type.title.copy(fontSize = 13.5.sp))
        if (!session.isMe(p)) FollowButton(session.following(p) == true) { session.follow(p, session.following(p) != true) }
    }
}

// Search ---------------------------------------------------------------------

private val SEARCH = listOf(null to "All", "artists" to "Artists", "songs" to "Songs", "battles" to "Battles", "beats" to "Beats", "crews" to "Crews", "playlists" to "Playlists")

@Composable
fun SearchPage(session: SocialSession, start: String) {
    var text by rememberSaveable { mutableStateOf(start) }
    var asked by rememberSaveable { mutableStateOf(start) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(text) { delay(300); asked = text.trim() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (start.isEmpty()) runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, "Back", { session.back() })
            Box(Modifier.weight(1f)) {
                Input(text, { text = it }, "Artists, songs and more", Modifier.focusRequester(focus), trail = { if (text.isNotEmpty()) IconButton(Glyph.Close, "Clear", { text = "" }, size = 40.dp, icon = 17.dp, tint = Colors.dim) })
            }
        }
        Tabs(SEARCH.map { it.second }, tab, { tab = it })
        if (asked.isEmpty()) Empty(Glyph.Search, "Look for anyone or anything", "A name, a @handle, a song, a #tag or a beat.")
        else {
            val only = SEARCH[tab].first
            val load = session.load("search-$only-$asked") { session.api.search(asked, only) }
            Ready(load) { f ->
                if (f.nothing) Empty(Glyph.Search, "Nothing for \"$asked\"", "Try fewer letters, or another tab.")
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                    fun head(title: String, on: Boolean, to: Int) { if (tab == 0 && on) item { Section(title, "More") { tab = to } } }
                    head("Artists", f.artists.isNotEmpty(), 1)
                    items(f.artists, key = { "a${it.handle}" }) { PersonRow(it, session) }
                    head("Songs", f.songs.isNotEmpty(), 2)
                    items(f.songs, key = { it.id }) { SongRow(it, session, f.songs) }
                    head("Battles", f.battles.isNotEmpty(), 3)
                    items(f.battles, key = { it.id }) { BattleRow(it, session) }
                    head("Beats", f.beats.isNotEmpty(), 4)
                    items(f.beats, key = { it.id }) { b -> BeatRow(b, session, onOpen = { session.open(Route.BeatPage(b.id)) }) }
                    head("Crews", f.crews.isNotEmpty(), 5)
                    items(f.crews, key = { "c${it.slug}" }) { CrewRow(it, session) }
                    head("Playlists", f.playlists.isNotEmpty(), 6)
                    items(f.playlists, key = { it.id }) { PlaylistRow(it) { session.open(Route.PlaylistPage(it.id)) } }
                }
            }
        }
    }
}

// Playlists ------------------------------------------------------------------

@Composable
fun PlaylistRow(p: Playlist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaylistArt(p, Modifier.size(54.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(p.by?.label ?: "Deivox", count(p.songs, "song"), if (p.open) null else "Only you").joinToString("  ·  "), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

@Composable
fun PlaylistsPage(session: SocialSession, official: Boolean) {
    val load = session.load("playlists-$official") { session.api.get("/v1/playlists?official=${if (official) 1 else 0}").list("playlists", Playlist::from) }
    Page(if (official) "Playlists" else "Artists' playlists", session, actions = { IconButton(Glyph.Plus, "New playlist", { session.newPlaylist() }) }) {
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.List, "None yet", "Make one from the songs you keep coming back to.", "New playlist") { session.newPlaylist() }
            else LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                items(list, key = { it.id }) { p -> PlaylistTile(p, 158.dp) { session.open(Route.PlaylistPage(p.id)) } }
            }
        }
    }
}

private data class Listed(val p: Playlist, val tracks: List<Track>)

@Composable
fun PlaylistScreen(session: SocialSession, id: String) {
    val load = session.load("playlist-$id") { session.api.playlist(id).let { Listed(it.first, it.second) } }
    val p = load.value?.p
    val picture = rememberPicturePick(session) { b ->
        val side = minOf(b.width, b.height).toFloat()
        session.api.picture("/v1/playlists/$id/cover", cutPicture(b, (b.width - side) / 2, (b.height - side) / 2, side, Frame.Cover))
        load.again()
    }
    Page("Playlist", session, actions = {
        if (p != null) {
            val team = session.me?.isTeam == true
            if (team) IconButton(Glyph.Shield, "Team tools", { session.teamTools("playlist", id) }, tint = Colors.warn)
            IconButton(Glyph.Share, "Share", { session.shareInChat("playlist:$id") })
            MoreMenu(buildList {
                // The team fills Deivox's own playlists together.
                if (p.yours || (p.official && team)) {
                    add("Rename" to { session.askLine("Name", "Name it", p.title) { session.call { session.api.patch("/v1/playlists/$id", "title" to it); load.again() } } })
                    add("What it's about" to { session.askLine("What it's about", "A line or two", p.about, maxLength = 300, lines = 3) { session.call { session.api.patch("/v1/playlists/$id", "about" to it); load.again() } } })
                    add("Change the picture" to picture)
                    add((if (p.open) "Keep it to yourself" else "Show it to everyone") to { session.call { session.api.patch("/v1/playlists/$id", "open" to !p.open); load.again() } })
                    if (team) add((if (p.official) "Not a Deivox playlist any more" else "Make it a Deivox playlist") to { session.call { session.api.patch("/v1/playlists/$id", "official" to !p.official); load.again() } })
                    if (p.yours || session.me?.isAdmin == true) add("!Delete" to { session.ask("Delete ${p.title}?", "The songs in it stay where they are.", "Delete") { session.call { session.api.delete("/v1/playlists/$id"); session.back(); session.message = "Deleted" } } })
                } else add("Report" to { session.report("playlist", id) })
            })
        }
    }) {
        Ready(load, big = true) { (list, tracks) ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PlaylistArt(list, Modifier.size(188.dp).clip(RoundedCornerShape(20.dp)))
                        Text(list.title, style = Type.h1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
                        Text(listOfNotNull(list.by?.label ?: "Deivox", count(list.songs, "song"), if (list.open) null else "Only you see it").joinToString("  ·  "), style = Type.small, modifier = Modifier.clip(PillShape).clickable(enabled = list.by != null) { session.open(Route.ProfilePage(list.by!!.handle)) }.padding(6.dp))
                        if (list.about.isNotBlank()) Words(list.about, session, Modifier.padding(top = 4.dp), Type.body.copy(color = Colors.dim, textAlign = TextAlign.Center))
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Push("Play", { tracks.firstOrNull { it.audio != null }?.let { session.play(it, tracks) } }, enabled = tracks.isNotEmpty(), icon = Glyph.Play)
                            Push("Shuffle", { tracks.filter { it.audio != null }.shuffled().let { mixed -> mixed.firstOrNull()?.let { session.play(it, mixed) } } }, enabled = tracks.size > 1, look = Look.Quiet)
                        }
                    }
                }
                if (tracks.isEmpty()) item { Empty(Glyph.List, "Nothing in it yet", if (list.yours || (list.official && session.me?.isTeam == true)) "Add songs with the list button on any song." else "Songs will show up here.") }
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    SongRow(t, session, tracks, trail = {
                        Text(clock(t.durationMs), style = Type.small.copy(fontFeatureSettings = "tnum"))
                        if (list.yours || (list.official && session.me?.isTeam == true)) MoreMenu(buildList {
                            if (i > 0) add("Move up" to { session.call { session.api.post("/v1/playlists/$id/order", "trackIds" to tracks.map { it.id }.toMutableList().also { it.add(i - 1, it.removeAt(i)) }); load.again() } })
                            if (i < tracks.size - 1) add("Move down" to { session.call { session.api.post("/v1/playlists/$id/order", "trackIds" to tracks.map { it.id }.toMutableList().also { it.add(i + 1, it.removeAt(i)) }); load.again() } })
                            add("Take it out" to { session.call { session.api.delete("/v1/playlists/$id/tracks/${t.id}"); load.again() } })
                        }, Glyph.Dots, Colors.dim, 38.dp)
                    })
                }
            }
        }
    }
}

// Career ---------------------------------------------------------------------

private val STEPS = mapOf(
    "picture" to ("Put your face up" to Glyph.Person), "follow3" to ("Follow three artists" to Glyph.Follow), "judge" to ("Judge your first song" to Glyph.Gem), "song" to ("Post a song" to Glyph.Music),
    "crew" to ("Join a crew" to Glyph.Group), "battle" to ("Finish a battle" to Glyph.Battle), "beat" to ("Share a beat" to Glyph.Beat), "contest" to ("Enter a contest" to Glyph.Trophy),
    "tenListens" to ("Get heard by ten judges" to Glyph.Headphones), "vote" to ("Vote in a battle" to Glyph.Battle), "comment" to ("Say something on songs" to Glyph.Comment),
)

private fun SocialSession.doStep(id: String) = when (id) {
    "picture" -> open(Route.EditProfile)
    "follow3" -> open(Route.Search())
    "judge", "tenListens" -> open(Route.Judge)
    "song" -> open(Route.Post())
    "crew" -> open(Route.Crews)
    "battle", "vote" -> open(Route.Battles())
    "beat" -> open(Route.PostBeat)
    "contest" -> open(Route.Contests)
    else -> select(Tab.Feed)
}

@Composable
fun CareerScreen(session: SocialSession) {
    val load = session.load("career") { session.api.career() }
    val referrals = session.load("referrals") { session.api.get("/v1/career/referrals") }
    fun take(step: String?) = session.call {
        val paid = (if (step == null) session.api.post("/v1/career/checkin") else session.api.post("/v1/career/claim", "step" to step)).optInt("paid")
        session.message = "+${count(paid, "credit")}"
        load.again()
        session.refreshMe()
    }
    Page("Your career", session) {
        Ready(load) { c ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((n, label, g) in listOf(Triple(c.credits, "Credits, to be heard more", Glyph.Gem), Triple(c.crowns, "Crowns, for what you won", Glyph.Crown))) Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(Colors.warn.copy(alpha = 0.2f), Colors.panel))).padding(14.dp),
                        ) { Icon(g, Colors.warn, 22.dp); Text("$n", style = Type.h1.copy(fontSize = 28.sp, lineHeight = 36.sp)); Text(label, style = Type.tiny) }
                    }
                }
                item {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    referrals.value?.let { r ->
                        Section("Referrals")
                        Panel {
                            Text("${r.optInt("joined")} joined · ${r.optInt("paid")} rewarded · ${r.optInt("earned")} credits earned", style = Type.small)
                            Text(if (r.optBoolean("rewards")) "Rewards require verified accounts and qualifying published songs." else "Referral rewards are paused.", style = Type.small)
                            val code = r.str("code")
                            val link = r.str("link")
                            if (code != null && link != null) {
                                Text(code, style = Type.title)
                                TextAction("Copy referral code", { copy(context, code) })
                                TextAction("Copy referral link", { copy(context, link) })
                                Push("Share referral", { sendOut(context, "Join me on Deivox. Referral code: $code\n$link") })
                            } else if (r.optBoolean("canGenerate")) {
                                Push("Make referral code", { session.call { session.api.post("/v1/career/referrals"); referrals.again() } })
                            } else Text("Code creation is unavailable. When enabled, it requires a linked, verified Google account.", style = Type.small)
                            r.optJSONArray("claimable")?.let { ids ->
                                for (i in 0 until ids.length()) TextAction("Claim referral reward ${i + 1}", {
                                    session.call {
                                        val id = ids.getString(i)
                                        session.api.post("/v1/career/referrals/$id/claim")
                                        referrals.again()
                                        load.again()
                                        session.refreshMe()
                                    }
                                })
                            }
                        }
                    }
                }
                item { MenuRow("Membership", Glyph.Star, about = "More sends to Hot, more space", tint = Colors.warn, detail = session.me?.memberUntil?.let { "Until ${day(it, "d MMM")}" }, arrow = true) { session.open(Route.MembershipPage) } }
                item {
                    Section("Show up every day")
                    Panel {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val at = if (c.checkedIn) (c.streak - 1) % 7 else c.streak % 7
                            c.days.forEachIndexed { i, n ->
                                val done = i < at || (i == at && c.checkedIn)
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (done) Colors.warn else if (i == at) Colors.up else Colors.raised).padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("${i + 1}", style = Type.tiny.copy(color = if (done) Colors.ink else Colors.dim))
                                    Text("+$n", style = Type.title.copy(fontSize = 14.sp, color = if (done) Colors.ink else Colors.text))
                                }
                            }
                        }
                        if (c.checkedIn) Text("${count(c.streak, "day")} in a row. Come back tomorrow.", style = Type.small)
                        else Push("Check in for today", { take(null) }, Modifier.fillMaxWidth(), look = Look.Fame)
                    }
                }
                item {
                    Section("This week")
                    Panel {
                        for (s in c.week) StepRow(s, session)
                        val all = c.week.all { it.done }
                        if (c.weekClaimed) Text("Done for this week. New ones in ${left(c.weekEndsAt)}.", style = Type.small)
                        else Push(if (all) "Take ${c.weekCredits} credits" else "${c.weekCredits} credits when all are done", { take("week") }, Modifier.fillMaxWidth(), look = Look.Fame, enabled = all)
                    }
                }
                item { Section("Firsts") }
                items(c.steps, key = { it.id }) { s ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !s.done) { session.doStep(s.id) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val (text, g) = STEPS[s.id] ?: (s.id to Glyph.Star)
                        Box(Modifier.size(40.dp).clip(CircleShape).background(if (s.claimed) Colors.panel else Colors.raised), contentAlignment = Alignment.Center) { Icon(if (s.claimed) Glyph.Check else g, if (s.claimed) Colors.green else Colors.warn, 19.dp) }
                        Spacer(Modifier.width(13.dp))
                        Column(Modifier.weight(1f)) { Text(text, style = Type.title.copy(color = if (s.claimed) Colors.dim else Colors.text)); if (s.need > 1 && !s.done) Text("${s.have} of ${s.need}", style = Type.small) }
                        if (s.claimed) Text("+${s.credits}", style = Type.small) else if (s.done) Push("Take ${s.credits}", { take(s.id) }, look = Look.Fame, height = 38.dp) else { Text("+${s.credits}", style = Type.title.copy(color = Colors.warn, fontSize = 14.sp)); Icon(Glyph.Right, Colors.dim, 18.dp) }
                    }
                }
                item {
                    Section("Bring someone")
                    Panel {
                        Text("Invite an artist. When they post their first song, you get ${c.friendCredits} credits.", style = Type.body.copy(color = Colors.dim))
                        if (c.friendsPosted > 0) Text("${count(c.friendsPosted, "friend")} so far.", style = Type.small)
                        val context = androidx.compose.ui.platform.LocalContext.current
                        Push("Make an invite", {
                            session.call { val r = session.api.post("/v1/invites"); sendOut(context, "Join me on Deivox. My invite code: ${r.getString("code")}") }
                        }, Modifier.fillMaxWidth(), icon = Glyph.Follow)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepRow(s: CareerStep, session: SocialSession) {
    val (text, g) = when (s.id) { "judge" -> "Judge songs" to Glyph.Gem; "song" -> "Post a song" to Glyph.Music; else -> STEPS[s.id] ?: (s.id to Glyph.Star) }
    Column(Modifier.clickable(enabled = !s.done) { session.doStep(s.id) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(g, if (s.done) Colors.green else Colors.dim, 17.dp)
            Text("   $text", style = Type.title.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
            Text("${minOf(s.have, s.need)} / ${s.need}", style = Type.small.copy(fontFeatureSettings = "tnum"))
        }
        Bar(s.have.toFloat() / s.need, color = if (s.done) Colors.green else Colors.warn)
    }
}
