package org.paw.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.Pattern
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.barStartFrame
import org.paw.app.model.framesPerBar

// Beats mode: one beat track's patterns, its step grid, its kit and its pads,
// with the song's transport still underneath. Portrait has room for one of
// the grid, the pads and a pad's own settings at a size a finger can use, so
// it switches between them; landscape is wide enough to keep the pads beside
// either. Pads and grid rows share one order, the kit's. A beat needs no
// recording: the green button sets it going, and what is tapped meanwhile joins
// it. What is played with nothing running can be kept afterwards. Record is for
// the voice here as well.

private val BeatsShape = RoundedCornerShape(Dimens.corner)
private val ROW_H = 52.dp

// Portrait step rows grow to fill the height up to STEP_ROW_MAX. With four
// sounds or fewer, pads at least PADS_MIN tall sit under the grid while the
// rows can stay STEP_ROW_MIN_WITH_PADS or taller.
private val STEP_ROW_MAX = 112.dp
private val STEP_ROW_MIN_WITH_PADS = 56.dp
private val PADS_MIN = 160.dp

@Composable
internal fun BeatsMode(controller: SongController, ui: SongUi, compact: Boolean, short: Boolean, desktop: Boolean = false) {
    val song = controller.song
    val beatTracks = song.tracks.filter { it.kind == TRACK_BEAT }
    val played = song.tracks.filter { it.kind == TRACK_BEAT || it.kind == TRACK_INSTRUMENT }
    // A preview is this mode's sound; leaving the mode ends it.
    DisposableEffect(Unit) {
        controller.putMicAway(true)
        onDispose { controller.stopPreview(); controller.forgetJam(); controller.putMicAway(false) }
    }

    val instrument = played.firstOrNull { it.id == ui.beatsTrack && it.kind == TRACK_INSTRUMENT }
        ?: played.firstOrNull().takeIf { beatTracks.isEmpty() }
    if (instrument != null) {
        KeysMode(controller, ui, instrument, short) { m ->
            TrackChips(
                played.map { it.id to it.name }, instrument.id,
                onSelect = { ui.beatsTrack = it; ui.beatsPattern = null },
                onAdd = { ui.beatsTrack = controller.addBeatTrack(); ui.beatsPattern = null },
                onAddInstrument = { ui.addInstrument(controller) },
                m,
            )
        }
        return
    }
    if (beatTracks.isEmpty()) {
        Column(Modifier.fillMaxSize().background(Colors.bg), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
            AppButton(
                "+ Beat track",
                onClick = { ui.beatsTrack = controller.addBeatTrack(); ui.beatsPattern = null },
                accent = Colors.accent,
                filled = true,
                height = Dimens.touchBig,
                fontSize = 15.sp,
                padding = 28.dp,
            )
            AppButton(
                "+ Instrument",
                onClick = { ui.addInstrument(controller) },
                accent = Colors.accent,
                filled = true,
                height = Dimens.touchBig,
                fontSize = 15.sp,
                padding = 28.dp,
            )
            Text("Keys, bass, strings, horns, guitars, bells and synths", style = DimStyle, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 260.dp))
        }
        return
    }

    val track = beatTracks.firstOrNull { it.id == ui.beatsTrack }
        ?: beatTracks.first { it.id == controller.firstBeatTrack() }
    val patterns = controller.patternsFor(track.id)
    val pattern = patterns.firstOrNull { it.id == ui.beatsPattern } ?: patterns.firstOrNull()
    val samples = track.samples

    // The tools below are about this track.
    LaunchedEffect(track.id) { controller.selectedTrack = track.id }
    LaunchedEffect(controller.partToShow) {
        controller.partToShow?.let { if (song.pattern(it)?.track == track.id) ui.beatsPattern = it }
        controller.partToShow = null
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        controller.importPads(track.id, uris) { ui.beatsPad = it }
    }
    val touch: (Int) -> Unit = { ui.beatsPad = it }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    // With no pattern left (the last one deleted or undone) there is no list.
    LaunchedEffect(pattern == null) { if (pattern == null) listOpen = false }

    val selectTrack: (Int) -> Unit = { id ->
        if (id != track.id) {
            controller.stopPreview()
            ui.beatsTrack = id
            ui.beatsPattern = null
            listOpen = false
        }
    }
    val addTrack = {
        controller.stopPreview()
        ui.beatsTrack = controller.addBeatTrack()
        ui.beatsPattern = null
        listOpen = false
    }
    val addInstrument = {
        controller.stopPreview()
        ui.addInstrument(controller)
        listOpen = false
    }
    // Picking a pattern while one previews keeps the music going on the new one.
    val selectPattern: (Int?) -> Unit = { id ->
        ui.beatsPattern = id
        if (controller.previewing != null) {
            if (id != null) controller.startPreview(track.id, id) else controller.stopPreview()
        }
    }

    val trackChips: @Composable (Modifier) -> Unit = { m ->
        TrackChips(played.map { it.id to it.name }, track.id, selectTrack, addTrack, addInstrument, m)
    }
    val patternRow: @Composable () -> Unit = {
        PatternControls(controller, ui, track.id, pattern, listOpen, onToggleList = { listOpen = !listOpen }, selectPattern)
    }
    val playBeat: @Composable () -> Unit = {
        val going = controller.previewing != null
        PreviewButton(going, Modifier.testTag("beat-play").semantics { contentDescription = if (going) "Stop the beat" else "Play the beat" }) { controller.toggleBeat(track.id, pattern?.id) }
    }
    val patternList: @Composable () -> Unit = {
        if (listOpen && pattern != null) {
            BeatsPatternList(
                controller, track.id, patterns, pattern,
                onSelect = { selectPattern(it); listOpen = false },
                maxHeight = if (short) 168.dp else 288.dp,
            )
        }
    }
    val emptyKit: @Composable (Modifier) -> Unit = { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("No sounds in ${track.name}", style = NameStyle.copy(fontSize = 17.sp), textAlign = TextAlign.Center)
            VSpace(16.dp)
            AppButton("Choose a kit", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, padding = 28.dp,
                onClick = { ui.open(SongPanel.Kits(track.id)) })
            VSpace(10.dp)
            AppButton(if (controller.importing) "Adding…" else "+ Your own sounds", enabled = !controller.importing, height = Dimens.touchBig, fontSize = 15.sp, padding = 28.dp,
                onClick = { picker.launch(arrayOf("audio/*")) })
        }
    }
    val kitChip: @Composable () -> Unit = {
        BeatsChip(controller.kitOf(track)?.name ?: "Kit", open = false, onClick = { ui.open(SongPanel.Kits(track.id)) }, modifier = Modifier.testTag("kit"), maxText = 96.dp)
    }
    val tabs: @Composable (List<BeatsTab>, Modifier) -> Unit = { shown, m ->
        Segmented(
            shown.map { it.name }, selected = shown.indexOf(ui.beatsTab).coerceAtLeast(0),
            onSelect = { ui.beatsTab = shown[it] }, modifier = m,
        )
    }
    val newPatternFromStep: (Int, Int) -> Unit = { sampleId, step ->
        // The empty grid stands for the pattern a first tap creates.
        val id = controller.newPattern(track.id)
        controller.setStep(id, sampleId, step, true, undoable = false)
        ui.beatsPattern = id
    }

    Column(Modifier.fillMaxSize().background(Colors.bg)) {
        if (desktop) {
            // A wide workspace prioritizes the editable channel rows. Keep
            // live pads and detailed sound controls optional instead of
            // spending half the screen on them all the time.
            Row(
                Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel).padding(horizontal = Dimens.gap),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trackChips(Modifier.weight(1f))
                if (samples.isNotEmpty()) {
                    tabs(BeatsTab.entries, Modifier.width(220.dp))
                    kitChip()
                    playBeat()
                }
            }
            Divider()
            if (samples.isEmpty()) {
                emptyKit(Modifier.weight(1f).fillMaxWidth())
            } else {
                val controlsScroll = rememberScrollState()
                Row(
                    Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel)
                        .horizontalScroll(controlsScroll).padding(horizontal = Dimens.gap),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    patternRow()
                    if (pattern != null) {
                        RackLayoutControls(controller, pattern)
                        PlaceButton(controller, track.id, pattern)
                    }
                }
                Divider()
                patternList()
                if (controller.jamTrack == track.id && controller.jamCount >= LEAST_JAM) PadTools(controller, track.id, pattern?.id)
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.weight(1f).fillMaxHeight().padding(Dimens.gap)) {
                        BeatsSteps(
                            controller, track.id, samples, pattern,
                            rowMin = 38.dp, rowMax = 38.dp,
                            onFirstStep = newPatternFromStep, onTouch = touch,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            desktop = true, chosen = ui.beatsPad,
                        )
                    }
                    if (ui.beatsTab != BeatsTab.Steps) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.line))
                        if (ui.beatsTab == BeatsTab.Sound) {
                            PadSound(controller, ui, track, strip = false, Modifier.width(300.dp).fillMaxHeight())
                        } else {
                            Column(Modifier.width(300.dp).fillMaxHeight()) {
                                if (controller.jamTrack != track.id || controller.jamCount < LEAST_JAM)
                                    PadTools(controller, track.id, pattern?.id)
                                BeatsPads(
                                    controller, track.id, samples, pattern,
                                    columns = if (samples.size >= 9) 4 else 2,
                                    modifier = Modifier.weight(1f).fillMaxWidth(), onTouch = touch,
                                )
                            }
                        }
                    }
                }
            }
            return@Column
        }
        if (short) {
            // Landscape: one row of everything, then pads beside the grid.
            val rowScroll = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel)
                    .scrollCues(rowScroll, vertical = false, color = Colors.panel)
                    .horizontalScroll(rowScroll)
                    .padding(horizontal = Dimens.gap),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trackChips(Modifier.widthIn(max = 240.dp))
                if (samples.isNotEmpty()) {
                    tabs(listOf(BeatsTab.Steps, BeatsTab.Sound), Modifier.width(150.dp))
                    playBeat()
                    kitChip()
                    patternRow()
                    if (pattern != null) PlaceButton(controller, track.id, pattern)
                }
            }
            Divider()
            patternList()
            if (samples.isEmpty()) {
                emptyKit(Modifier.weight(1f).fillMaxWidth())
            } else {
                if (controller.jamTrack == track.id && controller.jamCount >= LEAST_JAM) PadTools(controller, track.id, pattern?.id)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val columns = if (samples.size >= 9) 4 else 2
                    val padsW = if (columns == 4) (maxWidth * 0.42f).coerceIn(240.dp, 380.dp) else (maxWidth * 0.3f).coerceIn(176.dp, 260.dp)
                    Row(Modifier.fillMaxSize()) {
                        BeatsPads(
                            controller, track.id, samples, pattern, columns,
                            modifier = Modifier.width(padsW).fillMaxHeight(),
                            chosen = ui.beatsPad.takeIf { ui.beatsTab == BeatsTab.Sound }, onTouch = touch,
                        )
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.line))
                        if (ui.beatsTab == BeatsTab.Sound) PadSound(controller, ui, track, strip = false, Modifier.weight(1f).fillMaxHeight())
                        else BeatsSteps(
                            controller, track.id, samples, pattern,
                            rowMin = 40.dp, rowMax = 56.dp,
                            onFirstStep = newPatternFromStep, onTouch = touch,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
            return@Column
        }

        // Portrait.
        Row(
            Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel).padding(horizontal = Dimens.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            trackChips(Modifier.weight(1f))
            if (samples.isNotEmpty()) {
                HSpace(Dimens.gap)
                tabs(BeatsTab.entries, Modifier.width(196.dp))
            }
        }
        if (samples.isEmpty()) {
            Divider()
            emptyKit(Modifier.weight(1f).fillMaxWidth().padding(24.dp))
            return@Column
        }
        val rowScroll = rememberScrollState()
        Row(Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel).padding(end = Dimens.gap), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).scrollCues(rowScroll, vertical = false, color = Colors.panel).horizontalScroll(rowScroll).padding(horizontal = Dimens.gap),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                kitChip()
                patternRow()
            }
            playBeat()
        }
        Divider()
        patternList()
        if (ui.beatsTab == BeatsTab.Sound) {
            PadSound(controller, ui, track, strip = true, Modifier.weight(1f).fillMaxWidth())
            return@Column
        }
        if (ui.beatsTab == BeatsTab.Pads) {
            PadTools(controller, track.id, pattern?.id)
            // What is in the beat, while it is being played in. A tap opens it.
            PatternStrip(controller, track.id, samples, pattern, Modifier.fillMaxWidth().height(76.dp).clickable { ui.beatsTab = BeatsTab.Steps }.testTag("beat-strip"))
            Divider()
            BeatsPads(
                controller, track.id, samples, pattern,
                columns = if (samples.size >= 9) 4 else if (samples.size >= 7) 3 else 2,
                modifier = Modifier.weight(1f).fillMaxWidth(), onTouch = touch,
            )
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // A small kit leaves room under its rows. Pads go there, so
                // that space plays instead of sitting empty; the rows give
                // up height to them down to a size a finger still hits.
                val n = samples.size
                val rowH = ((maxHeight - 1.dp - PADS_MIN - BeatsHeadH - Dimens.gap) / n).coerceAtMost(STEP_ROW_MAX)
                val padsBelow = n <= 4 && rowH >= STEP_ROW_MIN_WITH_PADS
                Column(Modifier.fillMaxSize()) {
                    BeatsSteps(
                        controller, track.id, samples, pattern,
                        rowMin = 48.dp, rowMax = STEP_ROW_MAX,
                        onFirstStep = newPatternFromStep, onTouch = touch,
                        modifier = if (padsBelow) Modifier.fillMaxWidth().height(BeatsHeadH + Dimens.gap + rowH * n)
                        else Modifier.weight(1f).fillMaxWidth(),
                    )
                    if (padsBelow) {
                        Divider()
                        PadTools(controller, track.id, pattern?.id)
                        BeatsPads(
                            controller, track.id, samples, pattern, columns = n,
                            modifier = Modifier.weight(1f).fillMaxWidth(), onTouch = touch,
                        )
                    }
                }
            }
        }
        if (pattern != null) {
            Divider()
            Box(Modifier.fillMaxWidth().background(Colors.panel).padding(Dimens.gap)) { PlaceButton(controller, track.id, pattern, Modifier.fillMaxWidth()) }
        }
    }
}

