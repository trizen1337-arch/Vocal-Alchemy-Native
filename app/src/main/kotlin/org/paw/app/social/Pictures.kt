package org.paw.app.social

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * The pictures kept on the phone. An address never changes what it shows, but
 * the team can take a picture down, so one kept for longer than [askAfterMs]
 * is asked about again, behind what is shown. What is gone there goes here.
 */
class PictureFiles(
    private val folder: File, private val url: (String) -> String, private val headers: () -> Map<String, String> = { emptyMap() },
    private val askAfterMs: Long = 3_600_000, private val now: () -> Long = System::currentTimeMillis,
) {
    private fun at(path: String) = File(folder, path.replace(Regex("[^A-Za-z0-9]"), "_"))

    /** The picture as it is kept, or null. A file's own time says when the server was last asked about it. */
    fun kept(path: String): File? = at(path).takeIf { it.length() > 0 }

    /** Whether it is time to ask if a kept picture is still up. */
    fun stale(path: String): Boolean = kept(path)?.let { now() - it.lastModified() >= askAfterMs } ?: false

    /** Asks for it. The file, or null when there is none: then what was kept is deleted. No connection throws and deletes nothing. */
    fun fetch(path: String): File? {
        val f = at(path)
        val had = f.length() > 0
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        if (had) conn.setRequestProperty("If-None-Match", "\"${path.substringAfterLast('/')}\"")
        when (conn.responseCode) {
            200 -> {}
            304 -> return f.also { it.setLastModified(now()) }
            404, 410 -> { f.delete(); return null }
            else -> return if (had) f else null
        }
        folder.mkdirs()
        val part = File.createTempFile("pic", ".part", folder)
        conn.inputStream.use { i -> part.outputStream().use { i.copyTo(it) } }
        if (!part.renameTo(f)) { part.delete(); return null }
        f.setLastModified(now())
        tidy()
        return f
    }

    /** What only the team may see, for this one look: signed in, and kept nowhere. */
    fun <T> look(path: String, use: (File) -> T): T? {
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        for ((k, v) in headers()) conn.setRequestProperty(k, v)
        if (conn.responseCode != 200) return null
        folder.mkdirs()
        val part = File.createTempFile("look", ".part", folder)
        try {
            conn.inputStream.use { i -> part.outputStream().use { i.copyTo(it) } }
            return use(part)
        } finally { part.delete() }
    }

    /** Keeps the folder under 60 MB, the longest unasked-for going first. */
    private fun tidy() {
        val all = folder.listFiles() ?: return
        var over = all.sumOf { it.length() } - (60L shl 20)
        if (over <= 0) return
        // Read once: others may touch the files while they are being sorted.
        for ((f, _) in all.map { it to it.lastModified() }.sortedBy { it.second }) { if (over <= 0) break; over -= f.length(); f.delete() }
    }
}

/**
 * Covers, avatars and banners, kept on the phone ([PictureFiles]). The ones on
 * the screen are kept decoded, no bigger than they are shown.
 */
class Pictures(context: Context, url: (String) -> String, headers: () -> Map<String, String> = { emptyMap() }) {
    private val files = PictureFiles(File(context.cacheDir, "pictures"), url, headers)
    private val asking = HashSet<String>()
    private val decoded = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).coerceIn(16L shl 20, 96L shl 20).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    /** Width over height of what was shown, so a photo's place is right before it is decoded again. */
    val shapes = mutableStateMapOf<String, Float>()
    /** The colour a picture comes to on the whole, for what stands around it. */
    val tones = mutableStateMapOf<String, Color>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lines = Semaphore(4)
    private val coming = HashMap<String, CompletableDeferred<ImageBitmap?>>()

    /** Pictures asked for and not here yet. */
    val waiting: Int get() = synchronized(coming) { coming.size }

    /** The picture if it is decoded already, at least [side] pixels where it has them. */
    fun ready(path: String, side: Int): ImageBitmap? = decoded.get(key(path, side))

    suspend fun original(path: String): Bitmap? = withContext(Dispatchers.IO) {
        lines.withPermit {
            val file = files.kept(path)?.also { askAgain(path) } ?: files.fetch(path)
            file?.let { BitmapFactory.decodeFile(it.path) }
        }
    }

    suspend fun load(path: String, side: Int): ImageBitmap? {
        val k = key(path, side)
        decoded.get(k)?.let { return it }
        val (wait, mine) = synchronized(coming) {
            coming[k]?.let { it to false } ?: (CompletableDeferred<ImageBitmap?>().also { coming[k] = it } to true)
        }
        if (mine) scope.launch {
            // Whatever goes wrong, nobody is left waiting: the stand-in stays, and the next look tries again.
            val got = runCatching {
                // What only the team sees is looked at and not kept, here or in a file.
                if (path.startsWith("/v1/")) lines.withPermit { files.look(path) { decode(it, bucket(side)) } }
                else lines.withPermit { (files.kept(path)?.also { askAgain(path) } ?: files.fetch(path))?.let { decode(it, bucket(side)) } }?.also { decoded.put(k, it) }
            }.getOrNull()
            synchronized(coming) { coming.remove(k) }
            wait.complete(got)
        }
        return wait.await()?.also { shapes[path] = it.width.toFloat() / it.height; if (path !in tones) tones[path] = toneOf(it) }
    }

    /** Asks whether a picture kept for a while is still up, and lets go of it when it isn't. What is on the screen stays until it is drawn anew. */
    private fun askAgain(path: String) {
        if (!files.stale(path) || !synchronized(asking) { asking.add(path) }) return
        scope.launch {
            val gone = runCatching { lines.withPermit { files.fetch(path) == null } }.getOrDefault(false)
            if (gone) for (side in listOf(160, 480, 1080)) decoded.remove(key(path, side))
            synchronized(asking) { asking.remove(path) }
        }
    }

    private fun decode(f: File, side: Int): ImageBitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) { f.delete(); return null }
        o.inSampleSize = 1
        while (minOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= side) o.inSampleSize *= 2
        o.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(f.path, o)?.asImageBitmap()
    }

    /** From a few points of it: what it comes to, and not which colours are in it. */
    private fun toneOf(image: ImageBitmap): Color {
        val line = IntArray(image.width)
        var r = 0f; var g = 0f; var b = 0f; var n = 0
        for (row in 0 until 12) {
            image.readPixels(line, 0, (image.height - 1) * row / 11, image.width, 1)
            for (i in 0 until 12) { val c = Color(line[(image.width - 1) * i / 11]); r += c.red; g += c.green; b += c.blue; n++ }
        }
        return Color(r / n, g / n, b / n)
    }

    // Three sizes are enough: a face in a list, a tile, a whole screen.
    private fun bucket(side: Int) = if (side <= 160) 160 else if (side <= 480) 480 else 1080
    private fun key(path: String, side: Int) = "$path@${bucket(side)}"
}

