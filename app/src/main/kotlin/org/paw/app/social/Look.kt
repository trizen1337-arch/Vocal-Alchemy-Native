package org.paw.app.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors

// The social side's look: big clear titles, pill buttons, cover tiles and
// line icons, on the studio's dark palette. Like in the studio, surfaces are
// told apart by their lightness and not by outlines. Phone first.

object Type {
    val h1 = BodyStyle.copy(color = Colors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
    val h2 = BodyStyle.copy(color = Colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    val title = BodyStyle.copy(color = Colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
    val body = BodyStyle.copy(color = Colors.text, fontSize = 15.sp, letterSpacing = 0.sp)
    val small = BodyStyle.copy(color = Colors.dim, fontSize = 13.sp, letterSpacing = 0.sp)
    val tiny = BodyStyle.copy(color = Colors.dim, fontSize = 11.sp, letterSpacing = 0.2.sp)
    val stat = BodyStyle.copy(color = Colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp)
}

/** Line icons, drawn here so the app needs no icon library. */
enum class Glyph { Home, Judge, Mic, Chat, Person, Search, Plus, Heart, HeartFilled, Play, Pause, Comment, Back, Send, More, Settings, Upload, Lock, Globe, Group, Close, Fire, Music }

@Composable
fun Icon(g: Glyph, tint: Color = Colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawGlyph(g, tint) }
}

private fun DrawScope.drawGlyph(g: Glyph, c: Color) {
    val w = size.width
    val h = size.height
    val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun x(f: Float) = w * f
    fun y(f: Float) = h * f
    fun path(block: Path.() -> Unit) = Path().apply(block)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(c, Offset(x(x1), y(y1)), Offset(x(x2), y(y2)), strokeWidth = stroke.width, cap = StrokeCap.Round)
    val heart = path {
        moveTo(x(.5f), y(.86f))
        cubicTo(x(.12f), y(.62f), x(.04f), y(.36f), x(.2f), y(.22f))
        cubicTo(x(.32f), y(.12f), x(.46f), y(.18f), x(.5f), y(.3f))
        cubicTo(x(.54f), y(.18f), x(.68f), y(.12f), x(.8f), y(.22f))
        cubicTo(x(.96f), y(.36f), x(.88f), y(.62f), x(.5f), y(.86f))
        close()
    }
    val bubble = path {
        moveTo(x(.18f), y(.18f))
        lineTo(x(.82f), y(.18f))
        quadraticBezierTo(x(.9f), y(.18f), x(.9f), y(.26f))
        lineTo(x(.9f), y(.62f))
        quadraticBezierTo(x(.9f), y(.7f), x(.82f), y(.7f))
        lineTo(x(.42f), y(.7f))
        lineTo(x(.24f), y(.86f))
        lineTo(x(.26f), y(.7f))
        lineTo(x(.18f), y(.7f))
        quadraticBezierTo(x(.1f), y(.7f), x(.1f), y(.62f))
        lineTo(x(.1f), y(.26f))
        quadraticBezierTo(x(.1f), y(.18f), x(.18f), y(.18f))
        close()
    }
    fun person(cx: Float, s: Float) {
        drawCircle(c, radius = w * 0.16f * s, center = Offset(x(cx), y(.34f)), style = stroke)
        drawArc(c, 200f, 140f, false, topLeft = Offset(x(cx - .3f * s), y(.6f)), size = Size(w * .6f * s, h * .5f * s), style = stroke)
    }
    when (g) {
        Glyph.Home -> drawPath(path {
            moveTo(x(.14f), y(.46f)); lineTo(x(.5f), y(.16f)); lineTo(x(.86f), y(.46f))
            lineTo(x(.86f), y(.86f)); lineTo(x(.6f), y(.86f)); lineTo(x(.6f), y(.62f)); lineTo(x(.4f), y(.62f))
            lineTo(x(.4f), y(.86f)); lineTo(x(.14f), y(.86f)); close()
        }, c, style = stroke)
        Glyph.Judge -> drawPath(path {
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) 0.4f else 0.17f
                val a = -PI / 2 + i * PI / 5
                val px = x(.5f + r * cos(a).toFloat())
                val py = y(.53f + r * sin(a).toFloat())
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }, c, style = stroke)
        Glyph.Mic -> {
            drawRoundRect(c, Offset(x(.36f), y(.1f)), Size(w * .28f, h * .48f), CornerRadius(w * .14f), style = stroke)
            drawArc(c, 0f, 180f, false, topLeft = Offset(x(.22f), y(.28f)), size = Size(w * .56f, h * .44f), style = stroke)
            line(.5f, .72f, .5f, .88f)
        }
        Glyph.Chat, Glyph.Comment -> drawPath(bubble, c, style = stroke)
        Glyph.Person -> person(.5f, 1f)
        Glyph.Group -> { person(.36f, .8f); person(.68f, .8f) }
        Glyph.Search -> {
            drawCircle(c, radius = w * .26f, center = Offset(x(.44f), y(.44f)), style = stroke)
            line(.64f, .64f, .86f, .86f)
        }
        Glyph.Plus -> { line(.5f, .18f, .5f, .82f); line(.18f, .5f, .82f, .5f) }
        Glyph.Close -> { line(.24f, .24f, .76f, .76f); line(.76f, .24f, .24f, .76f) }
        Glyph.Heart -> drawPath(heart, c, style = stroke)
        Glyph.HeartFilled -> drawPath(heart, c, style = Fill)
        Glyph.Play -> drawPath(path { moveTo(x(.3f), y(.18f)); lineTo(x(.84f), y(.5f)); lineTo(x(.3f), y(.82f)); close() }, c, style = Fill)
        Glyph.Pause -> {
            drawRoundRect(c, Offset(x(.26f), y(.18f)), Size(w * .16f, h * .64f), CornerRadius(w * .04f))
            drawRoundRect(c, Offset(x(.58f), y(.18f)), Size(w * .16f, h * .64f), CornerRadius(w * .04f))
        }
        Glyph.Back -> drawPath(path { moveTo(x(.62f), y(.18f)); lineTo(x(.3f), y(.5f)); lineTo(x(.62f), y(.82f)) }, c, style = stroke)
        Glyph.Send -> drawPath(path {
            moveTo(x(.12f), y(.2f)); lineTo(x(.88f), y(.5f)); lineTo(x(.12f), y(.8f)); lineTo(x(.24f), y(.5f)); close()
        }, c, style = stroke)
        Glyph.More -> for (i in 0..2) drawCircle(c, radius = w * .07f, center = Offset(x(.22f + i * .28f), y(.5f)))
        Glyph.Settings -> {
            drawCircle(c, radius = w * .16f, center = Offset(x(.5f), y(.5f)), style = stroke)
            for (i in 0 until 8) {
                val a = i * PI / 4
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                line(.5f + .26f * ca, .5f + .26f * sa, .5f + .38f * ca, .5f + .38f * sa)
            }
        }
        Glyph.Upload -> {
            line(.5f, .16f, .5f, .62f)
            drawPath(path { moveTo(x(.3f), y(.34f)); lineTo(x(.5f), y(.14f)); lineTo(x(.7f), y(.34f)) }, c, style = stroke)
            drawPath(path { moveTo(x(.16f), y(.62f)); lineTo(x(.16f), y(.84f)); lineTo(x(.84f), y(.84f)); lineTo(x(.84f), y(.62f)) }, c, style = stroke)
        }
        Glyph.Lock -> {
            drawRoundRect(c, Offset(x(.2f), y(.44f)), Size(w * .6f, h * .42f), CornerRadius(w * .08f), style = stroke)
            drawArc(c, 180f, 180f, false, topLeft = Offset(x(.32f), y(.16f)), size = Size(w * .36f, h * .5f), style = stroke)
        }
        Glyph.Globe -> {
            drawCircle(c, radius = w * .36f, center = Offset(x(.5f), y(.5f)), style = stroke)
            drawOval(c, Offset(x(.34f), y(.14f)), Size(w * .32f, h * .72f), style = stroke)
            line(.14f, .5f, .86f, .5f)
        }
        Glyph.Fire -> drawPath(path {
            moveTo(x(.5f), y(.1f))
            cubicTo(x(.62f), y(.3f), x(.82f), y(.42f), x(.8f), y(.62f))
            cubicTo(x(.78f), y(.82f), x(.64f), y(.9f), x(.5f), y(.9f))
            cubicTo(x(.32f), y(.9f), x(.2f), y(.78f), x(.2f), y(.62f))
            cubicTo(x(.2f), y(.46f), x(.32f), y(.38f), x(.38f), y(.3f))
            cubicTo(x(.42f), y(.42f), x(.48f), y(.46f), x(.52f), y(.44f))
            cubicTo(x(.46f), y(.32f), x(.46f), y(.2f), x(.5f), y(.1f))
            close()
        }, c, style = stroke)
        Glyph.Music -> {
            drawCircle(c, radius = w * .12f, center = Offset(x(.32f), y(.74f)), style = stroke)
            drawCircle(c, radius = w * .12f, center = Offset(x(.74f), y(.66f)), style = stroke)
            line(.44f, .74f, .44f, .2f); line(.86f, .66f, .86f, .14f); line(.44f, .2f, .86f, .14f)
        }
    }
}

/** A round touch target holding one icon, with an optional count badge. */
@Composable
fun IconButton(g: Glyph, onClick: () -> Unit, tint: Color = Colors.text, size: Dp = 44.dp, badge: Int = 0, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(g, tint, size * 0.5f)
        if (badge > 0) Badge(badge, Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp))
    }
}

