package org.paw.app.social

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// Talking: with one person, in a group, or with everyone at once.

@Composable
fun ChatsPage(session: SocialSession) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    val chats = session.load("chats-$asking") { session.api.chats(asking) }
    val rooms = session.load("rooms") { session.api.rooms() }
    LaunchedEffect(session.unreadChats) { if (chats.value != null) chats.again(); if (rooms.value != null) rooms.again() }
    val waiting = rooms.value.orEmpty().sumOf { if (it.muted) 0 else it.unread }
    Page("Chats", session, actions = { IconButton(Glyph.Compose, "New chat", { session.show { close -> NewChatChoice(session, close) } }, tint = Colors.warn) }) {
        Tabs(listOf("Private", if (waiting > 0) "Public ($waiting)" else "Public"), tab, { tab = it }, color = Colors.warn)
        val busy = if (tab == 0) chats.busy else rooms.busy
        Pull(busy, { if (tab == 0) chats.again() else rooms.again() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item { Input(text, { text = it }, "Search chats", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), lead = Glyph.Search) }
                if (tab == 0) {
                    val list = chats.value
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (asking) "Asking to write to you" else "Messages", style = Type.title, modifier = Modifier.weight(1f))
                            TextAction(if (asking) "Back to messages" else if ((list?.requests ?: 0) > 0) "Requests (${list!!.requests})" else "Requests", { asking = !asking }, color = Colors.warn)
                        }
                    }
                    if (list == null) item { Ready(chats) {} }
                    else {
                        // A public chat stands under Public, joined or not.
                        val rows = list.rows.filter { it.room?.kind != "public" }.filter { text.isBlank() || (it.room?.name ?: it.person?.label ?: "").contains(text.trim(), ignoreCase = true) || it.person?.handle?.contains(text.trim(), ignoreCase = true) == true }
                        if (rows.isEmpty()) item { if (asking) Empty(Glyph.Chat, "No requests", "First messages from people you don't know wait here.") else if (text.isNotBlank()) Empty(Glyph.Search, "No chat like that", "Try a name or a @handle.") else Empty(Glyph.Chat, "No chats yet", "Write to someone from their page. The public chats are next door.", "See public chats") { tab = 1 } }
                        items(rows, key = { it.key }) { ChatLine(session, it) }
                    }
                } else {
                    val list = rooms.value?.filter { text.isBlank() || it.name.contains(text.trim(), ignoreCase = true) || it.topic.contains(text.trim(), ignoreCase = true) }
                    if (list == null) item { Ready(rooms) {} }
                    else if (list.isEmpty()) item { Empty(Glyph.Globe, "No room like that", "Open one, and anyone can walk in.", "Open a public chat") { session.open(Route.NewRoom("public")) } }
                    else items(list, key = { it.id }) { r -> RoomLine(session, r) }
                }
            }
        }
    }
}

@Composable
private fun ChatLine(session: SocialSession, row: ChatRow) {
    val r = row.room
    if (r != null) return RoomLine(session, r)
    val p = row.person ?: return
    TalkRow({ Face(p, 54.dp) }, p.label, p.verified, false, row.at, (if (row.lastMine) "You: " else "") + row.lastBody.ifBlank { "Sent something" }, row.unread, row.muted) { session.open(Route.Chat(p.handle)) }
}

@Composable
private fun RoomLine(session: SocialSession, r: Room) {
    val said = r.lastBody?.let { "${r.lastFrom ?: ""}: ${it.ifBlank { "sent something" }}" } ?: r.topic.ifBlank { "Nothing said yet" }
    TalkRow({ Emblem(r.picture, r.name, 54.dp, glyph = if (r.kind == "public") Glyph.Globe else null) }, r.name, r.official, r.kind != "public", r.lastAt, if (r.kind == "crew") "Crew chat · $said" else said, r.unread, r.muted, if (r.kind == "public" && !r.joined) count(r.members, "person", "people") else null) { session.open(Route.RoomPage(r.id)) }
}

