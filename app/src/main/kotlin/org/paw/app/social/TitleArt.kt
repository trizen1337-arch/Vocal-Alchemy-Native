package org.paw.app.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import org.json.JSONObject
import org.paw.app.ui.Colors
import org.paw.app.ui.Face as Onest

// A title around somebody's picture. Everything is said in parts of the
// picture's size, and the website draws it from the same numbers
// (web/public/js/title.js): a ribbon around the bottom from 72 dp up, a rim and
// a small badge below that, and a whole ring for what is given once a year.

/** One title, as the server describes it. */
data class Title(
    val id: String, val name: String, val kind: String, val color: Color, val icon: String, val what: String = "", val year: Int? = null, val enamel: Color? = null,
    /** On one's own list: its name when it is worn, how often it was won, and how far it still is. */
    val key: String = id, val family: String? = null, val times: Int = 1, val has: Int = 0, val needs: Int = 0,
) {
    val spoken: String get() = if (year == null) name else "$name $year"
    val golden: Boolean get() = kind == "week" || kind == "year" || kind == "nominee"
    val yearly: Boolean get() = kind == "year" || kind == "nominee"
    /** What a small picture's rim is painted in. */
    val rim: Color get() = if (golden) GOLD else color

    companion object {
        fun from(o: JSONObject?): Title? {
            val id = o?.str("id") ?: return null
            return Title(
                id, o.optString("name"), o.optString("kind"), hex(o.optString("color")) ?: GOLD, o.optString("icon"), o.optString("what"), o.optInt("year").takeIf { it > 0 }, hex(o.optString("enamel")),
                o.str("key") ?: id, o.str("family"), o.optInt("times", 1), o.optInt("has"), o.optInt("needs"),
            )
        }
        private fun hex(s: String): Color? = if (s.length != 7) null else s.drop(1).toLongOrNull(16)?.let { Color(0xFF000000 or it) }
    }
}

/** From this size up there is room for letters. */
internal val LETTERED = 72.dp
private const val R = 0.565f
private const val THICK = 0.175f
private const val LETTER = 0.118f
private const val LEAST = 0.07f
private const val GAP = 0.022f
private const val EASY = 165.0
private const val MOST = 210.0
private const val RING = 0.605f
private const val RINGTHICK = 0.19f
private const val CAP = 0.708f
private const val SPACE = 0.035
private const val ICON = 1.12
private const val AFTER = 0.34
private const val ENDS = 0.62
/** How wide each capital of Onest 800 is. In a table, so that every screen comes to the same ribbon. */
private val WIDE = mapOf(
    'A' to 0.725, 'B' to 0.684, 'C' to 0.718, 'D' to 0.734, 'E' to 0.625, 'F' to 0.605, 'G' to 0.736, 'H' to 0.748, 'I' to 0.304, 'J' to 0.593, 'K' to 0.688, 'L' to 0.6, 'M' to 0.914, 'N' to 0.775, 'O' to 0.777, 'P' to 0.661, 'Q' to 0.778,
    'R' to 0.7, 'S' to 0.662, 'T' to 0.603, 'U' to 0.741, 'V' to 0.725, 'W' to 1.011, 'X' to 0.694, 'Y' to 0.704, 'Z' to 0.624, '0' to 0.659, '1' to 0.399, '2' to 0.559, '3' to 0.617, '4' to 0.638, '5' to 0.614, '6' to 0.624, '7' to 0.514,
    '8' to 0.626, '9' to 0.622, ' ' to 0.286, '\'' to 0.255, '-' to 0.467, '&' to 0.731, '.' to 0.29,
)
private fun wide(c: Char) = (WIDE[c] ?: 0.7) + SPACE
private fun rad(d: Double) = d * PI / 180

