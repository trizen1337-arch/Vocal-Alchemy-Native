package org.paw.app.social

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.ui.AppButton
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors
import org.paw.app.ui.LabelStyle
import org.paw.app.ui.MonoStyle
import org.paw.app.ui.NameStyle
import org.paw.app.ui.ScreenTopBar

@Composable
fun MeScreen(session: SocialSession) {
    val me = session.me
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var invite by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(me?.handle) { me?.let { session.call { tracks = session.api.userTracks(it.handle) } } }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (me == null) return@Column Loading()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(Person(me.handle, me.displayName), size = 64.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(me.displayName.ifBlank { me.handle }, style = org.paw.app.ui.TitleStyle)
                Note("@${me.handle} · ${me.followers} followers · ${me.following} following")
                Note("${me.credits ?: 0} credits" + if (me.premium) " · Premium" else "")
            }
        }
        val used = me.storageUsed ?: 0L
        val limit = if (me.premium) 5L shl 30 else 1L shl 30
        Bar(used.toFloat() / limit)
        Note("Cloud space: %.0f MB of %d GB. Masters stay on your phone; only the Opus copy goes up.".format(used / 1e6, limit shr 30))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Post a song", accent = Colors.accent, filled = true, onClick = { session.open(Route.Post(null, "")) })
            AppButton("Messages", onClick = { session.open(Route.Messages) })
            AppButton("Collabs", onClick = { session.open(Route.Collabs) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Account", accent = Colors.dim, onClick = { session.open(Route.Account) })
            AppButton("Premium and boosts", accent = Colors.dim, onClick = { session.open(Route.StorePage) })
            if (me.isAdmin) AppButton("Reports", accent = Colors.warn, onClick = { session.open(Route.ReviewQueue) })
        }
        Card {
            Text("INVITE SOMEONE", style = LabelStyle)
            Note("Deivox is invite-only for now. A code works once.")
            invite?.let { Text(it, style = MonoStyle) }
            AppButton("Make an invite code", onClick = { session.call { invite = session.api.createInvite() } })
        }
        Text("YOUR SONGS", style = LabelStyle)
        if (tracks.isEmpty()) Note("Nothing posted yet. Make something in the studio, then post it.")
        for (t in tracks) {
            TrackCard(t, session, onOpen = { session.open(Route.TrackPage(t.id)) }, onArtist = {})
        }
    }
}

/** Server address, sign up, move an account to this phone, sign out. */
@Composable
fun AccountScreen(session: SocialSession, onDone: () -> Unit) {
    var server by remember { mutableStateOf(session.serverUrl) }
    var handle by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var ageOk by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var recovery by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading(if (session.signedIn) "Account" else "Join Deivox")
        if (!session.signedIn) {
            Note("Post songs, get judged listens, join a crew. The studio works the same with or without an account.")
        }
        session.freshRecoveryCode?.let { code ->
            Card {
                Text("YOUR RECOVERY CODE", style = LabelStyle.copy(color = Colors.warn))
                Text(code, style = MonoStyle)
                Note("Write this down. It's the only way to move your account to a new phone, and it's shown once.", Colors.warn)
                AppButton("I wrote it down", onClick = { session.freshRecoveryCode = null })
            }
        }
        Field("Server", server, { server = it.trim() }, 120, "The Deivox server address")
        if (server != session.serverUrl) AppButton("Save server", onClick = { session.setServer(server) })
        if (session.signedIn) {
            session.me?.let { Note("Signed in as @${it.handle}") }
            AppButton("Sign out of Deivox", accent = Colors.red, onClick = { session.signout(); onDone() })
            return@Column
        }
        Field("Handle", handle, { handle = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' } }, 20, "3 to 20 letters, numbers or _")
        if (!moving) {
            Field("Name people see", name, { name = it }, 40)
            Field("Invite code", invite, { invite = it.uppercase() }, 16, "From someone already on Deivox")
            Row(
                Modifier.fillMaxWidth().clickable { ageOk = !ageOk },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).background(if (ageOk) Colors.accent else Colors.raised))
                Spacer(Modifier.width(10.dp))
                Text("I'm 13 or older", style = BodyStyle)
            }
            AppButton(
                "Make my account",
                accent = Colors.accent,
                filled = true,
                enabled = handle.length >= 3 && ageOk && session.serverUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { session.signup(handle, name, invite, ageOk, onDone) },
            )
            AppButton("I have an account on another phone", accent = Colors.dim, onClick = { moving = true })
        } else {
            Field("Recovery code", recovery, { recovery = it.trim() }, 64)
            AppButton(
                "Move my account here",
                accent = Colors.accent,
                filled = true,
                enabled = handle.length >= 3 && recovery.length >= 8 && session.serverUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { session.signin(handle, recovery, onDone) },
            )
            AppButton("Make a new account instead", accent = Colors.dim, onClick = { moving = false })
        }
        if (session.serverUrl.isBlank()) Note("Save the server address first.", Colors.warn)
    }
}

