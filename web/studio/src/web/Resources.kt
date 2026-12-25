package web

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** The app's pictures and its face, fetched before the first screen (start). */
sealed interface Drawable
class Picture(val file: String) : Drawable { lateinit var bitmap: ImageBitmap }
class Drawing(val vector: ImageVector) : Drawable

lateinit var faceBytes: ByteArray

@Composable
fun painterResource(d: Drawable): Painter = when (d) { is Picture -> BitmapPainter(d.bitmap); is Drawing -> rememberVectorPainter(d.vector) }

@OptIn(ExperimentalTextApi::class)
fun Font(id: String, weight: FontWeight, variationSettings: FontVariation.Settings): Font =
    androidx.compose.ui.text.platform.Font("$id-${weight.weight}", faceBytes, weight, variationSettings = variationSettings)

suspend fun fetchBytes(path: String): ByteArray {
    val b = waitFor(js("fetch")(path).then { r: dynamic -> if (r.ok as Boolean) r.arrayBuffer() else throw Exception("Can't fetch $path") })
    return org.khronos.webgl.Int8Array(b.unsafeCast<org.khronos.webgl.ArrayBuffer>()).unsafeCast<ByteArray>()
}

suspend fun fetchResources(base: String, all: List<Picture>) {
    faceBytes = fetchBytes(base + "onest.ttf")
    for (p in all) p.bitmap = org.jetbrains.skia.Image.makeFromEncoded(fetchBytes(base + p.file)).toComposeImageBitmap()
    textFace = org.jetbrains.skia.FontMgr.default.makeFromData(org.jetbrains.skia.Data.makeFromBytes(faceBytes))!!
}
