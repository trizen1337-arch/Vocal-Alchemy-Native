package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import org.paw.app.ui.Colors

/** The top of a profile, Rap Fame style: banner, big face, name, stats, then buttons. */
@Composable
private fun ProfileHeader(
    p: Profile,
    session: SocialSession,
    topActions: @Composable RowScope.() -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    val (a, b) = coverColors(p.handle)
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(a.copy(alpha = 0.9f), b.copy(alpha = 0.55f), Colors.bg))))
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), horizontalArrangement = Arrangement.End) { topActions() }
            Box(Modifier.align(Alignment.BottomStart).padding(start = 16.dp).offset(y = 44.dp)) {
                Face(Person(p.handle, p.displayName), 96.dp, ring = Colors.bg)
            }
        }
        Spacer(Modifier.height(52.dp))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.displayName.ifBlank { p.handle }, style = Type.h1)
                if (p.premium) { Spacer(Modifier.width(8.dp)); Tag("Premium", Colors.warn) }
                if (p.isAdmin) { Spacer(Modifier.width(8.dp)); Tag("Team", Colors.accent) }
            }
            Text("@${p.handle}" + if (p.followsYou) "  ·  Follows you" else "", style = Type.small)
            if (p.bio.isNotBlank()) Text(p.bio, style = Type.body, modifier = Modifier.padding(top = 4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Stat(compact(p.tracks), "Songs")
            Stat(compact(p.followers), "Followers", onClick = { session.open(Route.Follows(p.handle, true)) })
            Stat(compact(p.following), "Following", onClick = { session.open(Route.Follows(p.handle, false)) })
            p.credits?.let { Stat(compact(it), "Credits") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() }
        Spacer(Modifier.height(8.dp))
    }
}

