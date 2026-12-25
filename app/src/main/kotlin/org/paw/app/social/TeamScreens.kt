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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.io.IOException
import org.json.JSONObject
import org.paw.app.ui.Colors

// For whoever runs Deivox: what still has to be done before it opens, what
// people reported, contests, news, and who may help.

@Composable
fun TeamPage(session: SocialSession) {
    val load = session.load("team") { session.api.get("/v1/admin/stats") }
    val context = LocalContext.current
    Page("Run Deivox", session) {
        Ready(load) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                val ready = s.optJSONObject("ready") ?: JSONObject()
                Panel(Modifier.padding(top = 10.dp)) {
                    Text(if (ready.optBoolean("ready")) "Ready to open" else "Before anyone can join freely", style = Type.title)
                    Done(ready.optBoolean("contact"), "An address for takedown requests", "An email for anyone whose work was used without asking. It is set on the server") {}
                    Done(ready.optBoolean("ownerPassword"), "Your own password", "So losing this phone doesn't lose Deivox") { session.open(Route.NewPassword) }
                    Done(ready.optBoolean("ownerTwoStep"), "Two-step sign-in on your account") { session.open(Route.TwoStep) }
                    Text("Joining: ${if (s.optBoolean("signups")) "open to anyone" else "by invite only"}.  Payments: ${if (s.optBoolean("payments")) "on" else "off"}.", style = Type.small)
                }
                Section("Right now")
                Tiles {
                    Tile(compact(s.optInt("users")), "people", Glyph.Person, Colors.accent)
                    Tile(compact(s.optInt("week")), "this week", Glyph.Eye, Colors.on)
                    Tile(compact(s.optInt("songs")), "songs", Glyph.Music, Colors.warn)
                    Tile(compact(s.optInt("beats")), "beats", Glyph.Beat, Colors.on)
                    Tile(compact(s.optInt("battles")), "battles", Glyph.Battle, BattleColor)
                    Tile(compact(s.optInt("crews")), "crews", Glyph.Group, FeatColor)
                }
                Panel(Modifier.padding(top = 12.dp)) {
                    val used = s.optLong("bytes"); val most = s.optLong("bytesMax").coerceAtLeast(1)
                    Row { Text("Storage", style = Type.title, modifier = Modifier.weight(1f)); Text("%.2f of %.0f GB".format(used / 1e9, most / 1e9), style = Type.small) }
                    Bar(used.toFloat() / most, color = if (used > most * 0.85) Colors.red else Colors.on, height = 7.dp)
                    Text("${count(s.optInt("files"), "file")}" + if (s.optInt("uploading") > 0) ", ${s.optInt("uploading")} going up" else "", style = Type.small)
                }
                Section("Do")
                MenuRow("Reports", Glyph.Flag, detail = s.optInt("reports").let { if (it > 0) "$it waiting" else "None" }, arrow = true) { session.open(Route.Reports) }
                MenuRow("Problems", Glyph.Info, about = "What people say went wrong with the app", detail = s.optInt("problems").let { if (it > 0) "$it waiting" else "None" }, arrow = true) { session.open(Route.Problems) }
                MenuRow("New contest", Glyph.Trophy, arrow = true) { session.open(Route.NewContest) }
                MenuRow("Write news", Glyph.News, arrow = true) { session.open(Route.NewNews) }
                if (session.me?.owner == true) MenuRow("Tell people of a new version", Glyph.Download, about = "A note over the feed, with the link", arrow = true) { session.open(Route.NewRelease) }
                MenuRow("Invite people", Glyph.Follow, about = "One code for up to 25 people") { session.call { val r = session.api.post("/v1/invites", "uses" to 25); sendOut(context, "Join me on Deivox. Invite code: ${r.getString("code")}") } }
                MenuRow("Let someone help", Glyph.Shield, about = "As an admin or a reviewer") { session.show { close -> RoleChoice(session, close) } }
                MenuRow("Help someone back in", Glyph.Key, about = "Makes a reset code that works for a day") {
                    session.askLine("Reset code", "@handle", yes = "Make it", maxLength = 21, about = "Be sure it's really them. Whoever has this code can take the account.") { who ->
                        session.guarded { val r = session.api.post("/v1/admin/password-reset", "handle" to who.removePrefix("@").lowercase()); session.show { SheetBody("Reset code for @${r.optString("handle")}", "Works once, for a day.") { Text(r.optString("code"), style = Type.h1, modifier = Modifier.padding(horizontal = 20.dp)); Push("Copy it", { copy(context, r.optString("code")); session.message = "Copied" }, Modifier.fillMaxWidth().padding(20.dp), look = Look.Quiet) } } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Done(done: Boolean, text: String, about: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !done, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (done) Glyph.Check else Glyph.Clock, if (done) Colors.green else Colors.warn, 19.dp)
        Spacer(Modifier.width(12.dp))
        Column { Text(text, style = Type.body.copy(color = if (done) Colors.dim else Colors.text)); if (about != null && !done) Text(about, style = Type.tiny) }
    }
}

@Composable
private fun RoleChoice(session: SocialSession, close: () -> Unit) {
    var who by remember { mutableStateOf("") }
    var role by remember { mutableIntStateOf(0) }
    val roles = listOf("reviewer" to "Reviewer", "admin" to "Admin", "user" to "Neither")
    SheetBody("Let someone help", "Reviewers write the reviews people order. Admins handle reports, contests and news. Only the owner makes admins.") {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HandleInput(session, who) { who = it }
            Chips(roles.map { it.second }, role, { role = it }, inset = 0.dp)
            Push("Save", { close(); session.guarded { session.api.post("/v1/admin/roles", "handle" to who.trim().removePrefix("@").lowercase(), "role" to roles[role].first); session.message = "Done" } }, Modifier.fillMaxWidth(), enabled = who.trim().length > 2)
        }
    }
}

@Composable
fun ReportsPage(session: SocialSession) {
    val load = session.load("reports") { session.api.reportQueue() }
    fun act(x: ReportItem, action: String, done: String) = session.guarded { session.api.post("/v1/admin/actions", "action" to action, "targetType" to x.targetType, "targetId" to x.targetId); load.again(); session.message = done }
    Page("Reports", session) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val list = load.value
            if (list == null) item { Ready(load) {} }
            else if (list.isEmpty()) item { Empty(Glyph.Check, "All clear", "Nothing is waiting to be looked at.") }
            else items(list, key = { it.targetType + it.targetId }) { x ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag(when (x.targetType) { "track" -> "Song"; "room_message", "message" -> "Message"; "user" -> "Person"; else -> x.targetType.replaceFirstChar { it.uppercase() } }, Colors.on)
                        Spacer(Modifier.width(8.dp))
                        Text("${count(x.reports, "report")}: ${x.reasons.joinToString(", ") { it.replace('_', ' ') }}", style = Type.small, modifier = Modifier.weight(1f))
                        if (x.status == "hidden") Tag("Hidden", Colors.warn)
                    }
                    Text(x.preview.ifBlank { "No text" }, style = Type.body, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    if (x.note.isNotBlank()) Text("\"${x.note}\"", style = Type.small)
                    if (x.ownerHandle != null) Text("by @${x.ownerHandle}", style = Type.small.copy(color = Colors.accent), modifier = Modifier.clickable { session.open(Route.ProfilePage(x.ownerHandle)) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Push(if (x.status == "hidden") "Put it back" else "It's fine", { act(x, if (x.status == "hidden" && x.targetType != "user" && x.targetType != "battle") "restore" else "dismiss", "Closed") }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
                        if (x.targetType != "user") Push("Take it down", { act(x, "remove", "It's down") }, Modifier.weight(1f), look = Look.Danger, height = 42.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (x.targetType in listOf("track", "battle", "playlist", "crew", "room", "beat")) TextAction("Look at it", { session.follow("${x.targetType}:${x.targetId}") })
                        Spacer(Modifier.weight(1f))
                        TextAction("Ban @${x.ownerHandle}", { session.ask("Ban @${x.ownerHandle}?", "They're signed out everywhere and can't come back until you lift it.", "Ban them") { act(x, "ban", "Banned") } }, color = Color(0xFFFF8A8F))
                    }
                }
            }
        }
    }
}

@Composable
fun NewContestPage(session: SocialSession) {
    var title by rememberSaveable { mutableStateOf("") }
    var rules by rememberSaveable { mutableStateOf("") }
    var prize by rememberSaveable { mutableStateOf("") }
    var credits by rememberSaveable { mutableStateOf("100, 60, 30") }
    var beatTitle by rememberSaveable { mutableStateOf("") }
    var bpm by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableIntStateOf(1) }
    var cleared by rememberSaveable { mutableStateOf(false) }
    var beat by remember { mutableStateOf<PickedSound?>(null) }
    var busy by remember { mutableStateOf(false) }
    val lengths = listOf(3, 7, 14, 30)
    val pick = rememberSoundPick(session) { s -> beat = s; if (beatTitle.isBlank()) beatTitle = titleOf(s.name); Regex("(\\d{2,3})[ _-]?bpm", RegexOption.IGNORE_CASE).find(s.name)?.let { if (bpm.isBlank()) bpm = it.groupValues[1] } }
    Page("New contest", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Labeled("Name", title, { title = it }, maxLength = 80, capitals = true)
            Labeled("Prize", prize, { prize = it }, "Crowns for the top three come on their own", maxLength = 200)
            Labeled("Credits for the first three", credits, { credits = it }, maxLength = 20, type = KeyboardType.Text, hint = "The most first. Everyone who was judged gets a few as well")
            Labeled("Rules", rules, { rules = it }, maxLength = 2000, lines = 4)
            Text("How long", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
            Chips(lengths.map { "$it days" }, days, { days = it }, inset = 0.dp)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable(onClick = pick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Beat, Colors.on, 22.dp); Text("   ${beat?.name ?: "Pick the beat"}", style = Type.title, modifier = Modifier.weight(1f)); Icon(Glyph.Right, Colors.dim, 18.dp) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(2f)) { Labeled("Beat's name", beatTitle, { beatTitle = it }, maxLength = 80) }
                Box(Modifier.weight(1f)) { Labeled("BPM", bpm, { x -> bpm = x.filter { it.isDigit() } }, maxLength = 3, type = KeyboardType.Number) }
            }
            SwitchRow("The producer allows this", cleared, about = "Everyone who enters records on it") { cleared = it }
        }
        Push(if (busy) "One moment" else "Open it", {
            busy = true
            session.guarded {
                try {
                    val now = System.currentTimeMillis()
                    val made = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try { OpusExport.make(beat!!.file, File(beat!!.file.parentFile, "contest"), false) } catch (e: IOException) { throw ApiException(-1, "bad_audio", "Couldn't read that beat") }
                    }
                    val id = session.api.post("/v1/admin/contests", "title" to title.trim(), "rules" to rules.trim(), "prize" to prize.trim(), "credits" to Regex("\\d+").findAll(credits).map { it.value.take(5).toInt() }.toList().takeIf { it.isNotEmpty() }?.let { org.json.JSONArray(it) }, "startsAt" to now, "endsAt" to now + lengths[days] * 24 * 3600_000L, "beatTitle" to beatTitle.trim(), "bpm" to bpm.toIntOrNull(), "beatCleared" to true).getString("id")
                    session.api.upload("/v1/admin/contests/$id/beat", made.song, "audio/ogg")
                    session.swap(Route.ContestPage(id))
                    session.message = "It's open"
                } finally { busy = false }
            }
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && title.trim().length >= 3 && beat != null && cleared)
    }
}

