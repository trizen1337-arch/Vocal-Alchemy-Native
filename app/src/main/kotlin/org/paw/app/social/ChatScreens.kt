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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

private const val POLL_MS = 3_000L
private const val LIST_POLL_MS = 10_000L

/** The Chat tab: your rooms and direct messages in one list, and public rooms to find. */
@Composable
fun ChatListScreen(session: SocialSession, pushed: Boolean = false) {
    var which by remember { mutableIntStateOf(0) }
    var chats by remember { mutableStateOf<List<ChatRow>?>(null) }
    var rooms by remember { mutableStateOf<List<Room>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(which) {
        while (which == 0) {
            session.quietly { session.api.chats() }?.let { list ->
                chats = list
                session.unreadChats = list.sumOf { it.unread }
            }
            delay(LIST_POLL_MS)
        }
    }
    LaunchedEffect(which, query) {
        if (which == 1) {
            delay(250)
            session.call { rooms = session.api.rooms(query) }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Chat", onBack = if (pushed) ({ session.back() }) else null) {
            IconButton(Glyph.Plus, { session.open(Route.NewChat) })
        }
        Chips(listOf("Chats", "Public rooms"), which, { which = it })
        Spacer(Modifier.height(8.dp))
        if (which == 0) {
            val l = chats
            when {
                l == null -> Spinner()
                l.isEmpty() -> Empty(
                    Glyph.Chat, "No chats yet",
                    "Message a mutual follow or crew mate, start a private room for your people, or join a public room.",
                    "Find a room",
                ) { which = 1 }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(l, key = { row -> if (row is ChatRow.RoomRow) "r" + row.room.id else "d" + (row as ChatRow.DmRow).person.handle }) { row ->
                        when (row) {
                            is ChatRow.RoomRow -> ChatLine(
                                face = { RoomFace(row.room.kind, row.room.id) },
                                title = row.room.name,
                                line = row.room.lastBody?.let { "${row.room.lastFrom}: $it" } ?: roomKindLabel(row.room),
                                at = row.at,
                                unread = row.unread,
                            ) { session.open(Route.RoomPage(row.room.id)) }
                            is ChatRow.DmRow -> ChatLine(
                                face = { Face(row.person, 48.dp) },
                                title = row.person.label,
                                line = row.lastBody?.let { if (row.lastMine) "You: $it" else it } ?: "",
                                at = row.at,
                                unread = row.unread,
                            ) { session.open(Route.Chat(row.person.handle)) }
                        }
                    }
                }
            }
        } else {
            Box(Modifier.padding(horizontal = 16.dp)) { Input(query, { query = it }, "Search rooms", lead = Glyph.Search, maxLength = 40) }
            Spacer(Modifier.height(8.dp))
            val r = rooms
            when {
                r == null -> Spinner()
                r.isEmpty() -> Empty(Glyph.Globe, "No public rooms yet", "Start one for your city, your sound or your crew's fans.", "Start a public room") {
                    session.open(Route.NewRoom("public"))
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(r, key = { it.id }) { room ->
                        Row(
                            Modifier.fillMaxWidth().clickable { session.open(Route.RoomPage(room.id)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RoomFace(room.kind, room.id, 48.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(room.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    room.topic.ifBlank { "${room.members} members" }.let { if (room.topic.isNotBlank()) "${room.members} members · $it" else it },
                                    style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (room.joined) Tag("Joined", Colors.green)
                            else SecondaryButton("Join", {
                                session.call { session.api.joinRoom(room.id); session.open(Route.RoomPage(room.id)) }
                            }, color = Colors.accent)
                        }
                    }
                    item { Box(Modifier.padding(16.dp)) { SecondaryButton("Start a public room", { session.open(Route.NewRoom("public")) }, icon = Glyph.Plus) } }
                }
            }
        }
    }
}

private fun roomKindLabel(r: Room) = when (r.kind) {
    "public" -> "Public room · ${r.members} members"
    "crew" -> "Crew room · ${r.members} members"
    else -> "Private room · ${r.members} members"
}

@Composable
private fun ChatLine(face: @Composable () -> Unit, title: String, line: String, at: Long, unread: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        face()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = Type.small.copy(color = if (unread > 0) Colors.text else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (at > 0) Text(ago(at), style = Type.tiny)
            if (unread > 0) Badge(unread)
        }
    }
}

/** A chat bubble. Others' lines carry their face and name when the speaker changes. */
@Composable
private fun Bubble(body: String, at: Long, mine: Boolean, from: Person?, showName: Boolean, onTap: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine && from != null) {
            if (showName) Face(from, 28.dp) else Spacer(Modifier.width(28.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (!mine && from != null && showName) Text(from.label, style = Type.tiny.copy(color = coverColors(from.handle).first), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
            Column(
                Modifier.widthIn(max = 280.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp))
                    .background(if (mine) Colors.accent else Colors.panel)
                    .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(body, style = Type.body.copy(color = if (mine) Color(0xFF0B0B0E) else Colors.text))
                Text(ago(at), style = Type.tiny.copy(color = if (mine) Color(0xFF0B0B0E).copy(alpha = 0.6f) else Colors.dim))
            }
        }
    }
}

/** A direct conversation. */
@Composable
fun ChatScreen(session: SocialSession, handle: String) {
    var canSend by remember { mutableStateOf(true) }
    var messages by remember { mutableStateOf<List<Message>?>(null) }
    var person by remember { mutableStateOf(Person(handle, "")) }
    var draft by remember { mutableStateOf("") }
    var poke by remember { mutableIntStateOf(0) }
    var reporting by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(handle) { session.quietly { session.api.profile(handle) }?.let { person = Person(it.handle, it.displayName) } }
    LaunchedEffect(handle, poke) {
        while (true) {
            session.quietly { session.api.thread(handle) }?.let { (ok, list) ->
                canSend = ok
                if (list.size != messages?.size) {
                    messages = list
                    if (list.isNotEmpty()) listState.animateScrollToItem(list.size - 1)
                }
            }
            delay(POLL_MS)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, { session.back() })
            Row(Modifier.weight(1f).clickable { session.open(Route.ProfilePage(handle)) }, verticalAlignment = Alignment.CenterVertically) {
                Face(person, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(person.label, style = Type.title)
                    Text("@$handle", style = Type.tiny)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
        val m = messages
        Box(Modifier.weight(1f)) {
            when {
                m == null -> Spinner()
                m.isEmpty() -> Empty(Glyph.Chat, "Say hi", if (canSend) "This is the start of your chat with ${person.label}." else "You can message @$handle once you follow each other or share a crew.")
                else -> LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(m, key = { it.id }) { msg ->
                        Bubble(msg.body, msg.at, msg.mine, null, false, if (msg.mine) null else ({ reporting = msg.id }))
                    }
                }
            }
        }
        reporting?.let { r ->
            Box(Modifier.padding(12.dp)) {
                ReportPicker(onPick = { reason ->
                    session.call { session.api.report("message", r, reason); session.message = "Reported" }
                    reporting = null
                }, onCancel = { reporting = null })
            }
        }
        if (canSend) {
            InputBar(draft, { draft = it }, "Message", onSend = {
                val text = draft.trim()
                draft = ""
                session.call { session.api.send(handle, text); poke++ }
            })
        } else {
            Text("You can message @$handle once you follow each other or share a crew.", style = Type.small, modifier = Modifier.padding(16.dp))
        }
    }
}

/** A room: public, private or a crew's. New lines arrive every few seconds. */
@Composable
fun RoomScreen(session: SocialSession, id: String) {
    var room by remember(id) { mutableStateOf<Room?>(null) }
    var lines by remember(id) { mutableStateOf<List<RoomLine>>(emptyList()) }
    var loaded by remember(id) { mutableStateOf(false) }
    var canPost by remember(id) { mutableStateOf(false) }
    var draft by remember(id) { mutableStateOf("") }
    var poke by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<RoomLine?>(null) }
    var reporting by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(id, poke) { session.quietly { session.api.room(id) }?.let { room = it.first } }
    LaunchedEffect(id) {
        while (true) {
            val after = lines.lastOrNull()?.at ?: 0L
            session.quietly { session.api.roomLines(id, after) }?.let { (ok, fresh) ->
                canPost = ok
                loaded = true
                if (fresh.isNotEmpty()) {
                    val known = lines.map { it.id }.toHashSet()
                    lines = (lines + fresh.filter { it.id !in known }).takeLast(500)
                    listState.animateScrollToItem((lines.size - 1).coerceAtLeast(0))
                }
            }
            delay(POLL_MS)
        }
    }
    val r = room
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, { session.back() })
            Row(Modifier.weight(1f).clickable { session.open(Route.RoomInfo(id)) }, verticalAlignment = Alignment.CenterVertically) {
                RoomFace(r?.kind ?: "private", id, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(r?.name ?: "Room", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (r != null) Text(roomKindLabel(r), style = Type.tiny)
                }
            }
            IconButton(Glyph.Group, { session.open(Route.RoomInfo(id)) })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
        Box(Modifier.weight(1f)) {
            when {
                !loaded -> Spinner()
                lines.isEmpty() -> Empty(Glyph.Chat, "Nothing said yet", r?.topic?.ifBlank { null } ?: "Start it off.")
                else -> LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(lines.size, key = { lines[it].id }) { i ->
                        val l = lines[i]
                        val first = i == 0 || lines[i - 1].from.handle != l.from.handle || l.at - lines[i - 1].at > 5 * 60_000
                        if (first && i > 0) Spacer(Modifier.height(6.dp))
                        Bubble(l.body, l.at, l.mine, l.from, first, { picked = l })
                    }
                }
            }
        }
        picked?.let { l ->
            Column(Modifier.fillMaxWidth().background(Colors.raised).padding(vertical = 4.dp)) {
                if (!l.mine) MenuRow("Open @${l.from.handle}", Glyph.Person) { picked = null; session.open(Route.ProfilePage(l.from.handle)) }
                if (!l.mine) MenuRow("Report this message", Glyph.Judge) { picked = null; reporting = l.id }
                if (l.canRemove) MenuRow("Remove this message", Glyph.Close, color = Colors.red) {
                    picked = null
                    session.call { session.api.removeLine(id, l.id); lines = lines.filter { it.id != l.id } }
                }
                MenuRow("Cancel", color = Colors.dim) { picked = null }
            }
        }
        reporting?.let { rid ->
            Box(Modifier.padding(12.dp)) {
                ReportPicker(onPick = { reason ->
                    session.call { session.api.report("room_message", rid, reason); session.message = "Reported" }
                    reporting = null
                }, onCancel = { reporting = null })
            }
        }
        when {
            canPost -> InputBar(draft, { draft = it }, "Message ${r?.name ?: ""}".trim(), onSend = {
                val text = draft.trim()
                draft = ""
                session.call { session.api.sayInRoom(id, text); poke++ }
            })
            r?.kind == "public" -> Box(Modifier.padding(12.dp)) {
                PrimaryButton("Join this room", { session.call { session.api.joinRoom(id); canPost = true; poke++ } }, modifier = Modifier.fillMaxWidth())
            }
            else -> {}
        }
    }
}

/** Who's in a room; owners and mods add and remove people here. */
@Composable
fun RoomInfoScreen(session: SocialSession, id: String) {
    var data by remember(id) { mutableStateOf<Pair<Room, List<RoomPerson>>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf("") }
    LaunchedEffect(id, reload) { session.call { data = session.api.room(id) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(data?.first?.name ?: "Room", onBack = { session.back() })
        val d = data ?: return@Column Spinner()
        val (room, people) = d
        LazyColumn {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RoomFace(room.kind, room.id, 80.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(room.name, style = Type.h2)
                    Text(roomKindLabel(room), style = Type.small)
                    if (room.topic.isNotBlank()) Text(room.topic, style = Type.body, modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (room.kind == "private" && room.canManage) item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Input(adding, { adding = it.trim().removePrefix("@") }, "Add by handle", modifier = Modifier.weight(1f), maxLength = 20, lead = Glyph.Plus)
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton("Add", {
                        val h = adding
                        session.call { session.api.addToRoom(id, h); adding = ""; reload++; session.message = "Added @$h" }
                    }, enabled = adding.length >= 3)
                }
                Text("You can add mutual follows and crew mates.", style = Type.tiny, modifier = Modifier.padding(horizontal = 16.dp))
            }
            item { Section("${people.size} people") }
            items(people, key = { it.person.handle }) { rp ->
                PersonRow(rp.person, detail = when (rp.role) { "owner" -> "Owner"; "mod" -> "Mod"; else -> "@${rp.person.handle}" }, trailing = {
                    if (room.canManage && room.kind != "crew" && rp.role != "owner" && rp.person.handle != session.me?.handle) {
                        MoreMenu(listOf("!Remove from room" to { session.call { session.api.removeFromRoom(id, rp.person.handle); reload++ }; Unit }))
                    }
                }) { session.open(Route.ProfilePage(rp.person.handle)) }
            }
            if (room.kind != "crew" && room.joined) item {
                Box(Modifier.padding(16.dp)) {
                    SecondaryButton(if (room.role == "owner" && room.kind == "private") "Close this room" else "Leave room", {
                        session.call {
                            session.api.leaveRoom(id)
                            session.back()
                            session.back()
                            session.message = "You left ${room.name}"
                        }
                    }, color = Colors.red)
                }
            }
        }
    }
}

/** Start something: a direct message, a private room, or a public room. */
@Composable
fun NewChatScreen(session: SocialSession) {
    var text by remember { mutableStateOf("") }
    var people by remember { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(text) {
        if (text.length >= 2) {
            delay(300)
            session.call { people = session.api.search(text) }
        } else {
            people = emptyList()
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("New chat", onBack = { session.back() })
        LazyColumn {
            item { MenuRow("New private room", Glyph.Lock, detail = "Invite only") { session.back(); session.open(Route.NewRoom("private")) } }
            item { MenuRow("New public room", Glyph.Globe, detail = "Anyone can join") { session.back(); session.open(Route.NewRoom("public")) } }
            item { Section("Message someone") }
            item { Box(Modifier.padding(horizontal = 16.dp)) { Input(text, { text = it.trim().removePrefix("@") }, "Search by name", lead = Glyph.Search, maxLength = 30) } }
            item { Text("Messages open between mutual follows and crew mates.", style = Type.tiny, modifier = Modifier.padding(16.dp)) }
            items(people, key = { it.handle }) { p -> PersonRow(p) { session.back(); session.open(Route.Chat(p.handle)) } }
        }
    }
}

@Composable
fun NewRoomScreen(session: SocialSession, kind: String) {
    var name by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    val public = kind == "public"
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar(if (public) "New public room" else "New private room", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoomFace(kind, name.ifBlank { kind }, 56.dp)
                Spacer(Modifier.width(14.dp))
                Text(
                    if (public) "Anyone on Deivox can find it, read it and join." else "Only people you add can see it. You can add mutual follows and crew mates.",
                    style = Type.small, modifier = Modifier.weight(1f),
                )
            }
            LabeledInput("Room name", name, { name = it }, if (public) "Detroit cyphers" else "Album talk", 40)
            LabeledInput("Topic (optional)", topic, { topic = it }, "What it's for", 200)
            if (public) Text("Keep it friendly. Anyone can report a message, and you can remove lines in your room.", style = Type.tiny)
            PrimaryButton("Create room", {
                session.call {
                    val r = session.api.createRoom(kind, name.trim(), topic.trim())
                    session.back()
                    session.open(Route.RoomPage(r.id))
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = name.trim().length >= 2)
        }
    }
}
