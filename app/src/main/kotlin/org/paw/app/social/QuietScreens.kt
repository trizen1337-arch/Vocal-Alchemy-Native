package org.paw.app.social

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.ui.Colors

// Quiet pages: songs for people who have the link, and nobody else. A grown-up
// runs them from their own account and types the password for every change, so
// whoever holds the phone can't post by themselves. The website has the same
// (web/public/js/quiet.js); the page behind the link is always the website's.

/** Which of the parts that can be switched are on. An older server knows none of them. */
data class Features(val safety: Boolean = false, val quiet: Boolean = false, val blindBattles: Boolean = false, val youngGroups: List<String> = emptyList(), val kidsShelf: Boolean = false)

data class QuietSong(val id: String, val title: String, val look: Int, val durationMs: Long, val beat: String, val plays: Int)
data class QuietPage(val id: String, val name: String, val look: Int, val paused: Boolean, val link: String?, val yours: Boolean, val songs: List<QuietSong>) {
    companion object {
        fun from(o: JSONObject) = QuietPage(
            o.getString("id"), o.optString("name"), o.optInt("look"), o.optBoolean("paused"), o.str("link"), o.optBoolean("yours", true),
            o.list("songs") { QuietSong(it.getString("id"), it.optString("title"), it.optInt("look"), it.optLong("durationMs"), it.optString("beat"), it.optInt("plays")) },
        )
    }
}
data class QuietHome(val on: Boolean = false, val invited: Boolean = false, val most: Int = 0, val pages: List<QuietPage> = emptyList())
data class QuietPerson(val handle: String, val pages: Int, val songs: Int)

private suspend fun <T> orNothing(nothing: T, ask: suspend () -> T): T = try { ask() } catch (e: ApiException) { if (e.status == 404) nothing else throw e }
suspend fun SocialApi.features(): Features = orNothing(Features()) { get("/v1/features").let { Features(it.optBoolean("safety"), it.optBoolean("quiet"), it.optBoolean("blindBattles"), it.optJSONObject("ages")?.optJSONArray("groups")?.let { a -> (0 until a.length()).map { n -> a.optString(n) }.filter { g -> g in setOf("13_15", "16_17") } }.orEmpty(), it.optJSONObject("ages")?.optBoolean("shelf") == true) } }
suspend fun SocialApi.quiet(): QuietHome = orNothing(QuietHome()) { get("/v1/quiet").let { QuietHome(it.optBoolean("on"), it.optBoolean("invited"), it.optInt("most"), it.list("pages", QuietPage::from)) } }

private val LOOKS = listOf(
    0xFF4A3F8F to 0xFF55D4E6, 0xFF1D5F7A to 0xFFEDBB5F, 0xFF7A2F55 to 0xFFFFB3C7, 0xFF2C6B4F to 0xFFC8F08F,
    0xFF8A4B1F to 0xFFFFD9A0, 0xFF263052 to 0xFFA496FF, 0xFF5B2A7A to 0xFFFFE27A, 0xFF0F5C5C to 0xFFFF9E7A,
)

/** A drawn cover, as the server draws them (social/worker/src/quiet.js, drawn): nobody has to put up a photo. */
@Composable
private fun Drawn(look: Int, modifier: Modifier, round: Boolean = false) {
    val (back, front) = LOOKS[look.coerceIn(LOOKS.indices)].let { Color(it.first) to Color(it.second) }
    Canvas(modifier.clip(if (round) CircleShape else RoundedCornerShape(12.dp))) {
        val u = size.width / 200f
        drawRect(back)
        when (look % 4) {
            0 -> repeat(5) { drawCircle(front.copy(alpha = 1f - it * 0.17f), (18 + it * 18) * u, center, style = Stroke(6 * u)) }
            1 -> listOf(50, 90, 130, 70, 110, 150, 60).forEachIndexed { i, h -> drawRoundRect(front, Offset((24 + i * 22) * u, (100 - h / 2f) * u), Size(12 * u, h * u), CornerRadius(6 * u)) }
            2 -> {
                drawPath(Path().apply { moveTo(20 * u, 130 * u); quadraticTo(60 * u, 40 * u, 100 * u, 100 * u); quadraticTo(140 * u, 160 * u, 180 * u, 70 * u) }, front, style = Stroke(14 * u, cap = StrokeCap.Round))
                drawCircle(front, 14 * u, Offset(60 * u, 150 * u))
            }
            else -> repeat(9) { drawCircle(front, (8 + (it * 5) % 13) * u, Offset((50 + it % 3 * 50) * u, (50 + it / 3 * 50) * u)) }
        }
    }
}

@Composable
private fun LookPick(look: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Cover", style = Type.small.copy(color = Colors.text))
        for (row in LOOKS.indices.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (n in row) Drawn(
                n,
                Modifier.weight(1f).aspectRatio(1f).border(3.dp, if (n == look) Colors.accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(4.dp)
                    .semantics { contentDescription = "Cover ${n + 1}" }.clickable { onPick(n) },
            )
        }
    }
}

