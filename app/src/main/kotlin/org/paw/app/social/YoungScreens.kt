package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.ui.Colors
import java.io.File

/** Every newly added route is excluded from the restricted shell by default. */
internal fun youngAllows(access: YoungAccess?, route: Route): Boolean = when {
    access == null -> route != Route.YoungPost && route != Route.YoungChat
    route == Route.YoungPost -> access.canPost
    route == Route.YoungChat -> access.canChat
    else -> route in setOf(Route.Shelf, Route.Problem, Route.Credits, Route.Security, Route.TwoStep, Route.NewPassword, Route.Lessons)
}

internal data class YoungSong(val id: String, val title: String, val artist: String, val length: Long, val saved: Boolean, val ours: Boolean, val peaks: String = "", val at: Long = 0, val plays: Int = 0, val paused: Boolean = false, val shelf: Boolean = false) {
    val path get() = if (shelf) "/v1/shelf/$id/audio" else "/v1/young/songs/$id/audio"
    val key get() = "young:$path"
    companion object {
        fun from(o: JSONObject) = YoungSong(o.getString("id"), o.optString("title"), o.optString("artist"), o.optLong("durationMs"), o.optBoolean("saved"), o.optBoolean("ours"), o.optString("peaks"), o.optLong("at"), o.optInt("plays"), o.optBoolean("paused"))
    }
}
private fun JSONObject.youngSongs() = list("songs", YoungSong::from)
private const val DOT = "  ·  "

/** Plays one song and stops. No adult queue, recommendation, listener history or completion receipt. */
private fun SocialSession.playYoung(s: YoungSong) {
    if (player.current == s.key) return player.toggle()
    stopPlaying()
    youngSong = s
    player.play(s.key, api.url(s.path), api.authHeaders(), lengthMs = s.length, ended = { stopPlaying() })
}
@Composable
private fun SocialSession.isOn(s: YoungSong) = player.current == s.key && (player.playing || player.loading)

/** A song in a list, as it is everywhere on Deivox: tap the cover to play it. */
@Composable
private fun YoungSongRow(session: SocialSession, s: YoungSong, about: String = "${s.artist}$DOT${clock(s.length)}", trail: @Composable () -> Unit = {}) {
    val on = session.isOn(s)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(null, s.id, Modifier.size(54.dp).clickable { session.playYoung(s) }.semantics { contentDescription = "${if (on) "Pause" else "Play"} ${s.title}" }, peaks = s.peaks) { PlayDisc(on, 28.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(s.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(about, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trail()
    }
}

/** A song the size of the feed. The picture is drawn from its own sound, never the artist's own. */
@Composable
private fun YoungSongCard(session: SocialSession, s: YoungSong, saved: Boolean, onKeep: () -> Unit) {
    val player = session.player
    val here = player.current == s.key
    val on = session.isOn(s)
    Column(Modifier.fillMaxWidth().background(Colors.panel)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Face(Person(s.artist), 44.dp)
            Column(Modifier.padding(start = 10.dp)) {
                Text(s.artist, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (s.ours) "Under 18 too" else "Clean song", style = Type.tiny.copy(color = if (s.ours) Colors.green else Colors.dim))
            }
        }
        Row(Modifier.fillMaxWidth().background(Colors.well).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(10.dp))
            Text(if (here && player.positionMs > 0) "${clock(player.positionMs)} / ${clock(s.length)}" else clock(s.length), style = Type.tiny.copy(fontFeatureSettings = "tnum"))
        }
        Cover(null, s.id, Modifier.fillMaxWidth().aspectRatio(1f).clickable { session.playYoung(s) }.semantics { contentDescription = "${if (on) "Pause" else "Play"} ${s.title}" }, corner = 0.dp, peaks = s.peaks) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0x99090C15))))
            PlayDisc(on, 72.dp, back = Color.Black.copy(alpha = if (on) 0.18f else 0.42f), tint = Color.White.copy(alpha = if (on) 0.6f else 1f))
            Waveform(s.peaks, s.id, if (here) player.progress else 0f, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp).height(34.dp), onSeek = if (here) ({ f -> player.seekTo((f * player.durationMs).toLong()) }) else null)
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(if (saved) Glyph.HeartFilled else Glyph.Heart, if (saved) "Don't keep ${s.title}" else "Keep ${s.title}", onKeep, tint = if (saved) Colors.ink else Colors.text, size = 40.dp, back = if (saved) Colors.accent else Colors.up)
            Text(listOfNotNull(if (saved) "Kept" else "Keep it", if (s.at > 0) ago(s.at) else null).joinToString(DOT), style = Type.small, modifier = Modifier.weight(1f).padding(start = 10.dp))
            IconButton(Glyph.Flag, "Report ${s.title}", { session.youngReport("track", s.id) }, tint = Colors.dim)
        }
    }
}

