package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.BEATBOX_FONT
import org.paw.app.model.Note
import org.paw.app.model.NoteGrid
import org.paw.app.model.Pattern
import org.paw.app.model.Sound
import org.paw.app.model.Track
import org.paw.app.model.TuneScale
import org.paw.app.model.noteName
import org.paw.app.model.tune

// Beats mode on an instrument track: a keyboard to play, or the notes of a
// part to draw and move. Record on the transport writes down what is played.

private val ROW_H = 52.dp
private val PART_BARS = listOf(1, 2, 4, 8, 16, 32)

/** Low sounds open on the low keys. */
private fun homeKey(sound: Sound?): Int =
    if (sound != null && Regex("bass|808", RegexOption.IGNORE_CASE).containsMatchIn(sound.name)) 24 else 48

/** The steps of each scale the pitch correction knows, from its root. */
private fun stepsOf(scale: TuneScale): Set<Int>? = when (scale) {
    TuneScale.All -> null
    TuneScale.Major -> setOf(0, 2, 4, 5, 7, 9, 11)
    TuneScale.Minor -> setOf(0, 2, 3, 5, 7, 8, 10)
    TuneScale.MajorFive -> setOf(0, 2, 4, 7, 9)
    TuneScale.MinorFive -> setOf(0, 3, 5, 7, 10)
    TuneScale.Blues -> setOf(0, 3, 5, 6, 7, 10)
    TuneScale.Harmonic -> setOf(0, 2, 3, 5, 7, 8, 11)
}

