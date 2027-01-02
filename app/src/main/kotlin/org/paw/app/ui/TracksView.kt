package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.paw.app.ExportKind
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.PeakData
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.INPUT_CH2
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.INPUT_STEREO
import org.paw.app.model.InputDevice
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.SnapGrid
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track
import org.paw.app.model.barStartFrame
import org.paw.app.model.fxOn
import org.paw.app.model.hasFx

// The Tracks mode: the ruler row, the lanes with their headers, and the
// plus after the last lane. The playhead stands in the middle of the lanes and
// the song slides under it.

internal fun tracksHeaderWidth(compact: Boolean): Dp = if (compact) 128.dp else 168.dp

private val RULER_H = 34.dp
private val SNAP_W = 46.dp

/** A lane is as tall as its header needs and no taller, so six or seven
 *  tracks are on screen at once; a vertical pinch changes it. */
private val LANE_H = 82.dp
private val LANE_H_SHORT = 64.dp
private val LANE_H_FEW = 104.dp
private val ADD_ROW_H = 60.dp

/** Makes [trackId] the one the panels act on, and the one Beats opens on
 *  when it is one that is played there. */
internal fun selectTrack(controller: SongController, ui: SongUi, trackId: Int) {
    controller.selectedTrack = trackId
    val kind = controller.song.track(trackId)?.kind ?: return
    if ((kind == TRACK_BEAT || kind == TRACK_INSTRUMENT) && ui.beatsTrack != trackId) {
        ui.beatsTrack = trackId
        if (controller.song.pattern(ui.beatsPattern)?.track != trackId) ui.beatsPattern = null
    }
}

// --------------------------------------------------------------- tracks view --

