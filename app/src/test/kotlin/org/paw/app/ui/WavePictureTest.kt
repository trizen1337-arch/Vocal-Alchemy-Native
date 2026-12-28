package org.paw.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.PeakData
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A waveform that has become a picture is the one that was drawn line by line. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WavePictureTest {
    @Test
    fun looksTheSame() {
        val n = 400
        val peaks = PeakData(ShortArray(n * 2) { i -> val v = ((i / 2 * 7919) % 32767); (if (i % 2 == 0) -v else v).toShort() }, 256, n * 256L)
        val h = 201f
        val lines = waveLines(peaks, 0, 200.0, 0, WAVE_TILE, WAVE_TILE + 40, h, 6f)
        val color = Color(0xFFF2B045)
        fun shot(draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): Bitmap {
            val image = ImageBitmap(600, 201)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(600f, 201f)) { drawRect(Color(0xFF101522)); draw() }
            return image.asAndroidBitmap()
        }
        val a = shot { drawContext.canvas.nativeCanvas.run { save(); translate(20f, 0f); drawLines(lines, wavePen(color.toArgb())); restore() } }
        val b = shot { drawImage(wavePicture(lines, 201), Offset(20f - WAVE_EDGE, 0f), colorFilter = ColorFilter.tint(color)) }
        var most = 0
        var drawn = 0
        for (y in 0 until 201) for (x in 0 until 600) {
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            if (p != 0xFF101522.toInt()) drawn++
            for (s in intArrayOf(0, 8, 16)) most = maxOf(most, abs((p shr s and 255) - (q shr s and 255)))
        }
        assertTrue("there is a wave: $drawn", drawn > 20_000)
        assertTrue("off by $most", most <= 4)
    }
}