@Composable
internal fun KeysMode(
    controller: SongController,
    ui: SongUi,
    track: Track,
    short: Boolean,
    trackChips: @Composable (Modifier) -> Unit,
) {
    val song = controller.song
    val parts = controller.patternsFor(track.id)
    val part = parts.firstOrNull { it.id == ui.beatsPattern } ?: parts.firstOrNull()
    var notes by ui::keysNotes
    var listOpen by rememberSaveable { mutableStateOf(false) }
    var low by rememberSaveable(track.id) { mutableIntStateOf(homeKey(track.sound)) }
    var grid by rememberSaveable { mutableStateOf(NoteGrid.Sixteenth) }
    val roll = remember(track.id) { RollState() }
    LaunchedEffect(part == null) { if (part == null) listOpen = false }
    // What is chosen goes with the notes themselves: undo can take them away.
    LaunchedEffect(part?.notes) { roll.chosen = roll.chosen.intersect(part?.notes.orEmpty().toSet()) }

    // Record is about the instrument on the screen.
    LaunchedEffect(track.id) { controller.selectedTrack = track.id }
    LaunchedEffect(track.id, track.sound) { controller.openKeys(track.id) }
    LaunchedEffect(track.sound?.font) { if (track.sound?.font == BEATBOX_FONT) low = 48 }
    DisposableEffect(track.id) { onDispose { controller.quietKeys() } }
    LaunchedEffect(controller.partToShow) {
        controller.partToShow?.let { if (song.pattern(it)?.track == track.id) ui.beatsPattern = it }
        controller.partToShow = null
    }

    // The song's key is the one its voices are tuned to. With none, all keys are equal.
    val key = song.tracks.firstNotNullOfOrNull { it.tune }
    val steps = key?.let { stepsOf(it.scale) }
    val inKey: (Int) -> Boolean = { p -> steps == null || (p - key.key).mod(12) in steps }
    val color = trackColor(track)

    val problem = controller.soundProblems[track.id]
    val soundChip: @Composable (Modifier) -> Unit = { m ->
        BeatsChip(
            if (controller.keysLoading) "Loading…" else track.sound?.name ?: "Choose a sound",
            open = false, onClick = { ui.open(SongPanel.Sounds(track.id)) },
            modifier = m.testTag("sound"), maxText = 132.dp, warn = problem != null,
        )
    }
    val partChips: @Composable () -> Unit = {
        if (part != null) {
            BeatsChip(part.name, open = listOpen, onClick = { listOpen = !listOpen }, maxText = 84.dp)
            BarsChip(controller, part)
            val rolling = controller.status.transport != TRANSPORT_STOPPED
            PreviewButton(rolling) { controller.playPart(track.id, part.id) }
        } else if (controller.recordingNotes == null) {
            AppButton("+ Part", onClick = { ui.beatsPattern = controller.newPart(track.id); notes = true }, accent = Colors.accent)
        }
    }
    val switch: @Composable (Modifier) -> Unit = { m ->
        Segmented(listOf("Play", "Notes"), selected = if (notes) 1 else 0, onSelect = { notes = it == 1 }, modifier = m)
    }

    Column(Modifier.fillMaxSize().background(Colors.bg)) {
        if (short) {
            val scroll = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel)
                    .scrollCues(scroll, vertical = false, color = Colors.panel).horizontalScroll(scroll).padding(horizontal = Dimens.gap),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                switch(Modifier.width(140.dp))
                soundChip(Modifier)
                partChips()
                trackChips(Modifier.widthIn(max = 280.dp))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel).padding(horizontal = Dimens.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                trackChips(Modifier.weight(1f))
                HSpace(Dimens.gap)
                switch(Modifier.width(140.dp))
            }
            val scroll = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel)
                    .scrollCues(scroll, vertical = false, color = Colors.panel).horizontalScroll(scroll).padding(horizontal = Dimens.gap),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                soundChip(Modifier)
                partChips()
            }
        }
        Line()
        if (listOpen && part != null) {
            BeatsPatternList(
                controller, track.id, parts, part,
                onSelect = { ui.beatsPattern = it; listOpen = false },
                maxHeight = if (short) 168.dp else 288.dp,
            )
        }
        if (problem != null) {
            Row(
                Modifier.fillMaxWidth().background(Colors.warn.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(problem, style = BodyStyle.copy(fontSize = 14.sp), modifier = Modifier.weight(1f), maxLines = 3)
                HSpace(8.dp)
                AppButton("Sounds", accent = Colors.warn, onClick = { ui.open(SongPanel.Sounds(track.id)) })
            }
        }
        if (!notes) {
            PlayTools(controller, track, low) { low = it }
            if (track.sound?.font == BEATBOX_FONT) Text("Beatbox: MIDI 48–63 · vocal kicks, snares and hats", style = DimStyle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            Line()
            Keyboard(
                lowest = low, rows = if (short) 1 else 2, octaves = if (short) 2 else 1, color = color, inKey = inKey,
                onDown = { p, v, at -> controller.keyDown(track.id, p, v, at) },
                onUp = { p, at -> controller.keyUp(p, at) },
                modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 2.dp).testTag("keyboard"),
            )
        } else if (part == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text("No notes yet", style = NameStyle.copy(fontSize = 17.sp))
                VSpace(8.dp)
                Text("Play the keys and keep it, or draw the notes by hand", style = DimStyle, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp))
                VSpace(18.dp)
                AppButton("Draw notes", accent = Colors.accent, filled = true, height = Dimens.touchBig, padding = 24.dp,
                    onClick = { ui.beatsPattern = controller.newPart(track.id) })
            }
        } else {
            NoteTools(controller, part, roll, grid) { grid = it }
            Line()
            NoteEditor(
                controller, track.id, part, roll, grid, color, inKey, home = homeKey(track.sound) + 12,
                playTick = { playTickOf(controller, track.id, part) },
                modifier = Modifier.weight(1f).testTag("notes"),
            )
            // A part nothing plays is easy to forget.
            if (song.tracks.none { t -> t.clips.any { it.pattern == part.id } }) {
                Line()
                Box(Modifier.fillMaxWidth().background(Colors.panel).padding(Dimens.gap)) {
                    PlaceButton(controller, track.id, part, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Where in the part the song is, or -1 when it isn't playing it. */
private fun playTickOf(controller: SongController, trackId: Int, part: Pattern): Int {
    val s = controller.song
    val at = controller.playheadFrame
    val clip = s.track(trackId)?.clips?.lastOrNull { it.pattern == part.id && at >= it.start && at < it.end } ?: return -1
    return (((at - clip.start + clip.srcStart) / s.framesPerTick) % part.lengthTicks).toInt()
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))

/** The octave, what is being recorded, and whether it is tidied. */
@Composable
private fun PlayTools(controller: SongController, track: Track, low: Int, onLow: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = ROW_H).background(Colors.panel).padding(horizontal = Dimens.gap),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AppButton("−", fontSize = 18.sp, padding = 0.dp, enabled = low > 0, onClick = { onLow(low - 12) },
            modifier = Modifier.width(Dimens.touch).semantics { contentDescription = "Octave down" })
        Text(noteName(low.coerceAtLeast(1).toFloat()).let { if (low == 0) "C-1" else it }, style = NumberStyle.copy(fontSize = 14.sp), textAlign = TextAlign.Center, modifier = Modifier.width(34.dp))
        AppButton("+", fontSize = 18.sp, padding = 0.dp, enabled = low < 96, onClick = { onLow(low + 12) },
            modifier = Modifier.width(Dimens.touch).semantics { contentDescription = "Octave up" })
        val taking = controller.recordingNotes == track.id
        val jammed = controller.jamCount.takeIf { !taking && controller.jamTrack == track.id && it >= LEAST_JAM }
        Text(
            when {
                jammed != null -> "You played $jammed notes"
                !taking -> "Just play, and keep it after. Or press Record"
                controller.status.countdown > 0 -> "Counting in"
                controller.noteCount == 1 -> "1 note"
                else -> "${controller.noteCount} notes"
            },
            style = DimStyle.copy(color = if (taking) Colors.red else if (jammed != null) Colors.on else Colors.dim, fontSize = 12.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        if (jammed != null) KeepIt(controller) { controller.keepJam() } else
        Toggle("Tidy", controller.tidyNotes, Colors.accent, onClick = {
            controller.tidyNotes = !controller.tidyNotes
            controller.message = if (controller.tidyNotes) "What you record is moved onto the sixteenths" else "What you record stays as you play it"
        }, modifier = Modifier.semantics { contentDescription = "Tidy the timing" })
    }
}

/** The grid, and what can be done to the chosen notes. */
@Composable
private fun NoteTools(controller: SongController, part: Pattern, roll: RollState, grid: NoteGrid, onGrid: (NoteGrid) -> Unit) {
    val chosen = roll.chosen
    fun change(f: (Note) -> Note) {
        val next = chosen.associateWith(f)
        controller.editNotes(part.id) { all -> all.map { next[it] ?: it } }
        roll.chosen = next.values.toSet()
    }
    Row(
        Modifier.fillMaxWidth().height(ROW_H).background(Colors.panel).padding(horizontal = Dimens.gap),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var open by remember { mutableStateOf(false) }
        Box {
            BeatsChip(grid.title, open = open, onClick = { open = true }, mono = true)
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Colors.raised) {
                for (g in NoteGrid.entries) DropdownMenuItem(
                    text = { Text(g.title, style = BodyStyle.copy(color = if (g == grid) Colors.accent else Colors.text)) },
                    onClick = { open = false; onGrid(g) },
                )
            }
        }
        if (chosen.isEmpty()) {
            Text("Tap to add a note", style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (part.notes.isNotEmpty()) {
                if (grid != NoteGrid.Free) AppButton("Tidy", padding = 10.dp, onClick = {
                    val was = part.notes
                    controller.tidyPart(part.id, grid)
                    controller.message = if (controller.song.pattern(part.id)?.notes == was) "Every note is on the ${grid.title} grid already" else "Timing moved to ${grid.title}"
                })
                AppButton("All", padding = 10.dp, onClick = { roll.chosen = part.notes.toSet() })
            }
        } else {
            // How hard they are played; the slider shows the hardest.
            var live by remember(chosen) { mutableStateOf<Float?>(null) }
            val top = chosen.maxOf { it.velocity }
            Text("Vol", style = DimStyle)
            MiniSlider(
                value = live ?: (top / 127f), onChange = { live = it.coerceIn(0f, 1f) },
                onCommit = {
                    live?.let { v ->
                        val by = (v * 127).roundToInt() - top
                        if (by != 0) change { it.copy(velocity = (it.velocity + by).coerceIn(1, 127)) }
                    }
                    live = null
                },
                modifier = Modifier.weight(1f),
            )
            Text("${((live ?: (top / 127f)) * 127).roundToInt().coerceAtLeast(1)}", style = NumberDimStyle, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
            IconButton(TrashGlyph, tint = Colors.red, glyphSize = 20.dp, onClick = {
                controller.editNotes(part.id) { all -> all.filterNot { it in chosen } }
                roll.chosen = emptySet()
            }, modifier = Modifier.semantics { contentDescription = "Delete notes" })
            IconButton(CloseGlyph, tint = Colors.dim, glyphSize = 16.dp, onClick = { roll.chosen = emptySet() },
                modifier = Modifier.semantics { contentDescription = "Choose none" })
        }
    }
}

/** How long the part is. */
@Composable
private fun BarsChip(controller: SongController, part: Pattern) {
    var open by remember { mutableStateOf(false) }
    Box {
        BeatsChip(if (part.bars == 1) "1 bar" else "${part.bars} bars", open = open, onClick = { open = true }, mono = true)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Colors.raised) {
            for (n in PART_BARS) DropdownMenuItem(
                text = { Text(if (n == 1) "1 bar" else "$n bars", style = BodyStyle.copy(color = if (n == part.bars) Colors.accent else Colors.text)) },
                onClick = { open = false; controller.setPartBars(part.id, n) },
            )
        }
    }
}
