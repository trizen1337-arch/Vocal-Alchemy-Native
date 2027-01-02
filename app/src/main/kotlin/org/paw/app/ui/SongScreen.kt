package org.paw.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import org.paw.app.isBeat
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Ears
import org.paw.app.barvis.Miss
import org.paw.app.barvis.Step
import org.paw.app.barvis.Where
import org.paw.app.barvis.runSteps
import kotlinx.coroutines.launch
import org.paw.app.AppPrefs
import org.paw.app.ExportKind
import org.paw.app.PeakData
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.framesPerBar

// The song workspace. Tabs in a pill at the top choose what fills the middle:
// the tracks, the beats, the lyrics or the song's settings; the mixer is a tap
// away at the bottom left. At most one panel opens over it: over the whole
// workspace in portrait, as a column on the right when the window is wide. A
// track's own pages leave the timeline in sight: they come up from below as a
// sheet that can be pulled to full height or down and away. The
// transport stays at the bottom through all of it, so nothing a musician opens
// stops the song.

/** A song opened for the first time shows this many bars. */
private const val OPENING_BARS = 10

/** Width of a panel beside the workspace when the window is wide. */
private val PANEL_W = 340.dp

@Composable
fun SongScreen(
    controller: SongController,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onRename: (String) -> Boolean = { false },
    /** The whole song as one file to go on with elsewhere. */
    onProjectFile: () -> Unit = {},
    /** Takes the finished file of a beat that is shared for others to record on; null where that can't be. */
    onShareBeat: ((java.io.File) -> Unit)? = null,
    ui: SongUi = remember(controller) { SongUi() },
    tl: TimelineState = remember(controller) { TimelineState() },
    /** What Barvis was asked for outside this song: leave it and do that. Null where nothing is outside. */
    elsewhere: ((List<Step>) -> Done)? = null,
    /** Steps that waited for this song to open, and that they are taken now. */
    todo: List<Step> = emptyList(),
    onTodo: () -> Unit = {},
    names: Collection<String> = emptyList(),
    ears: Ears? = null,
    onMiss: (Miss) -> Unit = {},
    /** The picture lessons; null while they are off. */
    onLessons: (() -> Unit)? = null,
    lessonsOpen: Boolean = false,
    onTutorial: (String) -> Boolean = { false },
    onGuide: (String) -> Boolean = { false },
) {
    val context = LocalContext.current
    val prefs = remember(context) { AppPrefs.of(context) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motion = remember(controller, tl, density) { TimelineMotion(tl, controller, ui, scope, density) }
    val savedZoom = remember(controller) { prefs.zoomFor(controller.projectDir.name) }
    remember(tl) { savedZoom?.let { tl.framesPerPx = it } }
    LaunchedEffect(tl) {
        if (savedZoom != null) return@LaunchedEffect
        val w = snapshotFlow { tl.laneWidthPx }.first { it > 0f }
        tl.framesPerPx = (controller.song.framesPerBar * OPENING_BARS / w).toFloat()
    }
    // Zoom survives leaving the song; the write sits out the pinch.
    LaunchedEffect(tl) {
        snapshotFlow { tl.framesPerPx }.collectLatest { fpp ->
            delay(400)
            prefs.setZoomFor(controller.projectDir.name, fpp)
        }
    }
    val song = controller.song
    // Every document, because some providers label MP3 and M4A as plain data;
    // the importer looks at the audio itself.
    val beatPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { controller.importBeat(it) }
    }
    val trackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> controller.importTracks(uris) }
    ui.pickTracks = { trackPicker.launch(arrayOf("*/*")) }
    ui.pickBeat = { beatPicker.launch(arrayOf("*/*")) }

    // Waveform peaks, loaded off the UI thread and keyed by take path.
    val peaks = remember(controller) { mutableStateMapOf<String, PeakData>() }
    val takeSet = remember(song.tracks) {
        song.tracks.flatMapTo(mutableSetOf()) { t -> t.clips.map { it.take } }
    }
    LaunchedEffect(takeSet) {
        for (take in takeSet) {
            if (take !in peaks) {
                controller.peaksFor(take)?.let { peaks[take] = it }
            }
        }
    }

    // The line follows the engine: report by report while the song stands
    // still, gliding on the display's own clock while it plays.
    val gliding = remember(tl) { java.util.concurrent.atomic.AtomicBoolean(false) }
    LaunchedEffect(controller, tl) {
        snapshotFlow { controller.playheadFrame }.collect {
            if (!gliding.get()) tl.follow(it, android.os.SystemClock.uptimeMillis())
        }
    }
    val rolling = controller.status.transport != TRANSPORT_STOPPED && controller.status.countdown <= 0
    LaunchedEffect(controller, tl, rolling) {
        if (!rolling) return@LaunchedEffect
        val glide = PlayheadGlide(controller.song.sampleRate)
        var last = 0L
        try {
            while (true) withInfiniteAnimationFrameNanos { now ->
                gliding.set(true)
                tl.follow(glide.next(controller.livePlayhead(), if (last == 0L) 0L else now - last), now / 1_000_000)
                last = now
            }
        } finally {
            gliding.set(false)
            tl.follow(controller.playheadFrame, android.os.SystemClock.uptimeMillis())
        }
    }

    // A song opens on the track it will record to.
    LaunchedEffect(controller) {
        if (controller.selectedTrack == null) {
            val voices = controller.song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing }
            // In somebody else's song nothing is set up here yet: the first empty track, never one that has their voice on it.
            (voices.find { it.armed } ?: voices.takeIf { controller.shared != null || org.paw.app.model.SharedLink.of(controller.projectDir) != null }?.find { it.clips.isEmpty() && it.inputDevice != org.paw.app.model.InputDevice.None })
                ?.let { selectTrack(controller, ui, it.id) }
        }
    }

    // Transient messages clear themselves.
    LaunchedEffect(controller.message) {
        if (controller.message != null) {
            delay(4000)
            controller.message = null
        }
    }

    // An open sheet goes along to the track that is chosen on the timeline.
    LaunchedEffect(controller, ui) {
        snapshotFlow { controller.selectedTrack }.drop(1).collect { id ->
            val p = ui.panel as? SongPanel.Inspector ?: return@collect
            if (id != null && id != p.trackId && controller.song.track(id) != null) ui.open(p.copy(trackId = id, focusInput = false))
        }
    }

    // Barvis: a step is what the buttons do, and what lies outside the song goes to whoever holds the screen.
    var exportMenu by remember { mutableStateOf(false) }
    fun doSteps(steps: List<Step>): Done = runSteps(steps, act = { controller.barvis(it, ui, exportMenu = { exportMenu = true }) }, elsewhere = elsewhere)
    LaunchedEffect(controller, todo) {
        if (todo.isEmpty()) return@LaunchedEffect
        onTodo()
        // Recording opens its input on demand. Waiting for an already-open mic
        // here races onTodo and could cancel the rest of a chain on recomposition.
        when (val d = doSteps(todo)) {
            is Done.Yes -> d.say?.let { controller.message = it }
            is Done.Not -> controller.message = d.why
            Done.Elsewhere -> controller.message = "Ask for this outside the song."
        }
    }

    // Back unwinds the screen one layer at a time before it leaves the song:
    // the panel, then the clip's tool and the clip itself, then back to Tracks. The top bar's
    // back button and the system back take the same steps.
    val clipSelected = controller.selectedClip != null && ui.mode == SongMode.Tracks
    val toolOpen = clipSelected && ui.edit.toolFor(controller.selectedClip?.second) != null
    val canStepBack = ui.barvisOpen || ui.adding || ui.panel != null || clipSelected || ui.mode != SongMode.Tracks
    val stepBack: () -> Unit = {
        when {
            ui.barvisOpen -> ui.barvisOpen = false
            ui.adding -> ui.adding = false
            ui.panel != null -> ui.close()
            toolOpen -> ui.edit.closeTool()
            clipSelected -> controller.selectedClip = null
            ui.mode != SongMode.Tracks -> ui.mode = SongMode.Tracks
            else -> onBack()
        }
    }
    BackHandler(enabled = canStepBack, onBack = stepBack)

    val touch = androidx.compose.ui.platform.LocalHapticFeedback.current
    val still = remember(touch, controller) { QuietHaptics(touch) { controller.status.recording || controller.status.recPending } }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides still) { BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg)) {
        val compact = maxWidth < COMPACT_WIDTH
        val short = maxHeight < SHORT_HEIGHT
        val panel = ui.panel
        val side = maxWidth >= 1120.dp
        @Composable
        fun Assistant(modifier: Modifier) {
            BarvisCard(
                BarvisHost(
                    Where.Song, run = { doSteps(it) }, say = { controller.message = it }, names = names, next = { controller.whatNext() },
                    taking = { controller.taking }, send = onMiss, ears = ears,
                    project = controller,
                    lessonsOpen = lessonsOpen,
                    openTutorial = onTutorial,
                    openGuide = onGuide,
                    guard = {
                        val before = controller.song
                        val track = controller.selectedTrack
                        val clip = controller.selectedClip
                        val valid = { before === controller.song && track == controller.selectedTrack && clip == controller.selectedClip }
                        valid
                    },
                ),
                onClose = { ui.barvisHelp = null; ui.barvisOpen = false },
                modifier = modifier.background(Colors.panel).padding(top = 6.dp),
                listening = ui.barvisListens,
                how = ui.barvisHelp,
                onMinimize = { ui.barvisHelp = it; ui.barvisOpen = false },
            )
        }
        LaunchedEffect(controller.taking) {
            if (controller.taking) ui.barvisOpen = false
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            SongTopBar(controller, ui, tl, stepBack, onOpenSettings, onRename, onProjectFile, onShareBeat, short = short, exportOpen = exportMenu, onExport = { exportMenu = it }, spoken = ears?.here == true, onLessons = onLessons)
            controller.shared?.let { SharedBar(controller, it) { ui.writing = true } }

            // Measure transport and clip controls first. Split only the remaining workspace.
            Column(Modifier.weight(1f).fillMaxWidth()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val sheet = panel is SongPanel.Inspector && compact
                        val low = sheetHeight(maxHeight)
                        // A narrow window gives the panel the whole workspace; the
                        // mode under it keeps its state for when the panel closes.
                        // The mode stays composed under a panel, so its scroll
                        // position, its choices and a looping pattern survive a
                        // visit to the inspector.
                        when (ui.mode) {
                            // Under a sheet the timeline ends where the sheet begins,
                            // so that what is chosen can be scrolled into sight.
                            SongMode.Tracks -> Box(Modifier.fillMaxSize().padding(bottom = if (sheet) low - SHEET_CORNER else 0.dp)) {
                                TracksView(controller, ui, tl, motion, peaks, compact, short)
                            }
                            SongMode.Mix -> MixerView(controller, ui, short)
                            SongMode.Beats -> BeatsMode(controller, ui, compact, short, desktop = maxWidth >= 900.dp)
                        }
                        // A narrow window gives the panel the whole workspace;
                        // touches stop at it instead of reaching the mode below.
                        if (panel != null && sheet) {
                            TrackSheet(ui, low, maxHeight, Modifier.align(Alignment.BottomCenter)) {
                                PanelHost(controller, ui, compact, onOpenSettings, Modifier.fillMaxSize())
                            }
                        } else if (panel != null && compact) {
                            // The shield is a *sibling behind* the panel, not its ancestor.
                            // It owns taps on the panel's empty space, while buttons, scrolling
                            // and other gestures on the panel receive unconsumed pointer events.
                            Box(Modifier.matchParentSize().blockTouches())
                            Column(Modifier.fillMaxSize()) {
                                // The words are written to the song, so where it stands stays in sight over them.
                                if (panel == SongPanel.Lyrics) RulerRow(controller, ui, tl, motion, tracksHeaderWidth(compact))
                                PanelHost(controller, ui, compact, onOpenSettings, Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                        Column(
                            Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MessageBanner(controller, Modifier)
                            if (panel == null) FoundTakesBanner(controller, Modifier.widthIn(max = 460.dp).fillMaxWidth())
                            if (panel == null && controller.foundTakes.isEmpty()) CutOffBanner(controller, Modifier.widthIn(max = 460.dp).fillMaxWidth())
                            if (ui.mode == SongMode.Tracks && panel == null && controller.cutOff == null) {
                                SungOpenBanner(controller, Modifier.widthIn(max = 460.dp).fillMaxWidth())
                                BeatBanner(controller, Modifier.widthIn(max = 460.dp).fillMaxWidth())
                            }
                        }
                    }
                    if (panel != null && !compact) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.line))
                        PanelHost(controller, ui, compact, onOpenSettings, Modifier.width(PANEL_W).fillMaxHeight())
                    }
                    if (ui.barvisOpen && side) Assistant(Modifier.width(PANEL_W).fillMaxHeight())
                }

                if (ui.barvisOpen && !side) Assistant(Modifier.fillMaxWidth().fillMaxHeight(0.5f))
            }
            // The open clip tool belongs to the timeline; a panel over it hides it.
            if (clipSelected && (panel == null || !compact)) {
                PatternBar(controller, ui)
                ClipToolPage(controller, ui)
            } else if (ui.mode == SongMode.Tracks && panel == null) {
                TimingHint(controller, ui)
            }
            TransportBar(controller, ui, motion, short)
        }
        controller.shared?.let { desk ->
            val who = desk.busy
            if (!desk.warned && !desk.turn && who != null) androidx.compose.ui.window.Dialog(onDismissRequest = { desk.warned = true }) {
                SharedWarning(who.who, who.you, onLook = { desk.warned = true }, onWrite = { desk.warned = true; ui.writing = true }, onOther = {
                    desk.warned = true
                    scope.launch { if (who.you) desk.takeTurn(controller.inputOptions.firstOrNull()?.device ?: org.paw.app.model.InputDevice.Mic, force = true) else { desk.askForTurn(); if (desk.asked) controller.message = "They have been told" } }
                })
            }
            if (ui.writing) androidx.compose.ui.window.Dialog(onDismissRequest = { ui.writing = false }) { WriteWords(desk, who?.takeIf { !it.you && !desk.turn }?.who) { ui.writing = false } }
        }
        TakePicker(controller, ui)
        if (ui.masteringOpen) {
            Box(Modifier.matchParentSize().blockTouches())
            MasteringPage(controller) { ui.masteringOpen = false }
        }
        if (ui.mixingOpen) {
            Box(Modifier.matchParentSize().blockTouches())
            MixPage(controller, onMaster = { ui.mixingOpen = false; ui.masteringOpen = true }, wish = remember { ui.mixWish.also { ui.mixWish = null } }) { ui.mixingOpen = false }
        }
        TrackNaming(controller, ui)
        RetakeQuestion(controller, ui)
        QuietDialog(controller)
        if (ui.adding) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { ui.adding = false })
            Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Colors.panel).testTag("add-window")) {
                Box(Modifier.matchParentSize().blockTouches())
                AddCard(controller, ui, short, Modifier.navigationBarsPadding())
            }
        }
    } }
}