/** Where the letters stand: how big, how far the ribbon reaches to each side, and every angle from the middle of the line. */
internal class Lettered(val size: Float, val half: Double, val mark: Double?, val letters: List<Pair<Char, Double>>)
internal fun lettered(name: String, r: Float = R, icon: Boolean = true, easy: Double = EASY, most: Double = MOST): Lettered {
    val text = name.uppercase(Locale.ROOT)
    val em = text.sumOf(::wide) - SPACE + if (icon) ICON + AFTER else 0.0
    val long = em + 2 * ENDS
    val size = min(LETTER.toDouble(), rad(easy) * r / long).coerceAtLeast(LEAST.toDouble())
    val fit = min(1.0, rad(most) * r / (long * size)) // past the most, letters move closer
    val k = size * fit / r
    var at = -em / 2 * k
    val mark = if (icon) at + ICON / 2 * k else null
    if (icon) at += (ICON + AFTER) * k
    return Lettered(size.toFloat(), long / 2 * k, mark, text.map { c -> val a = at + (wide(c) - SPACE) / 2 * k; at += wide(c) * k; c to a })
}

/** A point [a] around from the bottom, to the right, at [r]; and one from the top. */
private fun low(a: Double, r: Float) = Offset((r * sin(a)).toFloat(), (r * cos(a)).toFloat())
private fun top(a: Double, r: Float) = Offset((r * sin(a)).toFloat(), (-r * cos(a)).toFloat())
private fun n(x: Float) = String.format(Locale.ROOT, "%.4f", x)
private fun p(o: Offset) = "${n(o.x)} ${n(o.y)}"
private fun path(d: String): Path = PathParser().parsePathString(d).toPath()
/** A piece of a ring from [a] to [b], between two radii. */
private fun band(a: Double, b: Double, r0: Float, r1: Float): Path {
    val big = if (b - a > PI) 1 else 0
    return path("M${p(low(a, r1))}A${n(r1)} ${n(r1)} 0 $big 0 ${p(low(b, r1))}L${p(low(b, r0))}A${n(r0)} ${n(r0)} 0 $big 1 ${p(low(a, r0))}z")
}

private val GOLD = Color(0xFFE9BB68)
private val INK = Color(0xFF0B1020)
private val NIGHT = Color(0xFF141B31)
private val METAL = arrayOf(0f to Color(0xFFFFF0C4), 0.3f to Color(0xFFE9BB68), 0.52f to Color(0xFFC48628), 0.72f to Color(0xFFF6D88C), 1f to Color(0xFFDDA13E))
private fun metal(b: Rect) = Brush.linearGradient(*METAL, start = b.topLeft, end = b.bottomRight)
private fun around(r: Float) = Rect(-r, -r, r, r)
private class Paint(val fill: Color, val ink: Color, val edge: Color?, val back: Color)
private fun paint(t: Title) = if (t.kind == "unlock") Paint(NIGHT, t.color, t.color, lerp(NIGHT, t.color, 0.34f)) else Paint(t.color, INK, null, lerp(t.color, INK, 0.46f))

