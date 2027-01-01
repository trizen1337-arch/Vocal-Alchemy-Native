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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors

// The social side's look, on the studio's palette and lettering: surfaces told
// apart by lightness, violet for what you do, gold for what is won.

object Type {
    val h1 = BodyStyle.copy(color = Colors.text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
    val h2 = BodyStyle.copy(color = Colors.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
    val title = BodyStyle.copy(color = Colors.text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val body = BodyStyle.copy(color = Colors.text, fontSize = 15.sp, lineHeight = 21.sp)
    val small = BodyStyle.copy(color = Colors.dim, fontSize = 13.sp, lineHeight = 18.sp)
    val tiny = BodyStyle.copy(color = Colors.dim, fontSize = 11.5.sp, lineHeight = 15.sp)
    val stat = BodyStyle.copy(color = Colors.text, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
}

/** What is won, featured or ranked. */
val Gold = Brush.horizontalGradient(listOf(Color(0xFFF6D88C), Colors.warn, Color(0xFFDDA13E)))
val PillShape = RoundedCornerShape(50)
/** The bands over a card: working together, against each other, or a picture. */
val FeatColor = Color(0xFF3FC48F)
val BattleColor = Color(0xFFF0474E)
val PhotoColor = Color(0xFFFF9A4D)

@Composable
fun Icon(g: Glyph, tint: Color = Colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            if (g.filled) drawPath(g.path, tint, style = Fill)
            drawPath(g.path, tint, style = Stroke(if (g.filled) 1f else 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A round touch target holding one icon, with a count or a dot when something waits. */
@Composable
fun IconButton(g: Glyph, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Colors.text, size: Dp = 44.dp, icon: Dp = size * 0.5f, back: Color? = null, badge: Int = 0, enabled: Boolean = true) {
    Box(
        modifier.size(size).clip(CircleShape).then(if (back != null) Modifier.background(back) else Modifier).clickable(enabled = enabled, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(g, if (enabled) tint else Colors.dim, icon)
        if (badge > 0) Badge(badge, Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 3.dp))
    }
}

@Composable
fun Badge(count: Int, modifier: Modifier = Modifier, color: Color = Colors.red) {
    Box(modifier.heightIn(min = 18.dp).widthIn(min = 18.dp).clip(PillShape).background(color).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(if (count > 99) "99+" else "$count", style = Type.tiny.copy(color = if (color == Colors.red) Color.White else Colors.ink, fontWeight = FontWeight.Bold))
    }
}

/** The top of a pushed screen: a way back, what this is, and what can be done here. */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, subtitle: String? = null, back: Color = Colors.bg, close: Boolean = false, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().background(back).heightIn(min = 56.dp).padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(if (close) Glyph.Close else Glyph.Back, "Back", onBack)
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 6.dp else 0.dp)) {
            Text(title, style = Type.h2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** A whole pushed screen: its bar on top and [content] under it, clear of the phone's bars and the keyboard. */
@Composable
fun Page(title: String, session: SocialSession, subtitle: String? = null, close: Boolean = false, clear: Boolean = false, root: Boolean = false, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    // [clear] lets what is behind the page show through its top; [root] is a tab, with nothing to go back to.
    val back = if (clear) Color.Transparent else Colors.bg
    Column(Modifier.fillMaxSize().background(back).safeDrawingPadding()) {
        TopBar(title, if (root) null else ({ session.back(); Unit }), subtitle = subtitle, close = close, actions = actions, back = back)
        content()
    }
}

/** The name as the studio's song list writes it. */
@Composable
fun Wordmark(width: Dp) {
    androidx.compose.foundation.Image(
        painterResource(org.paw.app.R.drawable.deivox_wordmark), contentDescription = "Deivox", contentScale = ContentScale.FillWidth, modifier = Modifier.width(width),
    )
}

enum class Look { Main, Fame, Quiet, Danger }

/** A pill to press: violet for the main thing on a screen, gold for judging and fame, or quiet. */
@Composable
fun Push(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, look: Look = Look.Main, enabled: Boolean = true, icon: Glyph? = null, height: Dp = 48.dp) {
    val fill = when {
        !enabled -> SolidColor(Colors.raised)
        look == Look.Main -> SolidColor(Colors.accent)
        look == Look.Fame -> Gold
        look == Look.Danger -> SolidColor(Colors.red.copy(alpha = 0.2f).compositeOver(Colors.raised))
        else -> SolidColor(Colors.up)
    }
    val ink = when {
        !enabled -> Colors.dim
        look == Look.Quiet -> Colors.text
        look == Look.Danger -> Color(0xFFFF8A8F)
        else -> Colors.ink
    }
    Row(
        modifier.heightIn(min = height).clip(PillShape).background(fill).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (height < 44.dp) 14.dp else 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, ink, if (height < 44.dp) 15.dp else 18.dp); Spacer(Modifier.width(7.dp)) }
        Text(text, style = Type.title.copy(color = ink, fontSize = if (height < 44.dp) 13.sp else 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Words that are pressed, with nothing behind them. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Colors.accent) {
    Text(text, style = Type.title.copy(color = color, fontSize = 14.sp), modifier = modifier.clip(PillShape).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp))
}

/** Filter chips that scroll sideways when they don't fit. */
@Composable
fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, inset: Dp = 16.dp) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(Modifier.height(40.dp).clip(PillShape).background(if (on) Colors.text else Colors.raised).clickable { onSelect(i) }.padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
                Text(label, style = Type.title.copy(fontSize = 13.sp, color = if (on) Colors.ink else Colors.text), maxLines = 1)
            }
        }
    }
}

/** Underlined tabs across the top of a screen; more than four scroll. */
@Composable
fun Tabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, dots: Set<Int> = emptySet(), back: Color = Colors.bg, color: Color = Colors.accent) {
    val scrolls = options.size > 4
    val scroll = rememberScrollState()
    val starts = remember { mutableStateMapOf<Int, Float>() }
    // The chosen one is in sight, with a bit of the one before it.
    LaunchedEffect(selected, starts[selected]) { starts[selected]?.let { scroll.animateScrollTo((it - 160).toInt().coerceAtLeast(0)) } }
    Row(modifier.fillMaxWidth().background(back).then(if (scrolls) Modifier.horizontalScroll(scroll).padding(horizontal = 6.dp) else Modifier)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                (if (scrolls) Modifier.onGloballyPositioned { if (starts[i] == null) starts[i] = it.positionInParent().x } else Modifier.weight(1f)).clickable { onSelect(i) }, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.height(42.dp).padding(horizontal = if (scrolls) 10.dp else 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = Type.title.copy(color = if (on) Colors.text else Colors.dim, fontSize = 14.5.sp), maxLines = 1)
                    if (i in dots) { Spacer(Modifier.width(5.dp)); Box(Modifier.size(7.dp).clip(CircleShape).background(Colors.red)) }
                }
                Box(Modifier.height(2.dp).width(if (on) 26.dp else 0.dp).clip(PillShape).background(color))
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

/** Someone's picture, or their first letter on a colour of their own, with a green dot while they are around. */
@Composable
fun Face(person: Person, size: Dp = 44.dp, modifier: Modifier = Modifier, ring: Color? = null, plain: Boolean = false, onClick: (() -> Unit)? = null) {
    // A member's has a gold ring. [plain] leaves that away, where gold says who won.
    val member = person.member && !plain
    val t = person.title.takeUnless { plain }
    val large = size >= LETTERED
    val (a, b) = coverColors(person.handle)
    Box(modifier.size(size)) {
        Picture(
            person.avatar,
            Modifier.fillMaxSize().then(if (member) Modifier.memberRing(person.handle, size, wave = !(large && t?.yearly == true)) else if (t != null) (if (large) Modifier else Modifier.titleRim(t.rim, size)) else if (ring != null) Modifier.border(3.dp, ring, CircleShape).padding(4.5.dp) else Modifier).clip(CircleShape).background(Brush.linearGradient(listOf(a, b)))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Text(person.label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", style = Type.h2.copy(color = Color.White, fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp), modifier = Modifier.align(Alignment.Center))
        }
        if (t != null) Worn(t, size)
        if (person.online) {
            val dot = (size * 0.28f).coerceIn(11.dp, 22.dp)
            val edge = size * 0.03f
            // A ribbon or a ring has the place below: then it is at the top, or outside the ring.
            val at = if (t == null || !large) Modifier.align(Alignment.BottomEnd).padding(end = edge, bottom = edge) else if (t.yearly) Modifier.align(Alignment.TopEnd).offset(x = size * 0.19f, y = size * 0.58f) else Modifier.align(Alignment.TopEnd).padding(end = edge, top = edge)
            Box(at.size(dot).clip(CircleShape).background(Colors.bg).padding(2.dp).clip(CircleShape).background(Colors.green))
        }
    }
}

/** A member's sound wave, from their handle: the same everywhere, and nobody else's. The website draws it alike (look.js). */
internal fun halo(handle: String, n: Int = 60): List<Double> {
    var h = 2166136261L.toInt()
    for (c in handle.lowercase()) h = (h xor c.code) * 16777619
    fun r(): Double { h = h xor (h shl 13); h = h xor (h ushr 17); h = h xor (h shl 5); return (h.toLong() and 0xFFFFFFFFL) / 4294967296.0 }
    repeat(4) { r() }
    val (a, b, c) = Triple(2 + (r() * 3).toInt(), 5 + (r() * 4).toInt(), 11 + (r() * 5).toInt())
    val (p, q, s) = Triple(r() * 6.283, r() * 6.283, r() * 6.283)
    return List(n) { i ->
        val t = i.toDouble() / n * 2 * Math.PI
        (0.46 + 0.24 * sin(a * t + p) + 0.2 * sin(b * t + q) + 0.16 * sin(c * t + s) + 0.14 * (r() - 0.5)).coerceIn(0.12, 1.0)
    }
}

/** Polished gold, once around: where the light falls on it. */
private val POLISH = arrayOf(
    0f to Color(0xFFF6D88C), 0.13f to Color(0xFFFFF6D6), 0.28f to Color(0xFFDEA03A), 0.45f to Color(0xFF966016), 0.6f to Color(0xFFEDBB5F), 0.7f to Color(0xFFFFF0C4), 0.84f to Color(0xFFC48628), 1f to Color(0xFFF6D88C),
)
private fun gold(t: Float): Color {
    val i = POLISH.indexOfFirst { it.first >= t }.coerceAtLeast(1)
    val (from, to) = POLISH[i - 1] to POLISH[i]
    return lerp(from.second, to.second, (t - from.first) / (to.first - from.first))
}

/** The ring, and around a large picture the wave, which stands out over the picture's own space. */
private fun Modifier.memberRing(handle: String, size: Dp, wave: Boolean = true): Modifier {
    val rim = (size * 0.034f).coerceAtLeast(1.6.dp)
    val off = (size * 0.022f).coerceAtLeast(1.dp)
    return drawWithCache {
        val w = this.size.minDimension
        val mid = Offset(this.size.width / 2, this.size.height / 2)
        val metal = Brush.sweepGradient(*POLISH, center = mid)
        val bars = if (size >= 72.dp && wave) halo(handle) else emptyList()
        val from = w * (0.5f + 0.028f)
        val wide = (2 * Math.PI * from / 60).toFloat() * 0.62f
        onDrawBehind {
            // A sweep starts on the right; the light is meant from the top.
            rotate(-90f, mid) { drawCircle(metal, w / 2, mid) }
            drawCircle(Colors.bg, w / 2 - rim.toPx(), mid)
            bars.forEachIndexed { i, v ->
                val t = i.toFloat() / bars.size
                val way = Offset(sin(t * 2 * Math.PI).toFloat(), -cos(t * 2 * Math.PI).toFloat())
                drawLine(gold(t), mid + way * from, mid + way * (from + v.toFloat() * (0.14f - 0.028f) * w), wide, StrokeCap.Round)
            }
        }
    }.padding(rim + off)
}

/** Several faces over each other's edges, with how many more there are. */
@Composable
fun Faces(people: List<Person>, size: Dp = 40.dp, most: Int = 2) {
    val step = size * 0.62f
    Box(Modifier.width(size + step * (minOf(people.size, most) - 1).coerceAtLeast(0)).height(size)) {
        people.take(most).forEachIndexed { i, p -> Face(p, size, Modifier.offset(x = step * i), ring = null) }
        if (people.size > most) {
            Box(Modifier.align(Alignment.Center).size(size * 0.5f).clip(CircleShape).background(Colors.warn), contentAlignment = Alignment.Center) {
                Text("+${people.size - most}", style = Type.tiny.copy(color = Colors.ink, fontWeight = FontWeight.Bold))
            }
        }
    }
}

/** A square for a crew or a room: its picture or its first letters. */
@Composable
fun Emblem(picture: String?, name: String, size: Dp = 48.dp, modifier: Modifier = Modifier, hiring: Boolean = false, glyph: Glyph? = null, round: Boolean = true) {
    val (a, b) = coverColors(name)
    val shape = if (round) CircleShape else RoundedCornerShape(size * 0.24f)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Picture(
            picture,
            Modifier.fillMaxSize().then(if (hiring) Modifier.border(size * 0.055f, HiringColor, shape).padding(size * 0.055f) else Modifier).clip(shape).background(Brush.linearGradient(listOf(a, b))),
        ) {
            if (glyph != null) Icon(glyph, Color.White, size * 0.46f, Modifier.align(Alignment.Center))
            else Text(
                name.split(' ', '-', '_').filter { it.isNotBlank() }.take(2).mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() } }.joinToString("").uppercase().ifEmpty { "?" },
                style = Type.h2.copy(color = Color.White, fontSize = (size.value * 0.34f).sp, lineHeight = (size.value * 0.42f).sp), modifier = Modifier.align(Alignment.Center),
            )
        }
        if (hiring && size >= 64.dp) {
            Text("Hiring", style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.Bold), modifier = Modifier.align(Alignment.BottomCenter).clip(PillShape).background(HiringColor).padding(horizontal = 9.dp, vertical = 2.dp))
        }
    }
}
val HiringColor = Color(0xFF9B4DFF)

