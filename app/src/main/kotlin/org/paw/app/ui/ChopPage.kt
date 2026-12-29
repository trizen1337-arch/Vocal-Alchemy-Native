package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.window.Dialog
import kotlin.math.abs
import kotlin.math.roundToInt
import org.paw.app.ChopDesk
import org.paw.app.SongController
import org.paw.app.model.ChopMode
import org.paw.app.model.Clip
import org.paw.app.model.LevelHeld
import org.paw.app.model.SegmentKind
import org.paw.app.model.Track
import org.paw.app.model.VocalPhrase
import org.paw.app.model.layersUnder
import org.paw.app.model.phraseTakes

// "Chop" and "Even out" for the selected clip. The lines stand on the clip
// itself in the timeline above (ClipLane), so this strip only holds the choices.

private val MODES = listOf(ChopMode.Phrases to "Phrases", ChopMode.Silence to "Silence", ChopMode.Hits to "Hits", ChopMode.Beat to "Beat", ChopMode.Auto to "Auto")
private val PER_BEAT = listOf(0.25f to "4 beats", 1f to "1 beat", 2f to "1/2", 4f to "1/4")

/** What the way of cutting does, for somebody who opens it the first time. */
private fun ChopMode.line(): String = when (this) {
    ChopMode.Phrases -> "Cuts in the pauses between phrases"
    ChopMode.Silence -> "Finds the parts where nothing is heard"
    ChopMode.Hits -> "Cuts right before each drum hit or note"
    ChopMode.Beat -> "Cuts on the beat"
    ChopMode.Auto -> "Cuts in pauses and where the sound changes"
}