/** Draws with the middle of the picture at 0,0 and its size as 1. */
private inline fun DrawScope.inParts(size: Float, block: DrawScope.() -> Unit) = withTransform({ translate(center.x, center.y); scale(size, size, Offset.Zero) }, block)
private fun DrawScope.glyph(d: Path, at: Offset, size: Float, turn: Float, color: Color, thick: Float) = withTransform({ translate(at.x, at.y); rotate(turn, Offset.Zero); scale(size / 24, size / 24, Offset.Zero); translate(-12f, -12f) }) {
    drawPath(d, color, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Letters, measured once. They are drawn in pixels: inside a scale of a hundred they would be hinted for the wrong size. */
private class Letters(val each: List<Triple<TextLayoutResult, Offset, Float>>)
private fun TextMeasurer.letters(l: Lettered, whole: Float, big: TextUnit, where: (Double) -> Offset, turn: (Double) -> Float): Letters {
    val style = TextStyle(fontFamily = Onest, fontWeight = FontWeight.ExtraBold, fontSize = big)
    return Letters(l.letters.filter { it.first != ' ' }.map { (c, a) -> Triple(measure(c.toString(), style), where(a) * whole, turn(a)) })
}
private fun DrawScope.draw(letters: Letters, brush: Brush) = translate(center.x, center.y) {
    for ((t, at, turn) in letters.each) rotate(turn, at) { translate(at.x - t.size.width / 2f, at.y - t.firstBaseline) { drawText(t, brush) } }
}
private val DrawScope.goldLetters get() = Brush.verticalGradient(0.2f to Color(0xFFFFF3CF), 0.62f to Color(0xFFF0C263), 0.85f to Color(0xFFD1973A))

/** The ribbon around the bottom, with its ends folded back. */
@Composable
private fun Ribbon(t: Title, size: Dp) {
    val l = remember(t.name) { lettered(t.name) }
    val measurer = rememberTextMeasurer(40)
    val shapes = remember(t.name, t.icon) {
        val r0 = R - THICK / 2; val r1 = R + THICK / 2; val h = l.half
        val q0 = r0 + 0.042f; val q1 = r1 + 0.018f; val mid = (q0 + q1) / 2 // the ends lie a little further out, and are a little narrower
        fun end(s: Int): Path {
            val a = s * (h - 0.05); val b = s * (h + 0.2); val c = s * (h + 0.125); val w = if (s > 0) 0 else 1
            return path("M${p(low(a, q1))}A${n(q1)} ${n(q1)} 0 0 $w ${p(low(b, q1))}L${p(low(c, mid))}L${p(low(b, q0))}A${n(q0)} ${n(q0)} 0 0 ${1 - w} ${p(low(a, q0))}z")
        }
        fun fold(s: Int) = path("M${p(low(s * h, r1))}L${p(low(s * (h - 0.07), r1))}L${p(low(s * (h - 0.07), q1))}z")
        listOf(end(-1), end(1), band(-h, h, r0, r1), fold(-1), fold(1), path(t.icon))
    }
    val c = paint(t)
    Canvas(Modifier.size(size)) {
        val whole = this.size.minDimension
        val (left, right, band, foldLeft, foldRight) = shapes
        inParts(whole) {
            for (x in listOf(left, right, band)) { drawPath(x, Colors.bg); drawPath(x, Colors.bg, style = Stroke(GAP * 2, join = StrokeJoin.Round)) }
            drawPath(left, c.back); drawPath(right, c.back)
            drawPath(foldLeft, lerp(c.back, Color.Black, 0.45f)); drawPath(foldRight, lerp(c.back, Color.Black, 0.45f))
            val b = band.getBounds()
            drawPath(band, if (t.kind == "week") metal(b) else Brush.verticalGradient(listOf(lerp(c.fill, Color.White, if (c.edge != null) 0.05f else 0.2f), lerp(c.fill, INK, if (c.edge != null) 0f else 0.1f)), b.top, b.bottom))
            c.edge?.let { drawPath(band, it, style = Stroke(0.013f)) }
            glyph(shapes[5], low(l.mark!!, R), l.size * ICON.toFloat(), (-l.mark * 180 / PI).toFloat(), c.ink, 2.5f)
        }
        draw(measurer.letters(l, whole, (l.size * whole).toSp(), { low(it, R + l.size * CAP / 2) }, { (-it * 180 / PI).toFloat() }), SolidColor(c.ink))
    }
}

/** The whole ring: enamel between golden edges, laurels, and the year on a medal. A nominee's is one thin line and no enamel. */
@Composable
private fun YearRing(t: Title, size: Dp) {
    val l = remember(t.name) { lettered(t.name, RING, icon = false, easy = 200.0, most = 230.0) }
    val measurer = rememberTextMeasurer(40)
    val bare = t.kind == "nominee"
    val twigs = remember { listOf(1, -1).map { s -> path("M${p(low(s * 0.24, RING))}A${n(RING)} ${n(RING)} 0 0 ${if (s > 0) 0 else 1} ${p(low(s * 0.76, RING))}") } }
    Canvas(Modifier.size(size)) {
        val whole = this.size.minDimension
        val r0 = RING - RINGTHICK / 2; val r1 = RING + RINGTHICK / 2
        val enamel = t.enamel ?: INK
        inParts(whole) {
            val o = Offset.Zero
            drawCircle(Colors.bg, RING, o, style = Stroke(RINGTHICK + 0.02f))
            if (bare) {
                drawCircle(metal(around(r0)), r0 + 0.012f, o, style = Stroke(0.014f))
                for (s in listOf(-0.27, 0.27)) drawCircle(GOLD, 0.012f, low(s, RING))
            } else {
                drawCircle(Brush.radialGradient(r0 / r1 to lerp(enamel, Color.Black, 0.35f), RING / r1 to lerp(enamel, Color.White, 0.13f), 1f to lerp(enamel, Color.Black, 0.3f), center = o, radius = r1), RING, o, style = Stroke(RINGTHICK))
                drawCircle(metal(around(r0)), r0 + 0.007f, o, style = Stroke(0.014f))
                drawCircle(metal(around(r1)), r1 - 0.007f, o, style = Stroke(0.014f))
                drawCircle(Color(0xFFE2B15A), r1 - 0.028f, o, style = Stroke(0.011f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.0001f, 0.0265f))))
                listOf(1, -1).forEachIndexed { side, s ->
                    drawPath(twigs[side], GOLD, style = Stroke(0.008f))
                    for (i in 0 until 5) {
                        val a = s * (0.3 + i * 0.105)
                        val at = low(a, RING + if (i % 2 == 1) 0.034f else -0.034f)
                        rotate((-a * 180 / PI).toFloat() + s * (if (i % 2 == 1) 48 else 132) - 90, at) { drawOval(GOLD, at - Offset(0.034f, 0.0145f), androidx.compose.ui.geometry.Size(0.068f, 0.029f)) }
                    }
                }
                val m = Offset(0f, RING)
                drawCircle(lerp(enamel, Color.Black, 0.45f), 0.135f, m)
                drawCircle(Brush.linearGradient(*METAL, start = m - Offset(0.135f, 0.135f), end = m + Offset(0.135f, 0.135f)), 0.135f, m, style = Stroke(0.018f))
                drawCircle(GOLD, 0.112f, m, style = Stroke(0.005f))
            }
        }
        draw(measurer.letters(l, whole, (l.size * whole).toSp(), { top(it, RING - l.size * CAP / 2) }, { (it * 180 / PI).toFloat() }), goldLetters)
        t.year?.let {
            val y = measurer.measure("$it", TextStyle(fontFamily = Onest, fontWeight = FontWeight.ExtraBold, fontSize = (0.088f * whole).toSp()))
            drawText(y, goldLetters, Offset(center.x - y.size.width / 2f, center.y + (RING + 0.088f * CAP / 2) * whole - y.firstBaseline))
        }
    }
}