/** Name and cover of a page, new or not. */
private fun SocialSession.quietForm(title: String, name: String, look: Int, onYes: (String, Int) -> Unit) = show { close ->
    var called by remember { mutableStateOf(name) }
    var cover by remember { mutableIntStateOf(look) }
    SheetBody(title, "Pick a stage name. No real names, schools or places.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Labeled("Stage name", called, { called = it }, maxLength = 40, capitals = true)
            LookPick(cover) { cover = it }
            Push("Save", { close(); onYes(called.trim(), cover) }, Modifier.fillMaxWidth(), enabled = called.isNotBlank())
        }
    }
}

@Composable
fun QuietPagesPage(session: SocialSession) {
    val load = session.load("quiet") { session.api.quiet() }
    val d = load.value
    val make = {
        session.quietForm("New quiet page", "", (0..7).random()) { name, look ->
            session.guarded { val p = QuietPage.from(session.api.post("/v1/quiet/pages", "name" to name, "look" to look).getJSONObject("page")); load.again(); session.open(Route.QuietPageRoute(p.id)) }
        }
    }
    Page("Quiet pages", session, actions = { if (d != null && d.invited && d.pages.size < d.most) IconButton(Glyph.Plus, "New quiet page", make) }) {
        Ready(load) { q ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                if (!q.on || !q.invited) Empty(Glyph.Lock, "By invitation for now", "A quiet page holds songs that only people with your link can hear.")
                else {
                    Text("Only people you give the link can listen. Nobody can comment, write to you or follow, and your name isn't on it.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    for (p in q.pages) MenuRow(p.name, about = if (p.paused) "Closed while the team has a look" else count(p.songs.size, "song") + if (p.link == null) ", the link is closed" else "", trail = { Drawn(p.look, Modifier.size(44.dp), round = true) }) { session.open(Route.QuietPageRoute(p.id)) }
                    if (q.pages.isEmpty()) Empty(Glyph.Lock, "No quiet page yet", "Give it a stage name and a drawn cover, then add songs.", "Make one") { make() }
                }
            }
        }
    }
}

