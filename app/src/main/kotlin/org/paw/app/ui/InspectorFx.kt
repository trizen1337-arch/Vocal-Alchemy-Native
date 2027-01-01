package org.paw.app.ui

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import kotlinx.coroutines.delay
import org.paw.app.SongController
import org.paw.app.model.DELAY_ID
import org.paw.app.model.Effect
import org.paw.app.model.EffectKind
import org.paw.app.model.FET_ID
import org.paw.app.model.FINE_EQ_ID
import org.paw.app.model.HARMONY_ID
import org.paw.app.model.LibraryEffect
import org.paw.app.model.MAKE_ROOM_ID
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.MAXIMIZER_ID
import org.paw.app.model.NOTE_NAMES
import org.paw.app.model.NoteLength
import org.paw.app.model.OPTO_ID
import org.paw.app.model.PICTURE_EQ_ID
import org.paw.app.model.PICTURE_EQ_LEVEL
import org.paw.app.model.PluginInfo
import org.paw.app.model.PluginPort
import org.paw.app.model.Rack
import org.paw.app.model.TIMED
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.Track
import org.paw.app.model.TuneScale
import org.paw.app.model.Typed
import org.paw.app.model.VocalRack
import org.paw.app.model.asRack
import org.paw.app.model.shownEffects
import org.paw.app.model.stepName

// A track's effects: the presets by name along the top, under them the chain
// as the sound runs through it, and one thing of it open at a time with its
// knobs. Removing one is an undo step, so it does not ask. Adding opens the
// catalog in place of all this.

private enum class FxPage { Chain, Add, Racks, Say }

/** The rack as a whole stands before its first effect. */
private const val WHOLE = -1

@Composable
internal fun InspectorFxTab(
    controller: SongController, trackId: Int, modifier: Modifier, onClose: (() -> Unit)? = null, onMastering: () -> Unit = {}, say: String? = null,
) {
    val track = controller.song.track(trackId) ?: return
    var page by remember(trackId, say) { mutableStateOf(if (say != null) FxPage.Say else FxPage.Chain) }
    // The bare voice is for listening here; leaving brings the rack back.
    DisposableEffect(controller, trackId) { onDispose { controller.stopComparing() } }
    var picked by remember(trackId) { mutableIntStateOf(WHOLE) }
    when (page) {
        FxPage.Add -> EffectBrowser(controller, modifier, onPick = { plugin ->
            controller.addEffect(trackId, plugin)
            picked = controller.song.track(trackId)?.shownEffects?.lastIndex ?: 0
            page = FxPage.Chain
        }, onCancel = { page = FxPage.Chain })
        FxPage.Racks -> PanelBody(modifier) { RackPicker(controller, track, onSay = { page = FxPage.Say }) { page = FxPage.Chain; picked = WHOLE } }
        FxPage.Say -> SayTheSound(controller, track, modifier, onCancel = { page = FxPage.Chain }, start = say) { page = FxPage.Chain; picked = WHOLE }
        FxPage.Chain -> BoxWithConstraints(modifier) { val low = maxHeight < 300.dp; Column(Modifier.fillMaxSize()) {
            val chain = track.shownEffects
            val voice = track.kind == TRACK_AUDIO && track.id != MASTER_TRACK_ID
            val open = picked.coerceIn(if (voice) WHOLE else 0, maxOf(chain.lastIndex, 0))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (voice) RackChips(controller, track, Modifier.weight(1f), onAll = { page = FxPage.Racks }, onSay = { page = FxPage.Say }) { picked = WHOLE }
                else {
                    Text(if (track.id == MASTER_TRACK_ID) "Effects on the whole song" else track.name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 14.dp))
                    if (track.id != MASTER_TRACK_ID) SayChip(Modifier.padding(horizontal = 6.dp)) { page = FxPage.Say }
                }
                if (onClose != null) IconButton(CloseGlyph, onClick = onClose, tint = Colors.dim, size = 44.dp, modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = "Close" })
            }
            if (chain.isNotEmpty()) ChainRow(controller, track, voice, open, trackColor(track), if (low) 50.dp else TILE_H, onPick = { picked = it }) { page = FxPage.Add }
            PanelBody(Modifier.weight(1f)) {
                if (track.id == MASTER_TRACK_ID) {
                    AppButton("Mastering", onClick = onMastering,
                        enabled = !controller.status.recording && !controller.status.recPending && !controller.startingRecord && !controller.exporting,
                        accent = Colors.accent, filled = true, modifier = Modifier.fillMaxWidth(), height = 46.dp)
                    VSpace(10.dp)
                }
                when {
                    chain.isEmpty() -> EmptyChain(voice, onSay = { page = FxPage.Say }.takeIf { track.id != MASTER_TRACK_ID }) { page = FxPage.Add }
                    open == WHOLE -> RackCard(controller, track) { page = FxPage.Say }
                    // Keyed so a card's knobs stay with their effect when the
                    // chain is reordered or loses one.
                    else -> key(open, chain[open].pluginId) {
                        EffectCard(controller, trackId, open, onMoved = { picked = it }, onRemoved = { picked = if (open > 0) open - 1 else if (voice) WHOLE else 0 })
                    }
                }
            }
        } }
    }
}

