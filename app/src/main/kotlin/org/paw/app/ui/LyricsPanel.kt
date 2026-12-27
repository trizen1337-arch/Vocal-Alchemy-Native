package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.Track
import org.paw.app.model.VocalPhrase
import org.paw.app.model.fourBarsFrom
import org.paw.app.model.MIN_CLIP_FRAMES
import org.paw.app.model.barBeatAt
import org.paw.app.model.lyricPhrases
import org.paw.app.model.phraseTakes

private enum class Sheet { Read, Time, Record }

private data class Review(val line: Int, val phrase: VocalPhrase, val trackId: Int? = null)

/** With no words yet it is a page to write on; with words it is a reader, which
 *  Edit turns into the page again. The reader follows the song. Timing follows the finger, so the next line can
 *  be marked with the same thumb even when the performer is ahead of the beat.
 *  Selecting a line never seeks beneath a running recording. */
@Composable
internal fun LyricsPanel(controller: SongController, ui: SongUi, modifier: Modifier) {
    val song = controller.song
    val lines = remember(song.lyrics) { song.lyrics.lines() }
    val empty = remember(lines) { lines.all { it.isBlank() } }
    // Closed in the middle of writing, it is done as well.
    androidx.compose.runtime.DisposableEffect(controller) { onDispose { controller.wordsDone(); ui.typing = false } }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = ui.lyricsScrollPosition.coerceIn(lines.indices))
    var editing by remember(controller) { mutableStateOf(empty && controller.lookOnly == null) }
    var sheet by remember { mutableStateOf(Sheet.Read) }
    var follow by remember { mutableStateOf(true) }
    var line by remember(lines) { mutableIntStateOf(lines.indexOfFirst { it.isNotBlank() }.coerceAtLeast(0)) }
    var last by remember(line) { mutableIntStateOf(line) }
    var four by remember(line) { mutableStateOf(false) }
    val times = remember(song.lyricCues, song.tempoBpm, song.beatUnit, song.beatsPerBar) { song.lyricPhrases() }
    val bars = times[line]?.let { song.fourBarsFrom(it.start) }
    val through = if (four && bars != null) times.entries.lastOrNull { it.value.start < bars.end }?.key ?: line else last
    val focus = LocalFocusManager.current
    val style = BodyStyle.copy(fontSize = ui.lyricsFontSp.sp, lineHeight = (ui.lyricsFontSp + 8).sp)
    val capturing = controller.status.recording || controller.status.recPending || controller.startingRecord ||
        controller.recordingPads != null || controller.recordingNotes != null
    val rolling = controller.status.transport != TRANSPORT_STOPPED
    val now by remember(times, controller) { derivedStateOf {
        val frame = controller.playheadFrame
        times.entries.firstOrNull { frame >= it.value.start && frame < it.value.end }?.key
    } }
    var review by remember(lines) { mutableStateOf<Review?>(null) }
    val opened = review
    if (opened != null && !capturing) {
        val track = opened.trackId?.let { song.track(it) }
        if (opened.trackId == null || track != null) {
            Column(modifier.background(Colors.bg)) {
                if (track == null) CueEditor(controller, opened.line, opened.phrase) { review = null }
                else {
                    val takes = remember(track, opened.phrase) { track.phraseTakes(opened.phrase) }
                    val marks = times.entries.mapNotNull { (i, cue) ->
                        val part = VocalPhrase(maxOf(cue.start, opened.phrase.start), minOf(cue.end, opened.phrase.end))
                        if (part.length >= MIN_CLIP_FRAMES) Triple(i, lines[i], part) else null
                    }
                    PhraseComp(controller, track, opened.phrase, marks, takes) { review = null }
                }
            }
            return
        }
    }
    LaunchedEffect(capturing, opened) {
        if (capturing || opened?.trackId != null) review = null
    }
    // The words with the cursor in them. An undo, or somebody else's lines coming in, changes them from outside.
    var page by remember(controller) { mutableStateOf(TextFieldValue(song.lyrics, TextRange(song.lyrics.length))) }
    LaunchedEffect(song.lyrics) {
        // As they are now, not as they were when this was called: fast fingers are a letter or two ahead of it.
        val words = controller.song.lyrics
        if (page.text != words) page = TextFieldValue(words, TextRange(page.selection.min.coerceAtMost(words.length)))
    }
    val pen = remember { androidx.compose.ui.focus.FocusRequester() }
    var writer by remember { mutableStateOf(false) }
    // A take is sung from the words, not into the keyboard. An empty page stays one to write on.
    LaunchedEffect(capturing) {
        if (capturing && editing) { focus.clearFocus(); if (!empty) { controller.wordsDone(); editing = false } }
    }
    val reading = sheet == Sheet.Read || capturing
    val cursor = if (reading) now.takeIf { rolling && follow } else line
    LaunchedEffect(cursor, editing) {
        if (!editing && cursor != null && cursor in lines.indices) {
            list.animateScrollToItem(cursor, -list.layoutInfo.viewportEndOffset / 4)
        }
    }
    LaunchedEffect(list, editing) {
        if (!editing) snapshotFlow { list.firstVisibleItemIndex }.collect { ui.lyricsScrollPosition = it }
    }
    Column(modifier.background(Colors.bg)) {
        PanelHeader("Lyrics", onClose = ui::close) {
            if (!editing && !empty && reading && times.isNotEmpty()) {
                Toggle("Follow", follow, Colors.on, { follow = !follow })
            }
            AppButton("A−", enabled = ui.lyricsFontSp > 16, padding = 10.dp, onClick = { ui.lyricsFontSp -= 2 })
            AppButton("A+", enabled = ui.lyricsFontSp < 36, padding = 10.dp, onClick = { ui.lyricsFontSp += 2 })
            if (!editing || !empty) AppButton(
                if (editing) "Done" else "Edit",
                modifier = Modifier.padding(horizontal = 4.dp).testTag("lyrics-edit-toggle"),
                accent = Colors.accent, filled = editing, padding = 10.dp,
                onClick = {
                    if (editing) { focus.clearFocus(); controller.wordsDone() }
                    // In a song made together one's own part waits for whoever is in the studio.
                    if (!editing && controller.lookOnly != null) ui.writing = true else editing = !editing
                },
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
        if (capturing && controller.passGoal > 0) {
            val pass = controller.currentPass
            val goal = controller.passGoal
            val status = if (controller.status.countdown > 0) "Count-in" else "Pass $pass of $goal"
            Text("$status  ·  Stops automatically", style = NameStyle.copy(color = Colors.on),
                modifier = Modifier.padding(12.dp).testTag("lyric-pass"))
        }
        controller.timingAsked?.takeIf { !editing && !capturing }?.let { q ->
            TimingCard(q.unclear.mapNotNull { lines.getOrNull(it) }, q.lost, { controller.keepTiming() }, { controller.dropTiming() }, { controller.undo() })
        }
        if (editing) {
            Box(Modifier.weight(1f).fillMaxWidth()) { BasicTextField(
                value = page, onValueChange = { page = it; if (it.text != song.lyrics) controller.setLyrics(it.text) },
                modifier = Modifier.fillMaxSize().focusRequester(pen).onFocusChanged { ui.typing = it.isFocused }.testTag("lyrics-editor"),
                textStyle = style.copy(color = Colors.text), cursorBrush = SolidColor(Colors.accent),
                decorationBox = { field ->
                    Box(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
                        if (song.lyrics.isEmpty()) Text("Write your lyrics here, or paste them", style = style.copy(color = Colors.dim))
                        field()
                    }
                },
            )
                if (!writer && !capturing) WriterPill(Modifier.align(Alignment.BottomStart)) { writer = true; pen.requestFocus() }
            }
            if (writer && !capturing) WriterTray(controller, page, { page = it; controller.setLyrics(it.text); pen.requestFocus() }) { writer = false }
        } else {
            if (!empty && !capturing) {
                Segmented(listOf("Read", "Time lines", "Line by line"), sheet.ordinal, {
                    if (sheet == Sheet.Read && now != null) line = now ?: line
                    sheet = Sheet.entries[it]
                }, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
                val cue = times[line]
                if (sheet == Sheet.Time || (sheet == Sheet.Record && cue == null)) {
                    val next = ((line + 1)..lines.lastIndex).firstOrNull { lines[it].isNotBlank() }
                    TimeLine(controller, line, cue, next != null && sheet == Sheet.Time, { review = Review(line, it) }) {
                        if (next != null && sheet == Sheet.Time) line = next
                    }
                } else if (sheet == Sheet.Record && cue != null) {
                    val end = times[last]?.end?.coerceAtLeast(cue.end) ?: cue.end
                    val next = times.keys.firstOrNull { it > last }
                    val phrase = if (four && bars != null) bars else VocalPhrase(cue.start, end)
                    PhraseTools(controller, phrase, last > line, next != null, { review = Review(line, phrase, it) },
                        four, bars != null, { four = !four; last = line }) {
                        last = if (next != null && !it) next else line
                    }
                }
            }
            LazyColumn(
                state = list, modifier = Modifier.weight(1f).fillMaxWidth().testTag("lyrics-reader"),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
                if (empty) item {
                    Text("Tap Edit to write or paste your lyrics. Use Time lines to mark them as the beat plays.",
                        style = DimStyle, modifier = Modifier.padding(18.dp))
                } else items(lines.size) { i ->
                    val active = i == now && (rolling || reading)
                    val chosen = !reading && (i == line || (sheet == Sheet.Record && i in line..through))
                    val cue = times[i]
                    if (lines[i].isBlank()) Box(Modifier.height(20.dp))
                    else Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(when { chosen -> Colors.accent.copy(alpha = 0.19f); active -> Colors.raised; else -> Colors.bg })
                            .testTag("lyric-line-$i").semantics { selected = chosen }
                            .clickable(enabled = !capturing) {
                                line = i
                                last = i
                                four = false
                                if (reading) {
                                    if (cue != null) controller.seek(cue.start)
                                    else sheet = Sheet.Time
                                }
                            }.padding(horizontal = 10.dp).heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!reading || cue != null) {
                            val stamp = cue?.let { song.barBeatAt(it.start).let { b -> "${b.bar}.${b.beat}" } }
                            Text(stamp ?: "–", style = NumberDimStyle.copy(color = if (active) Colors.on else Colors.dim),
                                modifier = Modifier.width(44.dp))
                        }
                        Text(lines[i], style = style.copy(color = when { active -> Colors.on; chosen -> Colors.accent; else -> Colors.text }),
                            modifier = Modifier.weight(1f).padding(vertical = 4.dp))
                    }
                }
            }
        }
    }
}