/**
 * Posting: pick a mixdown the studio made (or arrive here from Export with
 * one), name it, and it goes up as Opus. The mixdown file is only read.
 */
@Composable
fun PostScreen(session: SocialSession, file: File?, title: String, mixdowns: () -> List<Mixdown>) {
    var chosen by remember { mutableStateOf(file) }
    var name by remember { mutableStateOf(title) }
    var about by remember { mutableStateOf("") }
    val list = remember { mixdowns() }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "Post a song", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val c = chosen
            if (c == null) {
                Text("PICK A MIXDOWN", style = LabelStyle)
                if (list.isEmpty()) Note("No mixdowns yet. Open a song in the studio and use Export; the mix lands here.")
                for (m in list.take(30)) {
                    Card(onClick = { chosen = m.file; if (name.isBlank()) name = m.song }) {
                        Text(m.song, style = NameStyle)
                        Note(m.file.name)
                    }
                }
                return@Column
            }
            Card {
                Text(c.name, style = NameStyle)
                Note("Goes up as Opus 128 kbps with a 30-second preview. This file stays on your phone as it is.")
                if (file == null) AppButton("Pick another", accent = Colors.dim, onClick = { chosen = null })
            }
            Field("Title", name, { name = it }, 80)
            TextArea(about, { about = it }, "About this song (optional)", 500)
            if (session.uploading) {
                Bar(session.uploadProgress)
                Note(if (session.uploadProgress < 0.7f) "Making the Opus copy…" else "Uploading…")
                AppButton("Cancel", accent = Colors.dim, onClick = { session.cancelUpload() })
            } else {
                AppButton("Post", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                    session.post(c, name, about) { track ->
                        session.message = "Posted. It's in the judge queue for its 10 guaranteed listens"
                        session.back()
                        session.open(Route.TrackPage(track.id))
                    }
                })
            }
        }
    }
}

@Composable
fun MessagesScreen(session: SocialSession) {
    var list by remember { mutableStateOf<List<Conversation>?>(null) }
    var to by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { session.call { list = session.api.inbox() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "Messages", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note("Messages work between people who follow each other, and within a crew.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                org.paw.app.ui.NameField(to, { to = it.trim().removePrefix("@") }, Modifier.weight(1f), 20)
                AppButton("Write", enabled = to.length >= 3, onClick = { session.open(Route.Chat(to)) })
            }
            val l = list
            when {
                l == null -> Loading()
                l.isEmpty() -> Note("No messages yet.")
                else -> {
for (c in l) {
                    Card(onClick = { session.open(Route.Chat(c.person.handle)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.person, 32.dp)
                            Text("  ${c.person.label}", style = NameStyle, modifier = Modifier.weight(1f))
                            if (c.unread > 0) Tag("${c.unread} new", Colors.accent)
                        }
                    }
                }
}
            }
        }
    }
}