@Composable
internal fun TracksView(
    controller: SongController,
    ui: SongUi,
    tl: TimelineState,
    motion: TimelineMotion,
    peaks: Map<String, PeakData>,
    compact: Boolean,
    short: Boolean,
) {
    val song = controller.song
    val headerW = tracksHeaderWidth(compact)
    val haptics = LocalHapticFeedback.current

    Column(Modifier.fillMaxSize()) {
        RulerRow(controller, ui, tl, motion, headerW)

        BoxWithConstraints(Modifier.weight(1f).clipToBounds()) {
            val base = when {
                short -> LANE_H_SHORT
                // A song that has just begun has room to spare.
                LANE_H_FEW * song.tracks.size + ADD_ROW_H <= maxHeight * 0.75f -> LANE_H_FEW
                else -> LANE_H
            }
            val laneH = base * ui.edit.laneScale
            val density = LocalDensity.current
            val laneHPx = with(density) { laneH.toPx() }
            val headerPx = with(density) { headerW.toPx() }
            val laneScroll = rememberScrollState()
            var viewportPx by remember { mutableIntStateOf(0) }

            // The timeline goes on under the last track: grid and line run the
            // full height, so leftover space reads as workspace. It is as wide
            // as the lanes, so it also reports their width when there are none.
            Canvas(
                Modifier
                    .fillMaxSize()
                    .padding(start = headerW)
                    .onSizeChanged {
                        tl.gapPx = with(density) { START_GAP.toPx() }
                        tl.laneWidthPx = it.width.toFloat()
                    },
            ) {
                drawGrid(tl, song, ui.clockAsTime)
                drawLine(Colors.text, Offset(tl.lineX, 0f), Offset(tl.lineX, size.height), strokeWidth = 1.5.dp.toPx())
            }

            // Under a sheet there is room for one lane: the one it is about.
            val about = (ui.panel as? SongPanel.Inspector)?.trackId.takeIf { compact }
            LaunchedEffect(about, viewportPx, laneHPx) {
                val i = song.tracks.indexOfFirst { it.id == about }
                if (i < 0 || viewportPx <= 0) return@LaunchedEffect
                val top = (i * laneHPx).toInt(); val end = (top + laneHPx).toInt()
                if (top < laneScroll.value || end > laneScroll.value + viewportPx) laneScroll.animateScrollTo(minOf(top, laneScroll.maxValue))
            }

            // What was just added comes into sight.
            var had by remember(controller) { mutableIntStateOf(song.tracks.size) }
            LaunchedEffect(song.tracks.size, viewportPx) {
                if (viewportPx <= 0) return@LaunchedEffect
                val more = song.tracks.size > had
                had = song.tracks.size
                val i = song.tracks.indexOfFirst { it.id == controller.selectedTrack }
                if (!more || i < 0) return@LaunchedEffect
                val top = (i * laneHPx).toInt(); val end = (top + laneHPx).toInt()
                if (top < laneScroll.value || end > laneScroll.value + viewportPx) laneScroll.animateScrollTo(minOf(top, laneScroll.maxValue))
            }

            // The gesture outlives this composition, so it reads the height
            // through state rather than from the first values.
            val laneNow by rememberUpdatedState(laneHPx)
            Column(
                Modifier
                    .fillMaxSize()
                    .testTag("lanes")
                    .onSizeChanged { viewportPx = it.height }
                    .timelineGestures(
                        tl, motion, controller, ui, laneScroll, headerPx,
                        laneHPx = { laneNow },
                        onPickUp = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                        onSelectTrack = { selectTrack(controller, ui, it) },
                    )
                    .scrollCues(laneScroll, vertical = true)
                    .verticalScroll(laneScroll),
            ) {
                song.tracks.forEachIndexed { index, track ->
                    key(track.id) {
                        val selected = controller.selectedTrack == track.id
                        Row(Modifier.fillMaxWidth().height(laneH)) {
                            TrackHeader(track, controller, ui, selected, Modifier.width(headerW).fillMaxHeight())
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                ClipLane(
                                    track, controller, ui, tl, peaks,
                                    laneScroll, index * laneHPx, viewportPx,
                                    trackSelected = selected,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                // The song's first move, offered where the beat will sit.
                                val lane = track.kind == TRACK_AUDIO && track.clips.isEmpty()
                                val backing = track.backing || track.inputDevice == InputDevice.None || track.inputMode == INPUT_NONE
                                if (lane && (backing || index == 0 && song.tracks.all { it.clips.isEmpty() })) {
                                    AppButton(
                                        if (controller.importing) "Importing…" else "+ Add beat",
                                        enabled = !controller.importing,
                                        accent = Colors.accent, outlined = true, height = 44.dp,
                                        onClick = { ui.pickBeat() },
                                        // Beside the line, not under it.
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).background(Colors.bg),
                                    )
                                }
                                if (track.kind == TRACK_INSTRUMENT && track.clips.isEmpty()) {
                                    AppButton(
                                        "Play it in", accent = Colors.accent, filled = true, height = 44.dp,
                                        onClick = { selectTrack(controller, ui, track.id); ui.openBeats(track.id) },
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).background(Colors.bg),
                                    )
                                }
                                // Not while a clip here is selected: the ghost would sit on
                                // its grips.
                                if (track.isBus) {
                                    BusLane(controller, ui, track, tl)
                                } else if (selected && track.kind != TRACK_AUDIO && controller.selectedClip?.first != track.id) {
                                    PatternGhost(controller, ui, tl, track)
                                }
                            }
                        }
                    }
                }
                // Beside it the grid and the line go on: only the button itself covers anything.
                AddButton(controller, ui, Modifier.height(ADD_ROW_H))
                // Room to scroll the last track clear of the floating tools.
                Spacer(Modifier.height(56.dp))
            }
            if (about != null) return@BoxWithConstraints
            PasteChip(controller, ui, tl, laneScroll, laneHPx)
            // On its side a phone has no room for these and an open slider both.
            if (!short || ui.edit.toolFor(controller.selectedClip?.second) == null) {
                ClipToolbar(controller, ui, tl, laneScroll, laneHPx, viewportPx)
            }
        }
    }
}

// ------------------------------------------------------------------ ruler row --

