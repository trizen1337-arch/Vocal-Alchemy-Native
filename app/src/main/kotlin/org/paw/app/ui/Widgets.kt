package org.paw.app.ui

import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.paw.app.SongController

// Shared primitives. Anything a finger lands on is at least [Dimens.touch] tall.

private val ButtonShape = RoundedCornerShape(Dimens.corner)
private val StudioControlShape = RoundedCornerShape(12.dp)

/** The shared quiet outline for studio actions; the existing semantic colours mark active states. */
internal fun Modifier.studioControlSurface(color: Color = Colors.text, active: Boolean = false, enabled: Boolean = true): Modifier {
    val edge = if (active && enabled) color else Colors.line
    val fill = if (active && enabled) lerp(Colors.panel, color, 0.14f) else Colors.panel
    return clip(StudioControlShape).background(fill).border(1.dp, edge, StudioControlShape)
}

/**
 * The app's button: a quiet surface with a label in [accent] (red for what
 * destroys, text for everything ordinary). [filled] makes it the one thing its
 * row is about: solid colour.
 */
@Composable
fun AppButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = Colors.text,
    filled: Boolean = false,
    height: Dp = Dimens.touch,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    padding: Dp = 14.dp,
    outlined: Boolean = false,
) {
    val plain = accent == Colors.text || accent == Colors.dim
    val tint = if (!enabled) Colors.dim.copy(alpha = 0.55f) else if (filled && !outlined) Colors.ink else accent
    val back = when {
        !enabled -> Colors.up.copy(alpha = 0.35f)
        filled -> accent
        plain -> Colors.up
        else -> accent.copy(alpha = 0.16f)
    }
    Box(
        modifier
            .heightIn(min = height)
            .then(if (outlined) Modifier.studioControlSurface(accent, filled, enabled) else Modifier.clip(ButtonShape).background(back))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = padding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = ButtonStyle.copy(color = tint, fontSize = fontSize),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * A state button: solid in its [color] when [on], quiet otherwise. Arm, mute, solo, click, loop, monitor, bypass. An [icon]
 * replaces the label where a glyph reads better than a letter.
 */
@Composable
fun Toggle(
    label: String,
    on: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = Dimens.touch,
    fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
    icon: (DrawScope.(Color) -> Unit)? = null,
) {
    // Mute, solo and monitor belong to the same control family as the transport tools.
    val studio = label == "M" || label == "S" || icon === HeadphonesGlyph
    val target = if (studio) size.coerceAtLeast(44.dp) else size
    val tint = if (on) (if (studio) color else Colors.ink) else Colors.dim
    Box(
        modifier
            .defaultMinSize(minWidth = target, minHeight = target)
            .then(if (studio) Modifier.studioControlSurface(color, on) else Modifier.clip(ButtonShape).background(if (on) color else Colors.up))
            .clickable(onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Canvas(Modifier.size(16.dp)) { icon(tint) }
        } else {
            Text(
                label,
                style = ButtonStyle.copy(
                    color = tint,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Headphones, for the monitor toggle: a headband over two ear cups. */
val HeadphonesGlyph: DrawScope.(Color) -> Unit = { color ->
    val w = size.width
    val h = size.height
    val stroke = w * 0.12f
    drawArc(
        color, startAngle = 180f, sweepAngle = 180f, useCenter = false,
        topLeft = Offset(w * 0.1f, h * 0.08f), size = Size(w * 0.8f, h * 0.84f),
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
    val cupW = w * 0.24f
    val cupH = h * 0.4f
    val top = h * 0.52f
    drawRoundRect(
        color, topLeft = Offset(w * 0.04f, top), size = Size(cupW, cupH),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cupW * 0.35f),
    )
    drawRoundRect(
        color, topLeft = Offset(w * 0.96f - cupW, top), size = Size(cupW, cupH),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cupW * 0.35f),
    )
}

/** On or off. The whole of it is a finger tall, however small it looks. */
@Composable
fun Switch(on: Boolean, label: String, modifier: Modifier = Modifier, color: Color = Colors.on, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val at by animateFloatAsState(if (on) 1f else 0f, label = "switch")
    Canvas(
        modifier.size(width = 58.dp, height = 44.dp)
            .toggleable(on, interactionSource = null, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
    ) {
        val w = 48.dp.toPx(); val h = 28.dp.toPx(); val r = h / 2
        val from = Offset(size.width - w, (size.height - h) / 2)
        drawRoundRect(lerp(Colors.up, color, at), from, Size(w, h), androidx.compose.ui.geometry.CornerRadius(r))
        val x = from.x + r + (w - h) * at
        drawCircle(Color.Black.copy(alpha = 0.25f), r - 2.5.dp.toPx(), Offset(x, size.height / 2 + 1.dp.toPx()))
        drawCircle(lerp(Colors.dim, Color.White, at), r - 3.dp.toPx(), Offset(x, size.height / 2))
    }
}

/** One of a row of names, in a pill: presets, kinds of effects, points of an
 *  EQ. The chosen one is as bright as the tab at the top of the screen. */
@Composable
fun NameChip(name: String, chosen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = Dimens.touch).clip(CircleShape).background(if (chosen) Colors.text else Colors.raised)
            .clickable(onClick = onClick).padding(horizontal = 15.dp).semantics { selected = chosen },
        contentAlignment = Alignment.Center,
    ) { Text(name, style = ButtonStyle.copy(color = if (chosen) Colors.ink else Colors.text), maxLines = 1, softWrap = false) }
}

/**
 * For the chosen one in a row of chips that scrolls: brings it clear of the
 * faded ends whenever another is chosen, with a piece of its neighbour in
 * sight. [what] is which one that is.
 */
@Composable
fun keepInSight(scroll: ScrollState, what: Any?): Modifier {
    val density = LocalDensity.current
    // Where it stands in the row, from edge to edge.
    var here by remember(what) { mutableStateOf<IntRange?>(null) }
    LaunchedEffect(here, scroll.maxValue, scroll.viewportSize) {
        val chip = here ?: return@LaunchedEffect
        if (scroll.viewportSize == 0) return@LaunchedEffect
        val room = with(density) { 40.dp.roundToPx() }.coerceAtMost(((scroll.viewportSize - (chip.last - chip.first)) / 2).coerceAtLeast(0))
        val first = (chip.last + room - scroll.viewportSize).coerceIn(0, scroll.maxValue)
        val last = (chip.first - room).coerceIn(0, scroll.maxValue)
        if (scroll.value > last) scroll.animateScrollTo(last) else if (scroll.value < first) scroll.animateScrollTo(first)
    }
    return Modifier.onPlaced { c -> c.positionInParent().x.toInt().let { here = it..it + c.size.width } }
}

/** A row that says what it switches, with the switch at its end. */
@Composable
fun SwitchRow(title: String, line: String?, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = BodyStyle.copy(fontWeight = FontWeight.Medium))
            if (line != null) Text(line, style = DimStyle)
        }
        Spacer(Modifier.width(8.dp))
        Switch(on, title, enabled = enabled, onChange = onChange)
    }
}

/** One of a few, side by side in one groove; the chosen one stands out of it. */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .heightIn(min = Dimens.touch)
            .clip(ButtonShape)
            .background(Colors.well)
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = Dimens.touch - 6.dp)
                    .clip(RoundedCornerShape(Dimens.corner - 3.dp))
                    .background(if (on) Colors.up else Color.Transparent)
                    .clickable { onSelect(i) }
                    .semantics { this.selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = ButtonStyle.copy(color = if (on) Colors.text else Colors.dim),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** A full-width pick-one row: radio dot, label, optional detail on the right. */
@Composable
fun RadioRow(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null,
    accent: Color = Colors.green,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(ButtonShape)
            .background(if (selected) accent.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(18.dp)
                .border(2.dp, if (selected) accent else Colors.dim, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(9.dp).background(accent, CircleShape))
        }
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = BodyStyle.copy(color = if (selected) Colors.text else Colors.dim),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) {
            Text(detail, style = NumberDimStyle, maxLines = 1)
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = LabelStyle, modifier = modifier)
}

/** A screen header: back control, title, and whatever actions the screen has. */
@Composable
fun ScreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backLabel: String = "Back",
    titleColor: Color = Colors.text,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(Colors.panel)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(backLabel, onBack)
        Spacer(Modifier.width(6.dp))
        Text(
            title,
            style = TitleStyle.copy(color = titleColor),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun BackButton(label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .heightIn(min = Dimens.touch)
            .clip(ButtonShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("‹", style = TitleStyle.copy(color = Colors.dim, fontSize = 24.sp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = BodyStyle.copy(color = Colors.dim))
    }
}

val CardShape = RoundedCornerShape(Dimens.card)

/** The card things on a panel sit in. */
fun Modifier.card(): Modifier = this.clip(CardShape).background(Colors.raised)

/** Inline confirmation that replaces the control that asked for it. */
@Composable
fun ConfirmRow(
    question: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Colors.red,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            question,
            style = BodyStyle.copy(color = accent),
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        AppButton(confirmLabel, accent = accent, filled = true, onClick = onConfirm)
        AppButton("Cancel", accent = Colors.dim, onClick = onCancel)
    }
}

/** Single-line text entry with the accent underline; the app's only text field. */
@Composable
fun NameField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxLength: Int = 40,
) {
    BasicTextField(
        value = value,
        onValueChange = { onValueChange(it.take(maxLength)) },
        textStyle = NameStyle,
        cursorBrush = SolidColor(Colors.accent),
        singleLine = true,
        modifier = modifier
            .heightIn(min = Dimens.touch)
            .clip(ButtonShape)
            .background(Colors.well)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/**
 * A setting row: label in a fixed column on the left, control on the right.
 * Stacks the control under the label when the row is too narrow to share.
 */
@Composable
fun SettingRow(
    label: String,
    modifier: Modifier = Modifier,
    labelWidth: Dp = 110.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = BodyStyle,
            modifier = Modifier.width(labelWidth),
            maxLines = 2,
        )
        content()
    }
}

/** The −/+ stepper for integers. */
@Composable
fun Stepper(
    value: String,
    onDown: () -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
    onTapValue: (() -> Unit)? = null,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        AppButton("−", onClick = onDown, fontSize = 18.sp)
        Text(
            value,
            style = NumberStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .width(84.dp)
                .then(
                    if (onTapValue != null) Modifier.clip(ButtonShape).clickable(onClick = onTapValue)
                    else Modifier,
                )
                .padding(vertical = 8.dp),
        )
        AppButton("+", onClick = onUp, fontSize = 18.sp)
    }
}

