package org.paw.app.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import org.paw.app.model.EffectKind
import org.paw.app.model.GATER_ID
import org.paw.app.model.LibraryEffect
import org.paw.app.model.MAKE_ROOM_ID
import org.paw.app.model.PUMPER_ID
import org.paw.app.model.REVERSER_ID

// A small picture for every kind of effect, and one of their own for those
// that look like something.

private fun DrawScope.line(w: Float = 0.085f) = Stroke(size.width * w, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** A curve through control points in parts of the size: start, then sixes. */
private fun DrawScope.curve(c: Color, x: Float, y: Float, vararg p: Float) {
    val w = size.width; val h = size.height
    val path = Path().apply {
        moveTo(w * x, h * y)
        for (i in p.indices step 6) cubicTo(w * p[i], h * p[i + 1], w * p[i + 2], h * p[i + 3], w * p[i + 4], h * p[i + 5])
    }
    drawPath(path, c, style = line())
}

private fun DrawScope.arc(c: Color, cx: Float, cy: Float, r: Float, from: Float, sweep: Float) = drawArc(
    c, from, sweep, false, Offset(size.width * (cx - r), size.height * (cy - r)), Size(size.width * 2 * r, size.height * 2 * r), style = line(),
)

/** The whole rack: three sliders on a front. */
val RackGlyph: Glyph = { c ->
    for ((x, y) in listOf(0.22f to 0.62f, 0.5f to 0.34f, 0.78f to 0.56f)) {
        strokePath(c, x, 0.12f, x, 0.88f)
        strokePath(c, x - 0.12f, y, x + 0.12f, y)
    }
}
private val KnobGlyph: Glyph = { c -> arc(c, 0.5f, 0.52f, 0.38f, 135f, 270f); strokePath(c, 0.5f, 0.5f, 0.68f, 0.32f) }
private val ToneGlyph: Glyph = { c -> curve(c, 0.06f, 0.7f, 0.3f, 0.7f, 0.28f, 0.24f, 0.46f, 0.24f, 0.64f, 0.24f, 0.62f, 0.6f, 0.94f, 0.6f) }
private val HoldGlyph: Glyph = { c -> arc(c, 0.5f, 0.68f, 0.42f, 180f, 180f); strokePath(c, 0.5f, 0.68f, 0.7f, 0.38f) }
private val SpaceGlyph: Glyph = { c ->
    drawCircle(c, size.width * 0.075f, Offset(size.width * 0.16f, size.height * 0.84f))
    for (r in floatArrayOf(0.32f, 0.54f, 0.76f)) arc(c, 0.16f, 0.84f, r, 270f, 90f)
}
private val EchoGlyph: Glyph = { c ->
    for ((i, h) in floatArrayOf(0.4f, 0.27f, 0.16f, 0.08f).withIndex()) { val x = 0.16f + i * 0.23f; strokePath(c, x, 0.5f - h, x, 0.5f + h) }
}
private val GritGlyph: Glyph = { c -> strokePath(c, 0.06f, 0.5f, 0.2f, 0.5f, 0.2f, 0.18f, 0.44f, 0.18f, 0.44f, 0.82f, 0.68f, 0.82f, 0.68f, 0.5f, 0.94f, 0.5f) }
private val MoveGlyph: Glyph = { c ->
    curve(c, 0.06f, 0.5f, 0.18f, 0.08f, 0.32f, 0.08f, 0.44f, 0.5f, 0.56f, 0.92f, 0.7f, 0.92f, 0.94f, 0.36f)
}
private val VoicesGlyph: Glyph = { c ->
    for ((x, r) in listOf(0.36f to 0.17f, 0.74f to 0.12f)) drawCircle(c, size.width * r, Offset(size.width * x, size.height * 0.3f), style = line())
    arc(c, 0.36f, 0.92f, 0.3f, 195f, 150f)
    arc(c, 0.76f, 0.86f, 0.2f, 230f, 110f)
}
private val BeatGlyph: Glyph = { c ->
    for (i in 0..3) drawRoundRect(
        if (i % 2 == 0) c else c.copy(alpha = c.alpha * 0.4f), Offset(size.width * (0.07f + i * 0.23f), size.height * 0.22f),
        Size(size.width * 0.16f, size.height * 0.56f), CornerRadius(size.width * 0.04f),
    )
}
private val DuckGlyph: Glyph = { c -> curve(c, 0.06f, 0.2f, 0.1f, 0.9f, 0.2f, 0.9f, 0.5f, 0.24f); curve(c, 0.5f, 0.24f, 0.54f, 0.9f, 0.64f, 0.9f, 0.94f, 0.24f) }
private val BackGlyph: Glyph = { c -> strokePath(c, 0.5f, 0.2f, 0.12f, 0.5f, 0.5f, 0.8f, 0.5f, 0.2f); strokePath(c, 0.9f, 0.2f, 0.52f, 0.5f, 0.9f, 0.8f, 0.9f, 0.2f) }
private val WidthGlyph: Glyph = { c ->
    strokePath(c, 0.08f, 0.5f, 0.92f, 0.5f)
    strokePath(c, 0.26f, 0.3f, 0.07f, 0.5f, 0.26f, 0.7f); strokePath(c, 0.74f, 0.3f, 0.93f, 0.5f, 0.74f, 0.7f)
}
private val LoudGlyph: Glyph = { c ->
    strokePath(c, 0.1f, 0.14f, 0.9f, 0.14f)
    for ((i, h) in floatArrayOf(0.4f, 0.62f, 0.5f, 0.62f).withIndex()) { val x = 0.16f + i * 0.23f; strokePath(c, x, 0.9f, x, 0.9f - h) }
}
private val HissGlyph: Glyph = { c -> strokePath(c, 0.05f, 0.55f, 0.2f, 0.55f, 0.32f, 0.3f, 0.44f, 0.82f, 0.56f, 0.14f, 0.68f, 0.7f, 0.78f, 0.55f, 0.95f, 0.55f) }
private val BandsGlyph: Glyph = { c ->
    for ((i, y) in floatArrayOf(0.62f, 0.36f, 0.5f, 0.28f).withIndex()) {
        val x = 0.14f + i * 0.24f
        strokePath(c, x, 0.88f, x, y)
        drawCircle(c, size.width * 0.07f, Offset(size.width * x, size.height * y))
    }
}
private val PlugGlyph: Glyph = { c -> strokePath(c, 0.34f, 0.08f, 0.34f, 0.3f); strokePath(c, 0.66f, 0.08f, 0.66f, 0.3f); strokePath(c, 0.2f, 0.3f, 0.8f, 0.3f, 0.8f, 0.5f, 0.6f, 0.68f, 0.4f, 0.68f, 0.2f, 0.5f, 0.2f, 0.3f); strokePath(c, 0.5f, 0.68f, 0.5f, 0.94f) }
val PlusGlyph: Glyph = { c -> strokePath(c, 0.5f, 0.16f, 0.5f, 0.84f); strokePath(c, 0.16f, 0.5f, 0.84f, 0.5f) }

/** A take done over: round, and back to where it began. */
val RetakeGlyph: Glyph = { c -> arc(c, 0.5f, 0.54f, 0.34f, 300f, 290f); strokePath(c, 0.44f, 0.06f, 0.66f, 0.24f, 0.46f, 0.42f) }

/** A voice pulled onto its note. */
val TuneGlyph: Glyph = { c ->
    strokePath(c, 0.06f, 0.5f, 0.94f, 0.5f)
    curve(c, 0.08f, 0.8f, 0.2f, 0.1f, 0.32f, 0.1f, 0.42f, 0.5f, 0.52f, 0.78f, 0.6f, 0.66f, 0.7f, 0.5f)
}

internal fun fxGlyph(id: String): Glyph = when (id) {
    LibraryEffect.Echo.id -> EchoGlyph
    LibraryEffect.DeEsser.id -> HissGlyph
    LibraryEffect.GraphicEq.id, LibraryEffect.FineEq.id -> BandsGlyph
    LibraryEffect.Limiter.id, LibraryEffect.CleanLimiter.id, LibraryEffect.Maximizer.id, LibraryEffect.Gain.id -> LoudGlyph
    PUMPER_ID, MAKE_ROOM_ID -> DuckGlyph
    REVERSER_ID -> BackGlyph
    GATER_ID -> BeatGlyph
    else -> LibraryEffect.of(id)?.kind?.let(::kindGlyph) ?: PlugGlyph
}

internal fun kindGlyph(kind: EffectKind): Glyph = when (kind) {
    EffectKind.OneKnob -> KnobGlyph
    EffectKind.Tone -> ToneGlyph
    EffectKind.Dynamics -> HoldGlyph
    EffectKind.Space -> SpaceGlyph
    EffectKind.Grit -> GritGlyph
    EffectKind.Movement -> MoveGlyph
    EffectKind.Voices -> VoicesGlyph
    EffectKind.Beat -> BeatGlyph
    EffectKind.Level -> WidthGlyph
}
