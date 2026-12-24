package org.paw.app.social

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.paw.app.ui.Colors

// Getting pictures and sound off the phone.

/** Opens the phone's own photo picker; it hands over the one picture and needs no permission. */
@Composable
fun rememberPicturePick(session: SocialSession, got: suspend (Bitmap) -> Unit): () -> Unit {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) session.call { got(readPicture(context, uri)) } }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** A picture's place in a form: what is there now, and a tap to pick and cut another. */
@Composable
fun PicturePick(session: SocialSession, frame: Frame, picked: ByteArray?, modifier: Modifier = Modifier, now: String? = null, seed: String = "", label: String = "Add a picture", onPick: (ByteArray?) -> Unit) {
    var cutting by remember { mutableStateOf<Bitmap?>(null) }
    val open = rememberPicturePick(session) { cutting = it }
    val shape = if (frame == Frame.Face) CircleShape else RoundedCornerShape(18.dp)
    val shown = remember(picked) { picked?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    Box(modifier.clip(shape).background(Colors.raised).clickable(onClick = open), contentAlignment = Alignment.Center) {
        if (shown != null) Image(shown, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        else if (now != null) Picture(now, Modifier.matchParentSize())
        else if (seed.isNotEmpty() && frame == Frame.Cover) Cover(null, seed, Modifier.matchParentSize(), corner = 0.dp)
        val over = shown != null || now != null || (seed.isNotEmpty() && frame == Frame.Cover)
        Column(
            (if (over) Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(7.dp) else Modifier.padding(10.dp)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (!over) Box(Modifier.size(46.dp).clip(CircleShape).background(Colors.up), contentAlignment = Alignment.Center) { Icon(Glyph.Image, Colors.accent, 22.dp) }
            Text(if (shown != null) "Change it" else label, style = Type.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
        }
    }
    cutting?.let { b -> Cutter(b, frame, { cutting = null }) { onPick(it); cutting = null } }
}

/** Placing a picture in its frame: drag it, pinch it, use it. */
@Composable
private fun Cutter(from: Bitmap, frame: Frame, onClose: () -> Unit, onDone: (ByteArray) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
            TopBar("Place it", onClose, close = true)
            var zoom by remember { mutableFloatStateOf(1f) }
            var x by remember { mutableFloatStateOf(Float.NaN) }
            var y by remember { mutableFloatStateOf(0f) }
            var width by remember { mutableFloatStateOf(1f) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                val image = remember(from) { from.asImageBitmap() }
                Canvas(
                    Modifier.widthIn(max = maxHeight * frame.width / frame.height).fillMaxWidth().aspectRatio(frame.width.toFloat() / frame.height).clipToBounds().background(Colors.well)
                        .pointerInput(from) {
                            detectTransformGestures { at, pan, pinch, _ ->
                                val fit = maxOf(size.width.toFloat() / from.width, size.height.toFloat() / from.height)
                                val was = fit * zoom
                                zoom = (zoom * pinch).coerceIn(1f, 6f)
                                val s = fit * zoom
                                // What is under the fingers stays under them.
                                x = (at.x - (at.x - x) * s / was + pan.x).coerceIn(size.width - from.width * s, 0f)
                                y = (at.y - (at.y - y) * s / was + pan.y).coerceIn(size.height - from.height * s, 0f)
                            }
                        },
                ) {
                    val s = maxOf(size.width / from.width, size.height / from.height) * zoom
                    width = size.width
                    if (x.isNaN()) { x = (size.width - from.width * s) / 2; y = (size.height - from.height * s) / 2 }
                    drawImage(image, dstOffset = IntOffset(x.toInt(), y.toInt()), dstSize = IntSize((from.width * s).toInt(), (from.height * s).toInt()))
                    if (frame == Frame.Face) drawPath(
                        Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addOval(Rect(Offset.Zero, size)) },
                        Colors.bg.copy(alpha = 0.7f),
                    )
                }
            }
            Text("Drag and pinch to place it", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Push("Use it", {
                scope.launch {
                    val s = maxOf(width / from.width, width * frame.height / frame.width / from.height) * zoom
                    onDone(cutPicture(from, -(x.takeIf { !it.isNaN() } ?: 0f) / s, -y / s, width / s, frame))
                }
            }, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

/** A sound file picked from the phone, copied so it stays readable. */
class PickedSound(val file: File, val name: String)

/** Opens the phone's file picker for a song in any common format. */
@Composable
fun rememberSoundPick(session: SocialSession, busy: (Boolean) -> Unit = {}, got: (PickedSound) -> Unit): () -> Unit {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy(true)
        session.call {
            try {
                got(withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "Song"
                    val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "audio" }
                    val folder = File(context.cacheDir, "social-pick").apply { mkdirs() }
                    folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000 }?.forEach { it.delete() }
                    val dest = File(folder, "${System.nanoTime()}.$ext")
                    (context.contentResolver.openInputStream(uri) ?: throw ApiException(-1, "bad_file", "Couldn't open that file")).use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                    if (dest.length() > 400L * 1024 * 1024) { dest.delete(); throw ApiException(-1, "too_big", "That file is over 400 MB") }
                    PickedSound(dest, name)
                })
            } catch (e: SecurityException) {
                throw IOException("Couldn't open that file")
            } finally { busy(false) }
        }
    }
    return { picker.launch(arrayOf("audio/*", "application/ogg")) }
}

/** "My_Song (final).wav" as a title. */
fun titleOf(file: String): String = file.substringBeforeLast('.').replace('_', ' ').trim().take(80)