/** The words changed so much that nobody can tell for some lines whether they are still sung where they were. */
@Composable
internal fun TimingCard(unclear: List<String>, lost: Int, onKeep: () -> Unit, onDrop: () -> Unit, onUndo: () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Colors.raised).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (unclear.isNotEmpty()) {
            Text(if (unclear.size == 1) "Is this line still sung at the same spot?" else "Are these ${unclear.size} lines still sung at the same spots?", style = BodyStyle)
            Text(unclear.take(2).joinToString("\n") { "“${it.trim()}”" } + if (unclear.size > 2) "\nand ${unclear.size - 2} more" else "", style = DimStyle, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        if (lost > 0) Text(if (lost == 1) "One timed line is gone, and its timing with it." else "$lost timed lines are gone, and their timing with them.", style = if (unclear.isEmpty()) BodyStyle else DimStyle)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (unclear.isNotEmpty()) {
                AppButton("Yes, keep it", accent = Colors.accent, filled = true, padding = 12.dp, onClick = onKeep)
                AppButton("Take it off", padding = 12.dp, onClick = onDrop)
            } else AppButton("OK", accent = Colors.accent, filled = true, padding = 14.dp, onClick = onKeep)
            AppButton("Undo", padding = 12.dp, onClick = onUndo)
        }
    }