/** Explicit, bounded length and subdivision controls. Existing hits stay at
 * their original ticks; changing resolution does not quantize or move them. */
@Composable
private fun RackLayoutControls(controller: SongController, p: Pattern) {
    fun layout(bars: Int = p.bars, steps: Int = p.stepsPerBeat) =
        controller.setPatternLayout(p.id, p.beats, p.unit, bars, steps, p.grouping)

    // Do not shorten over a populated bar. Existing meter editor remains
    // available for intentional layout changes, and all edits are undoable.
    val canShorten = p.bars > 1 && p.hits.none { it.tick >= (p.bars - 1) * p.ticksPerBar }
    AppButton("− Bar", { layout(bars = p.bars - 1) }, enabled = canShorten, padding = 8.dp, modifier = Modifier.testTag("rack-remove-bar"))
    Text("${p.bars} ${if (p.bars == 1) "bar" else "bars"}", style = NumberStyle, maxLines = 1)
    AppButton("+ Bar", { layout(bars = p.bars + 1) }, enabled = p.bars < 16, accent = Colors.accent, padding = 8.dp, modifier = Modifier.testTag("rack-add-bar"))
    AppButton("− Steps", { layout(steps = p.stepsPerBeat - 1) }, enabled = p.stepsPerBeat > 1, padding = 8.dp, modifier = Modifier.testTag("rack-less-steps"))
    Text("${p.stepsPerBeat}/beat · ${p.steps} total", style = NumberDimStyle, maxLines = 1, modifier = Modifier.testTag("rack-step-count"))
    AppButton("+ Steps", { layout(steps = p.stepsPerBeat + 1) }, enabled = p.stepsPerBeat < 4, accent = Colors.accent, padding = 8.dp, modifier = Modifier.testTag("rack-more-steps"))
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))

