package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.SAMPLE_RATE
import org.paw.app.model.Sample
import org.paw.app.model.Track

// One pad's sound: what it is, which part of it plays, and how. A knob is
// heard while it turns when the beat is running, and once when it is let go
// of when it isn't.

private const val PITCH = 24f         // semitones each way
private const val LONGEST_IN = 500f    // ms
private const val LONGEST_OUT = 3000f
/** The least of a sound that is left when both ends are pulled in. */
private const val LEAST = 0.01f

/** @param strip the pads by name on top, for where they are not beside it. */
@Composable
internal fun PadSound(controller: SongController, ui: SongUi, track: Track, strip: Boolean, modifier: Modifier) {
    val pads = track.samples
    val pad = pads.find { it.id == ui.beatsPad } ?: pads.firstOrNull() ?: return
    val color = trackColor(track)
    // The knobs move this one; the song takes it when the finger lifts.
    var live by remember(pad) { mutableStateOf<Sample?>(null) }
    val now = live ?: pad
    fun hear() {
        if (controller.previewing == null && controller.status.transport == TRANSPORT_STOPPED) controller.triggerSample(track.id, pad.id)
    }
    fun turn(to: Sample) {
        live = to
        controller.previewPad(track.id, to)
    }
    fun done() {
        controller.changePad(track.id, live ?: return)
        live = null
        hear()
    }
    fun set(to: Sample) {
        live = to
        done()
    }
    var scratching by remember(track.id) { mutableStateOf(false) }
    if (scratching) ScratchPage(controller, ui, track) { scratching = false }
    Column(modifier) {
        if (strip) {
            val scroll = rememberScrollState()
            val chosen = keepInSight(scroll, pad.id)
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).scrollCues(scroll, vertical = false).horizontalScroll(scroll).padding(horizontal = 12.dp).testTag("pad-strip"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (p in pads) NameChip(p.name, p.id == pad.id, (if (p.id == pad.id) chosen else Modifier).testTag("chip-${p.id}")) {
                    ui.beatsPad = p.id
                    controller.triggerSample(track.id, p.id)
                }
            }
        }
        val body = rememberScrollState()
        LaunchedEffect(pad.id) { body.scrollTo(0) }
        PanelBody(Modifier.weight(1f), body) {
            Column(Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 10.dp)) {
                val turning = remember(pad.id) { Turning() }
                PadTitle(controller, ui, track, pad, now, turning, color)
                PadWave(controller, now, color, Modifier.fillMaxWidth().height(76.dp), onHit = { controller.triggerSample(track.id, pad.id) }, onChange = ::turn, onCommit = ::done)
                VSpace(8.dp)
                AppButton("Scratch", { if (controller.deckOn(track.id, pad.id)) scratching = true }, Modifier.fillMaxWidth().testTag("scratch"), accent = Colors.accent, height = 44.dp)
                VSpace(12.dp)
                KnobRows(6, Modifier.align(Alignment.CenterHorizontally), rows = listOf(3, 3)) { i, m ->
                    when (i) {
                        0 -> KnobCell(
                            (now.pitch.roundToInt() + PITCH) / (2 * PITCH), "Pitch", "%+d".format(now.pitch.roundToInt()).replace("+0", "0") + " st", color,
                            onChange = { v -> turn(now.copy(pitch = (v * 2 * PITCH).roundToInt() - PITCH + fineOf(now.pitch))) }, onCommit = ::done, onReset = { set(pad.copy(pitch = fineOf(pad.pitch))) },
                            modifier = m, dial = Modifier.testTag("pad-Pitch"), size = 58.dp, middle = 0.5f, steps = (2 * PITCH).toInt(), turning = turning,
                            typed = org.paw.app.model.Typed("st", -PITCH, PITCH) { (it + PITCH) / (2 * PITCH) },
                        )
                        1 -> KnobCell(
                            fineOf(now.pitch) + 0.5f, "Fine", "%+d ct".format((fineOf(now.pitch) * 100).roundToInt()).replace("+0", "0"), color,
                            onChange = { v -> turn(now.copy(pitch = now.pitch.roundToInt() + ((v - 0.5f) * 98).roundToInt() / 100f)) }, onCommit = ::done, onReset = { set(pad.copy(pitch = pad.pitch.roundToInt().toFloat())) },
                            modifier = m, dial = Modifier.testTag("pad-Fine"), size = 58.dp, middle = 0.5f, turning = turning,
                            typed = org.paw.app.model.Typed("ct", -49f, 49f) { it / 98f + 0.5f },
                        )
                        2 -> KnobCell(
                            gainToPos(now.gain), "Volume", formatDb(now.gain), color,
                            onChange = { turn(now.copy(gain = posToGain(it))) }, onCommit = ::done, onReset = { set(pad.copy(gain = 1f)) },
                            modifier = m, dial = Modifier.testTag("pad-Volume"), size = 58.dp, turning = turning,
                            typed = org.paw.app.model.Typed("dB", -60f, 12f) { (it + 60f) / 72f },
                        )
                        3 -> KnobCell(
                            timeToPos(now.fadeIn, LONGEST_IN), "Fade in", formatMs(now.fadeIn), color,
                            onChange = { turn(now.copy(fadeIn = posToTime(it, LONGEST_IN))) }, onCommit = ::done, onReset = { set(pad.copy(fadeIn = 0f)) },
                            modifier = m, dial = Modifier.testTag("pad-In"), size = 58.dp, turning = turning,
                            typed = org.paw.app.model.Typed("ms", 0f, LONGEST_IN) { timeToPos(it, LONGEST_IN) },
                        )
                        4 -> KnobCell(
                            timeToPos(now.fadeOut, LONGEST_OUT), "Fade out", formatMs(now.fadeOut), color,
                            onChange = { turn(now.copy(fadeOut = posToTime(it, LONGEST_OUT))) }, onCommit = ::done, onReset = { set(pad.copy(fadeOut = 0f)) },
                            modifier = m, dial = Modifier.testTag("pad-Out"), size = 58.dp, turning = turning,
                            typed = org.paw.app.model.Typed("ms", 0f, LONGEST_OUT) { timeToPos(it, LONGEST_OUT) },
                        )
                        else -> KnobCell(
                            (now.pan + 1f) / 2f, "Pan", formatPan(now.pan), color,
                            onChange = { turn(now.copy(pan = it * 2f - 1f)) }, onCommit = ::done, onReset = { set(pad.copy(pan = 0f)) },
                            modifier = m, dial = Modifier.testTag("pad-Pan"), size = 58.dp, middle = 0.5f, turning = turning,
                            typed = TypedPan,
                        )
                    }
                }
                val scroll = rememberScrollState()
                Row(
                    Modifier.fillMaxWidth().scrollCues(scroll, vertical = false, color = Colors.raised).horizontalScroll(scroll),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    @Composable
                    fun switch(name: String, on: Boolean, says: String, to: (Boolean) -> Sample) = Toggle(name, on, color, onClick = {
                        set(to(!on))
                        if (!on) controller.message = says
                    })
                    switch("Reverse", pad.reverse, "It plays backwards") { pad.copy(reverse = it) }
                    switch("Hold", pad.hold, "It plays for as long as you hold the pad") { pad.copy(hold = it) }
                    switch("One at a time", pad.cutsItself, "A new hit ends the one before") { pad.copy(cutsItself = it) }
                    GroupChip(pad.group) { g ->
                        set(pad.copy(group = g))
                        if (g != 0) controller.message = "Pads of group $g cut each other off, like an open and a closed hat"
                    }
                }
            }
        }
    }
}

