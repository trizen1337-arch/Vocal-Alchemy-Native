package org.paw.app.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Every newly added route is excluded from the restricted shell by default. */
internal fun youngAllows(access: YoungAccess?, route: Route): Boolean = when {
    access == null -> route != Route.YoungPost && route != Route.YoungChat
    route == Route.YoungPost -> access.canPost
    route == Route.YoungChat -> access.canChat
    else -> route in setOf(Route.Shelf, Route.Problem, Route.Credits, Route.Security, Route.TwoStep, Route.NewPassword)
}

private data class YoungSong(val id: String, val title: String, val artist: String, val length: Long, val saved: Boolean, val ours: Boolean) {
    companion object {
        fun from(o: JSONObject) = YoungSong(o.getString("id"), o.optString("title"), o.optString("artist"), o.optLong("durationMs"), o.optBoolean("saved"), o.optBoolean("ours"))
    }
}
private fun JSONObject.youngSongs() = list("songs", YoungSong::from)

@Composable
private fun YoungSongRow(session: SocialSession, song: YoungSong, shelf: Boolean = false, actions: @Composable () -> Unit = {}) {
    val path = if (shelf) "/v1/shelf/${song.id}/audio" else "/v1/young/songs/${song.id}/audio"
    val key = "young:$path"
    Panel {
        Text(song.title, style = Type.title)
        Text(song.artist, style = Type.small)
        Push(if (session.player.current == key && (session.player.playing || session.player.loading)) "Pause" else "Play", {
            if (session.player.current == key) session.player.toggle()
            else {
                session.stopPlaying()
                // No adult queue, recommendation, listener history or completion receipt.
                session.player.play(key, session.api.url(path), session.api.authHeaders(), lengthMs = song.length)
            }
        }, Modifier.fillMaxWidth(), look = Look.Quiet)
        actions()
    }
}