/** Your own page. */
@Composable
fun MeScreen(session: SocialSession) {
    val me = session.me
    var tab by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var crews by remember { mutableStateOf<List<CrewSummary>?>(null) }
    var collabs by remember { mutableStateOf<List<Collab>?>(null) }
    LaunchedEffect(me?.handle, tab) {
        val h = me?.handle ?: return@LaunchedEffect
        session.call {
            when (tab) {
                0 -> tracks = session.api.userTracks(h)
                1 -> crews = session.api.myCrews()
                else -> collabs = session.api.collabs()
            }
        }
    }
    if (me == null) return Spinner()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ProfileHeader(me, session, topActions = {
                IconButton(Glyph.Settings, { session.open(Route.Settings) }, tint = Color.White)
            }) {
                SecondaryButton("Edit profile", { session.open(Route.EditProfile) }, modifier = Modifier.weight(1f))
                PrimaryButton("Upload", { session.open(Route.Post(null, "")) }, modifier = Modifier.weight(1f), icon = Glyph.Upload)
            }
        }
        session.freshRecoveryCode?.let { code -> item { RecoveryCard(session, code) } }
        item { PageTabs(listOf("Songs", "Crews", "Collabs"), tab, { tab = it }) }
        when (tab) {
            0 -> {
                val t = tracks
                when {
                    t == null -> item { Spinner() }
                    t.isEmpty() -> item {
                        Empty(Glyph.Music, "No songs yet", "Make one in the studio, or upload a song from any other app.", "Upload a song") {
                            session.open(Route.Post(null, ""))
                        }
                    }
                    else -> items(t, key = { it.id }) { tr -> TrackCard(tr, session, onOpen = { session.open(Route.TrackPage(tr.id)) }, onArtist = {}) }
                }
            }
            1 -> {
                val c = crews
                when {
                    c == null -> item { Spinner() }
                    c.isEmpty() -> item {
                        Empty(Glyph.Group, "No crew yet", "Start a crew with your people, or join one with a code.", "Join or start a crew") { session.open(Route.Crews) }
                    }
                    else -> {
                        items(c, key = { it.slug }) { cr ->
                            Row(Modifier.fillMaxWidth().clickable { session.open(Route.CrewPage(cr.slug)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                RoomFace("crew", cr.slug)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(cr.name, style = Type.title)
                                    Text("${cr.members} members" + if (cr.role == "owner") " · yours" else "", style = Type.small)
                                }
                            }
                        }
                        item { Box(Modifier.padding(16.dp)) { SecondaryButton("Join or start a crew", { session.open(Route.Crews) }) } }
                    }
                }
            }
            else -> {
                val l = collabs
                when {
                    l == null -> item { Spinner() }
                    l.isEmpty() -> item {
                        Empty(Glyph.Music, "No collabs yet", "Pass a beat and stems back and forth with a mutual follow or crew mate.", "Start a collab") {
                            session.open(Route.Collabs)
                        }
                    }
                    else -> {
                        items(l, key = { it.id }) { c ->
                            Row(Modifier.fillMaxWidth().clickable { session.open(Route.CollabPage(c.id)) }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Cover(c.id, 44.dp, corner = 10.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(c.title, style = Type.title)
                                    Text("${c.owner?.label} and ${c.partner?.label} · ${c.files.size} files", style = Type.small)
                                }
                                if (c.yourTurn) Tag("Your turn", Colors.green)
                                if (c.status == "done") Tag("Done", Colors.dim)
                            }
                        }
                        item { Box(Modifier.padding(16.dp)) { SecondaryButton("Start a collab", { session.open(Route.Collabs) }) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryCard(session: SocialSession, code: String) {
    Box(Modifier.padding(16.dp)) {
        Card {
            Text("Your recovery code", style = Type.title.copy(color = Colors.warn))
            Text(code, style = org.paw.app.ui.NumberStyle)
            Text("Write this down. It's the only way to move your account to a new phone, and it's shown once.", style = Type.small)
            PrimaryButton("I wrote it down", { session.freshRecoveryCode = null }, color = Colors.warn)
        }
    }
}

/** Someone else's page: follow, message, their songs. */
@Composable
fun ProfilePage(session: SocialSession, handle: String) {
    var profile by remember(handle) { mutableStateOf<Profile?>(null) }
    var tracks by remember(handle) { mutableStateOf<List<Track>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var reporting by remember { mutableStateOf(false) }
    LaunchedEffect(handle, reload) {
        session.call {
            profile = session.api.profile(handle)
            tracks = session.api.userTracks(handle)
        }
    }
    val p = profile
    if (p == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar("@$handle", onBack = { session.back() })
            Spinner()
        }
        return
    }
    if (p.handle == session.me?.handle) return MeScreen(session)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ProfileHeader(p, session, topActions = {
                IconButton(Glyph.Back, { session.back() }, tint = Color.White)
                Spacer(Modifier.weight(1f))
                MoreMenu(listOf(
                    (if (p.youBlocked) "Unblock" else "!Block") to { session.call { session.api.block(handle, !p.youBlocked); reload++ }; Unit },
                    "Report" to { reporting = true },
                ))
            }) {
                if (p.youFollow) SecondaryButton("Following", { session.call { session.api.follow(handle, false); reload++ } }, modifier = Modifier.weight(1f))
                else PrimaryButton("Follow", { session.call { session.api.follow(handle, true); reload++ } }, modifier = Modifier.weight(1f))
                SecondaryButton("Message", { session.open(Route.Chat(handle)) }, modifier = Modifier.weight(1f), icon = Glyph.Chat)
            }
        }
        if (reporting) item {
            Box(Modifier.padding(16.dp)) {
                ReportPicker(onPick = { reason ->
                    session.call { session.api.report("user", p.id, reason); session.message = "Reported. Thanks for telling us" }
                    reporting = false
                }, onCancel = { reporting = false })
            }
        }
        item { PageTabs(listOf("Songs"), 0, {}) }
        val t = tracks
        when {
            t == null -> item { Spinner() }
            t.isEmpty() -> item { Empty(Glyph.Music, "No songs yet", "Nothing posted so far.") }
            else -> items(t, key = { it.id }) { tr ->
                TrackCard(tr, session, onOpen = { session.open(Route.TrackPage(tr.id)) }, onArtist = {})
            }
        }
    }
}

/** Followers or following. */
@Composable
fun FollowsScreen(session: SocialSession, handle: String, followers: Boolean) {
    var list by remember(handle, followers) { mutableStateOf<List<Person>?>(null) }
    LaunchedEffect(handle, followers) { session.call { list = session.api.follows(handle, followers) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(if (followers) "Followers" else "Following", onBack = { session.back() }, subtitle = "@$handle")
        val l = list
        when {
            l == null -> Spinner()
            l.isEmpty() -> Empty(Glyph.Group, if (followers) "No followers yet" else "Not following anyone yet", "")
            else -> LazyColumn { items(l, key = { it.handle }) { p -> PersonRow(p) { session.open(Route.ProfilePage(p.handle)) } } }
        }
    }
}

@Composable
fun EditProfileScreen(session: SocialSession) {
    val me = session.me
    var name by remember { mutableStateOf(me?.displayName ?: "") }
    var bio by remember { mutableStateOf(me?.bio ?: "") }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Edit profile", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (me != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Face(Person(me.handle, name), 88.dp) }
            LabeledInput("Name", name, { name = it }, "The name people see", 40)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Bio", style = Type.small.copy(color = Colors.text))
                TextArea(bio, { bio = it }, "A line about you and your music", 300)
            }
            PrimaryButton("Save", {
                session.call {
                    session.api.updateMe(name.trim(), bio.trim())
                    session.refreshMe()
                    session.message = "Profile saved"
                    session.back()
                }
            }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun SettingsScreen(session: SocialSession) {
    val me = session.me
    var invite by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Settings", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            MenuRow("Edit profile", Glyph.Person) { session.open(Route.EditProfile) }
            session.studioSettings?.let { open -> MenuRow("Studio settings", Glyph.Mic, onClick = open) }
            MenuRow("Change password", Glyph.Lock) { session.open(Route.ChangePassword) }
            MenuRow("Invite a friend", Glyph.Plus, detail = invite) { session.call { invite = session.api.createInvite() } }
            if (invite != null) Text("Codes work once. Deivox is invite-only for now.", style = Type.tiny, modifier = Modifier.padding(horizontal = 50.dp))
            MenuRow("Crews and contests", Glyph.Group) { session.open(Route.Crews) }
            MenuRow("Collabs", Glyph.Music) { session.open(Route.Collabs) }
            MenuRow("Premium and boosts", Glyph.Fire) { session.open(Route.StorePage) }
            if (me?.isAdmin == true) MenuRow("Reports to review", Glyph.Judge, color = Colors.warn) { session.open(Route.ReviewQueue) }
            if (me?.isAdmin == true) MenuRow("Reset someone's password", Glyph.Lock, color = Colors.warn) { session.open(Route.AdminReset) }
            if (me != null) {
                val used = me.storageUsed ?: 0L
                val limit = if (me.premium) 5L shl 30 else 1L shl 30
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cloud space", style = Type.title)
                    Bar(used.toFloat() / limit)
                    Text("%.0f MB of %d GB. Your masters stay on your phone; only a smaller copy goes up.".format(used / 1e6, limit shr 30), style = Type.small)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
            MenuRow("Sign out", Glyph.Close, color = Colors.red) { session.signout() }
            if (me != null) Text("Signed in as @${me.handle}", style = Type.tiny, modifier = Modifier.padding(16.dp))
        }
    }
}

/** Joining, or signing in with a handle and password. */
@Composable
fun AccountScreen(session: SocialSession, onDone: () -> Unit) {
    var mode by remember { mutableStateOf(if (session.signedIn) "account" else "join") }
    var handle by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var ageOk by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    if (session.signedIn) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar("Account", onBack = onDone)
            MenuRow("Change password", Glyph.Lock) { session.open(Route.ChangePassword) }
            MenuRow("Sign out", Glyph.Close, color = Colors.red) { session.signout(); onDone() }
        }
        return
    }
    val cleanHandle: (String) -> String = { it.removePrefix("@").filter { ch -> ch.isLetterOrDigit() || ch == '_' } }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).verticalScroll(rememberScrollState())) {
        // The colour runs up behind the clock.
        Box(Modifier.fillMaxWidth().height(220.dp).background(Brush.verticalGradient(listOf(Color(0xFF7C5CFF), Color(0xFFE5484D).copy(alpha = 0.6f), Colors.bg)))) {
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                Wordmark("Deivox", 200.dp)
                Spacer(Modifier.height(10.dp))
                Text("Post your songs. Get real listens. Find your crew.", style = Type.body.copy(color = Color.White.copy(alpha = 0.9f)))
            }
        }
        Box(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
            Chips(listOf("Join", "Sign in"), if (mode == "join") 0 else 1, { mode = if (it == 0) "join" else "signin"; password = "" })
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (mode) {
                "join" -> {
                    LabeledInput("Handle", handle, { handle = cleanHandle(it) }, "yourname", 20, "3 to 20 letters, numbers or _")
                    LabeledInput("Name", name, { name = it }, "The name people see", 40)
                    PasswordInput("Password", password, { password = it }, "At least 8 characters")
                    LabeledInput("Invite code", invite, { invite = it.uppercase() }, "From someone on Deivox", 16)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { ageOk = !ageOk }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(if (ageOk) Colors.accent else Colors.raised), contentAlignment = Alignment.Center) {
                            if (ageOk) Text("✓", style = Type.title.copy(color = Colors.bg))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("I'm 13 or older", style = Type.body)
                    }
                    PrimaryButton("Join Deivox", { session.signup(handle, name, invite, ageOk, password, onDone) },
                        modifier = Modifier.fillMaxWidth(), enabled = handle.length >= 3 && password.length >= 8 && ageOk)
                }
                "signin" -> {
                    LabeledInput("Handle", handle, { handle = cleanHandle(it) }, "yourname", 21)
                    PasswordInput("Password", password, { password = it })
                    PrimaryButton("Sign in", { session.login(handle, password, onDone) },
                        modifier = Modifier.fillMaxWidth(), enabled = handle.length >= 3 && password.isNotEmpty())
                    Text(
                        "Forgot password?",
                        style = Type.small.copy(color = Colors.accent),
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { mode = "claim"; password = "" }.padding(vertical = 6.dp),
                    )
                }
                else -> {
                    Text("Reset your password", style = Type.h2)
                    Text("Ask a Deivox admin for a reset code. It works once, for a day. If the Deivox team opened a reset on an account with no password, leave the code empty.", style = Type.small)
                    LabeledInput("Handle", handle, { handle = cleanHandle(it) }, "yourname", 21)
                    LabeledInput("Reset code", code, { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() } }, "8 letters and numbers", 8)
                    PasswordInput("New password", password, { password = it }, "At least 8 characters")
                    PrimaryButton("Set password and sign in", { session.claimPassword(handle, password, code, onDone) },
                        modifier = Modifier.fillMaxWidth(), enabled = handle.length >= 3 && password.length >= 8)
                    SecondaryButton("Back to sign in", { mode = "signin"; password = "" }, modifier = Modifier.fillMaxWidth())
                }
            }
            Text("The studio works the same with or without an account.", style = Type.tiny)
        }
    }
}

