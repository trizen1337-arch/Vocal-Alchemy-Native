package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController

/**
 * A vocalist's reading sheet. The workspace transport remains outside the
 * panel, so opening, scrolling and editing lyrics never stops recording.
 * The song owns the text; normal autosave stores it independently of audio
 * edits, and undoing a clip cannot undo a lyric.
 */
@Composable
internal fun LyricsPanel(controller: SongController, ui: SongUi, modifier: Modifier) {
    var editing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val readingScroll = rememberScrollState(initial = ui.lyricsScrollPosition)
    LaunchedEffect(readingScroll, editing) {
        if (!editing) snapshotFlow { readingScroll.value }.collect { ui.lyricsScrollPosition = it }
    }
    val fontSize = ui.lyricsFontSp.sp
    val sheetStyle = BodyStyle.copy(fontSize = fontSize, lineHeight = (ui.lyricsFontSp + 9).sp)
    Column(modifier.background(Colors.bg)) {
        PanelHeader("Lyrics", onClose = ui::close) {
            AppButton(
                if (editing) "Done" else "Edit",
                modifier = Modifier.padding(end = 4.dp).testTag("lyrics-edit-toggle"),
                accent = Colors.accent,
                filled = editing,
                onClick = {
                    if (editing) focus.clearFocus()
                    editing = !editing
                },
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (editing) "Saved with song" else "Reading size", style = DimStyle, modifier = Modifier.weight(1f))
            AppButton("A−", enabled = ui.lyricsFontSp > 16, padding = 10.dp, onClick = {
                ui.lyricsFontSp = (ui.lyricsFontSp - 2).coerceAtLeast(16)
            })
            AppButton("A+", enabled = ui.lyricsFontSp < 36, padding = 10.dp, onClick = {
                ui.lyricsFontSp = (ui.lyricsFontSp + 2).coerceAtMost(36)
            })
        }
        if (editing) {
            OutlinedTextField(
                value = controller.song.lyrics,
                onValueChange = controller::setLyrics,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp).testTag("lyrics-editor"),
                textStyle = sheetStyle,
                placeholder = { Text("Paste or write your lyrics here", style = DimStyle) },
                singleLine = false,
                minLines = 4,
            )
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(readingScroll)
                    .padding(horizontal = 18.dp, vertical = 14.dp).testTag("lyrics-reader"),
            ) {
                if (controller.song.lyrics.isEmpty()) {
                    Text("No lyrics yet. Tap Edit to write or paste them.", style = DimStyle)
                } else {
                    Text(controller.song.lyrics, style = sheetStyle)
                }
            }
        }
    }
}
