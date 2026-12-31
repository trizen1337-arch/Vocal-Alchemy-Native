package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.ui.Colors

// Cyphers: one beat, a verse from everyone, one song. A kind of collab: the list
// they are in and the choice between the two are in CollabScreens.kt.

val CypherColor = Color(0xFFFF8A5B)

private val Cypher.facts: String get() = "$bars bars each, ${bpm.roundToInt()} BPM"

/** An empty place in the lineup. */
@Composable
internal fun FreeSeat(size: Dp) = Box(Modifier.size(size).drawBehind {
    val w = 2.dp.toPx()
    drawCircle(Colors.line, (this.size.minDimension - w) / 2, Offset(this.size.width / 2, this.size.height / 2), style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
})

private fun Cypher.standing(): String = when {
    status == "posted" -> "It is up"
    you == "asked" -> "${host?.label} wants you on it"
    you == "in" -> yourDue?.let { "Your verse is due in ${left(it)}" } ?: "Your verse is missing"
    yours && people.isNotEmpty() && people.all { it.sent } && free == 0 -> "Every verse is in"
    free > 0 -> count(free, "free spot")
    else -> "Full"
}

/** A cypher in a list: everyone in their order, and a ring for each spot that is free. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CypherRow(c: Cypher, session: SocialSession) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { session.open(Route.CypherPage(c.id)) }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(c.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${c.host?.label}'s cypher, ${c.facts}", style = Type.small)
        FlowRow(Modifier.padding(top = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in c.people) Face(p.who, 40.dp, Modifier.alpha(if (p.sent) 1f else 0.55f), plain = true)
            repeat(c.free) { FreeSeat(40.dp) }
        }
        Text(c.standing(), style = Type.small.copy(color = if (c.you == "asked" || c.you == "in") Colors.warn else Colors.dim))
    }
}

/** Plays something of a cypher, or pauses it. */
internal fun SocialSession.hear(key: String, path: String, title: String, artist: String, ms: Long) {
    if (player.current == key) player.toggle() else player.play(key, api.url(path), api.authHeaders(), NowPlaying(title, artist, null, ms))
}

@Composable
fun CypherScreen(session: SocialSession, id: String) {
    val load = session.load("cypher-$id") { session.api.cypher(id) }
    val c = load.value
    fun change(said: String? = null, block: suspend () -> Unit) { session.call { block(); load.again(); if (said != null) session.message = said } }
    fun invite() = session.askSome(on = "cypher:$id") { handles -> change("They have been asked") { session.api.post("/v1/cyphers/$id/invite", JSONObject().put("handles", JSONArray(handles))) } }
    val open = c?.status == "open"
    Page("Cypher", session, actions = {
        if (c != null) {
            if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("cypher", id) }, tint = Colors.warn)
            IconButton(Glyph.Share, "Share", { session.shareInChat("cypher:$id") })
            MoreMenu(buildList {
                if (c.yours && open) {
                    add("Ask people onto it" to { invite() })
                    add("!Call it off" to { session.ask("Call it off?", "Everyone in it hears, and the verses are deleted.", "Call it off") { session.call { session.api.delete("/v1/cyphers/$id"); session.back(); session.message = "Called off" } } })
                }
                if (!c.yours && open && (c.you == "in" || c.you == "sent")) add("!Give up my spot" to {
                    session.ask("Give up your spot?", if (c.you == "sent") "Your verse is taken out, and the spot is free for someone else." else "The spot is free for someone else.", "Give it up") { change("Your spot is free again") { session.api.post("/v1/cyphers/$id/leave") } }
                })
                if (!c.yours) add("Report" to { session.report("cypher", id) })
            })
        }
    }) {
        if (c == null) Ready(load, big = true) {} else {
            Box(Modifier.weight(1f)) {
                Pull(load.busy, { load.again() }) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(c.title, style = Type.h1)
                            Text("${c.facts}. " + when { c.status == "posted" -> "It is up as one song."; c.status == "ended" -> "This one was called off."; c.anyone -> "Anyone can take a free spot."; else -> "Only for people who were asked." }, style = Type.small)
                        }
                        if (c.trackId != null) Push("Hear the song", { session.open(Route.TrackPage(c.trackId)) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = Glyph.Play)
                        if (c.yourNote.isNotBlank()) Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Panel {
                                Text("${c.host?.label} would like another take", style = Type.title)
                                Text(c.yourNote, style = Type.body)
                                Text("The one you sent stays in until the new one is there.", style = Type.small)
                            }
                        }
                        if (c.status != "ended") {
                            val key = "cypherbeat:$id"
                            Row(Modifier.fillMaxWidth().clickable { session.hear(key, c.beatAudio, c.beatTitle, c.beatBy?.label ?: "", 0) }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(48.dp).clip(CircleShape).background(CypherColor.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(if (session.player.current == key && session.player.playing) Glyph.Pause else Glyph.Play, CypherColor, 22.dp) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c.beatTitle + (c.beatBy?.let { " by ${it.label}" } ?: ""), style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (c.introBars > 0) "Everyone comes in after ${c.introBars} bars, on the same ${c.bars}" else "Everyone records on the first ${c.bars} bars", style = Type.small)
                                }
                            }
                        }
                        Section("Lineup")
                        c.people.forEachIndexed { i, p -> Seat(session, c, i, p, open) { said, block -> change(said, block) } }
                        if (open) repeat(c.free) { i ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Turn(c.people.size + i + 1); FreeSeat(44.dp); Spacer(Modifier.width(12.dp)); Text("Free spot", style = Type.body.copy(color = Colors.dim))
                            }
                        }
                        if (open && c.asked.isNotEmpty()) { Section("Haven't answered yet"); for (p in c.asked) PersonRow(p, session, follow = false) }
                    }
                }
            }
            if (open) Bottom(session, c, ::invite) { said, block -> change(said, block) }
        }
    }
}