// -------------------------------------------------------------------- slider --

/**
 * The fader. [value] is normalized 0..1. A drag moves it by the distance the
 * finger travels, from wherever it was, so grabbing a fader never makes it
 * jump. onStart fires once when a drag begins (undo snapshots hang off it),
 * onCommit once when it ends. A double tap fires onReset: a long press would
 * catch a careful grab that pauses before it moves.
 *
 * [vertical] makes a channel-strip fader: 1.0 at the top, only vertical
 * drags claimed.
 */
@Composable
fun MiniSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Colors.accent,
    onCommit: (() -> Unit)? = null,
    onStart: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null,
    vertical: Boolean = false,
    centerTick: Boolean = false,
    onCancel: (() -> Unit)? = null,
) {
    val current = androidx.compose.runtime.rememberUpdatedState(value)
    // The gesture blocks outlive a composition; reading the callbacks through
    // these keeps a slider that now shows another track from driving the old one.
    val reset = androidx.compose.runtime.rememberUpdatedState(onReset)
    val moved = androidx.compose.runtime.rememberUpdatedState(onChange)
    val start = androidx.compose.runtime.rememberUpdatedState(onStart)
    val commit = androidx.compose.runtime.rememberUpdatedState(onCommit)
    val cancel = androidx.compose.runtime.rememberUpdatedState(onCancel)
    Canvas(
        modifier
            .then(if (vertical) Modifier.width(40.dp) else Modifier.height(36.dp))
            .pointerInput(vertical, onReset != null) {
                if (onReset != null) detectTapGestures(onDoubleTap = { reset.value?.invoke() })
            }
            .pointerInput(vertical) {
                // A cross-axis drag that starts on a slider belongs to the
                // container under it. A cancelled drag still ends the gesture.
                var pos = 0f
                if (vertical) {
                    detectVerticalDragGestures(
                        onDragStart = { pos = current.value; start.value?.invoke() },
                        onDragEnd = { commit.value?.invoke() },
                        onDragCancel = { (cancel.value ?: commit.value)?.invoke() },
                    ) { change, dy ->
                        change.consume()
                        pos = (pos - dy / (size.height - FADER_CAP_H.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        moved.value(pos)
                    }
                } else {
                    detectHorizontalDragGestures(
                        onDragStart = { pos = current.value; start.value?.invoke() },
                        onDragEnd = { commit.value?.invoke() },
                        onDragCancel = { (cancel.value ?: commit.value)?.invoke() },
                    ) { change, dx ->
                        change.consume()
                        pos = (pos + dx / (size.width - SLIDER_THUMB.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        moved.value(pos)
                    }
                }
            },
    ) {
        val v = value.coerceIn(0f, 1f)
        if (vertical) drawFader(v, accent) else {
            val r = SLIDER_THUMB.toPx() / 2; val groove = 6.dp.toPx(); val midY = size.height / 2f
            val x = r + v * (size.width - 2 * r)
            drawLine(Colors.well, Offset(groove / 2, midY), Offset(size.width - groove / 2, midY), groove, StrokeCap.Round)
            if (centerTick) {
                val cx = size.width / 2f
                drawLine(Colors.dim, Offset(cx, midY - 9.dp.toPx()), Offset(cx, midY + 9.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
                drawLine(accent, Offset(cx, midY), Offset(x, midY), groove, StrokeCap.Round)
            } else drawLine(accent, Offset(groove / 2, midY), Offset(maxOf(x, groove / 2), midY), groove, StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.35f), r, Offset(x, midY + 1.dp.toPx()))
            drawCircle(Colors.text, r - 1.dp.toPx(), Offset(x, midY))
        }
    }
}

private val SLIDER_THUMB = 20.dp
private val FADER_CAP_W = 30.dp
private val FADER_CAP_H = 38.dp

/** A console fader: a slot, lit up to the cap, and a cap with a white line. */
private fun DrawScope.drawFader(v: Float, color: Color) {
    val capH = FADER_CAP_H.toPx(); val capW = FADER_CAP_W.toPx(); val slot = 5.dp.toPx()
    val x = size.width / 2f; val y = capH / 2 + (1f - v) * (size.height - capH)
    drawLine(Colors.well, Offset(x, slot / 2), Offset(x, size.height - slot / 2), slot, StrokeCap.Round)
    drawLine(color, Offset(x, y), Offset(x, size.height - slot / 2), slot, StrokeCap.Round)
    val r = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()); val at = Offset(x - capW / 2, y - capH / 2)
    drawRoundRect(Color.Black.copy(alpha = 0.4f), at + Offset(0f, 2.dp.toPx()), Size(capW, capH), r)
    drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(CapTop, CapLow, CapTop), at.y, at.y + capH), at, Size(capW, capH), r)
    for (d in floatArrayOf(-10f, -6f, 6f, 10f)) drawLine(
        Color.Black.copy(alpha = 0.28f), Offset(at.x + 6.dp.toPx(), y + d.dp.toPx()), Offset(at.x + capW - 6.dp.toPx(), y + d.dp.toPx()), 1.dp.toPx(),
    )
    drawLine(Colors.text, Offset(at.x + 4.dp.toPx(), y), Offset(at.x + capW - 4.dp.toPx(), y), 2.5.dp.toPx(), StrokeCap.Round)
}

/** The metal of knobs and fader caps, where the light falls and where not. */
internal val CapTop = Color(0xFF465377)
internal val CapLow = Color(0xFF27304E)

/**
 * A slider's value, which a double tap resets: the visible place for the
 * reset that the slider itself also takes.
 */
@Composable
fun ValueReadout(
    text: String,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = NumberStyle,
    onReset: (() -> Unit)? = null,
) {
    val reset = androidx.compose.runtime.rememberUpdatedState(onReset)
    Text(
        text,
        style = style,
        maxLines = 1,
        modifier = modifier.then(
            if (onReset != null) Modifier.pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset.value?.invoke() }) }
            else Modifier,
        ),
    )
}