// ------------------------------------------------------------------ presets --

/** Every rack by name, after the button for the list of them. A tap puts it
 *  on the track; undo takes it off again. */
@Composable
private fun RackChips(controller: SongController, track: Track, modifier: Modifier, onAll: () -> Unit, onSay: () -> Unit, onPicked: () -> Unit) {
    val now = track.rack?.name?.removeSuffix(CHANGED)
    val scroll = rememberScrollState()
    val chosen = keepInSight(scroll, track.id to now)
    Row(modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(Dimens.touch).clip(RoundedCornerShape(20.dp)).background(Colors.raised).clickable(onClick = onAll).semantics { contentDescription = "All presets" },
            contentAlignment = Alignment.Center,
        ) { Canvas(Modifier.size(18.dp)) { LinesGlyph(Colors.text) } }
        // Not among the chips: the row scrolls to the chosen one.
        HSpace(8.dp)
        SayChip(onClick = onSay)
        Row(
            Modifier.weight(1f).scrollCues(scroll, vertical = false, color = Colors.panel).horizontalScroll(scroll).testTag("rack-chips"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val names = controller.savedRacks.map { it.name } + VocalRack.entries.map { it.title }
            HSpace(8.dp)
            if (track.shownEffects.isNotEmpty() && now !in names) { NameChip(track.rack?.takeIf { it.said.isNotEmpty() }?.name?.removeSuffix(CHANGED) ?: "Your chain", true, chosen) { onPicked() }; HSpace(8.dp) }
            @Composable
            fun chip(name: String, put: () -> Boolean) {
                NameChip(name, now == name, if (now == name) chosen else Modifier) { if (put()) onPicked() }
                HSpace(8.dp)
            }
            for (r in controller.savedRacks) chip(r.name) { controller.applyRack(track.id, r) }
            for (r in VocalRack.entries.sortedByDescending { it.his }) if (controller.savedRacks.none { it.name == r.title }) chip(r.title) { controller.applyVocalRack(track.id, r) }
        }
    }
}

private const val CHANGED = ", changed"

/** To the page where a sound is typed. */
@Composable
private fun SayChip(modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = Dimens.touch).clip(RoundedCornerShape(20.dp)).background(Colors.accent.copy(alpha = 0.22f).compositeOver(Colors.raised)).clickable(onClick = onClick).padding(horizontal = 14.dp).testTag("say-the-sound").semantics { contentDescription = "Say the sound" },
    contentAlignment = Alignment.Center,
) { Text("Say it", style = ButtonStyle.copy(color = Colors.accent), maxLines = 1, softWrap = false) }

/** The same with a line about each, to read and to tidy up. */
@Composable
private fun RackPicker(controller: SongController, track: Track, onSay: () -> Unit, done: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Vocal presets", style = TitleStyle.copy(fontSize = 18.sp), modifier = Modifier.weight(1f))
        AppButton("Cancel", accent = Colors.dim, onClick = done)
    }
    if (track.shownEffects.isNotEmpty()) {
        Text("This replaces the track's effects. Undo brings them back.", style = DimStyle)
        VSpace(6.dp)
    }
    val color = trackColor(track)
    val now = track.rack?.name?.removeSuffix(CHANGED)
    SectionLabel("Mine", Modifier.padding(vertical = 8.dp))
    RackRow("Say the sound", "Type what you want, and it builds the effects", false, color, onDelete = null, onPick = onSay)
    VSpace(8.dp)
    if (controller.savedRacks.isNotEmpty()) {
        for (r in controller.savedRacks) {
            var asking by remember(r.name) { mutableStateOf(false) }
            if (asking) ConfirmRow(
                question = "Delete ${r.name}?", confirmLabel = "Delete",
                onConfirm = { controller.deleteRack(r.name) }, onCancel = { asking = false },
            ) else RackRow(r.name, "Depth %.0f%%".format(r.depth * 100) + if (r.hasSpace) ", Space %.0f%%".format(r.space * 100) else "",
                now == r.name, color, onDelete = { asking = true }) { if (controller.applyRack(track.id, r)) done() }
            VSpace(8.dp)
        }
    }
    for ((title, racks) in listOf("From your BandLab presets" to VocalRack.entries.filter { it.his }, "Ready made" to VocalRack.entries.filterNot { it.his })) {
        SectionLabel(title, Modifier.padding(vertical = 8.dp))
        for (r in racks) {
            RackRow(r.title, r.description, now == r.title, color, onDelete = null) {
                if (controller.applyVocalRack(track.id, r)) done()
            }
            VSpace(8.dp)
        }
    }
}

