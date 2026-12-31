package org.paw.app.model

import android.content.Context
import java.io.File
import java.io.IOException
import org.json.JSONArray

// The drum kits that come with the app. A pad names its sound by where it is,
// "kit/trap-1/00.wav": nothing is copied into the song. What a kit was called
// when a song took it stays what it is; a better one gets another number.

const val KIT_PREFIX = "kit/"
const val FIRST_KIT = "trap-1"

/** The sixteen places of every kit, in order, and how a sound in each is played. */
enum class Place(val title: String, val group: Int = 0, val cutsItself: Boolean = false) {
    Kick("Kick"), Snare("Snare"), Clap("Clap"), Hat("Hat", group = 1),
    Kick2("Kick 2"), Snare2("Snare 2"), Rim("Rim"), OpenHat("Open hat", group = 1),
    Low("808", cutsItself = true), Tom("Tom"), Perc("Perc"), Hat2("Hat 2", group = 1),
    Shaker("Shaker"), Snap("Snap"), Crash("Crash", cutsItself = true), Fx("FX", cutsItself = true),
}

/** @param sounds what the places are called in this kit
 *  @param frames how long each of them is */
data class Kit(val id: String, val name: String, val sounds: List<String>, val frames: List<Long>) {
    /** A word on what it is for. */
    val line: String get() = when (id) {
        HUMAN_BODY_KIT -> "Real claps, snaps, stomps and body taps"
        BEATBOX_KIT -> "Vocal kicks, snares and hats · AVP (CC BY 4.0)"
        "boom-bap-2" -> "Real drums, through an old sampler"
        "trap-2" -> "Real claps and snares on heavy kicks, dark"
        "drill-2" -> "Dry and tight, room for a sliding 808"
        "lofi-2" -> "Real drums, soft and far away"
        else -> when (id.substringBeforeLast('-')) {
            "trap" -> "Hard kicks, crisp hats, a long 808"
            "boom-bap" -> "Dusty and loud, like an old sampler"
            "drill" -> "Sharp and tight, with a dirty 808"
            "lofi" -> "Soft, dark and worn"
            "analog" -> "The sound of early drum machines"
            "club" -> "Big and clean, four to the floor"
            "live" -> "A drummer in a room"
            "studio" -> "Real drums, close and clean"
            "heavy" -> "Real drums, hard and tight, for loud guitars"
            "hands" -> "Congas, bongos, shakers and blocks"
            "rnb" -> "Round kick, snaps and claps, chimes"
            else -> ""
        }
    }

    fun take(place: Int): String = "$KIT_PREFIX$id/%02d.wav".format(place)

    /** The pad a sound of this kit makes in [place]. */
    fun pad(id: Int, place: Int): Sample = Place.entries[place].let {
        Sample(id, sounds[place], take(place), 0, frames[place], group = it.group, cutsItself = it.cutsItself, place = place)
    }
}

/** The tick of this pattern a finger meant that landed [frame] frames into it:
 *  the nearest step when it is [tidy], the last one before the start being the
 *  start of the next round. */
fun Pattern.tapTick(frame: Long, framesPerTick: Double, tidy: Boolean): Int {
    val tick = Math.round(frame / framesPerTick).toInt()
    return if (tidy) stepOf(tick.coerceAtLeast(0)) * ticksPerStep else tick.mod(lengthTicks)
}

class KitStore(private val context: Context) {
    private val dir = File(context.filesDir, "kits")

    val kits: List<Kit> by lazy {
        val a = JSONArray(context.assets.open("kits/index.json").use { it.readBytes().decodeToString() })
        (0 until a.length()).map { i ->
            val k = a.getJSONObject(i)
            Kit(
                k.getString("id"), k.getString("name"),
                k.getJSONArray("sounds").let { s -> List(s.length()) { s.getString(it) } },
                k.getJSONArray("frames").let { f -> List(f.length()) { f.getLong(it) } },
            )
        }
    }

    fun kit(id: String): Kit? = kits.find { it.id == id }

    /** The file of a sound, which the engine can open. Out of the app and onto
     *  the phone the first time it is asked for: keep it off the main thread. */
    fun file(take: String): File {
        val name = take.removePrefix(KIT_PREFIX)
        val file = File(dir, name)
        if (!file.exists() && !name.contains("..")) synchronized(this) {
            if (!file.exists()) runCatching {
                file.parentFile?.mkdirs()
                val part = File(file.path + ".part")
                context.assets.open("kits/$name").use { from -> part.outputStream().use { from.copyTo(it) } }
                if (!part.renameTo(file)) throw IOException("No room for the drum sounds")
            }
        }
        return file
    }
}
