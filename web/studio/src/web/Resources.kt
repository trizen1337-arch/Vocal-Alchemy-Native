package web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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

/**
 * A phone fills in what the app's face has no letters for from its own; a page
 * has only the faces it fetches. Signs come with the studio, and emoji and other
 * scripts when a song's name, tracks or words first have them.
 */
object Faces {
    private class More(val file: String, vararg val of: IntRange)
    private val all = listOf(
        More("emoji.ttf", 0x1F000..0x1FBFF, 0x2600..0x27BF, 0xFE0F..0xFE0F, 0x200D..0x200D),
        More("arabic.ttf", 0x600..0x6FF, 0x750..0x77F, 0x8A0..0x8FF),
        More("hebrew.ttf", 0x590..0x5FF),
        More("thai.ttf", 0xE00..0xE7F),
        More("devanagari.ttf", 0x900..0x97F),
        More("bengali.ttf", 0x980..0x9FF),
        More("tamil.ttf", 0xB80..0xBFF),
        More("armenian.ttf", 0x530..0x58F),
        More("georgian.ttf", 0x10A0..0x10FF),
        More("cjk.ttc", 0x1100..0x11FF, 0x2E80..0x9FFF, 0xAC00..0xD7FF, 0xF900..0xFAFF, 0xFF00..0xFFEF, 0x20000..0x2FFFF),
    )
    private val asked = mutableSetOf<String>()
    private val here = mutableListOf<Pair<String, ByteArray>>()
    var resolver by androidx.compose.runtime.mutableStateOf(androidx.compose.ui.text.font.createFontFamilyResolver())
        private set

    suspend fun begin(base: String) { add("symbols.ttf", base) }

    /** Fetches what [text] needs; the screen is drawn anew with it. */
    suspend fun need(text: String) {
        val points = HashSet<Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            points += if (c.isHighSurrogate() && i < text.length) 0x10000 + ((c.code - 0xD800) shl 10) + (text[i++].code - 0xDC00) else c.code
        }
        for (m in all) if (m.file !in asked && points.any { p -> m.of.any { p in it } }) {
            asked += m.file
            // Without a connection the signs stay empty boxes until the next time.
            try { add(m.file, "/studio/fonts/") } catch (_: Throwable) { asked -= m.file }
        }
    }

    private suspend fun add(file: String, base: String) {
        here += file to fetchBytes(base + file)
        val next = androidx.compose.ui.text.font.createFontFamilyResolver()
        for ((name, bytes) in here) next.preload(androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.platform.Font(name, bytes)))
        resolver = next
    }
}