@Composable
private fun RackRow(name: String, detail: String, current: Boolean, color: Color, onDelete: (() -> Unit)?, onPick: () -> Unit) {
    val shape = CardShape
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape)
            .background(if (current) color.copy(alpha = 0.24f).compositeOver(Colors.raised) else Colors.raised)
            .then(if (current) Modifier.border(1.5.dp, color, shape) else Modifier)
            .clickable(onClick = onPick).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = DimStyle)
        }
        if (onDelete != null) IconButton(TrashGlyph, onClick = onDelete, tint = Colors.dim, size = 44.dp,
            modifier = Modifier.semantics { contentDescription = "Delete $name" })
        else HSpace(12.dp)
    }
}

// -------------------------------------------------------------------- chain --

private val TILE_W = 82.dp
private val TILE_H = 70.dp
private val LINK_W = 10.dp

/** What the sound goes through, from left to right. One that is off is faded
 *  and the line runs past it. */
@Composable
private fun ChainRow(controller: SongController, track: Track, whole: Boolean, open: Int, color: Color, tall: Dp, onPick: (Int) -> Unit, onAdd: () -> Unit) {
    val chain = track.shownEffects
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val place = open + if (whole) 1 else 0
    LaunchedEffect(place, chain.size, scroll.maxValue) {
        // With a piece of its neighbours to both sides.
        scroll.animateScrollTo(with(density) { ((TILE_W + LINK_W) * place - TILE_W * 0.7f).roundToPx() }.coerceIn(0, scroll.maxValue))
    }
    Row(
        Modifier.fillMaxWidth().scrollCues(scroll, vertical = false, color = Colors.panel).horizontalScroll(scroll).padding(horizontal = 12.dp).testTag("chain"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun link() = Box(Modifier.width(LINK_W).height(2.dp).background(Colors.up))
        if (whole) {
            Tile("Rack", RackGlyph, open == WHOLE, true, color, tall, "rack-tile") { onPick(WHOLE) }
            link()
        }
        chain.forEachIndexed { i, e ->
            val name = controller.plugin(e.pluginId)?.let { effectTitle(it) } ?: "Missing"
            Tile(name, fxGlyph(e.pluginId), i == open, !e.bypass, color, tall, "tile-$i") { onPick(i) }
            link()
        }
        Column(
            Modifier.size(TILE_W, tall).clip(TileShape).border(1.5.dp, Colors.up, TileShape).clickable(onClick = onAdd)
                .testTag("add-effect").semantics { contentDescription = "Add effect" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        ) {
            Canvas(Modifier.size(20.dp)) { PlusGlyph(Colors.dim) }
            Text("Add", style = ButtonStyle.copy(fontSize = 12.sp, color = Colors.dim))
        }
    }
}

private val TileShape = RoundedCornerShape(16.dp)

@Composable
private fun Tile(name: String, glyph: Glyph, chosen: Boolean, on: Boolean, color: Color, tall: Dp, tag: String, onClick: () -> Unit) {
    val back = if (chosen) color.copy(alpha = 0.26f).compositeOver(Colors.raised) else Colors.raised
    Column(
        Modifier.size(TILE_W, tall).clip(TileShape).background(back).then(if (chosen) Modifier.border(1.5.dp, color, TileShape) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 4.dp).testTag(tag).semantics { selected = chosen; contentDescription = if (on) name else "$name, off" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (tall < TILE_H) 2.dp else 5.dp, Alignment.CenterVertically),
    ) {
        val fade = if (on) 1f else 0.4f
        Canvas(Modifier.size(20.dp)) { glyph((if (chosen) color else Colors.text).copy(alpha = fade)) }
        Text(
            name, style = ButtonStyle.copy(fontSize = 11.5.sp, lineHeight = 13.sp, color = Colors.text.copy(alpha = fade), textAlign = TextAlign.Center),
            maxLines = if (tall < TILE_H) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyChain(voice: Boolean, onSay: (() -> Unit)?, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().card().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No effects yet", style = TitleStyle.copy(fontSize = 17.sp))
        Text(
            if (voice) "Tap a preset above to hear it on this track, or build your own chain." else "Add the first one.",
            style = DimStyle.copy(textAlign = TextAlign.Center), modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
        )
        if (onSay != null) {
            AppButton("Say the sound", onClick = onSay, accent = Colors.accent, filled = true, height = 46.dp, modifier = Modifier.fillMaxWidth())
            VSpace(8.dp)
        }
        AppButton("Add an effect", onClick = onAdd, accent = if (onSay == null) Colors.accent else Colors.text, filled = onSay == null, height = 46.dp, modifier = Modifier.fillMaxWidth())
    }
}

// --------------------------------------------------------------------- card --

/** The title of what is open, a line about it, and its switch. While a knob
 *  is turned the line shows its value: the finger is over the knob's own. */
@Composable
private fun CardTitle(title: String, line: String, turning: Turning, color: Color, lit: Boolean = true, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TitleStyle.copy(fontSize = 17.sp, color = if (lit) Colors.text else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Over the line and not in its place: a card that changes its
            // height would slip away under the finger.
            Box {
                val now = turning.now
                Text(line, style = DimStyle.copy(fontSize = 12.5.sp, lineHeight = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(if (now == null) 1f else 0f))
                if (now != null) Text("${now.first}  ${now.second}", style = NumberStyle.copy(color = color, lineHeight = 16.sp, fontWeight = FontWeight.Bold), maxLines = 1)
            }
        }
        end()
    }
}

/**
 * The whole chain in two hands: how much of it, and how much room. Compare
 * plays the bare voice at the loudness the rack has, so what is heard is the
 * difference in sound and not in volume.
 */
@Composable
private fun RackCard(controller: SongController, track: Track, onSay: () -> Unit) {
    val rack = track.asRack()
    var depth by remember(track.id) { mutableStateOf<Float?>(null) }
    var space by remember(track.id) { mutableStateOf<Float?>(null) }
    var naming by remember(track.id) { mutableStateOf<String?>(null) }
    val turning = remember(track.id) { Turning() }
    val color = trackColor(track)
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = 10.dp).testTag("rack-card"), horizontalAlignment = Alignment.CenterHorizontally) {
        val name = naming
        if (name != null) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
            NameField(name, { naming = it }, Modifier.weight(1f), maxLength = 40)
            HSpace(8.dp)
            AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), onClick = {
                controller.saveRack(track.id, name)
                naming = null
            })
            IconButton(CloseGlyph, onClick = { naming = null }, tint = Colors.dim)
        } else CardTitle(rack.name, lineOf(rack), turning, color)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            WholeDial("Depth", depth ?: rack.depth, color, onChange = {
                depth = it
                controller.previewRack(track.id, it, rack.space)
            }, onCommit = {
                depth?.let { controller.setRack(track.id, it, rack.space) }
                depth = null
            }, onReset = { controller.setRack(track.id, 0.5f, rack.space) })
            if (rack.hasSpace) WholeDial("Space", space ?: rack.space, color, onChange = {
                space = it
                controller.previewRack(track.id, rack.depth, it)
            }, onCommit = {
                space?.let { controller.setRack(track.id, rack.depth, it) }
                space = null
            }, onReset = { controller.setRack(track.id, rack.depth, 0.5f) })
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bare = controller.comparing == track.id
            AppButton(
                if (bare) "Hearing it dry" else "Compare dry", modifier = Modifier.weight(1f), height = 44.dp, padding = 4.dp,
                accent = if (bare) Colors.warn else Colors.text, filled = bare,
                onClick = { if (bare) controller.stopComparing() else controller.compare(track.id) },
            )
            AppButton("Save as mine", modifier = Modifier.weight(1f), height = 44.dp, padding = 4.dp, onClick = {
                naming = rack.name.removeSuffix(CHANGED)
            })
        }
        if (rack.said.isNotEmpty()) AppButton("Change the words", modifier = Modifier.fillMaxWidth().padding(top = 8.dp), height = 44.dp, onClick = onSay)
        SwitchRow("Match takes", "Evens out quiet and loud takes first", rack.matchTakes, Modifier.padding(top = 6.dp)) { controller.setMatchTakes(track.id, it) }
    }
}

