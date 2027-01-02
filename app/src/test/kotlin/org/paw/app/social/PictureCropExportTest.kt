package org.paw.app.social

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureCropExportTest {
    @Test
    fun allPictureFramesExportAtTheirExistingSizesWithoutEmptyEdges() = runBlocking {
        val source = Bitmap.createBitmap(552, 552, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(220, 100, 40))
        try {
            for (frame in Frame.entries) for (turn in 0..3) {
                val state = gestureCrop(CropState(turn = turn), 0f, 0f, 1f, 1f, 0.01f,
                    source.width.toFloat(), source.height.toFloat(), frame.width.toFloat(), frame.height.toFloat())
                val bytes = cutPicture(source, state, frame)
                val result = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                try {
                    assertEquals(frame.width, result.width)
                    assertEquals(frame.height, result.height)
                    assertTrue(bytes.size < 600 * 1024)
                    for (x in listOf(0, result.width - 1)) for (y in listOf(0, result.height - 1)) {
                        assertTrue("empty corner: $frame turn $turn", Color.red(result.getPixel(x, y)) > 150)
                    }
                } finally { result.recycle() }
            }
        } finally { source.recycle() }
    }
}