/**
 * Asks for the timing test once per input and output, where it matters: before
 * the first take over something already on the timeline.
 */
@Composable
private fun TimingHint(controller: SongController, ui: SongUi) {
    val context = LocalContext.current
    val st = controller.status
    if (!st.inputOpen || st.transport != TRANSPORT_STOPPED || controller.song.endFrame == 0L) return
    val route = controller.activeOutputRoute
    val input = controller.currentInput
    var asked by remember(route, input) { mutableStateOf(AppPrefs.of(context).timingAsked("$route|${input.serialize()}")) }
    val known = remember(route, input, controller.latencyVersion) { org.paw.app.Latency.isMeasured(context, route, input) }
    if (known || asked || route.isEmpty() || route.startsWith("bt:")) return
    Row(
        Modifier.fillMaxWidth().background(Colors.panel).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Takes line up best after a timing test", style = DimStyle, modifier = Modifier.weight(1f), maxLines = 2)
        AppButton("Test", accent = Colors.accent, padding = 14.dp, onClick = { ui.open(SongPanel.Io) })
        IconButton(CloseGlyph, tint = Colors.dim, glyphSize = 16.dp, onClick = {
            AppPrefs.of(context).setTimingAsked("$route|${input.serialize()}")
            asked = true
        })
    }
}

