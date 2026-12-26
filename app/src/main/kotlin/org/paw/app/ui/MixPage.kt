package org.paw.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.MixDesk
import org.paw.app.SongController
import org.paw.app.model.MixMove
import org.paw.app.model.MixRole
import org.paw.app.model.MixStyle
import org.paw.app.model.Track
import org.paw.app.model.VoicePlace

// "Mix for me" has the whole screen: what it did to every track, one line
// each, with why and a switch to take it back, and the song to listen to.
// Everything is heard at once and nothing is on the song until Keep it.

@Composable
internal fun MixPage(controller: SongController, onMaster: () -> Unit, wish: String? = null, onClose: () -> Unit) {
    var desk by remember(controller) { mutableStateOf<MixDesk?>(null) }
    DisposableEffect(controller) {
        val opened = controller.openMixDesk()
        if (wish != null) opened?.ask(wish)
        desk = opened
        if (opened == null) onClose()
        onDispose { opened?.close() }
    }
    BackHandler(onBack = onClose)
    val d = desk
    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        if (d == null) return@BoxWithConstraints
        if (maxHeight < SHORT_HEIGHT) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Header(d, onClose)
                Moves(d, Modifier.weight(1f))
            }
            Column(Modifier.width(320.dp).fillMaxHeight().background(Colors.panel).verticalScroll(rememberScrollState()).padding(12.dp)) { Listen(controller, d, onMaster, onClose) }
        } else Column(Modifier.fillMaxSize()) {
            Header(d, onClose)
            Moves(d, Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 16.dp, vertical = 10.dp)) { Listen(controller, d, onMaster, onClose) }
        }
    }
}

@Composable
private fun Header(desk: MixDesk, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(CloseGlyph, onClick = onClose, size = 48.dp, modifier = Modifier.semantics { contentDescription = "Close Mix for me" })
        Text("Mix for me", style = TitleStyle, modifier = Modifier.weight(1f).padding(start = 4.dp))
        // As loud as the new one: only the mix is to be judged.
        if (desk.plan != null) Toggle("Before", desk.before, Colors.warn, onClick = { desk.hearBefore(!desk.before) }, modifier = Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun Moves(desk: MixDesk, modifier: Modifier) {
    val scroll = rememberScrollState()
    var asked by remember { mutableStateOf<Int?>(null) }  // the track whose role is being chosen
    Column(modifier.fillMaxWidth().verticalScrollbar(scroll).verticalScroll(scroll).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Wanted(desk)
        for (t in desk.tracks) TrackCard(desk, t, asked == t.id) { asked = if (asked == t.id) null else t.id }
        VSpace(6.dp)
    }
}

private class Hint(val text: String, val words: String, val needs: List<MixRole>)

private val VOICES = MixRole.entries.filter { it.voice }
private val HINTS = listOf(
    Hint("Voice up", "voice up", listOf(MixRole.Lead)), Hint("Clearer words", "clearer words", listOf(MixRole.Lead)), Hint("More space", "more space", VOICES), Hint("Drier", "drier", VOICES),
    Hint("Wider", "wider", emptyList()), Hint("More bass", "more bass", listOf(MixRole.Bass)), Hint("Punchier", "punchier", listOf(MixRole.Kick, MixRole.Snare, MixRole.Drums)),
    Hint("Softer hats", "softer hats", listOf(MixRole.Hats)), Hint("Melody back", "melody back", listOf(MixRole.Melody)),
)

/** What kind of music it is, where the voice goes, and anything else in words. */
@Composable
private fun Wanted(desk: MixDesk) {
    val roles = desk.choice.roles.values
    var words by remember(desk) { mutableStateOf(desk.choice.words) }
    LaunchedEffect(words) {
        if (words.trim() == desk.choice.words) return@LaunchedEffect
        delay(500)  // still being typed
        desk.ask(words)
    }
    Column(Modifier.fillMaxWidth().card().padding(12.dp)) {
        val styles = rememberScrollState()
        Row(Modifier.fillMaxWidth().scrollCues(styles, vertical = false, color = Colors.raised).horizontalScroll(styles), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (s in MixStyle.entries) Toggle(s.title, s == desk.choice.style, Colors.accent, onClick = { desk.style(s) }, modifier = Modifier.testTag("mix-style-$s"))
        }
        if (desk.sung) {
            VSpace(12.dp)
            Text("Your voice", style = NameStyle)
            VSpace(8.dp)
            Segmented(VoicePlace.entries.map { it.title }, desk.choice.place.ordinal, { desk.place(VoicePlace.entries[it]) }, Modifier.fillMaxWidth().testTag("mix-place"))
        }
        VSpace(12.dp)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            NameField(words, { words = it }, Modifier.fillMaxWidth().padding(end = if (words.isEmpty()) 0.dp else 48.dp).testTag("mix-words"), maxLength = 300)
            if (words.isEmpty()) Text("Say what you want, in your own words", style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 13.dp))
            else IconButton(CloseGlyph, onClick = { words = ""; desk.ask("") }, tint = Colors.dim, modifier = Modifier.align(Alignment.CenterEnd).semantics { contentDescription = "Clear what you asked for" })
        }
        VSpace(8.dp)
        val hints = rememberScrollState()
        Row(Modifier.fillMaxWidth().scrollCues(hints, vertical = false, color = Colors.raised).horizontalScroll(hints), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (h in HINTS) if (h.needs.isEmpty() && roles.size > 1 || h.needs.any { it in roles }) {
                val said = words.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                Toggle(h.text, h.words in said, Colors.on, onClick = {
                    words = (if (h.words in said) said - h.words else said + h.words).joinToString(", ")
                    desk.ask(words)
                })
            }
        }
        val wish = desk.choice.wish
        val (can, cant) = wish.sorted(roles)
        if (can.isNotEmpty()) Text(can.joinToString(", "), style = DimStyle.copy(color = Colors.on), modifier = Modifier.padding(top = 8.dp).testTag("mix-heard"))
        if (cant.isNotEmpty()) Text("Not on a track of its own here: ${cant.joinToString(", ")}", style = DimStyle.copy(color = Colors.warn), modifier = Modifier.padding(top = 8.dp))
        if (wish.lost.isNotEmpty()) Text("Not understood: ${wish.lost.joinToString(", ")}", style = DimStyle.copy(color = Colors.warn), modifier = Modifier.padding(top = 8.dp))
    }
}

