/** Files with nothing for a browser in them, or done anew in src/. */
export const skip = ['MainActivity.kt', 'RecordingService.kt', 'QuietTakes.kt', 'Faults.kt', 'AudioDevices.kt', 'AudioDiagnosticsExport.kt', 'ui/InputCalibrationPanel.kt', 'BarvisEars.kt', 'Engine.kt', 'ProjectDesk.kt', 'model/AacEncoder.kt', 'model/CodecPump.kt']

// The app blocks a background thread on the slow calls of the engine. A page
// has no thread to block, so what makes them can pause instead.
const waits = (fun, times = 1) => ({ why: `${fun.trim()} can pause`, find: fun, put: fun.replace(/\bfun /, 'suspend fun '), times })

/** What is changed in the app's files: find (once, or `times`), put, and why. */
export const patches = {
  'WriterHome.kt': [{ why: 'the rhymes are fetched before they are read', find: '        val context = BarvisHome.context\n', put: '        waitFor(web.store.need("/assets/barvis/rhymes.txt"))\n        val context: android.content.Context? = web.context\n' }],
  'ui/IoPanel.kt': [{ why: 'input calibration uses the Android microphone stream', find: '    InputCalibrationPanel(controller)\n', put: '' }],
  'BarvisHome.kt': [{ why: 'only an installed insert host can offer Windows routing', find: '}.getOrNull()) }', put: '}.getOrNull()) { web.page.hasVst == true } }' }, { why: 'his table is fetched before it is read', find: '        val assets = context?.assets\n', put: '        waitFor(web.store.need("/assets/barvis/ear.bin"))\n        val assets = web.context.assets\n' }],
  'MasterDesk.kt': [waits('private fun listen('), waits('internal fun toneOf(')],
  'MixDesk.kt': [waits('private fun listen(')],
  'NoteFreezer.kt': [
    {
      why: 'one at a time also while it pauses',
      find: '    @Synchronized\n    fun freeze(song: Song, track: Track, cancellable: Boolean = false): Frozen {',
      put: '    suspend fun freeze(song: Song, track: Track, cancellable: Boolean = false): Frozen = one.withLock { make(song, track, cancellable) }\n    private val one = kotlinx.coroutines.sync.Mutex()\n    private suspend fun make(song: Song, track: Track, cancellable: Boolean): Frozen {',
    },
    { why: 'the lock', find: 'import java.io.IOException\n', put: 'import java.io.IOException\nimport kotlinx.coroutines.sync.withLock\n' },
  ],
  'ui/KeysMode.kt': [
    { why: 'MIDI controller input follows the open keyboard', find: 'onDispose { controller.quietKeys() }', put: 'onDispose { web.page.midiStop(); controller.quietKeys() }' },
    { why: 'select a MIDI input and open an instrument on the current strip', find: '                soundChip(Modifier)', times: 2,
      put: `                soundChip(Modifier)
                if (web.page.hasVst == true) BeatsChip("VST3", open = false, onClick = { if (!controller.exporting && !controller.status.recording) web.page.vstOpen(track.id, true) })
                if (web.page.hasMidi == true) BeatsChip("MIDI", open = false, onClick = {
                    web.page.midiInput { pitch: Int, velocity: Int ->
                        if (velocity > 0) controller.keyDown(track.id, pitch, velocity) else controller.keyUp(pitch)
                    }
                })` },
  ],
  'SongController.kt': [
    { why: 'mirror live piano and recorded notes to the Windows instrument', find: 'Engine.keysNote(pitch, velocity)', times: 2, put: 'Engine.keysNote(pitch, velocity); web.page.midiKey(trackId, pitch, velocity)' },
    { why: 'release held notes', find: 'Engine.keysNote(pitch, 0)', times: 2, put: 'Engine.keysNote(pitch, 0); web.page.midiRelease(pitch)' },
    { why: 'release preview on a second tap', find: 'if (touched >= 0) Engine.keysNote(touched, 0)', put: 'if (touched >= 0) { Engine.keysNote(touched, 0); web.page.midiRelease(touched) }' },
    { why: 'stop all held keys', find: 'fun quietKeys() {', put: 'fun quietKeys() { web.page.midiQuiet()' },
    waits('internal fun renderBus('), waits('internal fun renderThrough('), waits('private fun finishRender('), waits('internal fun measureThrough('),
    waits('internal fun renderAlone('), waits('internal fun measureMix('), waits('internal fun dress('), waits('internal fun sungLevel('), waits('private fun takeGains('), waits('private fun trimOf('),
    waits('fun loudness('), waits('private fun prepareMixdown('), waits('private fun run('), waits('private fun renderExport('), waits('private fun renderStems('),
    waits('    fun openStreams('),
  ],
  // Written and read piece by piece here as well: a file of a song comes into
  // memory when its turn comes, and goes again after.
  'model/ProjectFile.kt': [
    { why: 'reading the file can pause', find: 'fun interface Feed { fun read(', put: 'fun interface Feed { suspend fun read(' },
    waits('    fun look(', 2), waits('private fun plays('), waits('    fun pack('), waits('private fun each('),
    waits('    fun peek('), waits('    fun open('), waits('private fun unpack('), waits('private fun manifest('),
    waits('    fun some('), waits('private fun exactly('), waits('private fun next('), waits('    fun first('), waits('    fun expect('), waits('    fun finish('),
    {
      why: 'a take is fetched to be looked at',
      find: 'plays(f: File): Boolean = runCatching { wavLength(f) }.getOrNull() != null',
      put: 'plays(f: File): Boolean = with(f) { runCatching { wavLength(f) }.getOrNull() != null }\n    private suspend fun <T> with(f: File, work: suspend () -> T): T { val away = store.kind(f.path) == 3; web.bring(f.path); try { return work() } finally { if (away) web.store.letGo(f.path) } }',
    },
    { why: 'the store of the page', find: 'val away = store.kind(', put: 'val away = web.store.kind(' },
    {
      why: 'the same, to be packed, and the page can draw meanwhile',
      find: '        f.inputStream().use { from ->\n            val b = ByteArray(PIECE)\n            while (true) { val n = from.read(b); if (n < 0) break; take(b, n) }\n        }\n',
      put: '        with(f) {\n            f.inputStream().use { from ->\n                val b = ByteArray(PIECE)\n                while (true) { val n = from.read(b); if (n < 0) break; take(b, n); web.breathe() }\n            }\n        }\n',
    },
    { why: 'the page can draw meanwhile', find: '                step(n)\n            }\n            out?.fd?.sync()\n', put: '                step(n)\n                web.breathe()\n            }\n            out?.fd?.sync()\n' },
    { why: 'what came in is saved, and goes from memory, before the next', find: '                    takes += p.path\n                }\n', put: '                    takes += p.path\n                }\n                if (ours && p.path != SONG) { waitFor(web.store.saveAll()); web.store.letGo(to.path) }\n' },
    { why: 'and is fetched again when it is needed', find: '                val f = File(temp, p.path)\n                try {\n', put: '                val f = File(temp, p.path)\n                web.bring(f.path)\n                try {\n' },
    { why: 'a song counts once it is saved', find: '            store.moved(temp, dir)\n', put: '            store.moved(temp, dir)\n            waitFor(web.store.saveAll())\n' },
  ],
  'model/SongRescue.kt': [
    { why: 'Android\'s own', find: /import android\.[\w.]+\n/g, put: '', times: 5 },
    { why: 'the browser\'s folder picker is in src/app/PickedFolder.kt', find: /\/\*\* A folder from the system's picker[\s\S]*$/g, put: '' },
    waits('    fun bring('), waits('private fun copy('), waits('private fun copyInto('), waits('private fun copyFile('), waits('private fun sound('),
    { why: 'a file is read when its turn comes, and let go of after', find: '    fun open(): InputStream\n', put: '    fun open(): InputStream\n    suspend fun fetch()\n    fun done()\n' },
    { why: 'the same', find: '        from.open().use { a -> to.outputStream().use { b -> n = a.copyTo(b, 1 shl 16); b.fd.sync() } }\n', put: '        from.fetch()\n        try { from.open().use { a -> to.outputStream().use { b -> n = a.copyTo(b, 1 shl 16); b.fd.sync() } } } finally { from.done() }\n' },
    { why: 'a song is saved before the next one comes', find: '                val (dir, moved) = copy(s, beside)\n', put: '                val (dir, moved) = copy(s, beside)\n                waitFor(web.store.saveAll())\n                web.store.letGo(dir.path + "/audio")\n' },
    { why: 'the page can draw how far it is', find: '            onProgress(i, wanted.size, s.name)\n', put: '            onProgress(i, wanted.size, s.name)\n            kotlinx.coroutines.delay(30)\n' },
    { why: 'nothing here is moved by another app', find: 'Thread.sleep(50)', put: 'Unit' },
  ],
  'ui/InspectorFx.kt': [{
    why: 'The Windows native host exposes its insert on the current mixer strip',
    find: '                if (onClose != null) IconButton(CloseGlyph,',
    put: `                if (web.page.hasVst == true) {
                    var label by remember(trackId) { mutableStateOf("+ VST3") }
                    LaunchedEffect(trackId) {
                        while (true) {
                            label = web.page.vstLabel(trackId) as String
                            kotlinx.coroutines.delay(350)
                        }
                    }
                    NameChip(label, label != "+ VST3", Modifier) {
                        if (!controller.exporting && !controller.status.recording)
                            web.page.vstOpen(trackId, track.kind == org.paw.app.model.TRACK_INSTRUMENT)
                    }
                }
                if (onClose != null) IconButton(CloseGlyph,`,
  }],
  'ui/Wave.kt': [{ why: 'a browser keeps its own pictures of what was drawn', find: 'WAVE_PICTURES = true', put: 'WAVE_PICTURES = false' }],
  'model/Kits.kt': [
    { why: 'the drum sounds are read from where the site has them: the engine waits for them, the page could not', find: '        val file = File(dir, name)\n', put: '        if (!name.contains("..")) return File("/assets/kits/$name")\n        val file = File(dir, name)\n' },
  ],
  'model/SoundStore.kt': [
    { why: 'built-in fonts use the versioned site assets, fetched when first played', find: '        if (id == STARTER_FONT) return assetFile("starter.sf2", starter)', put: '        if (id == STARTER_FONT) return File("/assets/starter.sf2")' },
    { why: 'the Beatbox Keys font is also served as a versioned site asset', find: '        if (id == BEATBOX_FONT) return assetFile("$BEATBOX_FONT.sf2", beatbox)', put: '        if (id == BEATBOX_FONT) return File("/assets/$BEATBOX_FONT.sf2")' },
    waits('fun patches('), waits('private fun read('), waits('fun import(', 2)],
  'model/TakeImport.kt': [
    waits('fun importTake(', 2), waits('internal fun importCompressed('), waits('private fun decode('),
    { why: 'a decoder that can pause', find: 'decodeFile: (File, File, Boolean) -> Unit', put: 'decodeFile: suspend (File, File, Boolean) -> Unit' },
    {
      why: 'the browser decodes, and the file is written by the app\'s own code from there',
      find: /    val extractor = try \{\n        MediaExtractor\(\)[\s\S]*?\n\}\n\nprivate fun decodedPcm[\s\S]*?\n\}\n/g,
      put: `    val sound = try { waitFor(host.decode(src.path)) } catch (_: Throwable) { throw Reject("not an audio file") }
    val channels = sound.channels.unsafeCast<Array<FloatArray>>()
    val frames = channels[0].size
    val pcm = Pcm(true, 32, channels.size, sound.rate as Int).check()
    Pipeline(pcm, out).use { pipe ->
        val piece = ByteBuffer.allocate(CHUNK_FRAMES * pcm.frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        val mixed = FloatArray(CHUNK_FRAMES * channels.size)
        var at = 0
        while (at < frames) {
            val n = min(CHUNK_FRAMES, frames - at)
            for (c in channels.indices) for (i in 0 until n) mixed[i * channels.size + c] = channels[c][at + i]
            piece.clear()
            piece.asFloatBuffer().put(mixed, 0, n * channels.size)
            pipe.write(piece.array(), 0, n * pcm.frameBytes)
            at += n
            // Long songs take a moment: the page goes on meanwhile.
            if (at / CHUNK_FRAMES % 64 == 0) kotlinx.coroutines.delay(1)
        }
        if (pipe.finish() == 0L) throw Reject("no audio")
    }
}
`,
    },
    { why: 'Android\'s own', find: /import android\.media\.\w+\n/g, put: '', times: 4 },
  ],
  'ui/OptionsScreen.kt': [
    { why: 'input calibration uses the Android microphone stream', find: '                    InputCalibrationPanel(controller)\n', put: '' },
    { why: 'a browser has no folder to put more effects in', find: '            Section("Effects folder") {', put: '            if (effectsPath.isNotEmpty()) Section("Effects folder") {' },
  ],
  'ui/ProjectListScreen.kt': [{ why: 'pictures come from web/Resources.kt', find: 'import androidx.compose.ui.res.painterResource\n', put: '' }],
  'ui/Theme.kt': [{ why: 'the face comes from web/Resources.kt', find: /import androidx\.compose\.ui\.text\.font\.Font\n/g, put: '' }],
}
