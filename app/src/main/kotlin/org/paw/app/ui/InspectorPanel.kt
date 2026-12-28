package org.paw.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.INPUT_CH1
import org.paw.app.model.INPUT_CH2
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.INPUT_STEREO
import org.paw.app.model.InputDevice
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track

// One track at a time, on the page that the row over the transport has chosen:
// the track itself, its tuning or its effects. Its mute, solo and headphones
// are in that same row and not here a second time. The master gets the same
// panel with its output where an audio track has its input.

@Composable
internal fun InspectorPanel(
    controller: SongController,
    ui: SongUi,
    p: SongPanel.Inspector,
    compact: Boolean,
    modifier: Modifier,
) {
    val track = controller.song.track(p.trackId)
    if (track == null) {
        // Removed under the panel (undo of an add, or Remove itself).
        LaunchedEffect(p.trackId) { ui.close() }
        return
    }
    val tab = when {
        p.tab == InspectorTab.Tune && (track.kind != TRACK_AUDIO || track.id == MASTER_TRACK_ID) -> InspectorTab.Track
        track.id == MASTER_TRACK_ID && p.tab in listOf(InspectorTab.Automation, InspectorTab.Routing) -> InspectorTab.Track
        else -> p.tab
    }
    // Next to the timeline the lit track says whose effects these are, and the
    // presets take the line.
    val named = !(ui.mode == SongMode.Tracks && track.id != MASTER_TRACK_ID && tab == InspectorTab.Fx && track.kind == TRACK_AUDIO)
    Column(modifier) {
        if (named) InspectorStrip(controller, ui, p, track)
        when (tab) {
            InspectorTab.Track -> InspectorTrackTab(controller, ui, p, track, Modifier.weight(1f))
            InspectorTab.Tune -> PanelBody(Modifier.weight(1f)) { TunePage(controller, track) }
            InspectorTab.Fx -> InspectorFxTab(controller, track.id, Modifier.weight(1f), onClose = if (named) null else ui::close, onMastering = { ui.masteringOpen = true }, say = p.say)
            InspectorTab.Automation, InspectorTab.Routing -> MixInspector(controller, ui, p, track, Modifier.weight(1f))
        }
    }
}

/** The name, the tracks before and after it, and close. */
@Composable
private fun InspectorStrip(controller: SongController, ui: SongUi, p: SongPanel.Inspector, track: Track) {
    val order = controller.song.tracks.map { it.id } + MASTER_TRACK_ID
    fun step(by: Int) {
        val i = order.indexOf(track.id).coerceAtLeast(0)
        val next = order[(i + by + order.size) % order.size]
        ui.open(p.copy(trackId = next, focusInput = false))
        if (next != MASTER_TRACK_ID) selectTrack(controller, ui, next)
    }
    Row(Modifier.fillMaxWidth().height(46.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            track.name, style = TitleStyle.copy(fontSize = 18.sp, color = trackColor(track.id)),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        IconButton(ChevronLeftGlyph, onClick = { step(-1) }, enabled = order.size > 1, tint = Colors.dim, size = 44.dp, modifier = Modifier.semantics { contentDescription = "Track before" })
        IconButton(ChevronRightGlyph, onClick = { step(+1) }, enabled = order.size > 1, tint = Colors.dim, size = 44.dp, modifier = Modifier.semantics { contentDescription = "Next track" })
        IconButton(CloseGlyph, onClick = ui::close, tint = Colors.dim, size = 44.dp, modifier = Modifier.semantics { contentDescription = "Close" })
    }
}

// ---------------------------------------------------------------- track tab --

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InspectorTrackTab(
    controller: SongController,
    ui: SongUi,
    p: SongPanel.Inspector,
    track: Track,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    val inputView = remember { BringIntoViewRequester() }
    if (p.focusInput) {
        LaunchedEffect(p) { inputView.bringIntoView() }
    }
    val isMaster = track.id == MASTER_TRACK_ID
    Column(
        modifier
            .fillMaxWidth()
            .verticalScrollbar(scroll)
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        LevelCard(controller, track, withPan = !isMaster)
        VSpace(10.dp)
        if (!isMaster) {
            if (!track.isBus) {
                AppButton("Duplicate track", modifier = Modifier.fillMaxWidth(), accent = Colors.accent, onClick = {
                    controller.duplicateTrack(track.id)?.let { id ->
                        ui.open(p.copy(trackId = id, focusInput = false))
                        selectTrack(controller, ui, id)
                    }
                })
                VSpace(10.dp)
            }
            MixLinks(controller, ui, track)
            VSpace(10.dp)
        }
        when {
            isMaster -> PanelGroup {
                val route = controller.outputOptions.find { it.key == controller.activeOutputRoute }?.label
                    ?: if (controller.outputDevice == "") "Automatic" else "Not connected"
                PanelLinkRow("Output", route, onClick = { ui.open(SongPanel.Io) })
            }
            track.kind == TRACK_BEAT -> PanelGroup {
                val n = track.samples.size
                PanelLinkRow("Open in Beats", if (n == 1) "1 sound" else "$n sounds", onClick = { ui.openBeats(track.id) })
            }
            track.kind == TRACK_INSTRUMENT -> PanelGroup {
                PanelLinkRow("Sound", track.sound?.name ?: "None", onClick = { ui.open(SongPanel.Sounds(track.id)) })
                PanelLinkRow("Open the keys", "", onClick = { ui.openBeats(track.id) })
            }
            track.kind == TRACK_AUDIO -> {
                PanelGroup(Modifier.bringIntoViewRequester(inputView)) { InputList(controller, ui, track) }
                VSpace(10.dp)
                PanelGroup {
                    SwitchRow("Armed", "The red button records here", track.armed) { controller.setArmed(track.id, it) }
                    SwitchRow("Backing track", "Record passes over it", track.backing) { controller.setBacking(track.id, it) }
                }
            }
        }
        if (!isMaster) {
            VSpace(10.dp)
            PanelGroup {
                RenameRow(controller, track)
                RemoveRow(controller, ui, track)
            }
        }
    }
}

/** Settings that belong together. */
@Composable
internal fun PanelGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 6.dp), content = content)