/** A quarter arc going round the share button while a mixdown renders. */
@Composable
private fun ExportSpinner() {
    val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "export")
    val angle by turn.animateFloat(
        0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)),
        label = "export",
    )
    Canvas(Modifier.size(30.dp)) {
        drawArc(Colors.accent, angle, 100f, useCenter = false, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    }
}

private val SHEET_CORNER = 22.dp
/** What stays in sight over a sheet: the ruler and one lane. */
private val OVER_SHEET = 126.dp

private fun sheetHeight(room: Dp): Dp = (room - OVER_SHEET).coerceIn(minOf(300.dp, room), room)

/**
 * Comes up from below and stops at [low]; pulled by its handle it goes to
 * [full], or down and away.
 */
@Composable
private fun TrackSheet(ui: SongUi, low: Dp, full: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    fun px(d: Dp) = with(density) { d.toPx() }
    val rest = px(if (ui.sheetTall) full else low)
    val height = remember { Animatable(px(low) * 0.8f) }
    LaunchedEffect(rest) { height.animateTo(rest, tween(200, easing = FastOutSlowInEasing)) }
    val shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER)
    Box(modifier.fillMaxWidth().height(with(density) { height.value.toDp() }).clip(shape).background(Colors.panel)) {
        // The shield is a sibling behind the content and not around it: it
        // takes what the content leaves, and nothing falls through to the song.
        Box(Modifier.matchParentSize().blockTouches())
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth().height(20.dp).testTag("sheet-handle").semantics { contentDescription = "Pull up for the whole screen, down to close" }
                    .pointerInput(low, full) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val at = height.value
                                when {
                                    at < px(low) * 0.72f -> { ui.close(); ui.sheetTall = false }
                                    else -> {
                                        ui.sheetTall = at > (px(low) + px(full)) / 2
                                        scope.launch { height.animateTo(px(if (ui.sheetTall) full else low), tween(160)) }
                                    }
                                }
                            },
                        ) { change, dy ->
                            change.consume()
                            scope.launch { height.snapTo((height.value - dy).coerceIn(px(80.dp), px(full))) }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(38.dp, 4.dp).clip(CircleShape).background(HandleInk)) }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

