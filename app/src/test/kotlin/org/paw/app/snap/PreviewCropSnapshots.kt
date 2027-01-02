package org.paw.app.snap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Test
import org.paw.app.social.Frame
import org.paw.app.social.PicturePick
import java.io.ByteArrayOutputStream

/** The actual picture picker/cutter with an invented local, asymmetric image. */
class PreviewCropSnapshots : SnapshotBase() {
    @Test fun cropper() {
        val b = Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        val paint = Paint().apply { color = 0xff305a82.toInt() }
        canvas.drawRect(0f, 0f, 640f, 400f, paint)
        paint.color = 0xffda8e55.toInt()
        canvas.drawCircle(180f, 170f, 120f, paint)
        paint.color = 0xff162b40.toInt()
        canvas.drawRect(340f, 80f, 600f, 340f, paint)
        val bytes = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        b.recycle()
        val session = DemoTown.session()
        content { PicturePick(session, Frame.Face, bytes, Modifier.fillMaxSize(), save = {}) }
        compose.onNodeWithText("Change it").performClick()
        compose.onNodeWithText("Place it").assertExists()
        snap("picture-cropper", dialog = true)
    }
}
