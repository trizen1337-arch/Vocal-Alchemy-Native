package android.graphics

import org.jetbrains.skia.Font
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.TextLine

object Color { fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b }

open class Typeface(internal val face: org.jetbrains.skia.Typeface?) { companion object { val DEFAULT_BOLD = Typeface(null) } }

/** Android's paint for text and lines on Skia's canvas, which is what Android draws with too. */
class Paint(@Suppress("UNUSED_PARAMETER") flags: Int = 0) {
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    internal val skia = org.jetbrains.skia.Paint()
    var color: Int
        get() = skia.color
        set(v) { skia.color = v }
    var alpha: Int
        get() = skia.color ushr 24
        set(v) { skia.color = (skia.color and 0xFFFFFF) or (v shl 24) }
    var isAntiAlias: Boolean
        get() = skia.isAntiAlias
        set(v) { skia.isAntiAlias = v }
    var strokeWidth: Float
        get() = skia.strokeWidth
        set(v) { skia.strokeWidth = v }
    var strokeCap: Cap = Cap.BUTT
        set(v) { field = v; skia.strokeCap = PaintStrokeCap.entries[v.ordinal] }
    var style: Style = Style.FILL
        set(v) { field = v; skia.mode = PaintMode.entries[v.ordinal] }
    var textSize: Float = 12f
    var textAlign: Align = Align.LEFT
    var typeface: Typeface? = null
    var isFakeBoldText: Boolean = false
    internal fun font() = Font(typeface?.face ?: web.textFace, textSize).also { it.isEmboldened = isFakeBoldText }
    fun measureText(s: String): Float = TextLine.make(s, font()).width
    companion object { const val ANTI_ALIAS_FLAG = 1 }
}

fun org.jetbrains.skia.Canvas.drawText(s: String, x: Float, y: Float, p: Paint) {
    val line = TextLine.make(s, p.font())
    drawTextLine(line, when (p.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - line.width / 2; Paint.Align.RIGHT -> x - line.width }, y, p.skia)
}
fun org.jetbrains.skia.Canvas.drawLines(points: FloatArray, p: Paint) { drawLines(points, p.skia) }
fun org.jetbrains.skia.Canvas.drawLines(points: FloatArray, from: Int, count: Int, p: Paint) { drawLines(points.copyOfRange(from, from + count), p.skia) }
fun org.jetbrains.skia.Canvas.clipRect(l: Float, t: Float, r: Float, b: Float): Boolean { clipRect(org.jetbrains.skia.Rect.makeLTRB(l, t, r, b)); return true }
