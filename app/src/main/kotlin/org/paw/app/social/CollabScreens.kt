package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.ui.Colors

// Collabs: songs made together. The list of them (cyphers are among them),
// starting one, and the page of one, with whose turn it is, who made what and
// the words that wait. The song itself is worked on in the studio.

private val WANTED = listOf("A verse", "A hook", "A beat", "Ad-libs", "Guitar", "Keys", "Drums", "A mix", "Mastering")
private val PARTS = listOf("Verse", "Hook", "Bridge", "Ad-libs", "Intro", "Outro")

/** What nobody has taken on yet, as in the middle of a sentence. */
private fun Shared.wanted(): List<String> = needs.filter { it.by == null }.map { it.what.replaceFirstChar(Char::lowercase) }
private fun List<String>.said(): String = if (size > 1) "${dropLast(1).joinToString(", ")} and ${last()}" else firstOrNull() ?: ""

// The list -------------------------------------------------------------------

private fun Shared.standing(): String = when {
    status == "posted" -> "It is out"
    you == "asked" -> "${host?.label} wants you on it"
    you == "wants" -> "Waiting for ${host?.label} to let you in"
    inStudio != null && !studioLive -> "Editing turn reserved"
    inStudio != null -> if (youAreIn) "You are in the studio with it" else "${inStudio.label} is in the studio"
    waiting > 0 -> "${count(waiting, "part")} of the lyrics waiting to go in"
    fresh -> "New since you were here"
    wanted().isNotEmpty() -> "Looking for ${wanted().said()}"
    version > 0 -> "Last worked on ${ago(updatedAt)}"
    else -> "Nothing in it yet"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedRow(s: Shared, session: SocialSession) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { session.open(Route.CollabPage(s.id)) }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(s.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${s.host?.label}'s song together" + (s.bpm?.let { ", ${it.roundToInt()} BPM" } ?: ""), style = Type.small)
        FlowRow(Modifier.padding(top = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (p in s.people) Face(p.who, 40.dp, plain = true) }
        Text(s.standing(), style = Type.small.copy(color = if (s.you == "asked" || s.fresh || s.inStudio != null) Colors.warn else Colors.dim))
    }
}

/** A song together or a cypher, in one list. */
private class InList(val at: Long, val over: Boolean, val song: Shared? = null, val cypher: Cypher? = null)

@Composable
fun CollabsPage(session: SocialSession, start: Int) {
    var tab by rememberSaveable { mutableIntStateOf(start) }
    val kind = if (tab == 0) "open" else "mine"
    val load = session.load("collabs-$kind") {
        (session.api.sharedSongs(kind).map { InList(it.updatedAt, it.status != "open", song = it) } + session.api.cyphers(kind).map { InList(it.at, it.status != "open" && it.status != "draft", cypher = it) })
            .sortedWith(compareBy<InList> { it.over }.thenByDescending { it.at })
    }
    Page("Collabs", session) {
        Tabs(listOf("Open to you", "Yours"), tab, { tab = it })
        Box(Modifier.weight(1f)) {
            Pull(load.busy, { load.again() }) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 90.dp)) {
                    Ready(load) { list ->
                        if (list.isEmpty()) {
                            if (tab == 1) Empty(Glyph.Handshake, "Nothing in the works yet", "Start a song and ask people onto it. Everybody works on the same one, in turns.")
                            else Empty(Glyph.Handshake, "Nobody is looking right now", "Songs that look for somebody, and cyphers with a free spot, show up here.")
                        } else Column { for (x in list) if (x.song != null) SharedRow(x.song, session) else CypherRow(x.cypher!!, session) }
                    }
                }
            }
            Push("Start a collab", { session.open(Route.NewCollab()) }, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), icon = Glyph.Handshake)
        }
    }
}

// Starting one ---------------------------------------------------------------

@Composable
private fun KindCard(g: Glyph, color: Color, title: String, about: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colors.panel).then(if (on) Modifier.border(2.dp, color, RoundedCornerShape(18.dp)) else Modifier).clickable(onClick = onClick).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(g, color, 22.dp) }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) { Text(title, style = Type.title); Text(about, style = Type.small) }
}

/** What both ways of starting one begin with. */
@Composable
internal fun CollabKinds(session: SocialSession, cypher: Boolean, with: String, beat: String?) = Under("What are you making?") {
    KindCard(Glyph.Handshake, Colors.accent, "A song together", "Everyone adds what they want: verses, hooks, instruments, ad-libs", !cypher) { if (cypher) session.swap(Route.NewCollab(with, beat)) }
    KindCard(Glyph.Mic, CypherColor, "A cypher", "Everyone gets the same number of bars on one beat", cypher) { if (!cypher) session.swap(Route.NewCypher(beat, with)) }
}

