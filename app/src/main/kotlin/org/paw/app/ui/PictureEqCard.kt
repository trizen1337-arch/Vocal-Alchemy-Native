package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.coroutines.delay
import org.paw.app.SongController
import org.paw.app.model.Effect
import org.paw.app.model.EqCurve
import org.paw.app.model.EqPoint
import org.paw.app.model.PICTURE_EQ_LEVEL
import org.paw.app.model.PluginInfo
import org.paw.app.model.Spectrum

// The Picture EQ: seven points on a curve, dragged where they should be, with
// the sound that comes out moving behind them. The controls of the point that
// was touched last are under the picture.

private const val LOW_HZ = 20f
private const val HIGH_HZ = 20_000f
private const val SPAN_DB = 18f
private const val LOOK = 2048
/** The picture's floor and top for the sound itself, dBFS. */
private const val QUIET = -84f
private const val LOUD = -12f

private fun xOf(hz: Float) = ln(hz / LOW_HZ) / ln(HIGH_HZ / LOW_HZ)
private fun hzAt(x: Float) = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(x)

@Composable
internal fun PictureEqBody(controller: SongController, trackId: Int, index: Int, plugin: PluginInfo, effect: Effect, turning: Turning, lit: Boolean) {
    val saved = remember(effect.values, plugin) { plugin.ports.mapIndexed { i, p -> effect.values.getOrElse(i) { p.def } } }
    // What a finger is doing right now; the song has it when the finger lifts.
    var live by remember(trackId, index) { mutableStateOf<List<Float>?>(null) }
    var picked by remember { mutableIntStateOf(EqPoint.Bell2.ordinal) }
    val values = live ?: saved
    val color = if (lit) controller.song.track(trackId)?.let { trackColor(it) } ?: trackColor(trackId) else Colors.dim
    val rate = controller.song.sampleRate.toFloat()
    val curve = remember(values, rate) { EqCurve(values, rate) }
    val sound = soundBehind(controller, trackId, index)
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val now = rememberUpdatedState(values)
    val was = rememberUpdatedState(saved)

    fun spot(p: EqPoint, v: List<Float>, w: Float, h: Float) =
        Offset(xOf(v[p.hz]) * w, h * (0.5f - (if (p.db >= 0) v[p.db] else 0f) / (2 * SPAN_DB)))

    Canvas(
        Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(14.dp)).background(Colors.well).testTag("picture-eq")
            .semantics { contentDescription = "EQ curve. Drag a point: sideways for the frequency, up and down for how much" }
            .pointerInput(trackId, index) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val p = EqPoint.entries.minBy { (spot(it, now.value, w, h) - down.position).getDistance() }
                    // Away from every point the finger scrolls the page.
                    if ((spot(p, now.value, w, h) - down.position).getDistance() > 32.dp.toPx()) return@awaitEachGesture
                    picked = p.ordinal
                    down.consume()
                    fun say(v: List<Float>) {
                        turning.now = p.title to formatPortValue(plugin.ports[p.hz], v[p.hz], "Hz") + if (p.db >= 0) "   %+.1f dB".format(v[p.db]) else ""
                    }
                    val from = now.value
                    val start = spot(p, from, w, h)
                    var moved = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!change.positionChanged()) continue
                        val far = change.position - down.position
                        if (!moved && far.getDistance() < viewConfiguration.touchSlop / 2) continue
                        moved = true
                        change.consume()
                        val next = from.toMutableList()
                        fun put(port: Int, v: Float) {
                            next[port] = v.coerceIn(plugin.ports[port].min, plugin.ports[port].max)
                            if (next[port] != now.value[port]) controller.previewEffectValue(trackId, index, port, next[port])
                        }
                        put(p.hz, hzAt((start.x + far.x) / w))
                        if (p.db >= 0) put(p.db, (from[p.db] - far.y / h * 2 * SPAN_DB).let { if (kotlin.math.abs(it) < 0.35f) 0f else it })
                        live = next
                        say(next)
                    }
                    val done = live
                    if (done != null && done != was.value) {
                        controller.beginGesture()
                        for (i in done.indices) if (done[i] != was.value[i]) controller.setEffectValue(trackId, index, i, done[i])
                    }
                    live = null
                    turning.now = null
                }
            },
    ) {
        val w = size.width; val h = size.height
        for (db in intArrayOf(-12, -6, 0, 6, 12)) {
            val y = h * (0.5f - db / (2 * SPAN_DB))
            drawLine(Colors.line.copy(alpha = if (db == 0) 1f else 0.5f), Offset(0f, y), Offset(w, y), 1.dp.toPx())
        }
        for ((hz, name) in listOf(100f to "100", 1000f to "1k", 10_000f to "10k")) {
            val x = xOf(hz) * w
            drawLine(Colors.line.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, h), 1.dp.toPx())
            drawText(measurer, name, Offset(x + 4.dp.toPx(), h - 16.dp.toPx()), NumberDimStyle.copy(fontSize = 10.sp))
        }
        if (sound.any { it > QUIET }) {
            val shape = Path().apply {
                moveTo(0f, h)
                sound.forEachIndexed { i, db -> lineTo(w * i / (sound.size - 1), h * (1f - ((db - QUIET) / (LOUD - QUIET)).coerceIn(0f, 1f))) }
                lineTo(w, h)
                close()
            }
            drawPath(shape, color.copy(alpha = 0.22f))
        }
        val line = Path()
        val steps = 160
        for (i in 0..steps) {
            val x = i / steps.toFloat()
            val y = h * (0.5f - curve.db(hzAt(x)).coerceIn(-SPAN_DB * 1.1f, SPAN_DB * 1.1f) / (2 * SPAN_DB))
            if (i == 0) line.moveTo(0f, y) else line.lineTo(x * w, y)
        }
        drawPath(line, color, style = Stroke(2.5.dp.toPx()))
        for (p in EqPoint.entries) {
            val c = spot(p, values, w, h).let { Offset(it.x.coerceIn(10.dp.toPx(), w - 10.dp.toPx()), it.y) }
            val on = p.ordinal == picked
            drawCircle(Colors.well, 10.dp.toPx(), c)
            drawCircle(if (on) color else color.copy(alpha = 0.35f), (if (on) 9 else 7).dp.toPx(), c)
            if (!on) drawCircle(color, 7.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
        }
    }
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp).scrollCues(scroll, vertical = false, color = Colors.raised).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (p in EqPoint.entries) Toggle(p.title, p.ordinal == picked, color, onClick = { picked = p.ordinal }, size = 36.dp)
    }
    val p = EqPoint.entries[picked]
    val ports = listOf(p.hz, p.db, p.q, PICTURE_EQ_LEVEL).filter { it >= 0 }
    KnobRows(ports.size, rows = listOf(ports.size)) { n, m ->
        val port = ports[n]
        // Four of them always, or a knob would change its size with the point.
        androidx.compose.runtime.key(port) { PortKnob(controller, trackId, index, port, plugin.ports[port], values[port], effect, color, lit, turning, m, 54.dp, eqLabel(port, p)) }
    }
}

