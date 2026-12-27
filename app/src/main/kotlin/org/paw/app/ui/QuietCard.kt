package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.AppPrefs
import org.paw.app.QuietCallers
import org.paw.app.QuietQuestion
import org.paw.app.QuietTakes
import org.paw.app.SongController
import org.paw.app.model.barBeatAt

// Texts and calls against a take: what is asked before the first one, what is
// said when one was cut off all the same, and the settings.

/** Comes up over the song when Record was pressed. */
@Composable
internal fun QuietDialog(controller: SongController) {
    val q = controller.quietQuestion ?: return
    val context = LocalContext.current
    androidx.compose.ui.window.Dialog(onDismissRequest = { controller.leaveQuietQuestion() }) {
        if (q == QuietQuestion.Ask) QuietAskCard(onYes = { controller.setUpQuiet(context) }, onNo = { controller.recordAsItIs() })
        else QuietRemindCard(onGo = { controller.recordAsItIs(never = it) }, onSetUp = if (QuietTakes.POSSIBLE) ({ controller.setUpQuiet(context) }) else null)
    }
}

@Composable
private fun QuietCard(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
    Column(Modifier.widthIn(max = 380.dp).fillMaxWidth().card().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = TitleStyle.copy(fontSize = 20.sp))
        content()
    }

/** Once, before a first take. */
@Composable
internal fun QuietAskCard(onYes: () -> Unit, onNo: () -> Unit) = QuietCard("Keep texts and calls out of your takes?") {
    Text("A text that dings or a call that rings ends up in your recording. Deivox can keep your phone quiet while the mic is on, and only then.", style = BodyStyle)
    Text("Alarms still ring, and so does somebody who calls twice in a row, in case it's an emergency. You can change that in the settings.", style = DimStyle)
    Text("Android asks you to allow it: find Deivox on the next page and switch it on.", style = DimStyle)
    VSpace(4.dp)
    AppButton("Yes, set it up", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onYes)
    AppButton("Not now, just record", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onNo)
}

/** Where the phone isn't kept quiet: its owner can do it by hand. [onGo] is told whether to say it again. */
@Composable
internal fun QuietRemindCard(onGo: (never: Boolean) -> Unit, onSetUp: (() -> Unit)?) = QuietCard("Turn on Do Not Disturb") {
    var never by remember { mutableStateOf(false) }
    Text("A text or a call can end up in your take. Do Not Disturb on your ${if (QuietTakes.POSSIBLE) "phone" else "phone or computer"} keeps them out.", style = BodyStyle)
    SwitchRow("Don't show again", null, never) { never = it }
    VSpace(2.dp)
    AppButton("Record", accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = { onGo(never) })
    if (onSetUp != null) AppButton("Let Deivox do it", height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), onClick = onSetUp)
}

/** A take was cut off. What there was is safe, and it can go on from there. */
@Composable
internal fun CutOffBanner(controller: SongController, modifier: Modifier) {
    val cut = controller.cutOff ?: return
    if (controller.status.recording || controller.status.recPending || controller.startingRecord) return
    val at = controller.song.barBeatAt(cut.at)
    CutOffCard("${cut.why.said} at bar ${at.bar}.${at.beat}", onGoOn = { controller.punchInAtCut() }, onClose = { controller.forgetCut() }, modifier)
}

/** The app went down under a take. What was sung is back, and it is for its singer to say where it goes. */
@Composable
internal fun FoundTakesBanner(controller: SongController, modifier: Modifier) {
    val found = controller.foundTakes
    if (found.isEmpty() || controller.status.recording || controller.status.recPending) return
    val names = found.map { f -> controller.song.track(f.track)?.name ?: "a track that is gone" }.distinct()
    FoundTakesCard("${formatShortTime(found.maxOf { it.frames }, controller.song.sampleRate)} on ${names.joinToString(" and ")}", onPlace = { controller.placeFoundTakes() }, onClose = { controller.forgetFound() }, modifier)
}

@Composable
internal fun FoundTakesCard(what: String, onPlace: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) =
    CutOffCard("Deivox closed in the middle of a take", onPlace, onClose, modifier, about = "We got it back: $what. It's in Takes, and nothing in your song has changed.", go = "Put it where it was")

@Composable
internal fun CutOffCard(said: String, onGoOn: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, about: String = "Everything up to there is saved, and the spot is marked.", go: String = "Punch in from there") =
    Column(modifier.background(Colors.raised, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(said, style = BodyStyle, maxLines = 2, modifier = Modifier.weight(1f))
            IconButton(CloseGlyph, onClick = onClose, tint = Colors.dim)
        }
        Text(about, style = DimStyle, modifier = Modifier.padding(end = 10.dp, bottom = 10.dp))
        AppButton(go, modifier = Modifier.fillMaxWidth().padding(end = 10.dp), accent = Colors.accent, filled = true, onClick = onGoOn)
    }

/** In the settings. On the website only the reminder is there to switch. */
@Composable
internal fun QuietSettings(prefs: AppPrefs, allowed: Boolean, onAllow: () -> Unit) {
    if (!QuietTakes.POSSIBLE) {
        SwitchRow("Remind me of Do Not Disturb", "Before the first take, so that no text or call ends up in it", prefs.quietReminder) { prefs.updateQuietReminder(it) }
        return
    }
    SwitchRow("Quiet while recording", "Texts and calls are kept out while the mic is on, and only then. Alarms still ring.", prefs.quietOn) { prefs.updateQuietOn(it) }
    if (!prefs.quietOn) return
    if (!allowed) {
        Text("Android hasn't allowed it yet.", style = DimStyle.copy(color = Colors.warn))
        AppButton("Allow it", accent = Colors.accent, filled = true, onClick = onAllow, modifier = Modifier.padding(vertical = 8.dp))
    }
    Text("Who can still ring", style = BodyStyle, modifier = Modifier.padding(top = 10.dp))
    Segmented(listOf("Nobody", "Repeat callers", "Favorites"), selected = prefs.quietCallers.ordinal, onSelect = { prefs.updateQuietCallers(QuietCallers.entries[it]) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp))
    Text(
        when (prefs.quietCallers) {
            QuietCallers.Nobody -> "No call rings during a take, whoever it is."
            QuietCallers.Repeat -> "Somebody who calls twice within 15 minutes rings. It may be an emergency."
            QuietCallers.Favorites -> "The people with a star in your contacts ring."
        },
        style = DimStyle, modifier = Modifier.padding(bottom = 10.dp),
    )
}

/** Vibrates as [real] does, but never while the microphone records. */
internal class QuietHaptics(private val real: HapticFeedback, private val recording: () -> Boolean) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { if (!recording()) real.performHapticFeedback(hapticFeedbackType) }
}
