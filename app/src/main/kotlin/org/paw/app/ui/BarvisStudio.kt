package org.paw.app.ui

import kotlin.math.pow
import kotlin.math.roundToInt
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Next
import org.paw.app.barvis.Step
import org.paw.app.model.MixRole
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track
import org.paw.app.model.readWish
import org.paw.app.model.roleNamed
import org.paw.app.model.shownEffects

// What Barvis does inside a song: the same calls the buttons make, so the
// same one step of Undo, and the same refusals. Nothing here deletes.

/** How far one "up" or "down" goes, in dB. */
private const val NUDGE_DB = 3f

/** Something is being recorded, a voice or notes. */
internal val SongController.taking: Boolean get() = status.recording || status.recPending || startingRecord || recordingNotes != null

/** Does [step] in the open song. */
internal fun SongController.barvis(step: Step, ui: SongUi, exportMenu: () -> Unit, pickExport: Boolean = true): Done {
    // While a take runs, it is the only thing that matters.
    if (taking && step.act != Act.Stop) return Done.Not("You're recording. Say stop, or tap the red button first")
    fun panel(p: SongPanel): Done { ui.open(p); return Done.Yes() }
    fun mode(m: SongMode): Done { ui.close(); ui.mode = m; return Done.Yes() }
    val voice = song.tracks.find { it.id == selectedTrack && it.kind == TRACK_AUDIO && !it.backing } ?: song.tracks.find { it.kind == TRACK_AUDIO && !it.backing }
    val on = step.slot != "off"
    return when (step.act) {
        Act.Tracks -> mode(SongMode.Tracks)
        Act.Mixer -> mode(SongMode.Mix)
        Act.Pads -> { ui.openBeats(song.tracks.find { it.kind == TRACK_BEAT }?.id); ui.beatsTab = BeatsTab.Pads; Done.Yes() }
        Act.Keys -> song.tracks.find { it.kind == TRACK_INSTRUMENT }.let { t -> if (t != null) ui.openBeats(t.id) else ui.addInstrument(this); Done.Yes() }
        Act.Lyrics -> panel(SongPanel.Lyrics)
        Act.SongSettings -> panel(SongPanel.Setup)
        Act.Input -> panel(SongPanel.Io)
        Act.Takes -> panel(SongPanel.Takes)
        Act.Effects -> trackPanel(ui, voice, InspectorTab.Fx)
        Act.Tune -> trackPanel(ui, voice, InspectorTab.Tune)
        // What was said beside "mix it" goes along, and the page shows what it made of it.
        Act.MixForMe -> { ui.close(); ui.mixWish = wishIn(step.slot); ui.mixingOpen = true; Done.Yes() }
        Act.Mastering -> { ui.close(); ui.masteringOpen = true; Done.Yes() }
        Act.AddBeat -> { ui.close(); ui.pickBeat(); Done.Yes() }
        Act.Export -> if (song.endFrame == 0L) Done.Not("There's nothing in this song to save yet") else if (pickExport) { exportMenu(); Done.Yes() } else Done.Not("Tap the share button at the top and pick a format")

        Act.Record -> { if (ui.mode == SongMode.Beats || song.track(selectedTrack ?: 0)?.kind == TRACK_BEAT) voice?.let { selectTrack(this, ui, it.id) }; mode(SongMode.Tracks); toggleRecord(); Done.Yes() }
        Act.Stop -> { if (taking) toggleRecord() else stopAll(); Done.Yes() }
        Act.Play -> { if (status.transport == TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Pause -> { if (status.transport != TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Restart -> { seek(0); Done.Yes("Back at the start") }
        Act.Undo -> if (canUndo) { undo(); Done.Yes("Taken back. Redo is beside it") } else Done.Not("There's nothing to take back")
        Act.Redo -> if (canRedo) { redo(); Done.Yes("It's back") } else Done.Not("There's nothing to bring back")
        Act.Retake -> if (canRetake) { retake(); Done.Yes() } else Done.Not("There's no take to do over yet")
        Act.Loop -> { if (on != song.loopEnabled || song.loopEnd <= song.loopStart) toggleLoop(this); Done.Yes(if (song.loopEnabled) "Loop is on" else "Loop is off") }
        Act.Click -> { setClick(on); Done.Yes(if (on) "Click is on" else "Click is off") }
        Act.Monitor -> if (voice == null) Done.Not(NO_VOICE) else { setMonitor(voice.id, on); Done.Yes(if (on) "You hear yourself now. Use wired headphones" else "You don't hear yourself any more") }

        Act.SetTempo -> {
            val now = song.tempoBpm
            val bpm = when (step.slot) { "faster" -> now + 5; "slower" -> now - 5; else -> step.slot.toFloatOrNull() }
            if (bpm == null) panel(SongPanel.Tempo) else { setTempo(bpm.coerceIn(30f, 300f)); Done.Yes("${song.tempoBpm.roundToInt()} BPM") }
        }
        Act.CountIn -> {
            val bars = if (on) step.slot.toFloatOrNull()?.toInt() ?: 1 else 0
            setCountIn(bars.coerceIn(0, 2))
            Done.Yes(if (bars == 0) "No count before recording" else if (bars == 1) "One bar before recording" else "Two bars before recording")
        }
        Act.Mute -> change(step.slot.removeSuffix(" on")) { t -> t.copy(mute = !step.slot.endsWith(" on")) }?.let { Done.Yes("${it.said()} ${if (step.slot.endsWith(" on")) "is back on" else "is muted"}. Undo takes it back") } ?: noSuch(step.slot)
        Act.Solo -> change(step.slot) { it.copy(solo = true) }?.let { Done.Yes("Only ${it.said()} now. Undo takes it back") } ?: noSuch(step.slot)
        Act.Volume -> {
            val up = !step.slot.endsWith("down")
            val by = 10f.pow((if (up) NUDGE_DB else -NUDGE_DB) / 20f)
            change(step.slot.removeSuffix(" up").removeSuffix(" down")) { it.copy(gain = (it.gain * by).coerceIn(0f, 4f)) }?.let { Done.Yes("${it.said()} ${if (up) "up" else "down"} 3 dB. Undo takes it back") } ?: run { mode(SongMode.Mix); noSuch(step.slot) }
        }
        Act.Autotune -> if (voice == null) Done.Not(NO_VOICE) else { switchTune(voice.id, on); trackPanel(ui, voice, InspectorTab.Tune) }
        Act.SaySound -> {
            val said = readSound(step.slot)
            when {
                voice == null -> Done.Not(NO_VOICE)
                // Somebody's own effects aren't thrown out on a word: Say it opens with the words in it, and the tap is theirs.
                voice.shownEffects.isNotEmpty() || said.effects.isEmpty() && said.faderDb == 0f -> { selectTrack(this, ui, voice.id); ui.open(SongPanel.Inspector(voice.id, InspectorTab.Fx, say = step.slot)); Done.Yes() }
                else -> { applySaid(voice.id, said, step.slot); trackPanel(ui, voice, InspectorTab.Fx); Done.Yes("“${said.name}” is on ${voice.name}. Undo takes it back") }
            }
        }
        Act.AddDrums -> { ui.openBeats(addBeatTrack()); Done.Yes() }
        Act.AddInstrument -> { ui.addInstrument(this); Done.Yes() }
        Act.AddTrack -> { addTrack(); selectTrack(this, ui, song.tracks.last().id); mode(SongMode.Tracks); Done.Yes("${song.tracks.last().name} is there, and Record goes to it") }
        Act.DeleteTake -> { ui.open(SongPanel.Takes); Done.Yes("Deleting is yours to do. It stays for 7 days") }

        Act.WhatNow -> Done.Yes(whatNext()?.why)

        // Everything else is outside a song: whoever holds the screen leaves it first.
        Act.Feed, Act.Studio, Act.Discover, Act.Me, Act.Search, Act.Person, Act.Followers, Act.MyStats, Act.Charts, Act.CrewClash, Act.Battles, Act.Contests, Act.Beats, Act.BeatDay, Act.Crews, Act.Chats, Act.Chat, Act.Activity, Act.Judge,
        Act.Feedback, Act.Career, Act.Radio, Act.Featured, Act.Playlists, Act.Collabs, Act.EditProfile, Act.Settings, Act.StudioSettings, Act.Membership, Act.Security, Act.Blocked, Act.ReportProblem, Act.CreditsPage, Act.NewSong, Act.Write, Act.MakeBeat,
        Act.PostSong, Act.PostPhoto, Act.ShareBeat, Act.StartBattle, Act.NewCollab, Act.NewCrew, Act.NewRoom, Act.OpenSong, Act.MusicPlay, Act.MusicPause, Act.MusicNext, Act.SendToHot, Act.DeleteSong, Act.DeleteAccount, Act.SignOut, Act.SendMessage, Act.Follow, Act.Block, Act.DeletePost -> Done.Elsewhere
    }
}

/** What is left of "mix it, but keep the voice up" for the page to read; nothing when that was all of it. */
private fun wishIn(line: String): String? {
    val rest = line.replace(Regex("(?i)\\b(hey |yo )?barvis\\b,?"), " ").replace(Regex("(?i)\\b(can you |could you |please |go ahead and )*(auto ?)?(mix|balance|blend)(ing)?( ?down)?\\b( (it|this|that|my|the|song|track|everything|for|me|us|please|plz|down|up))*"), " ").replace(Regex("(?i)^[\\s,.;]*(but|and|so|with|then)?\\b"), "").trim(' ', ',', '.', ';')
    return rest.takeIf { it.isNotEmpty() && readWish(it).heard.isNotEmpty() }
}

/** The next thing worth doing in this song, from what is in it: a beat, a voice, a mix, a master, and out. */
internal fun SongController.whatNext(): Next? {
    fun one(a: Act) = listOf(Step(a))
    val voices = song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing }
    val sung = voices.any { t -> t.clips.isNotEmpty() }
    val beat = song.tracks.any { t -> t.clips.isNotEmpty() && (t.backing || t.kind == TRACK_BEAT || t.kind == TRACK_INSTRUMENT) }
    return when {
        !sung && !beat -> Next("This song is empty. Start with something to rap on, or with your voice.", "Add a beat" to one(Act.AddBeat), "Make drums" to one(Act.AddDrums), "Record" to one(Act.Record))
        !sung -> if (song.lyrics.isBlank()) Next("The beat is in. Your turn: write it down first, or go straight in.", "Record" to one(Act.Record), "Write the lyrics" to one(Act.Lyrics)) else Next("Beat and words are there. Now your voice.", "Record" to one(Act.Record))
        !beat -> Next("Your voice is in, with nothing under it yet.", "Add a beat" to one(Act.AddBeat), "Make drums" to one(Act.AddDrums))
        // "Mix for me" writes down who is who; without that nobody has mixed it with Barvis's help. By hand counts as well.
        song.tracks.none { it.part != null } && song.tracks.all { it.gain == 1f || it.gain == 0.8f || it.gain == 0.7f } -> Next("Beat and voice are in. Next the levels, so that every word comes through.", "Mix for me" to one(Act.MixForMe), "Another take" to one(Act.AddTrack))
        song.master.mastering == null -> Next("It's mixed. Mastering makes it loud and even, like a released song.", "Mastering" to one(Act.Mastering))
        else -> Next("It's mixed and mastered. Save it, then put it out.", "Save the song" to one(Act.Export), "Post it" to one(Act.PostSong))
    }
}

/** The same with no song open: go on with the [newest], or begin. */
fun nextOutside(newest: String?): Next = if (newest == null) Next("Nothing in your studio yet. Have a beat made for you, or record straight away.", "Make a beat" to listOf(Step(Act.MakeBeat)), "Record" to listOf(Step(Act.NewSong)))
    else Next("You were working on “$newest”. Go on there, or hear what others made and judge it.", "Open “$newest”" to listOf(Step(Act.OpenSong)), "Judge new music" to listOf(Step(Act.Judge)))

private const val NO_VOICE = "This song has no voice track yet. Add one with + Audio"

private fun SongController.trackPanel(ui: SongUi, track: Track?, tab: InspectorTab): Done {
    if (track == null) return Done.Not(NO_VOICE)
    selectTrack(this, ui, track.id)
    ui.open(SongPanel.Inspector(track.id, tab))
    return Done.Yes()
}

/** The tracks somebody means by [word]: by name, by number, or by what they are in the song. */
private fun SongController.meant(word: String): List<Track> {
    val w = word.trim().lowercase()
    if (w.isEmpty()) return listOfNotNull(song.track(selectedTrack ?: 0))
    song.tracks.filter { it.name.equals(w, ignoreCase = true) }.takeIf { it.isNotEmpty() }?.let { return it }
    val role = if (w == "me") MixRole.Lead else roleNamed(w) ?: return emptyList()
    fun roleOf(t: Track) = t.part ?: roleNamed(t.name) ?: if (t.backing) MixRole.Beat else if (t.kind == TRACK_BEAT) MixRole.Drums else if (t.kind == TRACK_AUDIO) MixRole.Lead else MixRole.Melody
    val same = song.tracks.filter { roleOf(it) == role }
    // "The beat" is everything that isn't a voice, when it came in parts.
    return same.ifEmpty { if (role == MixRole.Beat) song.tracks.filter { !roleOf(it).voice } else if (role == MixRole.Drums) song.tracks.filter { roleOf(it) in setOf(MixRole.Kick, MixRole.Snare, MixRole.Hats) } else emptyList() }
}

/** One step of Undo, however many tracks it is. Null when the song has no such track. */
private fun SongController.change(word: String, to: (Track) -> Track): List<Track>? {
    val all = meant(word).ifEmpty { return null }
    beginGesture()
    for (t in all) updateTrack(t.id, undoable = false, transform = to)
    return all
}

private fun List<Track>.said(): String = if (size == 1) first().name else "$size tracks"
private fun noSuch(word: String): Done = Done.Not(if (word.isBlank()) "Tell me which track" else "I don't see a track for “${word.removeSuffix(" up").removeSuffix(" down").removeSuffix(" on")}” in this song")
