package org.paw.app.social

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.ui.Colors

/** Biggest file accepted from the phone before it is shrunk to Opus. */
private const val MAX_PICK_BYTES = 400L * 1024 * 1024

/**
 * Uploading a song. It can come from any app: an MP3, WAV, M4A, FLAC or OGG
 * from another DAW, picked from the phone, or a mixdown Deivox's own studio
 * made. Either way it goes up as Opus and the original is only read.
 */
@Composable
fun PostScreen(session: SocialSession, file: File?, title: String, mixdowns: () -> List<Mixdown>) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(file) }
    var label by remember { mutableStateOf(file?.name ?: "") }
    var picked by remember { mutableStateOf(false) } // a copy in the cache, cleaned up after
    var copying by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(title) }
    var about by remember { mutableStateOf("") }
    val list = remember { mixdowns() }

    fun clearPick() {
        if (picked) chosen?.delete()
        picked = false
        chosen = null
        label = ""
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        copying = true
        session.call {
            try {
                val shown = displayName(context, uri)
                val ext = shown.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "audio" }
                val dest = File(context.cacheDir, "social-pick/picked.$ext")
                withContext(Dispatchers.IO) {
                    dest.parentFile?.mkdirs()
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw ApiException(-1, "bad_file", "Couldn't open that file")
                    input.use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                }
                if (dest.length() > MAX_PICK_BYTES) {
                    dest.delete()
                    throw ApiException(-1, "too_big", "That file is over 400 MB")
                }
                if (picked) chosen?.takeIf { it != dest }?.delete()
                chosen = dest
                label = shown
                picked = true
                if (name.isBlank()) name = shown.substringBeforeLast('.').replace('_', ' ').trim().take(80)
            } finally {
                copying = false
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar("Upload a song", onBack = { if (!session.uploading) { clearPick(); session.back() } })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val c = chosen
            if (c == null) {
                SourceCard(
                    Glyph.Upload,
                    if (copying) "Opening the file…" else "From your phone",
                    "An MP3, WAV, M4A, FLAC or OGG from any app or DAW",
                ) { if (!copying) picker.launch(arrayOf("audio/*")) }
                SourceCard(Glyph.Mic, "From Deivox studio", "Songs you exported in the studio") {}
                if (list.isEmpty()) {
                    Text("Nothing exported yet. Open a song in the studio and tap Export; the mix shows up here.", style = Type.small)
                }
                for (m in list.take(30)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            chosen = m.file
                            label = m.song
                            picked = false
                            if (name.isBlank()) name = m.song
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(m.song, 48.dp, corner = 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.song, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${m.file.extension.uppercase()} · ${ago(m.modified)}", style = Type.small)
                        }
                    }
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(name.ifBlank { label }, 88.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("%.1f MB".format(c.length() / 1e6), style = Type.small)
                    if (file == null && !session.uploading) {
                        Text("Change", style = Type.title.copy(color = Colors.accent), modifier = Modifier.padding(top = 4.dp).clickable { clearPick() })
                    }
                }
            }
            LabeledInput("Title", name, { name = it }, "Song title", 80)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("About (optional)", style = Type.small.copy(color = Colors.text))
                TextArea(about, { about = it }, "Who's on it, what it's about", 500)
            }
            Text("It goes up as a smaller Opus copy with a 30-second preview, then gets 10 judged listens. Your file stays on your phone as it is.", style = Type.tiny)
            if (session.uploading) {
                Bar(session.uploadProgress)
                Text(if (session.uploadProgress < 0.7f) "Getting it ready…" else "Uploading…", style = Type.small)
                SecondaryButton("Cancel", { session.cancelUpload() }, color = Colors.dim)
            } else {
                PrimaryButton("Post", {
                    session.post(c, name.trim(), about.trim()) { track ->
                        if (picked) c.delete()
                        session.message = "Posted. It's in the judge queue for its 10 listens"
                        session.back()
                        session.open(Route.TrackPage(track.id))
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = name.isNotBlank(), icon = Glyph.Upload)
            }
        }
    }
}

@Composable
private fun SourceCard(g: Glyph, title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).border(1.dp, Colors.line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Colors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(g, Colors.accent, 24.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.title)
            Spacer(Modifier.height(2.dp))
            Text(body, style = Type.small)
        }
    }
}