@Composable
internal fun ChopPage(controller: SongController, ui: SongUi, track: Track, clip: Clip, level: Boolean, modifier: Modifier) {
    val desk = remember(clip.id, level, ui.edit.chopAsk) { controller.openChop(track.id, clip.id, level, ui.edit.chopWish) }
    DisposableEffect(desk) {
        ui.edit.chop = desk
        onDispose { desk?.close(); if (ui.edit.chop === desk) ui.edit.chop = null }
    }
    if (desk == null) { LaunchedEffect(Unit) { ui.edit.closeTool() }; return }
    LaunchedEffect(clip, track.clips, controller.song.tempoBpm) { desk.follow() }
    LaunchedEffect(controller.tryingOut) { if (!controller.tryingOut) desk.heardOut() }
    val done = { if (desk.apply()) ui.edit.closeTool() }
    // What was found for the clip as it is, once it has been listened to.
    val toPads = ui.edit.chopToPads
    if (toPads != null && !level && desk.progress == null) desk.view?.let { v ->
        LaunchedEffect(Unit) { desk.quiet() }
        PadPicker(controller, ui, track.id, remember(v, desk.settings.fadeMs) { desk.padPieces() }, toPads) { ui.edit.chopToPads = null }
    }
    val listening = desk.progress?.takeIf { desk.view == null || it > 0f }
    ToolPage(if (level) "Even out" else "Chop", if (listening != null) (if (listening > 0f) "Listening… ${(listening * 100).roundToInt()}%" else "Listening…") else desk.summary, ui, modifier, done = false) {
        val tall = rememberScrollState()
        Column(Modifier.fillMaxWidth().heightIn(max = 236.dp).verticalScroll(tall), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (level) Levels(controller, desk) else Cuts(controller, ui, desk, track, clip)
            desk.error?.let { Text(it, style = DimStyle.copy(color = Colors.red)) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Cancel", ui.edit::closeTool, Modifier.weight(1f), padding = 4.dp, height = 44.dp)
            AppButton(if (desk.hearing == ChopDesk.ALL) "Stop" else "Hear it", { desk.hear(ChopDesk.ALL) }, Modifier.weight(1f).testTag("chop-hear"), enabled = desk.view != null, accent = Colors.on, filled = desk.hearing == ChopDesk.ALL, padding = 4.dp, height = 44.dp)
            AppButton(
                if (level) "Even out" else if (desk.settings.takeOut && desk.silent > 0) "Take out ${desk.silent}" else "Chop", done,
                Modifier.weight(1.3f).testTag("chop-apply"), enabled = desk.ready, accent = Colors.accent, filled = true, padding = 4.dp, height = 44.dp,
            )
        }
    }
}

@Composable
private fun ColumnScope.Cuts(c: SongController, ui: SongUi, desk: ChopDesk, track: Track, clip: Clip) {
    val s = desk.settings
    var more by remember { mutableStateOf(false) }
    val under = track.layersUnder(clip)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((m, name) in MODES) Toggle(name, s.mode == m, Colors.accent, { desk.set(s.copy(mode = m)) }, Modifier.height(40.dp).testTag("chop-${m.name}"))
    }
    Text(s.mode.line(), style = DimStyle)
    if (s.mode == ChopMode.Beat) {
        Segmented(PER_BEAT.map { it.second }, PER_BEAT.indexOfFirst { it.first == s.perBeat }, { desk.set(s.copy(perBeat = PER_BEAT[it].first)) }, Modifier.fillMaxWidth())
        if (desk.ownBeat) Segmented(listOf("The song's beat", "Its own beat"), if (desk.onOwnBeat) 1 else 0, { desk.useOwnBeat(it == 1) }, Modifier.fillMaxWidth())
    } else Setting("Cuts", if (s.sensitivity < 0.35f) "Few" else if (s.sensitivity > 0.65f) "Many" else "Usual", s.sensitivity, 0.5f) { desk.set(s.copy(sensitivity = it)) }
    Pieces(c, desk)
    AppButton("Put the pieces on pads", { ui.edit.chopToPads = false }, Modifier.fillMaxWidth().testTag("chop-pads"), enabled = desk.view != null && desk.progress == null, accent = Colors.accent, height = 44.dp)
    for (x in desk.view?.changes.orEmpty().take(12)) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { desk.quiet(); desk.view?.let { c.seek(it.from(x.segment)) } }.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(clockOf(c, desk.view!!.from(x.segment)), style = NumberStyle)
        Text("It gets ${x.words}".replace("gets with", "goes on with"), style = BodyStyle, modifier = Modifier.weight(1f))
    }
    val rests = s.mode == ChopMode.Phrases || s.mode == ChopMode.Silence || s.mode == ChopMode.Auto
    if (rests) SwitchRow("Take the silent parts out", if (under.isEmpty()) "Everything else stays where it is" else "The takes under them stay quiet there", s.takeOut) { desk.set(s.copy(takeOut = it)) }
    if (under.isNotEmpty()) {
        SwitchRow("Cut the takes under it too", "At the same places, so you can swap piece by piece", s.under) { desk.set(s.copy(under = it)) }
        PickTakes(ui, desk, track, clip)
    }
    AppButton(if (more) "Fewer settings" else "More settings", { more = !more }, padding = 8.dp, height = 40.dp)
    if (!more) return
    Setting("Shortest piece", ms(s.minMs), pos(s.minMs, 30, 4000), pos(s.mode.usualMin(), 30, 4000)) { desk.set(s.copy(minMs = at(it, 30, 4000))) }
    if (rests) Setting("Room around sound", ms(s.padMs), s.padMs / 300f, 0.2f) { desk.set(s.copy(padMs = (it * 30).roundToInt() * 10)) }
    Setting("Fades", ms(s.fadeMs), s.fadeMs / 100f, 0.1f) { desk.set(s.copy(fadeMs = (it * 100).roundToInt())) }
    SwitchRow("Fade at every cut", "Off, a cut can't be heard until you move a piece", s.fadeAll) { desk.set(s.copy(fadeAll = it)) }
    SwitchRow(if (s.mode == ChopMode.Beat) "Exactly on the line" else "Cuts go to the beat", if (s.mode == ChopMode.Beat) "Off, a cut goes ahead of a hit that came early" else "Only where one is close by", s.snap) { desk.set(s.copy(snap = it)) }
}

private fun ChopMode.usualMin(): Int = org.paw.app.model.ChopSettings(this).minMs
// Short times are the common ones, so they get most of the travel.
private fun pos(ms: Int, lo: Int, hi: Int) = kotlin.math.sqrt((ms - lo).toFloat() / (hi - lo)).coerceIn(0f, 1f)
private fun at(p: Float, lo: Int, hi: Int) = ((lo + p * p * (hi - lo)) / 10).roundToInt() * 10
private fun ms(v: Int) = if (v >= 1000) "%.1f s".format(v / 1000f) else "$v ms"
private fun clockOf(c: SongController, frame: Long) = formatShortTime(frame, c.song.sampleRate)

@Composable
private fun Setting(label: String, value: String, at: Float, usual: Float, onSet: (Float) -> Unit) {
    var live by remember(at) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(116.dp))
        MiniSlider(live ?: at, { live = it }, Modifier.weight(1f).semantics { contentDescription = label }, onCommit = { live?.let(onSet); live = null }, onReset = { live = null; onSet(usual) })
        Text(value, style = NumberDimStyle, maxLines = 1, modifier = Modifier.padding(start = 10.dp).width(54.dp))
    }
}