@Composable
fun ChangePasswordScreen(session: SocialSession) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar("Change password", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PasswordInput("Current password", current, { current = it })
            PasswordInput("New password", next, { next = it }, "At least 8 characters")
            PrimaryButton("Save", {
                session.call {
                    session.api.changePassword(current, next)
                    session.message = "Password changed"
                    session.back()
                }
            }, modifier = Modifier.fillMaxWidth(), enabled = next.length >= 8)
        }
    }
}

/** Admins: make a one-time reset code for someone who forgot their password. */
@Composable
fun AdminResetScreen(session: SocialSession) {
    var handle by remember { mutableStateOf("") }
    var made by remember { mutableStateOf<Pair<String, String>?>(null) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar("Reset a password", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Make a code for someone who forgot their password. They enter it under Sign in, Forgot password. It works once, for 24 hours.", style = Type.small)
            LabeledInput("Their handle", handle, { handle = it.removePrefix("@").filter { ch -> ch.isLetterOrDigit() || ch == '_' } }, "theirname", 21)
            PrimaryButton("Make reset code", {
                val h = handle
                session.call { made = h to session.api.adminReset(h) }
            }, modifier = Modifier.fillMaxWidth(), enabled = handle.length >= 3)
            made?.let { (h, c) ->
                Card {
                    Text("Reset code for @$h", style = Type.title)
                    Text(c, style = Type.h1.copy(letterSpacing = 4.sp))
                    Text("Give it to them yourself, in person or in a private message. Anyone with the code can set the password.", style = Type.tiny)
                }
            }
        }
    }
}
