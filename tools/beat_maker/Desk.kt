// Makes beats on a desktop with the app's own engine, "Mix for me" and
// mastering: what comes out is what the app would export.
//
//   render <assets> <out dir> <style:seed[:variant][:full][:bpm]> ...
//   stats  <assets> <how many>
//   open   <assets> <folder> <how many of each>
//   levels <assets> <folder> <beat>: every fader, from a mix of all of it and from the eight bars the app goes by
//   scout  <assets> <style> <how many>: what is known about each without playing it, a line a seed, for picking
//   tones  <assets> <file>: how much of every sound lies where, measured on the engine at three heights (Tones.kt)
//   counted <assets> <how many>: engine 1 and engine 2 side by side, what can be counted
//   prints2 <assets> <file>: the same for engine 2, beats-v2.txt
//   batch  <assets> <folder> <how many> [audio]: recipes with all that is known about each, into batch.jsonl; run again, it goes on where it stopped
//   blind  <assets> <folder> <pairs a style>: a listening test of the two engines (docs/beat-listening-test.md)
//   taste  <assets> <folder> <recipes>: sixteen bars of each, equally loud
//   prints <assets> <file>: the fingerprints that the app's and the website's tests expect (run from the top of the repository)
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.floor
import kotlinx.coroutines.runBlocking
import org.paw.app.*
import org.paw.app.model.*

/** The app's kits, straight from its assets. */
fun kitsOf(assets: File) = KitStore(android.content.Context(assets, java.nio.file.Files.createTempDirectory("kits").toFile().also { it.deleteOnExit() }))

class Desk(assets: File, private val work: File) {
    val kits = kitsOf(assets)
    private val sounds = SoundStore(File(assets, "starter.sf2"))
    private val freezer = NoteFreezer(work, sounds)
    private val go = AtomicBoolean(false)
    init { work.mkdirs(); Engine.scanEffects("") }
    private fun path(take: String) = if (take.startsWith(KIT_PREFIX)) kits.file(take).path else take

    /** As SongController.prepareMixdown does. */
    private fun prepare(s: Song, tracks: List<Track>, master: Track) {
        Engine.mixdownBegin()
        val bank = s.tracks.filter { it.kind == TRACK_BEAT }.flatMap { t -> t.samples.map { t.id to it } }
        val shapes = FloatArray(bank.size * SHAPE_STRIDE).also { a -> bank.forEachIndexed { i, b -> b.second.shape().copyInto(a, i * SHAPE_STRIDE) } }
        class H(val at: Long, val s: Int, val v: Float)
        val hits = ArrayList<H>()
        for (t in tracks) if (t.kind == TRACK_BEAT) for (c in t.clips) {
            val p = s.pattern(c.pattern) ?: continue
            val len = s.framesOf(p.lengthTicks)
            for (h in p.hits) {
                var pos = Math.floorMod(s.framesOf(h.tick) - c.srcStart, len)
                while (pos < c.length) { hits += H(c.start + pos, bank.indexOfFirst { it.first == t.id && it.second.id == h.sample }, h.velocity); pos += len }
            }
        }
        hits.sortBy { it.at }
        Engine.mixdownSetSampler(IntArray(bank.size) { bank[it].first }, Array(bank.size) { path(bank[it].second.take) }, LongArray(bank.size) { bank[it].second.srcStart },
            LongArray(bank.size) { bank[it].second.length }, shapes, LongArray(hits.size) { hits[it].at }, IntArray(hits.size) { hits[it].s }, FloatArray(hits.size) { hits[it].v }, IntArray(hits.size))
        for (t in tracks) add(t, false, if (t.kind == TRACK_INSTRUMENT) freezer.freeze(s, t) else null)
        add(master, true, null)
    }