// --------------------------------------------------------------------- meter --

// Meter scale: dB from floor to ceiling so the useful range fills the bar
// (drawn linearly, everything below -12 dBFS sits in the leftmost quarter).
private const val METER_DB_FLOOR = -48f
private const val METER_DB_CEIL = 6f
private const val METER_DB_WARN = -12f

/** Decay per tick and the tick itself: the needle falls to a tenth of a
 *  full-scale peak in about a third of a second. */
private const val METER_DECAY = 0.82f
private const val METER_TICK_MS = 33L
private const val METER_REST = 1e-3f

private fun meterFrac(db: Float) =
    ((db - METER_DB_FLOOR) / (METER_DB_CEIL - METER_DB_FLOOR)).coerceIn(0f, 1f)

private fun levelFrac(v: Float) = if (v <= 0f) 0f else meterFrac(20f * log10(v))

/** One bar's animation state, moved by the bar's own timer, so a level that
 *  stops arriving still decays. */
@Stable
private class MeterState {
    var hold: Duration? = null
    var shown: Float by mutableFloatStateOf(0f)
    var held: Float by mutableFloatStateOf(0f)
    var heldForMs: Long = 0L

    val still: Boolean
        get() = shown <= 0f && (held <= 0f || hold == null || hold == Duration.INFINITE)
}