/** Someone's name with the tick of a verified artist. */
@Composable
fun Name(person: Person, modifier: Modifier = Modifier, style: TextStyle = Type.title) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(person.label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (person.verified) { Spacer(Modifier.width(4.dp)); Tick((style.fontSize.value * 1.05f).dp) }
    }
}

@Composable
fun Tick(size: Dp = 16.dp) = Canvas(Modifier.size(size).semantics { contentDescription = "Verified" }) {
    scale(this.size.width / 24f, pivot = Offset.Zero) {
        drawPath(Glyph.Verified.path, Colors.on, style = Fill)
        drawPath(Glyph.Check.path, Colors.bg, style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round), alpha = 0f)
        // The tick inside the badge, cut out of it.
        val p = androidx.compose.ui.graphics.Path().apply { moveTo(8.2f, 12.2f); lineTo(11f, 15f); lineTo(16f, 9.6f) }
        drawPath(p, Colors.bg, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A small pill: "Pushed", "Host", "Hiring". */
@Composable
fun Tag(text: String, color: Color, icon: Glyph? = null, modifier: Modifier = Modifier) {
    Row(modifier.clip(PillShape).background(color.copy(alpha = 0.18f)).padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, color, 12.dp); Spacer(Modifier.width(4.dp)) }
        Text(text, style = Type.tiny.copy(color = color, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** A gold badge over a cover. */
@Composable
fun FameTag(text: String, icon: Glyph) {
    Row(Modifier.clip(PillShape).background(Gold).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, Colors.ink, 13.dp)
        Spacer(Modifier.width(5.dp))
        Text(text, style = Type.tiny.copy(color = Colors.ink, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

/** A number and what it counts, in the row of tiles on a profile or a crew. */
@Composable
fun Tile(value: String, label: String, icon: Glyph, color: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, top: (@Composable () -> Unit)? = null) {
    Column(
        modifier.width(84.dp).height(88.dp).clip(RoundedCornerShape(14.dp)).background(Colors.raised).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) { if (top != null) top() else Icon(icon, color, 22.dp) }
        Spacer(Modifier.height(5.dp))
        Text(value, style = Type.title.copy(fontSize = 14.sp, lineHeight = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(label, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
fun Tiles(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** Nothing here yet: what belongs here, and how to make it so. */
@Composable
fun Empty(g: Glyph, title: String, body: String, action: String? = null, look: Look = Look.Main, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(g, Colors.accent, 28.dp) }
        Spacer(Modifier.height(14.dp))
        Text(title, style = Type.h2, textAlign = TextAlign.Center)
        Spacer(Modifier.height(5.dp))
        Text(body, style = Type.small.copy(fontSize = 14.sp, lineHeight = 20.sp), textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(18.dp)); Push(action, onAction, look = look) }
    }
}

/** Shapes where the list will be, while it is fetched. */
@Composable
fun Waiting(rows: Int = 5, big: Boolean = false) {
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Loading" }) {
        repeat(if (big) 1 else rows) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(Colors.panel))
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.width((130 + 23 * (it % 3)).dp).height(12.dp).clip(PillShape).background(Colors.panel))
                    Box(Modifier.width((80 + 17 * (it % 4)).dp).height(10.dp).clip(PillShape).background(Colors.panel))
                }
            }
            if (big) Box(Modifier.fillMaxWidth().height(340.dp).background(Colors.panel))
        }
    }
}

/** What [load] brought, or the waiting shapes, or why it isn't there with a way to try again. */
@Composable
fun <T : Any> Ready(load: Load<T>, big: Boolean = false, content: @Composable (T) -> Unit) {
    val v = load.value
    if (v != null) content(v)
    else if (load.failed != null && !load.busy) Empty(Glyph.Refresh, "Didn't load", load.failed ?: "", "Try again", Look.Quiet) { load.again() }
    else Waiting(big = big)
}

/** Text the way people write it: #tags and @handles lead where they say. */
@Composable
fun Words(text: String, session: SocialSession, modifier: Modifier = Modifier, style: TextStyle = Type.body, maxLines: Int = Int.MAX_VALUE, onOverflow: (Boolean) -> Unit = {}) {
    val link = TextLinkStyles(SpanStyle(color = Colors.on))
    Text(
        remember(text) {
            buildAnnotatedString {
                var at = 0
                for (m in Marks.findAll(text)) {
                    append(text.substring(at, m.range.first))
                    val word = m.value
                    withLink(LinkAnnotation.Clickable(word, link) {
                        if (word[0] == '#') session.open(Route.TagPage(word.drop(1).lowercase())) else session.open(Route.ProfilePage(word.drop(1).lowercase()))
                    }) { append(word) }
                    at = m.range.last + 1
                }
                append(text.substring(at))
            }
        },
        style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier, onTextLayout = { onOverflow(it.hasVisualOverflow) },
    )
}
private val Marks = Regex("(?<![A-Za-z0-9_])(#[\\p{L}\\p{N}_]{2,40}|@[a-zA-Z0-9_]{3,20})")

// Boxes to type in -----------------------------------------------------------

/** Where something is typed: one line, or [lines] of them and more as it grows. */
@Composable
fun Input(
    value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, maxLength: Int = 60, lead: Glyph? = null, lines: Int = 1, back: Color = Colors.raised,
    type: KeyboardType = KeyboardType.Text, capitals: Boolean = false, onDone: (() -> Unit)? = null, trail: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(back).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = if (lines > 1) Alignment.Top else Alignment.CenterVertically,
    ) {
        if (lead != null) { Icon(lead, Colors.dim, 18.dp); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f).padding(vertical = 13.dp)) {
            if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim), maxLines = if (lines > 1) 4 else 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = { onValueChange(it.take(maxLength)) }, singleLine = lines == 1, minLines = lines, textStyle = Type.body, cursorBrush = SolidColor(Colors.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = if (capitals || lines > 1) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = type,
                    imeAction = if (lines > 1) ImeAction.Default else if (onDone != null) ImeAction.Go else ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onGo = { onDone?.invoke() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        trail()
    }
}

/** An input under its name. */
@Composable
fun Labeled(
    label: String, value: String, onValueChange: (String) -> Unit, placeholder: String = "", maxLength: Int = 60, hint: String? = null, lines: Int = 1, type: KeyboardType = KeyboardType.Text, capitals: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
        Input(value, onValueChange, placeholder, maxLength = maxLength, lines = lines, type = type, capitals = capitals)
        if (hint != null) Text(hint, style = Type.tiny)
    }
}

/** A password box: dots, with Show to check what was typed. */
@Composable
fun PasswordInput(label: String, value: String, onValueChange: (String) -> Unit, placeholder: String = "", hint: String? = null, onDone: (() -> Unit)? = null) {
    var shown by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Colors.raised).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim))
                BasicTextField(
                    value = value, onValueChange = { onValueChange(it.take(128)) }, singleLine = true, textStyle = Type.body, cursorBrush = SolidColor(Colors.accent),
                    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = if (onDone != null) ImeAction.Go else ImeAction.Done),
                    keyboardActions = KeyboardActions(onGo = { onDone?.invoke() }),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                )
            }
            TextAction(if (shown) "Hide" else "Show", { shown = !shown })
        }
        if (hint != null) Text(hint, style = Type.tiny)
    }
}

