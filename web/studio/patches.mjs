/** Files with nothing for a browser in them, or done anew in src/. */
export const skip = ['MainActivity.kt', 'RecordingService.kt', 'Faults.kt', 'AudioDevices.kt', 'Engine.kt', 'model/AacEncoder.kt', 'model/CodecPump.kt']

// The app blocks a background thread on the slow calls of the engine. A page
// has no thread to block, so what makes them can pause instead.
const waits = (fun, times = 1) => ({ why: `${fun.trim()} can pause`, find: fun, put: fun.replace(/\bfun /, 'suspend fun '), times })

/** What is changed in the app's files: find (once, or `times`), put, and why. */
export const patches = {
  'MasterDesk.kt': [waits('private fun listen('), waits('internal fun toneOf(')],
  'NoteFreezer.kt': [
    {
      why: 'one at a time also while it pauses',
      find: '    @Synchronized\n    fun freeze(song: Song, track: Track, cancellable: Boolean = false): Frozen {',
      put: '    suspend fun freeze(song: Song, track: Track, cancellable: Boolean = false): Frozen = one.withLock { make(song, track, cancellable) }\n    private val one = kotlinx.coroutines.sync.Mutex()\n    private suspend fun make(song: Song, track: Track, cancellable: Boolean): Frozen {',
    },
    { why: 'the lock', find: 'import java.io.IOException\n', put: 'import java.io.IOException\nimport kotlinx.coroutines.sync.withLock\n' },
  ],
  'SongController.kt': [
    waits('internal fun renderBus('), waits('internal fun renderThrough('), waits('private fun finishRender('), waits('internal fun measureThrough('),
    waits('fun loudness('), waits('private fun prepareMixdown('), waits('private fun run('), waits('private fun renderExport('), waits('private fun renderStems('),
    waits('    fun openStreams('),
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
  'model/SoundStore.kt': [
    { why: 'the starter sounds are read from where the site has them, fetched when first played', find: '        if (id == STARTER_FONT) return starterFile()', put: '        if (id == STARTER_FONT) return File("/assets/starter.sf2")' },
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
  'ui/OptionsScreen.kt': [{ why: 'a browser has no folder to put more effects in', find: '            Section("Effects folder") {', put: '            if (effectsPath.isNotEmpty()) Section("Effects folder") {' }],
  'ui/ProjectListScreen.kt': [{ why: 'pictures come from web/Resources.kt', find: 'import androidx.compose.ui.res.painterResource\n', put: '' }],
  'ui/Theme.kt': [{ why: 'the face comes from web/Resources.kt', find: /import androidx\.compose\.ui\.text\.font\.Font\n/g, put: '' }],
}