/**
 * Peak meter, dB scale. Green below -12 dBFS, yellow from there to the red
 * 0 dBFS line, red past it (the zone beyond the line stays tinted so it
 * reads as overload). A tick holds the loudest recent peak for [hold] (null =
 * off, Duration.INFINITE = until resetKey changes), and turns red once it clipped.
 */
@Composable
fun MeterBar(
    /** Read by the timer alone: a level that moves composes nothing. */
    peak: () -> Float,
    modifier: Modifier = Modifier,
    hold: Duration? = null,
    resetKey: Any? = null,
    vertical: Boolean = false,
    thickness: Dp = 8.dp,
) {
    val state = remember { MeterState() }
    val level by rememberUpdatedState(peak)
    state.hold = hold
    LaunchedEffect(resetKey) { state.held = 0f }
    LaunchedEffect(state) {
        while (true) {
            if (state.still && level() < METER_REST) snapshotFlow { level() }.first { it >= METER_REST }
            val v = level()
            // Under the bottom of the scale it is out of sight, and comes to rest.
            val decayed = maxOf(v, state.shown * METER_DECAY).let { if (it < METER_REST) 0f else it }
            if (decayed != state.shown) state.shown = decayed
            if (v > state.held) {
                state.held = v
                state.heldForMs = 0L
            } else {
                state.heldForMs += METER_TICK_MS
            }
            val holdMs = state.hold?.takeIf { it != Duration.INFINITE }?.inWholeMilliseconds
            if (holdMs != null && state.heldForMs >= holdMs) state.held = 0f
            delay(METER_TICK_MS)
        }
    }
    // A layer of its own: a needle that moves draws itself again, not what stands around it.
    Canvas(modifier.graphicsLayer().then(if (vertical) Modifier.width(thickness) else Modifier.height(thickness))) {
        val shown = state.shown
        val held = state.held
        if (vertical) {
            fun yOf(frac: Float) = size.height - frac * size.height
            val clipY = yOf(meterFrac(0f))
            val warnY = yOf(meterFrac(METER_DB_WARN))
            drawRect(
                Colors.line.copy(alpha = 0.5f),
                topLeft = Offset(0f, clipY),
                size = Size(size.width, size.height - clipY),
            )
            // The red end shows once there is something to read; on a silent track it would look like a warning.
            val live = shown > 0f || held > 0f
            if (live) drawRect(Colors.red.copy(alpha = 0.16f), size = Size(size.width, clipY))
            val y = yOf(levelFrac(shown))
            drawRect(
                Colors.green,
                topLeft = Offset(0f, maxOf(y, warnY)),
                size = Size(size.width, size.height - maxOf(y, warnY)),
            )
            if (y < warnY) {
                drawRect(
                    Colors.warn,
                    topLeft = Offset(0f, maxOf(y, clipY)),
                    size = Size(size.width, warnY - maxOf(y, clipY)),
                )
            }
            if (y < clipY) {
                drawRect(Colors.red, topLeft = Offset(0f, y), size = Size(size.width, clipY - y))
            }
            if (live) drawLine(Colors.red, Offset(0f, clipY), Offset(size.width, clipY), strokeWidth = 2f)
            if (hold != null && held > 0f) {
                val hy = yOf(levelFrac(held))
                drawLine(
                    if (held >= 1f) Colors.red else Colors.text,
                    start = Offset(0f, hy),
                    end = Offset(size.width, hy),
                    strokeWidth = 3f,
                )
            }
        } else {
            val clipX = meterFrac(0f) * size.width
            val warnX = meterFrac(METER_DB_WARN) * size.width
            drawRect(Colors.line.copy(alpha = 0.5f), size = size.copy(width = clipX))
            drawRect(
                Colors.red.copy(alpha = 0.16f),
                topLeft = Offset(clipX, 0f),
                size = Size(size.width - clipX, size.height),
            )
            val x = levelFrac(shown) * size.width
            drawRect(Colors.green, size = size.copy(width = minOf(x, warnX)))
            if (x > warnX) {
                drawRect(
                    Colors.warn,
                    topLeft = Offset(warnX, 0f),
                    size = Size(minOf(x, clipX) - warnX, size.height),
                )
            }
            if (x > clipX) {
                drawRect(Colors.red, topLeft = Offset(clipX, 0f), size = Size(x - clipX, size.height))
            }
            drawLine(Colors.red, start = Offset(clipX, 0f), end = Offset(clipX, size.height), strokeWidth = 2f)
            if (hold != null && held > 0f) {
                val hx = levelFrac(held) * size.width
                drawLine(
                    if (held >= 1f) Colors.red else Colors.text,
                    start = Offset(hx, 0f),
                    end = Offset(hx, size.height),
                    strokeWidth = 3f,
                )
            }
        }
    }
}

