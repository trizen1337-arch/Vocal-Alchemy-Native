package org.paw.app.social

import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// Deivox Pulse, the look of the feed: a ring drawn from the song's own sound
// around the play button, a thin line to move along the song, and reactions
// that answer the finger. Violet is what you do, gold is what is won. The
// website does it alike (web/public/js/pulse.js). Only looks live here: what is
// played, liked and thrown is the session's business, as before.

/** Whether this phone's animations are switched off. */
@Composable
fun calm(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** How far round the ring is lit at bar [i] of [n], 0 to 1, with [played] of the song gone: clockwise from the top. */
internal fun lit(i: Int, n: Int, played: Float): Float = (played * n - i).coerceIn(0f, 1f)

/** What the ring shows: the song's own shape. One posted without a shape gets an even ring, never an invented one. */
internal fun ring(peaks: String, n: Int): FloatArray =
    if (peaks.length < 8) FloatArray(n) { 0.22f } else FloatArray(n) { (peaks[it * peaks.length / n].digitToIntOrNull(36) ?: 0) / 35f }

private const val RING = 64

/** The song around its play button. Still while it rests; while it plays, lit as far as it has come, with a soft glow. */
@Composable
fun PlayRing(peaks: String, played: Float, playing: Boolean, busy: Boolean, size: Dp = 128.dp) {
    val loud = remember(peaks) { ring(peaks, RING) }
    val calm = calm()
    val breath = if (playing && !calm) rememberInfiniteTransition(label = "ring").animateFloat(0.16f, 0.34f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "glow").value else if (playing) 0.24f else 0f
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val mid = center
            val whole = this.size.minDimension / 2
            val from = whole * 0.66f
            // Dark enough behind it for any picture.
            drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = 0.55f), 0.72f to Color.Black.copy(alpha = 0.4f), 1f to Color.Transparent, center = mid, radius = whole * 1.16f), whole * 1.16f, mid)
            if (breath > 0f) drawCircle(Brush.radialGradient(0.45f to Color.Transparent, 0.72f to Colors.accent.copy(alpha = breath), 1f to Color.Transparent, center = mid, radius = whole * 1.16f), whole * 1.16f, mid)
            val thick = (2 * PI.toFloat() * from / RING) * 0.5f
            for (i in 0 until RING) {
                val t = (i + 0.5f) / RING * 2f * PI.toFloat() - PI.toFloat() / 2
                val to = from + whole * (0.035f + 0.3f * loud[i])
                val way = Offset(cos(t), sin(t))
                val on = lit(i, RING, played)
                if (on > 0f && playing) drawLine(Colors.accent.copy(alpha = 0.28f * on), mid + way * from, mid + way * to, thick * 2.6f, StrokeCap.Round)
                drawLine(lerp(Color.White.copy(alpha = 0.55f), Colors.accent, on), mid + way * from, mid + way * to, thick, StrokeCap.Round)
            }
        }
        PlayDisc(playing || busy, size * 0.52f, back = Color.Black.copy(alpha = 0.34f))
    }
}

/** A thin line under the picture: how far the song has come, and a finger on it moves along. Without [onSeek] it only rests there. */
@Composable
fun Scrubber(played: Float, modifier: Modifier = Modifier, onSeek: ((Float) -> Unit)? = null) {
    var held by remember { mutableStateOf<Float?>(null) }
    val at = (held ?: played).coerceIn(0f, 1f)
    Canvas(
        modifier.height(24.dp).then(
            if (onSeek == null) Modifier.clearAndSetSemantics {} else Modifier
                .pointerInput(onSeek) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(onSeek) {
                    detectHorizontalDragGestures(onDragStart = { held = (it.x / size.width).coerceIn(0f, 1f) }, onDragCancel = { held = null }, onDragEnd = { held?.let(onSeek); held = null }) { c, _ ->
                        c.consume()
                        held = (c.position.x / size.width).coerceIn(0f, 1f)
                    }
                }
                .clearAndSetSemantics {
                    contentDescription = "Where the song is"
                    progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                    setProgress { onSeek(it.coerceIn(0f, 1f)); true }
                },
        ),
    ) {
        val h = 3.dp.toPx()
        val y = (size.height - h) / 2
        drawRoundRect(Colors.text.copy(alpha = 0.16f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2))
        if (at > 0f) drawRoundRect(Colors.accent, Offset(0f, y), Size(size.width * at, h), CornerRadius(h / 2))
        if (onSeek != null) drawCircle(Colors.accent, if (held != null) 7.dp.toPx() else 5.dp.toPx(), Offset((size.width * at).coerceIn(5.dp.toPx(), size.width - 5.dp.toPx()), size.height / 2))
    }
}