@Composable
private fun YoungWaiting(session: SocialSession, access: YoungAccess) {
    var email by remember(access) { mutableStateOf("") }
    var again by remember(access) { mutableStateOf(false) }
    val known = access.group in setOf("13_15", "16_17")
    Panel {
        when {
            access.state == "asked" && !again -> {
                Text("We wrote to your parent or guardian", style = Type.title)
                Text("Ask them to open the mail from Deivox and say yes. It can land in their spam folder. The link works for 7 days.", style = Type.body)
                Push("Send it again, or to another address", { again = true }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
            known && access.state in setOf("parent", "asked") -> {
                Text("Ask a parent or guardian", style = Type.title)
                Text("Type in their email address. We send them a link where they say yes, and decide whether you can post songs and use the chat. We don't keep the address.", style = Type.body)
                Labeled("Their email address", email, { email = it }, maxLength = 254, type = KeyboardType.Email)
                Push("Send it", { session.call { session.api.post("/v1/me/young/parent", "email" to email.trim()); session.refreshMe(); session.message = "Sent" } }, Modifier.fillMaxWidth(), enabled = Regex("\\S+@\\S+\\.\\S+").matches(email.trim()))
            }
            else -> { Text("Accounts aren't open to your age group", style = Type.title); Text("Your studio works on this device. Your songs stay available to save or delete under Me. If your age is wrong, use Something isn't working. Please don't send identity documents.", style = Type.body) }
        }
        Push("Look again", { session.refreshMe() }, Modifier.fillMaxWidth(), look = Look.Quiet)
    }
}

@Composable
private fun StopYoungOnExit(session: SocialSession) {
    DisposableEffect(session) {
        onDispose { if (session.player.current?.startsWith("young:") == true) session.stopPlaying() }
    }
}

@Composable
fun YoungSongsPage(session: SocialSession) {
    StopYoungOnExit(session)
    val access = session.young ?: return
    Page("Songs", session, root = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!access.open) YoungWaiting(session, access)
            else {
                if (access.canChat) Push("Open the chat", { session.open(Route.YoungChat) }, Modifier.fillMaxWidth())
                var list by remember(access) { mutableStateOf("new") }
                val data = session.load("young-songs-${access.group}-$list") { session.api.get("/v1/young/songs?list=$list") }
                var extra by remember(list, data.value) { mutableStateOf(emptyList<YoungSong>()) }
                var cursor by remember(list, data.value) { mutableStateOf(data.value?.optLong("next")?.takeIf { it > 0 }) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((k, title) in listOf("new" to "New", "picked" to "Picked", "saved" to "Kept")) Push(title, { list = k }, Modifier.weight(1f), look = if (list == k) Look.Main else Look.Quiet)
                }
                Ready(data) { d ->
                    val all = d.youngSongs() + extra
                    if (all.isEmpty()) Text("No songs here yet.", style = Type.body)
                    val shown = all.distinctBy { it.id }
                    for ((i, s) in shown.withIndex()) {
                        if (list == "new" && s.ours != shown.getOrNull(i - 1)?.ours) Text(if (s.ours) "From people your age" else "More clean songs", style = Type.title)
                        YoungSongRow(session, s) {
                        Push(if (s.saved) "Remove from kept" else "Keep song", {
                            session.call {
                                val path = "/v1/young/songs/${s.id}/save"
                                if (s.saved) session.api.delete(path) else session.api.put(path)
                                session.forgetKept("young-songs-${access.group}-saved")
                                data.again()
                            }
                        }, Modifier.fillMaxWidth(), look = Look.Quiet)
                        TextAction("Report song", { session.report("track", s.id) })
                        }
                    }
                    cursor?.let { after -> Push("More songs", { session.call { val next = session.api.get("/v1/young/songs?list=$list&before=$after"); extra = extra + next.youngSongs(); cursor = next.optLong("next").takeIf { it > 0 } } }, Modifier.fillMaxWidth(), look = Look.Quiet) }
                }
            }
            val features = session.load("features") { session.api.features() }.value
            if (features?.kidsShelf == true) Push("Songs checked for children", { session.open(Route.Shelf) }, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

@Composable
fun ShelfSongsPage(session: SocialSession) {
    StopYoungOnExit(session)
    val data = session.load("kids-shelf") { session.api.get("/v1/shelf") }
    Page("Songs checked for children", session) {
        Ready(data) { d -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!d.optBoolean("on")) Text("The shelf isn't open yet.", style = Type.body)
            else {
                Text("A person checked each of these songs. Songs stop at their end.", style = Type.small)
                for (s in d.youngSongs()) YoungSongRow(session, s, shelf = true) {
                    TextAction("Report song", { session.ask("Report this song?", "It will come off the shelf until someone checks it. No account or personal details are needed.", "Report song", danger = false) { session.call { session.api.post("/v1/shelf/${s.id}/report"); session.stopPlaying(); data.again(); session.message = "Thank you for telling us" } } })
                }
            }
        } }
    }
}

@Composable
fun YoungMePage(session: SocialSession) {
    StopYoungOnExit(session)
    val access = session.young ?: return
    val p = session.me ?: return
    val context = LocalContext.current
    val data = session.load("young-mine") { session.api.get("/v1/young/mine") }
    Page("Me", session, root = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("@${p.handle}", style = Type.h1)
            if (access.canPost) Push("Post a song", { session.open(Route.YoungPost) }, Modifier.fillMaxWidth())
            Text("Your songs", style = Type.title)
            Ready(data) { d ->
                if (d.youngSongs().isEmpty()) Text("No posted songs yet.", style = Type.small)
                for (s in d.youngSongs()) YoungSongRow(session, s) {
                    TextAction("Save to this device", { session.call { val path = saveToDownloads(context, session.api, "/v1/young/songs/${s.id}/audio", "${s.title}.ogg", "audio/ogg"); session.message = "Saved to $path" } })
                    TextAction("Delete song", { session.ask("Delete this song?", "The posted song is deleted for good. Your studio project stays.", "Delete") { session.guarded { session.stopPlaying(); session.api.delete("/v1/young/songs/${s.id}"); data.again() } } })
                }
            }
            Text("Your account", style = Type.title)
            if (access.open) Text("Nobody can write to you privately, follow you or comment on your songs. Your parent or guardian decides whether you can post songs (${if (access.canPost) "on" else "off"}) and use the chat (${if (access.canChat) "on" else "off"}). They can get a new link for that at ${session.api.url("/parent").substringAfter("://")}.", style = Type.body)
            if (access.canChat) MenuRow("Show everyone in the chat again", Glyph.Eye, about = "Brings back people you hid") { session.call { session.api.delete("/v1/young/hidden"); session.message = "Everyone shows again" } }
            MenuRow("Sign-in and safety", Glyph.Shield, arrow = true) { session.open(Route.Security) }
            MenuRow("House rules", Glyph.Shield) { openLink(context, session.api.url("/rules")) }
            MenuRow("Privacy", Glyph.Lock) { openLink(context, session.api.url("/privacy")) }
            MenuRow("Something isn't working", Glyph.Flag, arrow = true) { session.open(Route.Problem) }
            MenuRow("Sign out", Glyph.Leave) { session.ask("Sign out?", "The studio and your songs stay on this device.", "Sign out", danger = false) { session.signout() } }
            MenuRow("Delete my account", Glyph.Trash) { session.ask("Delete your account?", "Your account and posted songs are deleted for good. Your studio projects stay on this device.", "Delete it all") { session.deleteAccount() } }
        }
    }
}

@Composable
fun YoungPostPage(session: SocialSession) {
    if (session.young?.canPost != true) return
    var mix by remember { mutableStateOf<Mixdown?>(null) }
    var title by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf(false) }
    var clean by remember { mutableStateOf(false) }
    var safe by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val m = mix
    Page("Post a song", session, close = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (m == null) SongChoices(session) { mix = it; title = nameFor(it.song).take(60) }
            else {
                Text(m.file.name, style = Type.title)
                TextAction("Change song", { if (!sending) { mix = null; mine = false; clean = false; safe = false } })
                Text("Only other people under 18 on Deivox can hear it, and they see your handle. Nobody can comment. If somebody reports it, it comes down until a person has looked.", style = Type.small)
                Labeled("Title", title, { title = it }, maxLength = 60, capitals = true)
                SwitchRow("This is my own song", mine) { mine = it }
                SwitchRow("No explicit words", clean) { clean = it }
                SwitchRow("Nothing identifies me or anyone else", safe, about = "No school, full names, addresses, phone numbers or other identifying details") { safe = it }
                Push(if (sending) "Sending song…" else "Post song", {
                    if (!sending && session.young?.canPost == true) {
                        sending = true
                        val account = session.token
                        val songTitle = title.trim()
                        session.call {
                            val dir = File(session.appContext.cacheDir, "young-${System.nanoTime()}")
                            try {
                                val made = withContext(Dispatchers.IO) { dir.mkdirs(); OpusExport.make(m.file, dir, false) }
                                if (session.token != account || session.young?.canPost != true) return@call
                                val at = session.api.post("/v1/young/songs", "title" to songTitle, "durationMs" to made.durationMs, "peaks" to made.peaks, "beatId" to m.beat?.id, "agreed" to true).getString("audioUpload")
                                if (session.token != account || session.young?.canPost != true) return@call
                                session.api.upload(at, made.song, "audio/ogg")
                                if (session.token != account) return@call
                                session.forgetKept("young-mine")
                                session.back(); session.message = "Song posted"
                            } finally { withContext(Dispatchers.IO) { dir.deleteRecursively() }; sending = false }
                        }
                    }
                }, Modifier.fillMaxWidth(), enabled = !sending && title.isNotBlank() && mine && clean && safe)
            }
        }
    }
}

