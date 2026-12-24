package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import org.paw.app.SongController
import org.paw.app.model.Track
import org.paw.app.model.VocalRack
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.PluginPort
import org.paw.app.model.asRack
import org.paw.app.model.shownEffects
import org.paw.app.model.DELAY_ID
import org.paw.app.model.EffectKind
import org.paw.app.model.FET_ID
import org.paw.app.model.HARMONY_ID
import org.paw.app.model.LibraryEffect
import org.paw.app.model.NOTE_NAMES
import org.paw.app.model.PICTURE_EQ_ID
import org.paw.app.model.PICTURE_EQ_LEVEL
import org.paw.app.model.TIMED
import org.paw.app.model.TuneScale
import org.paw.app.model.stepName
import org.paw.app.model.Effect
import org.paw.app.model.NoteLength
import org.paw.app.model.OPTO_ID
import org.paw.app.model.TUNE_ID

// A track's effect chain, top to bottom in signal order. Each effect is a
// card of its own controls; removing one is an undo step, so it does not ask.
// Adding opens the catalog in place of the cards.

private enum class FxPage { Chain, Add, Racks }

@Composable
internal fun InspectorFxTab(controller: SongController, trackId: Int, modifier: Modifier, onMastering: () -> Unit = {}) {
    val track = controller.song.track(trackId) ?: return
    var page by remember(trackId) { mutableStateOf(FxPage.Chain) }
    // The bare voice is for listening here; leaving brings the rack back.
    DisposableEffect(controller, trackId) { onDispose { controller.stopComparing() } }
    // The lists open at their top; the chain is found where it was left, or at
    // the effect that was just added.
    val chain = remember(trackId) { ScrollState(0) }
    var added by remember(trackId) { mutableStateOf(false) }
    LaunchedEffect(page, added) {
        if (page != FxPage.Chain || !added) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }  // its card has a height by then
        chain.animateScrollTo(chain.maxValue)
        added = false
    }
    if (page == FxPage.Add) {
        EffectBrowser(controller, modifier, onPick = { plugin ->
            controller.addEffect(trackId, plugin)
            added = true
            page = FxPage.Chain
        }, onCancel = { page = FxPage.Chain })
        return
    }
    androidx.compose.runtime.key(page) { PanelBody(modifier, if (page == FxPage.Chain) chain else rememberScrollState()) {
        when (page) {
            FxPage.Racks -> RackPicker(controller, track) { page = FxPage.Chain }
            else -> {
                if (track.id == MASTER_TRACK_ID) {
                    AppButton("Mastering", onClick = onMastering,
                        enabled = !controller.status.recording && !controller.status.recPending && !controller.startingRecord && !controller.exporting,
                        accent = Colors.accent, modifier = Modifier.fillMaxWidth(), height = 44.dp)
                    VSpace(8.dp)
                } else if (track.kind == TRACK_AUDIO) {
                    TuneCard(controller, track)
                    VSpace(12.dp)
                    RackCard(controller, track) { page = FxPage.Racks }
                    VSpace(12.dp)
                    if (track.shownEffects.isNotEmpty()) SectionLabel("The effects in it, in order", Modifier.padding(bottom = 6.dp))
                }
                track.shownEffects.forEachIndexed { index, effect ->
                    // Keyed so a card's slider state stays with its effect when the
                    // chain reorders or loses one.
                    androidx.compose.runtime.key(index, effect.pluginId) { EffectCard(controller, trackId, index) }
                    VSpace(8.dp)
                }
                AppButton(
                    "+ Add effect",
                    onClick = { page = FxPage.Add },
                    accent = Colors.accent,
                    filled = track.effects.isEmpty() && track.id == MASTER_TRACK_ID,
                    modifier = Modifier.fillMaxWidth(),
                    height = 44.dp,
                )
            }
        }
    } }
}

/**
 * The whole chain in two hands: how much of it, and how much room. Compare
 * plays the bare voice at the loudness the rack has, so what is heard is the
 * difference in sound and not in volume.
 */
