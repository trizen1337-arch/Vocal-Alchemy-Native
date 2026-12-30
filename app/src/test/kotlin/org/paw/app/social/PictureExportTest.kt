package org.paw.app.social

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PictureExportTest {
    private fun mapped(m: Matrix, x: Float, y: Float): Pair<Float, Float> {
        val point = floatArrayOf(x, y)
        m.mapPoints(point)
        return point[0] to point[1]
    }

    @Test
    fun cropMatrixPutsEveryTurnInsideTheFrame() {
        val sw = 1200f
        val sh = 800f
        val frame = Frame.Face
        val fw = frame.width.toFloat()
        val fh = frame.height.toFloat()
        for (turn in 0 until 4) {
            val state = settleCrop(CropState(turn = turn), sw, sh, fw, fh)
            val view = cropView(state, sw, sh, fw, fh)
            val matrix = cropMatrix(view, sw, sh, fw)
            val corners = listOf(0f to 0f, sw to 0f, 0f to sh, sw to sh).map { mapped(matrix, it.first, it.second) }
            val xs = corners.map { it.first }
            val ys = corners.map { it.second }
            assertTrue("covers width for turn $turn", xs.min() <= 0.01f && xs.max() >= fw - 0.01f)
            assertTrue("covers height for turn $turn", ys.min() <= 0.01f && ys.max() >= fh - 0.01f)
            val centre = mapped(matrix, sw / 2f, sh / 2f)
            assertEquals(fw / 2f, centre.first, 0.01f)
            assertEquals(fh / 2f, centre.second, 0.01f)
        }
    }

    @Test
    fun cutPictureMakesTheFrameAsAJPEG() = runBlocking {
        val source = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(200, 50, 50))
        for (turn in listOf(0, 1)) {
            val bytes = cutPicture(source, CropState(turn = turn), Frame.Banner)
            assertTrue("JPEG starts with its marker", bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())
            assertTrue("fits the server limit", bytes.size <= 600 * 1024)
            val out = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(Frame.Banner.width, out.width)
            assertEquals(Frame.Banner.height, out.height)
        }
    }
}
