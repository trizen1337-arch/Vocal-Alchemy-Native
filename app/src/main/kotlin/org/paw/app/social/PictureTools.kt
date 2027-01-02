package org.paw.app.social

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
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
fun PicturePick(
    session: SocialSession, frame: Frame, picked: ByteArray?, modifier: Modifier = Modifier, now: String? = null,
    seed: String = "", label: String = "Add a picture", save: (suspend (ByteArray) -> Unit)? = null, onPick: (ByteArray?) -> Unit = {},
) {
    var cutting by remember { mutableStateOf<Bitmap?>(null) }
    var stored by remember { mutableStateOf(false) }
    var existing by remember { mutableStateOf(false) }
    val pickNew = rememberPicturePick(session) { b -> cutting = b; stored = false; existing = false }
    val open: () -> Unit = {
        val bytes = picked
        when {
            save != null && bytes != null -> {
                val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (b == null) session.message = "That picture can't be read here" else { cutting = b; stored = true; existing = false }
            }
            save != null && now != null -> session.call {
                val b = session.pictures.original(now) ?: throw ApiException(-1, "bad_picture", "That picture can't be read here")
                cutting = b; stored = true; existing = true
            }
            else -> pickNew()
        }
    }
    val shape = if (frame == Frame.Face) CircleShape else RoundedCornerShape(18.dp)
    val shown = remember(picked) { picked?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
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
    cutting?.let { b ->
        val send: suspend (ByteArray) -> Unit = save ?: { bytes -> onPick(bytes) }
        Cutter(
            session = session, from = b, frame = frame, stored = stored, existing = existing,
            doneLabel = if (save != null) "Save" else "Use it", onClose = { cutting = null }, onDone = send,
        )
    }
}

/** Placing a picture in its frame: drag it, pinch it, turn it, use it. */
@Composable
private fun Cutter(
    session: SocialSession, from: Bitmap, frame: Frame, stored: Boolean = false, existing: Boolean = false,
    doneLabel: String = "Use it", onClose: () -> Unit, onDone: suspend (ByteArray) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var source by remember(from) { mutableStateOf(from) }
    var kept by remember(from) { mutableStateOf(stored) }
    var old by remember(from) { mutableStateOf(existing) }
    var state by remember(from) { mutableStateOf(CropState()) }
    var saving by remember { mutableStateOf(false) }
    val sw = source.width.toFloat()
    val sh = source.height.toFloat()
    val fw = frame.width.toFloat()
    val fh = frame.height.toFloat()
    val changed = !cropUnchanged(state, sw, sh, fw, fh)
    val title = if (old) when (frame) { Frame.Face -> "Edit picture"; Frame.Banner -> "Edit banner"; Frame.Cover -> "Edit cover" } else "Place it"
    val pickAnother = rememberPicturePick(session) { b ->
        if (!saving) { source = b; state = CropState(); kept = false; old = false }
    }
    val finish: () -> Unit = {
        if (!saving) {
            if (kept && !changed) onClose()
            else {
                saving = true
                val pictureToSave = source
                val cropToSave = state
                scope.launch {
                    try {
                        val bytes = cutPicture(pictureToSave, cropToSave, frame)
                        onDone(bytes)
                        session.offline = false
                        saving = false
                        onClose()
                    } catch (e: IOException) {
                        session.message = session.trouble(e)
                        saving = false
                    }
                }
            }
        }
    }
    Dialog(
        onDismissRequest = { if (!saving) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = !saving, dismissOnClickOutside = false),
    ) {
        Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
            TopBar(title, if (saving) null else onClose, close = true)
            if (old) Text(
                "This is the saved picture. Parts trimmed before can't be brought back.",
                style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val displayedSource = source
                val acceptCrop: (Bitmap, CropState) -> Unit = { picture, crop ->
                    // A queued event from the previous bitmap must not overwrite the reset.
                    if (source === picture && !saving) state = crop
                }
                val tools: @Composable () -> Unit = {
                    key(displayedSource) { CropTools(
                        state = state, changed = changed, saving = saving, doneLabel = doneLabel,
                        onRotate = { if (source === displayedSource && !saving) state = rotateCrop(state, it, sw, sh, fw, fh) },
                        onZoom = { if (source === displayedSource && !saving) state = zoomCrop(state, it, 0.5f, 0.5f, sw, sh, fw, fh) },
                        onReset = { if (source === displayedSource && !saving) state = CropState() },
                        onCancel = { if (!saving) onClose() },
                        onSave = finish,
                        onChoose = { if (!saving) pickAnother() },
                    ) }
                }
                if (maxWidth > maxHeight) Row(Modifier.fillMaxSize()) {
                    CropPreview(displayedSource, frame, state, !saving, acceptCrop, Modifier.weight(1f).fillMaxHeight().padding(12.dp))
                    Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState())) { tools() }
                } else Column(Modifier.fillMaxSize()) {
                    CropPreview(displayedSource, frame, state, !saving, acceptCrop, Modifier.weight(1f).fillMaxWidth().padding(12.dp))
                    tools()
                }
            }
        }
    }
}