@Composable
private fun TalkRow(face: @Composable () -> Unit, name: String, tick: Boolean, group: Boolean, at: Long, said: String, unread: Int, muted: Boolean, about: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        face()
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (group) { Icon(Glyph.Group, Colors.dim, 14.dp); Spacer(Modifier.width(5.dp)) }
                Text(name, style = Type.title.copy(fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (tick) { Spacer(Modifier.width(4.dp)); Tick(15.dp) }
                if (muted) { Spacer(Modifier.width(6.dp)); Icon(Glyph.BellOff, Colors.dim, 13.dp) }
            }
            Text(said, style = Type.small.copy(color = if (unread > 0) Colors.text else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(about ?: if (at > 0) ago(at) else "", style = Type.tiny)
            if (unread > 0) Badge(unread, color = if (muted) Colors.up else Colors.accent)
        }
    }
}

@Composable
private fun NewChatChoice(session: SocialSession, close: () -> Unit) {
    SheetBody("New chat") {
        MenuRow("Write to someone", Glyph.Person, about = "Just the two of you") { session.open(Route.NewChat) }
        MenuRow("Private group", Glyph.Group, about = "Only the people you add") { session.open(Route.NewRoom("private")) }
        MenuRow("Public chat", Glyph.Globe, about = "Anyone can find it and walk in") { session.open(Route.NewRoom("public")) }
    }
}

@Composable
fun NewChatPage(session: SocialSession) {
    var text by rememberSaveable { mutableStateOf("") }
    val q = text.trim().removePrefix("@")
    val following = session.load("follows-${session.me?.handle}-false") { session.api.follows(session.me?.handle ?: "", false) }
    val found = if (q.length >= 2) session.load("search-artists-$q") { session.api.search(q, "artists") }.value?.artists else following.value
    Page("Write to", session, close = true) {
        Input(text, { text = it }, "A name or a @handle", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), lead = Glyph.Search)
        LazyColumn(Modifier.fillMaxSize()) {
            if (found == null) item { Waiting() }
            else if (found.isEmpty()) item { Empty(Glyph.Person, if (q.length >= 2) "Nobody by that name" else "Who's it for?", if (q.length >= 2) "Check the spelling, or try their @handle." else "Search for an artist to write to.") }
            else items(found.filter { !session.isMe(it) }, key = { it.handle }) { p -> PersonRow(p, session, follow = false, onClick = { session.swap(Route.Chat(p.handle)) }) }
        }
    }
}

// A conversation -------------------------------------------------------------

/** What was said, kept up to date while it is open. */
private class Said(val path: String) {
    var lines by mutableStateOf<List<Line>?>(null)
    var talk by mutableStateOf<Talk?>(null)
    var failed by mutableStateOf<String?>(null)
    var text by mutableStateOf("")
    var replyTo by mutableStateOf<Line?>(null)
    var attach by mutableStateOf<Pair<String, String>?>(null)
    var sending by mutableStateOf(false)
    var older by mutableStateOf(false)
    var turn by mutableIntStateOf(0)

    fun take(t: Talk) {
        val byId = LinkedHashMap<String, Line>()
        lines.orEmpty().forEach { byId[it.id] = it }
        t.lines.forEach { if (it.gone) byId.remove(it.id) else byId[it.id] = it }
        lines = byId.values.sortedBy { it.at }
        talk = t
    }
}

@Composable
private fun rememberSaid(session: SocialSession, path: String): Said {
    val s = remember(path) { Said(path) }
    Work(path, s.turn) {
        while (true) {
            session.whenSeen()
            try {
                val t = session.api.talk(path, since = if (s.lines == null) 0 else s.talk?.cursor ?: 0)
                if (s.lines == null) s.older = t.more
                s.take(t)
                s.failed = null
                session.offline = false
            } catch (e: IOException) { if (s.lines == null) s.failed = e.message }
            delay(3_000)
        }
    }
    return s
}

