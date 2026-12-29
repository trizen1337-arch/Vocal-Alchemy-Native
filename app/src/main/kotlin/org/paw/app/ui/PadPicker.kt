package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.paw.app.SongController
import org.paw.app.model.MAX_PADS
import org.paw.app.model.MAX_PADS_FRAMES
import org.paw.app.model.MAX_PAD_FRAMES
import org.paw.app.model.PadPiece
import org.paw.app.model.SAMPLE_RATE
import org.paw.app.model.SegmentKind
import org.paw.app.model.TRACK_BEAT

/**
 * Which pieces of a recording go on which pads. Every piece can be heard the way its pad will play it. The song
 * changes with the button at the bottom and with nothing before it, in one step to undo.
 *
 * @param over starts with the pads that are there being replaced, instead of free ones being filled.
 */
@Composable
internal fun PadPicker(c: SongController, ui: SongUi, trackId: Int, pieces: List<PadPiece>, over: Boolean, onClose: () -> Unit) {
    val beats = c.song.tracks.filter { it.kind == TRACK_BEAT }
    var target by remember { mutableStateOf(beats.find { it.id == ui.beatsTrack }?.id ?: beats.firstOrNull()?.id) }
    val track = beats.find { it.id == target }
    var replacing by remember { mutableStateOf(over) }
    var chosen by remember(pieces) { mutableStateOf(pieces.indices.filter { pieces[it].kind != SegmentKind.Silent }.toSet()) }
    // Null until somebody taps one: as many as there are pieces, from the first on.
    var picked by remember(target) { mutableStateOf<Set<Int>?>(null) }
    var hearing by remember(pieces) { mutableStateOf<Int?>(null) }
    DisposableEffect(c) { onDispose { c.endAudition() } }
    LaunchedEffect(c.tryingOut) { if (!c.tryingOut) hearing = null }

    val wanted = pieces.indices.filter { it in chosen }
    val sounds = wanted.map { pieces[it].sound }
    val pads = track?.samples.orEmpty()
    val swap = replacing && pads.isNotEmpty()
    val places = if (!swap) emptySet() else picked ?: pads.take(sounds.size).map { it.id }.toSet()
    val fill = c.padFill(track?.id, sounds, places)

    fun hear(i: Int) {
        if (hearing == i) { c.endAudition(); hearing = null } else hearing = i.takeIf { c.auditionPad(trackId, pieces[i]) }
    }
    fun put() {
        val done = c.putOnPads(track?.id, sounds, places) ?: return
        val on = c.song.track(done.track)?.name.orEmpty()
        c.message = "${count(done.pads.size)} on $on" + (if (done.left > 0) ", ${done.left} didn't fit" else "") + ". Undo takes ${if (done.pads.size == 1) "it" else "them"} off"
        onClose()
        ui.edit.closeTool()
        ui.beatsPad = done.pads.first()
        ui.beatsTab = BeatsTab.Pads
        ui.openBeats(done.track)
    }

    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).clip(RoundedCornerShape(18.dp)).background(Colors.bg).padding(14.dp).testTag("pad-picker"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pieces to pads", style = NameStyle, maxLines = 1)
            LazyColumn(Modifier.weight(1f, fill = false).testTag("pad-pieces"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (t in beats) NameChip("${t.name} · ${(MAX_PADS - t.samples.size).coerceAtLeast(0)} free", t.id == target, Modifier.testTag("pads-on-${t.id}")) { target = t.id }
                        NameChip("New beat track", track == null, Modifier.testTag("pads-on-new")) { target = null }
                    }
                }
                if (pads.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Segmented(listOf("Fill free pads", "Replace pads"), if (swap) 1 else 0, { replacing = it == 1 }, Modifier.fillMaxWidth().testTag("pads-how"))
                        if (swap) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (p in pads) Toggle(p.name, p.id in places, Colors.warn, { picked = if (p.id in places) places - p.id else places + p.id }, Modifier.testTag("over-${p.id}"))
                            }
                            Text("These get the new sounds. Steps you made with them stay and play the new ones", style = DimStyle)
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${chosen.size} of ${pieces.size} chosen", style = DimStyle, modifier = Modifier.weight(1f))
                        AppButton("All", { chosen = pieces.indices.toSet() }, enabled = chosen.size < pieces.size, height = 40.dp)
                        AppButton("None", { chosen = emptySet() }, enabled = chosen.isNotEmpty(), height = 40.dp)
                    }
                }
                itemsIndexed(pieces) { i, p ->
                    val on = i in chosen
                    fun flip() { chosen = if (on) chosen - i else chosen + i }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Colors.well).clickable { flip() }.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Toggle("${i + 1}", on, Colors.accent, { flip() }, Modifier.testTag("piece-$i").semantics { contentDescription = "Piece ${i + 1}" }, size = 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(formatShortTime(p.start, c.song.sampleRate) + " · " + "%.2f s".format(p.length.toFloat() / SAMPLE_RATE), style = NumberStyle, maxLines = 1)
                            val note = if (p.tooLong) "A pad keeps the first ${MAX_PAD_FRAMES / SAMPLE_RATE} s" else when (p.kind) { SegmentKind.Silent -> "Silent"; SegmentKind.Faint -> "Faint"; else -> null }
                            if (note != null) Text(note, style = DimStyle.copy(color = if (p.tooLong) Colors.warn else Colors.dim), maxLines = 1)
                        }
                        AppButton(if (hearing == i) "Stop" else "Hear", { hear(i) }, Modifier.testTag("hear-$i"), accent = Colors.on, filled = hearing == i, height = 40.dp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(planOf(sounds.size, fill.got.size, fill.replaced, fill.heavy, track?.name), style = DimStyle.copy(color = if (fill.left > 0) Colors.warn else Colors.dim), modifier = Modifier.weight(1f).testTag("pads-plan"))
                // The second half of a long one, for another beat track.
                if (fill.left > 0 && fill.got.isNotEmpty()) AppButton("Those instead", { chosen = wanted.drop(fill.got.size).toSet() }, Modifier.testTag("pads-rest"), height = 40.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Cancel", onClose, Modifier.weight(1f), height = 44.dp)
                AppButton(if (fill.replaced > 0) "Replace ${fill.replaced}" + (if (fill.got.size > fill.replaced) ", add ${fill.got.size - fill.replaced}" else "") else "Put ${fill.got.size} on pads", { put() }, Modifier.weight(1.4f).testTag("pads-apply"), enabled = fill.got.isNotEmpty(), accent = Colors.accent, filled = true, height = 44.dp, padding = 4.dp)
            }
        }
    }
}

private fun count(n: Int) = if (n == 1) "1 piece is" else "$n pieces are"

/** What the button would do, in a line. */
private fun planOf(chosen: Int, fit: Int, replaced: Int, heavy: Boolean, track: String?): String = when {
    chosen == 0 -> "Choose the pieces you want"
    heavy -> (if (fit == 0) "Nothing" else "Only the first $fit") + " fits. Pads hold ${MAX_PADS_FRAMES / SAMPLE_RATE / 60} minutes of recordings in all"
    fit == 0 -> "$track has no free pad. Replace some, or take a new beat track"
    fit < chosen -> "Only the first $fit fit on ${track ?: "one track"}. The other ${chosen - fit} stay off"
    replaced > 0 -> "$replaced ${if (replaced == 1) "pad gets a new sound" else "pads get new sounds"}" + if (fit > replaced) ", ${fit - replaced} go on free pads" else ""
    else -> "In the order they are played. The recording stays as it is"
}