private fun lineOf(rack: Rack): String =
    VocalRack.entries.find { it.title == rack.name }?.description ?: if (rack.said.isNotEmpty() && !rack.name.endsWith(CHANGED)) "“${rack.said}”" else if (rack.name.endsWith(CHANGED)) "Tap its name above to put it back" else "All of its effects together"

@Composable
private fun WholeDial(label: String, value: Float, color: Color, onChange: (Float) -> Unit, onCommit: () -> Unit, onReset: () -> Unit) =
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BigDial(value, label, "%.0f".format(value * 100), color, Modifier.testTag("rack-$label"), size = 112.dp, typed = TypedPercent, onChange = onChange, onCommit = onCommit, onReset = onReset)
        Text(label, style = NameStyle.copy(fontSize = 14.sp))
    }

@Composable
private fun EffectCard(controller: SongController, trackId: Int, index: Int, onMoved: (Int) -> Unit, onRemoved: () -> Unit) {
    val track = controller.song.track(trackId) ?: return
    val effect = track.shownEffects.getOrNull(index) ?: return
    val plugin = controller.plugin(effect.pluginId)
    val lit = !effect.bypass
    val color = trackColor(track)
    val turning = remember { Turning() }
    val about = LibraryEffect.of(effect.pluginId)

    Column(Modifier.fillMaxWidth().card().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 8.dp).testTag("effect-card"), horizontalAlignment = Alignment.CenterHorizontally) {
        CardTitle(
            plugin?.let { effectTitle(it) } ?: effect.pluginId.substringAfterLast(':'),
            if (plugin == null) "Its file is missing. It is kept, but not heard" else about?.line ?: "From the effects folder",
            turning, color, lit && plugin != null,
        ) {
            if (plugin != null) Switch(lit, "This effect", Modifier.testTag("effect-switch-$index")) { controller.setEffectState(trackId, index, !it, effect.mix) }
        }
        if (plugin != null) {
            if (effect.pluginId in HOLDS_DOWN) HoldingRow(controller, trackId, index, lit)
            VSpace(8.dp)
            when {
                about?.kind == EffectKind.OneKnob -> OneKnob(controller, trackId, index, plugin.ports[0], effect, color, lit)
                effect.pluginId == PICTURE_EQ_ID && plugin.ports.size > PICTURE_EQ_LEVEL -> PictureEqBody(controller, trackId, index, plugin, effect, turning, lit)
                else -> Controls(controller, trackId, index, plugin, effect, color, lit, turning)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (track.shownEffects.size > 1) {
                // Chain order: the slot moves, the chain rebuilds (brief state reset).
                Text("Order", style = DimStyle.copy(fontSize = 12.5.sp))
                IconButton(ChevronLeftGlyph, enabled = index > 0, tint = Colors.text, modifier = Modifier.semantics { contentDescription = "Move earlier" },
                    onClick = { controller.moveEffect(trackId, index, -1); onMoved(index - 1) })
                IconButton(ChevronRightGlyph, enabled = index < track.shownEffects.lastIndex, tint = Colors.text, modifier = Modifier.semantics { contentDescription = "Move later" },
                    onClick = { controller.moveEffect(trackId, index, +1); onMoved(index + 1) })
            }
            Spacer(Modifier.weight(1f))
            AppButton("Remove", accent = Colors.dim, onClick = { controller.removeEffect(trackId, index); onRemoved() })
        }
    }
}