// Reactions ------------------------------------------------------------------

internal enum class Show { Ripple, Embers, Sparkle, Sound, Halo }

/** What the finger feels. The phone's own vibration setting decides first. */
internal enum class Tap { Light, Crisp, Medium, Double }

/** How one reaction answers: what is seen, in which colour, for how long, and what is felt. */
internal data class Answer(val show: Show, val color: Color, val ms: Int, val tap: Tap)

internal val ANSWERS = mapOf(
    "like" to Answer(Show.Ripple, Colors.accent, 380, Tap.Light),
    "fire" to Answer(Show.Embers, Color(0xFFFF8A3D), 450, Tap.Double),
    "dope" to Answer(Show.Sparkle, Color(0xFF8FE3FF), 360, Tap.Crisp),
    "bars" to Answer(Show.Sound, Colors.accent, 400, Tap.Light),
    "goat" to Answer(Show.Halo, Colors.warn, 450, Tap.Medium),
    "smooth" to Answer(Show.Ripple, Color(0xFFFFE08A), 380, Tap.Light),
    "cold" to Answer(Show.Sparkle, Color(0xFFBFE9FF), 360, Tap.Crisp),
)

/**
 * Felt through the app's own view, which says no while the microphone records
 * (MainActivity) and goes by the phone's setting for touch.
 */
internal suspend fun View.feel(tap: Tap) {
    when (tap) {
        Tap.Light -> performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        Tap.Crisp -> performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        Tap.Medium -> performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Tap.Double -> { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); delay(90); performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    }
}

/** The last reaction given on one card, so that it can be answered once. */
@Stable
class Thrown {
    internal var kind by mutableStateOf<String?>(null)
    internal var turn by mutableStateOf(0)
    fun give(kind: String) { this.kind = kind; turn++ }
}

/** Plays the answer to what was given in [thrown], around the middle of where this stands. Takes no room and no touches. */
@Composable
internal fun Answers(thrown: Thrown, only: (String) -> Boolean, view: View) {
    val calm = calm()
    val run = remember { Animatable(1f) }
    var shown by remember { mutableStateOf<Answer?>(null) }
    LaunchedEffect(thrown.turn) {
        val a = thrown.kind?.takeIf(only)?.let { ANSWERS[it] } ?: return@LaunchedEffect
        // Its own run, so that the second tap of two doesn't hold the picture up.
        if (!calm) { shown = a; run.snapTo(0f) }
        coroutineScope {
            launch { view.feel(a.tap) }
            if (!calm) { run.animateTo(1f, tween(a.ms, easing = LinearEasing)); shown = null }
        }
    }
    val a = shown ?: return
    Canvas(Modifier.size(1.dp)) { if (run.value < 1f) answer(a, run.value) }
}

