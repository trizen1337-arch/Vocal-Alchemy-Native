package org.paw.app.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.paw.app.ui.AppButton
import org.paw.app.ui.Colors
import org.paw.app.ui.LabelStyle
import org.paw.app.ui.NumberStyle
import org.paw.app.ui.NameStyle

private fun day(ms: Long) = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(ms))

/** Crews and the weekly contest. */
@Composable
fun CrewsScreen(session: SocialSession) {
    var crews by remember { mutableStateOf<List<CrewSummary>?>(null) }
    var contests by remember { mutableStateOf<List<Contest>>(emptyList()) }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var slug by remember { mutableStateOf("") }
    var making by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        session.call {
            crews = session.api.myCrews()
            contests = session.api.contests()
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    TopBar("Crews and contests", onBack = { session.back() })
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading("Your crews")
        val list = crews
        when {
            list == null -> Loading()
            list.isEmpty() -> Note("You're not in a crew yet. Make one, or join with a code from a crew member.")
            else -> {
                for (c in list) {
                    Card(onClick = { session.open(Route.CrewPage(c.slug)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, style = NameStyle, modifier = Modifier.weight(1f))
                            if (c.role == "owner") Tag("Yours", Colors.accent)
                        }
                        Note("${c.members} members")
                    }
                }
            }
        }
        Card {
            Text("Join a crew", style = LabelStyle)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                org.paw.app.ui.NameField(code, { code = it.uppercase() }, Modifier.weight(1f), maxLength = 16)
                AppButton("Join", accent = Colors.accent, enabled = code.length >= 4, onClick = {
                    session.call { val c = session.api.joinCrew(code); code = ""; session.open(Route.CrewPage(c.slug)) }
                })
            }
        }
        if (!making) {
            AppButton("Make a crew", onClick = { making = true })
        } else {
            Card {
                Field("Crew name", name, { name = it })
                Field("Crew link", slug, { slug = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' } }, 24, "Letters, numbers and -")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("Make it", accent = Colors.accent, filled = true, enabled = name.length >= 2 && slug.length >= 3, onClick = {
                        session.call { val c = session.api.createCrew(name, slug); making = false; session.open(Route.CrewPage(c.slug)) }
                    })
                    AppButton("Cancel", accent = Colors.dim, onClick = { making = false })
                }
            }
        }
        Heading("Contests")
        if (contests.isEmpty()) Note("No contest running. When one starts, its beat shows up here.")
        for (c in contests) {
            Card(onClick = { session.open(Route.ContestPage(c.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title, style = NameStyle, modifier = Modifier.weight(1f))
                    Tag(if (c.open) "Open" else "Closed", if (c.open) Colors.green else Colors.dim)
                }
                Note("${day(c.startsAt)} to ${day(c.endsAt)}" + if (c.prize.isNotBlank()) " · ${c.prize}" else "")
            }
        }
    }
}
}

@Composable
fun CrewPage(session: SocialSession, slug: String) {
    var crew by remember(slug) { mutableStateOf<Crew?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var signupCode by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(slug, reload) { session.call { crew = session.api.crew(slug) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = crew?.name ?: "Crew", onBack = { session.back() })
        val c = crew ?: return@Column Loading()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Members", style = LabelStyle)
            for ((p, role) in c.members) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Avatar(p, 32.dp) { session.open(Route.ProfilePage(p.handle)) }
                    Text("  ${p.label}  @${p.handle}", style = NameStyle, modifier = Modifier.weight(1f))
                    if (role == "owner") Tag("Owner", Colors.accent)
                }
            }
            if (c.youAreMember) {
                PrimaryButton("Crew chat", {
                    session.call { val r = session.api.crewRoom(slug); session.open(Route.RoomPage(r.id)) }
                }, modifier = Modifier.fillMaxWidth(), icon = Glyph.Chat)
                Card {
                    Text("Bring people in", style = LabelStyle)
                    Text("Crew code: ${c.inviteCode}", style = NumberStyle)
                    Note("People with an account join with this code. For someone new, make a sign-up code: it makes their account and adds them here.")
                    val s = signupCode
                    if (s != null) Text("Sign-up code: $s", style = NumberStyle)
                    AppButton("Make a sign-up code", onClick = { session.call { signupCode = session.api.crewInvite(slug) } })
                }
                Card {
                    Text("Crew push", style = LabelStyle)
                    Note(if (c.pushAvailable) "Once a week the crew can push one member's song into Hot for 24 hours. Tap Push on a song below." else "Used this week. A new one comes Monday.")
                }
            }
            Text("Songs", style = LabelStyle)
            if (c.tracks.isEmpty()) Note("No songs yet.")
            for (t in c.tracks) {
                TrackCard(t, session, onOpen = { session.open(Route.TrackPage(t.id)) }, onArtist = { session.open(Route.ProfilePage(t.artist.handle)) }, source = "crew", inset = 0.dp)
                if (c.youAreMember && c.pushAvailable) {
                    AppButton("Push “${t.title}” for the crew", accent = Colors.green, onClick = {
                        session.call { session.api.crewPush(slug, t.id); reload++; session.message = "Crew push is on for 24 hours" }
                    })
                }
            }
            if (c.youAreMember && !c.youOwn) {
                AppButton("Leave crew", accent = Colors.red, onClick = { session.call { session.api.leaveCrew(slug); session.back() } })
            }
        }
    }
}

@Composable
fun ContestPage(session: SocialSession, id: String) {
    val context = LocalContext.current
    var data by remember(id) { mutableStateOf<Pair<Contest, List<ChartEntry>>?>(null) }
    var mine by remember { mutableStateOf<List<Track>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, reload) {
        session.call {
            data = session.api.contest(id)
            session.me?.handle?.let { mine = session.api.userTracks(it) }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = data?.first?.title ?: "Contest", onBack = { session.back() })
        val (c, entries) = data ?: return@Column Loading()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("${day(c.startsAt)} to ${day(c.endsAt)} · free to enter" + if (c.prize.isNotBlank()) " · prize: ${c.prize}" else "")
            if (c.rules.isNotBlank()) Text(c.rules, style = org.paw.app.ui.BodyStyle)
            AppButton("Download the beat", accent = Colors.accent, onClick = {
                session.call {
                    val where = saveToDownloads(context, session.api, c.beat, "${c.title} beat.ogg", "audio/ogg")
                    session.message = "Beat saved to $where. In a new song, Add beat brings it in"
                }
            })
            if (c.open) {
                val eligible = mine.filter { it.contestId == null }
                if (entries.none { it.track.artist.handle == session.me?.handle }) {
                    Card {
                        Text("Enter", style = LabelStyle)
                        Note("Record on the beat in the studio, post it, then pick it here. One entry each, made during the contest.")
                        for (t in eligible.take(5)) {
                            AppButton("Enter “${t.title}”", onClick = { session.call { session.api.enterContest(id, t.id); reload++ } })
                        }
                    }
                }
            }
            Text("Standings", style = LabelStyle)
            Note("By judged rating, counted while the contest runs.")
            if (entries.isEmpty()) Note("No entries yet.")
            for (e in entries) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("#${e.rank}", style = NumberStyle, modifier = Modifier.padding(end = 8.dp))
                    Column(Modifier.weight(1f)) {
                        TrackCard(e.track, session, onOpen = { session.open(Route.TrackPage(e.track.id)) }, onArtist = { session.open(Route.ProfilePage(e.track.artist.handle)) }, inset = 0.dp)
                    }
                }
            }
        }
    }
}