/**
 * Phone-mic boost, on the track screen under the mic input. The drag pushes
 * only the engine gain; the song saves once, on release.
 */
@Composable
fun MicBoostSlider(controller: SongController, modifier: Modifier = Modifier) {
    var live by remember { mutableStateOf<Float?>(null) }
    val db = live ?: controller.micBoostDb
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        MiniSlider(
            value = db / 32f,
            onChange = { pos ->
                val v = (pos * 32f).coerceIn(0f, 32f)
                live = v
                controller.previewMicBoost(v)
            },
            onCommit = {
                live?.let { controller.setMicBoost(it) }
                live = null
            },
            onReset = {
                live = null
                controller.setMicBoost(16f)
            },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Text("+%.0f dB".format(db), style = NumberStyle, modifier = Modifier.width(56.dp))
    }
}

/**
 * Thin always-visible scrollbar for panels whose settings run past the fold.
 * Apply before verticalScroll(state) so it draws in viewport coordinates.
 */
fun Modifier.verticalScrollbar(state: ScrollState): Modifier = drawWithContent {
    drawContent()
    val max = state.maxValue
    if (max > 0 && max != Int.MAX_VALUE) {
        val barW = 3.dp.toPx()
        val thumbH = (size.height * size.height / (size.height + max))
            .coerceAtLeast(24.dp.toPx())
        val y = state.value.toFloat() / max * (size.height - thumbH)
        drawRect(
            Colors.dim.copy(alpha = 0.45f),
            topLeft = Offset(size.width - barW, y),
            size = Size(barW, thumbH),
        )
    }
}

// ------------------------------------------------------------- value mapping --

/** Fader position 0..1 <-> linear gain, -60..+12 dB with 0 dB at ~0.83. */
fun posToGain(pos: Float): Float {
    if (pos <= 0f) return 0f
    val db = -60f + pos.coerceIn(0f, 1f) * 72f
    return 10f.pow(db / 20f)
}

fun gainToPos(gain: Float): Float {
    if (gain <= 0f) return 0f
    val db = 20f * log10(gain.coerceAtLeast(1e-4f))
    return ((db + 60f) / 72f).coerceIn(0f, 1f)
}

fun formatDb(gain: Float): String =
    if (gain <= 0f) "-inf" else "%+.1f dB".format(20f * log10(gain))

/** Left to right as it is typed: L20, R20, C. */
val TypedPan = org.paw.app.model.Typed(org.paw.app.model.Typed.PAN, -100f, 100f) { (it / 100f + 1f) / 2f }
/** 0 to 100, for what stands between nothing and all of it. */
val TypedPercent = org.paw.app.model.Typed("%", 0f, 100f) { it / 100f }

fun formatPan(pan: Float): String = when {
    pan < -0.02f -> "L%.0f".format(-pan * 100)
    pan > 0.02f -> "R%.0f".format(pan * 100)
    else -> "C"
}

fun formatTime(frames: Long, sampleRate: Int): String {
    val totalCs = frames * 100 / sampleRate
    val cs = totalCs % 100
    val s = totalCs / 100 % 60
    val m = totalCs / 6000
    return "%02d:%02d.%02d".format(m, s, cs)
}

/** Short form for lists: 0:12, 1:03. */
fun formatShortTime(frames: Long, sampleRate: Int): String {
    val totalS = frames / sampleRate
    return "%d:%02d".format(totalS / 60, totalS % 60)
}

fun formatRulerTime(frames: Long, sampleRate: Int): String = formatShortTime(frames, sampleRate)

/** A track's volume + pan block, shared by the track screen and the mixer:
 *  drags preview against the engine, the model lands once on release. */
@Composable
fun GainSlider(
    controller: SongController,
    trackId: Int,
    gain: Float,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    accent: Color = Colors.accent,
    onLive: ((Float?) -> Unit)? = null,
) {
    var liveGain by remember { mutableStateOf<Float?>(null) }
    MiniSlider(
        value = liveGain ?: gainToPos(gain),
        vertical = vertical,
        accent = accent,
        onStart = { controller.beginGesture() },
        onChange = { pos ->
            liveGain = pos
            onLive?.invoke(posToGain(pos))
            controller.previewTrackGain(trackId, posToGain(pos))
        },
        onCommit = {
            liveGain?.let { pos ->
                controller.updateTrack(trackId, undoable = false) { it.copy(gain = posToGain(pos)) }
            }
            liveGain = null
            onLive?.invoke(null)
        },
        onReset = {
            liveGain = null
            onLive?.invoke(null)
            controller.updateTrack(trackId) { it.copy(gain = 1f) }
        },
        modifier = modifier,
    )
}