@Composable
fun QuietPageScreen(session: SocialSession, id: String) {
    val load = session.load("quiet-$id") { QuietPage.from(session.api.get("/v1/quiet/pages/$id").getJSONObject("page")) }
    val context = LocalContext.current
    fun change(says: String, vararg what: Pair<String, Any?>) = session.guarded { load.value = QuietPage.from(session.api.patch("/v1/quiet/pages/$id", *what).getJSONObject("page")); session.message = says }
    Page(load.value?.name ?: "Quiet page", session, "Only people with the link") {
        Ready(load) { p ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Drawn(p.look, Modifier.size(72.dp), round = true)
                    Spacer(Modifier.width(14.dp))
                    Column { Text(p.name, style = Type.title); Text(count(p.songs.size, "song"), style = Type.small) }
                }
                if (p.paused) Panel { Text("Closed for now", style = Type.title); Text("Somebody with the link said something is wrong. The page opens again when the team has looked at it.", style = Type.small) }
                val add = { session.open(Route.QuietSongRoute(id)) }
                if (p.yours && !p.paused) {
                    Section("The link")
                    if (p.link != null) {
                        Panel {
                            Text("Whoever has it can listen. Give it to family, not to a group chat.", style = Type.small)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Push("Send it", { sendOut(context, p.link) }, Modifier.weight(1f), icon = Glyph.Share)
                                Push("Copy it", { copy(context, p.link); session.message = "Copied" }, Modifier.weight(1f), look = Look.Quiet)
                            }
                        }
                        MenuRow("Make a new link", Glyph.Refresh, about = "The old one stops working at once") { session.ask("Make a new link?", "Everyone who has the old one is out until you send them the new one.", "Make a new one", danger = false) { change("The old link no longer works", "link" to "new") } }
                        MenuRow("Close the link", Glyph.Lock, about = "Nobody can listen until you open it again") { change("It's closed", "link" to "close") }
                    } else MenuRow("Open it with a new link", Glyph.Lock, about = "It's closed, and nobody can listen") { change("It's open", "link" to "new") }
                }
                Section("Songs", if (p.yours && !p.paused && p.songs.isNotEmpty()) "Add a song" else null, onAction = add)
                for (s in p.songs) QuietSongRow(session, s, if (!p.yours) null else ({
                    session.ask("Delete “${s.title}”?", "It is deleted for good. The song in the studio stays.", "Delete it") { session.guarded { session.api.delete("/v1/quiet/songs/${s.id}"); load.again() } }
                }))
                if (p.songs.isEmpty()) Empty(Glyph.Mic, "No songs yet", "Add one from the studio, or any file on this phone.", if (p.yours && !p.paused) "Add a song" else null) { add() }
                if (p.yours) {
                    Section("The page")
                    MenuRow("Name and cover", Glyph.Edit) { session.quietForm("Name and cover", p.name, p.look) { name, look -> change("Changed", "name" to name, "look" to look) } }
                    MenuRow("Delete this page", Glyph.Trash, color = Colors.red) {
                        session.ask("Delete this page?", "The page and every song on it are deleted for good. The link stops working.", "Delete it all") { session.guarded { session.api.delete("/v1/quiet/pages/$id"); session.back(); session.message = "Deleted" } }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuietSongRow(session: SocialSession, s: QuietSong, onDelete: (() -> Unit)?) {
    val key = "quiet:${s.id}"
    val here = session.player.current == key
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Drawn(s.look, Modifier.size(56.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(s.beat.ifBlank { null }?.let { "On $it" }, "Played ${count(s.plays, "time")}").joinToString(", "), style = Type.small)
            }
            IconButton(if (here && session.player.playing) Glyph.Pause else Glyph.Play, if (here && session.player.playing) "Pause" else "Listen", {
                if (here) session.player.toggle() else session.player.play(key, session.api.url("/v1/quiet/songs/${s.id}/audio"), session.api.authHeaders(), lengthMs = s.durationMs)
            })
            if (onDelete != null) IconButton(Glyph.Trash, "Delete ${s.title}", onDelete)
        }
    }
}

/** A mix from the studio, or any file, onto a quiet page. */
@Composable
fun QuietSongPage(session: SocialSession, page: String) {
    var mix by remember { mutableStateOf<Mixdown?>(null) }
    var title by remember { mutableStateOf("") }
    var look by remember { mutableIntStateOf((0..7).random()) }
    var mine by remember { mutableStateOf(false) }
    var clean by remember { mutableStateOf(false) }
    var safe by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    val m = mix
    if (m == null) {
        Page("Add a song", session, close = true) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) { SongChoices(session) { mix = it; title = nameFor(it.song).take(60) } } }
        return
    }
    val send = {
        busy = "Getting it ready"
        session.guarded {
            try {
                busy = "Getting it ready"
                val dir = File(session.appContext.cacheDir, "quiet-${System.nanoTime()}")
                try {
                    val made = withContext(Dispatchers.IO) {
                        dir.mkdirs()
                        try { OpusExport.make(m.file, dir, false) } catch (e: IOException) { throw ApiException(-1, "bad_audio", "Couldn't read that song. Try a WAV or MP3") }
                    }
                    busy = "Sending it"
                    val at = session.api.post("/v1/quiet/pages/$page/songs", "title" to title.trim(), "look" to look, "durationMs" to made.durationMs, "peaks" to made.peaks, "beatId" to m.beat?.id, "agreed" to true).getString("audioUpload")
                    session.api.upload(at, made.song, "audio/ogg") { busy = "Sending it ${(it * 100).toInt()}%" }
                } finally { withContext(Dispatchers.IO) { dir.deleteRecursively() } }
                session.back()
                session.message = "It's on the page"
            } finally { busy = null }
        }
        Unit
    }
    Page("Add a song", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.file.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val key = "file:${m.file.name}"
                val hearing = session.player.current == key && session.player.playing
                TextAction(if (hearing) "Pause" else "Listen", { if (session.player.current == key) session.player.toggle() else session.player.play(key, Uri.fromFile(m.file).toString(), emptyMap()) })
                TextAction("Change", { session.player.release(); mix = null })
            }
            Labeled("Title", title, { title = it }, maxLength = 60, capitals = true)
            LookPick(look) { look = it }
            SwitchRow("I may share this song", mine, about = "It's mine, or I'm the parent or guardian of whoever made it") { mine = it }
            SwitchRow("No explicit words", clean, about = "I listened to all of it") { clean = it }
            SwitchRow("Nothing says who or where", safe, about = "No full names, school, street or phone number in it") { safe = it }
        }
        Push(busy ?: "Put it on the page", { session.player.release(); send() }, Modifier.fillMaxWidth().padding(16.dp), enabled = busy == null && title.isNotBlank() && mine && clean && safe)
    }
}

/** For the owner: who may have quiet pages. */
@Composable
fun QuietPeoplePage(session: SocialSession) {
    fun read(o: JSONObject) = o.list("people") { QuietPerson(it.optString("handle"), it.optInt("pages"), it.optInt("songs")) }
    val load = session.load("quiet-people") { read(session.api.get("/v1/admin/quiet")) }
    fun set(handle: String, on: Boolean) = session.guarded { load.value = read(session.api.post("/v1/admin/quiet", "handle" to handle, "on" to on)); session.message = if (on) "@$handle can make quiet pages" else "Taken back" }
    val add = { session.askWho("Who may have quiet pages?", "Let them in", "Only grown-ups you know. They can post songs that people with their link can hear.") { set(it, true) } }
    Page("Quiet pages", session, actions = { IconButton(Glyph.Plus, "Let someone in", add) }) {
        Ready(load) { l ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                for (x in l) MenuRow("@${x.handle}", about = "${count(x.pages, "page")}, ${count(x.songs, "song")}") { session.ask("Take it back from @${x.handle}?", "Their links stop working. Their songs stay theirs to delete.", "Take it back") { set(x.handle, false) } }
                if (l.isEmpty()) Empty(Glyph.Lock, "Nobody yet", "Quiet pages are by invitation. Let the first person in.", "Let someone in") { add() }
            }
        }
    }
}