private fun fineOf(pitch: Float): Float = ((pitch - pitch.roundToInt()) * 100).roundToInt() / 100f
internal fun timeToPos(ms: Float, longest: Float) = sqrt((ms / longest).coerceIn(0f, 1f))
internal fun posToTime(pos: Float, longest: Float) = (pos * pos * longest).roundToInt().toFloat()
internal fun formatMs(ms: Float) = if (ms >= 1000f) "%.2f s".format(ms / 1000f) else "%.0f ms".format(ms)

/** Its name, which a tap changes, and what can be done with the pad itself. */
@Composable
private fun PadTitle(controller: SongController, ui: SongUi, track: Track, pad: Sample, now: Sample, turning: Turning, color: Color) {
    var renaming by remember(pad.id) { mutableStateOf<String?>(null) }
    var asking by remember(pad.id) { mutableStateOf(false) }
    val name = renaming
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            asking -> ConfirmRow("Remove ${pad.name}?", "Remove", onConfirm = { asking = false; controller.removeSample(track.id, pad.id) }, onCancel = { asking = false })
            name != null -> {
                NameField(name, { renaming = it }, Modifier.weight(1f), maxLength = 24)
                HSpace(8.dp)
                AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), onClick = {
                    controller.renameSample(track.id, pad.id, name)
                    renaming = null
                })
                IconButton(CloseGlyph, onClick = { renaming = null })
            }
            else -> {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { renaming = pad.name }.semantics { contentDescription = "Rename ${pad.name}" }) {
                    Text(pad.name, style = TitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box {
                        val shown = turning.now
                        Text("%.2f s".format(now.sounds.toFloat() / SAMPLE_RATE), style = NumberDimStyle, maxLines = 1, modifier = Modifier.alpha(if (shown == null) 1f else 0f))
                        if (shown != null) Text("${shown.first}  ${shown.second}", style = NumberStyle.copy(color = color, fontWeight = FontWeight.Bold), maxLines = 1)
                    }
                }
                AppButton("Change", accent = Colors.accent, onClick = { ui.open(SongPanel.PadSounds(track.id, pad.id)) })
                IconButton(TrashGlyph, tint = Colors.dim, glyphSize = 19.dp, onClick = { asking = true }, modifier = Modifier.semantics { contentDescription = "Remove ${pad.name}" })
            }
        }
    }
}

