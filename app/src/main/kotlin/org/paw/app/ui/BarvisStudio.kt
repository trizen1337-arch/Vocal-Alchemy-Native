package org.paw.app.ui

import kotlin.math.pow
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Next
import org.paw.app.barvis.Step
import org.paw.app.barvis.target
import org.paw.app.barvis.nextInSong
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
import org.paw.app.model.tune

// What Barvis does inside a song: the same calls the buttons make, so the
// same one step of Undo, and the same refusals. Nothing here deletes.

/** How far one "up" or "down" goes, in dB. */
private const val NUDGE_DB = 3f

/** Something is being recorded, a voice or notes. */
internal val SongController.taking: Boolean get() = status.recording || status.recPending || recordWhenOpen || startingRecord || recordingNotes != null

/** Does [step] in the open song. */
internal fun SongController.barvis(step: Step, ui: SongUi, exportMenu: () -> Unit, pickExport: Boolean = true): Done {
    // While a take runs, it is the only thing that matters.
    if (step.act != Act.Stop && (taking || takeRunning)) return Done.Not("You're recording. Say stop, or tap the red button first")
    if (step.act.inSong && exporting && step.act != Act.Stop) return Done.Not("Wait for export to finish.")
    if (step.act in setOf(Act.Click, Act.Monitor, Act.Autotune, Act.Loop) && step.slot !in setOf("", "on", "off"))
        return Done.Not("Say on or off.")
    if (lookOnly != null && (step.act.kind == org.paw.app.barvis.Kind.Song ||
            step.act in setOf(Act.Record, Act.Retake, Act.Loop, Act.Click, Act.Monitor, Act.AddBeat) ||
            step.act == Act.Keys && song.tracks.none { it.kind == TRACK_INSTRUMENT }))
        return Done.Not("Wait for your turn before editing this shared song.")
    fun panel(p: SongPanel): Done { ui.open(p); return Done.Yes() }
    fun mode(m: SongMode): Done { ui.close(); ui.mode = m; return Done.Yes() }
    val selected = selectedTrack?.let { song.track(it) }
    val voices = song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing && it.knownRole()?.voice == true }
    val voice = when {
        selectedTrack != null && selected == null -> null
        selected != null && selected in voices -> selected
        else -> voices.singleOrNull { it.knownRole() == MixRole.Lead } ?: voices.singleOrNull()
    }
    val input = selected?.takeIf { it.kind == TRACK_AUDIO && !it.backing } ?: voice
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
        Act.Effects -> trackPanel(ui, selected ?: voice, InspectorTab.Fx)
        Act.Tune -> trackPanel(ui, voice, InspectorTab.Tune)
        // What was said beside "mix it" goes along, and the page shows what it made of it.
        Act.MixForMe -> { ui.close(); ui.mixWish = wishIn(step.slot); ui.mixingOpen = true; Done.Yes() }
        Act.Mastering -> { ui.close(); ui.masteringOpen = true; Done.Yes() }
        Act.AddBeat -> { ui.close(); ui.pickBeat(); Done.Yes() }
        Act.Export -> if (song.endFrame == 0L) Done.Not("There's nothing in this song to save yet") else if (pickExport) { exportMenu(); Done.Yes() } else Done.Not("Tap the share button at the top and pick a format")

        Act.Record -> {
            if (input == null && (selectedTrack != null && selected == null || song.tracks.any { it.kind == TRACK_AUDIO && !it.backing }))
                return Done.Not("Which track should record? Select an audio track first.")
            input?.let { selectTrack(this, ui, it.id) }
            mode(SongMode.Tracks)
            val previous = message
            toggleRecord(voice = true)
            val note = message?.takeIf { it != previous }
            if (!takeRunning && !recordWhenOpen) Done.Not(note ?: "Recording didn't start. Check the input and permissions.")
            else Done.Yes(note ?: "Recording requested. Check the transport.")
        }
        Act.Stop -> { if (taking || takeRunning) toggleRecord() else stopAll(); Done.Yes() }
        Act.Play -> { if (status.transport == TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Pause -> { if (status.transport != TRANSPORT_STOPPED) playPause(); Done.Yes() }
        Act.Restart -> { seek(0); Done.Yes("Back at the start") }
        // They stand on the clip with the buttons under it; what is done to the song is their tap there.
        Act.Chop -> step.slot.split(' ').let { said ->
            val named = said.filterNot { it in setOf("phrases", "silence", "hits", "beat", "out", "takes") }.joinToString(" ")
            showOn(ui, named) { track ->
                val sung = !track.backing && track.knownRole()?.voice == true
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
                val sung = !track.backing && track.knownRole()?.voice == true
                ChopSettings(how ?: if (sung) ChopMode.Phrases else ChopMode.Hits) to line
            }
        }
        Act.Analyze -> showOn(ui, step.slot) { ChopSettings(ChopMode.Auto) to "This is how the recording goes. The lines stand where it changes or rests" }
        Act.EvenOut -> showOn(ui, step.slot, level = true) { ChopSettings() to "I compare each phrase with the ones around it. Nothing changes until you tap Even out" }
        Act.Undo -> if (canUndo) { undo(); Done.Yes("Taken back. Redo is beside it") } else Done.Not("There's nothing to take back")
        Act.Redo -> if (canRedo) { redo(); Done.Yes("It's back") } else Done.Not("There's nothing to bring back")
        Act.Retake -> if (canRetake) { ui.askRetake = true; Done.Yes("Confirm Retake to record again.") } else Done.Not("There's no take to do over yet")
        Act.Loop -> {
            if (on != song.loopEnabled) {
                if (on) toggleLoop(this) else setLoopEnabled(false)
            }
            if (song.loopEnabled != on) Done.Not("No loop region available.")
            else Done.Yes(if (on) "Loop is on" else "Loop is off")
        }
        Act.Click -> { setClick(on); Done.Yes(if (on) "Click is on" else "Click is off") }
        Act.Monitor -> if (input == null) Done.Not(NO_VOICE) else { setMonitor(input.id, on); Done.Yes("Monitoring ${if (on) "enabled" else "disabled"} on ${input.name}") }

        Act.SetTempo -> {
            val now = song.tempoBpm
            val bpm = when (step.slot) { "faster" -> now + 5; "slower" -> now - 5; else -> step.slot.toFloatOrNull() }
            when {
                step.slot.isBlank() -> panel(SongPanel.Tempo)
                bpm == null || !bpm.isFinite() || bpm !in 30f..300f -> Done.Not("Choose 30 to 300 BPM.")
                else -> { setTempo(bpm); Done.Yes("${song.tempoBpm.toString().removeSuffix(".0")} BPM.") }
            }
        }
        Act.CountIn -> {
            val bars = when (step.slot) {
                "off", "0" -> 0
                "", "on", "1" -> 1
                "2" -> 2
                else -> return Done.Not("Choose a one or two bar count-in, or turn it off.")
            }
            setCountIn(bars)
            Done.Yes(if (bars == 0) "No count before recording" else if (bars == 1) "One bar before recording" else "Two bars before recording")
        }
        Act.Mute -> (step.slot == "on" || step.slot.endsWith(" on")).let { back -> change(step.slot.but("on")) { t -> t.copy(mute = !back) }?.let { Done.Yes("${it.name} ${if (back) "is back on" else "is muted"}. Undo takes it back") } } ?: noSuch(step.slot.but("on", "up", "down"))
        Act.Solo -> change(step.slot) { it.copy(solo = true) }?.let { Done.Yes("Solo enabled on ${it.name}. Undo takes it back") } ?: noSuch(step.slot.but("on", "up", "down"))
        Act.Volume -> {
            val direction = step.slot.substringAfterLast(' ')
            if (direction != "up" && direction != "down") return Done.Not("Turn which track up or down?")
            val up = direction == "up"
            val by = 10f.pow((if (up) NUDGE_DB else -NUDGE_DB) / 20f)
            val word = step.slot.but("up", "down")
            val t = meant(word) ?: return noSuch(word)
            val gain = t.gain * by
            if (!gain.isFinite() || gain <= 0f || gain > 4f) return Done.Not("Can't move ${t.name} 3 dB within its fader range.")
            updateTrack(t.id) { it.copy(gain = gain) }
            Done.Yes("${t.name} $direction 3 dB. Undo takes it back.")
        }
        Act.Autotune -> if (voice == null) Done.Not(NO_VOICE) else {
            switchTune(voice.id, on)
            if ((song.track(voice.id)?.tune?.on == true) != on) Done.Not("Pitch correction isn't available.")
            else { trackPanel(ui, voice, InspectorTab.Tune); Done.Yes("Pitch correction ${if (on) "on" else "off"} for ${voice.name}.") }
        }
        Act.SaySound -> {
            val said = readSound(step.slot)
            when {
                voice == null -> Done.Not(NO_VOICE)
                // Somebody's own effects aren't thrown out on a word: Say it opens with the words in it, and the tap is theirs.
                voice.shownEffects.isNotEmpty() || said.effects.isEmpty() && said.faderDb == 0f -> { selectTrack(this, ui, voice.id); ui.open(SongPanel.Inspector(voice.id, InspectorTab.Fx, say = step.slot)); Done.Yes() }
                !applySaid(voice.id, said, step.slot) -> Done.Not(message ?: "Couldn't apply this sound.")
                else -> { trackPanel(ui, voice, InspectorTab.Fx); Done.Yes("“${said.name}” is on ${voice.name}. Undo takes it back") }
            }
        }
        Act.AddDrums -> { ui.openBeats(addBeatTrack()); Done.Yes("Added a drum track.") }
        Act.AddInstrument -> { ui.addInstrument(this); Done.Yes("Added an instrument track.") }
        Act.AddTrack -> { addTrack(); selectTrack(this, ui, song.tracks.last().id); mode(SongMode.Tracks); Done.Yes("${song.tracks.last().name} is there, and Record goes to it") }
        Act.DeleteTake -> { ui.open(SongPanel.Takes); Done.Yes("Deleting is yours to do. It stays for 7 days") }

        Act.WhatNow -> Done.Yes(whatNext().why)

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

private fun Track.knownRole(): MixRole? = part ?: when {
    backing -> MixRole.Beat
    kind == TRACK_BEAT -> MixRole.Drums
    kind == TRACK_INSTRUMENT -> MixRole.Melody
    kind == TRACK_AUDIO -> roleNamed(name)
    else -> null
}

internal fun SongController.whatNext(): Next {
    val used = song.tracks.filter { it.clips.isNotEmpty() }
    return nextInSong(used.isEmpty(), used.any { it.knownRole()?.voice == true }, used.any { it.knownRole()?.music == true })
}

private const val NO_VOICE = "Which track? Select the intended audio track. For vocals, give it a vocal role or name."

/** Opens the Chop page, or Even out, on the recording that is meant, and says what it shows. */
private fun SongController.showOn(ui: SongUi, word: String, level: Boolean = false, toPads: Boolean? = null, how: (Track) -> Pair<ChopSettings, String>): Done {
    val (track, clip) = recordingMeant(word) ?: return Done.Not(
        if (word.isNotBlank() && meant(word)?.clips?.any { it.isPattern } == true) "Those are played from a pattern, so they are in pieces already. This is for recordings"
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

/** Never redirect an explicit request or stale selection to an unrelated clip. */
private fun SongController.recordingMeant(word: String): Pair<Track, Clip>? {
    val named = if (word.isBlank()) null else meant(word) ?: return null
    selectedClip?.let { (tid, cid) ->
        if (named == null || named.id == tid) {
            val t = song.track(tid)?.takeIf { it.kind == TRACK_AUDIO } ?: return null
            val clip = t.clips.singleOrNull { it.id == cid && !it.isPattern } ?: return null
            return t to clip
        }
    }
    val t = named ?: if (selectedTrack != null) meant("") else song.tracks.singleOrNull { it.kind == TRACK_AUDIO && it.clips.isNotEmpty() }
    if (t == null || t.kind != TRACK_AUDIO) return null
    val clips = t.clips.filterNot { it.isPattern }
    val at = livePlayhead()
    val clip = clips.singleOrNull() ?: clips.singleOrNull { at >= it.start && at < it.end } ?: return null
    return t to clip
}

private fun SongController.trackPanel(ui: SongUi, track: Track?, tab: InspectorTab): Done {
    if (track == null) return Done.Not(NO_VOICE)
    selectTrack(this, ui, track.id)
    ui.open(SongPanel.Inspector(track.id, tab))
    return Done.Yes()
}

private fun SongController.meant(word: String): Track? {
    val w = word.trim().lowercase()
    val role = when (w) {
        "me" -> MixRole.Lead
        in org.paw.app.barvis.TRACK_WORDS -> roleNamed(w)
        else -> null
    }
    return song.tracks.target(w, selectedTrack, { it.id }, { it.name }) { role != null && it.knownRole() == role }
}

private fun SongController.change(word: String, to: (Track) -> Track): Track? {
    val track = meant(word) ?: return null
    val updated = to(track)
    if (updated == track) return null
    updateTrack(track.id) { updated }
    return song.track(track.id)?.takeIf { it == updated }
}

/** "Voice up" without the "up"; with nothing before it, it is the track that is chosen. */
private fun String.but(vararg ends: String): String = ends.firstOrNull { this == it || endsWith(" $it") }?.let { removeSuffix(it).trim() } ?: this
private fun noSuch(word: String): Done = Done.Not("No change. Which track${if (word.isBlank()) "" else " for “${word.removePrefix("=")}”"}? Select one and check its current setting.")
