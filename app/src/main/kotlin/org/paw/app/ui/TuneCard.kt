package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.NOTE_NAMES
import org.paw.app.model.StylePick
import org.paw.app.model.Track
import org.paw.app.model.Tune
import org.paw.app.model.TuneScale
import org.paw.app.model.TuneStyle
import org.paw.app.model.noteName
import org.paw.app.model.tune

/**
 * Pitch correction: a switch, a key, and how hard it pulls. The take is always
 * recorded as it was sung; all of this can be changed or taken off afterwards.
 */
@Composable
internal fun TunePage(controller: SongController, track: Track) {
    val tune = track.tune
    val on = tune?.on == true
    val color = trackColor(track)
    val turning = remember(track.id) { Turning() }
    var live by remember(track.id) { mutableStateOf<Tune?>(null) }
    var liveStyle by remember(track.id) { mutableStateOf<StylePick?>(null) }
    val shown = live ?: tune ?: Tune()
    val pick = liveStyle ?: track.tuneStyle
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 10.dp).testTag("tune-card")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pitch correction", style = TitleStyle.copy(fontSize = 17.sp), maxLines = 1)
                val now = turning.now
                if (now == null) Text("Pulls your voice onto the key, live", style = DimStyle.copy(fontSize = 12.5.sp), maxLines = 1)
                else Text("${now.first}  ${now.second}", style = NumberStyle.copy(color = color, lineHeight = 18.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            }
            Switch(on, "Pitch correction", Modifier.testTag("tune-switch")) { controller.switchTune(track.id, it) }
        }
        if (tune == null || !on) return@Column
        NoteReadout(controller, track.id, color)
        KeyRow(controller, track.id, tune, color)
        // Plain tuning by its feel, then the styles that bring something along.
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (f in TuneFeel.entries) Choice(f.name, pick == null && TuneFeel.of(shown.speedMs) == f, color, Modifier.weight(1f), "Feel ${f.name}") {
                controller.setTune(track.id, tune.copy(speedMs = f.ms), null)
            }
        }
        for (row in TuneStyle.entries.chunked(3)) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (s in row) Choice(s.title, pick?.style == s, color, Modifier.weight(1f), "Style ${s.title}") { controller.pickStyle(track.id, s) }
        }
        if (pick != null) Text(
            if (pick.style.hasVoices && tune.scale == TuneScale.All && !controller.findingKey) "Choose the key, so the other voices sing the right notes" else pick.style.line,
            style = DimStyle, modifier = Modifier.padding(top = 8.dp),
        )
        fun move(t: Tune) {
            live = t
            controller.previewTune(track.id, t, pick)
        }
        fun done() {
            // Only what these two knobs own, onto the settings as they are by
            // now: the key may have moved meanwhile.
            val now = controller.song.track(track.id)?.tune
            if (now != null) live?.let { l -> controller.setTune(track.id, now.copy(speedMs = l.speedMs, amount = l.amount)) }
            live = null
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            KnobCell(Tune.posOf(shown.speedMs), "Speed", "%.0f ms".format(shown.speedMs), color, size = 80.dp, turning = turning, dial = Modifier.testTag("tune-Speed"),
                typed = org.paw.app.model.Typed("ms", Tune.FASTEST, Tune.SLOWEST) { Tune.posOf(it) },
                onChange = { move(shown.copy(speedMs = Tune.speedAt(it))) }, onCommit = { done() },
                onReset = { controller.setTune(track.id, tune.copy(speedMs = Tune().speedMs)) })
            KnobCell(shown.amount, "Amount", "%.0f%%".format(shown.amount * 100), color, size = 80.dp, turning = turning, dial = Modifier.testTag("tune-Amount"),
                typed = TypedPercent,
                onChange = { move(shown.copy(amount = it)) }, onCommit = { done() },
                onReset = { controller.setTune(track.id, tune.copy(amount = 1f)) })
        }
        if (pick != null) Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            fun turn(p: StylePick) {
                liveStyle = p
                controller.previewTune(track.id, shown, p)
            }
            fun keep(p: StylePick?) {
                val now = controller.song.track(track.id)
                val t = now?.tune
                // Another style may have been picked meanwhile.
                if (p != null && t != null && now.tuneStyle?.style == p.style) controller.setTune(track.id, t, p)
                liveStyle = null
            }
            if (pick.style.hasVoices) KnobCell(pick.voices, "Voices", "%+.0f dB".format((pick.voices - 0.5f) * TuneStyle.VOICES_RANGE_DB), color, size = 80.dp, turning = turning, dial = Modifier.testTag("tune-Voices"),
                typed = org.paw.app.model.Typed("dB", -TuneStyle.VOICES_RANGE_DB / 2, TuneStyle.VOICES_RANGE_DB / 2) { it / TuneStyle.VOICES_RANGE_DB + 0.5f },
                onChange = { turn(pick.copy(voices = it)) }, onCommit = { keep(liveStyle) }, onReset = { keep(pick.copy(voices = 0.5f)) })
            if (pick.style.hasColour) KnobCell(pick.colour, "Colour", "%.0f%%".format(pick.colour * 100), color, size = 80.dp, turning = turning, dial = Modifier.testTag("tune-Colour"),
                typed = TypedPercent,
                onChange = { turn(pick.copy(colour = it)) }, onCommit = { keep(liveStyle) }, onReset = { keep(pick.copy(colour = 1f)) })
        }
        SwitchRow("Hear it while you sing", "Wear headphones. The take itself stays untuned", track.monitor) { controller.setMonitor(track.id, it) }
    }
}

