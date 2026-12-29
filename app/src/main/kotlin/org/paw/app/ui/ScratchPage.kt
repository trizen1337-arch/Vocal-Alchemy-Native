package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import org.paw.app.Engine
import org.paw.app.SongController
import org.paw.app.model.SAMPLE_RATE
import org.paw.app.model.Track
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/** One turn of a record at 33⅓ a minute, in frames. */
internal const val TURN_FRAMES = SAMPLE_RATE * 1.8f

/** Nearer to the middle than this share of the record a finger says nothing about how it turns. */
private const val HUB = 0.12f

/**
 * A pad's sound as a record: a finger or the mouse turns it, both ways and at any speed. It plays through the
 * beat track's effects like the pad, also along to the song. Nothing in the song changes here.
 */
@Composable
internal fun ScratchPage(c: SongController, ui: SongUi, track: Track, onClose: () -> Unit) {
    val pad = track.samples.find { it.id == ui.beatsPad } ?: track.samples.firstOrNull()
    val color = trackColor(track)
    var place by remember { mutableIntStateOf(0) }
    var turning by remember { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    DisposableEffect(c) { onDispose { c.deckOff() } }
    // A take that begins takes the speaker's place.
    LaunchedEffect(pad == null, c.status.recording) { if (pad == null || c.status.recording) onClose() }
    LaunchedEffect(Unit) {
        while (true) {
            place = Engine.deckPlace().coerceAtLeast(0)
            turning = Engine.deckTurning()
            delay(16)
        }
    }
    if (pad == null) return

    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colors.bg).verticalScroll(rememberScrollState()).padding(14.dp).testTag("scratch-page"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pad.name, style = TitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(CloseGlyph, onClick = onClose, modifier = Modifier.semantics { contentDescription = "Close the record" })
            }
            val row = rememberScrollState()
            Row(Modifier.fillMaxWidth().scrollCues(row, vertical = false).horizontalScroll(row), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in track.samples) NameChip(p.name, p.id == pad.id, Modifier.testTag("record-${p.id}")) {
                    if (c.deckOn(track.id, p.id)) { ui.beatsPad = p.id; cut = false }
                }
            }
            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(Dimens.corner))) {
                TakeWave(c, pad.take, pad.srcStart, pad.length, Modifier.fillMaxSize())
                Canvas(Modifier.fillMaxSize()) {
                    val share = (place / pad.sounds.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    val x = size.width * if (pad.reverse) pad.to - share * (pad.to - pad.from) else pad.from + share * (pad.to - pad.from)
                    drawLine(Colors.text, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
            }
            Platter(c, color, { place / TURN_FRAMES }, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(if (turning) "Stop" else "Spin", { c.deckMotor(!turning) }, Modifier.weight(1f).testTag("record-spin"), accent = Colors.on, filled = turning, height = 56.dp)
                Held("Cut", cut, Modifier.weight(1f).height(56.dp).testTag("record-cut")) { cut = it; c.deckCut(it) }
            }
            Text("Drag the record to scratch. Hold Cut to silence it while it moves", style = DimStyle)
        }
    }
}

/** On for as long as a finger is on it. */
@Composable
private fun Held(name: String, on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    Box(
        modifier.clip(RoundedCornerShape(Dimens.corner)).background(if (on) Colors.warn else Colors.raised).semantics { contentDescription = name }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                change(true)
                try {
                    do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                } finally { change(false) }
            }
        },
        contentAlignment = Alignment.Center,
    ) { Text(name, style = NameStyle.copy(color = if (on) Colors.bg else Colors.text)) }
}

@Composable
private fun Platter(c: SongController, color: Color, turns: () -> Float, modifier: Modifier) {
    Canvas(
        modifier.testTag("scratch-platter").semantics { contentDescription = "Scratch platter" }.pointerInput(c) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val mid = Offset(size.width / 2f, size.height / 2f)
                val radius = size.width / 2f
                fun Offset.off() = this - mid
                if (hypot(down.position.off().x, down.position.off().y) > radius) return@awaitEachGesture
                down.consume()
                c.deckGrab()
                var was = down.position.off()
                var at = down.uptimeMillis
                // One finger holds it, whoever else touches the page.
                try {
                    while (true) {
                        val move = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        move.consume()
                        if (!move.pressed) break
                        val now = move.position.off()
                        if (now == was) continue
                        val frames = turned(was, now, radius * HUB) * TURN_FRAMES
                        if (frames != 0f) c.deckTurn(frames, (move.uptimeMillis - at).toFloat())
                        was = now
                        at = move.uptimeMillis
                    }
                } finally { c.deckLetGo() }
            }
        },
    ) { rotate(turns() * 360f) { record(color) } }
}

/** How far going from [a] to [b] turns what they lie on, in turns; to the right over the top is forwards. */
internal fun turned(a: Offset, b: Offset, hub: Float): Float {
    if (hypot(a.x, a.y) < hub || hypot(b.x, b.y) < hub) return 0f
    return (atan2(a.x * b.y - a.y * b.x, a.x * b.x + a.y * b.y) / (2 * PI)).toFloat()
}

private fun DrawScope.record(color: Color) {
    val r = size.minDimension / 2
    drawCircle(Color(0xFF0B0B0D), r)
    for (i in 0..7) drawCircle(Color(0xFF26262B), r * (0.46f + i * 0.066f), style = Stroke(1.dp.toPx()))
    drawCircle(color, r * 0.34f)
    drawCircle(Color(0xFF0B0B0D), r * 0.03f)
    // The mark a hand goes by.
    drawLine(Color.White, center + Offset(0f, -r * 0.94f), center + Offset(0f, -r * 0.12f), 4.dp.toPx(), StrokeCap.Round)
}