/** The sound with a handle at each end: what is outside them stays silent. A
 *  tap plays it. */
@Composable
private fun PadWave(controller: SongController, pad: Sample, color: Color, modifier: Modifier, onHit: () -> Unit, onChange: (Sample) -> Unit, onCommit: () -> Unit) {
    val at by rememberUpdatedState(pad)
    val hit by rememberUpdatedState(onHit)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    Box(
        modifier.clip(RoundedCornerShape(Dimens.corner)).testTag("pad-wave").semantics { contentDescription = "Start and end" }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = size.width.toFloat()
                // The nearer end comes along, from wherever the finger is.
                val start = abs(down.position.x - at.from * w) < abs(down.position.x - at.to * w)
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                if (first == null) {
                    if (currentEvent.changes.none { it.pressed }) hit()
                    return@awaitEachGesture
                }
                var x = if (start) at.from else at.to
                horizontalDrag(first.id) { c ->
                    x += (c.position.x - c.previousPosition.x) / w
                    c.consume()
                    change(if (start) at.copy(from = x.coerceIn(0f, at.to - LEAST)) else at.copy(to = x.coerceIn(at.from + LEAST, 1f)))
                }
                commit()
            }
        },
    ) {
        TakeWave(controller, pad.take, pad.srcStart, pad.length, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val a = pad.from * size.width
            val b = pad.to * size.width
            drawRect(Colors.panel.copy(alpha = 0.78f), Offset.Zero, Size(a, size.height))
            drawRect(Colors.panel.copy(alpha = 0.78f), Offset(b, 0f), Size(size.width - b, size.height))
            val bar = 4.dp.toPx()
            for (x in listOf(a.coerceAtMost(size.width - 2 * bar), (b - bar).coerceAtLeast(0f))) {
                drawRoundRect(color, Offset(x, 0f), Size(bar, size.height), CornerRadius(bar / 2))
                drawRoundRect(color, Offset(x - bar * 0.75f, size.height / 2 - 11.dp.toPx()), Size(bar * 2.5f, 22.dp.toPx()), CornerRadius(bar))
            }
        }
    }
}

/** The pads this one takes turns with. */
@Composable
private fun GroupChip(group: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BeatsChip(if (group == 0) "No group" else "Group $group", open = open, onClick = { open = true }, modifier = Modifier.background(Color.Transparent))
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Colors.up) {
            for (g in 0..4) DropdownMenuItem(
                text = { Text(if (g == 0) "No group" else "Group $g", style = BodyStyle.copy(color = if (g == group) Colors.accent else Colors.text)) },
                onClick = { open = false; if (g != group) onPick(g) },
            )
        }
    }
}
