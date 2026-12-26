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
import org.paw.app.MixDesk
import org.paw.app.SongController
import org.paw.app.model.MixMove
import org.paw.app.model.MixRole
import org.paw.app.model.Track
import org.paw.app.model.VoicePlace

// "Mix for me" has the whole screen: what it did to every track, one line
// each, with why and a switch to take it back, and the song to listen to.
// Everything is heard at once and nothing is on the song until Keep it.

@Composable
internal fun MixPage(controller: SongController, onMaster: () -> Unit, onClose: () -> Unit) {
    var desk by remember(controller) { mutableStateOf<MixDesk?>(null) }
    DisposableEffect(controller) {
        val opened = controller.openMixDesk()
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
        Column(Modifier.fillMaxWidth().card().padding(12.dp)) {
            Text("Your voice", style = NameStyle)
            VSpace(8.dp)
            Segmented(VoicePlace.entries.map { it.title }, desk.choice.place.ordinal, { desk.place(VoicePlace.entries[it]) }, Modifier.fillMaxWidth().testTag("mix-place"))
        }
        for (t in desk.tracks) TrackCard(desk, t, asked == t.id) { asked = if (asked == t.id) null else t.id }
        VSpace(6.dp)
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
                Text(role.title, style = ButtonStyle.copy(fontSize = 13.sp), maxLines = 1)
                HSpace(6.dp)
                androidx.compose.foundation.Canvas(Modifier.width(12.dp).height(12.dp)) { strokePath(Colors.dim, 0.12f, 0.34f, 0.5f, 0.7f, 0.88f, 0.34f) }
            }
        }
        if (asked) {
            val chips = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp).scrollCues(chips, vertical = false, color = Colors.raised).horizontalScroll(chips),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) { for (r in MixRole.entries) Toggle(r.title, r == role, Colors.accent, onClick = { onAsk(); desk.role(track.id, r) }) }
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