@Composable
fun ChatScreen(session: SocialSession, handle: String) {
    var canSend by remember { mutableStateOf(false) }
    var messages by remember { mutableStateOf<List<Message>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var reporting by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(handle, reload) {
        session.call {
            val (ok, list) = session.api.thread(handle)
            canSend = ok
            messages = list
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "@$handle", onBack = { session.back() }) {
            AppButton("Refresh", accent = Colors.dim, onClick = { reload++ })
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in messages) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        Modifier.background(if (m.mine) Colors.accent.copy(alpha = 0.2f) else Colors.panel).padding(10.dp)
                            .clickable(enabled = !m.mine) { reporting = m.id },
                    ) { Text(m.body, style = BodyStyle) }
                }
            }
            val r = reporting
            if (r != null) {
                ReportPicker(onPick = { reason ->
                    session.call { session.api.report("message", r, reason); session.message = "Reported" }
                    reporting = null
                }, onCancel = { reporting = null })
            }
        }
        if (canSend) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { TextArea(draft, { draft = it }, "Message", 2000, minHeight = 44.dp) }
                AppButton("Send", accent = Colors.accent, filled = true, enabled = draft.isNotBlank(), onClick = {
                    val text = draft
                    session.call { session.api.send(handle, text); draft = ""; reload++ }
                })
            }
        } else {
            Note("You can message @$handle once you follow each other or share a crew.")
        }
    }
}

@Composable
fun CollabsScreen(session: SocialSession) {
    var list by remember { mutableStateOf<List<Collab>?>(null) }
    var partner by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { session.call { list = session.api.collabs() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "Collabs", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Text("START ONE", style = LabelStyle)
                Note("Send a beat and stems, get takes back, one turn at a time. With mutual follows and crew members.")
                Field("With (handle)", partner, { partner = it.trim().removePrefix("@") }, 20)
                Field("Title", title, { title = it }, 80)
                AppButton("Start collab", accent = Colors.accent, filled = true, enabled = partner.length >= 3 && title.isNotBlank(), onClick = {
                    session.call { val c = session.api.createCollab(partner, title); session.open(Route.CollabPage(c.id)) }
                })
            }
            val l = list
            when {
                l == null -> Loading()
                l.isEmpty() -> Note("No collabs yet.")
                else -> {
for (c in l) {
                    Card(onClick = { session.open(Route.CollabPage(c.id)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.title, style = NameStyle, modifier = Modifier.weight(1f))
                            if (c.yourTurn) Tag("Your turn", Colors.green)
                            if (c.status == "done") Tag("Done", Colors.dim)
                        }
                        Note("${c.owner?.label} and ${c.partner?.label} · ${c.files.size} files")
                    }
                }
}
            }
        }
    }
}

