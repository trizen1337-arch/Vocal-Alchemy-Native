package org.paw.app.model

// What a beat of engine 2 is told, and what holds still while the rest is rolled
// again. docs/beat-maker-v2.md is the contract. Everything here is whole numbers
// and names; a recipe goes into one line of text and comes back the same.

/** How it feels. It leans on register, density and sounds first, and on the scale only a little. */
enum class BeatMood(val title: String, val line: String) {
    Plain("As it comes", "What the style does by itself"), Dark("Dark", "Low, close, few high notes"), Warm("Warm", "Round sounds, the middle of the keys"),
    Bright("Bright", "Higher, open, lighter drums"), Tense("Tense", "Repeats, close steps, less rest"), Dreamy("Dreamy", "Long notes, wide chords, air"), Hard("Hard", "Louder drums, short notes"),
}

/** The notes a beat keeps to. [chords] is the row of seven that chords are stacked from, where [steps] has fewer. */
enum class Scale(val title: String, val steps: List<Int>, val chords: List<Int> = steps, /** The way up and the way down, where they differ. */ val up: List<Int>? = null, val down: List<Int>? = null) {
    Major("Major", listOf(0, 2, 4, 5, 7, 9, 11)), Minor("Minor", listOf(0, 2, 3, 5, 7, 8, 10)), Dorian("Dorian", listOf(0, 2, 3, 5, 7, 9, 10)), Phrygian("Phrygian", listOf(0, 1, 3, 5, 7, 8, 10)),
    Lydian("Lydian", listOf(0, 2, 4, 6, 7, 9, 11)), Mixolydian("Mixolydian", listOf(0, 2, 4, 5, 7, 9, 10)), Harmonic("Harmonic minor", listOf(0, 2, 3, 5, 7, 8, 11)),
    Dominant("Phrygian dominant", listOf(0, 1, 4, 5, 7, 8, 10)), MinorPenta("Minor pentatonic", listOf(0, 3, 5, 7, 10), Minor.steps), MajorPenta("Major pentatonic", listOf(0, 2, 4, 7, 9), Major.steps),
    Blues("Blues", listOf(0, 3, 5, 6, 7, 10), Dorian.steps),
    /** As it is commonly taught in Hindustani music: Sa and Pa are left out on the way up. A sketch of a grammar and not a raga performed. */
    Yaman("Yaman", listOf(0, 2, 4, 6, 7, 9, 11), up = listOf(2, 4, 6, 9, 11), down = listOf(0, 2, 4, 6, 7, 9, 11));

    val minor: Boolean get() = 3 in chords
}

/** Whom the beat makes room for. */
enum class Voice(val title: String) { None("Nobody"), Rap("Rap"), Sung("Singing") }

/** What a second style can give. In the order it gives it. */
enum class Gift(val title: String) { Sounds("sounds"), Tune("tunes"), Harmony("chords"), Percussion("percussion"), Chain("mix") }

/** @param amount 0..100: how many of the [Gift]s come from [with] */
data class Blend(val with: BeatStyle, val amount: Int) { val gifts: Set<Gift> get() = Gift.entries.take((amount.coerceIn(0, 100) * Gift.entries.size + 50) / 100).toSet() }

/**
 * What somebody can turn. Null is "whatever the dice say".
 * @param energy 1..5 @param complexity 1..5
 */
data class Shape(
    val mood: BeatMood = BeatMood.Plain, val energy: Int = 3, val complexity: Int = 3, val bpm: Int? = null, val key: Int? = null, val scale: Scale? = null,
    val blend: Blend? = null, val voice: Voice = Voice.None, val sky: Sky? = null,
)

/** The decisions a beat is made of, each on what it reads (docs/beat-maker-v2.md, 2). New ones go to the end: dice count by place. */
enum class BeatNode(val layer: BeatLayer, private vararg val from: Int) {
    Song(BeatLayer.Song), Form(BeatLayer.Form, 0), Harmony(BeatLayer.Chords, 0, 1), Groove(BeatLayer.Drums, 0, 1), Motif(BeatLayer.Melody, 0, 1, 2),
    Drums(BeatLayer.Drums, 0, 1, 3), Bass(BeatLayer.Bass, 0, 1, 2, 3), Chords(BeatLayer.Chords, 0, 1, 2, 3), Melody(BeatLayer.Melody, 0, 1, 2, 3, 4);