/** What to pick from, several at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Needs(all: List<String>, list: List<String>, onChange: (List<String>) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (w in all) {
        val on = w in list
        Box(Modifier.height(40.dp).clip(PillShape).background(if (on) Colors.text else Colors.raised).clickable { onChange(if (on) list - w else (list + w).takeLast(6)) }.padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
            Text(w, style = Type.title.copy(fontSize = 13.sp, color = if (on) Colors.ink else Colors.text), maxLines = 1)
        }
    }
}

internal fun SocialSession.projectLinks(t: Track, refresh: () -> Unit) = show { close ->
    val projects = load("linkable-projects") { api.sharedSongs("mine").filter { it.yours && it.status == "open" } }
    SheetBody("Collaborate on ${t.title}", "Choose a project you host or start with a copy of a song on this device. Your published mix stays the same.") {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            MenuRow("Choose a Studio song", Glyph.Mic, about = "Start a new collaboration") {
                close()
                open(Route.NewCollab(sourceId = t.id, sourceTitle = t.title))
            }
            Ready(projects) { all ->
                for (project in all) MenuRow(project.title, Glyph.Handshake,
                    about = if (project.anyone) "Anyone can ask to join" else "By invitation only") {
                    ask("Link ${project.title}?", "The button follows this project's access settings. Only members can open the recordings.", "Link project", danger = false) {
                        call {
                            api.patch("/v1/tracks/${t.id}", "collabId" to project.id)
                            refresh()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NewCollabPage(session: SocialSession, route: Route.NewCollab) {
    val d = remember(route) { session.draft(route) { SharedDraft().apply {
        route.localSong?.let { from = 1; song = it; title = it.name.take(60) }
        if (route.handle.isNotEmpty()) invite = listOf(route.handle.lowercase())
        if (route.sourceId != null) { from = 1; title = route.sourceTitle.take(60) }
    } } }
    val tag = if (route.beat != null) session.load("beat-${route.beat}") { session.api.beat(route.beat) }.value?.first else null
    LaunchedEffect(tag) { if (tag != null && d.beat == null && d.sound == null) d.beat = tag }
    val picked = if (d.from == 0) d.beat?.title ?: d.sound?.let { titleOf(it.name) } else d.song?.name
    val ok = d.title.isNotBlank() && (d.from == 2 || picked != null)
    fun pick() = session.show { close ->
        if (d.from == 0) PickBeat(session) { b, s -> d.beat = b; d.sound = s; close() }
        else PickSong(session) { x -> d.song = x; if (d.title.isBlank()) d.title = x.name.take(60); close() }
    }
    Page("Start a collab", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (route.localSong != null) Text("Approved members receive a copy with lyrics and full recordings, including trimmed audio. Your original stays private.", style = Type.small)
            else if (route.sourceId == null) CollabKinds(session, cypher = false, route.handle, route.beat)
            else Text("Link a copy to ${route.sourceTitle}. Approved members can hear the full recordings used by the project, including trimmed audio, and read its lyrics. Only share material you have permission to share.", style = Type.small)
            Labeled("Name", d.title, { d.title = it }, "What are you calling it?", maxLength = 60, capitals = true)
            Under("Start from") {
                if (route.sourceId == null && route.localSong == null) Chips(listOf("A beat", "A song of mine", "Nothing yet"), d.from, { d.from = it }, inset = 0.dp)
                if (d.from < 2) {
                    if (picked == null) Push(if (d.from == 0) "Pick a beat" else "Pick one of your songs", ::pick, Modifier.fillMaxWidth(), look = Look.Quiet, icon = if (d.from == 0) Glyph.Beat else Glyph.Mic)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (d.from == 0) Glyph.Beat else Glyph.Mic, Colors.on, 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(picked, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextAction("Change", ::pick)
                    }
                }
            }
            Under("Looking for") { Needs(WANTED, d.needs) { d.needs = it } }
            Under("Who's on it") { Some(session, d.invite) { d.invite = it } }
            SwitchRow("Anyone can ask to join", d.anyone, about = if (d.anyone) "People can request access. You choose who gets the tracks." else "Only people you ask can see it") { d.anyone = it }
        }
        Column(Modifier.background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Push("Start it", {
                session.call {
                    if (route.localSong != null && d.from == 1 && session.studio?.songs()?.any { it == d.song } != true) {
                        session.message = "Select an available personal project first"
                        return@call
                    }
                    val s = Shared.from(session.api.post("/v1/shared", JSONObject().put("sourceTrackId", route.sourceId).put("title", d.title.trim()).put("anyone", d.anyone).put("needs", JSONArray(d.needs)).put("invite", JSONArray(d.invite))).getJSONObject("song"))
                    session.swap(Route.CollabPage(s.id))
                    if (d.from == 0) session.together(s.id, s.title, beat = d.beat, sound = d.sound?.file) else if (d.from == 1) session.together(s.id, s.title, from = d.song)
                }
            }, Modifier.fillMaxWidth(), enabled = ok && session.fetching == null)
            Text("One person at a time works on it, and the others can listen and write lyrics meanwhile. Only you can publish it.", style = Type.tiny)
        }
    }
}

/** A song out of the studio on this phone. */
@Composable
private fun PickSong(session: SocialSession, onPick: (OwnSong) -> Unit) {
    val own = remember { session.studio?.songs().orEmpty() }
    SheetBody("Pick one of your songs", "From the studio on this device. Everybody on it gets the whole song, with every track.") {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            if (own.isEmpty()) Text("There is no song in the studio on this device yet.", style = Type.small, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            for (x in own) MenuRow(x.name, Glyph.Mic, about = ago(x.modified)) { onPick(x) }
        }
    }
}