private val HandleInk = Color(0xFF3B4665)

/** A transparent sibling shield: only receives hits not owned by panel content. */
private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Main)
                .changes.forEach { it.consume() }
        }
    }
}

private val TAB_W = 50.dp

/** Tracks, beats, lyrics and the song's settings, in one pill. */
@Composable
private fun ModePill(ui: SongUi, height: Dp, includeBarvis: Boolean = false) {
    Row(
        Modifier.height(height).clip(RoundedCornerShape(16.dp)).background(Colors.raised).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sheet = ui.panel == SongPanel.Lyrics || ui.panel == SongPanel.Setup
        for ((mode, glyph) in listOf(SongMode.Tracks to WaveGlyph, SongMode.Beats to PadsGlyph)) {
            val word = if (mode == SongMode.Tracks) "Song" else "Beats"
            Tab(word, word, glyph, !sheet && ui.mode == mode, "workspace-${mode.name}") {
                ui.close()
                ui.mode = mode
            }
        }
        Tab("Lyrics", "Lyrics", LinesGlyph, ui.panel == SongPanel.Lyrics, "lyrics-tab") {
            if (ui.panel == SongPanel.Lyrics) ui.close() else ui.open(SongPanel.Lyrics)
        }
        Tab("Song settings", "Settings", DialGlyph, ui.panel == SongPanel.Setup, "setup-tab") {
            if (ui.panel == SongPanel.Setup) ui.close() else ui.open(SongPanel.Setup)
        }
        if (includeBarvis) BarvisTab(ui)
    }
}