/** The clock and the loop switch over the headers, the ruler over the lanes,
 *  and the magnet at the end of it. */
@Composable
internal fun RulerRow(controller: SongController, ui: SongUi, tl: TimelineState, motion: TimelineMotion, headerW: Dp) {
    Row(Modifier.fillMaxWidth().height(RULER_H).background(Colors.panel), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(headerW).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Clock(controller, ui, tl, Modifier.weight(1f).fillMaxHeight())
            val loop = controller.song.loopEnabled
            IconButton(
                LoopGlyph, onClick = { toggleLoop(controller) }, size = RULER_H, glyphSize = 18.dp,
                tint = if (loop) Colors.green else Colors.dim,
                modifier = Modifier.semantics { contentDescription = if (loop) "Loop, on" else "Loop, off" },
            )
        }
        Ruler(tl, motion, controller, ui, Modifier.weight(1f).fillMaxHeight())
        SnapButton(ui)
    }
}

/** What edits land on: bar, beat, nothing. Lit while it pulls. */
@Composable
private fun SnapButton(ui: SongUi) {
    val on = ui.snap != SnapGrid.Off
    val color = if (on) Colors.accent else Colors.dim
    Row(
        Modifier
            .width(SNAP_W)
            .fillMaxHeight()
            .clickable {
                ui.snap = when (ui.snap) {
                    SnapGrid.Bar -> SnapGrid.Beat
                    SnapGrid.Beat -> SnapGrid.Off
                    SnapGrid.Off -> SnapGrid.Bar
                }
            }
            .semantics { contentDescription = "Snap: ${ui.snap.name}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(16.dp)) { MagnetGlyph(color) }
        Text(
            when (ui.snap) { SnapGrid.Bar -> "Bar"; SnapGrid.Beat -> "Beat"; SnapGrid.Off -> "" },
            style = LabelStyle.copy(color = color, fontSize = 9.sp),
            maxLines = 1, softWrap = false,
        )
    }
}

// -------------------------------------------------------------- track header --

/**
 * The lane's name plate: what the track is, its name, and how it stands. A tap
 * chooses the track, whose controls are then in the row over the transport; a
 * tap on the chosen one opens its settings, and FX its effects.
 */
@Composable
private fun TrackHeader(track: Track, controller: SongController, ui: SongUi, selected: Boolean, modifier: Modifier) {
    val color = trackColor(track)
    val beat = track.kind == TRACK_BEAT
    val armed = track.armed && track.kind == TRACK_AUDIO
    var menu by remember(track.id) { mutableStateOf(false) }
    val show = { selectTrack(controller, ui, track.id); menu = true }
    Row(
        modifier.background(Colors.bg)
            .background(color.copy(alpha = if (selected) 0.26f else 0.09f))
            .combinedClickable(onLongClickLabel = "Track actions", onLongClick = show) {
                if (selected) ui.open(SongPanel.Inspector(track.id)) else selectTrack(controller, ui, track.id)
            }
            .testTag("track-${track.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(3.dp).fillMaxHeight().background(color))
        Spacer(Modifier.width(7.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(Modifier.size(16.dp)) {
                    val tint = if (armed) Colors.red else color
                    when {
                        track.isBus -> FadersGlyph(tint)
                        beat -> PadsGlyph(tint)
                        track.kind == TRACK_INSTRUMENT -> KeysGlyph(if (track.id in controller.soundProblems) Colors.warn else tint)
                        track.backing || track.inputDevice == InputDevice.None || track.inputMode == INPUT_NONE -> WaveGlyph(tint)
                        else -> MicGlyph(tint)
                    }
                }
                Text(track.name, style = NameStyle.copy(fontSize = 14.sp, color = color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val fx = track.fxOn
                val rack = track.rack?.name?.removeSuffix(", changed")
                Chip(if (!track.hasFx) "+ FX" else rack ?: "FX $fx", color, lit = fx > 0) {
                    selectTrack(controller, ui, track.id)
                    ui.open(SongPanel.Inspector(track.id, InspectorTab.Fx))
                }
                if (track.mute) Chip("M", Colors.warn, lit = true) { controller.updateTrack(track.id) { it.copy(mute = false) } }
                if (track.solo) Chip("S", Colors.on, lit = true) { controller.updateTrack(track.id) { it.copy(solo = false) } }
            }
        }
        TrackActions(track, controller, ui, menu, show) { menu = false }
        LiveMeter(controller, track.id, Modifier.fillMaxHeight().padding(vertical = 4.dp), vertical = true, thickness = 3.dp)
        Spacer(Modifier.width(3.dp))
    }
}

/** Both the timeline and mixer use the same actions and touch target. */
@Composable
internal fun TrackActions(track: Track, controller: SongController, ui: SongUi,
                          expanded: Boolean = false, show: (() -> Unit)? = null, close: (() -> Unit)? = null) {
    var local by remember(track.id) { mutableStateOf(false) }
    var palette by remember(track.id) { mutableStateOf(false) }
    val dismiss = { local = false; palette = false; close?.invoke(); Unit }
    val scope = rememberCoroutineScope()
    val busy = controller.status.recording || controller.status.recPending || controller.startingRecord
    val tint = trackColor(track)
    Box {
        IconButton(MoreGlyph, onClick = {
            selectTrack(controller, ui, track.id)
            if (show != null) show() else local = true
        }, tint = Colors.text, glyphSize = 20.dp, size = 40.dp,
            modifier = Modifier.testTag("track-menu-${track.id}").semantics { contentDescription = "Track menu for ${track.name}" })
        DropdownMenu(expanded = expanded || local, onDismissRequest = dismiss, containerColor = Color(0xFF121621),
            shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, Color(0xFF303646)),
            modifier = Modifier.width(224.dp)) {
            @Composable
            fun item(label: String, color: Color = Colors.text, enabled: Boolean = true, action: () -> Unit) = DropdownMenuItem(
                text = { Text(label, style = BodyStyle.copy(fontSize = 16.sp, color = if (enabled) color else Colors.dim)) },
                enabled = enabled, onClick = { dismiss(); action() },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(tint))
                Spacer(Modifier.width(9.dp))
                Text(track.name, style = NameStyle.copy(color = tint), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider(color = Colors.line)
            if (palette) {
                val names = listOf("Violet", "Coral", "Blue", "Gold", "Mint", "Pink", "Lime", "Teal")
                for (row in TrackColors.indices.chunked(4)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    for (index in row) Box(Modifier.size(48.dp).semantics { contentDescription = names[index] }.clickable {
                        controller.updateTrack(track.id) { it.copy(colorIndex = index) }
                        dismiss()
                    }, contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(28.dp)) {
                            drawCircle(TrackColors[index])
                            if (TrackColors[index] == tint) drawCircle(Colors.ink, radius = 4.dp.toPx())
                        }
                    }
                }
                item("Use default color") { controller.updateTrack(track.id) { it.copy(colorIndex = null) } }
            } else {
                val at = controller.song.tracks.indexOfFirst { it.id == track.id }
                item("Effects") { ui.open(SongPanel.Inspector(track.id, InspectorTab.Fx)) }
                if (!track.isBus) item("Duplicate track", enabled = !busy) { controller.duplicateTrack(track.id)?.let { selectTrack(controller, ui, it) } }
                item("Track settings") { ui.open(SongPanel.Inspector(track.id)) }
                item("Automation") { ui.open(SongPanel.Inspector(track.id, InspectorTab.Automation)) }
                item("Routing") { ui.open(SongPanel.Inspector(track.id, InspectorTab.Routing)) }
                HorizontalDivider(color = Colors.line)
                if (at > 0) item("Move up", enabled = !busy) { controller.moveTrack(track.id, -1) }
                if (at in 0 until controller.song.tracks.lastIndex) item("Move down", enabled = !busy) { controller.moveTrack(track.id, 1) }
                item("Rename") { ui.naming = track.id }
                DropdownMenuItem(text = { Text("Change color", style = BodyStyle.copy(fontSize = 16.sp)) },
                    onClick = { palette = true })
                if (!track.isBus && track.clips.isNotEmpty()) {
                    HorizontalDivider(color = Colors.line)
                    val ready = !busy && !controller.exporting && !controller.measuring && !controller.importing
                    item("Export track as M4A", enabled = ready) { scope.launch { controller.exportMixdown(ExportKind.M4a, trackId = track.id) } }
                    item("Export track as WAV", enabled = ready) { scope.launch { controller.exportMixdown(ExportKind.Wav24, trackId = track.id) } }
                }
                HorizontalDivider(color = Colors.line)
                item("Remove", Color(0xFFFF716F), enabled = !busy) {
                    controller.removeTrack(track.id)
                    if (controller.song.track(track.id) == null) controller.message = "${track.name} is gone. Undo brings it back"
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, color: Color, lit: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(26.dp)
            .widthIn(max = 88.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(if (lit) color.copy(alpha = 0.28f) else Colors.raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = ButtonStyle.copy(fontSize = 11.sp, color = if (lit) color else Colors.dim), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** Software input monitoring: the armed input through the chain to the mix. */
@Composable
internal fun MonitorToggle(track: Track, controller: SongController, size: Dp, modifier: Modifier = Modifier) {
    Toggle("", track.monitor, Colors.green, size = size, modifier = modifier, icon = HeadphonesGlyph, onClick = {
        controller.setMonitor(track.id, !track.monitor)
    })
}

// Levels move at the poll rate, so nothing composes on them: the bar reads its
// level itself and repaints alone.
@Composable
internal fun LiveMeter(
    controller: SongController,
    trackId: Int,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    thickness: Dp = 8.dp,
) {
    MeterBar(
        { if (trackId == MASTER_TRACK_ID) controller.masterPeak else controller.meters[trackId] ?: 0f },
        modifier,
        hold = controller.meterHold,
        resetKey = controller.status.transport != TRANSPORT_STOPPED,
        vertical = vertical,
        thickness = thickness,
    )
}

// The badge names the channel, "1", "2", "1+2", or "MIC" for the phone's
// own microphone; the device itself is in the top bar.
internal fun inputBadge(track: Track, device: InputDevice = track.inputDevice): String {
    if (device == InputDevice.None || track.inputMode == INPUT_NONE) return "OFF"
    if (device == InputDevice.Mic) return "MIC"
    return when (track.inputMode) {
        INPUT_CH2 -> "2"
        INPUT_STEREO -> "1+2"
        else -> "1"
    }
}

// ------------------------------------------------------------- pattern ghost --

/**
 * On the selected beat lane: one tap puts the pattern Beats last showed (or
 * the track's first) at the first free bar from the playhead on. Reads the playhead, so it
 * lives apart from the lane and only it follows the clock. While a finger is
 * on it the bar holds still, so the target cannot move under the tap.
 */
@Composable
private fun BoxScope.PatternGhost(controller: SongController, ui: SongUi, tl: TimelineState, track: Track) {
    val patterns = controller.patternsFor(track.id)
    val pattern = patterns.find { it.id == ui.beatsPattern } ?: patterns.firstOrNull() ?: return
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    // The first bar the pattern fits without covering a clip, so the ghost
    // steps past each clip it places instead of stacking another on it.
    val live by remember(controller, track.id, pattern.id) { derivedStateOf { controller.freeBarFor(track.id, pattern.id) } }
    val held = remember(pressed) { live }
    val bar = if (pressed) held else live
    val room = with(LocalDensity.current) { 48.dp.toPx() }
    fun at() = tl.pxOf(controller.song.barStartFrame(bar))
    val sight by remember(tl, controller, bar, room) { derivedStateOf { at() in 0f..tl.laneWidthPx - room } }
    if (!sight) return
    val shape = RoundedCornerShape(Dimens.corner)
    Box(
        Modifier
            .align(Alignment.BottomStart)
            .offset { IntOffset(at().toInt(), 0) }
            .padding(start = 2.dp, bottom = 6.dp)
            .height(Dimens.touch)
            .clip(shape)
            .background(Colors.bg.copy(alpha = 0.88f))
            .drawBehind {
                drawRoundRect(
                    Colors.accent,
                    cornerRadius = CornerRadius(Dimens.corner.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))),
                )
            }
            .clickable(press, LocalIndication.current) { controller.placePatternAt(track.id, pattern.id, bar) }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("+ ${pattern.name}", style = ButtonStyle.copy(color = Colors.accent), maxLines = 1)
    }
}

// ------------------------------------------------------------ overlays -------

/** After a take over the phone's speaker: the beat is in it, and can go. */
@Composable
internal fun SungOpenBanner(controller: SongController, modifier: Modifier) {
    val (trackId, clipId) = controller.sungOpen ?: return
    if (controller.status.recording || controller.status.recPending || controller.startingRecord) return
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.background(Colors.raised, shape).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Sung without headphones, so the beat is in this take", style = BodyStyle, maxLines = 2, modifier = Modifier.weight(1f))
            IconButton(CloseGlyph, onClick = { controller.forgetSungOpen() }, tint = Colors.dim)
        }
        AppButton("Remove the beat", modifier = Modifier.fillMaxWidth().padding(end = 10.dp), accent = Colors.accent, filled = true,
            onClick = { controller.removeBeat(trackId, clipId) })
        Text("The recording is kept. Undo brings it back", style = DimStyle, modifier = Modifier.padding(top = 6.dp))
    }
}

/** What the beat that was just added sounds like, with one tap to take its
 *  tempo. Goes away with a tap on the cross, or when a take starts. */
@Composable
internal fun BeatBanner(controller: SongController, modifier: Modifier) {
    val found = controller.beatFound ?: return
    if (controller.status.recording || controller.status.recPending || controller.startingRecord) return
    val shape = RoundedCornerShape(16.dp)
    fun bpm(v: Float) = if (v == kotlin.math.round(v)) "%.0f".format(v) else "%.2f".format(v).trimEnd('0')
    Column(
        modifier.background(Colors.raised, shape).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "This beat sounds like " + listOfNotNull(found.bpm?.let { "${bpm(it)} BPM" }, found.key?.keyName).joinToString(", "),
                style = BodyStyle, maxLines = 2, modifier = Modifier.weight(1f),
            )
            IconButton(CloseGlyph, onClick = { controller.forgetBeatFound() }, tint = Colors.dim)
        }
        found.bpm?.let { tempo ->
            Row(Modifier.fillMaxWidth().padding(end = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Use ${bpm(tempo)}", modifier = Modifier.weight(1.4f), padding = 6.dp, accent = Colors.accent, filled = true, onClick = { controller.useBeatTempo(tempo) })
                AppButton(bpm(tempo / 2), modifier = Modifier.weight(1f), padding = 6.dp, enabled = tempo / 2 >= 30f, onClick = { controller.useBeatTempo(tempo / 2) })
                AppButton(bpm(tempo * 2), modifier = Modifier.weight(1f), padding = 6.dp, enabled = tempo * 2 <= 300f, onClick = { controller.useBeatTempo(tempo * 2) })
            }
        }
        if (found.key != null) Text("Pitch correction takes this key when you switch it on", style = DimStyle, modifier = Modifier.padding(top = 6.dp, end = 10.dp))
    }
}

@Composable
internal fun MessageBanner(controller: SongController, modifier: Modifier) {
    val msg = controller.message ?: return
    val shape = RoundedCornerShape(Dimens.corner)
    Box(
        modifier
            .background(Colors.up, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        // Neutral: the same line carries news, refusals and errors, and the
        // text says which.
        Text(msg, style = BodyStyle.copy(color = Colors.text), maxLines = 2)
    }
}
