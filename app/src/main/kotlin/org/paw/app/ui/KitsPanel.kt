package org.paw.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.paw.app.SongController
import org.paw.app.model.Place
import org.paw.app.model.HUMAN_BODY_KIT
import org.paw.app.model.BEATBOX_KIT
import org.paw.app.model.isHumanPercussionKit
import org.paw.app.model.Sample
import org.paw.app.model.Track

// Where drum sounds come from: whole kits, single sounds out of any of them,
// and the musician's own files. A tap puts it on the track and lets it be
// heard; the panel stays, to try the next one. Undo takes it back.

@Composable
private fun trackOrClose(controller: SongController, ui: SongUi, trackId: Int): Track? {
    val track = controller.song.track(trackId)
    if (track == null) LaunchedEffect(Unit) { ui.close() }
    return track
}

@Composable
internal fun KitsPanel(controller: SongController, ui: SongUi, trackId: Int, modifier: Modifier) {
    val track = trackOrClose(controller, ui, trackId) ?: return
    val color = trackColor(track)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        controller.importPads(trackId, uris) { ui.beatsPad = it; ui.beatsTab = BeatsTab.Pads; ui.close() }
    }
    val now = controller.kitOf(track)?.id
    var human by remember(trackId) { mutableStateOf(isHumanPercussionKit(now)) }
    Column(modifier.background(Colors.panel)) {
        PanelHeader("Drum kits", onClose = ui::close)
        if (controller.kits.kit(HUMAN_BODY_KIT) != null) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NameChip("All kits", !human) { human = false }
            NameChip("Human percussion", human) { human = true }
        }
        PanelBody(Modifier.weight(1f)) {
            for (kit in controller.kits.kits.filter { !human || isHumanPercussionKit(it.id) }) {
                val on = kit.id == now
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(CardShape)
                        .background(if (on) color.copy(alpha = 0.24f).compositeOver(Colors.raised) else Colors.raised)
                        .then(if (on) Modifier.border(1.5.dp, color, CardShape) else Modifier)
                        .clickable { controller.setKit(trackId, kit.id) }.testTag("kit-${kit.id}").padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(kit.name, style = NameStyle)
                        Text(kit.line, style = DimStyle)
                    }
                }
                VSpace(8.dp)
            }
            Text("Your steps stay when the kit changes. Sounds of your own stay too.", style = DimStyle, modifier = Modifier.padding(vertical = 6.dp))
            VSpace(6.dp)
            AppButton(
                if (controller.importing) "Adding…" else "+ Your own sounds", enabled = !controller.importing, accent = Colors.accent, filled = true,
                height = 48.dp, modifier = Modifier.fillMaxWidth(), onClick = { picker.launch(arrayOf("audio/*")) },
            )
            VSpace(8.dp)
            AppButton("+ One sound from a kit", height = 48.dp, modifier = Modifier.fillMaxWidth(), onClick = { ui.open(SongPanel.PadSounds(trackId, null)) })
            VSpace(12.dp)
        }
    }
}

/** The places of a kit by what they are. */
private enum class DrumKind(val title: String, vararg val places: Place) {
    Kicks("Kicks", Place.Kick, Place.Kick2),
    Snares("Snares", Place.Snare, Place.Snare2),
    Claps("Claps", Place.Clap, Place.Snap),
    Hats("Hats", Place.Hat, Place.Hat2, Place.OpenHat),
    Lows("808s", Place.Low),
    Toms("Toms", Place.Tom),
    Percussion("Percussion", Place.Rim, Place.Perc, Place.Shaker),
    Cymbals("Cymbals and FX", Place.Crash, Place.Fx),
    Human("Human percussion", *Place.entries.toTypedArray()),
}

@Composable
internal fun PadSoundsPanel(controller: SongController, ui: SongUi, trackId: Int, padId: Int?, modifier: Modifier) {
    val track = trackOrClose(controller, ui, trackId) ?: return
    val pad: Sample? = track.samples.find { it.id == padId }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { controller.importPads(trackId, listOf(it), into = padId) { id -> ui.beatsPad = id; ui.close() } }
    }
    // What it is now comes first.
    var kind by remember(trackId) { mutableStateOf(if ((pad?.take?.startsWith("kit/$HUMAN_BODY_KIT/") == true || pad?.take?.startsWith("kit/$BEATBOX_KIT/") == true)) DrumKind.Human else DrumKind.entries.find { k -> k != DrumKind.Human && k.places.any { it.ordinal == pad?.place } } ?: DrumKind.Kicks) }
    Column(modifier.background(Colors.panel)) {
        PanelHeader(if (pad == null) "Add a sound" else "Sound of ${pad.name}", onClose = ui::close)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppButton(if (controller.importing) "Adding…" else "+ Your own", enabled = !controller.importing, accent = Colors.accent, filled = true, onClick = { picker.launch(arrayOf("audio/*")) })
            HSpace(10.dp)
            Text("Any sound on your phone", style = DimStyle, maxLines = 2, modifier = Modifier.weight(1f))
        }
        val chips = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp).scrollCues(chips, vertical = false, color = Colors.panel).horizontalScroll(chips).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { for (k in DrumKind.entries.filter { it != DrumKind.Human || controller.kits.kit(HUMAN_BODY_KIT) != null }) NameChip(k.title, k == kind) { kind = k } }
        androidx.compose.runtime.key(kind) {
            PanelBody(Modifier.weight(1f)) {
                for (kit in controller.kits.kits.filter { if (kind == DrumKind.Human) isHumanPercussionKit(it.id) else !isHumanPercussionKit(it.id) }) {
                    SectionLabel(kit.name, Modifier.padding(top = 8.dp, bottom = 6.dp))
                    Column(Modifier.fillMaxWidth().card()) {
                        for (place in kind.places) {
                            val on = pad?.take == kit.take(place.ordinal)
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).background(if (on) Colors.accent.copy(alpha = 0.18f) else Colors.raised)
                                    .clickable {
                                        if (pad != null) controller.swapSound(trackId, pad.id, kit, place.ordinal)
                                        // From here on it is about the new one.
                                        else controller.addSound(trackId, kit, place.ordinal)?.let { id -> ui.beatsPad = id; ui.open(SongPanel.PadSounds(trackId, id)) }
                                    }.testTag("sound-${kit.id}-${place.ordinal}").padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text(kit.sounds[place.ordinal], style = NameStyle.copy(color = if (on) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                VSpace(16.dp)
            }
        }
    }
}