    private fun add(t: Track, master: Boolean, f: Frozen?) {
        val clips = f?.let { x -> x.at.indices.map { Clip(it, x.path, x.inFile[it], x.frames[it], x.at[it]) } } ?: t.clips.filterNot { it.isPattern }
        Engine.mixdownAddTrack(t.id, master, t.gain, t.pan, t.mute, t.solo, clips.map { path(it.take) }.toTypedArray(), clips.map { it.srcStart }.toLongArray(), clips.map { it.length }.toLongArray(),
            clips.map { it.start }.toLongArray(), clips.map { it.fadeIn }.toLongArray(), clips.map { it.fadeOut }.toLongArray(), clips.map { it.gain }.toFloatArray(),
            t.effects.map { it.pluginId }.toTypedArray(), t.effects.map { it.values.toFloatArray() }.toTypedArray(), t.effects.map { it.bypass }.toBooleanArray(), t.effects.map { it.mix }.toFloatArray(), t.name, 0, IntArray(0))
    }

    fun render(s: Song, out: File, tracks: List<Track> = s.tracks, master: Track = s.master, bits: Int = 32) {
        prepare(s, tracks, master)
        Engine.mixdownRun(48000, out.path, bits, 0).let { check(it.isEmpty()) { it } }
    }

    fun measure(s: Song, master: Track = s.master): MixMeasurement { prepare(s, s.tracks, master); return MixMeasurement.parse(Engine.mixdownMeasure(48000, go)) }

    private fun toneOf(f: File): Pair<SongTone, List<Pair<Float, Float>>> {
        val v = Engine.listenTo(f.path, go); val n = SongTone.BANDS_HZ.size
        check(v.size >= 3 + n) { "Nothing to hear in ${f.name}" }
        return SongTone(v[0], v[2], v.slice(3 until 3 + n)) to v.drop(3 + n).chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
    }

    fun tone(s: Song): SongTone { val f = File(work, "tone.wav"); render(s, f); return toneOf(f).first }

    /** LUFS while it sounds. */
    fun loudness(f: File): Float = toneOf(f).first.lufs

    /** "Mix for me", as MixDesk goes about it. */
    fun mixed(s: Song, style: MixStyle): Song {
        val part = File(work, "part.wav")
        val cast = castOf(s)
        val tones = s.tracks.filter { it.id in cast.roles }.associate { t ->
            render(s, part, listOf(t.copy(gain = 1f)), Track(id = MASTER_TRACK_ID, name = "Master"))
            val (tone, st) = toneOf(part)
            t.id to TrackTone(tone.lufs, tone.bandDb, st.map { it.first }, 0f, tone.sideDb)
        }
        fun plan(lower: Float) = mixPlan(s, MixChoice(cast.roles, style = style), tones, tones, lowerDb = lower).song
        val rough = plan(0f)
        val over = (measure(rough, rough.master).truePeakDbtp ?: -99.0) + 1.0
        return if (over > 0.1) plan((Math.ceil(over * 2) / 2).toFloat()) else rough
    }

    /** The mastering page. */
    fun mastered(s: Song, want: Mastering): Pair<Song, LeveledMaster> {
        val bus = File(work, "bus.wav")
        render(s, bus, master = Track(id = MASTER_TRACK_ID, name = "Master"))
        val tone = toneOf(bus).first
        val frames = Engine.wavInfo(bus.path)[0]
        val flat = Song(name = "", tracks = listOf(Track(id = 1, name = "Mix", clips = listOf(Clip(1, bus.path, 0, frames, 0)))))
        fun through(fx: List<Effect>) = Track(id = MASTER_TRACK_ID, name = "Master", effects = fx)
        val done = runBlocking { levelMaster(want, MasterBench(tone, null, { fx -> File(work, "m.wav").let { render(flat, it, master = through(fx)); toneOf(it).first } }, { fx -> measure(flat, through(fx)) })) }
        return s.copy(master = s.master.withMastering(done.mastering)) to done
    }
}

