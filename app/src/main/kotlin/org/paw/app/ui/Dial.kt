package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.model.Typed
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

// Knobs. A small one turns by sliding the finger: up or to the right is more,
// wherever on it the finger went down, and nothing jumps. A big one is also
// turned like a real one, by its rim. Both go back to where they started with
// a double tap, and tick under the finger in the middle and at the ends.
// A tap on the number opens it for typing.

private const val SWEEP = 270f
private const val FROM = 135f  // degrees from three o'clock, clockwise: half past seven
/** A finger's way from one end to the other. */
private val TRAVEL = 200.dp
/** How near the middle holds on to it. */
private const val CATCH = 0.018f

/**
 * @param value where it stands, 0 to 1
 * @param middle the place its ring starts from, for what goes both ways
 * @param steps how many places it has besides the first; 0 turns freely
 * @param onNumber for a knob with its number on its face: a tap on that
 */
@Composable
fun Dial(
    value: Float,
    label: String,
    readout: String,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    color: Color = Colors.accent,
    middle: Float = 0f,
    steps: Int = 0,
    lit: Boolean = true,
    onNumber: (() -> Unit)? = null,
    onStart: () -> Unit = {},
) {
    val at = rememberUpdatedState(value)
    val change = rememberUpdatedState(onChange)
    val commit = rememberUpdatedState(onCommit)
    val reset = rememberUpdatedState(onReset)
    val start = rememberUpdatedState(onStart)
    val number = rememberUpdatedState(onNumber)
    val centre = rememberUpdatedState(middle)
    val places = rememberUpdatedState(steps)
    val haptics = LocalHapticFeedback.current
    val big = size >= BIG
    Box(
        modifier.size(size)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = readout
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f, steps)
                setProgress { to -> start.value(); change.value(to.coerceIn(0f, 1f)); commit.value(); true }
                if (onNumber != null) onClick(TYPE_IT) { number.value?.invoke(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { reset.value() },
                    onTap = { p ->
                        val hub = Offset(this.size.width / 2f, this.size.height / 2f)
                        if ((p - hub).getDistance() < this.size.width * 0.3f) number.value?.invoke()
                    },
                )
            }
            .pointerInput(big) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val hub = Offset(this.size.width / 2f, this.size.height / 2f)
                    val rim = big && (down.position - hub).getDistance() > this.size.width * 0.24f
                    var pos = at.value
                    var said = pos
                    fun turn(by: Float) {
                        pos = (pos + by).coerceIn(0f, 1f)
                        val mid = centre.value
                        val next = when {
                            places.value > 0 -> round(pos * places.value) / places.value
                            mid > 0f && abs(pos - mid) < CATCH -> mid
                            else -> pos
                        }
                        if (next == said) return
                        if (places.value > 0 || next == 0f || next == 1f || mid > 0f && next == mid)
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        said = next
                        change.value(next)
                    }
                    fun move(c: PointerInputChange) {
                        if (rim) {
                            fun angle(p: Offset) = atan2(p.y - hub.y, p.x - hub.x) * 180f / PI.toFloat()
                            val by = (angle(c.position) - angle(c.previousPosition)).let { if (it > 180f) it - 360f else if (it < -180f) it + 360f else it }
                            turn(by / SWEEP)
                        } else c.positionChange().let { turn((it.x - it.y) / TRAVEL.toPx()) }
                    }
                    // Taken at the first real move, so that the panel under it
                    // doesn't scroll away with the finger.
                    val first = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                    start.value()
                    drag(first.id) { move(it); it.consume() }
                    commit.value()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) { drawDial(value.coerceIn(0f, 1f), color, middle, steps, lit, big) }
    }
}

private val BIG = 96.dp
private const val TYPE_IT = "Type a value"

/** The number of a knob, which opens for typing with a tap. */
fun Modifier.typeable(onTap: (() -> Unit)?): Modifier = if (onTap == null) this else clickable(onClickLabel = TYPE_IT, onClick = onTap)

private fun DrawScope.drawDial(v: Float, color: Color, middle: Float, steps: Int, lit: Boolean, big: Boolean) {
    val s = size.minDimension
    val ring = s * if (big) 0.07f else 0.074f
    val r = s / 2 - ring / 2
    val box = Offset(center.x - r, center.y - r); val dim = Size(2 * r, 2 * r)
    val stroke = Stroke(ring, cap = StrokeCap.Round)
    drawArc(Colors.well, FROM, SWEEP, false, box, dim, style = stroke)
    if (steps in 1..12) for (i in 0..steps) drawCircle(Colors.dim.copy(alpha = 0.6f), ring * 0.2f, place(r, i / steps.toFloat()))
    val a = minOf(v, middle); val b = maxOf(v, middle)
    if (b - a > 0.004f) drawArc(if (lit) color else Colors.dim.copy(alpha = 0.5f), FROM + a * SWEEP, (b - a) * SWEEP, false, box, dim, style = stroke)
    val face = r - ring * 1.55f
    drawCircle(Color.Black.copy(alpha = 0.38f), face, center + Offset(0f, s * 0.028f))
    drawCircle(Brush.verticalGradient(listOf(CapTop, CapLow), center.y - face, center.y + face), face)
    // Light from above catches the upper edge.
    val edge = 1.2.dp.toPx()
    drawCircle(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), center.y - face, center.y + face * 0.2f),
        face - edge / 2, style = Stroke(edge),
    )
    drawLine(
        if (lit) Colors.text else Colors.dim, place(face * if (big) 0.88f else 0.84f, v), place(face * if (big) 0.7f else 0.42f, v),
        strokeWidth = if (big) 4.5.dp.toPx() else maxOf(2.6.dp.toPx(), s * 0.05f), cap = StrokeCap.Round,
    )
}