/** A track, what it is, and what was done to it. */
@Composable
private fun TrackCard(desk: MixDesk, track: Track, asked: Boolean, onAsk: () -> Unit) {
    val role = desk.choice.roles.getValue(track.id)
    val moves = desk.plan?.moves.orEmpty().filter { it.track == track.id }
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(trackColor(track.id))
            HSpace(9.dp)
            Text(track.name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            HSpace(8.dp)
            Row(
                Modifier.heightIn(min = 36.dp).clip(CircleShape).background(Colors.up).clickable(onClick = onAsk).testTag("mix-role-${track.id}").padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (track.id in desk.unsure) "Listening" else role.title, style = ButtonStyle.copy(fontSize = 13.sp), maxLines = 1)
                HSpace(6.dp)
                androidx.compose.foundation.Canvas(Modifier.width(12.dp).height(12.dp)) { strokePath(Colors.dim, 0.12f, 0.34f, 0.5f, 0.7f, 0.88f, 0.34f) }
            }
        }
        if (asked) for (some in listOf(MixRole.entries.filter { it.voice || it == MixRole.Leave }, MixRole.entries.filter { it.music })) {
            val chips = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).scrollCues(chips, vertical = false, color = Colors.raised).horizontalScroll(chips),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { for (r in some) Toggle(r.title, r == role, Colors.accent, onClick = { onAsk(); desk.role(track.id, r) }) }
        }
        for (m in moves) MoveRow(desk, m)
        val word = when {
            role == MixRole.Leave -> "Stays as it is"
            desk.plan == null || moves.isNotEmpty() -> null
            track.id in desk.silent -> "Too short or too quiet to go by"
            else -> "Sits right already"
        }
        if (word != null) Text(word, style = DimStyle, modifier = Modifier.padding(bottom = 8.dp))
    }
}

@Composable
private fun MoveRow(desk: MixDesk, m: MixMove) = SwitchRow(m.what, m.why, m.on, Modifier.testTag("mix-move-${m.track}-${m.step}").padding(vertical = 3.dp)) { desk.take(m.track, m.step, it) }

/** How it stands, the song, and the way out. */
@Composable
private fun Listen(controller: SongController, desk: MixDesk, onMaster: () -> Unit, onClose: () -> Unit) {
    val plan = desk.plan
    val error = desk.error ?: controller.message
    var kept by remember(desk) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
        if (error != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, style = DimStyle.copy(color = Colors.warn), modifier = Modifier.weight(1f))
            if (desk.error != null) AppButton("Again", onClick = { desk.retry() }, accent = Colors.dim, padding = 10.dp)
        } else Text(
            when {
                desk.listeningTo != null -> "Listening to ${desk.listeningTo}…"
                plan == null -> "Listening to your song…"
                desk.before -> "Your song as it was, as loud as the new mix"
                !plan.changes -> "Your mix stands right already"
                desk.loweredDb > 0f -> "Press play. It's all %.1f dB lower, so nothing clips".format(desk.loweredDb)
                else -> "Press play, and take back what you don't like"
            },
            style = DimStyle,
        )
    }
    PagePlayer(controller, "mix-seek")
    VSpace(10.dp)
    // A mastering was made for the old mix.
    val mastered = controller.song.master.mastering?.on == true
    AppButton(
        when {
            plan == null || desk.working -> "Listening…"
            !plan.changes -> "Nothing to change"
            mastered -> "Keep it and master again"
            else -> "Keep it"
        },
        enabled = desk.ready && !kept, accent = Colors.accent, filled = true, modifier = Modifier.fillMaxWidth().testTag("mix-keep"), height = 48.dp, fontSize = 15.sp,
        onClick = { if (desk.apply()) { kept = true; if (mastered) onMaster() else onClose() } },
    )
}