/** One piece after the other, each by itself. */
@Composable
private fun Pieces(c: SongController, desk: ChopDesk) {
    val v = desk.view ?: return
    if (v.segments.size < 2) return
    var at by remember(v) { mutableIntStateOf(0) }
    val g = v.segments[at]
    fun go(to: Int) { at = to; desk.quiet(); desk.hear(to) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Colors.well).padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppButton("‹", { go(at - 1) }, Modifier.semantics { contentDescription = "Piece before" }, enabled = at > 0, height = 40.dp)
        Column(Modifier.weight(1f)) {
            Text("Piece ${at + 1} of ${v.segments.size}", style = NameStyle, maxLines = 1)
            Text(clockOf(c, v.from(at)) + " · " + ms(((v.to(at) - v.from(at)) * 1000 / c.song.sampleRate).toInt()) + when (g.kind) { SegmentKind.Silent -> " · silent"; SegmentKind.Faint -> " · faint"; else -> "" }, style = NumberDimStyle, maxLines = 1)
        }
        AppButton(if (desk.hearing == at) "Stop" else "Hear", { desk.hear(at) }, Modifier.testTag("chop-piece"), accent = Colors.on, filled = desk.hearing == at, height = 40.dp)
        AppButton("›", { go(at + 1) }, Modifier.semantics { contentDescription = "Next piece" }, enabled = at < v.segments.lastIndex, height = 40.dp)
    }
}

/** The takes on this track piece by piece. The picker stands on the screen, not in here: with the first take that is
 *  kept another clip is the chosen one, and this page is gone. */
@Composable
private fun PickTakes(ui: SongUi, desk: ChopDesk, track: Track, clip: Clip) {
    var wanted by remember { mutableStateOf(false) }
    val v = desk.view
    LaunchedEffect(wanted, desk.progress, v) {
        if (!wanted || desk.progress != null || v == null) return@LaunchedEffect
        wanted = false
        val whole = VocalPhrase(clip.start, clip.end)
        val pieces = v.segments.indices.filter { v.segments[it].kind == SegmentKind.Sound }.map { VocalPhrase(v.from(it), v.to(it)) }
        if (pieces.isEmpty()) return@LaunchedEffect
        desk.quiet()
        ui.edit.picking = TakePick(track.id, whole, pieces, track.phraseTakes(whole).filter { it.gain > 0f })
    }
    // Cut where none of the takes is in the middle of a word.
    AppButton("Pick the best take, piece by piece", { wanted = true; desk.set(desk.settings.copy(under = true)) }, Modifier.fillMaxWidth().testTag("chop-takes"),
        enabled = !track.backing && v != null && v.segments.any { it.kind == SegmentKind.Sound }, accent = Colors.accent, height = 44.dp)
}

/** What the take picker was opened with: the clip's place, its pieces, and the takes there were. */
internal class TakePick(val track: Int, val whole: VocalPhrase, val pieces: List<VocalPhrase>, val takes: List<Clip>)

@Composable
internal fun TakePicker(c: SongController, ui: SongUi) {
    val p = ui.edit.picking ?: return
    val track = c.song.track(p.track) ?: return
    Dialog(onDismissRequest = { ui.edit.picking = null }) {
        PhraseComp(c, track, p.whole, p.pieces.mapIndexed { i, part -> Triple(i, "Piece ${i + 1} of ${p.pieces.size}", part) }, p.takes, word = "Piece") { ui.edit.picking = null }
    }
}

@Composable
private fun ColumnScope.Levels(c: SongController, desk: ChopDesk) {
    val v = desk.view
    Text(
        if (v == null) "Compares each phrase with the ones around it" else if (v.hints.isEmpty()) "Every phrase is about as loud as the ones around it. Nothing to do here."
        else "Brings these part of the way back to the phrases around them. The rest stays as you sang or played it.", style = DimStyle,
    )
    if (v == null || v.hints.isEmpty()) return
    for (h in v.hints) {
        val held = when (h.held) { LevelHeld.Noise -> ", not more because of the noise in it"; LevelHeld.Headroom -> ", not more because it would clip"; null -> "" }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppButton(if (desk.hearing == h.segment) "Stop" else clockOf(c, v.from(h.segment)), { desk.hear(h.segment) }, Modifier.width(76.dp), accent = Colors.on, filled = desk.hearing == h.segment, padding = 4.dp, height = 40.dp)
            SwitchRow("%+.1f dB".format(h.gainDb), "%.0f dB %s than around it".format(abs(h.offDb), if (h.offDb > 0) "louder" else "softer") + held, h.segment !in desk.left, Modifier.weight(1f).padding(start = 10.dp)) { desk.take(h.segment, it) }
        }
    }
    Segmented(listOf("As it was", "Evened out"), if (desk.before) 0 else 1, { desk.hearBefore(it == 0) }, Modifier.fillMaxWidth())
}