/** How a speed feels, and one that does. */
private enum class TuneFeel(val ms: Float) {
    Loose(120f), Natural(40f), Tight(18f), Hard(4f);

    companion object {
        fun of(ms: Float) = when {
            ms <= 10f -> Hard
            ms < 30f -> Tight
            ms < 90f -> Natural
            else -> Loose
        }
    }
}

/** What is sung and where it goes. Reads at the meters' rate, in a composable
 *  of its own so that nothing else redraws with it. */
@Composable
private fun NoteReadout(controller: SongController, trackId: Int, color: Color) {
    controller.status  // the poll that moves the meters moves this
    val (heard, target) = controller.tuneReadout(trackId)
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).background(Colors.well)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (heard <= 0f) Text("Sing or press play to see the note", style = DimStyle)
        else {
            Text(noteName(heard, cents = true), style = NumberStyle.copy(fontSize = 16.sp, color = Colors.dim), modifier = Modifier.weight(1f))
            Text(noteName(target), style = TitleStyle.copy(fontSize = 22.sp, color = color))
        }
    }
}

@Composable
private fun KeyRow(controller: SongController, trackId: Int, tune: Tune, color: Color) {
    var choosing by remember(trackId) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton("Key: ${tune.keyName}", modifier = Modifier.weight(1f), height = 44.dp, padding = 6.dp,
            accent = if (choosing) color else Colors.text, onClick = { choosing = !choosing })
        AppButton(if (controller.findingKey) "Listening…" else "Find key", height = 44.dp, padding = 12.dp,
            enabled = !controller.findingKey, onClick = { controller.findKey(trackId) })
    }
    if (!choosing) return
    fun pick(t: Tune) = controller.setTune(trackId, t)
    for (row in NOTE_NAMES.indices.chunked(6)) Row(
        Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (k in row) Choice(NOTE_NAMES[k], tune.scale != TuneScale.All && tune.key == k, color, Modifier.weight(1f)) {
            // A key without a scale means nothing yet: start from minor.
            pick(tune.copy(key = k, scale = if (tune.scale == TuneScale.All) TuneScale.Minor else tune.scale))
        }
    }
    for (row in TuneScale.entries.drop(1).chunked(2)) Row(
        Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { for (s in row) Choice(s.title, tune.scale == s, color, Modifier.weight(1f)) { pick(tune.copy(scale = s)) } }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Choice(TuneScale.All.title, tune.scale == TuneScale.All, color, Modifier.weight(1f)) { pick(tune.copy(scale = TuneScale.All)) }
    }
    if (kotlin.math.abs(tune.a4 - 440f) >= 0.5f) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("The beat is tuned to %.0f Hz".format(tune.a4), style = DimStyle, modifier = Modifier.weight(1f))
        AppButton("Use 440", onClick = { pick(tune.copy(a4 = 440f)) }, accent = Colors.dim)
    }
}

@Composable
private fun Choice(label: String, on: Boolean, color: Color, modifier: Modifier, name: String = "Key $label", onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(44.dp).clip(shape).background(if (on) color else Colors.up)
            .clickable(onClick = onClick).semantics { selected = on; contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ButtonStyle.copy(color = if (on) Colors.ink else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