    /** Itself and everything under it. */
    val reads: Set<BeatNode> get() = from.map { entries[it] }.toSet() + this
}

/** The part that somebody hears as this layer. */
val BeatLayer.node: BeatNode get() = when (this) { BeatLayer.Song -> BeatNode.Song; BeatLayer.Form -> BeatNode.Form; BeatLayer.Drums -> BeatNode.Drums; BeatLayer.Bass -> BeatNode.Bass; BeatLayer.Chords -> BeatNode.Chords; BeatLayer.Melody -> BeatNode.Melody }

/** The layers that can be locked and rolled on their own. */
val BEAT_PARTS = listOf(BeatLayer.Drums, BeatLayer.Bass, BeatLayer.Chords, BeatLayer.Melody, BeatLayer.Form)

/** What one node was made with. */
data class Roll(val seed: Int, val variant: Int, val change: Int, val shape: Shape, val length: BeatLength) {
    internal fun dice(style: BeatStyle, node: BeatNode, what: String, big: Boolean = false): Dice {
        var h = scramble(seed + style.ordinal * 7919)
        h = scramble(h xor (node.ordinal + 101) * 104729)
        for (c in "v2.$what") h = scramble(h xor c.code)
        if (variant != 0 && !big && (scramble(h xor variant * 31337) ushr 1) % 100 < change) h = scramble(h + variant * 15485863)
        return Dice(h)
    }
}

fun BeatRecipe.roll(n: BeatNode): Roll = kept[n] ?: Roll(fresh[n.layer] ?: seed, variant, change, shape, length)

/** Everything a lock holds: the locked parts and what they read. */
val BeatRecipe.held: Set<BeatNode> get() = locks.flatMap { it.node.reads }.toSet()

fun BeatRecipe.lock(l: BeatLayer): BeatRecipe = copy(locks = locks + l, kept = kept + l.node.reads.associateWith { roll(it) })

/** Nothing is heard of it: what was held stays until something else is asked for. */
fun BeatRecipe.unlock(l: BeatLayer): BeatRecipe = copy(locks = locks - l)

/** All that isn't held, new. */
fun BeatRecipe.another(seed: Int): BeatRecipe = copy(seed = seed, variant = 0, fresh = emptyMap(), kept = kept.filterKeys { it in held })

/** One part new. Null where it is locked. What has to move with it does, unless it is locked. */
fun BeatRecipe.renewed(l: BeatLayer, seed: Int): BeatRecipe? {
    if (l in locks || l.node in held) return null
    val mine = BeatNode.entries.filter { it.layer == l && it !in held }
    return copy(kept = BeatNode.entries.filter { it !in mine }.associateWith { roll(it) } + mine.associateWith { Roll(seed, 0, change, shape, length) })
}

/** The small decisions of what isn't held, once more. */
fun BeatRecipe.varied(strength: Int = change): BeatRecipe = (BeatNode.entries.maxOf { roll(it).variant } + 1).let { v ->
    copy(variant = v, change = strength, kept = kept.mapValues { (n, r) -> if (n in held) r else r.copy(variant = v, change = strength) })
}

/** What a change can't have without touching something locked. */
data class Touches(val locked: Set<BeatLayer>, val recipe: BeatRecipe)

/**
 * Another shape or length. What isn't held follows it. If it is something that a held part stands on (tempo, key, scale, blend, length,
 * sky), nothing is changed and [Touches] says which parts it would reach, with the recipe that does it after a yes.
 */
fun BeatRecipe.shaped(to: Shape, long: BeatLength = length): Pair<BeatRecipe, Touches?> {
    val easy = copy(shape = to, length = long, kept = kept.mapValues { (n, r) -> if (n in held) r else r.copy(shape = to, length = long) })
    if (locks.isEmpty()) return easy to null
    fun Shape.ground() = listOf(bpm, key, scale, blend, sky)
    return if (to.ground() == shape.ground() && long == length) easy to null
    else this to Touches(locks, copy(shape = to, length = long, kept = kept.mapValues { (_, r) -> r.copy(shape = r.shape.copy(bpm = to.bpm, key = to.key, scale = to.scale, blend = to.blend, sky = to.sky), length = long) }))
}