@Composable
private fun CropPreview(
    source: Bitmap, frame: Frame, state: CropState, enabled: Boolean, onChange: (Bitmap, CropState) -> Unit, modifier: Modifier = Modifier,
) {
    val current = rememberUpdatedState(state)
    val change = rememberUpdatedState(onChange)
    val active = rememberUpdatedState(enabled)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val view = cropView(state, source.width.toFloat(), source.height.toFloat(), frame.width.toFloat(), frame.height.toFloat())
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = frame.width.toFloat() / frame.height
        val fitW = minOf(maxWidth, maxHeight * ratio).coerceAtLeast(1.dp)
        Canvas(
            Modifier.width(fitW).aspectRatio(ratio)
                .clip(if (frame == Frame.Face) CircleShape else RoundedCornerShape(14.dp))
                .background(Colors.well)
                .semantics { contentDescription = "Picture framing" }
                .pointerInput(source, frame) {
                    detectTransformGestures { centroid, pan, pinch, _ ->
                        if (!active.value) return@detectTransformGestures
                        val srcW = source.width.toFloat()
                        val srcH = source.height.toFloat()
                        val frameW = frame.width.toFloat()
                        val frameH = frame.height.toFloat()
                        change.value(source, previewGestureCrop(current.value, centroid.x, centroid.y, pan.x, pan.y,
                            pinch, size.width.toFloat(), size.height.toFloat(), srcW, srcH, frameW, frameH))
                    }
                },
        ) {
            if (!size.width.isFinite() || !size.height.isFinite() || size.width <= 0f || size.height <= 0f) return@Canvas
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.concat(cropMatrix(view, source.width.toFloat(), source.height.toFloat(), size.width))
                native.drawBitmap(source, 0f, 0f, paint)
                native.restore()
            }
        }
    }
}

@Composable
private fun CropTools(
    state: CropState, changed: Boolean, saving: Boolean, doneLabel: String,
    onRotate: (Int) -> Unit, onZoom: (Float) -> Unit, onReset: () -> Unit, onCancel: () -> Unit, onSave: () -> Unit, onChoose: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.RotateLeft, "Rotate left", { if (!saving) onRotate(-1) }, enabled = !saving, back = Colors.raised, size = 46.dp)
            IconButton(Glyph.RotateRight, "Rotate right", { if (!saving) onRotate(1) }, enabled = !saving, back = Colors.raised, size = 46.dp)
            IconButton(Glyph.Refresh, "Reset", { if (!saving) onReset() }, enabled = !saving && changed, back = Colors.raised, size = 46.dp)
        }
        CropZoom(state.zoom, !saving, onZoom)
        Text("Drag to move, pinch or scroll to zoom", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Push("Cancel", onCancel, Modifier.weight(1f), look = Look.Quiet, enabled = !saving)
            Push(if (saving) "Saving" else doneLabel, onSave, Modifier.weight(1f), enabled = !saving)
        }
        TextAction("Choose another", onChoose, color = if (saving) Colors.dim else Colors.accent)
    }
}

@Composable
private fun CropZoom(zoom: Float, enabled: Boolean, onZoom: (Float) -> Unit) {
    val change = rememberUpdatedState(onZoom)
    val shownZoom = if (zoom.isFinite()) zoom.coerceIn(1f, MAX_PICTURE_ZOOM) else 1f
    val text = "${(shownZoom * 100).roundToInt()}%"
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Zoom", style = Type.small.copy(color = Colors.text), modifier = Modifier.weight(1f))
            Text(text, style = Type.small.copy(fontFeatureSettings = "tnum"))
        }
        Canvas(
            Modifier.fillMaxWidth().height(36.dp)
                .semantics {
                    contentDescription = "Zoom"
                    stateDescription = text
                    progressBarRangeInfo = ProgressBarRangeInfo(shownZoom, 1f..MAX_PICTURE_ZOOM, 0)
                    setProgress { target ->
                        if (enabled && target.isFinite()) change.value(target.coerceIn(1f, MAX_PICTURE_ZOOM))
                        enabled && target.isFinite()
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun at(x: Float): Float {
                        val cap = 14.dp.toPx()
                        return 1f + ((x - cap) / (size.width.toFloat() - 2 * cap).coerceAtLeast(1f)).coerceIn(0f, 1f) * (MAX_PICTURE_ZOOM - 1f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        if (size.width > 0 && down.position.x.isFinite()) change.value(at(down.position.x))
                        drag(down.id) { move ->
                            move.consume()
                            if (size.width > 0 && move.position.x.isFinite()) change.value(at(move.position.x))
                        }
                    }
                },
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val y = size.height / 2f
            val thick = 6.dp.toPx()
            val cap = 14.dp.toPx()
            val x = cap + (size.width - 2 * cap) * ((shownZoom - 1f) / (MAX_PICTURE_ZOOM - 1f))
            drawRoundRect(Colors.up, Offset(0f, y - thick / 2f), Size(size.width, thick), CornerRadius(thick / 2f))
            drawRoundRect(if (enabled) Colors.accent else Colors.dim, Offset(0f, y - thick / 2f), Size(x, thick), CornerRadius(thick / 2f))
            drawCircle(Colors.bg, 11.dp.toPx(), Offset(x, y))
            drawCircle(if (enabled) Colors.accent else Colors.dim, 8.dp.toPx(), Offset(x, y))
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