/** The typing bar along the bottom of a chat or comments. */
@Composable
fun InputBar(value: String, onValueChange: (String) -> Unit, placeholder: String, onSend: () -> Unit, enabled: Boolean = true, maxLength: Int = 2000, ready: Boolean = value.isNotBlank(), lead: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
        lead()
        Box(Modifier.weight(1f).heightIn(min = 44.dp, max = 140.dp).clip(RoundedCornerShape(22.dp)).background(Colors.raised).padding(horizontal = 16.dp, vertical = 11.dp)) {
            if (value.isEmpty()) Text(placeholder, style = Type.body.copy(color = Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = { onValueChange(it.take(maxLength)) }, enabled = enabled, textStyle = Type.body, cursorBrush = SolidColor(Colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        Spacer(Modifier.width(8.dp))
        val go = enabled && ready
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (go) Colors.accent else Colors.raised).clickable(enabled = go, onClick = onSend).semantics { contentDescription = "Send" }, contentAlignment = Alignment.Center) {
            Icon(Glyph.Send, if (go) Colors.ink else Colors.dim, 20.dp)
        }
    }
}

// Rows and sections ----------------------------------------------------------

/** A row that leads somewhere or switches something. */
@Composable
fun MenuRow(text: String, g: Glyph? = null, detail: String? = null, about: String? = null, color: Color = Colors.text, tint: Color = if (color == Colors.text) Colors.accent else color, arrow: Boolean = false, trail: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (g != null) { Icon(g, tint, 21.dp); Spacer(Modifier.width(15.dp)) }
        Column(Modifier.weight(1f)) {
            Text(text, style = Type.title.copy(color = color, fontWeight = FontWeight.Medium))
            if (about != null) Text(about, style = Type.small)
        }
        if (detail != null) { Spacer(Modifier.width(10.dp)); Text(detail, style = Type.small) }
        trail()
        if (arrow) { Spacer(Modifier.width(6.dp)); Icon(Glyph.Right, Colors.dim, 18.dp) }
    }
}