@Composable
private fun Turn(n: Int) = Text("$n", style = Type.title.copy(color = Colors.dim, fontFeatureSettings = "tnum"), textAlign = TextAlign.Center, modifier = Modifier.padding(end = 12.dp).width(20.dp))

/** One of the lineup, with what the host can do about them. */
@Composable
private fun Seat(session: SocialSession, c: Cypher, i: Int, p: Rapper, open: Boolean, change: (String?, suspend () -> Unit) -> Unit) {
    val key = "verse:${c.id}:${p.who.handle}"
    val person = "/v1/cyphers/${c.id}/person"
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Turn(i + 1)
        Face(p.who, 44.dp) { session.open(Route.ProfilePage(p.who.handle)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.who.label, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (p.note.isNotBlank()) "Asked for another take: ${p.note}" else if (p.sent) "Verse is in" else p.dueAt?.let { "${left(it)} left to send it" } ?: "Verse still to come", style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (p.verse != null) IconButton(if (session.player.current == key && session.player.playing) Glyph.Pause else Glyph.Play, "Play ${p.who.label}'s verse", { session.hear(key, p.verse, "${p.who.label}'s verse", c.title, p.ms) }, tint = Colors.accent)
        if (c.yours && open) IconButton(Glyph.Up, "Move ${p.who.label} up", {
            if (i > 0) { val list = c.people.map { it.who.handle }.toMutableList().apply { add(i - 1, removeAt(i)) }; change(null) { session.api.call("PUT", "/v1/cyphers/${c.id}/order", JSONObject().put("handles", JSONArray(list))) } }
        }, tint = if (i == 0) Colors.line else Colors.text)
        if (c.yours && open && !session.isMe(p.who)) MoreMenu(buildList {
            if (p.sent) add("Ask for another take" to {
                session.askLine("What would make it better?", "More energy on the last four bars", yes = "Ask", maxLength = 200, lines = 2) { note -> change("${p.who.label} has been asked") { session.api.post(person, "handle" to p.who.handle, "do" to "again", "note" to note) } }
            })
            add("!Take them out" to {
                session.ask("Take ${p.who.label} out?", "Their verse is deleted, and they can't take a spot in this one again.", "Take them out") { change("They're out") { session.api.post(person, "handle" to p.who.handle, "do" to "out") } }
            })
        })
    }
}

/** The one thing to do next, for whoever is looking. */
@Composable
private fun Bottom(session: SocialSession, c: Cypher, invite: () -> Unit, change: (String?, suspend () -> Unit) -> Unit) {
    val at = "/v1/cyphers/${c.id}"
    val sent = c.people.count { it.sent }
    val together = c.yours && sent >= 2
    Column(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (together) {
            Push("Put it together", {
                if (c.people.any { !it.sent }) session.ask("Put it together now?", "${count(sent, "verse")} are in. Whoever hasn't sent one isn't on it.", "Put it together", danger = false) { session.assemble(c) } else session.assemble(c)
            }, Modifier.fillMaxWidth(), icon = Glyph.Handshake, enabled = session.fetching == null)
            Text("Opens in the studio with every verse in its place. Mix it, export it and post it.", style = Type.tiny)
        }
        when {
            c.you == "in" -> Push("Record my verse", { session.recordVerse(c) }, Modifier.fillMaxWidth(), look = if (together) Look.Quiet else Look.Main, icon = Glyph.Record, enabled = session.fetching == null)
            c.you == "sent" -> Push("Record it again", { session.recordVerse(c) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Record, enabled = session.fetching == null)
            c.free > 0 -> Push(if (c.you == "asked") "I'm in" else "Take a spot", { change("The spot is yours. You have two days to send your verse") { session.api.post("$at/join") } }, Modifier.fillMaxWidth(), icon = Glyph.Check)
            else -> Text("Every spot is taken.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        if (c.you == "asked") Push("Not this time", { change("All right") { session.api.post("$at/leave") } }, Modifier.fillMaxWidth(), look = Look.Quiet)
        if (c.yours && !together && c.free > 0) Push("Ask people onto it", invite, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Follow)
        if (c.you == null && c.free > 0) Text("With your spot you say yes to being on the song.", style = Type.tiny)
    }
}

/** Several people, looked for while you type. */
internal fun SocialSession.askSome(about: String = "They say yes themselves, by taking a spot.", on: String = "", onYes: (List<String>) -> Unit) = show { close ->
    var list by remember { mutableStateOf(emptyList<String>()) }
    SheetBody("Who should be on it?", about) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Some(this@askSome, list, on) { list = it }
            Push("Ask them", { close(); onYes(list) }, Modifier.fillMaxWidth(), enabled = list.isNotEmpty())
        }
    }
}

private class Fit(val person: Person, val track: Track, val why: List<String>)

/** People Barvis thinks could fit, each with a song to hear and why. Adding them is a tap, and asking them is another: he writes to nobody. */
@Composable
private fun Fits(session: SocialSession, on: String, list: List<String>, add: (String) -> Unit) {
    val people = session.load("fits-$on") {
        session.api.get("/v1/fits" + if (on.isEmpty()) "" else "?on=$on").list("people") { o -> Person.from(o.optJSONObject("person"))?.let { p -> o.optJSONObject("track")?.let { Fit(p, Track.from(it), o.strings("why")) } } }.filterNotNull()
    }.value.orEmpty().filter { it.person.handle !in list }
    if (people.isEmpty()) return
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Icon(Glyph.Ear, Colors.accent, 16.dp); Text("Barvis thinks they could fit", style = Type.small.copy(color = Colors.text)) }
        for (f in people) Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp).clickable(onClickLabel = "Hear ${f.track.title}") { session.play(f.track) }, contentAlignment = Alignment.Center) {
                Cover(f.track.cover, f.track.id, Modifier.fillMaxSize(), corner = 12.dp, peaks = f.track.peaks)
                PlayDisc(session.player.current == f.track.id && session.player.playing, 32.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Name(f.person)
                Text(f.track.title, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                for (w in f.why) Text(w, style = Type.tiny)
            }
            Push("Add", { add(f.person.handle) }, look = Look.Quiet, height = 38.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Some(session: SocialSession, list: List<String>, on: String = "", onChange: (List<String>) -> Unit) {
    var who by remember { mutableStateOf("") }
    val h = who.trim().removePrefix("@").lowercase()
    fun add(x: String) { if (x.isNotEmpty() && x !in list && list.size < 20) onChange(list + x); who = "" }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (list.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (x in list) Row(Modifier.clip(PillShape).background(Colors.raised).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("@$x", style = Type.title.copy(fontSize = 14.sp))
                IconButton(Glyph.Close, "Take @$x off", { onChange(list - x) }, size = 40.dp, icon = 15.dp, tint = Colors.dim)
            }
        }
        // A tap on somebody in the list fills the whole handle in at once: that is them.
        HandleInput(session, who) { if (it.startsWith("@") && it.length > who.length + 1) add(it.drop(1)) else who = it }
        if (h.length >= 3) Push("Add @$h", { add(h) }, look = Look.Quiet, height = 38.dp)
        if (h.isEmpty()) Fits(session, on, list) { add(it) }
    }
}

// Starting one ---------------------------------------------------------------

private val BARS = listOf(4, 8, 12, 16, 24, 32)
private val SPOTS = listOf(2, 3, 4, 5, 6, 8, 10)
private val AFTER = listOf(0, 4, 8, 16)
private const val LONGEST_S = 780

@Composable
fun NewCypherPage(session: SocialSession, route: Route.NewCypher) {
    val d = remember(route) { session.draft(route) { CypherDraft().apply { if (route.with.isNotEmpty()) invite = listOf(route.with.lowercase()) } } }
    val tag = if (route.beat != null) session.load("beat-${route.beat}") { session.api.beat(route.beat) }.value?.first else null
    LaunchedEffect(tag) { if (tag != null && d.beat == null && d.sound == null) d.use(tag) }
    DisposableEffect(Unit) { onDispose { if (session.player.current?.startsWith("try:") == true) session.player.release() } }
    val beat = d.beat
    val file = d.sound
    val state = if (file != null) readiness(session, file.file, preview = false) else ""
    val bad = file != null && session.uploads.shrink?.takeIf { it.source == file.file }?.trouble != null
    val bpm = d.bpm.toDoubleOrNull()?.takeIf { it in 40.0..240.0 }
    val bars = BARS[d.bars]
    val spots = SPOTS[d.spots]
    val after = AFTER[d.after]
    val long = if (bpm != null) (bars * spots * 240 / bpm).roundToInt() else 0
    val name = beat?.title ?: file?.let { titleOf(it.name) }
    fun pick() = session.show { close -> PickBeat(session) { b, s -> if (b != null) d.use(b) else if (s != null) d.use(s); close() } }
    fun listen() {
        val key = "try:${beat?.id ?: file?.name}"
        if (session.player.current == key) return session.player.toggle()
        if (beat?.audio != null) session.player.play(key, session.api.url(beat.audio), session.api.authHeaders(), lengthMs = beat.durationMs)
        else if (file != null) session.player.play(key, android.net.Uri.fromFile(file.file).toString(), emptyMap())
        if (after > 0 && bpm != null) session.player.seekTo((after * 240_000 / bpm).toLong())
    }
    fun body() = JSONObject().put("title", d.title.trim()).put("bpm", bpm).put("introBars", after).put("bars", bars).put("spots", spots).put("anyone", d.anyone).put("invite", JSONArray(d.invite))
    val ok = d.title.isNotBlank() && name != null && bpm != null && long <= LONGEST_S && (beat != null || d.mine && !bad)
    Page("Start a collab", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            CollabKinds(session, cypher = true, route.with, route.beat)
            Labeled("Name", d.title, { d.title = it }, "Friday round", maxLength = 60, capitals = true)
            Under("Beat") {
                if (name == null) Push("Pick a beat", ::pick, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Beat)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(if (session.player.current?.startsWith("try:") == true && session.player.playing) Glyph.Pause else Glyph.Play, "Hear where the verses start", ::listen, back = Colors.up)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (beat != null) "By ${beat.by.label}" else state, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextAction("Change", ::pick)
                }
            }
            if (name != null) Labeled("Tempo", d.bpm, { x -> d.bpm = x.filter { it.isDigit() || it == '.' } }, "BPM", maxLength = 6, hint = "Everybody's bars are counted by this, so it has to be the beat's own", type = KeyboardType.Decimal)
            Under("Verses start") { Chips(AFTER.map { if (it == 0) "Right away" else "After $it bars" }, d.after, { d.after = it }, inset = 0.dp) }
            Under("Bars each") { Chips(BARS.map { "$it" }, d.bars, { d.bars = it }, inset = 0.dp) }
            Under("Spots, with yours") {
                Chips(SPOTS.map { "$it" }, d.spots, { d.spots = it }, inset = 0.dp)
                if (bpm != null) Text(if (long > LONGEST_S) "That would be longer than a song can be. Fewer spots or fewer bars." else "About ${clock(long * 1000L)} with every spot taken", style = Type.small.copy(color = if (long > LONGEST_S) Colors.warn else Colors.dim))
            }
            SwitchRow("Anyone can take a spot", d.anyone, about = if (d.anyone) "It shows up for everyone until it is full" else "Only people you ask can see it") { d.anyone = it }
            Under("Ask people onto it") { Some(session, d.invite) { d.invite = it } }
            if (file != null) SwitchRow("This beat is mine to share", d.mine, about = "You made it, or you have the rights to it") { d.mine = it }
        }
        Column(Modifier.background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (file != null) SendButton(session, d, "Start it", ok) { session.uploads.startCypher(body().put("beatTitle", name).put("rightsOk", true), file.file) }
            else Push("Start it", {
                session.call {
                    val made = Cypher.from(session.api.post("/v1/cyphers", body().put("beatId", beat!!.id)).getJSONObject("cypher"))
                    session.player.release()
                    session.swap(Route.CypherPage(made.id))
                }
            }, Modifier.fillMaxWidth(), enabled = ok)
            Text("Everyone records over the same bars, so you can put the verses in any order. You get a spot yourself.", style = Type.tiny)
        }
    }
}

