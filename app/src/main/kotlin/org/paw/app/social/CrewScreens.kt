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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Crews: a page of their own, who is in, what they made, and running one.

@Composable
fun CrewsPage(session: SocialSession) {
    var text by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) { delay(300); asked = text.trim() }
    val mine = session.load("my-crews") { session.api.myCrews() }
    val all = session.load("crews-$asked") { session.api.crews(asked) }
    Page("Crews", session, actions = { IconButton(Glyph.Chart, "Crew clash", { session.open(Route.Charts("crews")) }) }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Push("Start a crew", { session.open(Route.NewCrew) }, Modifier.weight(1f), icon = Glyph.Plus)
                    Push("I have a code", { session.askLine("Join with a code", "The crew's code", yes = "Join", maxLength = 16) { code -> session.call { session.swapIn(Crew.from(session.api.post("/v1/crews/join", "code" to code)).slug) } } }, Modifier.weight(1f), look = Look.Quiet, icon = Glyph.Key)
                }
            }
            val yours = mine.value.orEmpty()
            if (yours.isNotEmpty() && asked.isEmpty()) { item { Section("Yours") }; items(yours, key = { "m${it.slug}" }) { CrewRow(it, session, trail = { if (it.role != "member") Tag(if (it.role == "owner") "Yours" else "You run it", Colors.warn) }) } }
            item { Section("Find one"); Input(text, { text = it }, "Search crews", Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp), lead = Glyph.Search) }
            val list = all.value
            if (list == null) item { Ready(all) {} }
            else if (list.isEmpty()) item { Empty(Glyph.Group, if (asked.isEmpty()) "No crews yet" else "No crew like that", "Start one. It gets a page and a chat of its own.") }
            else items(list, key = { it.slug }) { CrewRow(it, session) }
        }
    }
}

private fun SocialSession.swapIn(slug: String) { open(Route.CrewPage(slug)); message = "You're in" }