/** On or off, and what it does. */
@Composable
fun SwitchRow(text: String, on: Boolean, about: String? = null, g: Glyph? = null, onChange: (Boolean) -> Unit) {
    MenuRow(text, g, about = about, trail = { Spacer(Modifier.width(12.dp)); Switch(on) }) { onChange(!on) }
}

@Composable
fun Switch(on: Boolean) {
    Box(Modifier.width(46.dp).height(27.dp).clip(PillShape).background(if (on) Colors.on else Colors.up).padding(3.dp)) {
        Box(Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).size(21.dp).clip(CircleShape).background(if (on) Colors.ink else Colors.dim))
    }
}

/** A heading inside a scrolling page, with where more of it is. */
@Composable
fun Section(text: String, action: String? = null, icon: Glyph? = null, tint: Color = Colors.warn, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, tint, 20.dp); Spacer(Modifier.width(9.dp)) }
        Text(text, style = Type.h2, modifier = Modifier.weight(1f))
        if (action != null) TextAction(action, onAction)
    }
}

/** A card for something that stands on its own on a page. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, back: Color = Colors.panel, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(org.paw.app.ui.CardShape).background(back).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
    )
}

/** A thin bar for how far something is. */
@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier, color: Color = Colors.accent, height: Dp = 5.dp, back: Color = Colors.up) {
    Box(modifier.fillMaxWidth().height(height).clip(PillShape).background(back)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).clip(PillShape).background(color))
    }
}