private fun DrawScope.answer(a: Answer, t: Float) {
    val c = center
    val u = 1.dp.toPx()
    val out = 1f - (1f - t) * (1f - t)
    when (a.show) {
        Show.Ripple -> {
            drawCircle(a.color.copy(alpha = 0.3f * (1 - t)), (16 + 20 * out) * u, c)
            drawCircle(a.color.copy(alpha = 0.9f * (1 - t)), (18 + 26 * out) * u, c, style = Stroke(2.2f * u))
        }
        Show.Halo -> {
            drawCircle(a.color.copy(alpha = 0.22f * (1 - t)), (20 + 30 * out) * u, c)
            drawCircle(a.color.copy(alpha = 1 - t), (18 + 34 * out) * u, c, style = Stroke((4.5f - 3.5f * t) * u))
        }
        Show.Embers -> for (i in 0 until 9) {
            // Each has its own way up, the same every time.
            val late = (i * 37 % 10) / 32f
            val k = ((t - late) / (1f - late)).coerceIn(0f, 1f)
            if (k <= 0f) continue
            val x = ((i * 53 % 19) - 9) * 1.9f + 4f * sin(k * 5f + i)
            drawCircle(lerp(Color(0xFFFFD25E), a.color, k).copy(alpha = 1f - k), (3.4f - 2f * k) * u, c + Offset(x * u, -(10 + 54 * k) * u))
        }
        Show.Sparkle -> for (i in 0 until 7) {
            val way = i / 7f * 2 * PI.toFloat() - PI.toFloat() / 2
            val at = c + Offset(cos(way), sin(way)) * ((14 + 24 * out) * u)
            val arm = (if (i % 2 == 0) 7f else 4.5f) * sin(PI.toFloat() * t) * u
            drawLine(a.color, at - Offset(arm, 0f), at + Offset(arm, 0f), 1.7f * u, StrokeCap.Round)
            drawLine(a.color, at - Offset(0f, arm), at + Offset(0f, arm), 1.7f * u, StrokeCap.Round)
        }
        Show.Sound -> for (i in -4..4) {
            val tall = (1f - kotlin.math.abs(i) / 5.5f) * 15f * kotlin.math.abs(sin(PI.toFloat() * (t * 2f - kotlin.math.abs(i) * 0.1f))) * (1f - t * 0.5f)
            val x = c.x + i * 5.2f * u
            val y = c.y - 32 * u
            drawLine(a.color.copy(alpha = 1f - t * t), Offset(x, y - tall * u), Offset(x, y + tall * u), 2.6f * u, StrokeCap.Round)
        }
    }
}

/** What is pressed springs back. */
@Composable
internal fun springing(turn: Int): Modifier {
    val calm = calm()
    val s = remember { Animatable(1f) }
    LaunchedEffect(turn) { if (turn > 0 && !calm) { s.snapTo(0.78f); s.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 900f)) } }
    return Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }
}

private class Over(private val edge: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(edge, maxOf(edge, windowSize.width - popupContentSize.width - edge))
        val y = anchorBounds.top - popupContentSize.height - edge
        return IntOffset(x, if (y >= edge) y else anchorBounds.bottom + edge)
    }
}

/** All the reactions in one row over the finger. One already given is marked, and pressing it takes it back. */
@Composable
internal fun ReactionPicker(yours: Collection<String>, onPick: (String) -> Unit, onClose: () -> Unit) {
    val density = LocalDensity.current
    val calm = calm()
    Popup(remember(density) { Over(with(density) { 10.dp.roundToPx() }) }, onClose, PopupProperties(focusable = true)) {
        val grown = remember { Animatable(if (calm) 1f else 0.86f) }
        LaunchedEffect(Unit) { grown.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 700f)) }
        val wide = minOf(336, LocalConfiguration.current.screenWidthDp - 20).dp
        Row(
            Modifier.graphicsLayer { scaleX = grown.value; scaleY = grown.value }.width(wide).clip(RoundedCornerShape(24.dp)).background(Colors.raised).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(24.dp)).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            for ((kind, label) in REACTIONS) {
                val on = kind in yours
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(19.dp)).background(if (on) Colors.accent.copy(alpha = 0.3f) else Color.Transparent).clickable { onPick(kind) }.padding(vertical = 8.dp)
                        .clearAndSetSemantics { contentDescription = label.substringAfter(' '); selected = on; role = Role.Button; onClick { onPick(kind); true } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Sized to the button and not to the letters, so that six always fit.
                    Text(emoji(kind), fontSize = with(density) { 25.dp.toSp() }, lineHeight = with(density) { 32.dp.toSp() }, maxLines = 1)
                    Text(label.substringAfter(' '), style = Type.tiny.copy(color = Colors.text, fontWeight = FontWeight.SemiBold, fontSize = with(density) { 11.dp.toSp() }, lineHeight = with(density) { 15.dp.toSp() }), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