val LocalPictures = staticCompositionLocalOf<Pictures?> { null }

/** A picture from Deivox, filling its place; [none] shows until it is there and where there isn't one. */
@Composable
fun Picture(path: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop, none: @Composable BoxScope.() -> Unit = {}) {
    val store = LocalPictures.current
    if (path == null || store == null) return Box(modifier, content = none)
    BoxWithConstraints(modifier) {
        val side = minOf(
            if (constraints.hasBoundedWidth) constraints.maxWidth else 1080,
            if (constraints.hasBoundedHeight) constraints.maxHeight else 1080,
        )
        var image by remember(path) { mutableStateOf(store.ready(path, side)) }
        Work(path, side) { if (image == null) image = store.load(path, side) }
        val now = image
        if (now == null) none() else Image(now, contentDescription = null, contentScale = scale, modifier = Modifier.matchParentSize())
    }
}

// Pictures from the phone ----------------------------------------------------

/** What a picture is for: how wide it goes up, and its shape. */
enum class Frame(val width: Int, val height: Int) { Face(512, 512), Cover(1080, 1080), Banner(1500, 560) }

/** Reads a picture the person picked, turned the way it was taken and no bigger than needed. */
suspend fun readPicture(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
    val source = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
    try {
        android.graphics.ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            val most = maxOf(info.size.width, info.size.height)
            if (most > 2400) d.setTargetSize(
                (info.size.width.toLong() * 2400 / most).toInt().coerceAtLeast(1),
                (info.size.height.toLong() * 2400 / most).toInt().coerceAtLeast(1),
            )
        }
    } catch (e: java.io.IOException) {
        throw ApiException(-1, "bad_picture", "Couldn't open that picture")
    }
}

/** Cuts [left], [top] with [side] pixels across out of a picture, at the size [frame] wants, as a JPEG that fits the server's limit. */
suspend fun cutPicture(from: Bitmap, left: Float, top: Float, across: Float, frame: Frame): ByteArray = withContext(Dispatchers.Default) {
    val w = across.toInt().coerceIn(1, from.width)
    val h = (across * frame.height / frame.width).toInt().coerceIn(1, from.height)
    val x = left.toInt().coerceIn(0, from.width - w)
    val y = top.toInt().coerceIn(0, from.height - h)
    val scale = (frame.width.toFloat() / w).coerceAtMost(1f)
    jpeg(Bitmap.createBitmap(from, x, y, w, h, Matrix().apply { setScale(scale, scale) }, true))
}

suspend fun cutPicture(from: Bitmap, state: CropState, frame: Frame): ByteArray = withContext(Dispatchers.Default) {
    val view = cropView(state, from.width.toFloat(), from.height.toFloat(), frame.width.toFloat(), frame.height.toFloat())
    val out = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.rgb(12, 16, 27))
    canvas.drawBitmap(from, cropMatrix(view, from.width.toFloat(), from.height.toFloat(), frame.width.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    jpeg(out)
}

fun cropMatrix(view: CropView, sourceWidth: Float, sourceHeight: Float, outWidth: Float): Matrix {
    val k = outWidth / view.sw
    return Matrix().apply {
        postTranslate(-sourceWidth / 2f, -sourceHeight / 2f)
        postRotate(view.turn * 90f)
        postTranslate(view.rw / 2f, view.rh / 2f)
        postTranslate(-view.x, -view.y)
        postScale(k, k)
    }
}

/** The best quality that stays under 600 KB. */
fun jpeg(b: Bitmap): ByteArray {
    var quality = 88
    while (true) {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (out.size() < 600 * 1024 || quality <= 40) return out.toByteArray()
        quality -= 12
    }
}
