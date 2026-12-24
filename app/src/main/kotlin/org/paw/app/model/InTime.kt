package org.paw.app.model

const val DELAY_ID = "builtin:paw_delay"

/** Lengths an echo can have in the song's own time, in quarter notes. */
enum class NoteLength(val title: String, val quarters: Float) {
    ThirtySecond("1/32", 0.125f), Sixteenth("1/16", 0.25f), EighthTriplet("1/8T", 1f / 3f),
    DottedSixteenth("1/16.", 0.375f), Eighth("1/8", 0.5f), QuarterTriplet("1/4T", 2f / 3f),
    DottedEighth("1/8.", 0.75f), Quarter("1/4", 1f), DottedQuarter("1/4.", 1.5f), Half("1/2", 2f);

    /** In ms at [bpm]. One too long for the echo is halved until it fits,
     *  which keeps it on the beat. */
    fun ms(bpm: Float): Float {
        var ms = 60_000f / bpm * quarters
        while (ms > MAX_ECHO_MS) ms /= 2f
        return ms.coerceAtLeast(MIN_ECHO_MS)
    }

    companion object {
        const val MIN_ECHO_MS = 20f
        const val MAX_ECHO_MS = 2000f
        fun nearest(ms: Float, bpm: Float) = entries.minBy { kotlin.math.abs(kotlin.math.ln(it.ms(bpm) / ms.coerceAtLeast(1f))) }
    }
}

/** The echo's time worked out for [bpm]. The ms stay the setting the engine
 *  plays, so a version of the app that doesn't know notes plays it too. */
fun Effect.inTime(bpm: Float): Effect =
    if (note == null || values.isEmpty()) this else copy(values = listOf(note.ms(bpm)) + values.drop(1))

fun Rack.inTime(bpm: Float): Rack = if (base.none { it.note != null }) this else copy(base = base.map { it.inTime(bpm) })

fun Track.inTime(bpm: Float): Track =
    if (effects.none { it.note != null } && rack?.base.orEmpty().none { it.note != null }) this
    else copy(effects = effects.map { it.inTime(bpm) }, rack = rack?.inTime(bpm))

/** Every echo that goes by notes, at the song's tempo. */
fun Song.inTime(): Song = copy(tracks = tracks.map { it.inTime(tempoBpm) }, master = master.inTime(tempoBpm))