// The small one --------------------------------------------------------------

/** Outlines around 0,0 with a reach of 1: a kind is known by its shape alone. */
private val SHAPES: Map<String, Path> by lazy {
    val turn = 2 * PI
    val edge = (0 until 6).joinToString("L") { p(top(it * turn / 6, 1f)) }
    val year = (0 until 10).joinToString("") { (if (it == 0) p(top(0.0, 0.86f)) else "") + "A.29 .29 0 0 1 ${p(top((it + 1) * turn / 10, 0.86f))}" }
    mapOf(
        "staff" to path("M0-1C.34-.74.62-.66.88-.64V.06C.88.56.46.86 0 1.02-.46.86-.88.56-.88.06V-.64C-.62-.66-.34-.74 0-1z"),
        "ambassador" to path("M${edge}z"), "year" to path("M${year}z"), "round" to path("M0-.94A.94.94 0 1 1 0 .94.94.94 0 1 1 0-.94z"),
    )
}

@Composable
fun TitleBadge(t: Title, size: Dp, modifier: Modifier = Modifier, gap: Boolean = true) {
    val icon = remember(t.icon) { path(t.icon) }
    val c = paint(t)
    val open = t.kind == "nominee"
    val d = SHAPES.getValue(if (t.yearly) "year" else if (t.kind == "staff" || t.kind == "ambassador") t.kind else "round")
    Canvas(modifier.size(size)) {
        inParts(this.size.minDimension / 2.4f) {
            if (gap) { drawPath(d, Colors.bg); drawPath(d, Colors.bg, style = Stroke(0.4f, join = StrokeJoin.Round)) }
            drawPath(d, if (open) SolidColor(NIGHT) else if (t.golden) metal(around(1f)) else SolidColor(c.fill))
            (if (open) GOLD else c.edge)?.let { drawPath(d, it, style = Stroke(0.16f, join = StrokeJoin.Round)) }
            glyph(icon, Offset(0f, if (t.kind == "staff") -0.02f else 0f), 1.14f, 0f, if (open) GOLD else c.ink, 2.9f)
        }
    }
}