private val NAMES = listOf(Color(0xFF7FC4FF), Color(0xFFFF9E94), Color(0xFFC1B5FF), Color(0xFFF2C76B), Color(0xFF6BD8A8), Color(0xFFF59ACB), Color(0xFFBCD96A), Color(0xFF63D2DF))
private fun nameColor(handle: String) = NAMES[Math.floorMod(handle.hashCode(), NAMES.size)]

@Composable
fun ChatPage(session: SocialSession, handle: String) {
    val s = rememberSaid(session, "/v1/messages/${SocialApi.q(handle)}")
    val with = s.talk?.with
    Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, "Back", { session.back() })
            Row(Modifier.weight(1f).clip(PillShape).clickable { session.open(Route.ProfilePage(handle)) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(with ?: Person(handle), 42.dp)
                Spacer(Modifier.width(11.dp))
                Column {
                    Name(with ?: Person(handle))
                    Text(if (with?.online == true) "Online" else s.talk?.seenAt?.takeIf { it > 0 }?.let { "Seen ${ago(it)}" + if (ago(it) == "now") "" else " ago" } ?: "@$handle", style = Type.tiny.copy(color = if (with?.online == true) Colors.green else Colors.dim))
                }
            }
            val muted = s.talk?.muted == true
            MoreMenu(listOf<Pair<String, () -> Unit>>(
                "See their page" to { session.open(Route.ProfilePage(handle)) },
                "Call to battle" to { session.open(Route.GetVerse(Goal.CallOut(handle))) },
                "Work on a song together" to { session.open(Route.NewCollab(handle)) },
                (if (muted) "Unmute" else "Mute") to { session.call { session.api.set("/v1/messages/${SocialApi.q(handle)}/mute", !muted); session.message = if (muted) "You'll hear about new messages" else "Muted"; s.turn++ } },
                "!Block" to { session.ask("Block @$handle?", "You won't see or hear each other anywhere on Deivox. They aren't told.", "Block") { session.block(handle, true); session.back() } },
            ).filterIndexed { index, _ -> s.talk?.how != "ambassador" || index !in 1..2 })
        }
        Talking(session, s, handle, room = null, Modifier.weight(1f))
        val t = s.talk
        when {
            t == null -> {}
            t.request -> Column(Modifier.background(Colors.panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${with?.label ?: "@$handle"} wants to write to you. They won't know you've read this until you say yes.", style = Type.small)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val answer = { yes: Boolean -> session.call { session.api.post("/v1/messages/${SocialApi.q(handle)}/answer", "yes" to yes); if (yes) s.turn++ else session.back() }; Unit }
                    Push("Not now", { answer(false) }, Modifier.weight(1f), look = Look.Quiet)
                    Push("Yes, write", { answer(true) }, Modifier.weight(1f))
                }
            }
            t.how == "ambassador" && t.with?.id == "system_barvis" -> BarvisChatActions(session)
            t.canPost -> { if (t.how == "request") Text("You can send one message. They'll see it as a request.", style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(Colors.panel).padding(top = 8.dp)); Typing(session, s, "Message") }
            else -> Text(if (t.how == "waiting") "Sent. You can write more once they answer." else "They only take messages from people they follow back.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(Colors.panel).padding(18.dp))
        }
    }
}