@Composable
private fun RackCard(controller: SongController, track: Track, onChange: () -> Unit) {
    if (track.shownEffects.isEmpty()) {
        AppButton("Choose a vocal rack", onClick = onChange, accent = Colors.accent, filled = true,
            modifier = Modifier.fillMaxWidth(), height = 52.dp, fontSize = 15.sp)
        return
    }
    val rack = track.asRack()
    var depth by remember(track.id) { mutableStateOf<Float?>(null) }
    var space by remember(track.id) { mutableStateOf<Float?>(null) }
    var naming by remember(track.id) { mutableStateOf<String?>(null) }
    val color = trackColor(track.id)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Colors.panel).border(1.dp, Colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("rack-card"),
    ) {
        val name = naming
        if (name != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                NameField(name, { naming = it }, Modifier.weight(1f), maxLength = 40)
                HSpace(6.dp)
                AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), onClick = {
                    controller.saveRack(track.id, name)
                    naming = null
                })
                IconButton(CloseGlyph, onClick = { naming = null }, tint = Colors.dim)
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(rack.name, style = TitleStyle.copy(fontSize = 18.sp, color = color), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                AppButton("Change", onClick = onChange, padding = 14.dp)
            }
        }
        Knob("Depth", depth ?: rack.depth, color, onChange = {
            depth = it
            controller.previewRack(track.id, it, rack.space)
        }, onCommit = {
            depth?.let { controller.setRack(track.id, it, rack.space) }
            depth = null
        }, onReset = { controller.setRack(track.id, 0.5f, rack.space) })
        if (rack.hasSpace) Knob("Space", space ?: rack.space, color, onChange = {
            space = it
            controller.previewRack(track.id, rack.depth, it)
        }, onCommit = {
            space?.let { controller.setRack(track.id, rack.depth, it) }
            space = null
        }, onReset = { controller.setRack(track.id, rack.depth, 0.5f) })
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bare = controller.comparing == track.id
            AppButton(
                if (bare) "Hearing it dry" else "Compare dry", modifier = Modifier.weight(1f), height = 44.dp, padding = 4.dp,
                accent = if (bare) Colors.warn else Colors.text, filled = bare,
                onClick = { if (bare) controller.stopComparing() else controller.compare(track.id) },
            )
            AppButton("Save as mine", modifier = Modifier.weight(1f), height = 44.dp, padding = 4.dp, onClick = {
                naming = rack.name.removeSuffix(", changed")
            })
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Match takes", style = BodyStyle)
                Text("Evens out quiet and loud takes before the rack", style = DimStyle)
            }
            HSpace(8.dp)
            Toggle(if (rack.matchTakes) "On" else "Off", rack.matchTakes, Colors.green,
                onClick = { controller.setMatchTakes(track.id, !rack.matchTakes) }, modifier = Modifier.width(56.dp))
        }
    }
}

/** A big slider with its name and its value over it. */
@Composable
internal fun Knob(
    label: String, value: Float, color: Color, readout: String = "%.0f%%".format(value * 100), tag: String = "rack-$label",
    onChange: (Float) -> Unit, onCommit: () -> Unit, onReset: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = NameStyle, modifier = Modifier.weight(1f))
            ValueReadout(readout, style = MonoStyle.copy(fontSize = 15.sp), onReset = onReset)
        }
        MiniSlider(value, onChange, Modifier.fillMaxWidth().testTag(tag), accent = color, onCommit = onCommit, onReset = onReset)
    }
}