/** The title around a picture of this size, or its badge. Below 28 dp the rim has to do. */
@Composable
internal fun BoxScope.Worn(t: Title, size: Dp) {
    if (size < 28.dp) return
    if (size < LETTERED) {
        val b = (size * 0.46f).coerceAtLeast(17.dp)
        TitleBadge(t, b, Modifier.align(Alignment.BottomStart).offset(x = -b * 0.24f, y = b * 0.2f).semantics { contentDescription = t.spoken })
    } else Box(Modifier.semantics { contentDescription = t.spoken }) { if (t.yearly) YearRing(t, size) else Ribbon(t, size) }
}

/** The thin line in a title's colour around a picture too small for letters. */
internal fun Modifier.titleRim(color: Color, size: Dp): Modifier {
    val rim = (size * 0.045f).coerceAtLeast(1.6.dp)
    return drawBehind { drawCircle(color); drawCircle(Colors.bg, this.size.minDimension / 2 - rim.toPx()) }.padding(rim + 1.5.dp)
}

/** One title in words. */
@Composable
fun TitleTag(t: Title, modifier: Modifier = Modifier) = Row(
    modifier.height(26.dp).clip(PillShape).background(lerp(Colors.panel, t.rim, 0.13f)).border(1.dp, t.rim.copy(alpha = 0.42f), PillShape).padding(start = 4.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically,
) { TitleBadge(t, 19.dp, gap = false); Spacer(Modifier.width(5.dp)); Text(t.spoken, style = Type.tiny.copy(color = Colors.text, fontWeight = FontWeight.SemiBold), maxLines = 1) }

/** Up to three of them under a name. */
@Composable
fun TitleTags(list: List<Title>, modifier: Modifier = Modifier) {
    if (list.isNotEmpty()) FlowRow(modifier.padding(top = 4.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { list.take(3).forEach { TitleTag(it) } }
}

/** Under a name: who runs the place, then what they wear, then that they're new, then their handle. */
@Composable
fun Standing(person: Person) {
    val t = person.title
    when {
        person.staff != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            val color = if (person.staff == "admin") Colors.text else Colors.on
            Icon(Glyph.Shield, color, 12.dp); Spacer(Modifier.width(4.dp)); Text(if (person.staff == "admin") "Admin" else "Mod", style = Type.tiny.copy(color = color, fontWeight = FontWeight.SemiBold))
        }
        t != null -> Text(t.spoken, style = Type.tiny.copy(color = t.rim, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        else -> Text(if (person.rookie) "New here" else "@${person.handle}", style = Type.tiny.copy(color = if (person.rookie) Colors.green else Colors.dim))
    }
}