/** From left to right, with its value under it or, in a narrow strip, beside. */
@Composable
fun PanDial(controller: SongController, track: org.paw.app.model.Track, size: Dp, modifier: Modifier = Modifier, beside: Boolean = false) {
    var live by remember(track.id) { mutableStateOf<Float?>(null) }
    val pos = live ?: ((track.pan + 1f) / 2f)
    val word = formatPan(pos * 2f - 1f)
    val change = { p: Float -> live = p; controller.previewTrackPan(track.id, p * 2f - 1f) }
    val commit = {
        live?.let { p -> controller.updateTrack(track.id, undoable = false) { it.copy(pan = p * 2f - 1f) } }
        live = null
    }
    var typing by remember { mutableStateOf(false) }
    if (typing) TypeValue("Pan", word, TypedPan, pos, { controller.beginGesture() }, change, commit) { typing = false }
    val dial: @Composable () -> Unit = {
        Dial(
            pos, "Pan", word, middle = 0.5f, size = size, color = trackColor(track), modifier = Modifier.testTag("pan-${track.id}"),
            onStart = { controller.beginGesture() },
            onChange = change, onCommit = commit,
            onReset = { live = null; if (track.pan != 0f) controller.updateTrack(track.id) { it.copy(pan = 0f) } },
        )
    }
    if (beside) Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        dial()
        Text(word, style = NumberDimStyle, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.width(34.dp).typeable { typing = true }.padding(vertical = 10.dp))
    } else Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        dial()
        Text("Pan $word", style = NumberDimStyle, maxLines = 1, softWrap = false, modifier = Modifier.typeable { typing = true })
    }
}

// -------------------------------------------------------------------- icons --

// Glyphs are drawn, not set in a font: the symbol fonts on phones differ, and
// a drawn stroke matches the headphones beside it. One stroke weight for all.

typealias Glyph = DrawScope.(Color) -> Unit

private fun DrawScope.glyphStroke() = Stroke(size.width * 0.11f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)

val ChevronLeftGlyph: Glyph = { c ->
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * 0.62f, size.height * 0.18f)
        lineTo(size.width * 0.3f, size.height * 0.5f)
        lineTo(size.width * 0.62f, size.height * 0.82f)
    }
    drawPath(p, c, style = glyphStroke())
}

val ChevronRightGlyph: Glyph = { c ->
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * 0.38f, size.height * 0.18f)
        lineTo(size.width * 0.7f, size.height * 0.5f)
        lineTo(size.width * 0.38f, size.height * 0.82f)
    }
    drawPath(p, c, style = glyphStroke())
}

val CloseGlyph: Glyph = { c ->
    val a = size.width * 0.22f
    val b = size.width * 0.78f
    drawLine(c, Offset(a, a), Offset(b, b), strokeWidth = size.width * 0.11f, cap = StrokeCap.Round)
    drawLine(c, Offset(b, a), Offset(a, b), strokeWidth = size.width * 0.11f, cap = StrokeCap.Round)
}

private fun DrawScope.curvedArrow(c: Color, mirror: Boolean) {
    val w = size.width
    val h = size.height
    fun x(v: Float) = if (mirror) w - v * w else v * w
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(x(0.25f), h * 0.42f)
        cubicTo(x(0.4f), h * 0.2f, x(0.85f), h * 0.25f, x(0.82f), h * 0.6f)
        cubicTo(x(0.8f), h * 0.78f, x(0.62f), h * 0.84f, x(0.5f), h * 0.84f)
    }
    drawPath(p, c, style = glyphStroke())
    val head = androidx.compose.ui.graphics.Path().apply {
        moveTo(x(0.14f), h * 0.22f)
        lineTo(x(0.25f), h * 0.45f)
        lineTo(x(0.48f), h * 0.38f)
    }
    drawPath(head, c, style = glyphStroke())
}

val UndoGlyph: Glyph = { c -> curvedArrow(c, mirror = false) }
val RedoGlyph: Glyph = { c -> curvedArrow(c, mirror = true) }

/** Something coming down into the song. */
val ImportGlyph: Glyph = { c ->
    val w = size.width
    val h = size.height
    drawLine(c, Offset(w * 0.5f, h * 0.1f), Offset(w * 0.5f, h * 0.6f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.3f, h * 0.42f); lineTo(w * 0.5f, h * 0.62f); lineTo(w * 0.7f, h * 0.42f) }, c, style = glyphStroke())
    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.12f, h * 0.62f); lineTo(w * 0.12f, h * 0.88f); lineTo(w * 0.88f, h * 0.88f); lineTo(w * 0.88f, h * 0.62f) }, c, style = glyphStroke())
}

/** Takes lying on each other. */
val RecordingsGlyph: Glyph = { c ->
    val w = size.width
    val h = size.height
    for ((y, from) in listOf(0.18f to 0.26f, 0.38f to 0.16f)) drawLine(c, Offset(w * from, h * y), Offset(w * (1 - from), h * y), strokeWidth = w * 0.09f, cap = StrokeCap.Round)
    drawRoundRect(c, topLeft = Offset(w * 0.08f, h * 0.56f), size = Size(w * 0.84f, h * 0.34f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = glyphStroke())
}

/** An arrow leaving a tray: share the mixdown. */
val ShareGlyph: Glyph = { c ->
    val w = size.width
    val h = size.height
    drawLine(c, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.6f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
    val head = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.3f, h * 0.32f)
        lineTo(w * 0.5f, h * 0.12f)
        lineTo(w * 0.7f, h * 0.32f)
    }
    drawPath(head, c, style = glyphStroke())
    val tray = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.18f, h * 0.55f)
        lineTo(w * 0.18f, h * 0.86f)
        lineTo(w * 0.82f, h * 0.86f)
        lineTo(w * 0.82f, h * 0.55f)
    }
    drawPath(tray, c, style = glyphStroke())
}