/** The beat as a file the app and the website open, made by their own packer. */
fun pack(s: Song, assets: File, out: File) {
    val dir = File(out.path + ".tmp")
    val store = ProjectStore(dir)
    val sounds = SoundStore(File(assets, "starter.sf2"))
    store.save(File(dir, "a"), s.withUids())
    val packer = ProjectPacker(store, sounds)
    out.outputStream().buffered().use { packer.pack(File(dir, "a"), packer.look(File(dir, "a"))!!, false, false, "beat maker prototype", it) }
    // And opened again the way a stranger's file is, with every check that has.
    val into = ProjectStore(File(dir, "in"))
    val opened = out.inputStream().buffered().use { from -> ProjectOpener(into, sounds, KitStore(android.content.Context(assets, File(dir, "files")))).open({ b, at, n -> from.read(b, at, n) }, InputDevice.Mic) }
    check(opened.notes.isEmpty()) { opened.notes }
    val back = into.load(opened.dir)!!
    check(back.patterns == s.patterns.map { p -> p.copy(uid = back.pattern(p.id)!!.uid) }) { "Not the same notes" }
    dir.deleteRecursively()
}

private val STYLE_MASTER = mapOf(BeatStyle.Trap to MasterStyle.Punch, BeatStyle.Drill to MasterStyle.Loud, BeatStyle.BoomBap to MasterStyle.Tape, BeatStyle.Lofi to MasterStyle.Tape,
    BeatStyle.RnB to MasterStyle.Tape, BeatStyle.Rock to MasterStyle.Loud, BeatStyle.Metal to MasterStyle.Loud, BeatStyle.Country to MasterStyle.Clarity)

fun recipe(text: String): BeatRecipe {
    beatRecipeOf(text)?.let { return it }
    val p = text.split(':')
    val style = BeatStyle.entries.first { it.name.equals(p[0], true) }
    var r = BeatRecipe(style, p[1].toInt(), p.getOrNull(2)?.toIntOrNull() ?: 0)
    for (x in p.drop(3)) r = when {
        x == "full" -> r.copy(length = BeatLength.Full)
        x == "new" -> r.copy(engine = 2)
        x == "machine" -> r.copy(drummer = false)
        '=' in x -> r.copy(fresh = r.fresh + (BeatLayer.valueOf(x.substringBefore('=')) to x.substringAfter('=').toInt()))
        else -> r
    }
    return r
}

fun main(args: Array<String>) {
    val assets = File(args[1])
    if (args[0] == "stats") return stats(kitsOf(assets), args[2].toInt())
    if (args[0] == "prints2") return prints2(kitsOf(assets), File(args[2]))
    if (args[0] == "batch") { batch(assets, File(args[2]), args[3].toInt(), args.getOrNull(4) == "audio"); System.exit(0) }
    if (args[0] == "blind") { blind(assets, File(args[2]), args.getOrNull(3)?.toInt() ?: 2); System.exit(0) }
    if (args[0] == "taste") { taste(assets, File(args[2]), args.drop(3)); System.exit(0) }
    if (args[0] == "counted") return counted(kitsOf(assets), args[2].toInt())
    if (args[0] == "prints") return prints(kitsOf(assets), File(args[2]))
    if (args[0] == "scout") return scout(kitsOf(assets), BeatStyle.entries.first { it.name.equals(args[2], true) }, args[3].toInt())
    if (args[0] == "tones") { tones(Desk(assets, File("/tmp/tones")), File(args[2])); System.exit(0) }
    val out = File(args[2]).also { it.mkdirs() }
    if (args[0] == "open") {
        val kits = kitsOf(assets)
        var n = 0
        for (style in BeatStyle.entries) for (seed in 1..args[3].toInt()) { pack(makeBeat(BeatRecipe(style, seed * 7717, length = BeatLength.entries[seed % 2]), kits::kit).song, assets, File(out, "x.deivox")); n++ }
        return println("$n beats packed, opened again and the same")
    }
    val desk = Desk(assets, File(out, ".work"))
    if (args[0] == "levels") {  // the app mixes by eight bars and the desk by all of it: do they agree?
        fun db(s: Song) = desk.mixed(s, recipe(args[3]).style.mix).tracks.associate { it.name to 20 * Math.log10(it.gain.toDouble()) }
        val made = makeBeat(recipe(args[3]), desk.kits::kit); val whole = db(made.song); val eight = db(made.forMixing())
        println(args[3] + ": " + whole.keys.joinToString(", ") { "$it %.1f %.1f".format(whole[it], eight[it]) }); System.exit(0)
    }
    for (a in args.drop(3)) {
        val t0 = System.nanoTime()
        val r = recipe(a)
        val made = makeBeat(r, desk.kits::kit)
        val t1 = System.nanoTime()
        val mix = desk.mixed(made.song, r.style.mix)
        val (done, m) = desk.mastered(mix, Mastering(style = STYLE_MASTER.getValue(r.style), step = 4))
        val name = a.replace(':', '-').replace('=', '-')
        val wav = File(out, "$name.wav")
        desk.render(done, wav, bits = 16)
        if (System.getenv("STEMS") != null) println(done.tracks.joinToString("  ") { t -> File(out, ".stem.wav").let { f -> desk.render(done, f, listOf(t), Track(id = MASTER_TRACK_ID, name = "Master")); "${t.name} ${"%.1f".format(desk.loudness(f))}" } })
        File(out, "$name.json").writeText(done.toJson().toString())
        pack(done, assets, File(out, "$name.deivox"))
        val key = Engine.findKey(wav.path, 0, Engine.wavInfo(wav.path)[0]); val tempo = Engine.findTempo(wav.path, 0, Engine.wavInfo(wav.path)[0])
        println("$name | ${made.key} | ${done.tempoBpm} BPM | ${made.chords} | ${done.tracks.drop(1).joinToString(", ") { "${it.name} ${"%.1f".format(20 * Math.log10(it.gain.toDouble()))}" }} drums ${"%.1f".format(20 * Math.log10(done.tracks[0].gain.toDouble()))} | " +
            "heard: ${if (key.size > 3) NOTE_NAMES[key[0].toInt()] + (if (key[1] > .5f) " minor" else " major") else "?"} ${tempo.firstOrNull()} | ${"%.1f".format(m.measured.lufs)} LUFS ${"%.1f".format(m.measured.truePeakDbtp)} dB | make ${(t1 - t0) / 1_000_000} ms, render ${(System.nanoTime() - t1) / 1_000_000} ms")
    }
    System.exit(0)
}