@Composable
fun NewNewsPage(session: SocialSession) {
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    var pinned by rememberSaveable { mutableStateOf(false) }
    var picture by remember { mutableStateOf<ByteArray?>(null) }
    Page("Write news", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PicturePick(session, Frame.Banner, picture, Modifier.fillMaxWidth().height(140.dp)) { picture = it }
            Labeled("Headline", title, { title = it }, maxLength = 80, capitals = true)
            Labeled("Text", body, { body = it }, maxLength = 2000, lines = 5)
            Labeled("Leads to", target, { target = it }, "contest:c_…, battle:w_…, top, clash, beatday, judge", maxLength = 60, hint = "Leave it empty if it's only to read")
            SwitchRow("Keep it at the top of the feed", pinned, about = "Until people close it") { pinned = it }
        }
        Push("Put it out", { session.call {
            val id = session.api.post("/v1/admin/news", "title" to title.trim(), "body" to body.trim(), "target" to target.trim(), "pinned" to pinned).getString("id")
            picture?.let { session.api.picture("/v1/admin/news/$id/picture", it) }
            session.back()
            session.message = "It's out"
        } }, Modifier.fillMaxWidth().padding(16.dp), enabled = title.trim().length >= 2)
    }
}

/** Reviews that were ordered, for the people who write them. */
@Composable
fun ReviewQueuePage(session: SocialSession) {
    val load = session.load("reviews") { session.api.get("/v1/reviews/queue").list("reviews") { it } }
    Page("Reviews to write", session) {
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.Edit, "Nothing to write", "Ordered reviews show up here.")
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (o in list) Panel {
                    var text by rememberSaveable(o.optString("id")) { mutableStateOf("") }
                    SongRow(Track(o.optString("trackId"), o.optString("title"), Person(""), audio = o.str("audio")), session, about = "Due in ${left(o.optLong("dueAt"))}", inset = 0.dp)
                    Input(text, { text = it }, "At least 200 characters: what works, what doesn't, what to try", maxLength = 5000, lines = 5, back = Colors.raised)
                    Push("Send it", { session.call { session.api.post("/v1/reviews/${o.optString("id")}", "body" to text.trim()); load.again(); session.message = "Sent" } }, Modifier.fillMaxWidth(), enabled = text.trim().length >= 200)
                }
            }
        }
    }
}