val MoreGlyph: Glyph = { c ->
    for (i in 0..2) drawCircle(c, radius = size.width * 0.08f, center = Offset(size.width / 2f, size.height * (0.22f + 0.28f * i)))
}

/** The record-arm dot. */
val ArmGlyph: Glyph = { c -> drawCircle(c, radius = size.width * 0.28f) }

val PlayGlyph: Glyph = { c ->
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * 0.28f, size.height * 0.16f)
        lineTo(size.width * 0.82f, size.height * 0.5f)
        lineTo(size.width * 0.28f, size.height * 0.84f)
        close()
    }
    drawPath(p, c)
}

val StopGlyph: Glyph = { c ->
    drawRoundRect(
        c, topLeft = Offset(size.width * 0.22f, size.height * 0.22f), size = Size(size.width * 0.56f, size.height * 0.56f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.06f),
    )
}

internal fun DrawScope.strokePath(c: Color, vararg xy: Float) = stroke(c, *xy)

private fun DrawScope.stroke(c: Color, vararg xy: Float) {
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * xy[0], size.height * xy[1])
        for (i in 2 until xy.size step 2) lineTo(size.width * xy[i], size.height * xy[i + 1])
    }
    drawPath(p, c, style = Stroke(size.width * 0.085f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

val PauseGlyph: Glyph = { c ->
    for (x in floatArrayOf(0.24f, 0.58f)) drawRoundRect(
        c, topLeft = Offset(size.width * x, size.height * 0.18f), size = Size(size.width * 0.18f, size.height * 0.64f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.05f),
    )
}

/** Back to bar 1. */
val ToStartGlyph: Glyph = { c ->
    drawRoundRect(
        c, topLeft = Offset(size.width * 0.16f, size.height * 0.18f), size = Size(size.width * 0.13f, size.height * 0.64f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.04f),
    )
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(size.width * 0.84f, size.height * 0.18f)
        lineTo(size.width * 0.36f, size.height * 0.5f)
        lineTo(size.width * 0.84f, size.height * 0.82f)
        close()
    }
    drawPath(p, c)
}

/** The tracks tab: a waveform. */
val WaveGlyph: Glyph = { c ->
    val h = floatArrayOf(0.12f, 0.3f, 0.46f, 0.24f, 0.38f, 0.14f)
    h.forEachIndexed { i, r ->
        val x = 0.12f + i * 0.152f
        stroke(c, x, 0.5f - r * 0.85f, x, 0.5f + r * 0.85f)
    }
}

/** Three white keys and two black ones. */
val KeysGlyph: Glyph = { c ->
    val l = size.width * 0.12f
    val t = size.height * 0.18f
    val w = size.width * 0.76f
    val h = size.height * 0.64f
    drawRoundRect(c, Offset(l, t), Size(w, h), androidx.compose.ui.geometry.CornerRadius(size.width * 0.08f), style = Stroke(size.width * 0.08f))
    for (i in 1..2) {
        val x = l + w * i / 3f
        drawLine(c, Offset(x, t + h * 0.5f), Offset(x, t + h), size.width * 0.06f)
        drawRect(c, Offset(x - size.width * 0.075f, t), Size(size.width * 0.15f, h * 0.58f))
    }
}

/** Four pads, one hit. */
val PadsGlyph: Glyph = { c ->
    for (y in 0..1) for (x in 0..1) {
        val at = Offset(size.width * (0.14f + x * 0.4f), size.height * (0.14f + y * 0.4f))
        val s = Size(size.width * 0.32f, size.height * 0.32f)
        val r = androidx.compose.ui.geometry.CornerRadius(size.width * 0.07f)
        if (x == 0 && y == 0) drawRoundRect(c, at, s, r)
        else drawRoundRect(c, at, s, r, style = Stroke(size.width * 0.08f))
    }
}

/** The lyrics tab: lines on a page. */
val LinesGlyph: Glyph = { c ->
    stroke(c, 0.16f, 0.22f, 0.84f, 0.22f)
    stroke(c, 0.16f, 0.41f, 0.66f, 0.41f)
    stroke(c, 0.16f, 0.60f, 0.78f, 0.60f)
    stroke(c, 0.16f, 0.79f, 0.48f, 0.79f)
}

/** The song's settings: a dial. */
val DialGlyph: Glyph = { c ->
    drawCircle(c, size.width * 0.34f, style = Stroke(size.width * 0.085f))
    stroke(c, 0.5f, 0.5f, 0.66f, 0.30f)
}

/** The mixer: three faders. */
val FadersGlyph: Glyph = { c ->
    val at = floatArrayOf(0.36f, 0.64f, 0.46f)
    at.forEachIndexed { i, x ->
        val y = 0.22f + i * 0.28f
        stroke(c, 0.1f, y, 0.9f, y)
        drawCircle(c, size.width * 0.105f, Offset(size.width * x, size.height * y))
    }
}

val MicGlyph: Glyph = { c ->
    drawRoundRect(
        c, topLeft = Offset(size.width * 0.36f, size.height * 0.08f), size = Size(size.width * 0.28f, size.height * 0.5f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.14f),
    )
    drawArc(
        c, 0f, 180f, false, topLeft = Offset(size.width * 0.22f, size.height * 0.2f),
        size = Size(size.width * 0.56f, size.height * 0.54f), style = Stroke(size.width * 0.085f, cap = StrokeCap.Round),
    )
    stroke(c, 0.5f, 0.76f, 0.5f, 0.92f)
}

/** The click: a pendulum on its stand. */
val ClickGlyph: Glyph = { c ->
    stroke(c, 0.36f, 0.12f, 0.64f, 0.12f, 0.84f, 0.88f, 0.16f, 0.88f, 0.36f, 0.12f)
    stroke(c, 0.5f, 0.7f, 0.8f, 0.24f)
}

val LoopGlyph: Glyph = { c ->
    stroke(c, 0.14f, 0.5f, 0.14f, 0.3f, 0.82f, 0.3f)
    stroke(c, 0.68f, 0.14f, 0.84f, 0.3f, 0.68f, 0.46f)
    stroke(c, 0.86f, 0.5f, 0.86f, 0.7f, 0.18f, 0.7f)
    stroke(c, 0.32f, 0.54f, 0.16f, 0.7f, 0.32f, 0.86f)
}

/** Snap: a horseshoe magnet. */
val MagnetGlyph: Glyph = { c ->
    val w = Stroke(size.width * 0.2f)
    drawArc(c, 0f, 180f, false, Offset(size.width * 0.24f, size.height * 0.3f), Size(size.width * 0.52f, size.height * 0.52f), style = w)
    for (x in floatArrayOf(0.24f, 0.76f)) {
        drawLine(c, Offset(size.width * x, size.height * 0.34f), Offset(size.width * x, size.height * 0.57f), size.width * 0.2f)
        drawLine(c, Offset(size.width * x, size.height * 0.12f), Offset(size.width * x, size.height * 0.24f), size.width * 0.2f)
    }
}

val TrashGlyph: Glyph = { c ->
    stroke(c, 0.14f, 0.24f, 0.86f, 0.24f)
    stroke(c, 0.38f, 0.24f, 0.38f, 0.11f, 0.62f, 0.11f, 0.62f, 0.24f)
    stroke(c, 0.23f, 0.24f, 0.28f, 0.9f, 0.72f, 0.9f, 0.77f, 0.24f)
}

private fun DrawScope.star(): androidx.compose.ui.graphics.Path = androidx.compose.ui.graphics.Path().apply {
    for (i in 0 until 10) {
        val r = size.width * if (i % 2 == 0) 0.46f else 0.2f
        val a = Math.PI * (i / 5.0 - 0.5)
        val x = size.width / 2 + r * kotlin.math.cos(a).toFloat(); val y = size.height * 0.53f + r * kotlin.math.sin(a).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
val StarGlyph: Glyph = { c -> drawPath(star(), c) }
val StarOutlineGlyph: Glyph = { c -> drawPath(star(), c, style = Stroke(size.width * 0.085f, join = androidx.compose.ui.graphics.StrokeJoin.Round)) }

val CopyGlyph: Glyph = { c ->
    val r = androidx.compose.ui.geometry.CornerRadius(size.width * 0.1f)
    drawRoundRect(c, Offset(size.width * 0.34f, size.height * 0.34f), Size(size.width * 0.52f, size.height * 0.52f), r, style = Stroke(size.width * 0.085f))
    stroke(c, 0.22f, 0.64f, 0.14f, 0.64f, 0.14f, 0.14f, 0.64f, 0.14f, 0.64f, 0.22f)
}

/** Split: two halves pulled apart at the line. */
val SplitGlyph: Glyph = { c ->
    stroke(c, 0.3f, 0.2f, 0.08f, 0.2f, 0.08f, 0.8f, 0.3f, 0.8f)
    stroke(c, 0.7f, 0.2f, 0.92f, 0.2f, 0.92f, 0.8f, 0.7f, 0.8f)
    stroke(c, 0.5f, 0.06f, 0.5f, 0.94f)
}

/** The same again, right after. */
val DuplicateGlyph: Glyph = { c ->
    val r = androidx.compose.ui.geometry.CornerRadius(size.width * 0.08f)
    drawRoundRect(c, Offset(size.width * 0.06f, size.height * 0.28f), Size(size.width * 0.4f, size.height * 0.44f), r)
    drawRoundRect(c, Offset(size.width * 0.54f, size.height * 0.28f), Size(size.width * 0.4f, size.height * 0.44f), r, style = Stroke(size.width * 0.085f))
}

val CheckGlyph: Glyph = { c -> stroke(c, 0.16f, 0.54f, 0.4f, 0.78f, 0.84f, 0.26f) }

/** A square icon control, 40 dp: the top bar and panel headers. */
@Composable
fun IconButton(
    glyph: Glyph,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Colors.text,
    size: Dp = Dimens.touch,
    glyphSize: Dp = 20.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(ButtonShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(glyphSize)) { glyph(if (enabled) tint else Colors.dim.copy(alpha = 0.45f)) }
    }
}

/**
 * The header of a panel: title (with optional previous and next), whatever
 * the panel puts in its strip, and a close button at the far right.
 */
@Composable
fun PanelHeader(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onPrev: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().height(52.dp).background(Colors.panel).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onPrev != null) IconButton(ChevronLeftGlyph, onClick = onPrev)
        Text(
            title,
            style = TitleStyle.copy(fontSize = 17.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
        )
        if (onNext != null) IconButton(ChevronRightGlyph, onClick = onNext)
        actions()
        IconButton(CloseGlyph, onClick = onClose)
    }
}

/** Small filled status dot. */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(8.dp).background(color, CircleShape))
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))