/** Beats of every kind with their fingerprints. Run again only when beats are meant to change. */
fun prints(kits: KitStore, to: File) {
    val seeds = listOf(1, 7, 4711, 48213, 99_999)
    val all = BeatStyle.entries.flatMap { s ->
        seeds.flatMap { n -> listOf(BeatRecipe(s, n), BeatRecipe(s, n, length = BeatLength.Full)) } + seeds.take(3).flatMap { n ->
            listOf(BeatRecipe(s, n, variant = 2), BeatRecipe(s, n, fresh = mapOf(BeatLayer.Melody to 123)), BeatRecipe(s, n, fresh = mapOf(BeatLayer.Drums to 321), length = BeatLength.Full))
        }
    }
    // And the ones that are put in the library: the number has to stay the beat that was heard.
    val first = org.json.JSONArray(File("tools/beat_maker/first-beats.json").readText()).let { a -> List(a.length()) { a.getJSONObject(it) } }.map { BeatRecipe(BeatStyle.valueOf(it.getString("style")), it.getInt("seed"), length = BeatLength.valueOf(it.getString("length"))) }
    to.writeText("# style seed variant melody drums length = fingerprint. Made by tools/beat_maker (prints).\n" + (all + first).joinToString("") { r ->
        "${r.style} ${r.seed} ${r.variant} ${r.fresh[BeatLayer.Melody] ?: 0} ${r.fresh[BeatLayer.Drums] ?: 0} ${r.length} = ${makeBeat(r, kits::kit).fingerprint()}\n"
    })
}