@Composable
private fun RackPicker(controller: SongController, track: Track, done: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Vocal racks", style = NameStyle, modifier = Modifier.weight(1f))
        AppButton("Cancel", accent = Colors.dim, onClick = done)
    }
    if (track.shownEffects.isNotEmpty()) {
        Text("This replaces the track's effects. Undo brings them back.", style = DimStyle)
        VSpace(6.dp)
    }
    val color = trackColor(track.id)
    if (controller.savedRacks.isNotEmpty()) {
        SectionLabel("Mine", Modifier.padding(vertical = 6.dp))
        for (r in controller.savedRacks) {
            var asking by remember(r.name) { mutableStateOf(false) }
            if (asking) ConfirmRow(
                question = "Delete ${r.name}?", confirmLabel = "Delete",
                onConfirm = { controller.deleteRack(r.name) }, onCancel = { asking = false },
            ) else RackRow(r.name, "Depth %.0f%%".format(r.depth * 100) + if (r.hasSpace) ", Space %.0f%%".format(r.space * 100) else "",
                track.rack?.name == r.name, color, onDelete = { asking = true }) { if (controller.applyRack(track.id, r)) done() }
            VSpace(6.dp)
        }
    }
    for ((title, racks) in listOf("From your BandLab presets" to VocalRack.entries.filter { it.his }, "Ready made" to VocalRack.entries.filterNot { it.his })) {
        SectionLabel(title, Modifier.padding(vertical = 6.dp))
        for (r in racks) {
            RackRow(r.title, r.description, track.rack?.name == r.title, color, onDelete = null) {
                if (controller.applyVocalRack(track.id, r)) done()
            }
            VSpace(6.dp)
        }
    }
}

@Composable
private fun RackRow(name: String, detail: String, current: Boolean, color: Color, onDelete: (() -> Unit)?, onPick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape)
            .background(if (current) color.copy(alpha = 0.22f) else Colors.raised)
            .clickable(onClick = onPick).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = DimStyle)
        }
        if (onDelete != null) IconButton(TrashGlyph, onClick = onDelete, tint = Colors.dim, size = 44.dp,
            modifier = Modifier.semantics { contentDescription = "Delete $name" })
        else HSpace(10.dp)
    }
}

@Composable
private fun EffectCard(controller: SongController, trackId: Int, index: Int) {
    val track = controller.song.track(trackId) ?: return
    val effect = track.shownEffects.getOrNull(index) ?: return
    val plugin = controller.plugin(effect.pluginId)
    val bypassed = effect.bypass
    val many = track.shownEffects.size > 1

    Column(Modifier.fillMaxWidth().panel().padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}",
                style = MonoDimStyle,
                modifier = Modifier.width(18.dp),
            )
            Text(
                plugin?.let { effectTitle(it) } ?: (effect.pluginId.substringAfterLast(':') + " (missing)"),
                style = NameStyle.copy(color = if (plugin == null || bypassed) Colors.dim else Colors.text),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (plugin != null) {
                Toggle(if (bypassed) "Off" else "On", !bypassed, Colors.green, onClick = {
                    controller.setEffectState(trackId, index, !bypassed, effect.mix)
                }, modifier = Modifier.width(56.dp))
            }
        }
        if (plugin == null) {
            Text("Plugin file missing, kept but not running", style = DimStyle, modifier = Modifier.padding(vertical = 6.dp))
        } else {
            val oneKnob = LibraryEffect.of(effect.pluginId)?.kind == EffectKind.OneKnob
            if (oneKnob) OneKnobRow(controller, trackId, index, plugin.ports[0], effect)
            else if (effect.pluginId == PICTURE_EQ_ID && plugin.ports.size > PICTURE_EQ_LEVEL) PictureEqBody(controller, trackId, index, plugin, effect)
            else plugin.ports.forEachIndexed { portIndex, port ->
                if (effect.pluginId in TIMED && portIndex == 0) EchoTime(controller, trackId, index, port, effect)
                else PortRow(controller, trackId, index, portIndex, port, effect.values.getOrNull(portIndex) ?: port.def, effect)
            }
            if (!bypassed && effect.pluginId in HOLDS_DOWN) HoldingRow(controller, trackId, index)
            // One that has a Mix of its own needs no second one, unless a rack
            // or an older song has set it.
            val second = remember(trackId, index, effect.pluginId) { effect.mix != 1f }
            if (second || !oneKnob && plugin.ports.none { it.name == "Mix (%)" }) MixRow(controller, trackId, index, bypassed, effect.mix)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (many) {
                // Chain order: the slot moves, the chain rebuilds (brief state reset).
                AppButton("▲", enabled = index > 0, accent = Colors.dim, fontSize = 11.sp,
                    modifier = Modifier.width(44.dp), padding = 0.dp,
                    onClick = { controller.moveEffect(trackId, index, -1) })
                AppButton("▼", enabled = index < track.shownEffects.lastIndex, accent = Colors.dim, fontSize = 11.sp,
                    modifier = Modifier.width(44.dp), padding = 0.dp,
                    onClick = { controller.moveEffect(trackId, index, +1) })
            }
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            AppButton("Remove", accent = Colors.dim, onClick = { controller.removeEffect(trackId, index) })
        }
    }
}