@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape).background(Colors.red).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 99) "99+" else "$count", style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.Bold))
    }
}

/** The top of a screen: a big title on a tab, a back arrow and title on a pushed screen. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null, wordmark: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).background(Colors.bg).padding(horizontal = if (onBack != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(Glyph.Back, onBack)
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp)) {
            if (wordmark) Wordmark(title, 120.dp)
            else Text(title, style = if (onBack != null) Type.h2 else Type.h1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Type.tiny, maxLines = 1)
        }
        actions()
    }
}

/** The name as the studio's song list writes it. */
@Composable
fun Wordmark(name: String, width: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(org.paw.app.R.drawable.deivox_wordmark), contentDescription = name,
        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth, modifier = Modifier.width(width),
    )
}

private val PillShape = RoundedCornerShape(50)

/** The main button on a screen: a filled pill. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Colors.accent, icon: Glyph? = null) {
    Row(
        modifier.heightIn(min = 46.dp).clip(PillShape).background(if (enabled) color else Colors.raised)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (enabled) Colors.ink else Colors.dim
        if (icon != null) { Icon(icon, ink, 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, style = Type.title.copy(color = ink), maxLines = 1)
    }
}

/** A quieter pill: a tone lighter than what it stands on. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Colors.text, icon: Glyph? = null) {
    Row(
        modifier.heightIn(min = 46.dp).clip(PillShape).background(if (!enabled || color == Colors.text || color == Colors.dim) Colors.up else color.copy(alpha = 0.18f).compositeOver(Colors.raised))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (enabled) color else Colors.dim
        if (icon != null) { Icon(icon, ink, 16.dp); Spacer(Modifier.width(6.dp)) }
        Text(text, style = Type.title.copy(color = ink, fontSize = 14.sp), maxLines = 1)
    }
}

/** A row of filter chips that scrolls sideways when it doesn't fit. */
@Composable
fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.height(40.dp).clip(PillShape).background(if (on) Colors.text else Colors.raised)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = Type.title.copy(fontSize = 13.sp, color = if (on) Colors.ink else Colors.text))
            }
        }
    }
}