fun prints2(kits: KitStore, to: File) {
    val lengths = BeatLength.entries; val all = ArrayList<BeatRecipe>()
    for (s in BeatStyle.entries) {
        for (n in listOf(1, 7, 4711, 48213, 99_999)) { all += BeatRecipe(s, n, length = BeatLength.Full, engine = 2); all += BeatRecipe(s, n, length = lengths[n % 4], engine = 2, shape = Shape(BeatMood.entries[1 + n % 6], 1 + n % 5, 1 + n / 3 % 5, voice = Voice.entries[n % 3])) }
        for ((i, k) in SkyRecipe.entries.withIndex()) all += BeatRecipe(s, 300 + i, length = BeatLength.Short, engine = 2, shape = Shape(sky = Sky(k, 50 + i * 6)))
        for (i in 1..5) all += BeatRecipe(s, 500 + i, length = BeatLength.Full, engine = 2, shape = Shape(blend = Blend(BeatStyle.entries[(s.ordinal + i) % 8], i * 20)))
        for ((i, x) in Scale.entries.withIndex()) if (i % 3 == s.ordinal % 3) all += BeatRecipe(s, 700 + i, engine = 2, shape = Shape(scale = x, key = i % 12, bpm = 80 + i * 5))
        val r = BeatRecipe(s, 21, length = BeatLength.Full, engine = 2); all += r.varied(); all += r.varied(70).varied(25); all += r.lock(BeatLayer.Bass).another(22); all += r.lock(BeatLayer.Melody).another(23).renewed(BeatLayer.Drums, 9)!!; all += r.renewed(BeatLayer.Chords, 24)!!.lock(BeatLayer.Drums).varied()
    }
    to.writeText("# recipe => fingerprint, engine 2, version ${BeatEngine.VERSION}. Made by tools/beat_maker (prints2).\n" + all.joinToString("") { "${it.toText()} => ${makeBeat(it, kits::kit).fingerprint()}\n" })
}

/** Beats by the hundred, for somebody to go through. Each line is done or not there; nothing leaves this computer. */
fun batch(assets: File, out: File, many: Int, audio: Boolean) {
    out.mkdirs(); val log = File(out, "batch.jsonl"); val had = if (log.exists()) log.readLines().filter { it.isNotBlank() }.map { org.json.JSONObject(it) } else emptyList()
    val kits = kitsOf(assets); val desk = if (audio) Desk(assets, File(out, ".work")) else null; val done = had.map { it.getString("recipe") }.toHashSet(); val all = had.map { BeatEngine.make(it.getString("recipe"), kits::kit)!! }.toMutableList()
    for (i in 0 until many) {
        val r = BeatRecipe(BeatStyle.entries[i % 8], 20_000 + i, length = BeatLength.Full, engine = 2, shape = Shape(BeatMood.entries[i / 8 % 7], 2 + i / 56 % 3, 2 + i / 24 % 3)); val text = r.toText(); if (text in done) continue
        val b = makeBeat(r, kits::kit); val twin = all.firstOrNull { it.recipe.style == r.style && BeatEngine.likeness(it, b).twins }; all += b
        val o = org.json.JSONObject().put("recipe", text).put("engine", BeatEngine.VERSION).put("name", r.name).put("print", b.fingerprint()).put("parts", org.json.JSONObject(BeatEngine.prints(b))).put("key", b.key).put("bpm", b.song.tempoBpm.toInt()).put("chords", b.chords)
            .put("sections", b.sections.joinToString(" ") { "${it.name}:${it.bars}" }).put("sounds", org.json.JSONArray(BeatEngine.origins(b).map { "${it.sound}: ${it.by}, ${it.licence}" })).put("credit", org.json.JSONArray(BeatEngine.origins(b).filter { it.credit }.map { it.by }))
            .put("clear", BeatEngine.clear(b)).put("twin", twin?.recipe?.name ?: org.json.JSONObject.NULL).put("state", if (!BeatEngine.clear(b)) "stopped: a sound without a licence" else if (twin != null) "look: like another" else "to be heard")
        if (desk != null) { val mix = desk.mixed(b.song, r.style.mix); val f = File(out, "${r.name.replace(' ', '-')}.wav"); desk.render(mix, f, bits = 16); val m = desk.measure(mix); o.put("lufs", m.lufs).put("peak", m.truePeakDbtp).put("file", f.name) }
        log.appendText(o.toString() + "\n")
    }
    println("${log.readLines().size} beats in ${log.path}")
}

