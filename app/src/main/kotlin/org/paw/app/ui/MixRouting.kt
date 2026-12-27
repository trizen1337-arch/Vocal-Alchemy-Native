package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.paw.app.SongController
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.MAX_BUSES
import org.paw.app.model.MAX_SENDS
import org.paw.app.model.Send
import org.paw.app.model.Track
import org.paw.app.model.valueAt

internal val Track.automated: Boolean get() =
    gainAutomation.isNotEmpty() || panAutomation.isNotEmpty() || sends.any { it.automation.isNotEmpty() }

/** A new strip opens on the list of tracks it can group. It starts silent
 *  until a source is chosen, so adding a bus never changes the mix. */
internal fun SongController.openNewBus(ui: SongUi): Boolean {
    val id = addBus("Bus")
    if (id == MASTER_TRACK_ID) return false
    selectTrack(this, ui, id)
    ui.open(SongPanel.Inspector(id, InspectorTab.Routing))
    return true
}

private fun Track.withSend(send: Send): Track =
    copy(sends = sends.map { if (it.bus == send.bus) send else it })

/** Even a slider that is still moving when the page closes must leave the
 *  engine on the last committed version, including changes from undo. */
internal fun SongController.restoreMix(trackId: Int) {
    song.track(trackId)?.let { previewMixRouting(it) }
}

@Composable
internal fun MixLinks(controller: SongController, ui: SongUi, track: Track) {
    PanelGroup {
        val lanes = buildList {
            if (track.gainAutomation.isNotEmpty()) add("Volume")
            if (track.panAutomation.isNotEmpty()) add("Pan")
            if (track.sends.any { it.automation.isNotEmpty() }) add("Sends")
        }
        PanelLinkRow("Automation", lanes.joinToString(" · ").ifEmpty { "Off" }, {
            ui.open(SongPanel.Inspector(track.id, InspectorTab.Automation))
        })
        val detail = if (track.isBus) {
            val n = controller.song.tracks.count { t -> t.output == track.id || t.sends.any { it.bus == track.id } }
            if (n == 1) "1 source" else "$n sources"
        } else {
            val output = controller.song.track(track.output)?.name ?: "Master"
            output.take(12) + if (track.sends.isEmpty()) "" else " + ${track.sends.size}"
        }
        PanelLinkRow(if (track.isBus) "Bus inputs" else "Output & sends", detail, {
            ui.open(SongPanel.Inspector(track.id, InspectorTab.Routing))
        })
    }
}

/** A bus owns no clips. Its lane shows its volume over the song and a
 *  shortcut to the tracks feeding it. */
@Composable
internal fun BoxScope.BusLane(controller: SongController, ui: SongUi, track: Track, tl: TimelineState) {
    val points = track.gainAutomation
    val color = trackColor(track.id)
    Canvas(Modifier.fillMaxSize()) {
        clipRect {
            fun at(frame: Long, volume: Float) = Offset(tl.pxOf(frame), size.height * (0.9f - 0.4f * volume))
            var last = at(0, points.firstOrNull()?.value ?: 1f)
            for (point in points) {
                val next = at(point.frame, point.value)
                drawLine(color, last, next, 2.dp.toPx())
                drawCircle(color, 3.dp.toPx(), next)
                last = next
            }
            if (last.x < size.width) drawLine(color.copy(alpha = 0.6f), last, Offset(size.width, last.y), 2.dp.toPx())
        }
    }
    val count = controller.song.tracks.count { t -> t.output == track.id || t.sends.any { it.bus == track.id } }
    AppButton(if (count == 0) "Add inputs" else "Inputs · $count", {
        selectTrack(controller, ui, track.id)
        ui.open(SongPanel.Inspector(track.id, InspectorTab.Routing))
    }, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp), accent = color)
}