@Composable
internal fun Under(label: String, content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
    content()
}

/** A beat out of the library, or a file. */
@Composable
internal fun PickBeat(session: SocialSession, onPick: (Beat?, PickedSound?) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var asked by remember { mutableStateOf("") }
    LaunchedEffect(text) { delay(300); asked = text.trim() }
    SheetBody("Pick a beat") {
        Chips(listOf("Popular", "Saved", "Yours", "A file"), tab, { tab = it })
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(top = 10.dp)) {
            if (tab == 3) BeatChoices(session) { onPick(null, it) }
            else {
                Input(text, { text = it }, "Search beats", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), maxLength = 40, lead = Glyph.Search)
                val query = listOf("sort=top", "sort=new&saved=1", "sort=new&by=${SocialApi.q(session.me?.handle ?: "")}")[tab] + if (asked.isEmpty()) "" else "&q=${SocialApi.q(asked)}"
                Ready(session.load("pickbeat-$query") { session.api.beats(query).first }) { list ->
                    if (list.isEmpty()) Text("Nothing here yet.", style = Type.small, modifier = Modifier.padding(16.dp))
                    else Column {
                        for (b in list) Row(Modifier.fillMaxWidth().clickable { onPick(b, null) }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(b.cover, b.id, Modifier.size(48.dp), corner = 8.dp, peaks = b.peaks) {}
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(b.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(b.by.label + (b.bpm?.let { ", ${it.roundToInt()} BPM" } ?: ""), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A verse for a cypher needs no name and no picture: it's heard, and sent. */
@Composable
internal fun SendVerse(session: SocialSession, d: PostDraft, m: Mixdown, goal: Goal.Verse) {
    val key = "file:${m.file.name}"
    val hearing = session.player.current == key && session.player.playing
    val state = readiness(session, m.file, preview = false)
    val bad = session.uploads.shrink?.takeIf { it.source == m.file }?.trouble != null
    Page("Your verse", session, goal.says(), close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("This is your voice by itself. The beat and everybody else come in when it's put together, so it sounds bare here.", style = Type.body)
            Push(if (hearing) "Pause" else "Listen", { if (session.player.current == key) session.player.toggle() else session.player.play(key, android.net.Uri.fromFile(m.file).toString(), emptyMap()) }, look = Look.Quiet, icon = if (hearing) Glyph.Pause else Glyph.Play)
            Text(state, style = Type.small.copy(color = if (bad) Colors.warn else Colors.dim))
        }
        Column(Modifier.background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SendButton(session, d, "Send my verse", ok = !bad, icon = Glyph.Mic) { session.uploads.sendVerse(m.file, goal) }
            Text("You can send another take until it's put together.", style = Type.tiny)
        }
    }
}
