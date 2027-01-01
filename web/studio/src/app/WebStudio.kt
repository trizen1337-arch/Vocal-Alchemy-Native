// What MainActivity is to the app, for the site: the songs, the open song and
// the settings, and the doors between the studio and the social side.
package org.paw.app

import org.paw.app.barvis.songNamed
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeViewport
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.paw.app.barvis.packed
import org.paw.app.model.InputDevice
import org.paw.app.model.InputOption
import org.paw.app.model.inputFrom
import org.paw.app.model.BeatLayer
import org.paw.app.model.BeatLength
import org.paw.app.model.BeatRecipe
import org.paw.app.model.BeatStyle
import org.paw.app.model.ProjectStore
import org.paw.app.model.makeBeat
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.toText
import org.paw.app.model.takesUsed
import org.paw.app.ui.Colors
import org.paw.app.ui.ExportChoice
import org.paw.app.ui.FirstRecordingGuideOverlay
import org.paw.app.ui.FirstRecordingGuidePill
import org.paw.app.ui.OptionsScreen
import org.paw.app.ui.ProjectListScreen
import org.paw.app.ui.StudioLibraryProject
import org.paw.app.ui.StudioLibraryState
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongScreen
import org.paw.app.ui.SongUi
import org.paw.app.ui.TimelineState
import org.paw.app.model.noteEvents
import web.page
import web.toast
import web.waitFor

private sealed interface Nav {
    data object Projects : Nav
    data object Song : Nav
    data object Beats : Nav
    data class Options(val fromSong: Boolean) : Nav
}

private const val KEEP_AWAKE_WINDOW_MS = 5 * 60_000L

/** What the page can ask for; filled in once the screen is up. */
private class Door {
    var newSong: (title: String?, sound: String?, note: String?, lyrics: Boolean, verses: Array<String>?) -> Unit = { _, _, _, _, _ -> }
    var makeBeat: () -> Unit = {}
    /** Opens a song made together: its id; a song of one's own to begin it with, by folder; a beat; and whether the lyrics come first. */
    var openShared: (id: String, title: String, from: String?, sound: String?) -> Unit = { _, _, _, _ -> }
    var beat: () -> String? = { null }
    var settings: () -> Unit = {}
    var openSong: (String) -> Boolean = { false }
    /** What Barvis was asked for in the song that is opening. */
    var later: (String) -> Unit = {}
    var leave: () -> Unit = {}
    var state: () -> String = { "songs" }
    var openGuide: (String) -> Boolean = { false }
}
private val door = Door()

/** The way to the server that the page has. */
private object PageWire : SharedWire {
    private suspend fun said(p: dynamic): JSONObject {
        val o = JSONObject(waitFor(p) as String)
        o.optJSONObject("no")?.let { n ->
            if (n.optBoolean("offline")) throw java.io.IOException(n.optString("message"))
            throw SharedRefusal(n.optString("code"), n.optString("message"), n.optJSONArray("missing")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList())
        }
        return o.getJSONObject("ok")
    }
    override suspend fun call(method: String, path: String, body: JSONObject?) = said(page.call(method, path, body?.toString()))
    override suspend fun text(path: String) = said(page.text(path)).getString("text")
    override suspend fun fetch(path: String, to: File, progress: (Float) -> Unit) { said(page.fetchTo(path, to.path, progress)) }
    override suspend fun send(path: String, wav: File, progress: (Float) -> Unit) = said(page.sendWav(path, wav.path, progress))
}

/** The files a song needs while it is open: all but what was exported. */
private suspend fun bringSong(dir: File) { waitFor(web.store.needAll(dir.path, { p: String -> !p.startsWith(dir.path + "/mixdowns/") })) }
private const val NOTE = "deivox.json"
private fun planOf(o: dynamic): org.paw.app.model.CypherPlan? = if (o == null) null else org.paw.app.model.CypherPlan(o.id as String, o.title as String, (o.bpm as Number).toFloat(), (o.introBars as Number).toInt(), (o.bars as Number).toInt())