/** The two engines side by side, as loud as each other, under names that say nothing. The key to the names lies in a file of its own. */
fun blind(assets: File, out: File, pairs: Int) {
    out.mkdirs(); val desk = Desk(assets, File(out, ".work")); val key = StringBuilder("pair,style,a,b\n"); val sheet = StringBuilder("pair,style,which would you rather rap or sing on (a or b),which sounds more like the style (a or b),which groove is better (a or b),anything that sounds wrong\n"); var n = 0
    for (style in BeatStyle.entries) for (k in 1..pairs) {
        n++; val seed = 6000 + n * 37; val flip = Dice(scramble(seed)).chance(50); val name = "%02d".format(n)
        val files = listOf(1, 2).map { e -> val b = makeBeat(BeatRecipe(style, seed, engine = e, length = BeatLength.Full), desk.kits::kit); val h = b.hook
            // Sixteen bars across a border: the end of a hook or a verse and what comes after.
            val cut = b.song.cutOut(maxOf(0, h.bar + h.bars - 8), 16); val mix = desk.mixed(cut, style.mix); val f = File(out, ".work/$e.wav"); desk.render(mix, f); val gain = Math.pow(10.0, (-23.0 - desk.loudness(f)) / 20).toFloat()
            mix.copy(master = mix.master.copy(gain = mix.master.gain * gain)) }
        for ((i, x) in listOf("a", "b").withIndex()) desk.render(files[if (flip) 1 - i else i], File(out, "$name$x.wav"), bits = 16)
        key.append("$name,${style.title},${if (flip) "new" else "old"},${if (flip) "old" else "new"}\n"); sheet.append("$name,${style.title},,,,\n"); println("$name ${style.title}")
    }
    File(out, "key-open-last.csv").writeText(key.toString()); File(out, "answers.csv").writeText(sheet.toString())
}

/** Sixteen bars of each: the end of a hook and what comes after, all equally loud. */
fun taste(assets: File, out: File, which: List<String>) {
    out.mkdirs(); val desk = Desk(assets, File(out, ".work"))
    for (a in which) { val r = recipe(a); val b = makeBeat(r, desk.kits::kit); val h = b.hook; val mix = desk.mixed(b.song.cutOut(maxOf(0, h.bar + h.bars - 8), 16), r.style.mix)
        val f = File(out, ".work/x.wav"); desk.render(mix, f); val gain = Math.pow(10.0, (-20.0 - desk.loudness(f)) / 20).toFloat()
        desk.render(mix.copy(master = mix.master.copy(gain = mix.master.gain * gain)), File(out, a.replace(':', '-') + ".wav"), bits = 16)
        println("$a ${b.key} ${b.song.tempoBpm} " + mix.tracks.joinToString { "${it.name}/${it.sound?.name ?: "kit"} ${"%.1f".format(File(out, ".work/s.wav").let { w -> desk.render(mix, w, listOf(it), Track(id = MASTER_TRACK_ID, name = "Master")); desk.loudness(w) })}" }) }
}