/** A port that is one of a few things says so in its name: "Mode (0=LP 1=HP)",
 *  with a dash for a space. */
private val CHOICES = Regex("^0=\\S+( \\d=\\S+)+$")
private fun choicesOf(port: PluginPort, unit: String): List<String>? = when {
    port.toggled -> listOf("Off", "On")
    port.integer && CHOICES.matches(unit) -> unit.split(' ').map { it.substringAfter('=').replace('-', ' ') }
    else -> null
}

/** Names that say more, or fit under a knob; null keeps the effect's own. */
private val OWN_NAMES: Map<String, List<String?>> = mapOf(
    "builtin:tap_deesser" to listOf("Threshold (dB)", "From (Hz)", "Hears (0=All-above 1=Only-there)", "Listen to (0=Voice 1=What-it-hears)"),
    "builtin:tap_tubewarmth" to listOf("Drive", "Tape to tube"),
    "builtin:paw_eq3" to listOf(null, null, "Mid at (Hz)", null),
    "builtin:paw_width" to listOf(null, null, "Mono below (Hz)"),
    "builtin:paw_crusher" to listOf(null, "Rate (Hz)"),
    HARMONY_ID to listOf(null, null, "Voice 1", "Voice 2"),
    "builtin:paw_filter" to listOf("Lets through (0=Lows 1=Highs)", null, null),
)

/** Where the order of the knobs isn't the order of the ports. */
private val KNOB_ORDER = mapOf(
    // Low, middle and top under each other.
    "builtin:paw_multiband" to listOf(2, 3, 4, 5, 6, 7, 0, 1, 8),
    "builtin:paw_eq3" to listOf(0, 1, 3, 2),
)
private val KNOB_ROWS = mapOf("builtin:paw_multiband" to listOf(3, 3, 4))

/** What does nothing in the middle although its scale has no zero there. */
private val MIDDLE = mapOf("builtin:paw_width" to 0 to 100f, OPTO_ID to 0 to 50f)

/** The effects that say how far they are turning the voice down. */
private val HOLDS_DOWN = setOf("builtin:paw_comp", OPTO_ID, FET_ID, "builtin:paw_multiband", "builtin:tap_deesser", MAXIMIZER_ID, MAKE_ROOM_ID)

private val BANDS = mapOf(LibraryEffect.GraphicEq.id to 8, FINE_EQ_ID to 15)

private fun nameAndUnit(effect: Effect, i: Int, port: PluginPort) = splitPortName(OWN_NAMES[effect.pluginId]?.getOrNull(i) ?: port.name)

/** Everything an effect can be set to: faders for an EQ's bands, a knob for
 *  what has a scale, a switch or a choice for what hasn't. */