/** Underlined tabs inside a page, the way a profile splits songs, crews and collabs. */
@Composable
fun PageTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Column(Modifier.weight(1f).clickable { onSelect(i) }.padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = Type.title.copy(color = if (on) Colors.text else Colors.dim))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(0.5f).height(3.dp).clip(PillShape).background(if (on) Colors.accent else Color.Transparent))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
}

private val CoverPalette = listOf(
    Color(0xFF7C5CFF) to Color(0xFFFF5C8A),
    Color(0xFFFF7A45) to Color(0xFFFFC145),
    Color(0xFF1FB7A6) to Color(0xFF3A6BFF),
    Color(0xFFE5484D) to Color(0xFF7A1FA2),
    Color(0xFF2E7D32) to Color(0xFF9BE15D),
    Color(0xFF3A3F8F) to Color(0xFF00C2FF),
    Color(0xFFB0306F) to Color(0xFFFF8A65),
    Color(0xFF455A64) to Color(0xFFA496FF),
)

fun coverColors(seed: String) = CoverPalette[Math.floorMod(seed.hashCode(), CoverPalette.size)]

/** A song's cover: a steady gradient per song with a few wave bars, since songs carry no art yet. */
@Composable
fun Cover(seed: String, side: Dp, corner: Dp = 12.dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val (a, b) = coverColors(seed)
    Box(
        modifier.size(side).clip(RoundedCornerShape(corner)).background(Brush.linearGradient(listOf(a, b))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val bars = 9
            val bw = size.width / (bars * 2f + 1f)
            val h = seed.hashCode()
            for (i in 0 until bars) {
                val f = 0.25f + 0.5f * (((h shr (i * 3)) and 7) / 7f)
                val bh = size.height * 0.45f * f
                drawRoundRect(
                    Color.White.copy(alpha = 0.22f),
                    Offset(bw * (1 + i * 2), size.height * 0.62f - bh / 2),
                    Size(bw, bh),
                    CornerRadius(bw / 2),
                )
            }
        }
        content()
    }
}

/** A round avatar: the first letter on a steady colour per handle. */
@Composable
fun Face(person: Person, size: Dp = 40.dp, onClick: (() -> Unit)? = null, ring: Color? = null) {
    val (a, b) = coverColors(person.handle)
    val letter = person.label.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(a, b)))
            .then(if (ring != null) Modifier.border(3.dp, ring, CircleShape) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = Type.h2.copy(color = Color.White, fontSize = (size.value * 0.42f).sp))
    }
}