/** A picture with its [word] under it; [name] is what it is called aloud. */
@Composable
private fun Tab(name: String, word: String, glyph: Glyph, selected: Boolean, tag: String, idleColor: Color = Colors.text, onClick: () -> Unit) {
    val color = if (selected) Colors.bg else idleColor
    Column(
        Modifier.width(TAB_W).fillMaxHeight().clip(RoundedCornerShape(13.dp))
            .background(if (selected) Colors.text else Color.Transparent)
            .clickable(onClick = onClick)
            .testTag(tag)
            .semantics { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(18.dp)) { glyph(color) }
        Text(word, style = ButtonStyle.copy(fontSize = 10.sp, lineHeight = 12.sp, color = color), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 1.dp))
    }
}

// ------------------------------------------------------------------ top bar --

/**
 * Back (one step: the tool, the panel, the clip, the mode, and from Tracks the
 * song list), the tabs, sharing, and the menu of rare things. While the song
 * can't be saved, the bar says so until it can.
 */
@Composable
private fun SongTopBar(
    controller: SongController,
    ui: SongUi,
    tl: TimelineState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onRename: (String) -> Boolean,
    onProjectFile: () -> Unit,
    onShareBeat: ((java.io.File) -> Unit)?,
    short: Boolean,
    exportOpen: Boolean,
    onExport: (Boolean) -> Unit,
    spoken: Boolean,
    onLessons: (() -> Unit)?,
) {
    val song = controller.song
    val scope = rememberCoroutineScope()
    val hasAudio = remember(song) { song.endFrame > 0 }
    val canPost = hasAudio && !controller.exporting && !controller.measuring && !controller.importing
    fun postMix() {
        val kind = if (controller.cypher != null) ExportKind.Verse else ExportKind.Wav16
        scope.launch { controller.exportMixdown(kind, forPost = true) }
    }
    val isBeat = remember(song) { song.isBeat }
    val asBeat = onShareBeat.takeIf { isBeat }
    fun shareBeat(to: (java.io.File) -> Unit) { scope.launch { controller.exportMixdown(tell = false)?.let(to) } }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(Modifier.fillMaxWidth().background(Colors.panel)) {
        val split = maxWidth < 410.dp
        val showName = split || maxWidth >= 920.dp
        val bar = if (short) 48.dp else 56.dp
        val editing = renaming
        Column {
        Box(Modifier.fillMaxWidth().height(bar)) {
        if (editing != null) {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                NameField(editing, { renaming = it }, Modifier.weight(1f))
                HSpace(6.dp)
                AppButton("Save", accent = Colors.accent, filled = true, enabled = editing.isNotBlank(), onClick = {
                    // A song is a folder: the name can be taken.
                    if (onRename(editing.trim())) renaming = null
                    else controller.message = "A song with that name already exists"
                })
                HSpace(4.dp)
                IconButton(CloseGlyph, onClick = { renaming = null })
            }
            return@Box
        }
        Row(Modifier.align(Alignment.CenterStart).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(ChevronLeftGlyph, onClick = onBack, size = 48.dp, modifier = Modifier.semantics { contentDescription = "Back" })
            // The name has room only in a wide window; on a phone held upright
            // it heads the menu.
            if (!split) BarvisButton(ui)
            if (showName) Text(song.name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = if (split) 120.dp else 180.dp))
        }
        if (!split) Box(Modifier.align(Alignment.Center)) { ModePill(ui, if (short) 40.dp else 46.dp) }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                IconButton(
                    ShareGlyph,
                    enabled = hasAudio,
                    onClick = { onExport(true) },
                    modifier = Modifier.testTag("share").semantics { contentDescription = "Export" },
                )
                // Export runs for a while on a long song; the button itself says so.
                if (controller.exporting) ExportSpinner()
                DropdownMenu(expanded = exportOpen, onDismissRequest = { onExport(false) }, containerColor = Colors.raised) {
                    if (controller.exporting) {
                        DropdownMenuItem(
                            text = { Text("Cancel export · %.0f%%".format(controller.exportProgress * 100), style = BodyStyle) },
                            onClick = { onExport(false); controller.cancelExport() },
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Post to Deivox", style = BodyStyle.copy(color = Colors.accent)) },
                            enabled = canPost,
                            onClick = { onExport(false); postMix() },
                        )
                        if (asBeat != null) DropdownMenuItem(
                            text = { Text("Share as a beat", style = BodyStyle.copy(color = Colors.accent)) },
                            enabled = canPost,
                            onClick = { onExport(false); shareBeat(asBeat) },
                        )
                        // In a song for a cypher, what it is for comes first.
                        for (kind in ExportKind.entries.filter { it != ExportKind.Verse || controller.cypher != null }.sortedByDescending { it == ExportKind.Verse }) DropdownMenuItem(
                            text = { Text(kind.title, style = BodyStyle.copy(color = if (kind == ExportKind.Verse) Colors.accent else Colors.text)) },
                            onClick = { onExport(false); scope.launch { controller.exportMixdown(kind) } },
                        )
                        DropdownMenuItem(
                            text = { Text("Project file, to go on with elsewhere", style = BodyStyle) },
                            onClick = {
                                onExport(false)
                                if (controller.status.recording || controller.status.recPending || controller.startingRecord) controller.message = "Finish the recording first"
                                else onProjectFile()
                            },
                        )
                    }
                }
            }
            Box {
                IconButton(MoreGlyph, onClick = { menuOpen = true }, modifier = Modifier.testTag("menu").semantics { contentDescription = "Menu" })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Colors.raised) {
                    @Composable
                    fun item(label: String, enabled: Boolean = true, onClick: () -> Unit) = DropdownMenuItem(
                        text = { Text(label, style = BodyStyle.copy(color = if (enabled) Colors.text else Colors.dim)) },
                        enabled = enabled,
                        onClick = { menuOpen = false; onClick() },
                    )
                    Text(
                        song.name, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 240.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    item("Post to Deivox", enabled = canPost) { postMix() }
                    if (asBeat != null) item("Share as a beat", enabled = canPost) { shareBeat(asBeat) }
                    item("Rename song") { renaming = song.name }
                    item("Import tracks or stems", enabled = !controller.importing) { ui.pickTracks() }
                    item("Takes") { ui.open(SongPanel.Takes) }
                    item("Show whole song", enabled = hasAudio) {
                        ui.close()
                        ui.mode = SongMode.Tracks
                        tl.fitTo(controller.song.endFrame)
                    }
                    // Expert simultaneous capture stays out of the main Record
                    // control used for the selected audio track.
                    if (song.tracks.count { it.kind == TRACK_AUDIO && it.armed } > 1) {
                        item("Record armed tracks") { controller.toggleRecord(armedOnly = true) }
                    }
                    val quiet = !controller.status.recording && !controller.status.recPending && !controller.startingRecord && !controller.exporting
                    item("Mix for me", enabled = quiet) { ui.mixingOpen = true }
                    item("Mastering", enabled = quiet) { ui.masteringOpen = true }
                    DropdownMenuItem(
                        text = { Text("Ask Barvis", style = BodyStyle) },
                        onClick = { menuOpen = false; ui.barvisListens = false; ui.barvisOpen = true },
                        trailingIcon = if (spoken && quiet) ({
                            IconButton(MicGlyph, tint = Colors.accent, glyphSize = 18.dp, onClick = { menuOpen = false; ui.barvisHelp = null; ui.barvisListens = true; ui.barvisOpen = true }, modifier = Modifier.semantics { contentDescription = "Speak to Barvis" })
                        }) else null,
                        modifier = Modifier.testTag("ask-barvis"),
                    )
                    onLessons?.let { item("Lessons", enabled = quiet) { it() } }
                    item("App settings") { onOpenSettings() }
                }
            }
        }
    }
    if (controller.takeNeedsScreen) {
        Box(
            Modifier.fillMaxWidth().height(40.dp).background(Colors.warn.copy(alpha = 0.22f)).testTag("take-needs-screen"),
            contentAlignment = Alignment.Center,
        ) { Text("Keep this screen open until the take is done", style = ButtonStyle.copy(color = Colors.warn)) }
    }
    if (controller.saveError != null) {
        // Stays until the song is on disk again; a tap tries now.
        Box(
            Modifier.fillMaxWidth().height(40.dp).background(Colors.red.copy(alpha = 0.25f)).clickable {
                controller.message = "Not saved: ${controller.saveError}. Trying again"
                controller.retrySave()
            },
            contentAlignment = Alignment.Center,
        ) { Text("NOT SAVED. Tap to try again", style = ButtonStyle.copy(color = Colors.red)) }
    }
        if (split && editing == null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { StudioTabs(ui, short) }
        }
    }
}

