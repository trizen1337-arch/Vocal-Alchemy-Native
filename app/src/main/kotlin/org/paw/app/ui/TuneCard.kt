package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.NOTE_NAMES
import org.paw.app.model.Track
import org.paw.app.model.Tune
import org.paw.app.model.TuneScale
import org.paw.app.model.noteName
import org.paw.app.model.tune

/**
 * Pitch correction: a switch, a key, and how hard it pulls. Off, it is one
 * row. The take is always recorded as it was sung; all of this can be changed
 * or taken off afterwards.
 */
@Composable
internal fun TuneCard(controller: SongController, track: Track) {
    val tune = track.tune
    val on = tune?.on == true
    val color = trackColor(track.id)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Colors.panel).border(1.dp, Colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("tune-card"),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pitch correction", style = TitleStyle.copy(fontSize = 18.sp, color = if (on) color else Colors.text), maxLines = 1)
                if (!on) Text("Pulls your voice onto the key, live", style = DimStyle)
            }
            Toggle(if (on) "On" else "Off", on, Colors.green, onClick = { controller.switchTune(track.id, !on) },
                modifier = Modifier.width(56.dp).testTag("tune-switch"))
        }
        if (tune == null || !on) return@Column
        NoteReadout(controller, track.id, color)
        KeyRow(controller, track.id, tune, color)
        var live by remember(track.id) { mutableStateOf<Tune?>(null) }
        val shown = live ?: tune
        fun move(t: Tune) {
            live = t
            controller.previewTune(track.id, t)
        }
        fun done() {
            // Only what these two sliders own, onto the settings as they are by
            // now: the key may have moved meanwhile.
            val now = controller.song.track(track.id)?.tune
            if (now != null) live?.let { l -> controller.setTune(track.id, now.copy(speedMs = l.speedMs, amount = l.amount)) }
            live = null
        }
        Knob("Speed", Tune.posOf(shown.speedMs), color, readout = speedWord(shown.speedMs), tag = "tune-Speed",
            onChange = { move(shown.copy(speedMs = Tune.speedAt(it))) }, onCommit = { done() },
            onReset = { controller.setTune(track.id, tune.copy(speedMs = Tune().speedMs)) })
        Knob("Amount", shown.amount, color, tag = "tune-Amount",
            onChange = { move(shown.copy(amount = it)) }, onCommit = { done() },
            onReset = { controller.setTune(track.id, tune.copy(amount = 1f)) })
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hear it while you sing", style = BodyStyle)
                Text("Wear headphones. The take itself stays untuned", style = DimStyle)
            }
            HSpace(8.dp)
            Toggle(if (track.monitor) "On" else "Off", track.monitor, Colors.green,
                onClick = { controller.setMonitor(track.id, !track.monitor) }, modifier = Modifier.width(56.dp))
        }
    }
}

private fun speedWord(ms: Float) = when {
    ms <= 10f -> "Hard"
    ms < 30f -> "Tight"
    ms < 90f -> "Natural"
    else -> "Loose"
} + " · %.0f ms".format(ms)

/** What is sung and where it goes. Reads at the meters' rate, in a composable
 *  of its own so that nothing else redraws with it. */
@Composable
private fun NoteReadout(controller: SongController, trackId: Int, color: Color) {
    controller.status  // the poll that moves the meters moves this
    val (heard, target) = controller.tuneReadout(trackId)
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp).clip(RoundedCornerShape(12.dp)).background(Colors.raised)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (heard <= 0f) Text("Sing or press play to see the note", style = DimStyle)
        else {
            Text(noteName(heard, cents = true), style = MonoStyle.copy(fontSize = 16.sp, color = Colors.dim), modifier = Modifier.weight(1f))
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
private fun Choice(label: String, on: Boolean, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(44.dp).clip(shape).background(if (on) color.copy(alpha = 0.26f) else Colors.raised)
            .clickable(onClick = onClick).semantics { selected = on; contentDescription = "Key $label" },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ButtonStyle.copy(color = if (on) color else Colors.text, letterSpacing = 0.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