@Composable
fun CrewPage(session: SocialSession, slug: String) {
    val load = session.load("crew-$slug") { session.api.crew(slug) }
    val c = load.value ?: return Page("Crew", session) { Ready(load, big = true) {} }
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val picture = rememberPicturePick(session) { b -> val s = minOf(b.width, b.height).toFloat(); session.api.picture("/v1/crews/$slug/picture", cutPicture(b, (b.width - s) / 2, (b.height - s) / 2, s, Frame.Face)); load.again() }
    val banner = rememberPicturePick(session) { b ->
        val h = b.width.toFloat() * Frame.Banner.height / Frame.Banner.width
        session.api.picture("/v1/crews/$slug/banner", if (h <= b.height) cutPicture(b, 0f, (b.height - h) / 2, b.width.toFloat(), Frame.Banner) else (b.height.toFloat() * Frame.Banner.width / Frame.Banner.height).let { w -> cutPicture(b, (b.width - w) / 2, 0f, w, Frame.Banner) })
        load.again()
    }
    fun chat() = session.call { session.open(Route.RoomPage(Room.from(session.api.get("/v1/crews/$slug/room").getJSONObject("room")).id)) }
    val menu: List<Pair<String, () -> Unit>> = buildList {
        if (c.youRun) {
            add("Edit" to { session.open(Route.EditCrew(slug)) })
            add("Change the picture" to picture)
            add("Change the banner" to banner)
            if (c.inviteCode != null) add("Invite with a code" to { sendOut(context, "Join ${c.name} on Deivox. The code is ${c.inviteCode}") })
            add("Invite people who aren't on Deivox" to { session.call { val r = session.api.post("/v1/crews/$slug/invites"); sendOut(context, "Join Deivox and you're in ${c.name} right away. Invite code: ${r.getString("code")}") } })
        }
        if (c.youAreMember && c.yourRole != "owner") add("!Leave" to { session.ask("Leave ${c.name}?", "You can ask to come back later.", "Leave") { session.call { session.api.post("/v1/crews/$slug/leave"); load.again(); session.message = "You left" } } })
        if (c.yourRole == "owner") add("!Close the crew" to { session.ask("Close ${c.name}?", "Its page and its chat are gone for everyone. This can't be undone.", "Close it") { session.call { session.api.delete("/v1/crews/$slug"); session.back(); session.message = "Closed" } } })
        if (!c.youAreMember) add("Report" to { session.report("crew", c.id) })
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                val (x, y) = coverColors(c.name)
                Picture(c.banner, Modifier.matchParentSize().background(Brush.linearGradient(listOf(x.copy(alpha = 0.6f), Colors.bg, y.copy(alpha = 0.4f)))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.35f to Color.Transparent, 1f to Colors.bg)))
                Column(Modifier.statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(Glyph.Back, "Back", { session.back() }, back = Color.Black.copy(alpha = 0.45f))
                        Spacer(Modifier.weight(1f))
                        if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("crew", c.id) }, tint = Colors.warn, back = Color.Black.copy(alpha = 0.45f))
                        IconButton(Glyph.Chart, "Crew clash", { session.open(Route.Charts("crews")) }, back = Color.Black.copy(alpha = 0.45f))
                        MoreMenu(menu, back = Color.Black.copy(alpha = 0.45f))
                    }
                    Spacer(Modifier.height(82.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
                        Emblem(c.picture, c.name, 98.dp, hiring = c.hiring)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(c.name, style = Type.h1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                                for ((n, label) in listOf(c.power to "power", c.members.size to if (c.members.size == 1) "member" else "members", c.plays to "plays")) Column { Text(compact(n), style = Type.stat); Text(label, style = Type.small) }
                            }
                        }
                    }
                }
            }
        }
        item {
            Box(Modifier.padding(top = 14.dp)) {
                Tiles {
                    Tile(c.rank?.let { "#$it" } ?: "None", "this week", Glyph.Chart, Colors.warn, onClick = { session.open(Route.Charts("crews")) })
                    c.hottest?.let { h -> Tile(h.label, "hottest now", Glyph.Fire, Color(0xFFFF9A4D), onClick = { session.open(Route.ProfilePage(h.handle)) }, top = { Face(h, 26.dp) }) }
                    c.star?.let { h -> Tile(h.label, "crew's star", Glyph.Star, Colors.warn, onClick = { session.open(Route.ProfilePage(h.handle)) }, top = { Face(h, 26.dp) }) }
                    Tile(compact(c.songs), "songs", Glyph.Music, Color(0xFF9E8CFF))
                    Tile("${c.battlesWon}", "battles won", Glyph.Battle, BattleColor)
                    if (c.clashesWon > 0) Tile("${c.clashesWon}", "clashes won", Glyph.Crown, Colors.warn)
                    Tile(day(c.since, "MMM yyyy"), "started", Glyph.Check, FeatColor)
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (c.youAreMember) Push("Crew chat", { chat() }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Chat)
                else if (c.youAsked) Push("You asked to join", { session.ask("Take it back?", "They won't see your request any more.", "Take it back", danger = false) { session.call { session.api.delete("/v1/crews/$slug/request"); load.again() } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
                else when (c.joining) {
                    "open" -> Push("Join", { session.call { load.value = Crew.from(session.api.post("/v1/crews/$slug/request")); session.message = "You're in" } }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Group)
                    "ask" -> Push("Ask to join", { session.askLine("Ask to join ${c.name}", "Say who you are and what you bring", yes = "Send it", maxLength = 200, lines = 3) { note -> session.call { load.value = Crew.from(session.api.post("/v1/crews/$slug/request", "note" to note.ifEmpty { null })); session.message = "They'll get back to you" } } }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Group)
                    else -> Text("This crew lets people in with its code only.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (c.about.isNotBlank()) Words(c.about, session, Modifier.fillMaxWidth(), Type.body.copy(color = Colors.dim, textAlign = TextAlign.Center))
            }
        }
        if (c.youRun && c.requests > 0) item { Requests(session, slug) { load.again() } }
        item { Tabs(listOf("Members ${c.members.size}/${c.membersMax}", "Feed", "Beats"), tab, { tab = it }) }
        when (tab) {
            0 -> items(c.members, key = { it.person.handle }) { m -> MemberRow(session, c, m) { load.again() } }
            1 -> {
                if (c.youAreMember && c.pushAvailable) item { Text("The crew can put one song in Hot this week. Press the flame on yours.", style = Type.small, modifier = Modifier.padding(16.dp)) }
                if (c.tracks.isEmpty()) item { Empty(Glyph.Music, "Nothing posted yet", "Songs by anyone in the crew show up here.") }
                items(c.tracks, key = { it.id }) { t ->
                    if (t.isPhoto) Box(Modifier.padding(bottom = 10.dp)) { SongCard(t, session) }
                    else SongRow(t, session, c.tracks, about = "${count(t.plays, "play")}  ·  ${ago(t.at)}", trail = {
                        if (c.pushAvailable && session.isMe(t.artist)) IconButton(Glyph.Fire, "Crew push", { session.ask("Use the crew's push on ${t.title}?", "It spends a day near the top of Hot. The crew has one a week.", "Push it", danger = false) { session.call { session.api.post("/v1/crews/$slug/push", "trackId" to t.id); session.message = "${t.title} is in Hot"; load.again() } } }, tint = Colors.warn)
                    })
                }
            }
            else -> {
                if (c.beats.isEmpty()) item { Empty(Glyph.Beat, "No beats yet", "Beats shared by the crew show up here.") }
                items(c.beats, key = { it.id }) { b -> Box(Modifier.padding(top = 4.dp)) { BeatRow(b, session, onOpen = { session.open(Route.BeatPage(b.id)) }) } }
            }
        }
    }
}

@Composable
private fun MemberRow(session: SocialSession, c: Crew, m: CrewMember, again: () -> Unit) {
    val me = session.isMe(m.person)
    val set = { body: Pair<String, Any?> -> session.call { session.api.post("/v1/crews/${c.slug}/members/${m.person.handle}", body); again() } }
    Row(Modifier.fillMaxWidth().clickable { session.open(Route.ProfilePage(m.person.handle)) }.padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Face(m.person, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Name(m.person, Modifier.weight(1f, fill = false))
                if (m.title.isNotBlank()) Text("  ${m.title}", style = Type.small.copy(color = Colors.warn, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (m.role == "owner") Glyph.Crown else if (m.role == "mod") Glyph.Star else Glyph.Person, Colors.dim, 12.dp)
                Text(" ${when (m.role) { "owner" -> "Started it"; "mod" -> "Runs it"; else -> "Member" }}", style = Type.tiny)
                Spacer(Modifier.width(12.dp))
                Icon(Glyph.Play, Colors.dim, 10.dp)
                Text(" ${compact(m.plays)}", style = Type.tiny)
                if (m.city.isNotBlank()) { Spacer(Modifier.width(12.dp)); Icon(Glyph.Place, Colors.dim, 12.dp); Text(" ${m.city}", style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (!me) session.following(m.person)?.let { on -> IconButton(if (on) Glyph.Following else Glyph.Follow, if (on) "Following" else "Follow", { session.follow(m.person, !on) }, tint = if (on) Colors.on else Colors.dim) }
        if (c.youRun) MoreMenu(buildList {
            add("Name tag" to { session.askLine("${m.person.label}'s name tag", "Beat Doctor, Main Man", m.title, maxLength = 24) { set("title" to it) } })
            if (c.yourRole == "owner" && !me) {
                add((if (m.role == "mod") "Only a member again" else "Let them run it with you") to { set("role" to if (m.role == "mod") "member" else "mod") })
                add("Hand the crew over" to { session.ask("Hand ${c.name} to ${m.person.label}?", "They own it from then on. You stay in and help run it.", "Hand it over") { set("role" to "owner") } })
            }
            if (!me && m.role != "owner" && (c.yourRole == "owner" || m.role == "member")) add("!Take them out" to { session.ask("Take ${m.person.label} out?", "They can ask to come back.", "Take them out") { session.call { session.api.delete("/v1/crews/${c.slug}/members/${m.person.handle}"); again() } } })
        }, Glyph.Dots, Colors.dim, 40.dp)
    }
}

/** People who asked to join, for whoever runs the crew. */
@Composable
private fun Requests(session: SocialSession, slug: String, again: () -> Unit) {
    val load = session.load("requests-$slug") { session.api.crewRequests(slug) }
    fun answer(r: CrewRequest, yes: Boolean) = session.call { session.api.post("/v1/crews/$slug/requests/${r.who.handle}", "yes" to yes); load.again(); again() }
    Column(Modifier.padding(bottom = 8.dp)) {
        Section("Want to join")
        for (r in load.value.orEmpty()) Column {
            PersonRow(r.who, session, follow = false, about = r.note.ifBlank { null }, lines = 3, trail = {
                Push("Let in", { answer(r, true) }, height = 38.dp)
                IconButton(Glyph.Close, "No", { answer(r, false) }, tint = Colors.dim, size = 40.dp, icon = 17.dp)
            })
        }
    }
}

private val JOINING = listOf("ask" to "People ask first", "open" to "Anyone can join", "code" to "Only with the code")

@Composable
fun EditCrewPage(session: SocialSession, slug: String?) {
    if (slug == null) return CrewForm(session, null)
    val load = session.load("crew-$slug") { session.api.crew(slug) }
    val c = load.value
    if (c == null) Page("Edit crew", session, close = true) { Ready(load) {} } else CrewForm(session, c)
}

@Composable
private fun CrewForm(session: SocialSession, c: Crew?) {
    var name by rememberSaveable { mutableStateOf(c?.name ?: "") }
    var slug by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf(c?.about ?: "") }
    var joining by rememberSaveable { mutableIntStateOf(JOINING.indexOfFirst { it.first == c?.joining }.coerceAtLeast(0)) }
    var hiring by rememberSaveable { mutableStateOf(c?.hiring ?: true) }
    val address = slug.ifEmpty { name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24) }
    var busy by remember { mutableStateOf(false) }
    Page(if (c == null) "Start a crew" else "Edit crew", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Labeled("Name", name, { name = it }, "What are you called?", maxLength = 40, capitals = true)
            if (c == null) Labeled("Address", slug, { x -> slug = x.lowercase().filter { it.isLetterOrDigit() || it == '-' } }, address.ifEmpty { "crew-name" }, maxLength = 24, hint = "Small letters, digits and dashes. It can't be changed later")
            Labeled("Motto", about, { about = it }, "What you stand for", maxLength = 300, lines = 2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Who gets in", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
                Chips(JOINING.map { it.second }, joining, { joining = it }, inset = 0.dp)
            }
            SwitchRow("Looking for people", hiring, about = "Puts Hiring on the crew's picture") { hiring = it }
            if (c != null && c.inviteCode != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Code", style = Type.small); Text(c.inviteCode, style = Type.h2.copy(letterSpacing = 1.sp)) }
                Push("New code", { session.call { session.api.patch("/v1/crews/${c.slug}", "newCode" to true); session.back(); session.message = "The old code stopped working" } }, look = Look.Quiet, height = 40.dp)
            }
        }
        Push(if (busy) "One moment" else if (c == null) "Start it" else "Save", {
            busy = true
            session.call {
                try {
                    if (c == null) {
                        val made = Crew.from(session.api.post("/v1/crews", "name" to name.trim(), "slug" to address, "about" to about.trim().ifEmpty { null }, "joining" to JOINING[joining].first, "hiring" to hiring))
                        session.swap(Route.CrewPage(made.slug))
                        session.refreshMe()
                    } else {
                        session.api.patch("/v1/crews/${c.slug}", "name" to name.trim(), "about" to about.trim(), "joining" to JOINING[joining].first, "hiring" to hiring)
                        session.back()
                        session.message = "Saved"
                    }
                } finally { busy = false }
            }
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && name.trim().length >= 2 && (c != null || address.length >= 3))
    }
}
