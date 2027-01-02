package org.paw.app

import org.paw.app.barvis.songNamed
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.paw.app.model.InputDevice
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.InputOption
import org.paw.app.model.inputFrom
import org.paw.app.model.PickedDoc
import org.paw.app.model.ProjectStore
import org.paw.app.model.SongRescue
import org.paw.app.social.AgeConfirmation
import org.paw.app.social.PlayAge
import org.paw.app.social.Beat
import org.paw.app.social.BeatTag
import org.paw.app.social.Goal
import org.paw.app.social.forFile
import org.paw.app.social.Mixdown
import org.paw.app.social.Route as SocialRoute
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.SongNote
import org.paw.app.social.StudioDoor
import org.paw.app.social.barvisDo
import org.paw.app.social.barvisMissed
import org.paw.app.social.barvisNames
import org.paw.app.social.says
import org.paw.app.ui.ExportChoice
import org.paw.app.ui.FirstRecordingGuideOverlay
import org.paw.app.ui.FirstRecordingGuidePill
import org.paw.app.ui.OptionsScreen
import org.paw.app.ui.ProjectListScreen
import org.paw.app.ui.RescueState
import org.paw.app.ui.SongScreen

private sealed interface Nav {
    data object Projects : Nav
    data object Song : Nav

    /** "Make a beat". */
    data object Beats : Nav

    /** Settings, opened from the song list or from inside a song. */
    data class Options(val fromSong: Boolean) : Nav
    /** Both lead back to where they were opened: the settings, or the songs. */
    data class Problem(val back: Nav, val fault: Fault? = null) : Nav
    data class Credits(val back: Nav) : Nav
    /** The picture lessons, from the songs, a song or the settings. */
    data class Lessons(val back: Nav, val first: String? = null) : Nav
}

/** How long after the last change of devices the sound is opened anew. */
private const val PLUG_SETTLES_MS = 300L
private const val KEEP_AWAKE_WINDOW_MS = 5 * 60_000L

class MainActivity : ComponentActivity() {

    /** Bumped by every touch; the five-minute keep-awake counts from here. */
    private var lastInteractionMs by mutableLongStateOf(SystemClock.uptimeMillis())

    /** Who waits to hear whether the microphone was allowed. */
    private var micAnswer: ((Boolean) -> Unit)? = null

    override fun onUserInteraction() {
        lastInteractionMs = SystemClock.uptimeMillis()
    }

