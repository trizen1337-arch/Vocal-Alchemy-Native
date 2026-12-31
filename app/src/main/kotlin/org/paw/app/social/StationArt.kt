package org.paw.app.social

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

// The pictures on Radio's station cards. The same ones as web/public/js/stationArt.js, which says what they are.

enum class ArtMove { waves, bounce, pulse, turn, cross, fade, rays, drift }

class StationArt(val keys: List<String>, val color: Color?, val move: ArtMove, lines: List<String>, dots: String, symbol: String, solid: String) {
    val lines: List<Path> by lazy { lines.map { path(it) } }
    val dots: Path? by lazy { dots.ifEmpty { null }?.let { path(it) } }
    val symbol: Path by lazy { path(symbol) }
    val solid: Path? by lazy { solid.ifEmpty { null }?.let { path(it) } }

    companion object {
        private fun path(d: String) = PathParser().parsePathString(d).toPath()
        /** The art of a card "By feel" or "By sound"; the other shelves keep their look. */
        fun of(key: String): StationArt? = if (key.substringBefore(':') in setOf("energy", "mood", "sound")) byKey[key] ?: byKey["*"] else null
    }
}

val STATION_ART = listOf(
    StationArt(listOf("energy:calm", "mood:calm"), Color(0xFF7A4A38), ArtMove.waves, listOf("M-70 24q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0M-70 42q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0M-70 60q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0M-70 78q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0M-70 96q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0q17.5 -14 35 0t35 0"), "", "M4 16c7-8 13-8 20 0s13 8 20 0M4 30c7-8 13-8 20 0s13 8 20 0", ""),
    StationArt(listOf("energy:steady"), Color(0xFF23513A), ArtMove.bounce, listOf("M8 70V100M24 45V100M40 70V100M56 20V100M72 70V100M88 45V100M104 70V100M120 20V100M136 70V100M152 45V100M168 70V100"), "", "M16 5h16l8 37H8zM24 34L35 10M11 34h26", ""),
    StationArt(listOf("energy:high"), Color(0xFF8A3A2C), ArtMove.pulse, listOf("M-20 100l22-40h-14l34-60M14 100l22-40h-14l34-60M48 100l22-40h-14l34-60M82 100l22-40h-14l34-60M116 100l22-40h-14l34-60M150 100l22-40h-14l34-60"), "", "M27 4L9 28h13l-3 16 20-26H26z", ""),
    StationArt(listOf("sound:hip hop"), Color(0xFF22407A), ArtMove.turn, listOf("M98 72a34 34 0 1 0 68 0a34 34 0 1 0 -68 0zM86 72a46 46 0 1 0 92 0a46 46 0 1 0 -92 0zM74 72a58 58 0 1 0 116 0a58 58 0 1 0 -116 0zM62 72a70 70 0 1 0 140 0a70 70 0 1 0 -140 0zM50 72a82 82 0 1 0 164 0a82 82 0 1 0 -164 0zM38 72a94 94 0 1 0 188 0a94 94 0 1 0 -188 0zM26 72a106 106 0 1 0 212 0a106 106 0 1 0 -212 0zM14 72a118 118 0 1 0 236 0a118 118 0 1 0 -236 0zM2 72a130 130 0 1 0 260 0a130 130 0 1 0 -260 0zM-10 72a142 142 0 1 0 284 0a142 142 0 1 0 -284 0zM-22 72a154 154 0 1 0 308 0a154 154 0 1 0 -308 0zM-34 72a166 166 0 1 0 332 0a166 166 0 1 0 -332 0z"), "", "M24 4h0a7 7 0 0 1 7 7v10a7 7 0 0 1 -7 7h0a7 7 0 0 1 -7 -7v-10a7 7 0 0 1 7 -7zM10 21a14 14 0 0 0 28 0M24 35v9M16 44h16", ""),
    StationArt(listOf("sound:melodic"), Color(0xFF4B3A86), ArtMove.drift, listOf("M-5 50C45 5 95 90 180 20M-5 61C45 16 95 101 180 31M-5 72C45 27 95 112 180 42M-5 83C45 38 95 123 180 53M-5 94C45 49 95 134 180 64M-5 105C45 60 95 145 180 75"), "", "M18 36V11l20-5v26M8 36a5 5 0 1 0 10 0a5 5 0 1 0 -10 0zM28 32a5 5 0 1 0 10 0a5 5 0 1 0 -10 0z", ""),
    StationArt(listOf("sound:trap"), Color(0xFF5A2F6E), ArtMove.cross, listOf("M-10 0V100M12 0V100M34 0V100M56 0V100M78 0V100M100 0V100M122 0V100M144 0V100M166 0V100", "M0 -10H175M0 12H175M0 34H175M0 56H175M0 78H175"), "", "M9 6h9a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-9a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3zM30 6h9a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-9a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3zM9 27h9a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-9a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3z", "M30 27h9a3 3 0 0 1 3 3v9a3 3 0 0 1 -3 3h-9a3 3 0 0 1 -3 -3v-9a3 3 0 0 1 3 -3z"),
    StationArt(listOf("sound:r&b"), Color(0xFF7D2F4D), ArtMove.drift, listOf("M-10 90a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM25 80a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM60 92a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM95 80a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM130 90a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM8 48a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM78 46a30 30 0 1 0 60 0a30 30 0 1 0 -60 0zM120 42a30 30 0 1 0 60 0a30 30 0 1 0 -60 0z"), "", "M24 42C5 28 6 9 17 9c4 0 6 3 7 6 1-3 3-6 7-6 11 0 12 19-7 33z", ""),
    StationArt(listOf("sound:rock"), Color(0xFF5C4033), ArtMove.drift, listOf("M0 70l28-22 14 18 30-44 20 36 24-30 22 28 37-34M0 92l34-20 18 14 32-40 22 34 20-22 24 26 25-28M72 22L60 0M116 28l14-28"), "", "M24 44C14 34 6 21 6 13c0-5 8-8 18-8s18 3 18 8c0 8-8 21-18 31zM26 11l-7 10h9l-5 9", ""),
    StationArt(listOf("sound:country"), Color(0xFF7A5A22), ArtMove.drift, listOf("M-5 62c30-22 60-22 92-4s60 14 93-8M-5 78c34-20 66-14 96 0s56 8 89-8M-5 94c30-14 60-10 92 0s60 4 93-6"), "", "M13 30c1-9 2-18 6-20 2-1 3 1 5 1s3-2 5-1c4 2 5 11 6 20-7 3-15 3-22 0zM13 30c-3 1-6 1-10-2 3 8 11 12 21 12s18-4 21-12c-4 3-7 3-10 2", ""),
    StationArt(listOf("sound:pop"), Color(0xFF8A3570), ArtMove.fade, listOf(), "M6.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM24.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM42.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM60.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM78.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM96.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM114.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM132.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM150.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM168.2 10a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0zM14.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM32.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM50.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM68.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM86.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM104.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM122.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM140.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM158.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM176.8 28a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0zM5.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM23.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM41.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM59.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM77.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM95.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM113.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM131.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM149.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM167.3 46a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0zM13.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM31.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM49.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM67.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM85.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM103.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM121.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM139.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM157.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM175.8 64a3.2 3.2 0 1 0 6.4 0a3.2 3.2 0 1 0 -6.4 0zM4.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM22.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM40.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM58.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM76.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM94.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM112.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM130.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM148.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0zM166.4 82a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0z", "M24 4l6 13 14 2-10 10 2 14-12-7-12 7 2-14L4 19l14-2z", ""),
    StationArt(listOf("writing:spiritual"), Color(0xFF8A6A1F), ArtMove.rays, listOf("M167.8 80.4L323 64.1M166.3 73.5L314.7 25.3M163.4 67L298.5 -11M159.3 61.2L275.2 -43.1M154 56.5L245.7 -69.7M147.8 52.9L211.3 -89.6M141.1 50.7L173.5 -101.8M134 50L134 -106M126.9 50.7L94.5 -101.8M120.2 52.9L56.7 -89.6M114 56.5L22.3 -69.7M108.7 61.2L-7.2 -43.1M104.6 67L-30.5 -11M101.7 73.5L-46.7 25.3M100.2 80.4L-55 64.1"), "", "M10 36a14 14 0 0 1 28 0M4 36h40M24 7v9M7 16l6 6M41 16l-6 6", ""),
    StationArt(listOf("sound:jazz"), Color(0xFF1F5560), ArtMove.drift, listOf("M-30 100C0 70 -40 40 4 0M-15 100C15 70 -25 40 19 0M0 100C30 70 -10 40 34 0M15 100C45 70 5 40 49 0M30 100C60 70 20 40 64 0M45 100C75 70 35 40 79 0M60 100C90 70 50 40 94 0M75 100C105 70 65 40 109 0M90 100C120 70 80 40 124 0M105 100C135 70 95 40 139 0M120 100C150 70 110 40 154 0M135 100C165 70 125 40 169 0M150 100C180 70 140 40 184 0M165 100C195 70 155 40 199 0"), "", "M8 8h32a3 3 0 0 1 3 3v26a3 3 0 0 1 -3 3h-32a3 3 0 0 1 -3 -3v-26a3 3 0 0 1 3 -3zM18 26v14M30 26v14", "M14 8h8v18h-8zM26 8h8v18h-8z"),
    StationArt(listOf("*"), null, ArtMove.drift, listOf("M-70 110l60 -120M-50 110l60 -120M-30 110l60 -120M-10 110l60 -120M10 110l60 -120M30 110l60 -120M50 110l60 -120M70 110l60 -120M90 110l60 -120M110 110l60 -120M130 110l60 -120M150 110l60 -120M170 110l60 -120"), "", "M6 24a18 18 0 1 0 36 0a18 18 0 1 0 -36 0zM14 24a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", "M21 24a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z"),
)
private val byKey = STATION_ART.flatMap { a -> a.keys.map { it to a } }.toMap()