@Composable
private fun Studio() {
    val context = remember { web.context }
    val store = remember { ProjectStore(context) }
    val prefs = remember { AppPrefs.of(context) }
    val scope = rememberCoroutineScope()
    var nav by remember { mutableStateOf<Nav>(Nav.Projects) }
    var exportChoice by remember { mutableStateOf<File?>(null) }
    var controller by remember { mutableStateOf<SongController?>(null) }
    var beats by remember { mutableStateOf<BeatRoom?>(null) }
    var guide by remember { mutableStateOf<org.paw.app.barvis.FirstRecordingGuideState?>(null) }
    val current = controller
    DisposableEffect(current) {
        if (current != null && page.hasVst == true)
            page.vstSong(current.projectDir.path, current.song.sampleRate)
        onDispose { if (page.hasVst == true) page.vstSong(null, 0) }
    }
    LaunchedEffect(current) {
        if (current != null && page.hasVst == true)
            snapshotFlow { current.song.tracks.joinToString(",") { it.id.toString() } }
                .collect { page.vstTracks(it) }
    }
    // Mixer and lyric edits must not retrigger notes that are still sounding.
    val midiSong = current?.song?.takeIf { page.hasVst == true }
    val midiTracks = midiSong?.tracks?.filter { it.kind == org.paw.app.model.TRACK_INSTRUMENT }
    LaunchedEffect(current, midiSong?.patterns, midiSong?.tempoBpm, midiTracks?.map { it.id to it.clips }) {
        if (current != null && page.hasVst == true) {
            val s = current.song
            for (t in s.tracks) if (t.kind == org.paw.app.model.TRACK_INSTRUMENT) {
                val notes = s.noteEvents(t)
                page.midiSequence(t.id, IntArray(notes.frames.size) { notes.frames[it].toInt() }, notes.pitches, notes.velocities)
            }
        }
    }
    var entries by remember { mutableStateOf(store.list()) }
    var opening by remember { mutableStateOf(false) }
    // A song made together, while it opens and while it is sent before it closes.
    var joining by remember { mutableStateOf<SharedDesk?>(null) }
    var parting by remember { mutableStateOf<SharedDesk?>(null) }
    var afterwards by remember { mutableStateOf<() -> Unit>({}) }
    var openOn by remember { mutableStateOf<SongPanel?>(null) }
    var todo by remember { mutableStateOf<Pair<SongController, List<org.paw.app.barvis.Step>>?>(null) }
    val rescue = RescueDesk.state
    LaunchedEffect(rescue) { if (rescue is org.paw.app.ui.RescueState.Done || rescue is org.paw.app.ui.RescueState.Working) entries = store.list() }
    // Its progress shows over the list.
    fun bringSongs() { nav = Nav.Projects; RescueDesk.pick(store) }
    val songUi = remember(controller) { SongUi().also { ui -> openOn?.let { ui.open(it) }; openOn = null } }
    val songTimeline = remember(controller) { TimelineState() }
    var summaries by remember { mutableStateOf(emptyMap<File, ProjectStore.Summary>()) }
    LaunchedEffect(entries) { summaries = entries.mapNotNull { e -> store.summary(e.dir)?.let { e.dir to it } }.toMap() }
    // Writing the app's own face has no letters for.
    LaunchedEffect(Unit) { snapshotFlow { entries.joinToString { it.name } + (controller?.song?.let { s -> s.lyrics + s.name + s.tracks.joinToString { it.name } } ?: "") }.collect { web.Faces.need(it) } }
    LaunchedEffect(nav) { page.shows(when (nav) { Nav.Projects -> "songs"; Nav.Song, Nav.Beats -> "song"; is Nav.Options -> "settings" }) }

    // Keeping the screen on, by the app's own rules.
    val mode = prefs.keepAwakeMode
    LaunchedEffect(mode) {
        when (mode) {
            KeepAwakeMode.On -> page.keepAwake(true)
            KeepAwakeMode.Off -> page.keepAwake(false)
            KeepAwakeMode.FiveMinutes -> while (true) {
                val c = controller
                val busy = c != null && (c.status.transport != TRANSPORT_STOPPED || c.status.recording || c.status.recPending)
                val deadline = (page.touched() as Double).toLong() + KEEP_AWAKE_WINDOW_MS
                val now = SystemClock.uptimeMillis()
                page.keepAwake(busy || now < deadline)
                delay(if (busy) 1_000L else if (now < deadline) deadline - now else 5_000L)
            }
        }
    }

    val endpoints = rememberAudioEndpoints()
    val usbInputs = remember(endpoints) { endpoints.usb.filter { it.isInput } }
    val inputOptions = remember(usbInputs) { usbInputs.map { InputOption(InputDevice.Usb(it.name), it.name) } + InputOption(InputDevice.Mic, "Phone mic") }
    val outputOptions = remember(endpoints.outputs) { endpoints.outputs.map { DeviceOption(it.key, it.name) } }
    LaunchedEffect(controller, inputOptions, outputOptions) {
        controller?.inputOptions = inputOptions
        controller?.outputOptions = outputOptions
    }
    val chosenInput = controller?.let { c ->
        c.song.tracks.filter { it.armed }.map { it.inputFrom(inputOptions) }.firstOrNull { d -> inputOptions.any { it.device == d } }
    } ?: usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
    val outPref = controller?.outputDevice ?: ""
    val outDevice = endpoints.outputs.firstOrNull { it.key == outPref } ?: endpoints.outputs.firstOrNull()

    /** @return true when a song opened. */
    var pendingSteps by remember { mutableStateOf(emptyList<org.paw.app.barvis.Step>()) }
    fun consumeSteps() = pendingSteps.also { pendingSteps = emptyList() }
    suspend fun openSong(dir: File, steps: List<org.paw.app.barvis.Step> = emptyList()) {
        if (opening) { if (steps.isNotEmpty()) toast("Studio is busy. Steps skipped."); return }
        opening = true
        try {
            bringSong(dir)
            val song = store.load(dir)
            if (song == null) { toast("Can't open ${dir.name}: song file unreadable"); return }
            beats?.close()
            beats = null
            controller?.shared?.forget()
            controller?.stop()
            page.stopPlaying()
            val fromBackup = store.opensFromBackup(dir)
            controller = SongController(context, store, dir, song).also {
                it.asksAboutQuiet = true
                it.start()
                it.cypher = planOf(page.cypher(runCatching { File(dir, NOTE).readText() }.getOrNull(), "verse"))
                if (fromBackup) it.message = "Opened the last good copy of this song. The newest edit may be missing"
            }
            todo = controller?.let { it to steps }
            nav = Nav.Song
        } finally { opening = false }
    }
    fun closeSong() {
        controller?.shared?.forget()
        val dir = controller?.projectDir.takeIf { beats == null }
        beats?.close()
        beats = null
        controller?.stop()
        Engine.closeStreams()
        controller = null
        entries = store.list()
        nav = Nav.Projects
        // A phone's browser has little memory: the song's sound goes back to storage.
        if (dir != null) scope.launch { waitFor(web.store.saveAll()); if (controller == null) for (d in listOf("audio", "mixdowns")) web.store.letGo("${dir.path}/$d") }
    }
    /** Out of the song. One made together is sent first, and only then [then]. */
    fun leaveSong(then: () -> Unit = {}) {
        val c = controller
        val desk = c?.shared
        if (desk == null || !desk.turn) { closeSong(); then(); return }
        if (parting != null) return
        parting = desk
        afterwards = then
        scope.launch {
            // What is being recorded lands on the timeline first.
            if (c.status.transport != TRANSPORT_STOPPED || c.status.recording) c.stopAll()
            kotlinx.coroutines.withTimeoutOrNull(5_000) { snapshotFlow { c.status.recording || c.status.recPending || c.importing }.first { !it } }
            if (desk.close()) { parting = null; closeSong(); then() }
        }
    }
    /** A song made together. With [from], a song of one's own is what it begins with; with [sound], a beat. */
    suspend fun openShared(id: String, title: String, from: File?, sound: String?, input: InputDevice, own: File? = null) {
        if (opening || joining != null || parting != null) return
        val desk = SharedDesk(context, store, id, PageWire, ready = { bringSong(it) })
        joining = desk
        try {
            // A copy, as in the app: the song it is made from stays one's own. Its sound is read from the browser's storage for that.
            if (from != null) {
                val takes = store.load(from)?.takesUsed().orEmpty().map { "${from.path}/$it" }
                for (path in takes) web.bring(path)
                val copy = store.copyForCollab(from, title)
                org.paw.app.model.SharedLink(id, title, yours = true).write(copy)
                waitFor(web.store.saveAll())
                web.store.letGo("${from.path}/audio")
            }
            val dir = desk.open(input)
            entries = store.list()
            if (joining !== desk) { desk.drop(); return }
            openSong(dir)
            val c = controller ?: run { desk.drop(); return }
            desk.attach(c, scope)
            if (sound != null && desk.turn) c.importBeat(Uri(sound))
            // What it begins with is everybody's at once.
            else if (desk.turn && desk.version == 0 && c.song.tracks.any { it.clips.isNotEmpty() }) desk.save()
        } catch (e: java.io.IOException) {
            toast(if (e is SharedRefusal || e is org.paw.app.model.SongTrouble) e.message ?: "That didn't work" else "Can't reach Deivox right now")
            // Out, called off, or no connection: what is here is still theirs to open.
            if (own != null && joining === desk) openSong(own)
        } finally { if (joining === desk) joining = null }
    }
    // "Make a beat" plays through a song of its own.
    fun openBeats() {
        if (opening || beats != null) return
        controller?.stop()
        page.stopPlaying()
        beats = BeatRoom(context, store).also { controller = it.controller }
        nav = Nav.Beats
    }
    // As in the app's MainActivity: no input is open where beats are made.
    val away = controller?.micAway == true
    val route = listOf(controller, chosenInput, outDevice?.id)
    val opened = remember { arrayOfNulls<Any>(1) }
    LaunchedEffect(route, away) {
        val c = controller ?: return@LaunchedEffect
        suspend fun reopen() = c.openStreams(
            if (c.micAway) 0 else if (chosenInput == InputDevice.Mic) 1 else usbInputs.first { InputDevice.Usb(it.name) == chosenInput }.id,
            outDevice?.id ?: 1, if (c.micAway) InputDevice.None else chosenInput, outDevice?.key ?: PHONE_SPEAKER,
        )
        val was = opened[0] as? List<*>
        if (was == route) snapshotFlow { c.quietNow }.first { it }
        // Plugged in or pulled out with the song open, as in the app: not in the middle of a take, and once.
        else if (was != null && was[0] === c) {
            if (chosenInput != c.currentInput) snapshotFlow { (!c.status.recording && !c.status.recPending) || c.status.deviceLost }.first { it }
            delay(300)
        }
        opened[0] = route
        reopen()
        snapshotFlow { c.status.deviceLost }.collect { lost -> if (lost) reopen() }
    }
    LaunchedEffect(controller?.lastExport) {
        val c = controller ?: return@LaunchedEffect
        val made = c.lastExport ?: return@LaunchedEffect
        c.lastExport = null
        val file = made.file
        val link = org.paw.app.model.SharedLink.of(c.projectDir)
        when {
            made.forPost && link != null && !link.yours -> c.message = "Only @${link.host} can publish this shared song"
            made.forPost -> leaveSong { page.post(file.path) }
            !made.trackOnly && page.signedIn() as Boolean && file.extension != "zip" -> exportChoice = file
            else -> page.share(file.path)
        }
    }
    fun create(make: () -> org.paw.app.model.Song, then: suspend (File) -> Unit) {
        val song = try { make() } catch (e: java.io.IOException) { toast("Can't create a song: ${e.message ?: "storage error"}"); return }
        entries = store.list()
        scope.launch { val dir = store.dirFor(song.name); then(dir) }
    }
    val micOrUsb = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) } ?: InputDevice.Mic
    SideEffect {
        door.newSong = { title, sound, note, lyrics, verses ->
            val steps = consumeSteps()
            create({ store.createVocalSession(micOrUsb, title) }) { dir ->
                if (note != null) runCatching { File(dir, NOTE).writeText(note) }
                if (lyrics) openOn = SongPanel.Lyrics
                openSong(dir, steps)
                val whole = planOf(page.cypher(note, "cypher"))
                if (sound != null) controller?.let { c ->
                    val verse = c.cypher
                    // Verses come as a name and a file, a name and a file.
                    if (whole != null && verses != null) c.assembleCypher(Uri(sound), whole, verses.toList().chunked(2).map { (who, file) -> who to Uri(file) })
                    else if (verse != null) c.importCypher(Uri(sound), verse)
                    else c.importBeat(Uri(sound))
                }
            }
        }
        door.makeBeat = { openBeats() }
        door.openShared = { id, title, from, sound -> scope.launch { openShared(id, title, from?.let { File(store.root, it) }, sound, micOrUsb) } }
        door.beat = { beats?.let { b -> listOf(b.recipe.name, if (b.making) "making" else "made", b.error ?: b.unmixed ?: "", "${b.controller.playheadFrame}").joinToString("|") } }
        door.settings = { nav = Nav.Options(fromSong = false) }
        door.later = { pendingSteps = org.paw.app.barvis.unpacked(it) }
        door.openSong = { name ->
            val steps = consumeSteps()
            val all = store.list().sortedByDescending { it.lastModified }
            val e = all.songNamed(name) { it.name }
            if (e != null && org.paw.app.model.SharedLink.of(e.dir) != null) {
                toast("Open the shared song from Studio to check access first.")
                false
            } else {
                if (e != null) scope.launch { openSong(e.dir, steps) }
                e != null
            }
        }
        door.leave = { if (controller != null) leaveSong(); nav = Nav.Projects }
        door.state = { if (controller?.status?.recording == true) "recording" else if (controller != null) "song" else "songs" }
        door.openGuide = { id ->
            if (id == "first_recording") {
                guide = org.paw.app.barvis.FirstRecordingGuideState()
                true
            } else false
        }
    }
    // A song as one file, and one of those as a song.
    val project = ProjectDesk.state
    LaunchedEffect(project) { if (project is org.paw.app.ui.ProjectState.Opened) entries = store.list() }
    project?.let { p ->
        org.paw.app.ui.ProjectDialog(
            p,
            org.paw.app.ui.ProjectActions(
                make = { fonts, spare -> (p as? org.paw.app.ui.ProjectState.Asking)?.let { ProjectDesk.make(store, it.dir, it.contents, fonts, spare) } },
                stop = { ProjectDesk.stop() },
                send = { ProjectDesk.send() },
                save = { ProjectDesk.save() },
                open = { dir -> ProjectDesk.close(); if (controller != null) leaveSong { scope.launch { openSong(dir) } } else scope.launch { openSong(dir) } },
                close = { ProjectDesk.close() },
            ),
            saves = "Save to this device",
        )
    }
    joining?.let { d -> org.paw.app.ui.SharedWaiting(d.step ?: "Opening the song", d.progress, null, null, onLeave = { joining = null }, leave = "Not now") }
    parting?.let { d ->
        org.paw.app.ui.SharedWaiting(
            d.step ?: "Saving for everybody", d.progress, d.trouble.takeIf { d.step == null },
            onAgain = { scope.launch { if (d.close()) { parting = null; closeSong(); afterwards() } } },
            onLeave = { parting = null; scope.launch { d.drop() }; closeSong(); afterwards() }, leave = "Leave it on this device",
        )
    }
    // It stopped the last time, and nobody has been asked about that yet.
    var fault by remember { mutableStateOf(page.fault() as String?) }
    fault?.let { what ->
        if (nav == Nav.Projects) org.paw.app.ui.FaultQuestion(what, onTell = { fault = null; page.tellFault() }, onDismiss = { fault = null; page.seenFault() })
    }
    exportChoice?.let { file ->
        val note = remember(file) { runCatching { File(controller?.projectDir ?: file.parentFile?.parentFile, NOTE).readText() }.getOrNull() }
        val link = remember(file) { (controller?.projectDir ?: file.parentFile?.parentFile)?.let { org.paw.app.model.SharedLink.of(it) } }
        ExportChoice(
            fileName = file.name,
            goal = if (link != null) "It goes on the page of everybody who worked on it" else page.says(note, file.name) as String?,
            only = link?.takeIf { !it.yours }?.let { "Only @${it.host} can publish this song, because they started it. It's saved for everybody when you leave the studio." },
            onPost = { exportChoice = null; leaveSong { page.post(file.path) } },
            onSend = { exportChoice = null; page.share(file.path) },
            onDismiss = { exportChoice = null },
            // As in the app's MainActivity: what is on somebody else's beat, or for something, isn't a beat to give out.
            onBeat = controller?.song?.takeIf { link == null && note.isNullOrBlank() && it.isBeat }?.let { song -> {
                exportChoice = null
                val b = song.toShare(file); leaveSong { page.shareBeat(b.file.path, b.title, b.bpm ?: 0, b.key, b.genre, b.note ?: "") }
            } },
        )
    }

    // The page shows them, as it does the credits (js/lessons.js). Off, or not known yet: no way there.
    val lessonsOn = page.lessonsOn() as Boolean
    val lessons: (() -> Unit)? = if (lessonsOn) ({ page.lessons() }) else null
    fun openTutorial(id: String): Boolean {
        val t = org.paw.app.barvis.Tutorials.byId(id) ?: return false
        if (!t.available(lessonsOn)) { toast("“${t.title}” isn't switched on in this build."); return false }
        return when (val d = t.destination) {
            is org.paw.app.barvis.TutorialDestination.Lesson -> { page.lesson(d.id); true }
            is org.paw.app.barvis.TutorialDestination.Guide -> { guide = org.paw.app.barvis.FirstRecordingGuideState(); true }
        }
    }
    Box(Modifier.fillMaxSize().background(Colors.bg)) {
        when (val here = nav) {
            Nav.Projects -> ProjectListScreen(
                entries = entries,
                summaries = summaries,
                library = webLibrary(entries) { id, title -> scope.launch { openShared(id, title, null, null, micOrUsb) } },
                removedProjects = { store.removed() },
                manage = { entry, action ->
                    if (action == ProjectStore.LibraryAction.Duplicate) bringSong(entry.dir)
                    store.libraryAction(entry, action)
                    entries = store.list()
                    waitFor(web.store.saveAll())
                },
                loading = false,
                onOpen = { e -> scope.launch { org.paw.app.model.SharedLink.of(e.dir)?.takeIf { page.signedIn() as Boolean && page.online() as Boolean && page.libraryAllowed() as Boolean }?.let { openShared(it.id, it.title, null, null, micOrUsb, own = e.dir) } ?: openSong(e.dir) } },
                onCreate = {
                    val input = usbInputs.firstOrNull()?.let { InputDevice.Usb(it.name) }
                    create({ store.createIdea(input, armed = input != null) }) { openSong(it) }
                },
                onCreateVocal = { create({ store.createVocalSession(micOrUsb) }) { openSong(it) } },
                onRename = { entry, newName -> store.rename(entry.dir, newName).also { entries = store.list() } },
                onDelete = { entry, keepTakes -> store.delete(entry.dir, keepTakes); entries = store.list() },
                onMakeBeat = { openBeats() },
                onFindBeat = { page.findBeat() },
                onOpenSettings = { nav = Nav.Options(fromSong = false) },
                onLessons = lessons,
                leftBehind = emptyList(),
                rescue = rescue,
                onBringSongs = { bringSongs() },
                onRescueSeen = { RescueDesk.seen() },
                onShare = { ProjectDesk.ask(store, it.dir) },
                onOpenFile = { ProjectDesk.pick(store, micOrUsb) },
            )

            Nav.Beats -> {
                val room = beats
                if (room == null) nav = Nav.Projects
                else {
                    BackHandler { leaveSong() }
                    org.paw.app.ui.BeatPage(room, onOpen = { room.open { dir -> scope.launch { openSong(dir) } } }, onClose = { leaveSong() },
                        onShare = if (page.signedIn() as Boolean) ({ room.share { b -> leaveSong { page.shareBeat(b.file.path, b.title, b.bpm ?: 0, b.key, b.genre, b.note ?: "") } } }) else null)
                }
            }

            Nav.Song -> {
                val c = controller
                if (c == null) nav = Nav.Projects
                else {
                    BackHandler { leaveSong() }
                    val ownIdea = remember(c) { org.paw.app.model.SharedLink.of(c.projectDir) == null && !File(c.projectDir, NOTE).exists() }
                    SongScreen(
                        controller = c,
                        ui = songUi,
                        tl = songTimeline,
                        onBack = { leaveSong() },
                        onOpenSettings = { nav = Nav.Options(fromSong = true) },
                        onLessons = lessons,
                        onProjectFile = { ProjectDesk.ask(store, c.projectDir, c.song) },
                        onShareBeat = if (page.signedIn() as Boolean && ownIdea) ({ file -> val b = c.song.toShare(file); leaveSong { page.shareBeat(b.file.path, b.title, b.bpm ?: 0, b.key, b.genre, b.note ?: "") } }) else null,
                        // As in the app's MainActivity; what lies outside the studio is the page's (js/barvis.js).
                        elsewhere = { steps -> leaveSong { page.barvis(steps.packed()) }; org.paw.app.barvis.Done.Yes() },
                        todo = todo?.takeIf { it.first === c }?.second.orEmpty(),
                        onTodo = { todo = null },
                        names = (page.names() as Array<String>).toList(),
                        ears = remember(c) {
                            BarvisEars(
                                quiet = { then ->
                                    scope.launch {
                                        if (c.status.transport != TRANSPORT_STOPPED) c.stopAll()
                                        c.putMicAway(true)
                                        kotlinx.coroutines.withTimeoutOrNull(2_000) { snapshotFlow { c.status.inputOpen }.first { !it } }
                                        then()
                                    }
                                },
                                back = { c.putMicAway(false) },
                            )
                        },
                        onMiss = { page.missed(it.title, it.details) },
                        lessonsOpen = lessonsOn,
                        onTutorial = { openTutorial(it) },
                        onGuide = { id -> if (id == "first_recording") { guide = org.paw.app.barvis.FirstRecordingGuideState(); true } else false },
                        onRename = { newName ->
                            val dir = c.projectDir
                            if (c.shared != null) { c.message = NAMED_TOGETHER; true }
                            else if (newName == c.song.name || store.exists(newName)) newName == c.song.name
                            else {
                                c.stop()
                                Engine.closeStreams()
                                controller = null
                                val ok = store.rename(dir, newName)
                                scope.launch { openSong(if (ok) store.dirFor(newName) else dir) }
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
                val latencyFrames = remember(c?.activeOutputRoute) { c?.let { Latency.frames(context, it.activeOutputRoute, Engine.routeLatencyFrames(), it.currentInput) } ?: 0L }
                OptionsScreen(
                    prefs = prefs,
                    songsPath = "This browser, on this device",
                    effectsPath = "",
                    onBack = back,
                    backLabel = if (c != null) "Song" else "Songs",
                    controller = c,
                    latencyMs = latencyFrames * 1000f / org.paw.app.model.SAMPLE_RATE,
                    onBringSongs = if (c == null) ({ bringSongs() }) else null,
                    onProblem = { page.problem(soundOf(controller)) },
                    onCredits = { page.credits() },
                    onLessons = lessons,
                )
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
                    microphonePermission = c != null,
                    inputReady = c != null && (c.currentInput != InputDevice.None || c.latencyInput != InputDevice.None || inputOptions.any { it.device == InputDevice.Mic }),
                    monitorOn = voice?.monitor == true,
                    recording = c?.status?.let { it.recording || it.recPending } == true || c?.recordWhenOpen == true,
                    hasTake = voice?.clips?.isNotEmpty() == true,
                    playing = c?.status?.let { !it.recording && it.transport != TRANSPORT_STOPPED } == true,
                ),
                onState = { guide = it },
                onNewSong = { create({ store.createVocalSession(micOrUsb) }) { openSong(it) } },
                onAddVoiceTrack = {
                    controller?.let { c ->
                        if (c.song.tracks.none { it.kind == TRACK_AUDIO && !it.backing }) {
                            c.addTrack("Voice")
                            c.selectedTrack = c.song.tracks.lastOrNull()?.id
                        }
                    }
                },
                onRequestMicrophone = {},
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
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            )
        }
    }
}

private fun beatPrint(style: String, seed: Int, variant: Int, melody: Int, drums: Int, short: Boolean): String {
    val fresh = HashMap<BeatLayer, Int>()
    if (melody != 0) fresh[BeatLayer.Melody] = melody
    if (drums != 0) fresh[BeatLayer.Drums] = drums
    return makeBeat(BeatRecipe(BeatStyle.valueOf(style), seed, variant, fresh = fresh, length = if (short) BeatLength.Short else BeatLength.Full), org.paw.app.model.KitStore(web.context)::kit).fingerprint()
}

/** A beat of the new maker by its recipe, and that the recipe comes back from its text as it went in. */
private fun beatText(text: String): String? = org.paw.app.model.beatRecipeOf(text)?.takeIf { it.toText() == text }?.let { makeBeat(it, org.paw.app.model.KitStore(web.context)::kit).fingerprint() }

/** For a problem report, as the app words it. No names of songs. */
private fun soundOf(c: SongController?): String? {
    val st = c?.status ?: return null
    val h = c.audioHealth
    val input = if (st.deviceLost) "lost" else if (!st.inputOpen) "closed" else "${c.currentInput.serialize()}, ${st.inChannels} channels"
    val output = if (st.outputOpen) c.activeOutputRoute.ifEmpty { "open" } else "closed"
    return "In: $input\nOut: $output\nTracks: ${c.song.tracks.size}\nDropouts: ${h.dropoutSummary}, buffer ${h.bufferFrames}, monitor dips ${h.monitorDips}, cushion ${h.monitorCushion}"
}

@OptIn(ExperimentalComposeUiApi::class)
private suspend fun start(host: dynamic, page: dynamic, element: org.w3c.dom.Element, base: String): dynamic {
    web.host = host
    web.page = page
    host.onSoundTaken = { web.onSoundTaken?.invoke() }
    host.onMicTaken = { web.onMicTaken?.invoke() }
    web.fetchResources(base, listOf(R.drawable.deivox_mark))
    // The list reads the songs' small files; their sound waits until one opens.
    waitFor(web.store.needAll("/Documents", { p: String -> p.endsWith(".json") || p.endsWith(".bak") }))
    waitFor(web.store.needAll("/data", { _: String -> true }))
    waitFor(web.store.needAll("/assets/kits", { p: String -> p.endsWith("index.json") }))
    web.Faces.begin(base)
    ComposeViewport(element) { MaterialTheme(colorScheme = darkColorScheme()) { androidx.compose.runtime.CompositionLocalProvider(web.LocalContext provides web.context, androidx.compose.ui.platform.LocalFontFamilyResolver provides web.Faces.resolver) { Studio() } } }
    val controls = js("({})")
    controls.newSong = { title: String?, sound: String?, note: String?, lyrics: Boolean, verses: Array<String>? -> door.newSong(title, sound, note, lyrics, verses) }
    controls.makeBeat = { door.makeBeat() }
    controls.openShared = { id: String, title: String, from: String?, sound: String? -> door.openShared(id, title, from, sound) }
    controls.beat = { door.beat() }
    // The fingerprint of a beat, for the check that it is the app's to the last hit.
    controls.beatPrint = { style: String, seed: Int, variant: Int, melody: Int, drums: Int, short: Boolean -> beatPrint(style, seed, variant, melody, drums, short) }
    controls.beatText = { text: String -> beatText(text) }
    controls.settings = { door.settings() }
    controls.later = { steps: String -> door.later(steps) }
    controls.openSong = { name: String -> door.openSong(name) }
    // For the check that he hears here what he hears in the app.
    controls.barvis = { org.paw.app.BarvisHome.barvis != null }
    controls.leave = { door.leave() }
    controls.state = { door.state() }
    controls.openGuide = { id: String -> door.openGuide(id) }
    controls.back = {
        // An open menu closes first, as it does on a phone: it listens for Escape.
        val esc: dynamic = js("new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true, cancelable: true })")
        val canvas: dynamic = element.asDynamic().shadowRoot?.querySelector("canvas") ?: element.querySelector("canvas")
        canvas?.dispatchEvent(esc)
        if (esc.defaultPrevented == true) true else { val b = web.backs.lastOrNull(); b?.invoke(); b != null }
    }
    return controls
}

fun main() {
    val scope: CoroutineScope = MainScope()
    js("globalThis").deivoxStudio = { host: dynamic, page: dynamic, element: org.w3c.dom.Element, base: String ->
        kotlin.js.Promise<dynamic> { ok, no -> scope.launch { try { ok(start(host, page, element, base)) } catch (e: Throwable) { no(e) } } }
    }
}

// Uses the same list and local-ID merge as Android. Only the view-scoped
// browser bridge talks to the authenticated shared-project endpoint.
@Composable
private fun webLibrary(entries: List<ProjectStore.Entry>, open: (String, String) -> Unit): StudioLibraryState? {
    val links = remember(entries) {
        entries.mapNotNull { e -> org.paw.app.model.SharedLink.of(e.dir)?.id?.let { e.dir to it } }.toMap()
    }
    var projects by remember { mutableStateOf(emptyList<StudioLibraryProject>()) }
    var signedIn by remember { mutableStateOf(page.signedIn() as Boolean) }
    var allowed by remember { mutableStateOf(page.libraryAllowed() as Boolean) }
    var status by remember { mutableStateOf<String?>("Getting collaborations…") }
    DisposableEffect(Unit) {
        val dispose = page.watchLibrary { text: String ->
            val result = JSONObject(text)
            signedIn = result.optBoolean("signedIn")
            allowed = result.optBoolean("allowed")
            status = result.optString("status").ifBlank { null }
            val songs = result.getJSONArray("projects")
            projects = List(songs.length()) { i ->
                val song = songs.getJSONObject(i)
                StudioLibraryProject(song.getString("id"), song.getString("title"), song.getString("summary"),
                    song.optLong("updatedAt"), song.optString("presence").ifBlank { null }, song.optBoolean("canOpen"), song.optBoolean("owned"), song.optBoolean("fresh"), song.optInt("version"))
            }
            Unit
        }
        onDispose { dispose() }
    }
    LaunchedEffect(projects) { web.Faces.need(projects.joinToString { it.title + it.summary + (it.presence ?: "") }) }
    if (!allowed) return null
    return StudioLibraryState(links, projects, signedIn, status,
        onInvite = { page.libraryInvite(it.name) },
        onStart = { page.libraryStart() },
        onOpen = { project ->
            if (project.canOpen && page.signedIn() as Boolean && page.online() as Boolean && page.libraryAllowed() as Boolean) open(project.id, project.title)
            else page.libraryDetails(project.id)
        },
        onDetails = { page.libraryDetails(it) })
}