/** A ⋮ that opens a short menu. Items that start with "!" are red. */
@Composable
fun MoreMenu(items: List<Pair<String, () -> Unit>>, glyph: Glyph = Glyph.More, tint: Color = Colors.text, size: Dp = 44.dp, back: Color? = null) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(glyph, "More", { open = true }, tint = tint, size = size, icon = 21.dp, back = back)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Colors.raised, shape = RoundedCornerShape(16.dp)) {
            for ((label, action) in items) {
                val danger = label.startsWith("!")
                DropdownMenuItem(
                    text = { Text(label.removePrefix("!"), style = Type.title.copy(fontWeight = FontWeight.Medium, color = if (danger) Color(0xFFFF8A8F) else Colors.text)) },
                    onClick = { open = false; action() },
                )
            }
        }
    }
}

// Sheets ---------------------------------------------------------------------

/** What a sheet holds: its name, and then its content. */
@Composable
fun SheetBody(title: String?, about: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        if (title != null) Text(title, style = Type.h2, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = if (about != null) 4.dp else 10.dp))
        if (about != null) Text(about, style = Type.small.copy(fontSize = 14.sp, lineHeight = 20.sp), modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
        content()
    }
}

/** Asks before something that can't be taken back. */
fun SocialSession.ask(title: String, about: String, yes: String, danger: Boolean = true, onYes: () -> Unit) = show { close ->
    SheetBody(title, about) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Push(yes, { close(); onYes() }, Modifier.fillMaxWidth(), look = if (danger) Look.Danger else Look.Main)
            Push("Cancel", close, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

/** Asks for one line of text. */
fun SocialSession.askLine(title: String, label: String, start: String = "", yes: String = "Save", maxLength: Int = 60, lines: Int = 1, about: String? = null, onYes: (String) -> Unit) = show { close ->
    var text by remember { mutableStateOf(start) }
    SheetBody(title, about) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Input(text, { text = it }, label, maxLength = maxLength, lines = lines, capitals = true)
            Push(yes, { close(); onYes(text.trim()) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun BoxScope.Scrim(strong: Float = 0.75f) = Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 1f to Colors.bg.copy(alpha = strong))))

// Numbers and times ----------------------------------------------------------

fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
    val s = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "now"
        s < 3600 -> "${s / 60} min"
        s < 86_400 -> "${s / 3600} h"
        s < 7 * 86_400 -> "${s / 86_400} d"
        s < 330 * 86_400L -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(at))
        else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(at))
    }
}

/** How long is left until [at]: "2 d 4 h", "35 min". */
fun left(at: Long, now: Long = System.currentTimeMillis()): String {
    val m = ((at - now) / 60_000).coerceAtLeast(0)
    return when {
        m >= 2 * 1440 -> "${m / 1440} d ${m % 1440 / 60} h"
        m >= 60 -> "${m / 60} h ${m % 60} min"
        else -> "$m min"
    }
}

fun day(at: Long, pattern: String = "d MMM yyyy"): String = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(java.util.Date(at))

fun compact(n: Int): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1e6)
    n >= 100_000 -> "${n / 1000}K"
    n >= 10_000 -> "%.1fK".format(n / 1e3)
    else -> "%,d".format(n)
}

fun count(n: Int, one: String, many: String = one + "s"): String = if (n == 1) "1 $one" else "${compact(n)} $many"

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