/** The pattern behind a card. It moves slowly while [playing], stands where it is when that stops, and not at all on a phone that is asked to keep still. */
@Composable
fun StationPattern(art: StationArt, playing: Boolean) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var at by remember(art) { mutableFloatStateOf(0f) }
    // Frames only come while the app is on the screen.
    LaunchedEffect(art, playing, still) {
        if (!playing || still) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { at += (it - last).coerceAtMost(100_000_000L) / 1e9f; last = it }
    }
    Canvas(Modifier.fillMaxSize()) { pattern(art, at) }
}

/** The symbol, 48 by 48 of its own points. */
@Composable
fun StationSymbol(art: StationArt, modifier: Modifier) = Canvas(modifier) {
    withTransform({ scale(size.width / 48f, size.height / 48f, Offset.Zero) }) {
        drawPath(art.symbol, Color.White, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        art.solid?.let { drawPath(it, Color.White); drawPath(it, Color.White, style = Stroke(2.6f, join = StrokeJoin.Round)) }
    }
}

/** 0 at the start, 1 half way, over [seconds]: there and back, softly. */
private fun swing(at: Float, seconds: Float) = (1f - cos(2 * PI.toFloat() * at / seconds)) / 2f

private fun DrawScope.pattern(art: StationArt, at: Float) {
    // Covers the card, as a picture would, from its middle.
    val fit = max(size.width / 175f, size.height / 100f)
    val ink = when (art.move) { ArtMove.pulse, ArtMove.rays -> 0.17f + 0.15f * swing(at, 3f); ArtMove.fade -> 0.17f - 0.11f * swing(at, 4f); else -> 0.17f }
    withTransform({
        translate((size.width - 175f * fit) / 2, (size.height - 100f * fit) / 2)
        scale(fit, fit, Offset.Zero)
        when (art.move) {
            ArtMove.waves -> translate(at / 9f % 1f * 70f, 0f)
            ArtMove.bounce -> scale(1f, 1f - 0.22f * swing(at, 2.4f), Offset(0f, 100f))
            ArtMove.pulse -> (1f + 0.04f * swing(at, 3f)).let { scale(it, it, Offset(87.5f, 50f)) }
            ArtMove.turn -> rotate(at / 9f % 1f * 360f, Offset(129f, 70f))
            ArtMove.fade -> (1f + 0.06f * swing(at, 4f)).let { scale(it, it, Offset(87.5f, 50f)) }
            ArtMove.rays -> (1f + 0.08f * swing(at, 3f)).let { scale(it, it, Offset(134f, 84f)) }
            ArtMove.drift -> { val far = sin(2 * PI.toFloat() * at / 12f); val big = 1f + 0.12f * (at / 2f).coerceAtMost(1f); scale(big, big, Offset(87.5f, 50f)); translate(5f * far, 3f * far) }
            ArtMove.cross -> {}
        }
    }) {
        art.lines.forEachIndexed { i, p ->
            val by = if (art.move == ArtMove.cross) at / 9f % 1f * 22f else 0f
            withTransform({ translate(if (i == 0) by else 0f, if (i == 1) by else 0f) }) { drawPath(p, Color.White, alpha = ink, style = Stroke(1.4f)) }
        }
        art.dots?.let { drawPath(it, Color.White, alpha = ink) }
    }
}
