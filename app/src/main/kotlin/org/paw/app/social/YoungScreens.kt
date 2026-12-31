package org.paw.app.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Every newly added route is excluded from the restricted shell by default. */
internal fun youngAllows(access: YoungAccess?, route: Route): Boolean = when {
    access == null -> route != Route.YoungPost
    route == Route.YoungPost -> access.canPost
    else -> route in setOf(Route.Shelf, Route.Problem, Route.Credits, Route.Security, Route.TwoStep, Route.NewPassword)
}

private data class YoungSong(val id: String, val title: String, val artist: String, val length: Long, val saved: Boolean) {
    companion object {
        fun from(o: JSONObject) = YoungSong(o.getString("id"), o.optString("title"), o.optString("artist"), o.optLong("durationMs"), o.optBoolean("saved"))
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
    var code by remember(access) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    Panel {
        when (access.state) {
            "parent" -> if (access.group in setOf("13_15", "16_17")) {
                Text("Ask a parent or guardian", style = Type.title)
                Text("They need their own Deivox account. Give them this code to enter in Settings. Deivox checks their permission before your account opens.", style = Type.body)
                code?.let { value ->
                    Text(value, style = Type.h1)
                    Text("The code works once, for one hour.", style = Type.small)
                    Push("Copy code", { copy(context, value) }, Modifier.fillMaxWidth(), look = Look.Quiet)
                }
                Push(if (code == null) "Make a code" else "Make a new code", { session.call { code = session.api.post("/v1/me/young/code").getString("code") } }, Modifier.fillMaxWidth())
            } else Text("Accounts aren't open to your age group.", style = Type.title)
            "check" -> { Text("Almost there", style = Type.title); Text("Your parent or guardian said yes. A person at Deivox needs to check before your account opens.", style = Type.body) }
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
                    for (s in all.distinctBy { it.id }) YoungSongRow(session, s) {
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
            if (access.open) Text("Nobody can write to you, follow you or comment on your songs here.", style = Type.body)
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

// The words and version are shared with web/public/js/young.js and ages.js.
internal val parentCovers = listOf(
    "I am their parent or legal guardian, and I am 18 or over.",
    "They get a Deivox account that hears songs and uses the studio. No chats, comments, follows, links, battles or anything to buy, and nobody can write to them.",
    "Deivox keeps their handle, a scrambled password, their age group, the songs they keep and the songs they post. Their birthday is not kept, and neither is what they play.",
    "Posting songs is off until I switch it on. It is only for 16 and 17.",
    "I can take my yes back or delete the account at any time.",
)

@Composable
fun ParentPage(session: SocialSession) {
    val data = session.load("young-parent") { session.api.get("/v1/parent") }
    var code by remember { mutableStateOf("") }
    var yes by remember { mutableStateOf(false) }
    Page("Someone young you look after", session) {
        Ready(data) { d -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!d.optBoolean("on")) Text("Accounts for people under 18 are switched off.", style = Type.body)
            else Panel {
                Text("Say yes for someone", style = Type.title)
                Labeled("Their code", code, { code = it }, maxLength = 9)
                for (word in parentCovers) Text(word, style = Type.small)
                SwitchRow("All of this is right, and I say yes", yes) { yes = it }
                Push("Say yes for them", { session.guarded { data.value = session.api.post("/v1/parent", "code" to code, "agreed" to true, "words" to "1"); code = ""; yes = false } }, Modifier.fillMaxWidth(), enabled = yes && code.count { it.isLetterOrDigit() } == 8)
            }
            for (person in d.list("people") { it }) Panel {
                val h = person.getString("handle")
                Text("@$h", style = Type.title)
                Text(if (person.optBoolean("open")) "Approved" else "Waiting for Deivox to check", style = Type.small)
                if (d.optBoolean("on") && person.optBoolean("open") && person.optString("group") == "16_17") SwitchRow("May post songs", person.optBoolean("mayPost"), about = "Everyone on Deivox can hear them. Nobody can comment or write.") { on -> session.guarded { data.value = session.api.patch("/v1/parent/$h", "mayPost" to on) } }
                Push("Take back my yes", { session.ask("Take back your yes?", "Their account waits for a parent again, and posted songs come down.", "Take it back") { session.guarded { session.api.delete("/v1/parent/$h"); data.again() } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
                Push("Delete the account", { session.ask("Delete this account?", "The account and posted songs are deleted for good. Studio projects stay on their device.", "Delete it all") { session.guarded { session.api.post("/v1/parent/$h/delete"); data.again() } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
        } }
    }
}

@Composable
fun YoungPeoplePage(session: SocialSession) {
    if (session.me?.owner != true) return
    val data = session.load("young-people") { session.api.get("/v1/admin/young") }
    Page("Young people", session) {
        Ready(data) { d -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Approve only after checking that the grown-up is their parent or legal guardian. A code alone is not proof. Do not collect identity documents here.", style = Type.body)
            for (p in d.list("people") { it }) Panel {
                val h = p.getString("handle")
                Text("@$h — ${p.optString("group")}", style = Type.title)
                Text("Parent or guardian: @${p.optString("parent")}", style = Type.small)
                if (d.optBoolean("on") && !p.optBoolean("open")) Push("Approve", { session.ask("Open @$h?", "Confirm you have verified their parent or guardian.", "Open it", danger = false) { session.guarded { data.value = session.api.post("/v1/admin/young", "handle" to h, "ok" to true) } } }, Modifier.fillMaxWidth())
                Push("Send back for permission", { session.ask("Send @$h back?", "The account waits for a parent again.", "Send back") { session.guarded { data.value = session.api.post("/v1/admin/young", "handle" to h, "ok" to false) } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
        } }
    }
}
