package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Who is on a song: picked from a list while you type, a name for whoever
// isn't here yet, and the question that puts a song on somebody's page.

private const val MOST = 9

/** The people of a song and the names of those who aren't here. [waits] are the handles that were asked and haven't answered. */
data class OnSong(val people: List<Person> = emptyList(), val guests: List<String> = emptyList(), val waits: Set<String> = emptySet()) {
    val handles: List<String> get() = people.map { it.handle }

    companion object {
        fun of(t: Track) = OnSong(t.feats + t.asked, t.guests, t.asked.mapTo(HashSet()) { it.handle })
    }
}

/** The field of a form: chips, what is typed, and who that could be. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WhoElse(session: SocialSession, value: OnSong, onChange: (OnSong) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    val name = text.trim().replace(Regex("\\s+"), " ")
    val bare = name.removePrefix("@")
    LaunchedEffect(bare) { delay(200); asked = bare.lowercase() }
    val found = if (asked.isEmpty()) null else session.load("search-artists-$asked") { session.api.search(asked, "artists").artists }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Collaborators", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
        if (value.people.isNotEmpty() || value.guests.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in value.people) Row(Modifier.clip(PillShape).background(Colors.raised).padding(start = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(p, 28.dp)
                Spacer(Modifier.width(9.dp))
                Column {
                    Text(p.label, style = Type.title.copy(fontSize = 14.sp), maxLines = 1)
                    if (p.handle in value.waits) Text("Asked", style = Type.tiny)
                }
                IconButton(Glyph.Close, "Take ${p.label} off", { onChange(value.copy(people = value.people - p)) }, size = 40.dp, icon = 15.dp, tint = Colors.dim)
            }
            for (g in value.guests) Row(Modifier.clip(PillShape).background(Colors.raised).clickable { text = g }.padding(start = 14.dp).semantics { contentDescription = "Find $g on Deivox" }, verticalAlignment = Alignment.CenterVertically) {
                Text(g, style = Type.title.copy(fontSize = 14.sp), maxLines = 1)
                IconButton(Glyph.Close, "Take $g off", { onChange(value.copy(guests = value.guests - g)) }, size = 40.dp, icon = 15.dp, tint = Colors.dim)
            }
        }
        if (value.people.size + value.guests.size < MOST) Column {
            Input(text, { text = it }, "A name or a @handle", maxLength = 40, lead = Glyph.Person)
            val some = if (bare.isEmpty()) emptyList() else found?.value.orEmpty().filter { !session.isMe(it) && it.handle !in value.handles }.take(5)
            for (p in some) Choice({ Face(p, 36.dp) }, { Name(p, Modifier.weight(1f, fill = false)) }, "@${p.handle}") {
                // They joined since: their name makes room for them.
                onChange(value.copy(people = value.people + p, guests = value.guests.filterNot { it.equals(bare, ignoreCase = true) })); text = ""
            }
            if (bare.isNotEmpty() && !name.startsWith("@") && value.guests.none { it.equals(bare, ignoreCase = true) }) Choice(
                { NameSpot() }, { Text("Add “$bare” as a name", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, "If they aren't on Deivox yet",
            ) { onChange(value.copy(guests = value.guests + bare)); text = "" }
            if (name.startsWith("@") && asked == bare.lowercase() && found?.value != null && some.isEmpty()) Text("Nobody by that handle. Without the @ you can add a name", style = Type.small, modifier = Modifier.padding(top = 6.dp))
        }
        Text(
            (if (value.guests.isNotEmpty()) "Tap a name to look for them once they have joined. " else "") +
                if (value.people.isNotEmpty()) "They're asked first. With their yes the song is on their page too" else "People on Deivox are asked first, and with their yes the song is on their page too",
            style = Type.tiny,
        )
    }
}

@Composable
internal fun NameSpot() = Box(Modifier.size(36.dp).clip(CircleShape).background(Colors.up), contentAlignment = Alignment.Center) { Icon(Glyph.Person, Colors.dim, 18.dp) }

@Composable
private fun Choice(face: @Composable () -> Unit, name: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit, about: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
) {
    face()
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { name() }; Text(about, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    Icon(Glyph.Plus, Colors.on, 18.dp)
}

/** Whether the viewer is on [t], asked of them. [song] shows which one it is about, where that isn't plain. */
@Composable
fun AskedOn(session: SocialSession, t: Track, song: Boolean, then: () -> Unit) {
    fun answer(yes: Boolean) = session.call {
        if (yes) session.fresh(Track.from(session.api.post("/v1/tracks/${t.id}/feat").getJSONObject("track"))) else session.api.delete("/v1/tracks/${t.id}/feat")
        session.message = if (yes) "You're on it. It's on your page now" else "All right, you stay off it"
        then()
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (song) Cover(t.cover, t.id, Modifier.size(56.dp).clickable { session.play(t) }, corner = 8.dp, peaks = t.peaks) { PlayDisc(session.player.current == t.id && session.player.playing, 34.dp) }
            else Face(t.artist, 46.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).clickable { session.open(Route.TrackPage(t.id)) }) {
                Text("${t.artist.label} says you're on ${if (t.isPhoto) "this photo" else if (song) t.title else "this song"}", style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("With your yes it's on your page too", style = Type.small)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Push("Put me on it", { answer(true) }, Modifier.weight(1f), icon = Glyph.Check)
            Push("No", { answer(false) }, look = Look.Quiet)
        }
    }
}
