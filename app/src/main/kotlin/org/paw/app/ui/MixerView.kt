package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.log10
import kotlinx.coroutines.launch
import org.paw.app.SongController
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.Track
import org.paw.app.model.fxOn

// MIX mode: a channel strip per track, master pinned on the right, and a
// narrow column after the last strip that adds tracks. Every strip, master
// included, gets the same width. When everything fits, a whole number of
// strips fills the row exactly; when it does not, the width leaves about a
// third of the next strip showing at the edge, so the row reads as one that
// goes on. The strips scroll and snap a strip at a time. Tall windows put a
// row of track chips on top to jump along a long song. Short ones (phone
// landscape) spend all the height on the fader: mute and solo sit beside it.

private val GAP = 6.dp
private val STRIP_PAD = 6.dp
private val STRIP_MIN_TALL = 92.dp
private val STRIP_MIN_SHORT = 136.dp
private val INDEX_ROW_H = 52.dp
private val READOUT_H = 28.dp
private val PAN_H = 42.dp
private val ADD_COLUMN_W = 76.dp
private val ControlShape = RoundedCornerShape(Dimens.corner)

@Composable
fun MixerView(
    controller: SongController,
    ui: SongUi,
    short: Boolean,
) {
    val tracks = controller.song.tracks
    val strips = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val openTrack: (Int) -> Unit = {
        selectTrack(controller, ui, it)
        ui.open(SongPanel.Inspector(it))
    }
    val openFx: (Int) -> Unit = {
        selectTrack(controller, ui, it)
        ui.open(SongPanel.Inspector(it, InspectorTab.Fx))
    }
    // A new track lands at the end of the row; bring it on screen.
    val addAudio = {
        controller.addTrack()
        scope.launch { strips.animateScrollToItem(controller.song.tracks.lastIndex) }
        Unit
    }
    val addInstrument = {
        ui.addInstrument(controller)
        selectTrack(controller, ui, ui.beatsTrack!!)
    }
    val addBeat = {
        selectTrack(controller, ui, controller.addBeatTrack())
        scope.launch { strips.animateScrollToItem(controller.song.tracks.lastIndex) }
        Unit
    }
    val addBus: () -> Unit = {
        if (controller.openNewBus(ui)) scope.launch { strips.animateScrollToItem(controller.song.tracks.lastIndex) }
    }

    Column(Modifier.fillMaxSize().background(Colors.bg)) {
        if (!short) {
            StripIndex(tracks, strips, controller.selectedTrack) { i ->
                scope.launch { strips.animateScrollToItem(i) }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // n track strips and the master share the width, with a gap
            // before, between and after them all.
            val minW = if (short) STRIP_MIN_SHORT else STRIP_MIN_TALL
            val stripW = stripWidth(maxWidth, minW, tracks.size)
            Row(Modifier.fillMaxSize()) {
                LazyRow(
                    state = strips,
                    flingBehavior = rememberSnapFlingBehavior(strips),
                    modifier = Modifier.weight(1f).fillMaxHeight().scrollCues(strips, vertical = false),
                    contentPadding = PaddingValues(start = GAP, top = GAP, bottom = GAP, end = GAP),
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { _, track ->
                        ChannelStrip(
                            track, controller, ui, short, stripW,
                            selected = controller.selectedTrack == track.id,
                            onOpen = { openTrack(track.id) },
                            onFx = { openFx(track.id) },
                            onAutomate = {
                                selectTrack(controller, ui, track.id)
                                ui.open(SongPanel.Inspector(track.id, InspectorTab.Automation))
                            },
                        )
                    }
                    item(key = "add") { AddColumn(addAudio, addBeat, addInstrument, addBus) }
                }
                Box(Modifier.padding(top = GAP, bottom = GAP, end = GAP)) {
                    MasterStrip(
                        controller, short, stripW,
                        selected = controller.selectedTrack == MASTER_TRACK_ID,
                        onOpen = { openTrack(MASTER_TRACK_ID) },
                        onFx = { openFx(MASTER_TRACK_ID) },
                        onAddBus = addBus,
                    )
                }
            }
        }
        if (!short) {
            MixForMeRow { ui.mixingOpen = true }
            MasteringRow(controller) { ui.masteringOpen = true }
        }
    }
}

@Composable
private fun MixForMeRow(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(52.dp).background(Colors.panel).clickable(onClick = onOpen).testTag("mix-for-me").padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Mix for me", style = NameStyle)
            Text("Balances every track, and says how", style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Canvas(Modifier.size(18.dp)) { ChevronRightGlyph(Colors.dim) }
    }
}

/** How the song is finished, on or off, and the way to change it. */
@Composable
private fun MasteringRow(controller: SongController, onOpen: () -> Unit) {
    val m = controller.song.master.mastering
    Row(
        Modifier.fillMaxWidth().height(52.dp).background(Colors.panel).clickable(onClick = onOpen).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Mastering", style = NameStyle)
            Text(if (m == null) "Give the song its final sound" else "${m.title} · ${m.step * 10}", style = DimStyle.copy(color = if (m?.on == true) Colors.accent else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (m != null) Switch(m.on, "Mastering", Modifier.testTag("mix-mastering")) { controller.switchMastering(it) }
        else Canvas(Modifier.size(18.dp)) { ChevronRightGlyph(Colors.dim) }
    }
}

/**
 * The width of every strip. A whole number of them and the master fill
 * [width] when the track strips and the add column fit beside the master;
 * otherwise the width is picked so the last strip on screen shows about a
 * third of itself.
 */
private fun stripWidth(width: Dp, minW: Dp, tracks: Int): Dp {
    val slots = ((width - GAP) / (minW + GAP)).toInt().coerceAtLeast(2)
    val whole = (width - GAP * (slots + 1)) / slots
    val viewport = width - whole - GAP
    val content = GAP + (whole + GAP) * tracks + ADD_COLUMN_W + GAP
    if (content <= viewport) return whole
    // k whole track strips, a third of the next, then the master.
    var k = slots - 1
    while (k > 1 && (width - GAP * (k + 2)) / (k + 1.35f) < minW) k--
    return (width - GAP * (k + 2)) / (k + 1.35f)
}

// ------------------------------------------------------------- strip index --

/**
 * Every track as a chip; the ones whose strips are on screen are outlined.
 * A tap scrolls the strips there.
 */
@Composable
private fun StripIndex(
    tracks: List<Track>,
    strips: LazyListState,
    selected: Int?,
    onJump: (Int) -> Unit,
) {
    val chips = rememberLazyListState()
    // A strip counts as shown when most of it is inside the row.
    val shown by remember(strips) {
        derivedStateOf {
            val info = strips.layoutInfo
            info.visibleItemsInfo
                .filter { it.key is Int }
                .filter {
                    val left = maxOf(it.offset, info.viewportStartOffset)
                    val right = minOf(it.offset + it.size, info.viewportEndOffset)
                    right - left > it.size / 2
                }
                .map { it.index }
                .toSet()
        }
    }
    // Keep the outlined chips in view while the strips scroll.
    val first = shown.minOrNull()
    LaunchedEffect(first) {
        if (first == null) return@LaunchedEffect
        val seen = chips.layoutInfo.visibleItemsInfo
        val firstSeen = seen.firstOrNull()?.index ?: 0
        val lastSeen = seen.lastOrNull()?.index ?: 0
        val lastShown = shown.maxOrNull() ?: first
        if (first < firstSeen || lastShown >= lastSeen) chips.animateScrollToItem(first)
    }
    LazyRow(
        state = chips,
        modifier = Modifier.fillMaxWidth().height(INDEX_ROW_H).background(Colors.panel)
            .scrollCues(chips, vertical = false, color = Colors.panel),
        contentPadding = PaddingValues(horizontal = GAP),
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, track ->
            IndexChip(
                track.name,
                outlined = i in shown,
                selected = track.id == selected,
                onClick = { onJump(i) },
            )
        }
    }
}

@Composable
private fun IndexChip(name: String, outlined: Boolean, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(Dimens.touch)
            .widthIn(min = 48.dp, max = 108.dp)
            .clip(CircleShape)
            .background(if (selected) Colors.text else if (outlined) Colors.up else Colors.raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = ButtonStyle.copy(
                color = if (selected) Colors.ink else if (outlined) Colors.text else Colors.dim,
                fontSize = 13.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ------------------------------------------------------------------ strips --

@Composable
private fun StripFrame(
    width: Dp,
    selected: Boolean,
    color: Color,
    master: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .clip(shape)
            .background(if (master) Colors.raised else Colors.panel)
            .then(if (selected) Modifier.border(1.5.dp, color, shape) else Modifier)
            .padding(STRIP_PAD),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** The name, in up to [lines] lines: opens the track's inspector. */
@Composable
private fun StripName(
    name: String,
    color: Color,
    lines: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .height(Dimens.touch)
            .clip(ControlShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            name,
            style = NameStyle.copy(color = color, fontSize = 13.sp, lineHeight = 15.sp),
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Opens the effects. Shows how many are on the track, or offers one. */
@Composable
private fun FxButton(count: Int, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val on = count > 0
    Box(
        modifier.height(36.dp).clip(ControlShape).background(if (on) color.copy(alpha = 0.24f) else Colors.up.copy(alpha = 0.55f))
            .clickable(onClick = onClick).padding(horizontal = 3.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (on) "FX $count" else "+ FX", style = ButtonStyle.copy(color = if (on) color else Colors.dim, fontSize = 12.5.sp), maxLines = 1, softWrap = false) }
}

/** Fader and meter side by side; the drag reports its live gain to [onLive]. */
@Composable
private fun Fader(
    controller: SongController,
    trackId: Int,
    gain: Float,
    onLive: (Float?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GainSlider(controller, trackId, gain, vertical = true, modifier = Modifier.fillMaxHeight(), accent = controller.song.track(trackId)?.let { trackColor(it) } ?: trackColor(trackId), onLive = onLive)
        LiveMeter(controller, trackId, Modifier.fillMaxHeight().padding(vertical = 2.dp).clip(CircleShape), vertical = true, thickness = 7.dp)
    }
}

private fun dbNumber(gain: Float): String =
    if (gain <= 0f) "-inf" else "%+.1f".format(20f * log10(gain))

/**
 * The fader's value; a double tap puts it back to 0 dB. [stacked] sets the
 * unit under the number for a narrow column.
 */
@Composable
private fun DbReadout(
    controller: SongController,
    trackId: Int,
    gain: Float,
    stacked: Boolean,
    modifier: Modifier = Modifier,
) {
    val reset = { controller.updateTrack(trackId) { it.copy(gain = 1f) } }
    if (stacked) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            ValueReadout(dbNumber(gain), style = NumberStyle.copy(fontSize = 12.sp), onReset = reset)
            Text("dB", style = LabelStyle.copy(fontSize = 10.sp))
        }
    } else {
        Box(modifier.height(READOUT_H), contentAlignment = Alignment.Center) {
            ValueReadout(formatDb(gain), style = NumberStyle.copy(fontSize = 12.sp), onReset = reset)
        }
    }
}

@Composable
private fun MuteToggle(track: Track, controller: SongController, modifier: Modifier = Modifier) {
    Toggle("M", track.mute, Colors.warn, modifier = modifier, onClick = {
        controller.updateTrack(track.id) { it.copy(mute = !it.mute) }
    })
}

@Composable
private fun SoloToggle(track: Track, controller: SongController, modifier: Modifier = Modifier) {
    Toggle("S", track.solo, Colors.on, modifier = modifier, onClick = {
        controller.updateTrack(track.id) { it.copy(solo = !it.solo) }
    })
}

@Composable
private fun ChannelStrip(
    track: Track,
    controller: SongController,
    ui: SongUi,
    short: Boolean,
    width: Dp,
    selected: Boolean,
    onOpen: () -> Unit,
    onFx: () -> Unit,
    onAutomate: () -> Unit,
) {
    var liveGain by remember { mutableStateOf<Float?>(null) }
    val gain = liveGain ?: track.gain
    val color = trackColor(track)
    val nameColor = if (track.isBus) Colors.on else color
    StripFrame(width, selected, color) {
        if (short) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StripName(track.name, nameColor, 2, onOpen, Modifier.weight(1f))
                FxButton(track.fxOn, color, onFx)
                TrackActions(track, controller, ui)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Fader(controller, track.id, track.gain, { liveGain = it }, Modifier.fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MuteToggle(track, controller, Modifier.fillMaxWidth())
                    SoloToggle(track, controller, Modifier.fillMaxWidth())
                    Spacer(Modifier.weight(1f))
                    DbReadout(controller, track.id, gain, stacked = true, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(4.dp))
            PanDial(controller, track, PAN_H, beside = true)
        } else {
            StripName(track.name, nameColor, 2, onOpen, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FxButton(track.fxOn, color, onFx, Modifier.weight(1f))
                TrackActions(track, controller, ui)
            }
            Spacer(Modifier.height(4.dp))
            AppButton(
                "Automate", onAutomate, Modifier.fillMaxWidth().testTag("automate-${track.id}"),
                accent = if (track.automated) color else Colors.dim, filled = track.automated, padding = 2.dp, fontSize = 12.sp,
            )
            Spacer(Modifier.height(4.dp))
            PanDial(controller, track, PAN_H, beside = true)
            Spacer(Modifier.height(8.dp))
            Fader(controller, track.id, track.gain, { liveGain = it }, Modifier.weight(1f))
            DbReadout(controller, track.id, gain, stacked = false, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MuteToggle(track, controller, Modifier.weight(1f))
                SoloToggle(track, controller, Modifier.weight(1f))
            }
        }
    }
}

/**
 * The master: the same shape as a track strip so the faders line up, with
 * no pan and no solo.
 */
@Composable
private fun MasterStrip(
    controller: SongController,
    short: Boolean,
    width: Dp,
    selected: Boolean,
    onOpen: () -> Unit,
    onFx: () -> Unit,
    onAddBus: () -> Unit,
) {
    val master = controller.song.master
    var liveGain by remember { mutableStateOf<Float?>(null) }
    val gain = liveGain ?: master.gain
    StripFrame(width, selected, Colors.accent, master = true) {
        if (short) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StripName("Master", Colors.accent, 1, onOpen, Modifier.weight(1f))
                FxButton(master.fxOn, Colors.accent, onFx)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Fader(controller, MASTER_TRACK_ID, master.gain, { liveGain = it }, Modifier.fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    MuteToggle(master, controller, Modifier.fillMaxWidth())
                    Spacer(Modifier.weight(1f))
                    DbReadout(controller, MASTER_TRACK_ID, gain, stacked = true, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(4.dp + PAN_H))
        } else {
            StripName("Master", Colors.accent, 2, onOpen, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            FxButton(master.fxOn, Colors.accent, onFx, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            AppButton("+ Bus", onAddBus, Modifier.fillMaxWidth().testTag("add-bus"), accent = Colors.on, padding = 2.dp)
            // The track strips' pan, so the faders stand level.
            Spacer(Modifier.height(4.dp + PAN_H + 8.dp))
            Fader(controller, MASTER_TRACK_ID, master.gain, { liveGain = it }, Modifier.weight(1f))
            DbReadout(controller, MASTER_TRACK_ID, gain, stacked = false, modifier = Modifier.fillMaxWidth())
            MuteToggle(master, controller, Modifier.fillMaxWidth())
        }
    }
}

/** After the last strip in a short window: a new track of each kind, in
 *  less width than a strip, since the chip row that adds them in a tall
 *  window is not there. */
@Composable
private fun AddColumn(onAddAudio: () -> Unit, onAddBeat: () -> Unit, onAddInstrument: () -> Unit, onAddBus: () -> Unit) {
    Column(
        Modifier.width(ADD_COLUMN_W).fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        AppButton("+ Audio", accent = Colors.accent, onClick = onAddAudio, padding = 4.dp, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
        AppButton("+ Beat", accent = Colors.accent, onClick = onAddBeat, padding = 4.dp, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
        AppButton("+ Keys", accent = Colors.accent, onClick = onAddInstrument, padding = 4.dp, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
        AppButton("+ Bus", accent = Colors.on, onClick = onAddBus, padding = 4.dp, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
    }
}
