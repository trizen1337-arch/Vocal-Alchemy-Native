package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/**
 * A graphic EQ as it looks on the front of one: a fader for every band, the
 * lows on the left. Up and down moves the one under the finger from where it
 * stands; a finger that sets off sideways draws the whole curve. A double tap
 * puts one back to the middle.
 *
 * @param db the bands' heights, [most] either way
 */
@Composable
internal fun BandFaders(
    names: List<String>, db: List<Float>, most: Float, color: Color, modifier: Modifier = Modifier, lit: Boolean = true, height: Dp = 172.dp,
    onTouch: (Int) -> Unit, onChange: (Int, Float) -> Unit, onDone: () -> Unit, onReset: (Int) -> Unit,
) {
    val n = names.size
    val now = rememberUpdatedState(db)
    val touch = rememberUpdatedState(onTouch); val change = rememberUpdatedState(onChange)
    val done = rememberUpdatedState(onDone); val reset = rememberUpdatedState(onReset)
    val measurer = rememberTextMeasurer(cacheSize = 32)
    Canvas(
        modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = "Equalizer faders. Drag one up or down, or draw a curve across them" }
            .pointerInput(n) { detectTapGestures(onDoubleTap = { reset.value((it.x / size.width * n).toInt().coerceIn(0, n - 1)) }) }
            .pointerInput(n) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val span = (size.height - NAMES.toPx() - CAP.toPx()).coerceAtLeast(1f)
                    fun band(x: Float) = (x / size.width * n).toInt().coerceIn(0, n - 1)
                    fun put(i: Int, v: Float) = change.value(i, v.coerceIn(-most, most).let { if (abs(it) < most * 0.03f) 0f else it })
                    val first = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                    val way = first.position - down.position
                    val drawing = abs(way.x) > abs(way.y)
                    val mine = band(down.position.x)
                    var v = now.value[mine]
                    touch.value(mine)
                    drag(first.id) { c ->
                        if (drawing) {
                            val i = band(c.position.x)
                            touch.value(i)
                            put(i, (0.5f - (c.position.y - CAP.toPx() / 2) / span) * 2 * most)
                        } else {
                            v = (v - (c.position.y - c.previousPosition.y) / span * 2 * most).coerceIn(-most, most)
                            put(mine, v)
                        }
                        c.consume()
                    }
                    done.value()
                }
            },
    ) {
        val cap = CAP.toPx(); val span = size.height - NAMES.toPx() - cap
        val col = size.width / n; val slot = minOf(6.dp.toPx(), col * 0.26f)
        fun y(v: Float) = cap / 2 + (0.5f - v / (2 * most)) * span
        for (line in listOf(-1f, -0.5f, 0f, 0.5f, 1f)) drawLine(
            Colors.up.copy(alpha = if (line == 0f) 1f else 0.55f), Offset(0f, y(line * most)), Offset(size.width, y(line * most)), 1.dp.toPx(),
        )
        val shown = if (lit) color else Colors.dim.copy(alpha = 0.6f)
        // The curve they make together, behind them.
        val path = Path().apply {
            db.forEachIndexed { i, v ->
                val x = (i + 0.5f) * col
                if (i == 0) moveTo(x, y(v)) else { val px = x - col; cubicTo(px + col / 2, y(db[i - 1]), x - col / 2, y(v), x, y(v)) }
            }
        }
        for (i in 0 until n) {
            val x = (i + 0.5f) * col
            drawLine(Colors.well, Offset(x, cap / 2 - 4.dp.toPx()), Offset(x, cap / 2 + span + 4.dp.toPx()), slot, StrokeCap.Round)
            if (abs(db[i]) > 0.05f) drawLine(shown, Offset(x, y(0f)), Offset(x, y(db[i])), slot, StrokeCap.Round)
        }
        drawPath(path, shown.copy(alpha = 0.35f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        val w = minOf(28.dp.toPx(), col * 0.8f)
        for (i in 0 until n) {
            val at = Offset((i + 0.5f) * col - w / 2, y(db[i]) - cap / 2)
            val r = CornerRadius(minOf(5.dp.toPx(), w / 3))
            drawRoundRect(Color.Black.copy(alpha = 0.35f), at + Offset(0f, 1.5.dp.toPx()), Size(w, cap), r)
            drawRoundRect(Brush.verticalGradient(listOf(CapTop, CapLow), at.y, at.y + cap), at, Size(w, cap), r)
            drawLine(if (lit) Colors.text else Colors.dim, at + Offset(w * 0.18f, cap / 2), at + Offset(w * 0.82f, cap / 2), 2.dp.toPx(), StrokeCap.Round)
            // Fifteen names don't fit side by side: every other one.
            if (n > 10 && i % 2 == 1) continue
            val t = measurer.measure(names[i], NumberDimStyle.copy(fontSize = (if (n > 10) 10 else 11).sp), maxLines = 1, softWrap = false)
            drawText(t, topLeft = Offset((i + 0.5f) * col - t.size.width / 2f, size.height - t.size.height))
        }
    }
}

private val CAP = 18.dp
private val NAMES = 22.dp