@Composable
private fun TimeLine(c: SongController, line: Int, phrase: VocalPhrase?, advances: Boolean, adjust: (VocalPhrase) -> Unit, onMarked: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        AppButton(if (advances) "Mark & next" else "Mark start", {
            if (c.setLyricCue(line, c.lyricFrame())) onMarked()
        }, Modifier.testTag("lyric-mark"), accent = Colors.on, filled = true, padding = 10.dp)
        if (phrase == null) Text("Tap on the first word", style = DimStyle)
        else {
            AppButton("End here", {
                val at = c.lyricFrame()
                if (at <= phrase.start) c.message = "Move past the start of this line"
                else c.setLyricCue(line, phrase.start, at)
            }, padding = 8.dp)
            AppButton("Adjust", { adjust(phrase) }, padding = 8.dp)
        }
    }
}

@Composable
private fun PhraseTools(c: SongController, phrase: VocalPhrase, several: Boolean, hasNext: Boolean, review: (Int) -> Unit,
                        four: Boolean, canSelectBars: Boolean, selectBars: () -> Unit, extend: (Boolean) -> Unit) {
    val voices = c.song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing }
    val track = voices.find { it.id == c.selectedTrack } ?: voices.find { it.armed } ?: voices.firstOrNull()
    if (track == null) {
        Text("Add a vocal track in Tracks to record this line.", style = DimStyle, modifier = Modifier.padding(12.dp))
        return
    }
    val takes = remember(track, phrase) { track.phraseTakes(phrase) }
    val loop = phrase.loopRange(c.song.sampleRate)
    val looping = c.song.loopEnabled && c.song.loopStart == loop.start && c.song.loopEnd == loop.end
    val barCount = c.countInBars.coerceAtLeast(1)
    var passes by remember { mutableIntStateOf(0) }
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        VocalPicker(c, track, voices, Modifier.weight(1f))
        AppButton("Takes · ${takes.size}", { review(track.id) }, Modifier.testTag("lyric-takes"),
            enabled = takes.isNotEmpty(), accent = Colors.accent, padding = 9.dp)
        AppButton(if (passes == 0) "Rec loop" else "Rec ×$passes", { c.recordLyric(track.id, phrase, passes) }, Modifier.testTag("lyric-record"),
            accent = Colors.red, filled = true, padding = 10.dp)
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp, 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            AppButton(if (passes == 0) "Passes · ∞" else "Passes · $passes", { choosing = true },
                modifier = Modifier.testTag("choose-passes"), accent = Colors.accent, padding = 9.dp)
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                for (n in listOf(0, 1, 2, 3, 4, 5, 8)) DropdownMenuItem(
                    text = { Text(when (n) {
                        0 -> "Until I stop"
                        1 -> "One pass"
                        else -> "Stop after $n passes"
                    }) }, onClick = { passes = n; choosing = false })
            }
        }
        Toggle("Loop", looping, Colors.on, {
            if (looping) c.setLoopEnabled(false) else {
                c.setLoopRegion(loop.start, loop.end)
                c.seek(loop.start)
                if (c.status.transport == TRANSPORT_STOPPED) c.playPause()
            }
        })
        if (canSelectBars) AppButton("4 bars", selectBars, Modifier.testTag("lyric-bars"), filled = four, accent = Colors.accent, padding = 8.dp)
        if (hasNext && !four) AppButton("+ Line", { extend(false) }, padding = 8.dp)
        if (several) AppButton("Reset", { extend(true) }, padding = 8.dp)
        val duration = "%.2f s".format(phrase.length.toFloat() / c.song.sampleRate)
        val detail = if (loop != phrase) " · 1 s loop" else ""
        Text("$duration$detail · $barCount bar lead-in", style = NumberDimStyle)
    }
}

@Composable
private fun VocalPicker(c: SongController, track: Track, voices: List<Track>, modifier: Modifier) {
    var choosing by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Colors.up).clickable { choosing = true }.heightIn(min = 40.dp),
        contentAlignment = Alignment.Center) {
        Text(track.name + "  ▾", style = ButtonStyle.copy(color = trackColor(track.id)), maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            for (t in voices) DropdownMenuItem(text = { Text(t.name) }, onClick = {
                c.selectedTrack = t.id
                c.selectedClip = null
                choosing = false
            })
        }
    }
}