    /**
     * Bumped when the app returns to the foreground.
     * A key of the stream-opening effect, so returning reopens on whatever is
     * connected now.
     */
    private var foregroundEpoch by mutableStateOf(0)
    private val lifecycleStateBuf = LongArray(ENGINE_STATE_SLOTS)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Faults.watch(this)
        // A take that ended with the app may have left the phone quiet.
        if (alive == 0) QuietTakes.clearLeftover(this)
        alive++
        if (savedInstanceState == null) follow(intent)
        val store = ProjectStore(applicationContext)
        val prefs = AppPrefs.of(this)
        BarvisHome.context = applicationContext

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                if (!org.paw.app.social.throughTheDoor(remember { org.paw.app.social.SocialApi({ org.paw.app.social.BuildDefaults.SERVER }, { null }) }, exit = { finish() })) return@MaterialTheme
                var nav by remember { mutableStateOf<Nav>(Nav.Projects) }
                // The social frame around the song list: feed, battles, crews,
                // chat, profile. One for the whole app, with its own settings
                // and its own player, so a song or an upload outlives this screen.
                val social = remember { SocialSession.shared(applicationContext) }
                // An account from before birthdays were asked: its owner is asked here instead of everybody at the door.
                var said by remember { mutableStateOf(!org.paw.app.BuildConfig.PLAY || PlayAge.confirmed(applicationContext)) }
                if (!said && social.me?.askAdult == true) {
                    AgeConfirmation(confirm = { PlayAge.confirm(applicationContext); said = true }, exit = { finish() })
                    return@MaterialTheme
                }
                // Again when somebody signs in. A copy without Google's age check does nothing here.
                LaunchedEffect(social.signedIn) { social.askAge(this@MainActivity) }
                // An export waiting for its answer: post it, or send it off the app.
                var exportChoice by remember { mutableStateOf<File?>(null) }
                var controller by remember { mutableStateOf<SongController?>(null) }
                var beats by remember { mutableStateOf<BeatRoom?>(null) }
                var guide by remember { mutableStateOf<org.paw.app.barvis.FirstRecordingGuideState?>(null) }
                val lessonsOn = !social.unsure && remember(social.young != null) { org.paw.app.social.Lessons.shown(applicationContext, social.young != null) }
                // Empty until songs from older installs have moved out of the
                // private folder: one opened mid-copy would be removed under
                // its own controller.
                var entries by remember { mutableStateOf(emptyList<ProjectStore.Entry>()) }
                var songsReady by remember { mutableStateOf(false) }
                // Off the UI thread: every song is a few looks into a folder the phone shares with others.
                suspend fun lookAgain() { entries = withContext(Dispatchers.IO) { store.list() } }
                // Held here, not in the song screen, so a visit to Settings
                // comes back to the same mode, panel and view.
                // However this screen goes away, the open song is closed the
                // way the back button closes it: a running take lands on the
                // timeline and the last edits are saved.
                DisposableEffect(Unit) {
                    onDispose {
                        controller?.let {
                            it.stop()
                            // Unless the next screen has already opened its own.
                            if (alive <= 1) Engine.closeStreams()
                        }
                        controller = null
                    }
                }
                DisposableEffect(controller) {
                    shown = controller
                    controller?.hidden = hidden
                    onDispose { shown = null }
                }
                // Nothing in the app buzzes while the microphone records: the phone shakes, and that is in the take.
                val here = androidx.compose.ui.platform.LocalView.current
                val taping = controller?.status?.let { it.recording || it.recPending } == true
                androidx.compose.runtime.SideEffect { here.isHapticFeedbackEnabled = !taping }
                // What the next song opens on: its lyrics, when that is what was asked for.
                var openOn by remember { mutableStateOf<org.paw.app.ui.SongPanel?>(null) }
                // What Barvis was asked to do in the song that is only opening.
                var todo by remember { mutableStateOf<Pair<SongController, List<org.paw.app.barvis.Step>>?>(null) }
                val songUi = remember(controller) { org.paw.app.ui.SongUi().also { ui -> openOn?.let { ui.open(it) }; openOn = null } }
                val songTimeline = remember(controller) { org.paw.app.ui.TimelineState() }
                // Read after the list shows, so a slow card never holds it up.
                var summaries by remember { mutableStateOf(emptyMap<File, ProjectStore.Summary>()) }
                // Songs an earlier install left in the folder; see SongRescue.
                var leftBehind by remember { mutableStateOf(emptyList<String>()) }
                // And songs in the app from before it was com.deivox, when there are none of the first kind.
                var oldApp by remember { mutableStateOf(false) }
                LaunchedEffect(entries, songsReady) {
                    if (songsReady) withContext(Dispatchers.IO) { store.leftBehind().ifEmpty { null } to store.inOldApp() }.let { (mine, old) -> leftBehind = mine ?: old; oldApp = mine == null && old.isNotEmpty() }
                }
                // "Not now" is for this visit; Settings has the button as well.
                var rescueLater by remember { mutableStateOf(false) }
                // Copying goes on whatever becomes of this screen; it only looks.
                val rescue = RescueDesk.state
                LaunchedEffect(rescue) {
                    if (rescue is RescueState.Done || rescue is RescueState.Working) lookAgain()
                }
                val songsFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
                    if (tree != null) RescueDesk.bring(store) { PickedDoc.of(contentResolver, tree) }
                }
                // What a song that comes in records from: an interface if one is plugged in.
                val newInput = {
                    usbAudioDevices(getSystemService(AUDIO_SERVICE) as android.media.AudioManager).firstOrNull { it.isInput }?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
                }
                val work = androidx.compose.runtime.rememberCoroutineScope()
                val projectFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) ProjectDesk.open(applicationContext, store, uri, newInput())
                }
                var saving by remember { mutableStateOf<File?>(null) }
                val projectPlace = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val file = saving
                    saving = null
                    if (uri != null && file != null) work.launch {
                        val ok = withContext(Dispatchers.IO) { ProjectDesk.save(applicationContext, file, uri) }
                        Toast.makeText(this@MainActivity, if (ok) "Saved" else "It couldn't be saved there", Toast.LENGTH_LONG).show()
                        if (ok) ProjectDesk.close()
                    }
                }
                // Songs that came in as a file show up as soon as they are there.
                val project = ProjectDesk.state
                LaunchedEffect(project) { if (project is org.paw.app.ui.ProjectState.Opened) lookAgain() }
                fun bringSongs() {
                    // Where its progress shows.
                    nav = Nav.Projects
                    social.select(org.paw.app.social.Tab.Studio)
                    try {
                        songsFolder.launch(PickedDoc.startAt(if (oldApp) ProjectStore.OLD_FOLDER else ProjectStore.folderName(this)))
                    } catch (e: android.content.ActivityNotFoundException) {
                        Toast.makeText(this, "This phone has no folder picker", Toast.LENGTH_LONG).show()
                    }
                }
                // Only the ones that changed are read again.
                val summed = remember { HashMap<File, Pair<Long, ProjectStore.Summary>>() }
                LaunchedEffect(entries) {
                    val known = HashMap(summed)
                    val now = withContext(Dispatchers.IO) {
                        entries.mapNotNull { e -> (known[e.dir]?.takeIf { it.first == e.lastModified } ?: store.summary(e.dir)?.let { e.lastModified to it })?.let { e.dir to it } }.toMap()
                    }
                    summed.clear()
                    summed.putAll(now)
                    summaries = now.mapValues { it.value.second }
                }
                LaunchedEffect(Unit) {
                    val failed = withContext(Dispatchers.IO) { store.migrate() }
                    lookAgain()
                    songsReady = true
                    if (failed > 0) {
                        Toast.makeText(
                            this@MainActivity,
                            "$failed song(s) could not be moved to Documents/${ProjectStore.folderName(this@MainActivity)}",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }

                // A recorder must not die to the lock screen mid-take, so a
                // busy transport always holds the screen. Past that, On holds
                // it for good and FiveMinutes until five minutes after the
                // last touch, so a forgotten phone stops draining.
                val keepAwakeMode = prefs.keepAwakeMode
                val keepFlag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                LaunchedEffect(keepAwakeMode) {
                    when (keepAwakeMode) {
                        KeepAwakeMode.On -> window.addFlags(keepFlag)
                        KeepAwakeMode.Off -> window.clearFlags(keepFlag)
                        KeepAwakeMode.FiveMinutes -> while (true) {
                            val c = controller
                            val busy = c != null && (
                                c.status.transport != TRANSPORT_STOPPED ||
                                    c.status.recording || c.status.recPending
                                )
                            val deadline = lastInteractionMs + KEEP_AWAKE_WINDOW_MS
                            val now = SystemClock.uptimeMillis()
                            if (busy || now < deadline) {
                                window.addFlags(keepFlag)
                                delay(if (busy) 1_000L else deadline - now)
                            } else {
                                window.clearFlags(keepFlag)
                                // Sleep until the next touch brings the hold back.
                                snapshotFlow { lastInteractionMs }.first {
                                    it + KEEP_AWAKE_WINDOW_MS > SystemClock.uptimeMillis()
                                }
                            }
                        }
                    }
                }
                val endpoints = rememberAudioEndpoints()
                val devices = endpoints.usb

                var hasMic by remember { mutableStateOf(hasMicPermission()) }
                var studioPermission by remember { mutableStateOf<SongController?>(null) }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    hasMic = granted
                    if (!granted) studioPermission?.microphoneUnavailable("Microphone access was denied")
                    studioPermission = null
                    micAnswer?.invoke(granted)
                    micAnswer = null
                }
                // Barvis is spoken to through the phone's own speech service. The microphone
                // is the studio's, so it is taken from an open song for that long.
                fun ears(c: SongController?) = BarvisEars(
                    applicationContext,
                    allowed = { then -> if (hasMicPermission()) then(true) else { micAnswer = then; permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) } },
                    quiet = { then ->
                        social.stopPlaying()
                        if (c == null) then() else work.launch {
                            if (c.status.transport != TRANSPORT_STOPPED) c.stopAll()
                            c.putMicAway(true)
                            kotlinx.coroutines.withTimeoutOrNull(2_000) { snapshotFlow { c.status.inputOpen }.first { !it } }
                            then()
                        }
                    },
                    back = { c?.putMicAway(false) },
                )
                val appEars = remember { ears(null) }
                val songEars = remember(controller) { controller?.let { ears(it) } }

                // A song made together, while it opens and while it is sent before it closes.
                var joining by remember { mutableStateOf<SharedDesk?>(null) }
                var parting by remember { mutableStateOf<SharedDesk?>(null) }
                var afterwards by remember { mutableStateOf<() -> Unit>({}) }

                fun openSong(dir: File) {
                    val song = store.load(dir)
                    if (song == null) {
                        // Both the manifest and its backup failed to parse.
                        Toast.makeText(
                            this, "Can't open ${dir.name}: song file unreadable",
                            Toast.LENGTH_LONG,
                        ).show()
                        return
                    }
                    beats?.close()
                    beats = null
                    controller?.shared?.forget()
                    controller?.stop()
                    // The studio has the speaker to itself while a song is open.
                    social.stopPlaying()
                    // The controller owns its coroutines; nothing song-scoped
                    // runs on the composition scope.
                    val fromBackup = store.opensFromBackup(dir)
                    // Preserve monitoring preferences stored with the song.
                    controller = SongController(applicationContext, store, dir, song).also {
                        it.releaseIdleMic = Engine::releaseIdleInput
                        it.asksAboutQuiet = true
                        it.start()
                        it.cypher = (SongNote.read(dir).second as? Goal.Verse)?.cypher
                        if (fromBackup) it.message = "Opened the last good copy of this song. The newest edit may be missing"
                    }
                    nav = Nav.Song
                }

                // The input stream follows the armed tracks' chosen device;
                // the output follows the master-screen choice.
                val usbInputs = remember(devices) { devices.filter { it.isInput } }
                val inputOptions = remember(devices) {
                    usbInputs.map { InputOption(InputDevice.Usb(it.name), it.name) } +
                        InputOption(InputDevice.Mic, "Phone mic")
                }
                // Wired and Bluetooth are monitoring paths like any other, so
                // every connected playback endpoint is listed, not only the
                // interfaces.
                val outputOptions = remember(endpoints.outputs) {
                    endpoints.outputs.map { DeviceOption(it.key, it.name) }
                }
                LaunchedEffect(controller, inputOptions, outputOptions) {
                    controller?.inputOptions = inputOptions
                    controller?.outputOptions = outputOptions
                }

                // The armed track's input, as far as it is connected.
                val chosenInput = controller?.let { c ->
                    c.song.tracks.filter { it.armed }.map { it.inputFrom(inputOptions) }.firstOrNull { d -> inputOptions.any { it.device == d } }
                } ?: usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic

                // The saved route resolves against what is connected; AUTO
                // takes the first in preference order (interface, wired,
                // Bluetooth, then the speaker). A route that has gone away
                // falls back to AUTO rather than to the speaker.
                val outPref = controller?.outputDevice ?: ""
                val outDevice = endpoints.outputs.firstOrNull { it.key == outPref }
                    ?: endpoints.outputs.firstOrNull()

                val studioVisible = nav == Nav.Song || nav is Nav.Options
                val demand = controller?.let { studioVisible && it.microphoneRequested } == true
                LaunchedEffect(controller, chosenInput) {
                    controller?.configuredInput = chosenInput
                    controller?.retryMicrophone()
                }
                fun reopenStreams(c: SongController) {
                    val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
                    val outId = outDevice?.id ?: builtinSpeakerId(am)
                    val listens = studioVisible && c.microphoneRequested && hasMicPermission()
                    val inId = if (!listens) 0 else if (chosenInput == InputDevice.Mic) builtinMicId(am)
                    else usbInputs.firstOrNull { InputDevice.Usb(it.name) == chosenInput }?.id ?: 0
                    val input = if (inId == 0) InputDevice.None else chosenInput
                    c.openStreams(inId, outId, input, outDevice?.key ?: PHONE_SPEAKER) {
                        Engine.openDemandStreams(inId, outId, org.paw.app.model.SAMPLE_RATE, input == InputDevice.Mic)
                    }
                }
                val deviceIds = remember(devices) { devices.map { it.id } }
                val route = listOf(controller, chosenInput, outDevice?.id, deviceIds, foregroundEpoch)
                val opened = remember { arrayOfNulls<Any>(1) }
                LaunchedEffect(route, demand, hasMic) {
                    val c = controller ?: return@LaunchedEffect
                    if (c.hidden && !c.status.recording && !c.status.recPending) return@LaunchedEffect
                    val was = opened[0] as? List<*>
                    if (was != null && was[0] === c) {
                        // Do not switch the live microphone during a take or while its writer drains.
                        if (!demand || chosenInput != c.currentInput) {
                            snapshotFlow { (!c.status.recording && !c.status.recPending) || c.status.deviceLost }.first { it }
                        }
                        if (was[2] != outDevice?.id || was[3] != deviceIds) delay(PLUG_SETTLES_MS)
                    }
                    opened[0] = route
                    reopenStreams(c)
                    if (demand && !hasMicPermission() && studioPermission == null && micAnswer == null) {
                        studioPermission = c
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    snapshotFlow { c.status.deviceLost }.collect { lost ->
                        if (lost) { delay(PLUG_SETTLES_MS); reopenStreams(c) }
                    }
                }
                fun closeSong() {
                    controller?.shared?.forget()
                    beats?.close()
                    beats = null
                    controller?.stop()
                    Engine.closeStreams()
                    controller = null
                    work.launch { lookAgain() }
                    nav = Nav.Projects
                }
                // Leaves the open song the way its back button does. One made
                // together is sent first, and only then [then].
                fun leaveSong(then: () -> Unit = {}) {
                    val c = controller
                    val desk = c?.shared
                    if (desk == null || !desk.turn) { closeSong(); then(); return }
                    if (parting != null) return
                    parting = desk
                    afterwards = then
                    work.launch {
                        // What is being recorded lands on the timeline first.
                        if (c.status.transport != TRANSPORT_STOPPED || c.status.recording) c.stopAll()
                        kotlinx.coroutines.withTimeoutOrNull(5_000) { snapshotFlow { c.status.recording || c.status.recPending || c.importing }.first { !it } }
                        if (desk.close()) { parting = null; closeSong(); then() }
                    }
                }
                // Opens a song made together. With [from], a song of one's own is what it begins with; with [sound], a beat.
                fun openShared(id: String, title: String, from: File? = null, sound: File? = null, own: File? = null) {
                    if (!songsReady || joining != null || parting != null) return
                    val wire = org.paw.app.social.SocialWire(social.api, File(cacheDir, "wire").apply { mkdirs() })
                    val desk = SharedDesk(applicationContext, store, id, wire)
                    joining = desk
                    social.stopPlaying()
                    work.launch {
                        try {
                            if (from != null) withContext(Dispatchers.IO) {
                                val copy = store.copyForCollab(from, title)
                                org.paw.app.model.SharedLink(id, title, yours = true).write(copy)
                            }
                            val dir = desk.open(newInput())
                            entries = store.list()
                            if (joining !== desk) { desk.drop(); return@launch }
                            openSong(dir)
                            val c = controller?.takeIf { it.projectDir == dir } ?: run { desk.drop(); return@launch }
                            desk.attach(c, work)
                            if (sound != null && desk.turn) c.importBeat(android.net.Uri.fromFile(sound))
                            // What it begins with is everybody's at once.
                            else if (desk.turn && desk.version == 0 && c.song.tracks.any { it.clips.isNotEmpty() }) { joining = null; desk.save() }
                        } catch (e: java.io.IOException) {
                            Toast.makeText(this@MainActivity, if (e is SharedRefusal || e is org.paw.app.model.SongTrouble) e.message ?: "That didn't work" else "Can't reach Deivox right now", Toast.LENGTH_LONG).show()
                            // Out, called off, or no connection: what is here is still theirs to open.
                            if (own != null && joining === desk) openSong(own)
                        } finally { if (joining === desk) joining = null }
                    }
                }
                // A song out of the list: through the server when it is made together.
                fun openOwn(dir: File) {
                    val link = org.paw.app.model.SharedLink.of(dir)?.takeIf { social.signedIn && social.young == null && !social.unsure }
                    if (link != null) openShared(link.id, link.title, own = dir) else openSong(dir)
                }
                fun mix(song: String, dir: File, file: File, lyrics: String): Mixdown {
                    val (beat, note) = SongNote.read(dir)
                    val goal = org.paw.app.model.SharedLink.of(dir)?.takeIf { it.yours }?.let { Goal.Shared(it.id, it.title) } ?: note
                    return Mixdown(song, file, file.lastModified(), lyrics, beat, goal.forFile(file))
                }
                LaunchedEffect(controller?.lastExport) {
                    val c = controller ?: return@LaunchedEffect
                    val result = c.lastExport ?: return@LaunchedEffect
                    c.lastExport = null
                    val file = result.file
                    when {
                        result.forPost -> {
                            val link = org.paw.app.model.SharedLink.of(c.projectDir)
                            if (link != null && !link.yours) {
                                c.message = "Only @${link.host} can publish this shared song"
                                return@LaunchedEffect
                            }
                            val made = mix(c.song.name, c.projectDir, file, c.song.lyrics)
                            leaveSong { social.open(SocialRoute.Post(made)) }
                        }
                        result.trackOnly -> shareExport(file)
                        social.signedIn && file.extension != "zip" -> exportChoice = file
                        else -> shareExport(file)
                    }
                }
                // "Make a beat" plays through a song of its own, so it has the
                // controller's place for as long as it is open.
                fun openBeats() {
                    if (!songsReady || beats != null) return
                    controller?.stop()
                    social.stopPlaying()
                    beats = BeatRoom(applicationContext, store).also { controller = it.controller }
                    nav = Nav.Beats
                }
                // What the social side can ask of the studio.
                fun newSong(title: String?, sound: File?, beat: BeatTag?, goal: Goal?, panel: org.paw.app.ui.SongPanel?, verses: List<Pair<String, File>> = emptyList()) {
                    if (!songsReady) return
                    val input = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
                    createSong({ store.createVocalSession(input, title) }) { made ->
                        entries = store.list()
                        val dir = store.dirFor(made.name)
                        SongNote.write(dir, beat, goal)
                        openOn = panel
                        openSong(dir)
                        fun uri(f: File) = android.net.Uri.fromFile(f)
                        if (sound != null) when (goal) {
                            is Goal.Verse -> controller?.importCypher(uri(sound), goal.cypher)
                            is Goal.Cypher -> controller?.assembleCypher(uri(sound), goal.cypher, verses.map { (who, f) -> who to uri(f) })
                            else -> controller?.importBeat(uri(sound))
                        }
                    }
                }
                androidx.compose.runtime.SideEffect {
                    social.studio = object : StudioDoor {
                        // later() follows the open synchronously. A failed/deferred
                        // open must never leave commands for an unrelated project.
                        private var barvisDestination: SongController? = null
                        private fun opening(action: () -> Unit) {
                            val previous = controller
                            action()
                            barvisDestination = controller?.takeUnless { it === previous }
                        }
                        override fun record(name: String, beat: Beat?, sound: File?, goal: Goal?) =
                            opening { newSong(if (sound != null) name else null, sound, beat?.let { BeatTag(it.id, it.title, it.by) }, goal, null) }
                        override fun assemble(name: String, beat: BeatTag?, sound: File, verses: List<Pair<String, File>>, goal: Goal.Cypher) = newSong(name, sound, beat, goal, null, verses)
                        override fun together(id: String, title: String, from: org.paw.app.social.OwnSong?, sound: File?) {
                            val go = { openShared(id, title, from?.let { store.dirFor(it.name) }, sound) }
                            if (controller != null) leaveSong(go) else go()
                        }
                        override fun songs() = store.list().filter { org.paw.app.model.SharedLink.of(it.dir) == null }.sortedByDescending { it.lastModified }.map { org.paw.app.social.OwnSong(it.name, it.lastModified) }
                        override fun write() = opening { newSong(null, null, null, null, org.paw.app.ui.SongPanel.Lyrics) }
                        override fun makeBeat() = openBeats()
                        override fun mixes(): List<Mixdown> = store.list().filter { org.paw.app.model.SharedLink.of(it.dir)?.yours != false }.flatMap { e ->
                            // Read only: the folder isn't created for songs that have none.
                            val files = (File(e.dir, "mixdowns").listFiles() ?: emptyArray()).filter { it.isFile && it.extension.lowercase() in setOf("wav", "m4a") }
                            if (files.isEmpty()) emptyList() else { val lyrics = store.load(e.dir)?.lyrics ?: ""; files.map { mix(e.name, e.dir, it, lyrics) } }
                        }.sortedByDescending { it.modified }
                        override fun settings() { nav = Nav.Options(fromSong = false) }
                        override fun openSong(name: String): Boolean {
                            val all = store.list().sortedByDescending { it.lastModified }
                            val e = all.songNamed(name) { it.name }
                            social.hideSheet()
                            opening { if (e != null) openOwn(e.dir) }
                            return e != null
                        }
                        override fun later(steps: List<org.paw.app.barvis.Step>) {
                            val target = barvisDestination
                            barvisDestination = null
                            if (target != null && target === controller) todo = target to steps
                            else Toast.makeText(this@MainActivity, "Steps skipped. Ask again inside the song.", Toast.LENGTH_LONG).show()
                        }
                        override fun whatNext() = org.paw.app.barvis.nextOutside(store.list().maxByOrNull { it.lastModified }?.name)
                        override fun openGuide(id: String): Boolean {
                            if (id != "first_recording") return false
                            guide = org.paw.app.barvis.FirstRecordingGuideState()
                            return true
                        }
                        override val ears get() = appEars
                    }
                }
                // A notification or a deivox:// link: to what it is about, unless a take is running.
                LaunchedEffect(link) {
                    val to = link ?: return@LaunchedEffect
                    link = null
                    if (controller?.status?.recording != true) {
                        if (controller != null) { leaveSong { social.follow(to) }; return@LaunchedEffect }
                        nav = Nav.Projects
                    }
                    social.follow(to)
                }
                // A project file opened from another app: asked about, but never over a running take.
                val recording = controller?.status?.recording == true
                LaunchedEffect(incoming, recording, songsReady) {
                    val uri = incoming ?: return@LaunchedEffect
                    if (recording || !songsReady) return@LaunchedEffect
                    incoming = null
                    ProjectDesk.offer(applicationContext, uri)
                }
                if (project != null && !recording) org.paw.app.ui.ProjectDialog(
                    project,
                    org.paw.app.ui.ProjectActions(
                        make = { fonts, spare -> (project as? org.paw.app.ui.ProjectState.Asking)?.let { ProjectDesk.make(applicationContext, store, it.dir, it.contents, fonts, spare) } },
                        stop = { ProjectDesk.stop() },
                        send = { shareExport(it) },
                        save = { file ->
                            saving = file
                            try { projectPlace.launch(file.name) } catch (e: android.content.ActivityNotFoundException) {
                                Toast.makeText(this@MainActivity, "This phone has no file picker", Toast.LENGTH_LONG).show()
                            }
                        },
                        add = { ProjectDesk.addOffered(applicationContext, store, newInput()) },
                        open = { dir ->
                            ProjectDesk.close()
                            val go = { social.select(org.paw.app.social.Tab.Studio); openSong(dir) }
                            if (controller != null) leaveSong(go) else go()
                        },
                        close = { ProjectDesk.close() },
                    ),
                )
                // It went wrong the last time: asked once, at the first quiet moment.
                var fault by remember { mutableStateOf<Fault?>(null) }
                LaunchedEffect(Unit) { fault = withContext(Dispatchers.IO) { Faults.last(applicationContext) } }
                fault?.let { f ->
                    if (nav == Nav.Projects) org.paw.app.ui.FaultQuestion(
                        org.paw.app.social.Problems.titleOf(f),
                        onTell = { fault = null; nav = Nav.Problem(Nav.Projects, f) },
                        onDismiss = { fault = null; Faults.seen(applicationContext) },
                    )
                }
                joining?.let { d -> org.paw.app.ui.SharedWaiting(d.step ?: "Opening the song", d.progress, null, null, onLeave = { joining = null }, leave = "Not now") }
                parting?.let { d ->
                    org.paw.app.ui.SharedWaiting(
                        d.step ?: "Saving for everybody", d.progress, d.trouble.takeIf { d.step == null },
                        onAgain = { work.launch { if (d.close()) { parting = null; closeSong(); afterwards() } } },
                        onLeave = { parting = null; work.launch { d.drop() }; closeSong(); afterwards() }, leave = "Leave it on this device",
                    )
                }
                exportChoice?.let { file ->
                    val link = remember(file) { (controller?.projectDir ?: file.parentFile?.parentFile)?.let { org.paw.app.model.SharedLink.of(it) } }
                    val made = remember(file) { controller.let { c -> mix(c?.song?.name ?: file.nameWithoutExtension, c?.projectDir ?: file.parentFile?.parentFile ?: file, file, c?.song?.lyrics ?: "") } }
                    ExportChoice(
                        fileName = file.name,
                        goal = if (link != null) "It goes on the page of everybody who worked on it" else made.goal?.says(),
                        only = link?.takeIf { !it.yours }?.let { "Only @${it.host} can publish this song, because they started it. It's saved for everybody when you leave the studio." },
                        onPost = {
                            exportChoice = null
                            leaveSong { social.open(SocialRoute.Post(made)) }
                        },
                        onSend = {
                            exportChoice = null
                            shareExport(file)
                        },
                        onDismiss = { exportChoice = null },
                        // What is on somebody else's beat, or for something, isn't a beat to give out.
                        onBeat = controller?.song?.takeIf { link == null && made.beat == null && made.goal == null && it.isBeat }?.let { song -> {
                            exportChoice = null
                            leaveSong { social.shareBeat(song.toShare(file)) }
                        } },
                    )
                }

                // Lessons on posting and judging are for who can do that.
                val lessons: (() -> Unit)? = if (lessonsOn) ({ nav = Nav.Lessons(nav) }) else null
                fun openTutorial(id: String): Boolean {
                    if (social.young != null || social.unsure) return false
                    val t = org.paw.app.barvis.Tutorials.byId(id) ?: return false
                    if (!t.available(lessonsOn)) {
                        Toast.makeText(this@MainActivity, "“${t.title}” isn't switched on in this build.", Toast.LENGTH_LONG).show()
                        return false
                    }
                    return when (val d = t.destination) {
                        is org.paw.app.barvis.TutorialDestination.Lesson -> {
                            if (nav == Nav.Projects) social.open(org.paw.app.social.Route.Lessons(d.id))
                            else nav = Nav.Lessons(nav, d.id)
                            true
                        }
                        is org.paw.app.barvis.TutorialDestination.Guide -> {
                            guide = org.paw.app.barvis.FirstRecordingGuideState()
                            true
                        }
                    }
                }
                Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                when (val here = nav) {
                    Nav.Projects -> SocialShell(social) { ProjectListScreen(
                        entries = entries,
                        summaries = summaries,
                        library = if (social.young == null && !social.unsure) org.paw.app.social.studioLibrary(applicationContext, lifecycle, social, entries) { id, title -> openShared(id, title) } else null,
                        removedProjects = { withContext(Dispatchers.IO) { store.removed() } },
                        manage = { entry, action ->
                            withContext(Dispatchers.IO) { store.libraryAction(entry, action) }
                            lookAgain()
                        },
                        loading = !songsReady,
                        onOpen = { openOwn(it.dir) },
                        onCreate = {
                            // On the first interface that is plugged in, armed
                            // and ready; without one, on the mic and unarmed.
                            val input = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) }
                            createSong({ store.createIdea(input, armed = input != null) }) {
                                entries = store.list()
                                openSong(store.dirFor(it.name))
                            }
                        },
                        onCreateVocal = {
                            val input = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
                            createSong({ store.createVocalSession(input) }) {
                                entries = store.list()
                                openSong(store.dirFor(it.name))
                            }
                        },
                        onRename = { entry, newName ->
                            store.rename(entry.dir, newName).also { entries = store.list() }
                        },
                        onDelete = { entry, keepTakes ->
                            store.delete(entry.dir, keepTakes)
                            entries = store.list()
                        },
                        onMakeBeat = { openBeats() },
                        onFindBeat = { social.open(org.paw.app.social.Route.Beats()) },
                        onOpenSettings = { nav = Nav.Options(fromSong = false) },
                        onLessons = lessons,
                        leftBehind = if (rescueLater) emptyList() else leftBehind,
                        oldApp = oldApp,
                        rescue = rescue,
                        onBringSongs = { bringSongs() },
                        onRescueSeen = { if (rescue == null) rescueLater = true else RescueDesk.seen() },
                        onShare = { ProjectDesk.ask(applicationContext, store, it.dir) },
                        onOpenFile = {
                            // Files don't know the ending, so everything can be picked and is looked at.
                            try { projectFile.launch(arrayOf("*/*")) } catch (e: android.content.ActivityNotFoundException) {
                                Toast.makeText(this@MainActivity, "This phone has no file picker", Toast.LENGTH_LONG).show()
                            }
                        },
                    ) }

                    Nav.Beats -> {
                        val room = beats
                        if (room == null) nav = Nav.Projects
                        else {
                            BackHandler { leaveSong() }
                            org.paw.app.ui.BeatPage(
                                room,
                                onOpen = { room.open { dir -> leaveSong { openSong(dir) } } },
                                onClose = { leaveSong() },
                                onShare = if (social.signedIn) ({ room.share { b -> leaveSong { social.shareBeat(b) } } }) else null,
                            )
                        }
                    }

                    Nav.Song -> {
                        val c = controller
                        if (c == null) {
                            nav = Nav.Projects
                        } else {
                            BackHandler { leaveSong() }
                            // On nobody else's beat, for nothing and with nobody: it can be given out as a beat.
                            val ownIdea = remember(c) { org.paw.app.model.SharedLink.of(c.projectDir) == null && SongNote.read(c.projectDir).let { (beat, goal) -> beat == null && goal == null } }
                            SongScreen(
                                controller = c,
                                ui = songUi,
                                tl = songTimeline,
                                onBack = { leaveSong() },
                                onOpenSettings = { nav = Nav.Options(fromSong = true) },
                                onLessons = lessons,
                                onProjectFile = { ProjectDesk.ask(applicationContext, store, c.projectDir, c.song) },
                                onShareBeat = if (social.signedIn && ownIdea) ({ file -> val b = c.song.toShare(file); leaveSong { social.shareBeat(b) } }) else null,
                                elsewhere = { steps ->
                                    if (c.shared?.turn == true) { leaveSong { social.barvisDo(steps) }; org.paw.app.barvis.Done.Yes() }
                                    else { leaveSong(); social.barvisDo(steps) }
                                },
                                todo = todo?.takeIf { it.first === c }?.second.orEmpty(),
                                onTodo = { todo = null },
                                names = social.barvisNames(),
                                ears = songEars,
                                onMiss = { social.barvisMissed(it) },
                                lessonsOpen = lessonsOn,
                                onTutorial = { openTutorial(it) },
                                onGuide = { id -> if (id == "first_recording") { guide = org.paw.app.barvis.FirstRecordingGuideState(); true } else false },
                                onRename = { newName ->
                                    // The song is its folder: close it, rename, open it again.
                                    val dir = c.projectDir
                                    if (c.shared != null) { c.message = NAMED_TOGETHER; true }
                                    else if (newName == c.song.name || store.exists(newName)) {
                                        newName == c.song.name
                                    } else {
                                        c.stop()
                                        Engine.closeStreams()
                                        controller = null
                                        val ok = store.rename(dir, newName)
                                        openSong(if (ok) store.dirFor(newName) else dir)
                                        ok
                                    }
                                },
                            )
                        }
                    }

                    is Nav.Options -> {
                        val c = controller.takeIf { here.fromSong }
                        val back = { nav = if (c != null) Nav.Song else Nav.Projects }
                        BackHandler { back() }
                        // A JNI call that takes the engine's control lock:
                        // read it once per route, not once per recomposition.
                        val latencyFrames = remember(c?.activeOutputRoute, c?.latencyInput, c?.latencyVersion) {
                            c?.let {
                                Latency.frames(
                                    this@MainActivity,
                                    it.activeOutputRoute,
                                    Engine.routeLatencyFrames(),
                                    it.latencyInput,
                                )
                            } ?: 0L
                        }
                        OptionsScreen(
                            prefs = prefs,
                            songsPath = "Internal storage / Documents / ${ProjectStore.folderName(this@MainActivity)}",
                            effectsPath = File(getExternalFilesDir(null), "effects").absolutePath,
                            onBack = back,
                            backLabel = if (c != null) "Song" else "Songs",
                            controller = c,
                            latencyMs = latencyFrames * 1000f / org.paw.app.model.SAMPLE_RATE,
                            onBringSongs = if (c == null) ({ bringSongs() }) else null,
                            onProblem = { nav = Nav.Problem(here) },
                            onCredits = { nav = Nav.Credits(here) },
                            onLessons = lessons,
                        )
                    }

                    is Nav.Problem -> {
                        BackHandler { nav = here.back }
                        // Reported over a song: how its sound was set up says a lot.
                        val sound = remember(here) { controller?.let { c -> soundOf(c) } }
                        org.paw.app.social.ProblemPage(social, { nav = here.back }, here.fault, sound)
                    }

                    is Nav.Lessons -> {
                        BackHandler { nav = here.back }
                        org.paw.app.social.LessonsPage({ social.flag("lesson_$it") }, { social.flag("lesson_$it", true) }, { nav = here.back }, first = here.first, young = social.young != null)
                    }

                    is Nav.Credits -> {
                        BackHandler { nav = here.back }
                        org.paw.app.social.CreditsPage { nav = here.back }
                    }
                }
                val g = guide
                if (g != null) {
                    val c = controller
                    val voice = c?.song?.tracks?.firstOrNull { it.kind == TRACK_AUDIO && !it.backing }
                    FirstRecordingGuideOverlay(
                        state = g,
                        facts = org.paw.app.barvis.FirstRecordingFacts(
                            hasSong = c != null,
                            hasVoiceTrack = voice != null,
                            microphonePermission = hasMic,
                            inputReady = c != null && (c.currentInput != InputDevice.None || c.latencyInput != InputDevice.None || inputOptions.any { it.device == InputDevice.Mic }),
                            monitorOn = voice?.monitor == true,
                            recording = c?.status?.let { it.recording || it.recPending } == true || c?.recordWhenOpen == true,
                            hasTake = voice?.clips?.isNotEmpty() == true,
                            playing = c?.status?.let { !it.recording && it.transport != TRANSPORT_STOPPED } == true,
                        ),
                        onState = { guide = it },
                        onNewSong = {
                            val input = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
                            createSong({ store.createVocalSession(input) }) { made ->
                                entries = store.list()
                                openSong(store.dirFor(made.name))
                            }
                        },
                        onAddVoiceTrack = {
                            controller?.let { c ->
                                if (c.song.tracks.none { it.kind == TRACK_AUDIO && !it.backing }) {
                                    c.addTrack("Voice")
                                    c.selectedTrack = c.song.tracks.lastOrNull()?.id
                                }
                            }
                        },
                        onRequestMicrophone = {
                            if (!hasMicPermission()) permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onMonitorOn = {
                            controller?.let { c ->
                                val v = c.song.tracks.firstOrNull { it.kind == TRACK_AUDIO && !it.backing } ?: return@let
                                c.selectedTrack = v.id
                                c.setArmed(v.id, true)
                                c.setMonitor(v.id, true)
                            }
                        },
                        onRecord = {
                            controller?.let { c ->
                                val v = c.song.tracks.firstOrNull { it.kind == TRACK_AUDIO && !it.backing }
                                if (v != null) c.selectedTrack = v.id
                                c.toggleRecord(voice = true)
                            }
                        },
                        onPlay = {
                            controller?.let { c ->
                                c.seek(0)
                                if (c.status.transport == TRANSPORT_STOPPED) c.playPause()
                            }
                        },
                        onOpenLessons = lessons,
                        onExit = { guide = null },
                    )
                    FirstRecordingGuidePill(
                        state = g,
                        onResume = { guide = g.resume() },
                        onExit = { guide = null },
                        modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    )
                }
                }
            }
        }
    }

    /** The sound's setup for a problem report: which way in and out, and how it has been running. No names of songs. */
    private fun soundOf(c: SongController): String {
        val st = c.status
        val h = c.audioHealth
        val input = if (st.deviceLost) "lost" else if (!st.inputOpen) "closed" else "${c.currentInput.serialize()}, ${st.inChannels} channels"
        val output = if (st.outputOpen) c.activeOutputRoute.ifEmpty { "open" } else "closed"
        return "In: $input\nOut: $output\nTracks: ${c.song.tracks.size}\nDropouts: ${h.dropoutSummary}, buffer ${h.bufferFrames}, monitor dips ${h.monitorDips}, cushion ${h.monitorCushion}"
    }

    /** Where a notification or a link wants to go, as "track:t_1", until the screen has seen it. */
    private var link: String? by mutableStateOf(null)

    /** A project file another app handed over, until it has been asked about. */
    private var incoming: android.net.Uri? by mutableStateOf(null)

    private fun follow(intent: Intent?) {
        val file = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else -> null
        }
        if (file?.scheme == "content") {
            incoming = file
            intent?.action = Intent.ACTION_MAIN
            return
        }
        val to = intent?.data?.takeIf { it.scheme == "deivox" } ?: return
        link = listOfNotNull(to.host, to.lastPathSegment).joinToString(":")
        intent.data = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun createSong(create: () -> org.paw.app.model.Song, open: (org.paw.app.model.Song) -> Unit) {
        val song = try {
            create()
        } catch (e: java.io.IOException) {
            Toast.makeText(this, "Can't create a song: ${e.message ?: "storage error"}", Toast.LENGTH_LONG).show()
            return
        }
        open(song)
    }

    private fun shareExport(file: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = when (file.extension) {
                "m4a" -> "audio/mp4"
                "zip" -> "application/zip"
                org.paw.app.model.PROJECT_ENDING -> "application/octet-stream"
                else -> "audio/wav"
            }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // Deivox takes project files too, but nobody sends one from here to here.
        startActivity(Intent.createChooser(intent, "Share ${file.name}").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(this, MainActivity::class.java))))
    }

    private fun hasMicPermission() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

    /** The open song, and whether this screen is out of sight: a take has to
     *  know when Android is about to take the microphone away. */
    private var shown: SongController? = null
    private var hidden = false

    override fun onStart() {
        super.onStart()
        hidden = false
        shown?.hidden = false
        SocialSession.current?.cameBack()
        foregroundEpoch++
    }

    /**
     * Let the hardware go when we leave the foreground. An exclusive stream
     * held open on an explicit device id pins the platform's routing there for
     * everything else on the phone, so a backgrounded PAW would force
     * every other app onto whatever it last opened.
     *
     * Rotation does not come through here (configChanges keeps the activity
     * alive), and neither does a take in progress: closing a live capture
     * stream would truncate the recording, so a busy transport keeps its
     * streams and the routing that goes with them.
     */
    override fun onStop() {
        super.onStop()
        hidden = true
        shown?.hidden = true
        SocialSession.current?.visible = false
        Engine.engineState(lifecycleStateBuf)
        val open = lifecycleStateBuf[ST_OUTPUT_OPEN] != 0L
        val busy = lifecycleStateBuf[ST_TRANSPORT] != TRANSPORT_STOPPED.toLong() ||
            lifecycleStateBuf[ST_RECORDING] != 0L ||
            lifecycleStateBuf[ST_REC_PENDING] != 0L
        Engine.releaseIdleInput()
        if (!open || busy) return
        Engine.closeStreams()
    }

    override fun onDestroy() {
        super.onDestroy()
        // The engine is not shut down here: the process usually outlives this
        // activity, and an engine whose threads have ended can neither play
        // nor record for the next one. Idle, its threads only sleep.
        alive--
    }

    private companion object {
        /** Activities between onCreate and onDestroy. */
        var alive = 0
    }
}

/**
 * Bringing songs in, held by the process: copying a few gigabytes outlasts a
 * visit to another app, and only one can run at a time.
 */
object RescueDesk {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    var state: RescueState? by mutableStateOf(null)
        private set

    fun bring(store: ProjectStore, open: () -> org.paw.app.model.Doc) {
        if (state is RescueState.Working) return
        state = RescueState.Working(0, 0, "")
        scope.launch {
            state = try {
                RescueState.Done(SongRescue(store).bring(open()) { done, of, name -> state = RescueState.Working(done, of, name) })
            } catch (e: Exception) {
                RescueState.Failed(e.message ?: "Can't read that folder")
            }
        }
    }

    fun seen() {
        if (state !is RescueState.Working) state = null
    }
}