@Composable
private fun Controls(controller: SongController, trackId: Int, index: Int, plugin: PluginInfo, effect: Effect, color: Color, lit: Boolean, turning: Turning) {
    fun valueOf(i: Int) = effect.values.getOrNull(i) ?: plugin.ports[i].def
    val bands = BANDS[effect.pluginId]?.takeIf { it < plugin.ports.size } ?: 0
    if (bands > 0) Bands(controller, trackId, index, plugin, effect, bands, color, lit, turning)
    val all = (bands until plugin.ports.size).toList()
    val (choices, scales) = all.partition { choicesOf(plugin.ports[it], nameAndUnit(effect, it, plugin.ports[it]).second) != null }
    val order = KNOB_ORDER[effect.pluginId]?.takeIf { it.size == scales.size } ?: scales
    val ownMix = plugin.ports.any { it.name == "Mix (%)" }
    // One that has a Mix of its own needs no second one, unless a rack or an
    // older song has set it.
    val second = remember(trackId, index, effect.pluginId) { effect.mix != 1f }
    val mix = !ownMix || second
    val rows = KNOB_ROWS[effect.pluginId]?.takeIf { it.sum() == order.size + if (mix) 1 else 0 } ?: knobRows(order.size + if (mix) 1 else 0)
    KnobRows(rows.sum(), rows = rows) { n, m ->
        val port = order.getOrNull(n)
        when {
            port == null -> MixKnob(controller, trackId, index, effect, if (ownMix) "Wet" else "Mix", lit, turning, m, knobSize(rows))
            port == 0 && effect.pluginId in TIMED && effect.note != null -> NoteKnob(controller, trackId, index, effect, color, lit, turning, m, knobSize(rows))
            else -> PortKnob(controller, trackId, index, port, plugin.ports[port], valueOf(port), effect, color, lit, turning, m, knobSize(rows))
        }
    }
    if (effect.pluginId in TIMED) TimeUnit(controller, trackId, index, effect, valueOf(0))
    for (i in choices) Choice(controller, trackId, index, i, plugin.ports[i], valueOf(i), effect)
}

@Composable
private fun Bands(controller: SongController, trackId: Int, index: Int, plugin: PluginInfo, effect: Effect, bands: Int, color: Color, lit: Boolean, turning: Turning) {
    val saved = (0 until bands).map { effect.values.getOrNull(it) ?: 0f }
    var live by remember { mutableStateOf<List<Float>?>(null) }
    val names = remember(plugin) { plugin.ports.take(bands).map { it.name.substringBefore(" (").replace(" kHz", "k").removeSuffix(" Hz") } }
    fun say(i: Int, v: Float) { turning.now = plugin.ports[i].name.substringBefore(" (") to "%+.1f dB".format(v) }
    BandFaders(
        names, live ?: saved, plugin.ports[0].max, color, Modifier.testTag("bands-$index"), lit,
        onTouch = { say(it, (live ?: saved)[it]) },
        onChange = { i, v ->
            live = (live ?: saved).toMutableList().also { it[i] = v }
            say(i, v)
            controller.previewEffectValue(trackId, index, i, v)
        },
        onDone = {
            // One drag is one step back, however many bands it went over.
            live?.takeIf { it != saved }?.let { l ->
                controller.beginGesture()
                for (i in l.indices) if (l[i] != saved[i]) controller.setEffectValue(trackId, index, i, l[i])
            }
            live = null
            turning.now = null
        },
        onReset = { i ->
            if (saved[i] != 0f) {
                controller.beginGesture()
                controller.setEffectValue(trackId, index, i, 0f)
            }
        },
    )
    VSpace(8.dp)
}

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
private fun OneKnob(controller: SongController, trackId: Int, index: Int, port: PluginPort, effect: Effect, color: Color, lit: Boolean) {
    var live by remember(trackId, index) { mutableStateOf<Float?>(null) }
    val value = effect.values.getOrNull(0) ?: port.def
    fun set(v: Float) {
        if (v == value) return
        controller.beginGesture()
        controller.setEffectValue(trackId, index, 0, v)
    }
    val shown = live ?: value
    BigDial(
        shown / 100f, "Amount", "%.0f".format(shown), color, Modifier.testTag("one-knob-$index"), rings = true, lit = lit, typed = TypedPercent,
        onChange = { live = it * 100f; controller.previewEffectValue(trackId, index, 0, it * 100f) },
        onCommit = { live?.let(::set); live = null },
        onReset = { live = null; set(LibraryEffect.of(effect.pluginId)?.start?.firstOrNull() ?: port.def) },
    )
    if (effect.mix != 1f) MixKnob(controller, trackId, index, effect, "Mix", lit, null, Modifier, 54.dp)
}

/** What it is doing right now: nothing, or so many dB. A threshold can only
 *  be set by ear and by this. */
