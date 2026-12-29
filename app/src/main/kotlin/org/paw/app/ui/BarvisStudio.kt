package org.paw.app.ui

import kotlin.math.pow
import kotlin.math.roundToInt
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Next
import org.paw.app.barvis.Step
import org.paw.app.model.ChopMode
import org.paw.app.model.ChopSettings
import org.paw.app.model.cutPieces
import org.paw.app.model.Clip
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
        // With no instrument there are no keys: it does what adding an instrument does, and says so.
        Act.Keys -> song.tracks.find { it.kind == TRACK_INSTRUMENT }.let { t -> if (t != null) { ui.openBeats(t.id); Done.Yes() } else { ui.addInstrument(this); Done.Yes("An instrument is in the song now. Pick its sound, or Undo takes it out") } }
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

        Act.Record -> { if (ui.mode == SongMode.Beats || song.track(selectedTrack ?: 0)?.kind == TRACK_BEAT) voice?.let { selectTrack(this, ui, it.id) }; mode(SongMode.Tracks); toggleRecord(voice = true); Done.Yes() }
        Act.Stop -> { if (taking) toggleRecord() else stopAll(); Done.Yes() }
        Act.Play -> { if (status.transport == TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Pause -> { if (status.transport != TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Restart -> { seek(0); Done.Yes("Back at the start") }
        // They stand on the clip with the buttons under it; what is done to the song is their tap there.
        Act.Chop -> step.slot.split(' ').let { said ->
            val named = said.filterNot { it in setOf("phrases", "silence", "hits", "beat", "out", "takes") }.joinToString(" ")
            showOn(ui, named) { track ->
                val sung = !track.backing && (track.part ?: roleNamed(track.name))?.voice != false
                val mode = when (said.first()) { "phrases" -> ChopMode.Phrases; "silence" -> ChopMode.Silence; "hits" -> ChopMode.Hits; "beat" -> ChopMode.Beat; else -> if (sung) ChopMode.Phrases else ChopMode.Hits }
                ChopSettings(mode, takeOut = "out" in said, under = "takes" in said) to when {
                    "out" in said -> "The dark parts would go. Nothing changes until you tap Take out"
                    mode == ChopMode.Silence -> "The silent parts are darker. Take them out if you like, or leave it as it is"
                    else -> "The lines show where I'd cut. Nothing changes until you tap Chop"
                }
            }
        }
        Act.ToPads -> step.slot.split(' ').let { said ->
            val how = when (said.first()) { "phrases" -> ChopMode.Phrases; "silence" -> ChopMode.Silence; "hits" -> ChopMode.Hits; "beat" -> ChopMode.Beat; else -> null }
            val named = said.filterNot { it in setOf("phrases", "silence", "hits", "beat", "swap") }.joinToString(" ")
            val swap = "swap" in said
            val line = if (swap) "Hear them and choose. The pads marked there get new sounds when you tap Replace" else "Hear them and choose. Nothing goes on a pad until you tap Put on pads"
            // Cut up already and no other way of cutting asked for: those pieces are meant.
            val cut = if (how == null) recordingMeant(named)?.takeIf { (t, clip) -> t.cutPieces(clip.id).size > 1 } else null
            if (cut != null) {
                ui.edit.closeTool()
                mode(SongMode.Tracks)
                selectTrack(this, ui, cut.first.id)
                selectedClip = cut.first.id to cut.second.id
                ui.open(SongPanel.SampleToKit(cut.first.id, cut.second.id, pieces = swap))
                Done.Yes(line)
            } else showOn(ui, named, toPads = swap) { track ->
                val sung = !track.backing && (track.part ?: roleNamed(track.name))?.voice != false
                ChopSettings(how ?: if (sung) ChopMode.Phrases else ChopMode.Hits) to line
            }
        }
        Act.Analyze -> showOn(ui, step.slot) { ChopSettings(ChopMode.Auto) to "This is how the recording goes. The lines stand where it changes or rests" }
        Act.EvenOut -> showOn(ui, step.slot, level = true) { ChopSettings() to "I compare each phrase with the ones around it. Nothing changes until you tap Even out" }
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
        Act.Mute -> (step.slot == "on" || step.slot.endsWith(" on")).let { back -> change(step.slot.but("on")) { t -> t.copy(mute = !back) }?.let { Done.Yes("${it.said()} ${if (back) "is back on" else "is muted"}. Undo takes it back") } } ?: noSuch(step.slot.but("on", "up", "down"))
        Act.Solo -> change(step.slot) { it.copy(solo = true) }?.let { Done.Yes("Only ${it.said()} now. Undo takes it back") } ?: noSuch(step.slot.but("on", "up", "down"))
        Act.Volume -> {
            val up = !step.slot.endsWith("down")
            val by = 10f.pow((if (up) NUDGE_DB else -NUDGE_DB) / 20f)
            change(step.slot.but("up", "down")) { it.copy(gain = (it.gain * by).coerceIn(0f, 4f)) }?.let { Done.Yes("${it.said()} ${if (up) "up" else "down"} 3 dB. Undo takes it back") } ?: run { mode(SongMode.Mix); noSuch(step.slot.but("up", "down")) }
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
        Act.Feedback, Act.Listened, Act.Career, Act.Radio, Act.Featured, Act.Playlists, Act.Collabs, Act.EditProfile, Act.Settings, Act.StudioSettings, Act.Membership, Act.Security, Act.Blocked, Act.ReportProblem, Act.CreditsPage, Act.NewSong, Act.Write, Act.MakeBeat,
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

private const val NO_VOICE = "This song has no voice track yet. Add one with the + under the tracks"

/** Opens the Chop page, or Even out, on the recording that is meant, and says what it shows. */
private fun SongController.showOn(ui: SongUi, word: String, level: Boolean = false, toPads: Boolean? = null, how: (Track) -> Pair<ChopSettings, String>): Done {
    val (track, clip) = recordingMeant(word) ?: return Done.Not(
        if (word.isNotBlank() && meant(word).any { t -> t.clips.any { it.isPattern } }) "Those are played from a pattern, so they are in pieces already. This is for recordings"
        else if (song.tracks.none { t -> t.kind == TRACK_AUDIO && t.clips.isNotEmpty() }) "There's no recording in this song yet" else "Tap the recording you mean, then ask me again",
    )
    val (settings, line) = how(track)
    ui.close()
    ui.mode = SongMode.Tracks
    selectTrack(this, ui, track.id)
    selectedClip = track.id to clip.id
    ui.edit.openChop(clip.id, settings, level, toPads)
    return Done.Yes(line)
}

/** The recording somebody means: the one on the track they named, or the one that is chosen, or on the chosen track, or
 *  a voice; of several there the one under the line, or the longest. Null when it can't be told. */
private fun SongController.recordingMeant(word: String): Pair<Track, Clip>? {
    fun Track.recordings() = if (kind == TRACK_AUDIO) clips.filterNot { it.isPattern } else emptyList()
    fun on(t: Track): Pair<Track, Clip>? {
        val all = t.recordings()
        val at = livePlayhead()
        return (all.lastOrNull { at >= it.start && at < it.end } ?: all.maxByOrNull { it.length })?.let { t to it }
    }
    val named = if (word.isBlank()) emptyList() else meant(word)
    selectedClip?.let { (tid, cid) ->
        val t = song.track(tid)
        val c = t?.recordings()?.find { it.id == cid }
        if (t != null && c != null && (named.isEmpty() || t in named)) return t to c
    }
    named.firstNotNullOfOrNull(::on)?.let { return it }
    // "My vocals" with a voice in the song that is called something else is that one.
    val have = song.tracks.filter { it.recordings().isNotEmpty() }
    return have.find { it.id == selectedTrack }?.let(::on) ?: have.firstOrNull { !it.backing }?.let(::on) ?: have.singleOrNull()?.let(::on)
}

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
/** "Voice up" without the "up"; with nothing before it, it is the track that is chosen. */
private fun String.but(vararg ends: String): String = ends.firstOrNull { this == it || endsWith(" $it") }?.let { removeSuffix(it).trim() } ?: this
private fun noSuch(word: String): Done = Done.Not(if (word.isBlank()) "Tell me which track" else "I don't see a track for “$word” in this song")
