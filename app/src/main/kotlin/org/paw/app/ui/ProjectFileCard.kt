package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.io.File
import org.paw.app.model.OpenedProject
import org.paw.app.model.ProjectCard
import org.paw.app.model.ProjectContents
import org.paw.app.model.SongRescue

/** Where making or opening a project file is. */
sealed interface ProjectState {
    /** What goes in is asked first. */
    data class Asking(val dir: File, val contents: ProjectContents) : ProjectState
    data class Working(val title: String, val name: String, val done: Float) : ProjectState
    data class Made(val file: File, val bytes: Long) : ProjectState
    /** One that came from outside the app: shown before anything is copied. */
    data class Offered(val card: ProjectCard) : ProjectState
    data class Opened(val result: OpenedProject) : ProjectState
    data class Failed(val title: String, val why: String) : ProjectState
}

/** What the buttons of [ProjectDialog] do. */
class ProjectActions(
    val make: (fonts: Boolean, spare: Boolean) -> Unit = { _, _ -> },
    val stop: () -> Unit = {},
    val send: (File) -> Unit = {},
    val save: (File) -> Unit = {},
    val add: () -> Unit = {},
    val open: (File) -> Unit = {},
    val close: () -> Unit = {},
)

@Composable
fun ProjectDialog(state: ProjectState, does: ProjectActions, saves: String = "Save to Files") {
    // Something at work is stopped on purpose, not by a touch beside it.
    Dialog(onDismissRequest = { if (state !is ProjectState.Working) does.close() }) { ProjectFileCard(state, does, saves) }
}

private fun recordings(n: Int) = if (n == 1) "1 recording" else "$n recordings"

@Composable
fun ProjectFileCard(state: ProjectState, does: ProjectActions, saves: String = "Save to Files") {
    @Composable
    fun ColumnScope.main(label: String, onClick: () -> Unit) =
        AppButton(label, accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onClick)
    @Composable
    fun ColumnScope.other(label: String, onClick: () -> Unit) =
        AppButton(label, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onClick)
    @Composable
    fun ColumnScope.quiet(label: String, onClick: () -> Unit) =
        AppButton(label, accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onClick)

    Column(
        Modifier.widthIn(max = 400.dp).fillMaxWidth().card().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val title = TitleStyle.copy(fontSize = 20.sp)
        when (state) {
            is ProjectState.Asking -> {
                val c = state.contents
                var fonts by remember { mutableStateOf(true) }
                // The other takes go along unless told otherwise: whoever chose between them here wants to go on choosing there.
                var spare by remember { mutableStateOf(true) }
                Text("Project file", style = title)
                Text("All of ${c.song.name} in one file, to go on with on another phone, on the website or with someone else.", style = BodyStyle)
                if (c.fonts.isNotEmpty()) SwitchRow(
                    if (c.fonts.size == 1) "Your SoundFont" else "Your SoundFonts",
                    c.fonts.joinToString(", ") { it.name } + " · " + SongRescue.size(c.fonts.sumOf { it.file.length() }) + ". Leave out what you may not pass on",
                    fonts,
                ) { fonts = it }
                if (c.spare.isNotEmpty()) SwitchRow("Takes the song doesn't use", "${recordings(c.spare.size)} · ${SongRescue.size(c.spare.sumOf { it.length() })}. With them you can still pick another take there", spare) { spare = it }
                if (c.lost.isNotEmpty()) Text("${recordings(c.lost.size)} ${if (c.lost.size == 1) "is" else "are"} missing on this device and can't go along.", style = DimStyle.copy(color = Colors.warn))
                if (c.newestOnly) Text("One of its clips is turned up very far. Whoever gets it needs the newest Deivox, an older one says to update. On the website it always opens.", style = DimStyle.copy(color = Colors.warn))
                Text("About ${SongRescue.size(c.bytes(fonts, spare))}", style = NumberDimStyle)
                main("Make the file") { does.make(fonts, spare) }
                quiet("Not now", does.close)
            }
            is ProjectState.Working -> {
                Text(state.title, style = title)
                if (state.name.isNotEmpty()) Text(state.name, style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Colors.up)) {
                    Box(Modifier.fillMaxWidth(state.done.coerceIn(0f, 1f)).fillMaxHeight().background(Colors.accent))
                }
                quiet("Stop", does.stop)
            }
            is ProjectState.Made -> {
                Text("Your project is ready", style = title)
                Text("${state.file.name} · ${SongRescue.size(state.bytes)}", style = DimStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                main("Send it") { does.send(state.file) }
                other(saves) { does.save(state.file) }
                quiet("Done", does.close)
            }
            is ProjectState.Offered -> {
                val c = state.card
                Text("Add this song?", style = title)
                Text(c.name.ifEmpty { "Song" }, style = NameStyle.copy(fontSize = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        if (c.tracks == 1) "1 track" else "${c.tracks} tracks",
                        if (c.seconds >= 1) formatShortTime((c.seconds * org.paw.app.model.SAMPLE_RATE).toLong(), org.paw.app.model.SAMPLE_RATE) else null,
                        SongRescue.size(c.bytes),
                    ).joinToString(" · "),
                    style = NumberDimStyle,
                )
                Text("It becomes a song of its own. Yours stay as they are.", style = DimStyle)
                main("Add it", does.add)
                quiet("Not now", does.close)
            }
            is ProjectState.Opened -> {
                val r = state.result
                Text(if (r.already) "You have this song already" else "${r.name} is in your songs", style = title)
                r.besides?.let { Text("$it is another version of it. You have both now.", style = BodyStyle) }
                for (n in r.notes) Text(n, style = BodyStyle.copy(color = Colors.warn))
                main("Open it") { does.open(r.dir) }
                quiet("Not now", does.close)
            }
            is ProjectState.Failed -> {
                Text(state.title, style = title)
                Text(state.why, style = BodyStyle)
                main("OK", does.close)
            }
        }
    }
}