@Composable
private fun HoldingRow(controller: SongController, trackId: Int, index: Int, lit: Boolean) {
    var db by remember(trackId, index) { mutableFloatStateOf(0f) }
    LaunchedEffect(trackId, index) {
        while (true) {
            // Up at once, down slowly enough to read.
            db = maxOf(controller.holding(trackId, index), db - 0.4f)
            delay(50)
        }
    }
    Row(Modifier.fillMaxWidth().height(30.dp).testTag("holding-$index"), verticalAlignment = Alignment.CenterVertically) {
        Text("Turning down", style = DimStyle.copy(fontSize = 12.5.sp), maxLines = 1)
        HSpace(10.dp)
        Canvas(Modifier.weight(1f).height(9.dp)) {
            // A light for every dB at first, where it matters, then for two.
            val lamps = 18; val gap = 3.dp.toPx(); val w = (size.width - gap * (lamps - 1)) / lamps
            for (i in 0 until lamps) drawRoundRect(
                if (lit && db > lampAt(i)) Colors.warn else Colors.well, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(2.dp.toPx()),
            )
        }
        Text(
            if (db < 0.1f || !lit) "0 dB" else "-%.1f dB".format(db), modifier = Modifier.width(62.dp),
            style = NumberStyle.copy(textAlign = TextAlign.End, color = if (db < 0.1f || !lit) Colors.dim else Colors.warn), maxLines = 1,
        )
    }
}

private fun lampAt(i: Int): Float = if (i < 12) i + 0.1f else 12f + (i - 12) * 2f

/** Wet against dry; at the end it is all effect. */
@Composable
private fun MixKnob(controller: SongController, trackId: Int, index: Int, effect: Effect, name: String, lit: Boolean, turning: Turning?, modifier: Modifier, size: Dp) {
    var live by remember { mutableStateOf<Float?>(null) }
    val mix = effect.mix
    val shown = live ?: mix
    KnobCell(
        shown.coerceIn(0f, 1f), name, "%.0f%%".format(shown * 100), Colors.on, size = size, lit = lit, turning = turning, modifier = modifier,
        dial = Modifier.testTag("mix-$index"), typed = TypedPercent,
        // The drag only previews; the song takes the value on release, as
        // one undo step, and only when it moved.
        onChange = { pos ->
            live = pos
            controller.previewEffectMix(trackId, index, effect.bypass, pos)
        },
        onCommit = {
            live?.let { if (it != mix) controller.setEffectState(trackId, index, effect.bypass, it) }
            live = null
        },
        onReset = {
            live = null
            if (mix != 1f) controller.setEffectState(trackId, index, effect.bypass, 1f)
        },
    )
}

@Composable
internal fun PortKnob(
    controller: SongController, trackId: Int, index: Int, portIndex: Int, port: PluginPort, value: Float, effect: Effect,
    color: Color, lit: Boolean, turning: Turning?, modifier: Modifier, size: Dp, called: String? = null,
) {
    var live by remember { mutableStateOf<Float?>(null) }
    val (own, unit) = nameAndUnit(effect, portIndex, port)
    val start = LibraryEffect.of(effect.pluginId)?.start?.getOrNull(portIndex) ?: port.def
    val now = live?.let { posToPort(port, it) } ?: value
    fun set(v: Float) {
        // setEffectValue is no undo step itself: push one, only for a move.
        if (v == value) return
        controller.beginGesture()
        controller.setEffectValue(trackId, index, portIndex, v)
    }
    KnobCell(
        value = live ?: portToPos(port, value), label = called ?: own,
        readout = wordFor(effect, portIndex, now) ?: formatPortValue(port, now, unit),
        color = color, lit = lit, turning = turning, modifier = modifier, size = size, dial = Modifier.testTag("knob-$index-$portIndex"),
        middle = (MIDDLE[effect.pluginId to portIndex] ?: 0f.takeIf { port.min < 0f && port.max > 0f && own != "Threshold" })?.let { portToPos(port, it) } ?: 0f,
        steps = if (port.integer) (port.max - port.min).toInt() else 0,
        // What reads as a name, a key or a step of the scale, is only turned.
        typed = if (wordFor(effect, portIndex, now) != null) null else Typed(unit, port.min, port.max) { portToPos(port, it) },
        onChange = { p ->
            live = p
            controller.previewEffectValue(trackId, index, portIndex, posToPort(port, p))
        },
        onCommit = { live?.let { set(posToPort(port, it)) }; live = null },
        onReset = { live = null; set(start) },
    )
}

/** One of a few things, or on and off. */
@Composable
private fun Choice(controller: SongController, trackId: Int, index: Int, portIndex: Int, port: PluginPort, value: Float, effect: Effect) {
    val (label, unit) = nameAndUnit(effect, portIndex, port)
    val choices = choicesOf(port, unit) ?: return
    val chosen = round(value).toInt().coerceIn(choices.indices)
    fun choose(i: Int) {
        if (i == chosen) return
        controller.beginGesture()
        controller.setEffectValue(trackId, index, portIndex, i.toFloat())
        // An echo that bounces needs somewhere to go.
        val e = controller.song.track(trackId)?.shownEffects?.getOrNull(index)
        if (e?.pluginId == DELAY_ID && i == 1 && e.values.getOrNull(ECHO_SPREAD) == 0f) controller.setEffectValue(trackId, index, ECHO_SPREAD, 100f)
    }
    if (choices == listOf("Off", "On")) {
        SwitchRow(label, null, chosen == 1) { choose(if (it) 1 else 0) }
        return
    }
    // Several, or long ones, get the width to themselves.
    val roomy = choices.size > 2 || choices.sumOf { it.length } > 16
    if (roomy) Text(label, style = DimStyle, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 5.dp))
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!roomy) Text(label, style = DimStyle, modifier = Modifier.width(96.dp), maxLines = 1)
        Segmented(choices, chosen, ::choose, Modifier.weight(1f))
    }
}