@Composable
private fun Divider() {
    Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(Colors.line))
}

/** How loud and where; each goes back to where it started on a double tap. */
@Composable
private fun LevelCard(controller: SongController, track: Track, withPan: Boolean) {
    var liveGain by remember(track.id) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().card().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Volume", style = NameStyle, modifier = Modifier.weight(1f))
                ValueReadout(formatDb(liveGain ?: track.gain), onReset = { if (track.gain != 1f) controller.updateTrack(track.id) { it.copy(gain = 1f) } })
            }
            GainSlider(controller, track.id, track.gain, Modifier.fillMaxWidth(), accent = trackColor(track.id), onLive = { liveGain = it })
        }
        if (withPan) {
            HSpace(18.dp)
            PanDial(controller, track, 54.dp)
        }
    }
}

/** A row that opens somewhere else: label, what is there now, chevron. */
@Composable
internal fun PanelLinkRow(label: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = BodyStyle.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f), maxLines = 1)
        Text(
            detail,
            style = NumberDimStyle.copy(fontSize = 13.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp),
        )
        HSpace(6.dp)
        androidx.compose.foundation.Canvas(Modifier.width(16.dp).height(16.dp)) { ChevronRightGlyph(Colors.dim) }
    }
}

/** Where an audio track records from: each interface's inputs, the phone
 *  mic, or nothing. */
@Composable
private fun InputList(controller: SongController, ui: SongUi, track: Track) {
    val usbOptions = controller.inputOptions.filter { it.device.isUsb }
    // setInput skips the current choice, so a tap on it is no undo step.
    fun choose(device: InputDevice, mode: Int) = controller.setInput(track.id, device, mode)
    SectionLabel("Input", Modifier.padding(top = 6.dp, bottom = 2.dp))
    usbOptions.forEachIndexed { index, opt ->
        val onThis = track.inputDevice == opt.device ||
            (track.inputDevice == InputDevice.AnyUsb && index == 0)
        RadioRow("${opt.label} · Input 1", onThis && track.inputMode == INPUT_CH1) { choose(opt.device, INPUT_CH1) }
        RadioRow("${opt.label} · Input 2", onThis && track.inputMode == INPUT_CH2) { choose(opt.device, INPUT_CH2) }
        RadioRow("${opt.label} · Inputs 1+2", onThis && track.inputMode == INPUT_STEREO, detail = "stereo") {
            choose(opt.device, INPUT_STEREO)
        }
    }
    val micOn = track.inputDevice == InputDevice.Mic && track.inputMode != INPUT_NONE
    RadioRow("Phone mic", micOn) { choose(InputDevice.Mic, INPUT_CH1) }
    if (micOn) {
        PanelLinkRow(
            "Mic boost",
            "+%.0f dB".format(controller.micBoostDb),
            onClick = { ui.open(SongPanel.Io) },
            modifier = Modifier.padding(start = 44.dp),
        )
    }
    RadioRow(
        "No input",
        track.inputDevice == InputDevice.None || track.inputMode == INPUT_NONE,
        accent = Colors.dim,
    ) { choose(InputDevice.None, INPUT_NONE) }

    // A saved device that isn't connected right now.
    val resolvable = when (val dev = track.inputDevice) {
        InputDevice.None, InputDevice.Mic -> true
        InputDevice.AnyUsb -> usbOptions.isNotEmpty()
        is InputDevice.Usb -> usbOptions.any { it.device == dev }
    }
    if (!resolvable && track.inputMode != INPUT_NONE) {
        val savedName = (track.inputDevice as? InputDevice.Usb)?.name ?: "Interface"
        Text(
            "$savedName is not connected",
            style = DimStyle.copy(color = Colors.red),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun RenameRow(controller: SongController, track: Track) {
    var editing by remember(track.id) { mutableStateOf<String?>(null) }
    val name = editing
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (name == null) {
            Text("Name", style = BodyStyle.copy(fontWeight = FontWeight.Medium), modifier = Modifier.width(64.dp))
            Text(
                track.name,
                style = BodyStyle.copy(color = Colors.dim),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AppButton("Rename", accent = Colors.text, onClick = { editing = track.name })
        } else {
            NameField(name, { editing = it }, Modifier.weight(1f), maxLength = 24)
            AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), onClick = {
                controller.renameTrack(track.id, name)
                editing = null
            })
            IconButton(CloseGlyph, onClick = { editing = null }, tint = Colors.dim)
        }
    }
}

/** Last in the panel and quiet until asked. Undo brings the track back,
 *  but it still asks first: a track can hold a lot of work. */
@Composable
private fun RemoveRow(controller: SongController, ui: SongUi, track: Track) {
    var confirming by remember(track.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        if (confirming) {
            ConfirmRow(
                question = "Remove ${track.name}?",
                confirmLabel = "Remove",
                onConfirm = {
                    controller.removeTrack(track.id)
                    ui.close()
                },
                onCancel = { confirming = false },
            )
        } else {
            AppButton(if (track.isBus) "Remove bus" else "Remove track", accent = Colors.red, onClick = { confirming = true })
        }
    }
}

/** Column body helper for the other panels: the scrolling content area
 *  under a header, padded like the inspector's. */
@Composable
internal fun PanelBody(modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScrollbar(scroll)
            .verticalScroll(scroll)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        content = content,
    )
}

@Composable
internal fun PanelDivider() = Divider()
