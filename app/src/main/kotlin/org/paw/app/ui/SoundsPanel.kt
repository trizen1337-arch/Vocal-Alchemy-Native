package org.paw.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.SongController
import org.paw.app.model.Patch
import org.paw.app.model.Sound
import org.paw.app.model.SoundFont

/** The sounds that come with the app by what they are, each kind in the order
 *  it is shown. */
internal enum class InstrumentKind(val title: String, vararg val sounds: String) {
    Keys("Keys", "Grand piano", "Felt piano", "FM keys", "Real piano", "Rhodes", "Piano", "Dusty piano", "Soft keys", "Electric keys", "Clav", "Harpsichord", "Organ", "Church organ"),
    Bass("Bass", "Slide 808", "Slide 808 dirty", "Round bass", "808", "808 hard", "Sub bass", "Electric bass", "Slide bass", "Double bass", "Synth bass", "Reese bass", "Finger bass", "Upright bass"),
    Bells("Bells", "Night bells", "Vibraphone", "Thumb piano", "Bells", "Music box", "Kalimba", "Glockenspiel", "Marimba", "Vibes", "Steel drum"),
    Plucked("Guitars and plucks", "Live acoustic", "Live electric", "Live steel", "Banjo", "Concert harp", "Analog pluck", "Electric guitar", "Palm mute", "Acoustic guitar", "Pedal steel", "Steel bend", "Jazz guitar", "Pluck", "Nylon guitar", "Steel guitar", "Clean guitar", "Muted guitar", "Harp", "Koto", "Sitar"),
    Strings("Strings and voices", "Soul strings", "Spiccato", "Plucked strings", "Dark choir", "Live fiddle", "Fiddle", "Strings", "Short strings", "Tremolo strings", "Pizzicato", "Violin", "Cello", "Choir pad", "Voices ooh"),
    Winds("Brass and winds", "Brass hits", "Real flute", "Ocarina", "Horn section", "Alto sax", "Muted trumpet", "Brass", "Low brass", "Trumpet", "Synth brass", "Flute", "Pan flute", "Clarinet"),
    Leads("Leads", "Lead", "Whistle lead", "Square lead", "Saw lead", "Super saw"),
    Pads("Pads", "Night pad", "Warm pad", "Glass pad", "Dark pad", "Sweep pad", "Vinyl"),
    Beatbox("Beatbox", "Beatbox Keys"),
}

/** A font with what is in it, or why it can't be read. */
internal class FontList(val font: SoundFont, val patches: List<Patch>, val problem: String? = null)