private fun DrawScope.place(r: Float, v: Float): Offset {
    val a = (FROM + v * SWEEP) * PI.toFloat() / 180f
    return Offset(center.x + r * cos(a), center.y + r * sin(a))
}

/**
 * The knob an effect with one knob is about: as big as the finger would like
 * it, with its number on its face and the rings of the logo around it.
 */
@Composable
fun BigDial(
    value: Float, label: String, number: String, color: Color, modifier: Modifier = Modifier, size: Dp = 152.dp, rings: Boolean = false, lit: Boolean = true, steps: Int = 0,
    typed: Typed? = null, onChange: (Float) -> Unit, onCommit: () -> Unit, onReset: () -> Unit,
) {
    var typing by remember { mutableStateOf(false) }
    if (typing && typed != null) TypeValue(label, number, typed, value, {}, onChange, onCommit) { typing = false }
    val room = if (rings) 18.dp else 0.dp
    Box(Modifier.size(size + room * 2), contentAlignment = Alignment.Center) {
        if (rings) Canvas(Modifier.size(size + room * 2)) {
            // The broken circles of the DV mark: two strong strokes, two thin.
            val thin = this.size.minDimension / 2 - 3.dp.toPx(); val near = thin - 5.dp.toPx()
            fun arc(r: Float, from: Float, sweep: Float, w: Dp) = drawArc(
                RingInk, from, sweep, false, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), style = Stroke(w.toPx(), cap = StrokeCap.Round),
            )
            arc(near, 238f, 64f, 3.dp); arc(thin, 186f, 42f, 1.5.dp); arc(thin, 312f, 42f, 1.5.dp)
            arc(thin, 142f, 32f, 1.5.dp); arc(thin, 6f, 32f, 1.5.dp)
        }
        Dial(value, label, number, onChange, onCommit, onReset, modifier, size, color, steps = steps, lit = lit, onNumber = if (typed == null) null else ({ typing = true }))
        Text(number, style = NumberStyle.copy(fontSize = (size.value * 0.2f).sp, fontWeight = FontWeight.Bold, color = if (lit) Colors.text else Colors.dim))
    }
}

private val RingInk = Color(0xFF2F4064)

/** What is being turned right now, for the line under a card's title: the
 *  finger covers the knob and its own number. */
@Stable
class Turning {
    var now: Pair<String, String>? by mutableStateOf(null)
}

/** A knob with its name and its value under it. A tap on those types a value,
 *  where [typed] says how. */
@Composable
fun KnobCell(
    value: Float, label: String, readout: String, color: Color,
    onChange: (Float) -> Unit, onCommit: () -> Unit, onReset: () -> Unit,
    modifier: Modifier = Modifier, dial: Modifier = Modifier, size: Dp = 54.dp,
    middle: Float = 0f, steps: Int = 0, lit: Boolean = true, turning: Turning? = null, typed: Typed? = null, onStart: () -> Unit = {},
) {
    var typing by remember { mutableStateOf(false) }
    if (typing && typed != null) TypeValue(label, readout, typed, value, onStart, onChange, onCommit) { typing = false }
    if (turning != null) SideEffect { if (turning.now?.first == label) turning.now = label to readout }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Dial(
            value, label, readout, onChange,
            onCommit = { turning?.now = null; onCommit() }, onReset = onReset, modifier = dial, size = size, color = color,
            middle = middle, steps = steps, lit = lit, onStart = { turning?.now = label to readout; onStart() },
        )
        Column(
            Modifier.widthIn(min = size).typeable(if (typed == null) null else ({ typing = true })).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label, style = ButtonStyle.copy(fontSize = 12.5.sp, color = if (lit) Colors.text else Colors.dim, textAlign = TextAlign.Center), maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
            Text(readout, style = NumberDimStyle.copy(textAlign = TextAlign.Center), maxLines = 1, softWrap = false)
        }
    }
}

/** Knobs side by side, four to a row at most, rows as even as they come and
 *  in the middle. */
@Composable
fun KnobRows(count: Int, modifier: Modifier = Modifier, rows: List<Int> = knobRows(count), knob: @Composable (Int, Modifier) -> Unit) {
    val widest = rows.maxOrNull() ?: return
    // Two or three don't have to reach for the edges.
    Column(modifier.widthIn(max = 104.dp * widest).fillMaxWidth()) {
        var next = 0
        for (n in rows) {
            val from = next
            next += n
            Row(Modifier.fillMaxWidth()) {
                val gap = (widest - n) / 2f
                if (gap > 0f) Spacer(Modifier.weight(gap))
                for (i in from until from + n) knob(i, Modifier.weight(1f))
                if (gap > 0f) Spacer(Modifier.weight(gap))
            }
        }
    }
}

/** The fewer there are, the bigger they can be. */
internal fun knobSize(rows: List<Int>): Dp = when (rows.maxOrNull() ?: 0) { 1 -> 88.dp; 2 -> 74.dp; 3 -> 62.dp; else -> 54.dp }

internal fun knobRows(count: Int): List<Int> = when {
    count <= 0 -> emptyList()
    count <= 4 -> listOf(count)
    else -> { val rows = (count + 3) / 4; val short = count / rows; List(rows) { if (it < count - short * rows) short + 1 else short } }
}