/** A port that is one of a few things says so in its name: "Mode (0=LP 1=HP)",
 *  with a dash for a space. */
private val CHOICES = Regex("^0=\\S+( \\d=\\S+)+$")
private fun choicesOf(unit: String): List<String>? =
    if (CHOICES.matches(unit)) unit.split(' ').map { it.substringAfter('=').replace('-', ' ') } else null

/** The two effects from elsewhere have names from elsewhere. */
private val OWN_NAMES = mapOf(
    "builtin:tap_deesser" to listOf("Threshold (dB)", "From (Hz)", "Hears (0=All-above 1=Only-there)", "Listen to (0=Voice 1=What-it-hears)"),
    "builtin:tap_tubewarmth" to listOf("Drive", "Tape to tube"),
)

/** The effects that say how far they are turning the voice down. */
private val HOLDS_DOWN = setOf("builtin:paw_comp", OPTO_ID, FET_ID, "builtin:paw_multiband", "builtin:tap_deesser", org.paw.app.model.MAXIMIZER_ID)

/** Values that are names. */
private fun wordFor(effect: Effect, port: Int, value: Float): String? {
    if (effect.pluginId != HARMONY_ID) return null
    val n = round(value).toInt()
    return when (port) {
        0 -> NOTE_NAMES[n.coerceIn(0, 11)]
        1 -> listOf("All", "Major", "Minor", "Major 5", "Minor 5", "Blues", "Harmonic").getOrNull(n)
        // A step is a second only where the scale has seven notes.
        2, 3 -> if (n == 0 || round(effect.values.getOrElse(1) { 1f }).toInt() in SEVEN) stepName(n) else "%+d notes".format(n)
        else -> null
    }
}
private val SEVEN = setOf(TuneScale.Major.ordinal, TuneScale.Minor.ordinal, TuneScale.Harmonic.ordinal)

/** The one knob of an effect that has no other. */
@Composable
private fun OneKnobRow(controller: SongController, trackId: Int, index: Int, port: PluginPort, effect: Effect) {
    var live by remember(trackId, index) { mutableStateOf<Float?>(null) }
    val value = effect.values.getOrNull(0) ?: port.def
    fun set(v: Float) {
        if (v == value) return
        controller.beginGesture()
        controller.setEffectValue(trackId, index, 0, v)
    }
    Knob(
        "Amount", (live ?: value) / 100f, trackColor(trackId), tag = "one-knob-$index",
        onChange = { live = it * 100f; controller.previewEffectValue(trackId, index, 0, it * 100f) },
        onCommit = { live?.let(::set); live = null },
        onReset = { live = null; set(LibraryEffect.of(effect.pluginId)?.start?.firstOrNull() ?: port.def) },
    )
}

/** What it is doing right now: nothing, or so many dB. A threshold can only
 *  be set by ear and by this. */
@Composable
private fun HoldingRow(controller: SongController, trackId: Int, index: Int) {
    var db by remember(trackId, index) { mutableFloatStateOf(0f) }
    LaunchedEffect(trackId, index) {
        while (true) {
            // Up at once, down slowly enough to read.
            db = maxOf(controller.holding(trackId, index), db - 0.4f)
            delay(50)
        }
    }
    Row(Modifier.fillMaxWidth().height(32.dp).testTag("holding-$index"), verticalAlignment = Alignment.CenterVertically) {
        Text("Turning down", style = DimStyle, modifier = Modifier.width(88.dp), maxLines = 1)
        Canvas(Modifier.weight(1f).height(6.dp)) {
            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(Colors.raised, cornerRadius = r)
            val w = size.width * (db / 18f).coerceIn(0f, 1f)
            if (w > 1f) drawRoundRect(Colors.warn, size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = r)
        }
        HSpace(8.dp)
        Text(if (db < 0.1f) "0 dB" else "-%.1f dB".format(db), style = MonoStyle.copy(textAlign = TextAlign.End, color = if (db < 0.1f) Colors.dim else Colors.warn), modifier = Modifier.width(72.dp))
    }
}

