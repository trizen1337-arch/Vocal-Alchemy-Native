package org.paw.app.barvis

/**
 * Hears what is spoken and writes it down, for as long as the button is lit.
 * It never listens by itself. The microphone belongs to the studio, so [listen]
 * is only for where nothing is being recorded.
 */
interface Ears {
    /** Whether this device can do it at all; without it there is no button. */
    val here: Boolean
    val alternatives: List<String> get() = emptyList()
    var language: String
        get() = "en-US"
        set(_) {}
    /** Said beside the button when the sound leaves the device for it. */
    val note: String?
    /** [part] is what was heard so far, [done] the whole line, [trouble] why there is none. One of the two last comes exactly once. */
    fun listen(part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit)
    /** Takes what was heard up to now as the line. */
    fun enough()
    /** Lets go of the microphone and says nothing more. */
    fun stop()
}