/** What can be counted about engine 2 next to engine 1, a line a style. None of it says that a beat is good. */
fun counted(kits: KitStore, many: Int) {
    for (style in BeatStyle.entries) for (engine in 1..2) {
        val t0 = System.nanoTime(); val all = (1..many).map { makeBeat(BeatRecipe(style, it, length = BeatLength.Full, engine = engine), kits::kit) }; val ms = (System.nanoTime() - t0) / 1e6 / many
        fun MadeBeat.at(track: Int): List<Pattern> { val f = song.barStartFrame(hook.bar); return song.track(track)?.clips.orEmpty().filter { it.start == f }.map { song.pattern(it.pattern)!! } }
        fun drums(b: MadeBeat) = b.at(1).flatMap { p -> p.hits.map { h -> (b.song.tracks[0].samples.first { it.id == h.sample }.let { if (it.place >= 0) it.place else 3 }) to (h.tick + 90) / 240 } }.toSet()
        fun like(a: Set<Any>, b: Set<Any>) = (a intersect b).size.toDouble() / (a union b).size.coerceAtLeast(1)
        val near = (1..minOf(many, 120)).map { s -> all[s - 1] to makeBeat(BeatRecipe(style, s, variant = 1, length = BeatLength.Full, engine = engine), kits::kit) }
        var rub = 0; var sung = 0; var fit = 0; var low = 0
        for (b in all) { val c = (b.at(3) + b.at(6)).flatMap { it.notes }; for (n in b.at(4).flatMap { it.notes }) if (n.length >= 400) { sung++; if (c.any { x -> x.tick < n.tick + 240 && x.end > n.tick + 60 && (x.pitch - n.pitch).mod(12) in listOf(1, 11) }) rub++ }
            val kick = drums(b).filter { it.first == 0 }.map { it.second }.toSet(); for (n in b.at(2).flatMap { it.notes }) { low++; if ((n.tick + 90) / 240 % 64 in kick) fit++ } }
        val parts = all.map { b -> b.song.patterns.size.toDouble() }.average()
        println("$style ${if (engine == 1) "old" else "new"}: %.2f ms; tunes ${all.map { it.print }.toSet().size} of $many; chord loops ${all.map { it.chords }.toSet().size}; two seeds share %.0f%% of a hook's drums, a variation keeps %.0f%%; long notes that rub %.1f%%; bass on the kick %.0f%%; %.0f patterns a song".format(
            ms, 100 * (0 until many - 1).map { like(drums(all[it]), drums(all[it + 1])) }.average(), 100 * near.map { like(drums(it.first), drums(it.second)) }.average(), 100.0 * rub / sung.coerceAtLeast(1), 100.0 * fit / low.coerceAtLeast(1), parts))
    }
}

/** The level of each sound in the app's fifteen bands, in dB under its loudness, for a note of a second and a half at three heights. */
fun tones(desk: Desk, to: File) {
    val out = StringBuilder("package org.paw.app.model\n\n/** Made by tools/beat_maker (tones), from the app's own engine: loudness, then fifteen bands, at three heights. Not by hand. */\ninternal const val MEASURED_TONES = \"\"\"\n")
    // And the two guitars as they are heard, which is through an amp.
    for (row in STARTER_ORDER + listOf("Electric guitar$AMPED", "Palm mute$AMPED")) {
        val name = row.removeSuffix(AMPED); val fx = if (row == name) emptyList() else BeatStyle.Rock.genre.seats.first { it.name == "Guitar left" }.chain(120)
        val at = listOf(43, 60, 76).map { p ->
            val song = Song(name = "t", tempoBpm = 120f, patterns = listOf(Pattern(1, "t", 1, 1, notes = listOf(Note(0, 2880, p, 100)))),
                tracks = listOf(Track(id = 1, name = "t", kind = TRACK_INSTRUMENT, sound = soundOf(name), effects = fx, clips = listOf(Clip(1, "", 0, 96000, 0, pattern = 1)))))
            runCatching { desk.tone(song) }.getOrNull()?.let { t -> t.bandDb.map { (t.lufs - it).let { d -> Math.round(d) } } to Math.round(t.lufs) }
        }
        println("$row: " + at.joinToString(" | ") { it?.let { (b, l) -> "$l: ${b.joinToString(" ")}" } ?: "silent" })
        out.append(row).append('=').append(at.joinToString("") { x -> x!!.let { (b, l) -> (listOf(-l) + b).joinToString("") { d -> (40 + d.coerceIn(0, 80)).toChar().toString() } } }).append('\n')
    }
    to.writeText(out.append("\"\"\"\n").toString())
}

