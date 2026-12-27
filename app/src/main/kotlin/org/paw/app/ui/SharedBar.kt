package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.paw.app.SharedDesk
import org.paw.app.SongController
import org.paw.app.model.InputDevice

// A song made together, in the studio: a line under the top bar that says
// whose turn it is, the warning when somebody else is in there, the sheet for
// words that wait, and what is shown while it is sent.

/** What the line says, and its two buttons at most. */
data class SharedLine(val text: String, val color: Color, val first: String? = null, val second: String? = null)

/** Kept apart from the drawing, so that what is said can be checked. */
internal fun sharedLine(turn: Boolean, who: String?, you: Boolean, step: String?, trouble: String?, changed: Boolean, waiting: Int, newer: Boolean, asked: Boolean, over: Boolean): SharedLine = when {
    step != null -> SharedLine(step, Colors.accent)
    over -> SharedLine("This song is done. What you do here stays yours", Colors.dim)
    trouble != null -> SharedLine(trouble, Colors.warn, if (turn) "Try again" else "OK")
    turn && waiting > 0 -> SharedLine(if (waiting == 1) "Your turn. New lyrics go in when you save" else "Your turn. $waiting new lyrics go in when you save", Colors.green, "Save")
    turn && changed -> SharedLine("Your turn. Not saved for the others yet", Colors.green, "Save")
    turn -> SharedLine("Your turn. Everybody has this version", Colors.green)
    who != null && you -> SharedLine("It's open on your other device", Colors.warn, "Go on here")
    who != null -> SharedLine("$who is in the studio. You can listen and write", Colors.warn, "Write lyrics", if (asked) null else "Ask for a turn")
    newer -> SharedLine("The studio is free, with a newer version", Colors.green, "Go in", "Write lyrics")
    else -> SharedLine("The studio is free", Colors.green, "Go in", "Write lyrics")
}

private fun SongController.usualInput(): InputDevice = inputOptions.firstOrNull()?.device ?: InputDevice.Mic

@Composable
internal fun SharedBar(controller: SongController, desk: SharedDesk, onWrite: () -> Unit) {
    val scope = rememberCoroutineScope()
    val line = sharedLine(desk.turn, desk.busy?.who, desk.busy?.you == true, desk.step, desk.trouble, desk.changed, desk.waiting.size, desk.newer, desk.asked, desk.over)
    val act: (String) -> Unit = { what ->
        scope.launch {
            when (what) {
                "Save", "Try again" -> desk.save()
                "Write lyrics" -> onWrite()
                "Ask for a turn" -> { desk.askForTurn(); if (desk.asked) controller.message = "They have been told" }
                "Go in" -> desk.takeTurn(controller.usualInput())
                "Go on here" -> desk.takeTurn(controller.usualInput(), force = true)
                else -> desk.trouble = null
            }
        }
    }
    SharedBarView(line, if (desk.step != null) desk.progress else null, act)
}

@Composable
internal fun SharedBarView(line: SharedLine, progress: Float?, onAct: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Colors.panel).testTag("shared bar")) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(line.color))
            Text(line.text, style = BodyStyle.copy(fontSize = 13.sp, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            line.second?.let { AppButton(it, onClick = { onAct(it) }, height = 34.dp, padding = 11.dp) }
            line.first?.let { AppButton(it, onClick = { onAct(it) }, accent = Colors.accent, filled = it in setOf("Save", "Go in", "Go on here", "Try again"), height = 34.dp, padding = 11.dp) }
        }
        if (progress != null && progress > 0f) Box(Modifier.fillMaxWidth().height(2.dp).background(Colors.line)) { Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(2.dp).background(Colors.accent)) }
    }
}

/** Somebody else is in there: said once, before anything is touched. */
@Composable
internal fun SharedWarning(who: String, you: Boolean, onLook: () -> Unit, onWrite: () -> Unit, onOther: () -> Unit) {
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().card().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (you) "It's open on your other device" else "$who is in the studio", style = TitleStyle.copy(fontSize = 20.sp))
        Text(
            if (you) "Go on here, and the other one can only look. What you did there and didn't save stays there."
            else "They're working on this song right now, so you can't change it yet. You can listen, look around and write your lyrics. They go into the song when $who saves or leaves.",
            style = DimStyle,
        )
        VSpace(4.dp)
        if (you) AppButton("Go on here", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onOther)
        else {
            AppButton("Write my lyrics", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onWrite)
            AppButton("Ask for a turn", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onOther)
        }
        AppButton("Just look", accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onLook)
    }
}

internal val WORD_KINDS = listOf("Verse", "Hook", "Bridge", "Ad-libs", "Intro", "Outro")

/** Words for the song, which wait until whoever is in the studio saves. */
@Composable
internal fun WriteWords(desk: SharedDesk, who: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(desk.draftKind) }
    var text by remember { mutableStateOf(desk.draft) }
    var sending by remember { mutableStateOf(false) }
    var why by remember { mutableStateOf<String?>(null) }
    WriteWordsCard(kind, text, who, sending, why, onKind = { kind = it; desk.draftKind = it }, onText = { text = it.take(4000); desk.draft = text }, onSend = {
        sending = true
        scope.launch { why = desk.write(kind, text); sending = false; if (why == null) onDone() }
    }, onClose = onDone)
}

@Composable
internal fun WriteWordsCard(kind: String, text: String, who: String?, sending: Boolean, trouble: String?, onKind: (String) -> Unit, onText: (String) -> Unit, onSend: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().card().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Your lyrics", style = TitleStyle.copy(fontSize = 20.sp))
        Text(if (who != null) "They go into the song when $who saves or leaves." else "They go into the song the next time somebody saves it.", style = DimStyle)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in WORD_KINDS) {
                val on = k == kind
                Box(Modifier.clip(RoundedCornerShape(99.dp)).background(if (on) Colors.text else Colors.up).clickable { onKind(k) }.heightIn(min = 36.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(k, style = BodyStyle.copy(fontSize = 14.sp, color = if (on) Colors.ink else Colors.text))
                }
            }
        }
        OutlinedTextField(text, onText, modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 300.dp).testTag("shared words"), textStyle = BodyStyle.copy(fontSize = 16.sp, lineHeight = 23.sp), placeholder = { Text("Write your part", style = DimStyle.copy(fontSize = 16.sp)) })
        if (trouble != null) Text(trouble, style = DimStyle.copy(color = Colors.warn))
        AppButton(if (sending) "Sending" else "Send my lyrics", enabled = text.isNotBlank() && !sending, accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onSend)
        AppButton("Not now", accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onClose)
    }
}

/** While it opens, and while it is sent before it closes. [onLeave]: out of here with what is only on this device. */
@Composable
fun SharedWaiting(step: String, progress: Float, trouble: String?, onAgain: (() -> Unit)?, onLeave: () -> Unit, leave: String) = Dialog(onDismissRequest = {}) {
    SharedWaitingCard(step, progress, trouble, onAgain, onLeave, leave)
}

@Composable
internal fun SharedWaitingCard(step: String, progress: Float, trouble: String?, onAgain: (() -> Unit)?, onLeave: () -> Unit, leave: String) {
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().card().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (trouble == null) step else "It isn't saved for the others yet", style = TitleStyle.copy(fontSize = 20.sp))
        if (trouble != null) Text(trouble, style = DimStyle)
        else Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Colors.well)) { Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(6.dp).clip(CircleShape).background(Colors.accent)) }
        if (trouble != null && onAgain != null) AppButton("Try again", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onAgain)
        AppButton(leave, accent = Colors.dim, modifier = Modifier.fillMaxWidth(), onClick = onLeave)
    }
}