/** The open rooms of Deivox. The server leaves out what doesn't fit, both ways (youngRooms.js there). */
@Composable
fun YoungChatPage(session: SocialSession) {
    if (session.young?.canChat != true) return
    val rooms = session.load("young-rooms") { session.api.get("/v1/young/rooms") }
    var at by remember { mutableStateOf<String?>(null) }
    Page("Chat", session) {
        Ready(rooms) { d ->
            val list = d.list("rooms") { it.getString("id") to it.optString("name") }
            val room = at ?: list.firstOrNull()?.first
            Column(Modifier.fillMaxSize()) {
                if (list.size > 1) Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((id, name) in list) Push(name, { at = id }, Modifier.weight(1f), look = if (room == id) Look.Main else Look.Quiet) }
                if (room == null) Text("No room is open. Look again later.", Modifier.padding(16.dp), style = Type.body) else key(room) { YoungRoom(session, room) }
            }
        }
    }
}

private data class YoungLine(val id: String, val by: String, val body: String, val at: Long, val mine: Boolean)
private fun JSONObject.youngLines() = list("messages") { YoungLine(it.getString("id"), it.optString("by"), it.optString("body"), it.optLong("at"), it.optBoolean("mine")) }

@Composable
private fun YoungRoom(session: SocialSession, id: String) {
    val path = "/v1/young/rooms/$id/messages"
    val data = session.load("young-room-$id") { session.api.get(path) }
    var text by remember { mutableStateOf("") }
    var older by remember { mutableStateOf(emptyList<YoungLine>()) }
    var next by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(id) { while (true) { delay(10_000); data.again() } }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Grown-ups write here too. Keep to music, and never say how old you are or where you live. If somebody asks, report it and tell your parent. Links, other apps and explicit words are left out, but a filter misses things.", style = Type.small)
        Ready(data) { d ->
            val now = d.youngLines()
            val all = older.filter { o -> now.none { it.id == o.id } } + now
            val before = if (older.isEmpty()) d.optLong("next").takeIf { it > 0 } else next
            before?.let { b -> Push("Earlier", { session.call { val r = session.api.get("$path?before=$b"); older = r.youngLines() + older.ifEmpty { now }; next = r.optLong("next").takeIf { it > 0 } } }, Modifier.fillMaxWidth(), look = Look.Quiet) }
            if (all.isEmpty()) Text("Quiet right now. Say what you're working on.", style = Type.body)
            for (m in all) Column {
                Text("${if (m.mine) "You" else m.by}, ${ago(m.at)}", style = Type.small)
                Text(m.body, style = Type.body)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (m.mine) TextAction("Delete", { session.call { session.api.delete("$path/${m.id}"); older = older.filter { it.id != m.id }; data.again() } })
                    else {
                        TextAction("Report", { session.report("room_message", m.id) })
                        TextAction("Hide ${m.by}", { session.ask("Hide everything from ${m.by}?", "They no longer see what you write either. You can bring everyone back under Me.", "Hide", danger = false) { session.call { session.api.put("$path/${m.id}/hide"); older = older.filter { it.by != m.by }; data.again() } } })
                    }
                }
            }
        }
        Labeled("Your message", text, { text = it }, maxLength = 400, capitals = true)
        Push("Send", { session.call { session.api.post(path, "body" to text.trim()); text = ""; data.again() } }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
    }
}

@Composable
fun YoungPeoplePage(session: SocialSession) {
    if (session.me?.owner != true) return
    val data = session.load("young-people") { session.api.get("/v1/admin/young") }
    Page("Young people", session) {
        Ready(data) { d -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("A yes comes from whoever reads the address they gave. Nobody has checked that it's a parent. Send somebody back if you doubt it. Don't ask for papers.", style = Type.body)
            for (p in d.list("people") { it }) Panel {
                val h = p.getString("handle")
                Text("@$h, ${p.optString("group").replace("_", " to ")}", style = Type.title)
                Text(if (p.optBoolean("open")) "Said yes. Posting is ${if (p.optBoolean("mayPost")) "on" else "off"}, the chat is ${if (p.optBoolean("mayChat")) "on" else "off"}." else "Waits for an answer.", style = Type.small)
                Push("Send them back", { session.ask("Send @$h back?", "Their account waits for a parent again. Their songs and messages come down.", "Send back") { session.guarded { data.value = session.api.post("/v1/admin/young", "handle" to h, "ok" to false) } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
        } }
    }
}
