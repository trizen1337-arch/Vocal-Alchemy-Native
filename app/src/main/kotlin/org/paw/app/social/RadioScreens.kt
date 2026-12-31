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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Deivox Radio: one line of songs for everyone, picked by the team, with the
// best of the week in between. It goes on by itself while you do other things.

private val Dial = Brush.linearGradient(listOf(Colors.warn.copy(alpha = 0.30f), Colors.accent.copy(alpha = 0.26f), Colors.panel))

/** The song that is on for you: the one in the player when you're tuned in, or what the line starts with. */
private fun SocialSession.onNow(line: List<Track>): Track? = if (onAir) nowPlaying ?: line.firstOrNull() else line.firstOrNull()

/** Dark where the icon is, and hardly there at the rim. */
private val Shade = Brush.radialGradient(0f to Colors.bg.copy(alpha = 0.72f), 0.58f to Colors.bg.copy(alpha = 0.72f), 1f to Colors.bg.copy(alpha = 0.25f))

/** With [art] the song's cover fills the button, darkened in the middle so that play can be read on any picture. */
@Composable
private fun TuneButton(session: SocialSession, line: List<Track>, size: Int, art: Track? = null) {
    val busy = session.onAir && (session.player.playing || session.player.loading)
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Colors.warn).clickable { session.tuneIn(line) }.semantics { contentDescription = if (busy) "Pause the radio" else "Play the radio" },
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            // What is left of the gold is a ring around it.
            Cover(art.cover, art.id, Modifier.matchParentSize().padding(2.dp), corner = size.dp, peaks = art.peaks)
            Box(Modifier.matchParentSize().padding(2.dp).clip(CircleShape).background(Shade))
        }
        Icon(if (busy) Glyph.Pause else Glyph.Play, if (art != null) Color.White else Colors.ink, (size * 0.42f).dp)
    }
}

/** On Discover: what is on, and a button to tune in. Not there while nothing is on. */
@Composable
fun OnAir(session: SocialSession) {
    var line by remember { mutableStateOf<List<Track>>(emptyList()) }
    Work(Unit) { session.quietly { session.api.radio() }?.let { line = it.line } }
    val t = session.onNow(line) ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(Colors.panel).background(Dial).clickable { session.open(Route.Radio) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TuneButton(session, line, 56, t)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Radio, Colors.warn, 16.dp); Text("  Deivox Radio", style = Type.title.copy(color = Colors.warn)) }
            Text(t.title, style = Type.title.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

@Composable
fun RadioPage(session: SocialSession) {
    val load = session.load("radio") { session.api.radio() }
    Page("Deivox Radio", session, actions = { if (session.me?.isTeam == true) IconButton(Glyph.Shield, "The team's picks", { session.open(Route.RadioPicks) }, tint = Colors.warn) }) {
        Ready(load, big = true) { r ->
            val now = session.onNow(r.line)
            if (now == null) Empty(Glyph.Radio, "Nothing on yet", "The team is picking the first songs.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(24.dp)).background(Colors.panel).background(Dial).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Cover(now.cover, now.id, Modifier.size(196.dp), corner = 18.dp, peaks = now.peaks)
                        Text(now.title, style = Type.h1, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp).clickable { session.open(Route.TrackPage(now.id)) })
                        Text(now.names(), style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center, modifier = Modifier.clickable { session.open(Route.ProfilePage(now.artist.handle)) }.padding(4.dp))
                        r.picks[now.id]?.let { p -> Text(if (p.note.isBlank()) "Picked by ${p.by?.label ?: "the team"}" else "“${p.note}”  ${p.by?.label ?: "The team"}", style = Type.small.copy(color = Colors.warn), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)) }
                        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            val t = session.now(now)
                            IconButton(if (t.youLiked) Glyph.LikeFilled else Glyph.Like, if (t.youLiked) "Take the like back" else "Like", { session.like(now) }, tint = if (t.youLiked) Colors.accent else Colors.text, size = 50.dp)
                            TuneButton(session, r.line, 72)
                            IconButton(Glyph.Next, "Next", { if (session.onAir) session.skip(1) else session.tuneIn(r.line, r.line.getOrNull(1)) }, size = 50.dp)
                        }
                    }
                }
                item { Text("Picked by the team, with the best of the week and new songs nobody has heard yet in between. It's the same line for everyone. No ads, and skip as much as you like.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp)) }
                val at = r.line.indexOfFirst { it.id == now.id }
                val next = r.line.drop(at + 1)
                if (next.isNotEmpty()) item { Section("Coming up") }
                items(next, key = { it.id }) { t ->
                    val p = r.picks[t.id]
                    RadioRow(session, t, p?.let { it.note.ifBlank { null } }) { session.tuneIn(r.line, t) }
                }
            }
        }
    }
}

@Composable
private fun RadioRow(session: SocialSession, t: Track, note: String?, trail: @Composable () -> Unit = { MoreMenu(session.trackMenu(t), Glyph.Dots, Colors.dim, 40.dp) }, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.cover, t.id, Modifier.size(50.dp), corner = 10.dp, peaks = t.peaks)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text("“$note”", style = Type.tiny.copy(color = Colors.warn), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(clock(t.durationMs), style = Type.small.copy(fontFeatureSettings = "tnum"))
        trail()
    }
}

/** For the team: every pick, and a way to add one. */
@Composable
fun RadioPicksPage(session: SocialSession) {
    val load = session.load("radio-picks") { session.api.radioPicks() }
    fun off(t: Track) = session.call { session.api.delete("/v1/radio/${t.id}"); load.value = load.value?.filter { it.track?.id != t.id }; session.message = "${t.title} is off the radio" }
    Page("The team's picks", session, "On Deivox Radio", actions = { IconButton(Glyph.Plus, "Add a song", { session.pickForRadio { load.again() } }) }) {
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.Radio, "No picks yet", "Add songs here, or with the shield on any song. Until then the radio plays the best of the week.", "Add a song") { session.pickForRadio { load.again() } }
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item { Text("${count(list.size, "song")}, in a new order every day. New picks are on within five minutes.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(list, key = { it.track!!.id }) { p ->
                    val t = p.track!!
                    RadioRow(session, t, p.note.ifBlank { null }, trail = { IconButton(Glyph.Close, "Take it off", { off(t) }, tint = Colors.dim, size = 40.dp) }) { session.teamTools("track", t.id) { load.again() } }
                }
            }
        }
    }
}

/** Finds a song and puts it on. */
private fun SocialSession.pickForRadio(then: () -> Unit) = show { close ->
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Track>?>(null) }
    Work(q) {
        if (q.isBlank()) { found = null; return@Work }
        delay(300)
        quietly { api.search(q.trim(), "songs") }?.let { found = it.songs }
    }
    SheetBody("Add a song", "Search by its name or its artist.") {
        Column(Modifier.padding(horizontal = 16.dp)) { Input(q, { q = it }, "Song or artist", lead = Glyph.Search) }
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            val list = found
            if (list != null && list.isEmpty()) Text("Nothing by that name.", style = Type.small, modifier = Modifier.padding(20.dp))
            for (t in list.orEmpty()) RadioRow(this@pickForRadio, t, null, trail = { Icon(Glyph.Plus, Colors.dim, 22.dp); Spacer(Modifier.width(10.dp)) }) {
                close()
                askLine("Why this one?", "Listeners see it while it plays", yes = "Put it on", maxLength = 140, lines = 2, about = "You can leave it empty.") { note ->
                    call { api.put("/v1/radio/${t.id}", "note" to note.ifBlank { null }); message = "${t.title} is on Deivox Radio"; then() }
                }
            }
        }
    }
}