/** Fewer than this is trying the pads out, not a beat. */
internal const val LEAST_JAM = 3

/** What happens to what is played, and whether it is tidied. */
@Composable
private fun PadTools(controller: SongController, trackId: Int, patternId: Int?) {
    val going = controller.previewing != null
    val jammed = controller.jamCount.takeIf { controller.jamTrack == trackId && it >= LEAST_JAM }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).background(Colors.panel).padding(horizontal = Dimens.gap),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            when {
                jammed != null -> "You played $jammed hits"
                !going -> "Press play and tap along, or play first and keep it after"
                !controller.writePads -> "Your taps are only heard"
                controller.padCount == 0 -> "Tap the pads. It all joins the beat"
                controller.padCount == 1 -> "1 hit joined"
                else -> "${controller.padCount} hits joined"
            },
            style = DimStyle.copy(color = if (jammed != null || going && controller.writePads && controller.padCount > 0) Colors.on else Colors.dim, fontSize = 12.sp, lineHeight = 15.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
        )
        if (jammed != null) KeepIt(controller) { controller.keepJam(patternId) }
        else Toggle("Write", controller.writePads, Colors.accent, onClick = { controller.writePads(!controller.writePads) },
            modifier = Modifier.semantics { contentDescription = "Taps join the beat" })
        Toggle("Tidy", controller.tidyNotes, Colors.accent, onClick = {
            controller.tidyNotes = !controller.tidyNotes
            controller.message = if (controller.tidyNotes) "What you play is moved onto the steps" else "What you play stays as you play it"
        }, modifier = Modifier.semantics { contentDescription = "Tidy the timing" })
    }
    Divider()
}

