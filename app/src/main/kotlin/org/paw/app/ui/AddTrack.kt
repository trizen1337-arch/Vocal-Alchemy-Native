package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController

// Everything a song can get more of is behind one plus under the tracks: this
// is the button, and the window it opens.

/** Stands where the next track would be. */
@Composable
internal fun AddButton(controller: SongController, ui: SongUi, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Colors.up).clickable(enabled = !controller.importing) { ui.adding = true }
                .testTag("add-track").semantics { contentDescription = "Add a track, or import" },
            contentAlignment = Alignment.Center,
        ) { Canvas(Modifier.size(24.dp)) { PlusGlyph(if (controller.importing) Colors.dim else Colors.text) } }
        controller.importStep?.let { Text(it, style = DimStyle, maxLines = 1) }
    }
}

/** One thing to add. */
@Composable
private fun Choice(glyph: Glyph, color: Color, title: String, about: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Canvas(Modifier.size(23.dp)) { glyph(Colors.ink) } }
    Column(Modifier.weight(1f).padding(start = 16.dp)) {
        Text(title, style = NameStyle.copy(fontSize = 16.sp))
        Text(about, style = DimStyle)
    }
}

@Composable
private fun Tile(glyph: Glyph, title: String, about: String, main: Boolean, modifier: Modifier, tag: String, onClick: () -> Unit) {
    val ink = if (main) Colors.ink else Colors.text
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (main) Colors.accent else Colors.up).clickable(onClick = onClick).testTag(tag).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Canvas(Modifier.padding(bottom = 4.dp).size(24.dp)) { glyph(ink) }
        Text(title, style = NameStyle.copy(fontSize = 16.sp, color = ink))
        Text(about, style = DimStyle.copy(color = if (main) Colors.ink.copy(alpha = 0.78f) else Colors.dim), maxLines = 2)
    }
}

/** What there is to add. Every choice closes the window and leads to where it goes on. */
@Composable
internal fun AddCard(controller: SongController, ui: SongUi, short: Boolean, modifier: Modifier = Modifier) {
    fun go(what: () -> Unit) { ui.adding = false; ui.mode = SongMode.Tracks; what() }
    Column(modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp, bottom = 5.dp).size(38.dp, 4.dp).clip(CircleShape).background(Colors.line))
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Add to your song", style = TitleStyle.copy(fontSize = 21.sp), modifier = Modifier.weight(1f))
            IconButton(CloseGlyph, onClick = { ui.adding = false }, tint = Colors.dim, glyphSize = 17.dp, modifier = Modifier.semantics { contentDescription = "Close" })
        }
        // On a small screen these scroll; Import stays in sight under them.
        Column(Modifier.weight(1f, fill = false).heightIn(max = if (short) 260.dp else 470.dp).verticalScroll(rememberScrollState())) {
            Choice(MicGlyph, Colors.red, "Voice", "Record, then tune it and add effects") { go { controller.addTrack("Vocal ${controller.song.nextTrackId}"); controller.song.tracks.lastOrNull()?.let { selectTrack(controller, ui, it.id) } } }
            Choice(WaveGlyph, Colors.accent, "Beat", "Put one under your voice, from your files") { go { ui.pickBeat() } }
            Choice(KeysGlyph, Colors.green, "Instrument", "Keys, bass, guitars, strings, horns and synths") { go { ui.addInstrument(controller); selectTrack(controller, ui, ui.beatsTrack!!) } }
            Choice(PadsGlyph, Colors.warn, "Drums", "Kits on pads, and a step grid") { go { pads(controller, ui, controller.addBeatTrack()) } }
            Choice(TuneGlyph, Color(0xFFEE6BB0), "Sampler", "Your own sounds on pads") { go { pads(controller, ui, controller.addBeatTrack(kit = null)) } }
            Choice(FadersGlyph, Colors.on, "Group", "Several tracks through the same effects") { go { controller.openNewBus(ui) } }
        }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(ImportGlyph, "Import", "Tracks, stems or a zip of them", true, Modifier.weight(1f), "import-tracks") { go { ui.pickTracks() } }
            Tile(RecordingsGlyph, "Takes", "Everything recorded in this song", false, Modifier.weight(1f), "open-takes") { go { ui.open(SongPanel.Takes) } }
        }
    }
}

private fun pads(controller: SongController, ui: SongUi, id: Int) {
    selectTrack(controller, ui, id)
    ui.openBeats(id)
    ui.beatsTab = BeatsTab.Pads
}

/** A new name for a track, over whatever is open. */
@Composable
internal fun TrackNaming(controller: SongController, ui: SongUi) {
    val track = ui.naming?.let { controller.song.track(it) } ?: return
    var name by remember(track.id) { mutableStateOf(track.name) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { ui.naming = null }) {
        Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Rename the track", style = TitleStyle.copy(fontSize = 20.sp))
            NameField(name, { name = it }, Modifier.fillMaxWidth(), maxLength = 24)
            AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = { controller.renameTrack(track.id, name); ui.naming = null })
            AppButton("Not now", accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = { ui.naming = null })
        }
    }
}