private fun eqLabel(port: Int, p: EqPoint): String = when (port) {
    p.hz -> "Frequency"
    p.db -> "Height"
    p.q -> "Narrow"
    else -> "Level"
}

/** What comes out of it, from low to high, in dBFS: up at once, down slowly. */
@Composable
private fun soundBehind(controller: SongController, trackId: Int, index: Int): FloatArray {
    val columns = 96
    var shown by remember(trackId, index) { mutableStateOf(FloatArray(columns) { QUIET }) }
    LaunchedEffect(trackId, index) {
        val frames = FloatArray(LOOK)
        val bins = FloatArray(LOOK / 2)
        val spectrum = Spectrum(LOOK)
        while (true) {
            if (controller.scope(trackId, index, frames)) {
                spectrum.of(frames, bins)
                val step = controller.song.sampleRate / LOOK.toFloat()
                shown = FloatArray(columns) { i ->
                    val from = hzAt((i - 0.5f) / (columns - 1)) / step; val to = hzAt((i + 0.5f) / (columns - 1)) / step
                    var top = QUIET
                    // The lows have less than a step to themselves: between two.
                    val lo = from.toInt().coerceIn(0, bins.size - 2)
                    if (to - from < 1f) top = bins[lo] + (bins[lo + 1] - bins[lo]) * (from - lo).coerceIn(0f, 1f)
                    else for (b in lo..to.toInt().coerceAtMost(bins.size - 1)) top = maxOf(top, bins[b])
                    // A voice falls by some 4 dB an octave: tilted, it fills the picture.
                    maxOf(top + 4f * ln(hzAt(i / (columns - 1f)) / 1000f) / ln(2f), shown[i] - 2.5f, QUIET)
                }
            } else if (shown.any { it > QUIET }) shown = FloatArray(columns) { maxOf(shown[it] - 2.5f, QUIET) }
            delay(50)
        }
    }
    return shown
}