/** A room's badge: a lock, a globe or a group on its colour. */
@Composable
fun RoomFace(kind: String, seed: String, size: Dp = 44.dp) {
    val (a, b) = coverColors(seed)
    Box(Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
        Icon(when (kind) { "public" -> Glyph.Globe; "crew" -> Glyph.Group; else -> Glyph.Lock }, Color.White, size * 0.5f)
    }
}

/** A number over its label, for a profile's stats. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Type.stat)
        Text(label, style = Type.tiny)
    }
}

/** Nothing here yet: an icon, a line, and what to do about it. */
@Composable
fun Empty(g: Glyph, title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(g, Colors.dim, 30.dp) }
        Spacer(Modifier.height(14.dp))
        Text(title, style = Type.h2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = Type.small, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            PrimaryButton(action, onAction)
        }
    }
}

/** The typing bar along the bottom of a chat or comments. */
@Composable
fun InputBar(value: String, onValueChange: (String) -> Unit, placeholder: String, onSend: () -> Unit, enabled: Boolean = true, maxLength: Int = 2000) {
    Row(
        Modifier.fillMaxWidth().background(Colors.bg).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).heightIn(min = 44.dp, max = 140.dp).clip(RoundedCornerShape(22.dp)).background(Colors.raised)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim))
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(maxLength)) },
                enabled = enabled,
                textStyle = Type.body,
                cursorBrush = SolidColor(Colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.width(8.dp))
        val ready = enabled && value.isNotBlank()
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (ready) Colors.accent else Colors.raised).clickable(enabled = ready, onClick = onSend),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyph.Send, if (ready) Colors.ink else Colors.dim, 20.dp) }
    }
}

/** A single-line text box in the social style. */
@Composable
fun Input(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, maxLength: Int = 60, lead: Glyph? = null) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Colors.raised)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null) { Icon(lead, Colors.dim, 18.dp); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim))
            BasicTextField(
                value = value,
                onValueChange = { onValueChange(it.take(maxLength)) },
                singleLine = true,
                textStyle = Type.body,
                cursorBrush = SolidColor(Colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** A labeled box for forms. */
@Composable
fun LabeledInput(label: String, value: String, onValueChange: (String) -> Unit, placeholder: String = "", maxLength: Int = 60, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.small.copy(color = Colors.text))
        Input(value, onValueChange, placeholder, maxLength = maxLength)
        if (hint != null) Text(hint, style = Type.tiny)
    }
}

/** A tappable settings or menu row. */
@Composable
fun MenuRow(text: String, g: Glyph? = null, detail: String? = null, color: Color = Colors.text, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (g != null) { Icon(g, color, 20.dp); Spacer(Modifier.width(14.dp)) }
        Text(text, style = Type.body.copy(color = color), modifier = Modifier.weight(1f))
        if (detail != null) Text(detail, style = Type.small)
    }
}

/** A section heading inside a scrolling page. */
@Composable
fun Section(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Type.h2, modifier = Modifier.weight(1f))
        if (action != null) Text(action, style = Type.title.copy(color = Colors.accent), modifier = Modifier.clip(PillShape).clickable(onClick = onAction).padding(8.dp))
    }
}

fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
    val s = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "now"
        s < 3600 -> "${s / 60}m"
        s < 86_400 -> "${s / 3600}h"
        s < 7 * 86_400 -> "${s / 86_400}d"
        else -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(at))
    }
}

fun compact(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1e6)
    n >= 10_000 -> "${n / 1000}K"
    n >= 1000 -> "%.1fK".format(n / 1e3)
    else -> "$n"
}

/** A ⋯ button that opens a short menu. Items whose label starts with "!" show in red. */
@Composable
fun MoreMenu(items: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Glyph.More, { open = true })
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Colors.raised) {
            for ((label, action) in items) {
                val danger = label.startsWith("!")
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label.removePrefix("!"), style = Type.body.copy(color = if (danger) Colors.red else Colors.text)) },
                    onClick = { open = false; action() },
                )
            }
        }
    }
}


/** A password box: dots by default, with Show to check what you typed. */
@Composable
fun PasswordInput(label: String, value: String, onValueChange: (String) -> Unit, placeholder: String = "", hint: String? = null) {
    var shown by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.small.copy(color = Colors.text))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Colors.raised)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim))
                BasicTextField(
                    value = value,
                    onValueChange = { onValueChange(it.take(128)) },
                    singleLine = true,
                    textStyle = Type.body,
                    cursorBrush = SolidColor(Colors.accent),
                    visualTransformation = if (shown) androidx.compose.ui.text.input.VisualTransformation.None
                    else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                        autoCorrectEnabled = false,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                if (shown) "Hide" else "Show",
                style = Type.title.copy(color = Colors.accent, fontSize = 13.sp),
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { shown = !shown }.padding(10.dp),
            )
        }
        if (hint != null) Text(hint, style = Type.tiny)
    }
}