/** A control's label, its slider and its value. 40 dp a row, so a six
 *  control effect is one card on a phone screen. */
@Composable
private fun ControlRow(
    label: String,
    value: Float,
    readout: String,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    onReset: () -> Unit,
    accent: androidx.compose.ui.graphics.Color = Colors.accent,
) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = DimStyle,
            modifier = Modifier.width(88.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MiniSlider(
            value = value,
            accent = accent,
            onChange = onChange,
            onCommit = onCommit,
            onReset = onReset,
            modifier = Modifier.weight(1f),
        )
        HSpace(8.dp)
        ValueReadout(
            readout,
            Modifier.width(72.dp),
            style = MonoStyle.copy(textAlign = TextAlign.End),
            onReset = onReset,
        )
    }
}

@Composable
private fun MixRow(
    controller: SongController, trackId: Int, index: Int, bypassed: Boolean, mix: Float,
) {
    // Wet/dry under the plugin's own controls; 100% = fully wet.
    var live by remember { mutableStateOf<Float?>(null) }
    val shown = live ?: mix
    ControlRow(
        label = "Wet",
        value = shown.coerceIn(0f, 1f),
        readout = "%.0f%%".format(shown * 100),
        accent = Colors.green,
        // The drag only previews; the song takes the value on release, as
        // one undo step, and only when it moved.
        onChange = { pos ->
            live = pos
            controller.previewEffectMix(trackId, index, bypassed, pos)
        },
        onCommit = {
            live?.let { if (it != mix) controller.setEffectState(trackId, index, bypassed, it) }
            live = null
        },
        onReset = {
            live = null
            if (mix != 1f) controller.setEffectState(trackId, index, bypassed, 1f)
        },
    )
}

@Composable
internal fun PortRow(
    controller: SongController,
    trackId: Int,
    index: Int,
    portIndex: Int,
    port: PluginPort,
    value: Float,
    effect: Effect,
    called: String? = null,
) {
    var live by remember { mutableStateOf<Float?>(null) }
    val (own, unit) = splitPortName(OWN_NAMES[effect.pluginId]?.getOrNull(portIndex) ?: port.name)
    val label = called ?: own
    val start = LibraryEffect.of(effect.pluginId)?.start?.getOrNull(portIndex) ?: port.def
    val choices = if (port.integer) choicesOf(unit) else null
    if (choices != null) {
        val chosen = round(value).toInt().coerceIn(choices.indices)
        // Several, or long ones, get the width to themselves.
        val roomy = choices.size > 2 || choices.sumOf { it.length } > 16
        if (roomy) Text(label, style = DimStyle, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!roomy) Text(label, style = DimStyle, modifier = Modifier.width(88.dp), maxLines = 1)
            Segmented(choices, chosen, {
                if (it != chosen) {
                    controller.beginGesture()
                    controller.setEffectValue(trackId, index, portIndex, it.toFloat())
                    // An echo that bounces needs somewhere to go.
                    val e = controller.song.track(trackId)?.shownEffects?.getOrNull(index)
                    if (e?.pluginId == DELAY_ID && it == 1 && e.values.getOrNull(ECHO_SPREAD) == 0f)
                        controller.setEffectValue(trackId, index, ECHO_SPREAD, 100f)
                }
            }, Modifier.weight(1f))
        }
        return
    }
    ControlRow(
        label = label,
        value = live ?: portToPos(port, value),
        readout = (live?.let { posToPort(port, it) } ?: value).let { wordFor(effect, portIndex, it) ?: formatPortValue(port, it, unit) },
        onChange = { p ->
            live = p
            controller.previewEffectValue(trackId, index, portIndex, posToPort(port, p))
        },
        onCommit = {
            // setEffectValue is no undo step itself: push one, only for a move.
            live?.let { posToPort(port, it) }?.takeIf { it != value }?.let {
                controller.beginGesture()
                controller.setEffectValue(trackId, index, portIndex, it)
            }
            live = null
        },
        onReset = {
            live = null
            if (value != start) {
                controller.beginGesture()
                controller.setEffectValue(trackId, index, portIndex, start)
            }
        },
    )
}