/**
 * Every sound an instrument track can have: the ones that come with the app
 * and the musician's own SoundFonts. A tap gives the track the sound and lets
 * it be heard; the panel stays, to try the next one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SoundsPanel(controller: SongController, ui: SongUi, trackId: Int, modifier: Modifier) {
    val track = controller.song.track(trackId)
    if (track == null) {
        LaunchedEffect(Unit) { ui.close() }
        return
    }
    val lists = remember { mutableStateOf<List<FontList>?>(null) }
    var find by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<String?>(null) }
    var kind by remember { mutableStateOf<InstrumentKind?>(null) }
    LaunchedEffect(controller.fontsVersion) {
        lists.value = withContext(Dispatchers.IO) {
            controller.sounds.fonts().map { f ->
                runCatching { FontList(f, controller.sounds.patches(f.id)) }.getOrElse { FontList(f, emptyList(), it.message ?: "Can't be read") }
            }
        }
    }
    // Every document: hardly any phone knows what an SF2 is.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { controller.importFont(it) } }

    Column(modifier.background(Colors.panel)) {
        PanelHeader("Sound of ${track.name}", onClose = ui::close)
        val all = lists.value
        if (all == null) {
            Text("Reading the sounds…", style = DimStyle, modifier = Modifier.padding(16.dp))
            return@Column
        }
        if (all.sumOf { it.patches.size } > 24) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Find", style = DimStyle)
                HSpace(10.dp)
                NameField(find, { find = it }, Modifier.weight(1f), maxLength = 40)
                if (find.isNotEmpty()) IconButton(CloseGlyph, onClick = { find = "" }, tint = Colors.dim, glyphSize = 16.dp)
            }
        }
        // All kinds at once: a row that scrolls away hides the horns from who looks for them.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NameChip("All", kind == null) { kind = null }
            for (k in InstrumentKind.entries) NameChip(k.title, k == kind) {
                kind = k.takeIf { kind != k }
                // With nothing written for it yet, the first of the kind can be played at once.
                if (kind != null && controller.patternsFor(trackId).all { it.notes.isEmpty() }) all.find { it.font.builtIn && it.patches.any { patch -> patch.name == k.sounds[0] } }?.let { own ->
                    own.patches.find { it.name == k.sounds[0] }?.let { p -> Sound(own.font.id, p.bank, p.program, p.name).let { controller.setSound(trackId, it); controller.auditionSound(trackId, it) } }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppButton(
                if (controller.importingFont) "Adding…" else "+ Add a SoundFont", enabled = !controller.importingFont, accent = Colors.accent, filled = true,
                onClick = { picker.launch(arrayOf("*/*")) },
            )
            HSpace(10.dp)
            Text("Any .sf2 file you have", style = DimStyle, maxLines = 2, modifier = Modifier.weight(1f))
        }
        val words = find.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("sounds")) {
            for (list in all) {
                val font = list.font
                if (kind != null && !font.builtIn) continue
                val shown = if (words.isEmpty()) list.patches else list.patches.filter { p -> words.all { it in p.name.lowercase() || it in font.name.lowercase() } }
                if (words.isNotEmpty() && shown.isEmpty()) continue
                item(key = "font ${font.id}") {
                    if (!font.builtIn) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(font.name, style = LabelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (!font.builtIn) {
                            Text(sizeOf(font.file.length()), style = NumberDimStyle)
                            IconButton(TrashGlyph, tint = Colors.dim, glyphSize = 18.dp, onClick = { asking = font.id },
                                modifier = Modifier.semantics { contentDescription = "Delete ${font.name}" })
                        }
                    }
                    if (asking == font.id) {
                        // A song that plays it would go silent: those are looked for first.
                        val songs by androidx.compose.runtime.produceState<List<String>?>(null, font.id) { value = controller.songsPlaying(font) }
                        val by = songs
                        if (by != null && by.isEmpty()) ConfirmRow(
                            "No song plays it. Delete?",
                            confirmLabel = "Delete", onConfirm = { controller.deleteFont(font); asking = null }, onCancel = { asking = null },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) else if (by != null) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Played by ${by.take(3).joinToString(", ")}${if (by.size > 3) " and ${by.size - 3} more" else ""}. Give ${if (by.size == 1) "it" else "them"} another sound first.",
                                style = BodyStyle, modifier = Modifier.weight(1f))
                            HSpace(8.dp)
                            AppButton("OK", onClick = { asking = null })
                        }
                    }
                    list.problem?.let { Text(it, style = DimStyle.copy(color = Colors.warn), modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) }
                }
                // Ours are sorted; what a SoundFont has in it only its maker knows.
                val sorted: List<Pair<InstrumentKind?, List<Patch>>> = if (!font.builtIn) listOf(null to shown) else {
                    val named = shown.associateBy { it.name }
                    val kinds: List<Pair<InstrumentKind?, List<Patch>>> = InstrumentKind.entries.filter { kind == null || it == kind }.map { k -> k to k.sounds.mapNotNull { named[it] } }
                    kinds + (null to shown.filter { p -> kind == null && InstrumentKind.entries.none { p.name in it.sounds } })
                }
                for ((of, some) in sorted) {
                    if (some.isEmpty()) continue
                    if (of != null) item(key = "kind ${font.id} ${of.name}") { SectionLabel(of.title, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
                    items(some, key = { "${font.id} ${it.bank} ${it.program}" }) { p ->
                        val sound = Sound(font.id, p.bank, p.program, p.name)
                        val on = track.sound?.let { it.font == font.id && it.bank == p.bank && it.program == p.program } == true
                        Row(
                            Modifier.fillMaxWidth().height(48.dp).background(if (on) Colors.accent.copy(alpha = 0.12f) else Colors.panel)
                                .clickable {
                                    controller.setSound(trackId, sound)
                                    controller.auditionSound(trackId, sound)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(if (on) Colors.accent else Colors.panel))
                            Text(p.name, style = NameStyle.copy(color = if (on) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 13.dp))
                            if (!font.builtIn) Text(if (p.bank == 128) "Drums" else "${p.bank}:${p.program}", style = NumberDimStyle, modifier = Modifier.padding(end = 14.dp))
                        }
                    }
                }
            }
            item { Box(Modifier.height(24.dp)) }
        }
    }
}

private fun sizeOf(bytes: Long): String = if (bytes < 1_048_576) "${(bytes + 1023) / 1024} KB" else "%.0f MB".format(bytes / 1_048_576.0)