/** What's playing, over the tabs. */
@Composable
internal fun YoungMini(session: SocialSession, last: Boolean) {
    val s = session.youngSong ?: return
    val on = session.isOn(s)
    Column(Modifier.fillMaxWidth().background(Colors.raised)) {
        Bar(session.player.progress, height = 2.dp, back = Colors.line)
        Row(Modifier.fillMaxWidth().height(MINI - 2.dp).padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(null, s.id, Modifier.size(42.dp), corner = 8.dp, peaks = s.peaks)
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                Text(s.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.artist, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(if (on) Glyph.Pause else Glyph.Play, if (on) "Pause" else "Play", { session.player.toggle() }, icon = 24.dp)
            IconButton(Glyph.Close, "Stop", { session.stopPlaying() }, tint = Colors.dim, icon = 20.dp)
        }
        if (last) Spacer(Modifier.navigationBarsPadding())
    }
}

// Staying safe -----------------------------------------------------------------------

private const val DANGER = "In danger right now? Call 911, or your own emergency number outside the US."
/** Said in their words. What the team gets is one of its own reasons, with the words beside it. */
private val WHY = listOf("harassment" to "It scares me, or bullies somebody", "sexual" to "It is sexual", "hate" to "It is hateful", "violence" to "It is violent", "self_harm" to "It is about hurting yourself", "other" to "Something else")
private val ASKS = "harassment" to "It asks who I am or where I live"

/** One tap says what is wrong and sends it. Then: what to do now. [hide] makes [by] go away. */
internal fun SocialSession.youngReport(type: String, id: String, by: String = "", hide: (() -> Unit)? = null) = show { close ->
    SheetBody("What's wrong with it?", "A person looks at it. Nobody hears who said so.") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((reason, text) in listOfNotNull(ASKS.takeIf { hide != null }) + WHY) Push(text, {
                close()
                guarded {
                    api.report(type, id, reason, text)
                    if (youngSong?.id == id) stopPlaying()
                    show { done -> SheetBody("Thank you. We got it", (if (reason == "self_harm") "If you or a friend want to hurt yourselves, call or text 988 in the US. " else "") + "If it scared you, tell your parent or another grown-up you trust. You did nothing wrong. $DANGER") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hide != null) Push("Hide everything from $by", { done(); hide() }, Modifier.fillMaxWidth())
                            Push("Done", done, Modifier.fillMaxWidth(), look = Look.Quiet)
                        }
                    } }
                }
            }, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}
/** What to do, one tap away from everywhere. */
private fun SocialSession.staySafe() = show { close ->
    SheetBody("Stay safe", "Never say who you are or where you live. If something feels wrong, stop answering and tell a grown-up you trust. $DANGER") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (Lessons.shown(appContext, true)) Push("Show me how to report", { close(); lessonFirst = "report"; open(Route.Lessons) }, Modifier.fillMaxWidth())
            Push("Close", close, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}
/** Comes up once on a phone, before anything of the chat is seen. */
@Composable
private fun BeforeChat(session: SocialSession, onRead: () -> Unit) = Asking(Glyph.Shield, "Before you chat", Colors.warn) {
    for ((g, title, about) in listOf(
        Triple(Glyph.Lock, "Keep who you are to yourself", "No full name, age, school, street or phone number."),
        Triple(Glyph.Group, "Grown-ups write here too", "Keep it about music. Nobody here needs your photo or a private talk."),
        Triple(Glyph.Flag, "Tap a message to report it", "You can hide whoever wrote it, too. Nobody hears it was you."),
        Triple(Glyph.Heart, "Feels wrong? Tell a grown-up", "Your parent, or anybody you trust. $DANGER"),
    )) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(g, Colors.on, 22.dp)
        Column(Modifier.weight(1f)) { Text(title, style = Type.title); Text(about, style = Type.small) }
    }
    Push("Got it, open the chat", onRead, Modifier.fillMaxWidth())
    if (Lessons.shown(session.appContext, true)) Push("Show me how to report", { session.lessonFirst = "report"; session.open(Route.Lessons) }, Modifier.fillMaxWidth(), look = Look.Quiet)
}

/** Something to read or fill in on its own, under a sign. */
@Composable
private fun Asking(g: Glyph, title: String, tint: Color = Colors.accent, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(76.dp).clip(CircleShape).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(g, tint, 32.dp) }
    Text(title, style = Type.h1, textAlign = TextAlign.Center)
    content()
}