/** What thousands of seeds have in common, where nobody has to listen. */
fun stats(kits: KitStore, many: Int) {
    for (style in BeatStyle.entries) {
        val t0 = System.nanoTime()
        val all = (1..many).map { makeBeat(BeatRecipe(style, it), kits::kit) }
        val ms = (System.nanoTime() - t0) / 1e6 / many
        fun drums(b: MadeBeat) = b.song.patterns.first { it.name.startsWith("Hook") }.hits.map { it.sample to it.tick / 240 }.toSet()
        fun kick(b: MadeBeat) = b.song.patterns.first { it.name.startsWith("Hook") }.hits.filter { it.sample == 1 }.map { it.tick / 240 }
        fun like(a: Set<Any>, b: Set<Any>) = (a intersect b).size.toDouble() / (a union b).size
        fun notes(b: MadeBeat) = b.song.patterns.first { it.name == "Melody" }.notes.map { it.tick / 240 to it.pitch }.toSet()
        val pairs = (0 until many - 1).map { all[it] to all[it + 1] }
        val near = (1..minOf(many, 300)).map { s -> all[s - 1] to makeBeat(BeatRecipe(style, s, variant = 1), kits::kit) }
        // Melody notes that rub: a semitone from a chord note, for an eighth or longer.
        var rub = 0; var sung = 0
        for (b in all) {
            val chords = b.song.patterns.first { it.name == "Chords" }.notes
            for (n in b.song.patterns.first { it.name == "Melody" }.notes) { if (n.length < 400) continue; sung++; if (chords.any { c -> c.tick < n.tick + 240 && c.end > n.tick + 60 && (c.pitch - n.pitch).mod(12) in listOf(1, 11) }) rub++ }
        }
        println("$style: ${"%.2f".format(ms)} ms each; different kick lines ${all.map(::kick).toSet().size}, chord loops ${all.map { it.chords.split(' ').size to it.song.patterns.first { p -> p.name == "Chords" }.notes.map { n -> n.pitch % 12 } }.toSet().size}, tunes ${all.map { it.print }.toSet().size} of $many; " +
            "two seeds share ${"%.0f".format(100 * pairs.map { like(drums(it.first), drums(it.second)) }.average())}% of drums and ${"%.0f".format(100 * pairs.map { like(notes(it.first), notes(it.second)) }.average())}% of notes; " +
            "a variant keeps ${"%.0f".format(100 * near.map { like(drums(it.first), drums(it.second)) }.average())}% and ${"%.0f".format(100 * near.map { like(notes(it.first), notes(it.second)) }.average())}%; long notes that rub ${"%.1f".format(100.0 * rub / sung)}%; same again: ${all.take(200).all { makeBeat(it.recipe, kits::kit).song.patterns == it.song.patterns }}")
    }
}

/** What can be said of a beat without an ear: where to begin listening. */
fun scout(kits: KitStore, style: BeatStyle, many: Int) {
    println("seed\tkey\tbpm\tchords\tsounds\trub\ttune\trange\tair\trepeat\tkicks\tslides\tsection")
    for (seed in 1..many) {
        val b = makeBeat(BeatRecipe(style, seed, length = BeatLength.Full), kits::kit); val s = b.song
        fun of(name: String) = s.patterns.firstOrNull { it.name == name }?.notes.orEmpty()
        val tune = of("Melody"); val chords = of("Chords"); val low = of("Bass"); val on = tune.map { it.tick / 240 }.distinct()
        val rub = tune.count { n -> n.length >= 400 && chords.any { c -> c.tick < n.tick + 240 && c.end > n.tick + 60 && (c.pitch - n.pitch).mod(12) in listOf(1, 11) } }
        val holes = (listOf(0) + on + 128).zipWithNext { a, c -> c - a }.filter { it >= 6 }.sum()
        val first = tune.filter { it.tick < 32 * 240 }.map { it.tick / 240 }; val again = tune.filter { it.tick in 64 * 240 until 96 * 240 }.map { it.tick / 240 - 64 }
        val kick = s.patterns.first { it.track == 1 && it.name.startsWith("Hook") }.hits.count { it.sample == 1 }
        println(listOf(seed, b.key, s.tempoBpm.toInt(), b.chords, s.tracks.drop(1).joinToString(", ") { it.name }, rub, on.size, if (tune.isEmpty()) 0 else tune.maxOf { it.pitch } - tune.minOf { it.pitch }, holes, (first intersect again.toSet()).size * 100 / (first union again).size.coerceAtLeast(1), kick,
            low.sortedBy { it.tick }.zipWithNext().count { (a, c) -> c.tick < a.end }, b.sections.joinToString(" ") { "${it.name[0]}${it.bars}" }).joinToString("\t"))
    }
}