// ---- as a line of text ----

private const val HEAD = "deivox-beat"

private fun Shape.words(): String = listOf(mood.name, energy, complexity, bpm ?: "-", key ?: "-", scale?.name ?: "-", blend?.let { "${it.with.name}~${it.amount}" } ?: "-", voice.name, sky?.let { "${it.recipe.name}~${it.influence}" } ?: "-").joinToString(",")
private fun shapeOf(s: String): Shape = s.split(',').let { p ->
    require(p.size == 9) { "shape" }
    fun two(x: String) = x.split('~').let { it[0] to it[1].toInt().coerceIn(0, 100) }
    Shape(BeatMood.valueOf(p[0]), p[1].toInt().coerceIn(1, 5), p[2].toInt().coerceIn(1, 5), p[3].toIntOrNull()?.coerceIn(40, 240), p[4].toIntOrNull()?.mod(12), if (p[5] == "-") null else Scale.valueOf(p[5]),
        if (p[6] == "-") null else two(p[6]).let { Blend(BeatStyle.valueOf(it.first), it.second) }, Voice.valueOf(p[7]), if (p[8] == "-") null else two(p[8]).let { Sky(SkyRecipe.valueOf(it.first), it.second) })
}
private fun Roll.words() = "$seed,$variant,$change,${length.name},${shape.words()}"
private fun rollOf(s: String): Roll = s.split(',', limit = 5).let { Roll(it[0].toInt(), it[1].toInt(), it[2].toInt().coerceIn(0, 100), shapeOf(it[4]), BeatLength.valueOf(it[3])) }

/** One line that is the whole beat, for this engine and every later one. */
fun BeatRecipe.toText(): String = buildList {
    add("$HEAD $engine"); add("style=${style.name}"); add("base=${Roll(seed, variant, change, shape, length).words()}")
    if (engine == 1) { bpm?.let { add("bpm=$it") }; key?.let { add("key=$it") }; if (!drummer) add("machine=1") }
    for ((l, n) in fresh.entries.sortedBy { it.key.ordinal }) add("new.${l.name}=$n")
    for ((n, r) in kept.entries.sortedBy { it.key.ordinal }) add("keep.${n.name}=${r.words()}")
    if (locks.isNotEmpty()) add("lock=" + locks.sortedBy { it.ordinal }.joinToString(",") { it.name })
    if (drumKit != null) add("kit=$drumKit")
}.joinToString(";")

/** Null for anything that isn't one, or is from an engine this app doesn't have. It never makes a guess: a wrong beat is worse than none. */
fun beatRecipeOf(text: String): BeatRecipe? = try {
    val p = text.trim().split(';'); val engine = p[0].removePrefix("$HEAD ").toInt()
    if (!p[0].startsWith(HEAD) || engine !in 1..2 || text.length > 8000) null else {
        val at = p.drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }
        val base = rollOf(at.getValue("base"))
        val known = at.keys.all { k -> k in listOf("style", "base", "bpm", "key", "machine", "lock", "kit") || k.startsWith("new.") || k.startsWith("keep.") }
        if (!known || (at["kit"] != null && (engine != 2 || !isHumanPercussionKit(at["kit"])))) null else BeatRecipe(BeatStyle.valueOf(at.getValue("style")), base.seed, base.variant, base.change,
            fresh = at.filterKeys { it.startsWith("new.") }.map { (k, v) -> BeatLayer.valueOf(k.drop(4)) to v.toInt() }.toMap(), length = base.length,
            bpm = at["bpm"]?.toInt(), key = at["key"]?.toInt(), drummer = "machine" !in at, engine = engine, shape = base.shape,
            kept = at.filterKeys { it.startsWith("keep.") }.map { (k, v) -> BeatNode.valueOf(k.drop(5)) to rollOf(v) }.toMap(),
            locks = at["lock"]?.split(',')?.map { BeatLayer.valueOf(it) }?.toSet().orEmpty(), drumKit = at["kit"]).takeIf { r -> r.held.all { it in r.kept } }
    }
} catch (e: Exception) { null }