/** The four existing destinations, small and wrap-friendly instead of four competing primary actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BarvisChatActions(session: SocialSession) {
    FlowRow(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BarvisChatChip("Tutorial") { session.askBarvis(how = org.paw.app.barvis.HowTo.RecordSong) }
        BarvisChatChip("BARVIS commands") { session.askBarvis() }
        BarvisChatChip("Studio") { session.select(Tab.Studio) }
        BarvisChatChip("Discover") { session.select(Tab.Discover) }
    }
}
@Composable
private fun BarvisChatChip(label: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 44.dp).clip(PillShape).background(Colors.raised)
        .border(1.dp, Colors.line, PillShape).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = Type.title.copy(color = Colors.text, fontSize = 13.sp), softWrap = true)
    }
}

@Composable
fun RoomScreen(session: SocialSession, id: String) {
    val page = session.load("room-$id") { session.api.room(id) }
    val s = rememberSaid(session, "/v1/rooms/$id/messages")
    val r = page.value?.room
    LaunchedEffect(id) { while (true) { delay(60_000); session.whenSeen(); page.again() } }
    Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, "Back", { session.back() })
            Row(Modifier.weight(1f).clip(PillShape).clickable { session.open(Route.RoomInfo(id)) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Emblem(r?.picture, r?.name ?: "", 42.dp, glyph = if (r?.kind == "public") Glyph.Globe else null)
                Spacer(Modifier.width(11.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(r?.name ?: "", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)); if (r?.official == true) { Spacer(Modifier.width(4.dp)); Tick(15.dp) } }
                    page.value?.let { Text(if (it.online > 0) "${it.online} online" else count(it.room.members, "person", "people"), style = Type.tiny) }
                }
            }
            if (r?.joined == true) IconButton(if (r.muted) Glyph.BellOff else Glyph.Bell, if (r.muted) "Unmute" else "Mute", { session.call { session.api.set("/v1/rooms/$id/mute", !r.muted); page.again(); session.message = if (r.muted) "You'll hear about new messages" else "Muted" } }, tint = Colors.dim, icon = 20.dp)
        }
        Talking(session, s, null, r, Modifier.weight(1f))
        if (r != null && !r.joined && r.kind == "public") Push("Join the chat", { session.call { session.api.post("/v1/rooms/$id/join"); page.again(); s.turn++ } }, Modifier.fillMaxWidth().background(Colors.panel).padding(12.dp), look = Look.Fame)
        else if (s.talk?.canPost == true) Typing(session, s, "Message")
    }
}

/** The lines themselves, newest at the bottom, older ones fetched on the way up. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Talking(session: SocialSession, s: Said, handle: String?, room: Room?, modifier: Modifier) {
    val lines = s.lines
    if (lines == null) { Box(modifier.fillMaxWidth()) { if (s.failed != null) Empty(Glyph.Refresh, "Didn't load", s.failed ?: "", "Try again", Look.Quiet) { s.failed = null; s.turn++ } else Waiting() }; return }
    if (lines.isEmpty()) { Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Empty(Glyph.Chat, "Nothing here yet", if (room != null) room.topic.ifBlank { "Say the first word." } else "Say what's up.") }; return }
    val list = rememberLazyListState()
    val shown = lines.asReversed()
    val top by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 5 } }
    Work(top, s.older) {
        if (top && s.older) session.quietly { session.api.talk(s.path, before = s.lines!!.first().at) }?.let { t -> val keep = s.talk; s.older = t.more; s.take(t); s.talk = keep }
    }
    LaunchedEffect(lines.last().id) { if (list.firstVisibleItemIndex < 3 || lines.last().mine) list.animateScrollToItem(0) }
    LazyColumn(modifier.fillMaxWidth(), state = list, reverseLayout = true, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
        itemsIndexed(shown, key = { _, l -> l.id }) { i, l ->
            val before = shown.getOrNull(i + 1)
            val first = before == null || before.from?.handle != l.from?.handle || before.mine != l.mine || l.at - before.at > 5 * 60_000
            Column {
                if (before == null || day(before.at) != day(l.at)) Text(day(l.at, "EEEE, d MMMM"), style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                Bubble(session, s, l, first, handle, room)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(session: SocialSession, s: Said, l: Line, first: Boolean, handle: String?, room: Room?) {
    val context = LocalContext.current
    val base = if (room != null) "/v1/rooms/${room.id}/messages/${l.id}" else "/v1/dm/${l.id}"
    val enabled = if (room != null) s.talk?.canPost == true else !l.mine && s.talk?.how != "ambassador"
    val groups = if (l.likes > 0) listOf(ChatEmoji("❤️", l.likes, l.youLiked)) + l.reactions else l.reactions
    val selected = groups.filter { it.mine }.map { it.emoji }
    val react: (String) -> Unit = { emoji ->
        session.call {
            val path = if (emoji == "❤️") "$base/like" else "$base/reaction?emoji=${SocialApi.q(emoji)}"
            session.api.set(path, emoji !in selected)
            s.turn++
        }
    }
    val menu = {
        session.show { close ->
            SheetBody(null) {
                if (enabled) EmojiPicker(session, selected) { close(); react(it) }
                if (room != null && s.talk?.canPost == true) MenuRow("Reply", Glyph.Reply) { close(); s.replyTo = l }
                if (l.body.isNotBlank()) MenuRow("Copy", Glyph.Copy) { close(); copy(context, l.body) }
                if (l.from != null && !l.mine) MenuRow("See ${l.from.label}'s page", Glyph.Person) { session.open(Route.ProfilePage(l.from.handle)) }
                if (!l.mine) MenuRow("Report", Glyph.Flag) { close(); session.report(if (room != null) "room_message" else "message", l.id) }
                if (session.me?.isTeam == true && !l.mine && room?.kind == "public") MenuRow("Team tools", Glyph.Shield, about = "Hide it, warn or mute", tint = Colors.warn) { close(); session.teamTools("room_message", l.id) }
                if (l.canRemove) MenuRow("Delete", Glyph.Trash, color = Color(0xFFFF8A8F)) { close(); session.call { session.api.delete(base); s.lines = s.lines?.filter { it.id != l.id } } }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = if (first) 9.dp else 3.dp), horizontalArrangement = if (l.mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
        if (!l.mine && room != null) { if (first) Face(l.from ?: Person("?"), 34.dp, Modifier.align(Alignment.Top)) { l.from?.let { session.open(Route.ProfilePage(it.handle)) } } else Spacer(Modifier.width(34.dp)); Spacer(Modifier.width(8.dp)) }
        if (l.mine) Spacer(Modifier.width(56.dp))
        Column(Modifier.weight(1f, fill = false), horizontalAlignment = if (l.mine) Alignment.End else Alignment.Start) {
            Column(
                Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(topStart = if (l.mine || !first) 18.dp else 5.dp, topEnd = if (l.mine && first) 5.dp else 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                    .background(if (l.mine) Colors.accent.copy(alpha = 0.3f).compositeOver(Colors.raised) else Colors.raised).combinedClickable(onLongClick = menu, onDoubleClick = { if (enabled) react("❤️") }) {}.padding(horizontal = 13.dp, vertical = 8.dp),
            ) {
                if (!l.mine && room != null && first && l.from != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(l.from.label, style = Type.small.copy(color = nameColor(l.from.handle), fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (l.role == "owner" || l.role == "mod") { Spacer(Modifier.width(6.dp)); Tag(if (l.role == "owner") "Host" else "Mod", Colors.warn) }
                }
                l.replyTo?.let { q ->
                    Column(Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(q.name, style = Type.tiny.copy(color = Colors.on, fontWeight = FontWeight.SemiBold)); Text(q.body.ifBlank { "Deleted" }, style = Type.tiny, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                l.attach?.let { SentCard(session, it) }
                if (l.body.isNotBlank()) Words(l.body, session)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    Text(day(l.at, "HH:mm"), style = Type.tiny.copy(fontSize = 10.5.sp))
                    if (l.mine && l.read != null) { Spacer(Modifier.width(4.dp)); Icon(Glyph.Check, if (l.read) Colors.on else Colors.dim, 12.dp) }
                }
            }
            groups.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { r ->
                        Text("${r.emoji} ${r.count}", style = Type.small, modifier = Modifier.clip(PillShape)
                            .background(if (r.mine) Colors.raised else Colors.panel)
                            .clickable(enabled = enabled) { react(r.emoji) }.padding(8.dp))
                    }
                }
            }
        }
        if (enabled) IconButton(Glyph.Heart, "React to message", menu, size = 38.dp, icon = 17.dp, tint = Colors.dim)
    }
}

/** A song, beat, battle or playlist inside a message. */
@Composable
private fun SentCard(session: SocialSession, a: Attachment) {
    val here = session.player.current == (if (a.kind == "beat") "beat:${a.id}" else a.id)
    Row(Modifier.padding(vertical = 5.dp).widthIn(min = 210.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.25f)).clickable { session.follow("${a.kind}:${a.id}") }.padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(a.cover, a.id, Modifier.size(48.dp).clickable { if (a.audio != null) session.play(a) else session.follow("${a.kind}:${a.id}") }, corner = 8.dp) {
            if (a.audio != null) PlayDisc(here && session.player.playing, 28.dp) else if (a.kind == "battle") Icon(Glyph.Battle, Color.White, 22.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(a.title.ifBlank { "Battle" }, style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(when (a.kind) { "beat" -> "Beat"; "battle" -> "Battle"; "cypher" -> "Cypher"; "shared" -> "Song together"; "playlist" -> "Playlist"; else -> null }, a.by?.label).joinToString("  ·  "), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Typing(session: SocialSession, s: Said, placeholder: String) {
    s.replyTo?.let { r -> Over(Glyph.Reply, "${r.from?.label ?: "You"}: ${r.body}") { s.replyTo = null } }
    s.attach?.let { a -> Over(Glyph.Music, a.second) { s.attach = null } }
    InputBar(s.text, { s.text = it }, placeholder, {
        val body = s.text.trim()
        s.sending = true
        session.scope.launch {
            try {
                session.api.post(s.path, "body" to body.ifEmpty { null }, "attach" to s.attach?.first, "replyTo" to s.replyTo?.id)
                s.text = ""; s.attach = null; s.replyTo = null
                s.turn++
            } catch (e: IOException) { session.message = e.message } finally { s.sending = false }
        }
    }, enabled = !s.sending, ready = s.text.isNotBlank() || s.attach != null, lead = {
        Text("😀", fontSize = 22.sp, modifier = Modifier.clickable(enabled = !s.sending, onClickLabel = "Insert emoji") {
            session.show { close ->
                SheetBody("Insert emoji") {
                    EmojiPicker(session, emptyList()) { close(); if (s.text.length + it.length <= 2000) s.text += it }
                }
            }
        }.padding(8.dp))
        IconButton(Glyph.Plus, "Add a song or a beat", { session.show { close -> AttachChoice(session, close) { s.attach = it } } }, tint = Colors.accent) })
}

@Composable
private fun Over(g: Glyph, text: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Colors.panel).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(g, Colors.on, 16.dp)
        Text("  $text", style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(Glyph.Close, "Take it out", onClose, tint = Colors.dim, size = 40.dp, icon = 16.dp)
    }
}

/** What to send along: one of your songs, or a beat you saved or made. */
@Composable
private fun AttachChoice(session: SocialSession, close: () -> Unit, pick: (Pair<String, String>) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val songs = session.load("mine-posted") { session.api.userTracks(session.me?.handle ?: "") }
    val beats = session.load("beats-saved") { session.api.beats("sort=new&saved=1").first }
    val lists = session.load("my-lists") { session.api.myPlaylists() }
    SheetBody("Send along") {
        Chips(listOf("Your songs", "Saved beats", "Playlists"), tab, { tab = it })
        Column(Modifier.padding(top = 8.dp).heightIn(min = 200.dp, max = 400.dp).verticalScroll(rememberScrollState())) {
            val row: @Composable (String, String, String?, String) -> Unit = { what, title, cover, seed ->
                Row(Modifier.fillMaxWidth().clickable { close(); pick(what to title) }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Cover(cover, seed, Modifier.size(46.dp)); Spacer(Modifier.width(12.dp)); Text(title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            when (tab) {
                0 -> Ready(songs) { l -> val live = l.filter { it.status == "live" }; Column { if (live.isEmpty()) Text("Nothing posted yet.", style = Type.small, modifier = Modifier.padding(16.dp)); for (t in live) row("track:${t.id}", if (t.isPhoto) "Photo" else t.title, t.cover, t.id) } }
                1 -> Ready(beats) { l -> Column { if (l.isEmpty()) Text("No saved beats yet.", style = Type.small, modifier = Modifier.padding(16.dp)); for (b in l) row("beat:${b.id}", b.title, b.cover, b.id) } }
                else -> Ready(lists) { l -> Column { if (l.isEmpty()) Text("No playlists yet.", style = Type.small, modifier = Modifier.padding(16.dp)); for (p in l) row("playlist:${p.id}", p.title, p.cover ?: p.covers.firstOrNull(), p.id) } }
            }
        }
    }
}

// Rooms ----------------------------------------------------------------------

@Composable
fun RoomInfoPage(session: SocialSession, id: String) {
    val load = session.load("room-$id") { session.api.room(id) }
    val r = load.value?.room
    val picture = rememberPicturePick(session) { b -> val s = minOf(b.width, b.height).toFloat(); session.api.picture("/v1/rooms/$id/picture", cutPicture(b, (b.width - s) / 2, (b.height - s) / 2, s, Frame.Face)); load.again() }
    Page("About this chat", session, actions = {
        if (r != null && r.kind == "public" && session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("room", id) }, tint = Colors.warn)
        if (r != null) MoreMenu(buildList {
            if (r.canManage && r.kind != "crew") {
                add("Rename" to { session.askLine("Name", "Name it", r.name, maxLength = 40) { session.call { session.api.patch("/v1/rooms/$id", "name" to it); load.again() } } })
                add("What it's about" to { session.askLine("What it's about", "A line", r.topic, maxLength = 200, lines = 2) { session.call { session.api.patch("/v1/rooms/$id", "topic" to it); load.again() } } })
                add("Change the picture" to picture)
            }
            if (r.joined && r.kind != "crew") add("!Leave" to { session.ask("Leave ${r.name}?", if (r.kind == "public") "You can come back any time." else "Someone has to add you again.", "Leave") { session.call { session.api.post("/v1/rooms/$id/leave"); session.back(); session.back(); session.message = "You left" } } })
            if (!r.canManage) add("Report" to { session.report("room", id) })
        })
    }) {
        Ready(load) { p ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Emblem(p.room.picture, p.room.name, 92.dp, glyph = if (p.room.kind == "public") Glyph.Globe else null)
                        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(p.room.name, style = Type.h1, textAlign = TextAlign.Center); if (p.room.official) { Spacer(Modifier.width(6.dp)); Tick(20.dp) } }
                        Text("${count(p.room.members, "person", "people")}, ${p.online} online", style = Type.small)
                        if (p.room.topic.isNotBlank()) Text(p.room.topic, style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                if (p.room.canManage && p.room.kind == "private") item { MenuRow("Add someone", Glyph.Follow) { session.open(Route.AddToRoom(id)) } }
                item { Section("Who's in") }
                items(p.people, key = { it.person.handle }) { m ->
                    PersonRow(m.person, session, follow = false, about = when (m.role) { "owner" -> "Host"; "mod" -> "Keeps it clean"; else -> null }, trail = {
                        if (p.room.canManage && !session.isMe(m.person) && m.role != "owner" && p.room.kind != "crew") MoreMenu(listOf(
                            (if (m.role == "mod") "Not a mod any more" else "Make them a mod") to { session.call { session.api.post("/v1/rooms/$id/mods", "handle" to m.person.handle, "on" to (m.role != "mod")); load.again() } },
                            "!Take them out" to { session.call { session.api.delete("/v1/rooms/$id/members/${m.person.handle}"); load.again() } },
                        ), Glyph.Dots, Colors.dim, 40.dp)
                    })
                }
            }
        }
    }
}

@Composable
fun AddToRoomPage(session: SocialSession, id: String) {
    var who by rememberSaveable { mutableStateOf("") }
    Page("Add someone", session, close = true) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            HandleInput(session, who) { who = it }
            Text("You can add people you follow each other with, and people from your crews.", style = Type.small)
            Push("Add them", { session.call { session.api.post("/v1/rooms/$id/members", "handle" to who.trim().removePrefix("@").lowercase()); session.back(); session.message = "They're in" } }, Modifier.fillMaxWidth(), enabled = who.trim().length > 2)
        }
    }
}

@Composable
fun NewRoomPage(session: SocialSession, kind: String) {
    val public = kind == "public"
    var name by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf("") }
    var who by rememberSaveable { mutableStateOf("") }
    var people by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Page(if (public) "Public chat" else "Private group", session, if (public) "Anyone can find it and walk in" else "Only the people you add", close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Labeled("Name", name, { name = it }, "What's it called?", maxLength = 40, capitals = true)
            Labeled("What it's about", topic, { topic = it }, maxLength = 200, lines = 2)
            if (!public) {
                Text("Who's in", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
                for (p in people) Row(Modifier.clip(PillShape).background(Colors.raised).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text("@$p", style = Type.title.copy(fontSize = 14.sp)); IconButton(Glyph.Close, "Take @$p out", { people = people - p }, size = 40.dp, icon = 15.dp, tint = Colors.dim) }
                HandleInput(session, who) { who = it }
                val h = who.trim().removePrefix("@").lowercase()
                if (h.length >= 3) TextAction("Add @$h", { people = (people + h).distinct(); who = "" })
            }
        }
        Push("Open it", { session.call { val r = Room.from(session.api.post("/v1/rooms", "kind" to kind, "name" to name.trim(), "topic" to topic.trim().ifEmpty { null }, "people" to people.ifEmpty { null }).getJSONObject("room")); session.swap(Route.RoomPage(r.id)) } }, Modifier.fillMaxWidth().padding(16.dp), enabled = name.trim().length >= 2)
    }
}

private val quickEmoji = "❤️ 🔥 😂 🤣 💯 🙌 👏 👍 👎 😎 🎵 🎤 🤯 👀 💪 🤝".split(" ")

@Composable
private fun EmojiPicker(session: SocialSession, selected: List<String>, pick: (String) -> Unit) {
    var full by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf(mapOf<String, List<String>>()) }
    var tab by remember { mutableIntStateOf(0) }
    if (full) {
        LaunchedEffect(Unit) {
            try {
                val data = session.api.get("/v1/emoji").getJSONObject("groups")
                groups = data.keys().asSequence().associateWith { data.getString(it).split(" ") }
            } catch (e: IOException) { full = false; session.message = e.message }
        }
        if (groups.isEmpty()) Waiting() else Chips(groups.keys.toList(), tab, { tab = it })
    }
    val choices = groups.values.elementAtOrNull(tab) ?: quickEmoji
    androidx.compose.runtime.key(tab, choices.size) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
            items(choices.chunked(6)) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    row.forEach { e ->
                        Box(Modifier.size(44.dp).clip(CircleShape)
                            .background(if (e in selected) Colors.raised else Colors.panel)
                            .clickable { pick(e) }, contentAlignment = Alignment.Center) {
                            Text(e, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
    }
    if (!full) TextAction("All emoji", { full = true })
}