private const val ECHO_SPREAD = 5

/** The time of an echo or a beat effect as a note, which stays one when the
 *  tempo moves. */
@Composable
private fun NoteKnob(controller: SongController, trackId: Int, index: Int, effect: Effect, color: Color, lit: Boolean, turning: Turning, modifier: Modifier, size: Dp) {
    var live by remember { mutableStateOf<NoteLength?>(null) }
    val note = effect.note ?: return
    val bpm = controller.song.tempoBpm
    val all = NoteLength.entries
    val first = LibraryEffect.of(effect.pluginId)?.note ?: NoteLength.Quarter
    val shown = live ?: note
    fun set(to: NoteLength) {
        if (to == note) return
        controller.beginGesture()
        controller.setEffectValue(trackId, index, 0, to.ms(bpm), to)
    }
    KnobCell(
        shown.ordinal / all.lastIndex.toFloat(), "Time", shown.title, color, lit = lit, turning = turning, modifier = modifier, size = size,
        steps = all.lastIndex, dial = Modifier.testTag("knob-$index-0"),
        onChange = { p ->
            val n = all[round(p * all.lastIndex).toInt().coerceIn(all.indices)]
            live = n
            controller.previewEffectValue(trackId, index, 0, n.ms(bpm))
        },
        onCommit = { live?.let(::set); live = null },
        onReset = { live = null; set(first) },
    )
}

@Composable
private fun TimeUnit(controller: SongController, trackId: Int, index: Int, effect: Effect, ms: Float) {
    fun set(ms: Float, to: NoteLength?) {
        controller.beginGesture()
        controller.setEffectValue(trackId, index, 0, ms, to)
    }
    val bpm = controller.song.tempoBpm
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Time in", style = DimStyle, modifier = Modifier.width(96.dp), maxLines = 1)
        Segmented(listOf("ms", "Notes"), if (effect.note == null) 0 else 1, {
            if (it == 1 && effect.note == null) NoteLength.nearest(ms, bpm).let { n -> set(n.ms(bpm), n) }
            if (it == 0 && effect.note != null) set(ms, null)
        }, Modifier.weight(1f))
    }
}

/** "Threshold (dB)" -> "Threshold" and "dB": the unit rides with the value. */
private fun splitPortName(name: String): Pair<String, String> {
    val open = name.lastIndexOf(" (")
    if (open < 0 || !name.endsWith(")")) return name to ""
    return name.substring(0, open) to name.substring(open + 2, name.length - 1)
}

// Knob position <-> port value, honoring the LADSPA log/integer hints.
internal fun portToPos(port: PluginPort, value: Float): Float =
    if (port.logarithmic && port.min > 0f) (ln(value.coerceIn(port.min, port.max) / port.min) / ln(port.max / port.min))
    else ((value - port.min) / (port.max - port.min)).coerceIn(0f, 1f)

internal fun posToPort(port: PluginPort, pos: Float): Float {
    var v = if (port.logarithmic && port.min > 0f) port.min * (port.max / port.min).pow(pos) else port.min + pos * (port.max - port.min)
    if (port.integer) v = round(v)
    return v.coerceIn(port.min, port.max)
}

/** As few figures as say it: it stands under a knob. */
internal fun formatPortValue(port: PluginPort, value: Float, unit: String): String {
    val a = abs(value)
    return when {
        unit == "Hz" && a >= 1000f -> if (a >= 9950f) "%.0f kHz".format(value / 1000) else "%.1f kHz".format(value / 1000)
        port.integer || unit == "%" || unit == "deg" || a >= 100f || unit == "ms" && a >= 10f || unit == "Hz" && a >= 10f -> "%.0f".format(value) + tail(unit)
        a < 10f && (unit == "Hz" || unit == "ms" && a < 1f) -> "%.2f".format(value) + tail(unit)
        else -> "%.1f".format(value) + tail(unit)
    }.let { if (it.startsWith("-0") && it.drop(1).none { c -> c in '1'..'9' }) it.drop(1) else it }
}

private fun tail(unit: String) = when {
    unit.isEmpty() || unit == "%" || unit.startsWith(":") -> unit
    unit == "deg" -> "°"
    unit == "Q" -> ""
    else -> " $unit"
}
