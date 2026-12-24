package org.paw.app.model

import org.json.JSONObject

/** Audio kept either side of an edited clip, so its edges can still be pulled
 *  out a little afterwards. */
const val RENDER_MARGIN_FRAMES = 2L * SAMPLE_RATE

const val MAX_SEMITONES = 12
const val MIN_STRETCH = 0.5f
const val MAX_STRETCH = 2f

/**
 * How an edited copy of a recording was made. The copy holds [srcLength]
 * frames of [source] from [srcFrom] on, with these changes. Every change
 * starts from the recording again, so ten tries at a pitch cost no quality
 * and "original" is always there to go back to.
 */
data class Render(
    val source: String,
    val srcFrom: Long = 0,
    val srcLength: Long = 0,
    val semitones: Float = 0f,
    /** Length against the original: 2 is twice as long. */
    val stretch: Float = 1f,
    /** Keeps the voice's own character while its pitch moves. */
    val natural: Boolean = false,
    val reversed: Boolean = false,
    val cleaned: Boolean = false,
    /** What the speaker played during the take is taken back out of it. */
    val beatRemoved: Boolean = false,
) {
    val isOriginal: Boolean get() = semitones == 0f && stretch == 1f && !reversed && !cleaned && !beatRemoved

    /** Frames in the copy. */
    val frames: Long get() = Math.round(srcLength * stretch.toDouble())

    /** A stretch of the copy, as [start, length) of the recording. */
    fun toSource(start: Long, length: Long): Pair<Long, Long> {
        val s = if (reversed) frames - start - length else start
        return (srcFrom + Math.round(s / stretch.toDouble())) to Math.round(length / stretch.toDouble())
    }

    /** The other way: where a stretch of the recording is in the copy. */
    fun fromSource(start: Long, length: Long): Pair<Long, Long> {
        val len = Math.round(length * stretch.toDouble()).coerceIn(1, frames)
        val s = Math.round((start - srcFrom) * stretch.toDouble())
        return (if (reversed) frames - s - len else s).coerceIn(0, frames - len) to len
    }

    /** In a few words, for the tool pages. */
    fun describe(): String = listOfNotNull(
        if (semitones != 0f) "%+.0f semitones".format(semitones) else null,
        if (stretch != 1f) "%.0f%% length".format(stretch * 100) else null,
        if (reversed) "reversed" else null,
        if (cleaned) "cleaned" else null,
        if (beatRemoved) "beat removed" else null,
    ).joinToString(", ")
}

internal fun Render.toJson() = JSONObject().apply {
    put("source", source)
    put("from", srcFrom)
    put("length", srcLength)
    if (semitones != 0f) put("semitones", semitones.toDouble())
    if (stretch != 1f) put("stretch", stretch.toDouble())
    if (natural) put("natural", true)
    if (reversed) put("reversed", true)
    if (cleaned) put("cleaned", true)
    if (beatRemoved) put("beatRemoved", true)
}

internal fun renderFromJson(o: JSONObject) = Render(
    source = o.getString("source"),
    srcFrom = o.getLong("from"),
    srcLength = o.getLong("length"),
    semitones = o.optDouble("semitones", 0.0).toFloat(),
    stretch = o.optDouble("stretch", 1.0).toFloat(),
    natural = o.optBoolean("natural", false),
    reversed = o.optBoolean("reversed", false),
    cleaned = o.optBoolean("cleaned", false),
    beatRemoved = o.optBoolean("beatRemoved", false),
)

private val RENDERED = Regex("""(?:import_)?edit-\d{8}-\d{6}-\w+\.wav""")

/** An edited copy, by its file name. */
fun isRenderedTake(rel: String): Boolean = RENDERED.matches(rel.substringAfterLast('/'))