// One of them ----------------------------------------------------------------

@Composable
private fun Line(face: @Composable () -> Unit, title: String, about: String?, lines: Int = 1, trail: @Composable RowScope.() -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
    face()
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!about.isNullOrEmpty()) Text(about, style = Type.small, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
    trail()
}

@Composable
fun SharedScreen(session: SocialSession, id: String) {
    val at = "/v1/shared/$id"
    val load = session.load("shared-$id") { session.api.sharedSong(id) }
    val s = load.value
    // Who is in there changes while one looks.
    LaunchedEffect(id) { while (true) { delay(20_000); if (session.visible) session.quietly { load.value = session.api.sharedSong(id) } } }
    fun change(said: String? = null, block: suspend () -> Unit) { session.call { block(); load.again(); if (said != null) session.message = said } }
    fun person(p: Person, what: String, said: String?) = change(said) { session.api.post("$at/person", "handle" to p.handle, "do" to what) }
    val open = s?.status == "open"
    val isIn = s?.you == "in"
    val other = s?.inStudio?.takeIf { !s.youAreIn }
    Page("Collab", session, actions = {
        if (s != null) {
            if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("shared", id) }, tint = Colors.warn)
            if (s.anyone && open) IconButton(Glyph.Share, "Share", { session.shareInChat("shared:$id") })
            MoreMenu(buildList {
                if (open && s.yours) {
                    add("Ask people onto it" to {
                        session.askSome("They say yes themselves. With that they agree to be on the song when you publish it.", "shared:$id") { handles -> change("They have been asked") { session.api.post("$at/invite", JSONObject().put("handles", JSONArray(handles))) } }
                    })
                    add("What you're looking for" to { session.editNeeds(s) { needs -> change { session.api.patch(at, "needs" to needs) } } })
                    add((if (s.anyone) "Only people you ask" else "Let anyone ask to join") to { change(if (s.anyone) "Only people you ask can see it now" else "It shows up for everyone now") { session.api.patch(at, "anyone" to !s.anyone) } })
                }
                if (isIn && s.versions.size > 1) add("Earlier versions" to { session.earlier(s) { n -> change("It is how it was. The one before stays in the list") { session.api.post("$at/back", "n" to n) } } })
                if (open && s.yours) add("!Call it off" to {
                    session.ask("Call it off?", "Everybody hears. The songs on people's own devices stay theirs, and the shared copy is deleted in 30 days.", "Call it off") { session.call { session.api.delete(at); session.back(); session.message = "Called off" } }
                })
                if (isIn && open && !s.yours) add("!Leave it" to {
                    session.ask("Leave this song?", "What you recorded stays in it, and you're still named on it when it is published.", "Leave it") { session.call { session.api.post("$at/leave"); session.back(); session.message = "You're off it" } }
                })
                if (!s.yours) add("Report" to { session.report("shared", id) })
            })
        }
    }) {
        if (s == null) Ready(load, big = true) {} else {
            Box(Modifier.weight(1f)) {
                Pull(load.busy, { load.again() }) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(s.title, style = Type.h1)
                            Text("A song together${s.bpm?.let { ", ${it.roundToInt()} BPM" } ?: ""}, ${if (s.people.size == 1) "1 person" else "${s.people.size} people"}. " + when (s.status) { "posted" -> "It is out."; "ended" -> "This one was called off."; else -> "Started by ${s.host?.label}." }, style = Type.small)
                        }
                        if (s.trackId != null && s.status == "posted") Push("Hear the song", { session.open(Route.TrackPage(s.trackId)) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = Glyph.Play)
                        if (isIn && open) {
                            if (s.inStudio != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Face(s.inStudio, 32.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(if (!s.studioLive) "Editing turn reserved" else if (s.youAreIn) "You have it open in the studio" else "${s.inStudio.label} is in the studio with it now", style = Type.small.copy(color = Colors.warn))
                            }
                            val key = "mix:$id"
                            val hearing = session.player.current == key && session.player.playing
                            if (s.mix != null) Row(Modifier.fillMaxWidth().clickable { session.hear(key, s.mix, s.title, "So far", s.mixMs) }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(48.dp).clip(CircleShape).background(Colors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(if (hearing) Glyph.Pause else Glyph.Play, Colors.accent, 22.dp) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Hear it so far", style = Type.title)
                                    Text(clock(s.mixMs) + if (s.mixOf < s.version) ", from a little earlier" else "", style = Type.small)
                                }
                            } else if (s.version == 0) Empty(Glyph.Handshake, "Nothing in it yet", "Open it in the studio and lay something down. The others get it when you leave.")
                        }
                        if (s.wants.isNotEmpty()) {
                            Section("Want to join")
                            for (w in s.wants) Line({ Face(w.who, 44.dp) { session.open(Route.ProfilePage(w.who.handle)) } }, w.who.label, w.what) {
                                Push("No", { person(w.who, "no", null) }, look = Look.Quiet, height = 38.dp)
                                Spacer(Modifier.width(8.dp))
                                Push("Let in", { person(w.who, "in", "${w.who.label} is in") }, height = 38.dp)
                            }
                        }
                        if (s.needs.isNotEmpty() && open) {
                            Section("Looking for")
                            for (n in s.needs) {
                                val by = n.by?.let { h -> s.people.firstOrNull { it.who.handle == h }?.who }
                                Line({ if (by != null) Face(by, 44.dp) else FreeSeat(44.dp) }, n.what, if (by != null) "${by.label} is on it" else "Still looking") {
                                    if (n.by == null && s.you != "wants") Push("I'll do it", { change(if (isIn || s.you == "asked") "It's yours" else "${s.host?.label} has been asked") { session.api.post("$at/join", "what" to n.what) } }, look = Look.Quiet, height = 38.dp)
                                }
                            }
                        }
                        if (s.parts.isNotEmpty()) {
                            Section("Parts")
                            for (p in s.parts) Line({ if (p.by != null) Face(p.by, 44.dp) else FreeSeat(44.dp) }, p.name, "${p.by?.label ?: "Somebody"}, " + if (p.from >= p.to) "bar ${p.from}" else "bars ${p.from} to ${p.to}")
                        }
                        if (isIn && (s.words.isNotEmpty() || s.lyrics.isNotBlank())) {
                            Section("Lyrics", if (s.lyrics.isNotBlank()) "Read" else null) { session.readWords(s.lyrics) }
                            for (w in s.words) Box(Modifier.padding(bottom = 10.dp)) {
                                Panel {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        w.who?.let { Face(it, 32.dp) }
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(w.heading, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(if (other != null) "Goes in when ${other.label} saves" else "Goes in with the next save", style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if ((w.mine || s.yours) && open) MoreMenu(buildList {
                                            if (w.mine) add("Change it" to { session.writeWords(s, w) { load.again() } })
                                            add("!Take it back" to { change("Taken back") { session.api.delete("$at/words/${w.id}") } })
                                        })
                                    }
                                    Text(w.body, style = Type.body, maxLines = 5, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (s.words.isEmpty()) Box(Modifier.padding(bottom = 10.dp)) { Panel(onClick = { session.readWords(s.lyrics) }) { Text(s.lyrics, style = Type.body, maxLines = 5, overflow = TextOverflow.Ellipsis) } }
                        }
                        Section("Who's on it")
                        for (p in s.people) Line({ Face(p.who, 44.dp) { session.open(Route.ProfilePage(p.who.handle)) } }, p.who.label, if (p.who.handle == s.host?.handle) "Started it, and publishes it" else p.what.ifBlank { if (p.did) "Has a part in it" else "Nothing in it yet" }) {
                            if (s.yours && open && !session.isMe(p.who)) MoreMenu(listOf("!Take them off" to {
                                session.ask("Take ${p.who.label} off?", "They can't open it any more. What they recorded stays in the song.", "Take them off") { person(p.who, "out", "They're off") }
                            }))
                        }
                        for (p in s.asked) Line({ Face(p, 44.dp) }, p.label, "Hasn't answered yet")
                    }
                }
            }
            if (open) SharedBottom(session, s, other) { said, block -> change(said, block) }
        }
    }
}

/** What there is to do with it, for whoever is looking. */
@Composable
private fun SharedBottom(session: SocialSession, s: Shared, other: Person?, change: (String?, suspend () -> Unit) -> Unit) {
    val at = "/v1/shared/${s.id}"
    val wide = Modifier.fillMaxWidth()
    val host = s.host?.label
    Column(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (s.you) {
            "in" -> {
                Push(if (other != null) "Listen in the studio" else "Open in the studio", { session.together(s.id, s.title) }, wide, look = if (other != null) Look.Quiet else Look.Main, icon = Glyph.Mic, enabled = session.fetching == null)
                Push("Write lyrics", { session.writeWords(s, null) { change(null) {} } }, wide, look = if (other != null) Look.Main else Look.Quiet, icon = Glyph.Edit)
                if (s.yours && s.version > 0) Text("When the song is ready, choose Share → Post to Deivox in Studio. Only you can publish it.", style = Type.tiny)
            }
            "asked" -> {
                Push("I'm in", { change("You're in") { session.api.post("$at/join") } }, wide, icon = Glyph.Check)
                Push("Not this time", { session.call { session.api.post("$at/leave"); session.back(); session.message = "All right" } }, wide, look = Look.Quiet)
                Text("With that you say yes to being on the song when $host publishes it.", style = Type.tiny)
            }
            "wants" -> {
                Text("$host has been asked.", style = Type.small)
                Push("Never mind", { change(null) { session.api.post("$at/leave") } }, wide, look = Look.Quiet)
            }
            else -> Push("Ask to join", { change("$host has been asked") { session.api.post("$at/join") } }, wide, icon = Glyph.Handshake)
        }
    }
}

/** Words for the song, which wait until it is saved the next time. */
private fun SocialSession.writeWords(s: Shared, w: WaitingWords?, then: () -> Unit) = show { close ->
    var kind by rememberSaveable { mutableStateOf(w?.heading ?: "Verse") }
    var text by rememberSaveable { mutableStateOf(w?.body ?: "") }
    val other = s.inStudio?.takeIf { !s.youAreIn }
    val kinds = if (kind in PARTS) PARTS else listOf(kind) + PARTS
    SheetBody("Your lyrics", if (other != null && s.studioLive) "${other.label} is in the studio. They go into the song when they save or leave." else "They go into the song the next time somebody saves it.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Chips(kinds, kinds.indexOf(kind), { kind = kinds[it] }, inset = 0.dp)
            Input(text, { text = it }, "Write your part", maxLength = 4000, lines = 9, capitals = true)
            Push(if (w != null) "Change it" else "Send my lyrics", {
                call { api.put("/v1/shared/${s.id}/words", "id" to w?.id, "heading" to kind, "body" to text.trim()); close(); then(); message = "They wait for the next save" }
            }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
        }
    }
}

private fun SocialSession.readWords(lyrics: String) = show { _ ->
    SheetBody("Lyrics") { Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) { Text(lyrics, style = Type.body) } }
}

private fun SocialSession.editNeeds(s: Shared, then: (List<String>) -> Unit) = show { close ->
    var list by remember { mutableStateOf(s.needs.map { it.what }) }
    val all = remember { (WANTED + list).distinct() }
    SheetBody("What you're looking for", "Up to six things. Whoever takes one is named beside it.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Needs(all, list) { list = it }
            Push("Save", { close(); then(list) }, Modifier.fillMaxWidth())
        }
    }
}

private fun SocialSession.earlier(s: Shared, back: (Int) -> Unit) = show { close ->
    SheetBody("Earlier versions", if (s.yours) "Bring one back, and it becomes the newest. Nothing in between is lost." else "${s.host?.label} can bring one of them back.") {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            s.versions.forEachIndexed { i, v ->
                MenuRow(if (i > 0) "Version ${v.n}" else "Version ${v.n}, the one you have now", Glyph.Clock, about = "${v.who?.label ?: "Somebody"}, ${ago(v.at)}${if (v.back) ", brought back" else ""}") {
                    if (i > 0 && s.yours) { close(); ask("Bring back version ${v.n}?", "It is how the song was ${ago(v.at)}.", "Bring it back", danger = false) { back(v.n) } }
                }
            }
        }
    }
}