@Composable
private fun StudioTabs(ui: SongUi, short: Boolean) {
    ModePill(ui, if (short) 40.dp else 46.dp, includeBarvis = true)
}

@Composable
private fun BarvisButton(ui: SongUi) {
    Box(Modifier.height(44.dp)) { BarvisTab(ui) }
}

/** The assistant uses the same icon-and-label control as the workspace tabs. */
private val BarvisGlyph: Glyph = { color ->
    val w = size.width
    val h = size.height
    drawPath(androidx.compose.ui.graphics.Path().apply {
        moveTo(w * .50f, h * .06f)
        lineTo(w * .61f, h * .39f)
        lineTo(w * .94f, h * .50f)
        lineTo(w * .61f, h * .61f)
        lineTo(w * .50f, h * .94f)
        lineTo(w * .39f, h * .61f)
        lineTo(w * .06f, h * .50f)
        lineTo(w * .39f, h * .39f)
        close()
    }, color)
}

@Composable
private fun BarvisTab(ui: SongUi) {
    Tab(
        if (ui.barvisOpen) "Hide Barvis" else if (ui.barvisHelp != null) "Resume Barvis" else "Open Barvis",
        "Barvis", BarvisGlyph, ui.barvisOpen || ui.barvisHelp != null, "studio-barvis", idleColor = Colors.accent,
    ) {
        ui.barvisListens = false
        ui.barvisOpen = !ui.barvisOpen
    }
}

/** "M-Track Duo" -> "DUO": last word if it's short, else the first five letters. */
fun shortDeviceName(name: String): String {
    val short = name.split(" ").lastOrNull()?.takeIf { it.length in 2..5 }
        ?: name.take(5).trimEnd()
    return short.uppercase()
}