private const val ECHO_SPREAD = 5

/** The time of an echo or a beat effect: in ms, or as a note that stays one when the tempo moves. */
@Composable
private fun EchoTime(controller: SongController, trackId: Int, index: Int, port: PluginPort, effect: Effect) {
    var live by remember { mutableStateOf<NoteLength?>(null) }
    val bpm = controller.song.tempoBpm
    val note = effect.note
    val ms = effect.values.getOrNull(0) ?: port.def
    fun set(ms: Float, to: NoteLength?) {
        controller.beginGesture()
        controller.setEffectValue(trackId, index, 0, ms, to)
    }
    if (note == null) PortRow(controller, trackId, index, 0, port, ms, effect) else {
        val all = NoteLength.entries
        val first = LibraryEffect.of(effect.pluginId)?.note ?: NoteLength.Quarter
        val shown = live ?: note
        ControlRow(
            label = "Time",
            value = shown.ordinal / all.lastIndex.toFloat(),
            readout = shown.title,
            onChange = { p ->
                val n = all[round(p * all.lastIndex).toInt().coerceIn(all.indices)]
                if (n != shown) {
                    live = n
                    controller.previewEffectValue(trackId, index, 0, n.ms(bpm))
                }
            },
            onCommit = {
                live?.takeIf { it != note }?.let { set(it.ms(bpm), it) }
                live = null
            },
            onReset = {
                live = null
                if (note != first) set(first.ms(bpm), first)
            },
        )
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Counted in", style = DimStyle, modifier = Modifier.width(88.dp), maxLines = 1)
        Segmented(listOf("ms", "Notes"), if (note == null) 0 else 1, {
            if (it == 1 && note == null) NoteLength.nearest(ms, bpm).let { n -> set(n.ms(bpm), n) }
            if (it == 0 && note != null) set(ms, null)
        }, Modifier.weight(1f))
    }
}

/** "Threshold (dB)" -> "Threshold" and "dB": the unit rides with the value. */
private fun splitPortName(name: String): Pair<String, String> {
    val open = name.lastIndexOf(" (")
    if (open < 0 || !name.endsWith(")")) return name to ""
    return name.substring(0, open) to name.substring(open + 2, name.length - 1)
}

// Slider position <-> port value, honoring the LADSPA log/integer hints.
private fun portToPos(port: PluginPort, value: Float): Float {
    if (port.toggled) return if (value > 0.5f) 1f else 0f
    return if (port.logarithmic && port.min > 0f) {
        (ln(value.coerceIn(port.min, port.max) / port.min) / ln(port.max / port.min))
    } else {
        ((value - port.min) / (port.max - port.min)).coerceIn(0f, 1f)
    }
}

private fun posToPort(port: PluginPort, pos: Float): Float {
    if (port.toggled) return if (pos > 0.5f) 1f else 0f
    var v = if (port.logarithmic && port.min > 0f) {
        port.min * (port.max / port.min).pow(pos)
    } else {
        port.min + pos * (port.max - port.min)
    }
    if (port.integer) v = round(v)
    return v.coerceIn(port.min, port.max)
}

private fun formatPortValue(port: PluginPort, value: Float, unit: String): String {
    val number = when {
        port.toggled -> return if (value > 0.5f) "On" else "Off"
        port.integer -> "%.0f".format(value)
        abs(value) >= 100f -> "%.0f".format(value)
        unit == "Hz" && abs(value) < 10f -> "%.2f".format(value)
        else -> "%.1f".format(value)
    }
    return when {
        unit.isEmpty() -> number
        unit == "%" || unit.startsWith(":") -> number + unit
        else -> "$number $unit"
    }
}