@Composable
private fun YoungWaiting(session: SocialSession, access: YoungAccess) {
    var email by remember(access) { mutableStateOf("") }
    var again by remember(access) { mutableStateOf(false) }
    val known = access.group in setOf("13_15", "16_17")
    val say: @Composable (String) -> Unit = { Text(it, style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center) }
    when {
        access.state == "asked" && !again -> Asking(Glyph.Check, "We wrote to your parent or guardian") {
            say("Ask them to open the mail from Deivox and say yes. It can land in their spam folder. The link works for 7 days.")
            Push("Look again", { session.refreshMe() }, Modifier.fillMaxWidth())
            Push("Send it again, or to another address", { again = true }, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
        known && access.state in setOf("parent", "asked") -> Asking(Glyph.Group, "Ask a parent or guardian") {
            say("We send them a link where they say yes, and decide whether you can post songs and use the chat. We don't keep the address.")
            Labeled("Their email address", email, { email = it }, maxLength = 254, type = KeyboardType.Email)
            Push("Send it", { session.call { session.api.post("/v1/me/young/parent", "email" to email.trim()); session.refreshMe(); session.message = "Sent" } }, Modifier.fillMaxWidth(), enabled = Regex("\\S+@\\S+\\.\\S+").matches(email.trim()))
            Text("The studio is open while you wait.", style = Type.small)
        }
        else -> Asking(Glyph.Lock, "Accounts aren't open to your age group") {
            say("Your studio works on this device. Your songs stay available to save or delete under Me. If your age is wrong, use Something isn't working. Please don't send identity documents.")
            Push("Look again", { session.refreshMe() }, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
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
    val access = session.young ?: return
    val lessons = remember { Lessons.shown(session.appContext, true) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (lessons) Push("How it works", { session.open(Route.Lessons) }, look = Look.Fame, icon = Glyph.Help, height = 40.dp)
            Spacer(Modifier.weight(1f))
            IconButton(Glyph.Shield, "Stay safe", { session.staySafe() }, icon = 23.dp)
        }
        if (!access.open) { YoungWaiting(session, access); return@Column }
        val lists = listOf("new" to "New", "picked" to "Picked", "saved" to "Kept")
        var at by rememberSaveable { mutableIntStateOf(0) }
        Tabs(lists.map { it.second }, at, { at = it })
        val list = lists[at].first
        key(list) {
            val data = session.load("young-songs-${access.group}-$list") { session.api.get("/v1/young/songs?list=$list") }
            var extra by remember(data.value) { mutableStateOf(emptyList<YoungSong>()) }
            var cursor by remember(data.value) { mutableStateOf(data.value?.optLong("next")?.takeIf { it > 0 }) }
            val kept = remember(data.value) { mutableStateMapOf<String, Boolean>() }
            Ready(data, big = true) { d ->
                val all = (d.youngSongs() + extra).distinctBy { it.id }
                if (all.isEmpty()) Empty(if (list == "saved") Glyph.Heart else Glyph.Music, if (list == "saved") "Nothing kept yet" else "It's quiet in here", if (list == "saved") "Tap the heart on a song. Only you see what you keep." else "New songs show up here as soon as somebody posts one.")
                else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(all, key = { it.id }) { s ->
                        val saved = kept[s.id] ?: s.saved
                        YoungSongCard(session, s, saved) { session.call {
                            val path = "/v1/young/songs/${s.id}/save"
                            if (saved) session.api.delete(path) else session.api.put(path)
                            kept[s.id] = !saved
                            session.forgetKept("young-songs-${access.group}-saved")
                        } }
                    }
                    cursor?.let { after -> item { Push("More", { session.call { val next = session.api.get("/v1/young/songs?list=$list&before=$after"); extra = extra + next.youngSongs(); cursor = next.optLong("next").takeIf { it > 0 } } }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), look = Look.Quiet) } }
                }
            }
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
                for (s in d.youngSongs()) YoungSongRow(session, s.copy(shelf = true)) {
                    IconButton(Glyph.Flag, "Report ${s.title}", { session.ask("Report this song?", "It will come off the shelf until someone checks it. No account or personal details are needed.", "Report song", danger = false) { session.call { session.api.post("/v1/shelf/${s.id}/report"); session.stopPlaying(); data.again(); session.message = "Thank you for telling us" } } }, tint = Colors.dim)
                }
            }
        } }
    }
}