@Composable
fun CollabPage(session: SocialSession, id: String) {
    val context = LocalContext.current
    var collab by remember(id) { mutableStateOf<Collab?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf("stem") }
    LaunchedEffect(id, reload) { session.call { collab = session.api.collab(id) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) session.call {
            val name = displayName(context, uri)
            val temp = File(context.cacheDir, "collab-upload")
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
            }
            try {
                session.api.addCollabFile(id, kind, name, temp)
            } finally {
                temp.delete()
            }
            reload++
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = collab?.title ?: "Collab", onBack = { session.back() })
        val c = collab ?: return@Column Loading()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("${c.owner?.label} and ${c.partner?.label}")
            if (c.status == "done") {
                Note("Finished.")
            } else if (c.yourTurn) {
                Card {
                    Text("YOUR TURN", style = LabelStyle.copy(color = Colors.green))
                    org.paw.app.ui.Segmented(listOf("Beat", "Stem", "Take"), listOf("beat", "stem", "take").indexOf(kind), {
                        kind = listOf("beat", "stem", "take")[it]
                    }, Modifier.fillMaxWidth())
                    AppButton("Add a file", accent = Colors.accent, onClick = { picker.launch(arrayOf("audio/*", "application/octet-stream")) })
                    AppButton("Hand it over", accent = Colors.green, filled = true, onClick = {
                        session.call { collab = session.api.passTurn(id) }
                    })
                }
            } else {
                Note("Waiting for the other side to hand it back.")
            }
            Text("FILES", style = LabelStyle)
            if (c.files.isEmpty()) Note("Nothing yet.")
            for (f in c.files) {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, style = NameStyle, modifier = Modifier.weight(1f))
                        Tag(f.kind, Colors.accent)
                    }
                    Note("Turn ${f.turn} · from ${f.from?.label} · %.1f MB".format(f.bytes / 1e6))
                    AppButton("Save to Downloads", onClick = {
                        session.call {
                            val where = saveToDownloads(context, session.api, f.download, f.name, "application/octet-stream")
                            session.message = "Saved to $where"
                        }
                    })
                }
            }
            if (c.status != "done") AppButton("Mark finished", accent = Colors.dim, onClick = { session.call { session.api.finishCollab(id); reload++ } })
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "file"

/** The owner's review queue: reports grouped by what they point at. */
@Composable
fun ReviewQueueScreen(session: SocialSession) {
    var items by remember { mutableStateOf<List<ReportItem>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { session.call { items = session.api.reportQueue() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "Reports", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val l = items
            when {
                l == null -> Loading()
                l.isEmpty() -> Note("Nothing to review.")
                else -> {
for (i in l) {
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i.targetType}: ${i.preview}", style = NameStyle, modifier = Modifier.weight(1f), maxLines = 2)
                            Tag("${i.reports} reports", Colors.warn)
                        }
                        Note(i.reasons.joinToString(", ") + " · now ${i.status}")
                        if (i.targetType == "track") {
                            AppButton("Listen", onClick = { session.open(Route.TrackPage(i.targetId)) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            fun act(a: String) = session.call { session.api.moderate(a, i.targetType, i.targetId); reload++ }
                            if (i.targetType != "user") {
                                AppButton("Remove", accent = Colors.red, onClick = { act("remove") })
                                AppButton("Restore", onClick = { act("restore") })
                            }
                            AppButton("Dismiss", accent = Colors.dim, onClick = { act("dismiss") })
                            AppButton("Ban", accent = Colors.red, onClick = { act("ban") })
                        }
                    }
                }
}
            }
        }
    }
}

/** Stage 7, shown but switched off: nothing can be bought yet. */
@Composable
fun StoreScreen(session: SocialSession, billing: Billing = DisabledBilling) {
    var store by remember { mutableStateOf<Store?>(null) }
    LaunchedEffect(Unit) { session.call { store = session.api.store() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        ScreenTopBar(title = "Premium and boosts", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("Money buys reach and expert ears, never a better score. Boosted songs are always labeled, and boosts never count toward charts.")
            val s = store ?: return@Column Loading()
            if (!s.enabled || !billing.available) Note("Not open yet. Everything on Deivox works without paying.", Colors.warn)
            for (p in s.products) {
                Card {
                    Text(
                        when (p.id) {
                            "premium_monthly" -> "Premium: 5 GB cloud space, more collab stems, listener stats"
                            "boost_24h" -> "Hot feed boost, 24 hours"
                            "boost_72h" -> "Hot feed boost, 3 days"
                            "boost_7d" -> "Hot feed boost, 7 days"
                            "pro_review" -> "Professional review, within 7 days"
                            else -> p.id
                        },
                        style = NameStyle,
                    )
                    Note("Suggested ${p.suggestedPrice}")
                    AppButton("Buy", enabled = s.enabled && billing.available, onClick = {
                        billing.buy(p.id) { _, why -> session.message = why }
                    })
                }
            }
        }
    }
}