/** Makes what was just played part of the song. */
@Composable
internal fun KeepIt(controller: SongController, onKeep: () -> Unit) {
    AppButton("Keep it", onClick = onKeep, accent = Colors.accent, filled = true, modifier = Modifier.testTag("keep-jam"))
    IconButton(CloseGlyph, onClick = { controller.forgetJam() }, tint = Colors.dim, glyphSize = 16.dp, modifier = Modifier.semantics { contentDescription = "Forget it" })
}

/** The beat as it stands, every sound a line, with where it is. */
@Composable
private fun PatternStrip(controller: SongController, trackId: Int, samples: List<org.paw.app.model.Sample>, pattern: Pattern?, modifier: Modifier) {
    val color = controller.song.track(trackId)?.let { trackColor(it) } ?: trackColor(trackId)
    val p = pattern ?: Pattern(id = -1, name = "")
    val rows = remember(samples) { samples.withIndex().associate { it.value.id to it.index } }
    Canvas(modifier.background(Colors.bg).padding(horizontal = Dimens.gap, vertical = 6.dp).semantics { contentDescription = "The beat so far" }) {
        val rowH = size.height / samples.size.coerceAtLeast(4)
        val perTick = size.width / p.lengthTicks
        for (beat in 0..p.bars * p.beats) {
            val x = beat * p.ticksPerBeat * perTick
            val bar = beat % p.beats == 0
            drawLine(if (bar) Colors.dim else Colors.line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth = if (bar) 1.5.dp.toPx() else 1f)
        }
        val w = (p.ticksPerStep * perTick - 1.5.dp.toPx()).coerceAtLeast(2.dp.toPx())
        for (h in p.hits) rows[h.sample]?.let { row ->
            drawRoundRect(
                color, androidx.compose.ui.geometry.Offset((h.tick % p.lengthTicks) * perTick, row * rowH + rowH * 0.1f), androidx.compose.ui.geometry.Size(w, (rowH * 0.8f).coerceAtLeast(2.dp.toPx())),
                androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()),
            )
        }
        // Read while drawing: only the line moves.
        if (pattern != null && controller.previewing == p.id && controller.previewFrame >= 0) {
            val x = ((controller.previewFrame / controller.song.framesPerTick) % p.lengthTicks).toFloat() * perTick
            drawLine(Colors.text, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

/** The tracks that are played by hand, one chip each, and the way to add another. */
@Composable
private fun TrackChips(
    tracks: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onAddInstrument: () -> Unit,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    val chosen = keepInSight(scroll, selected)
    var adding by remember { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f, fill = false).scrollCues(scroll, vertical = false, color = Colors.panel).horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for ((id, name) in tracks) {
                NameChip(name, id == selected, if (id == selected) chosen else Modifier) { onSelect(id) }
            }
        }
        // Stays in sight however many tracks there are.
        Box {
            IconButton(PlusGlyph, onClick = { adding = true }, tint = Colors.accent, glyphSize = 20.dp, modifier = Modifier.testTag("add-played").semantics { contentDescription = "Add drums or an instrument" })
            DropdownMenu(expanded = adding, onDismissRequest = { adding = false }, containerColor = Colors.raised) {
                for ((title, about, add) in listOf(
                    Triple("Drums", "Eight kits, or your own sounds", onAdd),
                    Triple("Instrument", "Keys, bass, strings, horns, guitars, synths", onAddInstrument),
                )) DropdownMenuItem(
                    text = { Column(Modifier.padding(vertical = 6.dp)) { Text(title, style = NameStyle); Text(about, style = DimStyle) } },
                    onClick = { adding = false; add() },
                )
            }
        }
    }
}

/** Pattern picker, meter chip and the pattern's own play button. */
@Composable
private fun PatternControls(
    controller: SongController,
    ui: SongUi,
    trackId: Int,
    pattern: Pattern?,
    listOpen: Boolean,
    onToggleList: () -> Unit,
    onSelect: (Int?) -> Unit,
) {
    if (pattern == null) {
        AppButton(
            "+ Pattern",
            onClick = { onSelect(controller.newPattern(trackId)) },
            accent = Colors.accent,
        )
        return
    }
    BeatsChip(
        pattern.name, open = listOpen, onClick = onToggleList, maxText = 104.dp,
    )
    BeatsChip(
        meterSummary(pattern), open = false, mono = true,
        onClick = { ui.open(SongPanel.Meter(pattern.id)) },
    )
}

/** "7/8 · 2+2+3 · 1 bar": the shape of a pattern in one line. */
internal fun meterSummary(p: Pattern): String = buildString {
    append("${p.beats}/${p.unit}")
    if (p.grouping.size > 1) append(" · ").append(p.grouping.joinToString("+"))
    append(" · ").append(if (p.bars == 1) "1 bar" else "${p.bars} bars")
}

/** A chip that opens something: a list below it, or a panel. */
@Composable
internal fun BeatsChip(
    label: String,
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    maxText: Dp = Dp.Unspecified,
    warn: Boolean = false,
) {
    Row(
        modifier
            .heightIn(min = Dimens.touch)
            .clip(BeatsShape)
            .background(if (open) Colors.up else Colors.raised)
            .then(if (warn) Modifier.border(1.5.dp, Colors.warn, BeatsShape) else Modifier)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = if (mono) NumberStyle.copy(fontSize = 13.sp) else NameStyle.copy(fontSize = 14.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxText),
        )
        HSpace(6.dp)
        Text(
            if (open) "▴" else "▾",
            style = BodyStyle.copy(color = if (open) Colors.accent else Colors.dim, fontSize = 12.sp),
        )
    }
}

/** Plays the pattern alone, looped; green, so it never reads as the song's Play. */
@Composable
internal fun PreviewButton(playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(width = 48.dp, height = Dimens.touch)
            .clip(BeatsShape)
            .background(if (playing) Colors.green else Colors.green.copy(alpha = 0.18f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) { (if (playing) StopGlyph else PlayGlyph)(if (playing) Colors.ink else Colors.green) }
    }
}

/** Puts one clip of the pattern on the track at the first free bar from
 *  the playhead on. Its own composable: the label follows the playhead. */
@Composable
internal fun PlaceButton(controller: SongController, trackId: Int, pattern: Pattern, modifier: Modifier = Modifier) {
    val bar = controller.freeBarFor(trackId, pattern.id)
    AppButton(
        "Place at bar ${bar + 1}",
        onClick = {
            val before = controller.song.track(trackId)?.clips?.size ?: 0
            controller.placePatternAt(trackId, pattern.id, bar)
            if ((controller.song.track(trackId)?.clips?.size ?: 0) > before) {
                controller.message = "${pattern.name} placed at bar ${bar + 1}"
            }
        },
        modifier = modifier,
        accent = Colors.accent,
        filled = true,
    )
}

internal val BeatsLabelW: Dp = 64.dp