@Composable
fun YoungMePage(session: SocialSession) {
    val access = session.young ?: return
    val p = session.me ?: return
    val context = LocalContext.current
    val data = session.load("young-mine") { session.api.get("/v1/young/mine") }
    val songs = data.value?.youngSongs() ?: emptyList()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val (a, b) = coverColors(p.handle)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(a.copy(alpha = 0.55f), Colors.bg, b.copy(alpha = 0.35f)))))
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent, 1f to Colors.bg)))
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(bottom = 14.dp)) {
                Text("@${p.handle}", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                Spacer(Modifier.height(60.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
                    Face(Person(p.handle, p.person.displayName), 100.dp, ring = Colors.accent)
                    Column(Modifier.weight(1f).padding(start = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(p.person.displayName.ifBlank { p.handle }, style = Type.h1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (access.open) "Only people under 18 hear your songs" else "Waiting for a parent", style = Type.small)
                    }
                }
            }
        }
        Tiles {
            Tile(compact(songs.size), "songs", Glyph.Music, Color(0xFF9E8CFF))
            Tile(compact(songs.sumOf { it.plays }), "plays", Glyph.Play, Colors.warn)
            Tile(if (access.canPost) "On" else "Off", "posting", Glyph.Upload, Colors.green)
            Tile(if (access.canChat) "On" else "Off", "chat", Glyph.Chat, Colors.on)
        }
        Spacer(Modifier.height(10.dp))
        Tabs(listOf("Songs", "Account"), tab, { tab = it })
        if (tab == 0) {
            if (access.canPost && songs.isNotEmpty()) Push("Post a song", { session.open(Route.YoungPost) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), icon = Glyph.Upload)
            Ready(data) {
                if (songs.isEmpty()) Empty(Glyph.Music, "Nothing posted yet", if (access.canPost) "Export a mix in the studio, or pick a file from any app." else "The studio is yours. Your parent or guardian can switch posting on.", if (access.canPost) "Post a song" else "Open the studio") { if (access.canPost) session.open(Route.YoungPost) else session.select(Tab.Studio) }
                for (s in songs) YoungSongRow(session, s, if (s.paused) "Hidden while someone looks at a report" else "${count(s.plays, "play")}$DOT${clock(s.length)}") {
                    MoreMenu(listOf(
                        "Save to this device" to { session.call { val path = saveToDownloads(context, session.api, s.path, "${s.title}.ogg", "audio/ogg"); session.message = "Saved to $path" } },
                        "!Delete" to { session.ask("Delete this song?", "The posted song is deleted for good. Your studio project stays.", "Delete") { session.guarded { session.stopPlaying(); session.api.delete("/v1/young/songs/${s.id}"); data.again() } } },
                    ), Glyph.Dots, Colors.dim)
                }
            }
        } else {
            if (remember { Lessons.shown(context, true) }) MenuRow("How Deivox works", Glyph.Help, about = "Lessons in pictures", arrow = true) { session.open(Route.Lessons) }
            MenuRow("Stay safe and report", Glyph.Shield, about = "What to do when something feels wrong") { session.staySafe() }
            if (access.open) Text("Nobody can write to you privately, follow you or comment on your songs. Your parent or guardian decides whether you can post and use the chat.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (access.canChat) MenuRow("Show everyone in the chat again", Glyph.Eye, about = "Brings back people you hid") { session.call { session.api.delete("/v1/young/hidden"); session.message = "Everyone shows again" } }
            MenuRow("Sign-in and safety", Glyph.Key, about = "Password, two-step sign-in, devices", arrow = true) { session.open(Route.Security) }
            MenuRow("House rules", Glyph.Lyrics) { openLink(context, session.api.url("/rules")) }
            MenuRow("Privacy", Glyph.Lock) { openLink(context, session.api.url("/privacy")) }
            MenuRow("Something isn't working", Glyph.Flag, arrow = true) { session.open(Route.Problem) }
            MenuRow("Sign out", Glyph.Leave) { session.ask("Sign out?", "The studio and your songs stay on this device.", "Sign out", danger = false) { session.signout() } }
            MenuRow("Delete my account", Glyph.Trash, color = Color(0xFFFF8A8F)) { session.ask("Delete your account?", "Your account and posted songs are deleted for good. Your studio projects stay on this device.", "Delete it all") { session.deleteAccount() } }
        }
        Spacer(Modifier.height(34.dp))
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
fun YoungChatPage(session: SocialSession, root: Boolean = false) {
    if (session.young?.canChat != true) return
    var read by remember { mutableStateOf(session.flag("chat_safe")) }
    if (!read) { Page("Chat", session, root = root) { BeforeChat(session) { session.flag("chat_safe", true); read = true } }; return }
    val rooms = session.load("young-rooms") { session.api.get("/v1/young/rooms") }
    var at by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rooms.value?.list("rooms") { it.getString("id") to it.optString("name") } ?: emptyList()
    val room = list.firstOrNull { it.first == at } ?: list.firstOrNull()
    if (room == null) { Page("Chat", session, root = root) { Ready(rooms) { Empty(Glyph.Chat, "No room is open", "Look again later.") } }; return }
    Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!root) IconButton(Glyph.Back, "Back", { session.back() })
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Emblem(null, room.second, 42.dp, glyph = Glyph.Globe)
                Column(Modifier.padding(start = 11.dp)) { Text(room.second, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Filtered chat", style = Type.tiny) }
            }
        }
        if (list.size > 1) Tabs(list.map { it.second }, list.indexOf(room), { at = list[it].first })
        key(room.first) { YoungRoom(session, room.first) }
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
    val hide = { m: YoungLine -> session.call { session.api.put("$path/${m.id}/hide"); older = older.filter { it.by != m.by }; data.again(); session.message = "Hidden. They no longer see what you write either" }; Unit }
    val touched = { m: YoungLine -> session.show { close -> SheetBody(if (m.mine) "Your message" else m.by, m.body) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.mine) Push("Delete it", { close(); session.call { session.api.delete("$path/${m.id}"); older = older.filter { it.id != m.id }; data.again() } }, Modifier.fillMaxWidth(), look = Look.Danger)
            else {
                Push("Report it", { close(); session.youngReport("room_message", m.id, m.by) { hide(m) } }, Modifier.fillMaxWidth(), look = Look.Danger)
                Push("Hide everything from ${m.by}", { close(); hide(m) }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
        }
    } } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Colors.raised).clickable { session.staySafe() }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Shield, Colors.warn, 20.dp)
            Text("Grown-ups write here too. Never say your age or where you live.", style = Type.small.copy(color = Colors.text), modifier = Modifier.weight(1f).padding(horizontal = 11.dp))
            Icon(Glyph.Right, Colors.dim, 17.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { Ready(data) { d ->
            val now = d.youngLines()
            val all = older.filter { o -> now.none { it.id == o.id } } + now
            val before = if (older.isEmpty()) d.optLong("next").takeIf { it > 0 } else next
            if (all.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Empty(Glyph.Chat, "Nothing here yet", "Say what you're working on.") }
            else {
                val list = rememberLazyListState()
                LaunchedEffect(all.last().id) { if (list.firstVisibleItemIndex < 3 || all.last().mine) list.animateScrollToItem(0) }
                val shown = all.asReversed()
                LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                    itemsIndexed(shown, key = { _, m -> m.id }) { i, m ->
                        val above = shown.getOrNull(i + 1)
                        val first = above == null || above.by != m.by || above.mine != m.mine || m.at - above.at > 5 * 60_000
                        Column {
                            if (above == null || day(above.at) != day(m.at)) Text(day(m.at, "EEEE, d MMMM"), style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                            YoungBubble(m, first) { touched(m) }
                        }
                    }
                    before?.let { b -> item { Push("Earlier", { session.call { val r = session.api.get("$path?before=$b"); older = r.youngLines() + older.ifEmpty { now }; next = r.optLong("next").takeIf { it > 0 } } }, Modifier.fillMaxWidth().padding(bottom = 8.dp), look = Look.Quiet) } }
                }
            }
        } }
        InputBar(text, { text = it }, "Message", { session.call { session.api.post(path, "body" to text.trim()); text = ""; data.again() } }, maxLength = 400)
    }
}

@Composable
private fun YoungBubble(m: YoungLine, first: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(top = if (first) 9.dp else 3.dp), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        if (!m.mine) { if (first) Face(Person(m.by), 34.dp) else Spacer(Modifier.width(34.dp)); Spacer(Modifier.width(8.dp)) } else Spacer(Modifier.width(56.dp))
        Column(
            Modifier.weight(1f, fill = false).widthIn(max = 420.dp).clip(RoundedCornerShape(topStart = if (m.mine || !first) 18.dp else 5.dp, topEnd = if (m.mine && first) 5.dp else 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                .background(if (m.mine) Colors.accent.copy(alpha = 0.3f).compositeOver(Colors.raised) else Colors.raised).clickable(onClickLabel = if (m.mine) "Delete" else "Report or hide", onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        ) {
            if (!m.mine && first) Text(m.by, style = Type.small.copy(color = nameColor(m.by), fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(m.body, style = Type.body)
            Text(day(m.at, "HH:mm"), style = Type.tiny.copy(fontSize = 10.5.sp), modifier = Modifier.align(Alignment.End))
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
