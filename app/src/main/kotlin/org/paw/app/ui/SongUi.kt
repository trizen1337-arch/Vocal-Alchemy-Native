package org.paw.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.paw.app.model.SnapGrid

// What the song screen is showing: one mode, and at most one panel over it.
// Everything a musician does inside a song happens here, so the transport,
// the playhead and the meters never leave the screen.

enum class SongMode { Tracks, Mix, Beats }

enum class InspectorTab { Track, Tune, Fx, Automation, Routing }

/** What Beats mode shows of a beat track: its grid, its pads, or one pad's sound. */
enum class BeatsTab { Steps, Pads, Sound }

sealed interface SongPanel {
    /** A track's level, input and effects; [focusInput] scrolls to the input list. */
    data class Inspector(
        val trackId: Int,
        val tab: InspectorTab = InspectorTab.Track,
        val focusInput: Boolean = false,
        /** Opens "Say it" with these words in it. */
        val say: String? = null,
    ) : SongPanel

    /** Every recording in the song, with import. */
    data object Takes : SongPanel

    /** Read or edit song lyrics while the transport remains available. */
    data object Lyrics : SongPanel

    /** The song's own settings on one page: tempo, count-in, input, timing. */
    data object Setup : SongPanel

    /** Tempo, meter, count-in and click. */
    data object Tempo : SongPanel

    /** Input device, output route, latency and the phone mic boost. */
    data object Io : SongPanel

    /** Turns the selected audio clip into a sample on a beat track. [pieces]: it was cut up, and all of its pieces are
     *  wanted, on free pads (false) or over the ones that are there (true). */
    data class SampleToKit(val trackId: Int, val clipId: Int, val pieces: Boolean? = null) : SongPanel

    /** Which sound an instrument track plays, and the SoundFonts they come from. */
    data class Sounds(val trackId: Int) : SongPanel

    /** The drum kits, for a beat track. */
    data class Kits(val trackId: Int) : SongPanel

    /** Every single drum sound, for one pad, or for a new one when it is null. */
    data class PadSounds(val trackId: Int, val padId: Int?) : SongPanel

    /** A pattern's time signature, grouping, length and grid. */
    data class Meter(val patternId: Int) : SongPanel
}

@Stable
class SongUi(initialMode: SongMode = SongMode.Tracks) {
    var mode: SongMode by mutableStateOf(initialMode)
    var panel: SongPanel? by mutableStateOf(null)
    /** Words for a song made together are being written. */
    var writing by mutableStateOf(false)
    var masteringOpen: Boolean by mutableStateOf(false)
    var mixingOpen: Boolean by mutableStateOf(false)

    /** What "Mix for me" is to start with, in words; taken when it opens. */
    var mixWish: String? = null

    /** Barvis's card over the song, and whether he starts by listening. */
    var barvisOpen: Boolean by mutableStateOf(false)
    // Resume only static knowledge. Never retain speech, selections or commands.
    var barvisHelp by mutableStateOf<org.paw.app.barvis.HowTo?>(null)
    var barvisListens: Boolean = false

    /** A track's sheet pulled up over the whole workspace. Lasts, so the next
     *  one opens as tall. */
    var sheetTall: Boolean by mutableStateOf(false)

    /** The window with everything that can be added to the song. */
    var adding: Boolean by mutableStateOf(false)

    /** Asked before the last take makes way for a new one. */
    var askRetake: Boolean by mutableStateOf(false)

    /** The track whose name is being changed over the timeline. */
    var naming: Int? by mutableStateOf(null)

    /** Opens the file picker for tracks and stems; set by the song screen. */
    var pickTracks: () -> Unit = {}

    /** Opens the phone's file picker for the beat; set by the song screen. */
    var pickBeat: () -> Unit = {}

    /** Selection tools, drags and track height on the timeline. */
    val edit = EditState()

    /** Read-mode display state, kept when switching back to Tracks or Mix. */
    var lyricsFontSp: Int by mutableStateOf(22)
    var lyricsScrollPosition: Int = 0

    /** The beat or instrument track Beats mode shows; null until one is chosen. */
    var beatsTrack: Int? by mutableStateOf(null)

    /** The pattern Beats mode edits; null picks the track's first. */
    var beatsPattern: Int? by mutableStateOf(null)

    var beatsTab: BeatsTab by mutableStateOf(BeatsTab.Steps)

    /** An instrument shows its notes instead of its keys. */
    var keysNotes: Boolean by mutableStateOf(false)

    /** Somebody is typing words, with the phone's keyboard in the way. */
    var typing: Boolean by mutableStateOf(false)

    /** The pad whose sound is on the screen: the last one touched. */
    var beatsPad: Int? by mutableStateOf(null)

    /** What clip edits, loop edges and placement snap to. */
    var snap: SnapGrid by mutableStateOf(SnapGrid.Beat)

    /** The clock and ruler read bars.beats, or minutes and seconds. */
    var clockAsTime: Boolean by mutableStateOf(false)

    fun open(p: SongPanel) {
        panel = p
    }

    fun close() {
        panel = null
    }

    /** A new instrument, with every kind of sound there is to choose from. */
    fun addInstrument(controller: org.paw.app.SongController) {
        openBeats(controller.addInstrumentTrack())
        beatsPattern = null
        open(SongPanel.Sounds(beatsTrack!!))
    }

    /** Beats mode on [trackId] (or the last one shown), optionally on a pattern. */
    fun openBeats(trackId: Int?, patternId: Int? = null) {
        if (trackId != null) beatsTrack = trackId
        if (patternId != null) beatsPattern = patternId
        panel = null
        mode = SongMode.Beats
    }
}
