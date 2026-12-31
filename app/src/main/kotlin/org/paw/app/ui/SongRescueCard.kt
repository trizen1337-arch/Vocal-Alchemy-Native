package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.paw.app.model.Rescued
import org.paw.app.model.SongRescue

/** How bringing songs in is going. */
sealed interface RescueState {
    data class Working(val done: Int, val of: Int, val name: String) : RescueState
    data class Done(val result: Rescued) : RescueState
    data class Failed(val why: String) : RescueState
}

private fun songs(n: Int) = if (n == 1) "1 song" else "$n songs"

/** Over the song list: songs from an earlier install, or from the app it was before, and getting them here. */
@Composable
fun SongRescueCard(leftBehind: List<String>, state: RescueState?, onBring: () -> Unit, onSeen: () -> Unit, oldApp: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().card().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val title = NameStyle.copy(fontSize = 16.sp)
        when (state) {
            null -> {
                Text(if (oldApp) "${songs(leftBehind.size)} from the Deivox you had before" else "${songs(leftBehind.size)} from before ${if (leftBehind.size == 1) "is" else "are"} still on this phone", style = title)
                Text(leftBehind.joinToString(", "), style = DimStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (oldApp) "This is a new app, so Android asks you first. Your songs are copied, with every take, and the old app keeps its own. " else "Android locked them when the app was reinstalled. ") +
                        "On the next screen, tap Use this folder, then Allow.",
                    style = BodyStyle.copy(fontSize = 13.sp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton(if (oldApp) "Bring your songs over" else "Bring them back", accent = Colors.accent, filled = true, modifier = Modifier.weight(1f), onClick = onBring)
                    AppButton("Not now", accent = Colors.dim, onClick = onSeen)
                }
            }
            is RescueState.Working -> {
                Text(if (state.of == 0) "Looking for songs…" else "Copying ${minOf(state.done + 1, state.of)} of ${state.of}", style = title)
                if (state.name.isNotEmpty()) Text(state.name, style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Colors.up)) {
                    if (state.of > 0) Box(Modifier.fillMaxWidth(state.done.toFloat() / state.of).fillMaxHeight().background(Colors.accent))
                }
            }
            is RescueState.Done -> {
                val r = state.result
                Text(
                    when {
                        r.songs.isNotEmpty() -> "${songs(r.songs.size)} ${if (r.songs.size == 1) "is" else "are"} ${if (r.from != null) "here" else "back"}"
                        r.failed.isEmpty() && r.here > 0 -> "Those songs are here already"
                        r.failed.isEmpty() -> "Presets and sounds are ${if (r.from != null) "here" else "back"}"
                        else -> "Those songs couldn't be copied"
                    },
                    style = title,
                )
                if (r.failed.isNotEmpty()) {
                    Text("Not copied: ${r.failed.joinToString(", ")}. They are still where they were.", style = BodyStyle.copy(fontSize = 13.sp, color = Colors.warn))
                }
                if (r.asideBytes > 0) {
                    Text(
                        "The files from before are in the songs folder under “${SongRescue.ASIDE}” and take ${SongRescue.size(r.asideBytes)}. " +
                            "Once you've checked your songs, you can delete that folder in Files.",
                        style = BodyStyle.copy(fontSize = 13.sp),
                    )
                }
                if (r.from != null && r.songs.isNotEmpty()) {
                    Text("They're copies. The ones from before are still in “${r.from}”. Open your songs and check them before you remove the old app or that folder.", style = BodyStyle.copy(fontSize = 13.sp))
                }
                AppButton("OK", onClick = onSeen)
            }
            is RescueState.Failed -> {
                Text("No songs were brought in", style = title)
                Text(state.why, style = BodyStyle.copy(fontSize = 13.sp))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("Choose the folder again", accent = Colors.accent, onClick = onBring)
                    AppButton("Not now", accent = Colors.dim, onClick = onSeen)
                }
            }
        }
    }
}

/** A finished mix, signed in: on to Deivox, or off to another app. */
@Composable
fun ExportChoice(fileName: String, goal: String? = null, only: String? = null, onPost: () -> Unit, onSend: () -> Unit, onDismiss: () -> Unit, onBeat: (() -> Unit)? = null) {
    Dialog(onDismissRequest = onDismiss) { ExportChoiceCard(fileName, onPost, onSend, onDismiss, goal, only, onBeat) }
}

@Composable
fun ExportChoiceCard(
    fileName: String, onPost: () -> Unit, onSend: () -> Unit, onDismiss: () -> Unit,
    /** What the song was made for: "Answers @lyrical". */
    goal: String? = null,
    /** Why it isn't this person's to post: a song made together is published by who started it. */
    only: String? = null,
    /** Shares it as a beat for others to record on; null when it is on somebody's beat or for something already. */
    onBeat: (() -> Unit)? = null,
) {
    Column(
        Modifier.widthIn(max = 380.dp).fillMaxWidth().card().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Your mix is ready", style = TitleStyle.copy(fontSize = 20.sp))
        Text(fileName, style = DimStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (goal != null && only == null) Text(goal, style = DimStyle.copy(color = Colors.warn))
        if (only != null) Text(only, style = DimStyle)
        VSpace(4.dp)
        if (only == null) AppButton(if (goal != null) "Send it" else if (onBeat != null) "Post as a song" else "Post to Deivox", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth(), onClick = onPost)
        if (only == null && goal == null && onBeat != null) AppButton("Share as a beat", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onBeat)
        AppButton("Send to another app", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onSend)
        AppButton("Not now", accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

/** After Deivox stopped by itself: whether to say so. */
@Composable
fun FaultQuestion(what: String, onTell: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) { FaultCard(what, onTell, onDismiss) }
}

@Composable
fun FaultCard(what: String, onTell: () -> Unit, onDismiss: () -> Unit) {
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().card().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$what last time", style = TitleStyle.copy(fontSize = 20.sp))
        Text("Where it happened is noted on this phone. Sending it helps get it fixed, and you see everything first.", style = DimStyle)
        VSpace(4.dp)
        AppButton("Look at the report", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onTell)
        AppButton("Not now", accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