@Composable
internal fun MixInspector(controller: SongController, ui: SongUi, p: SongPanel.Inspector, track: Track, modifier: Modifier) {
    key(track.id) {
        val routing = p.tab == InspectorTab.Routing
        var lane by remember { mutableStateOf<MixLane>(MixLane.Volume) }
        Column(modifier) {
            Segmented(
                listOf("Automation", if (track.isBus) "Bus inputs" else "Output & sends"),
                if (routing) 1 else 0,
                { ui.open(p.copy(tab = if (it == 0) InspectorTab.Automation else InspectorTab.Routing)) },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
            if (routing) PanelBody(Modifier.weight(1f)) {
                if (track.isBus) BusInputs(controller, ui, track)
                else Routing(controller, ui, track) {
                    lane = MixLane.SendLevel(it)
                    ui.open(p.copy(tab = InspectorTab.Automation))
                }
            } else {
                val selected = if (lane is MixLane.SendLevel && track.sends.none { lane == MixLane.SendLevel(it.bus) }) MixLane.Volume else lane
                AutomationEditor(controller, track, selected, { lane = it }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BusInputs(controller: SongController, ui: SongUi, bus: Track) {
    val sources = controller.song.tracks.filterNot { it.isBus }
    PanelGroup {
        PanelLinkRow("Bus effects", "${bus.effects.size} FX", {
            ui.open(SongPanel.Inspector(bus.id, InspectorTab.Fx))
        })
        Text("This bus goes to Master. Set shared reverb or delay to fully wet when using sends.", style = DimStyle)
    }
    VSpace(10.dp)
    PanelGroup {
        SectionLabel("Inputs")
        Text("Group moves the output here. Send keeps the output and adds a copy.", style = DimStyle)
        if (sources.isEmpty()) Text("Add a track to feed this bus.", style = BodyStyle)
        for (source in sources) key(source.id) {
            val grouped = source.output == bus.id
            val send = source.sends.find { it.bus == bus.id }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = NameStyle.copy(color = trackColor(source.id)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("To ${controller.song.track(source.output)?.name ?: "Master"}", style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (send == null) {
                    AppButton(if (grouped) "Ungroup" else "Group", {
                        controller.setMixRouting(source.copy(output = if (grouped) MASTER_TRACK_ID else bus.id))
                    }, Modifier.testTag("group-${source.id}"), accent = if (grouped) Colors.on else Colors.text, padding = 10.dp)
                }
                if (!grouped) AppButton(if (send != null) "Edit send" else "+ Send", {
                    if (send == null) controller.setMixRouting(source.copy(sends = source.sends + Send(bus.id, 0.25f)))
                    selectTrack(controller, ui, source.id)
                    ui.open(SongPanel.Inspector(source.id, InspectorTab.Routing))
                }, enabled = send != null || source.sends.size < MAX_SENDS, accent = Colors.accent, padding = 10.dp)
            }
        }
    }
}

@Composable
private fun Routing(controller: SongController, ui: SongUi, track: Track, automate: (Int) -> Unit) {
    val buses = controller.song.tracks.filter { it.isBus }
    val available = buses.filter { bus -> track.sends.none { it.bus == bus.id } }
    PanelGroup {
        SectionLabel("Output")
        Text("Send the whole track to Master or group it through one bus.", style = DimStyle)
        val outputs = listOf(controller.song.master) + available
        val scroll = rememberScrollState()
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).scrollCues(scroll, vertical = false).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (bus in outputs) {
                val current = bus.id == track.output
                AppButton(bus.name, { if (!current) controller.setMixRouting(track.copy(output = bus.id)) },
                    Modifier.widthIn(max = 165.dp).testTag("route-${bus.id}").then(if (current) keepInSight(scroll, bus.id) else Modifier),
                    filled = current, accent = if (current) trackColor(bus.id) else Colors.text)
            }
        }
        if (track.sends.isNotEmpty()) Text("Remove a send before using that bus as the output.", style = DimStyle)
        if (track.output != MASTER_TRACK_ID) PanelLinkRow("Group effects", "Open bus", {
            selectTrack(controller, ui, track.output)
            ui.open(SongPanel.Inspector(track.output, InspectorTab.Fx))
        })
    }
    VSpace(10.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Sends", style = NameStyle, modifier = Modifier.weight(1f))
        if (buses.size < MAX_BUSES) AppButton("+ Bus", { controller.openNewBus(ui) }, accent = Colors.on)
    }
    VSpace(6.dp)
    if (buses.isEmpty()) Text("Create a bus for shared effects, then choose the tracks that feed it.", style = DimStyle)
    else if (track.sends.isEmpty()) Text("A send copies some of the sound to a bus. Start with the effect on that bus set to fully wet.", style = DimStyle)
    for (send in track.sends) {
        val bus = buses.find { it.id == send.bus } ?: continue
        key(send.bus) {
            SendCard(controller, ui, track, send, bus, automate)
            VSpace(8.dp)
        }
    }
    if (track.sends.size < MAX_SENDS) {
        for (bus in available.filter { it.id != track.output }) {
            AppButton("+ Send to ${bus.name}", {
                controller.setMixRouting(track.copy(sends = track.sends + Send(bus.id, 0.25f)))
            }, Modifier.fillMaxWidth().testTag("send-${bus.id}"), accent = trackColor(bus.id))
            VSpace(6.dp)
        }
    }
}

@Composable
private fun SendCard(controller: SongController, ui: SongUi, track: Track, send: Send, bus: Track, automate: (Int) -> Unit) {
    var live by remember(send) { mutableStateOf<Float?>(null) }
    var confirming by remember { mutableStateOf(false) }
    fun restore() {
        if (live != null) controller.restoreMix(track.id)
        live = null
    }
    DisposableEffect(send) { onDispose { restore() } }
    val color = trackColor(bus.id)
    PanelGroup {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(bus.name, style = NameStyle.copy(color = color), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val level = live ?: if (send.automation.isEmpty()) send.gain else send.automation.valueAt(controller.playheadFrame, send.gain)
            Text(formatDb(level), style = NumberStyle)
            IconButton(TrashGlyph, { confirming = true }, tint = Colors.dim,
                modifier = Modifier.semantics { contentDescription = "Remove send to ${bus.name}" })
        }
        if (confirming) ConfirmRow(
            "Remove send and points?", "Remove",
            { controller.setMixRouting(track.copy(sends = track.sends.filterNot { it.bus == bus.id })) },
            { confirming = false },
        )
        if (send.automation.isEmpty()) {
            MiniSlider(
                value = live ?: send.gain,
                onChange = {
                    live = it
                    controller.previewMixRouting(track.withSend(send.copy(gain = it)))
                },
                onCommit = {
                    val gain = live
                    live = null
                    if (gain != null) controller.setMixRouting(track.withSend(send.copy(gain = gain)))
                },
                onReset = { controller.setMixRouting(track.withSend(send.copy(gain = 0.25f))) },
                onCancel = ::restore,
                modifier = Modifier.fillMaxWidth().testTag("send-level-${bus.id}"),
                accent = color,
            )
        } else Text("Level follows the automation curve.", style = DimStyle)
        Segmented(listOf("Pre-fader", "Post-fader"), if (send.pre) 0 else 1, {
            controller.setMixRouting(track.withSend(send.copy(pre = it == 0)))
        }, Modifier.fillMaxWidth())
        Text(if (send.pre) "Independent of the track fader." else "Follows the track fader.", style = DimStyle, modifier = Modifier.padding(vertical = 6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Bus FX", {
                selectTrack(controller, ui, bus.id)
                ui.open(SongPanel.Inspector(bus.id, InspectorTab.Fx))
            }, Modifier.weight(1f), padding = 6.dp)
            AppButton(if (send.automation.isEmpty()) "Automate" else "Edit curve", { automate(bus.id) },
                Modifier.weight(1f).testTag("automate-send-${bus.id}"), accent = color, padding = 6.dp)
        }
    }
}
