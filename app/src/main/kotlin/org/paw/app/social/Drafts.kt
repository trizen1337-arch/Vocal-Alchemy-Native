package org.paw.app.social

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** What is being written on a form, and what became of it once it was sent. */
sealed interface PostDraft { var posting: Posting? }

class SongDraft(start: Mixdown? = null) : PostDraft {
    override var posting by mutableStateOf<Posting?>(null)
    var mix: Mixdown? by mutableStateOf(null)
        private set
    var title by mutableStateOf("")
    var about by mutableStateOf("")
    var lyrics by mutableStateOf("")
    var kind by mutableStateOf(SongKind())
    var explicit by mutableStateOf(false)
    /** A call to battle people can hear before it is answered. */
    var visible by mutableStateOf(false)
    var credit by mutableStateOf("")
    /** Who else is on it. */
    var on by mutableStateOf(OnSong())
    var feats: List<String>
        get() = on.handles
        set(v) { on = on.copy(people = v.map { Person(it) }) }
    var cover: ByteArray? by mutableStateOf(null)

    init { start?.let(::use) }

    /** Another song under the same post. Only what came with the last one goes with it; what was typed or picked here stays. */
    fun use(m: Mixdown) {
        val was = mix
        if (title.isBlank() || title == was?.let { nameFor(it.song) }) title = nameFor(m.song)
        if (lyrics.isBlank() || lyrics == was?.lyrics) lyrics = m.lyrics
        mix = m
    }
}

class BeatDraft : PostDraft {
    override var posting by mutableStateOf<Posting?>(null)
    var sound: PickedSound? by mutableStateOf(null)
        private set
    var title by mutableStateOf("")
    var about by mutableStateOf("")
    var bpm by mutableStateOf("")
    var key by mutableStateOf("")
    var genre by mutableStateOf("")
    /** "I made it, or I may share it." */
    var mine by mutableStateOf(false)
    var cover: ByteArray? by mutableStateOf(null)
    /** What the beat maker wrote down about [sound], and about no other. */
    var note: String? = null

    fun use(s: PickedSound) {
        note = null
        val was = sound
        if (title.isBlank() || title == was?.let { titleOf(it.name) }) title = titleOf(s.name)
        if (bpm.isBlank() || bpm == was?.let { tempoIn(it.name) }) bpm = tempoIn(s.name)
        sound = s
    }

    private fun tempoIn(name: String) = Regex("(\\d{2,3})[ _-]?bpm", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1) ?: ""
}

/** A song together that is only being started. */
class SharedDraft : PostDraft {
    override var posting by mutableStateOf<Posting?>(null)
    var title by mutableStateOf("")
    /** 0 a beat, 1 a song of one's own, 2 nothing yet. */
    var from by mutableStateOf(0)
    var beat: Beat? by mutableStateOf(null)
    var sound: PickedSound? by mutableStateOf(null)
    var song: OwnSong? by mutableStateOf(null)
    var needs by mutableStateOf(emptyList<String>())
    var invite by mutableStateOf(emptyList<String>())
    var anyone by mutableStateOf(false)
}

class CypherDraft : PostDraft {
    override var posting by mutableStateOf<Posting?>(null)
    /** The beat: one of the library, or a file. */
    var beat: Beat? by mutableStateOf(null)
        private set
    var sound: PickedSound? by mutableStateOf(null)
        private set
    var title by mutableStateOf("")
    var bpm by mutableStateOf("")
    /** Which of the choices is picked. */
    var bars by mutableStateOf(1)
    var spots by mutableStateOf(2)
    var after by mutableStateOf(1)
    var anyone by mutableStateOf(true)
    var mine by mutableStateOf(false)
    var invite: List<String> by mutableStateOf(emptyList())

    fun use(b: Beat) { beat = b; sound = null; b.bpm?.let { bpm = tidy(it) } }
    fun use(s: PickedSound) { sound = s; beat = null; bpm = Regex("(\\d{2,3}(?:\\.\\d+)?)[ _-]?bpm", RegexOption.IGNORE_CASE).find(s.name)?.groupValues?.get(1) ?: "" }
}

class PhotoDraft : PostDraft {
    override var posting by mutableStateOf<Posting?>(null)
    var about by mutableStateOf("")
    var picture: ByteArray? by mutableStateOf(null)
}

/** The form a post came from, filled in the way it was. */
internal fun draftOf(x: Parcel): Pair<Route, PostDraft> {
    val b = x.body
    val picture = File(x.dir, Parcel.COVER).takeIf { it.exists() }?.readBytes()
    val file = x.source?.takeIf { it.exists() }
    return when (x.kind) {
        "photo" -> Route.PostPhoto to PhotoDraft().apply { about = b.optString("description"); this.picture = picture }
        "beat" -> Route.PostBeat to BeatDraft().apply {
            title = b.optString("title")
            bpm = b.num("bpm")?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: ""
            if (file != null) use(PickedSound(file, file.name))
            about = b.optString("about"); key = b.optString("key"); genre = b.optString("genre"); mine = true; cover = picture; note = x.note
        }
        "cypher" -> Route.NewCypher() to CypherDraft().apply {
            if (file != null) use(PickedSound(file, file.name))
            title = b.optString("title"); bpm = b.num("bpm")?.let(::tidy) ?: ""; anyone = b.optBoolean("anyone", true); invite = b.strings("invite"); mine = true
        }
        else -> {
            val mix = file?.let { Mixdown(x.title, it, it.lastModified(), b.optString("lyrics"), x.beat, x.goal) }
            Route.Post(mix, x.goal) to SongDraft(mix).apply {
                title = b.optString("title"); about = b.optString("description"); lyrics = b.optString("lyrics"); kind = SongKind(b.strings("sound"), b.strings("writing"), b.optString("goingFor"), b.optBoolean("barvis", true), SongDetails.from(b.optJSONObject("music"))); explicit = b.optBoolean("explicit")
                credit = b.optString("beatCredit"); cover = picture; visible = (x.goal as? Goal.CallOut)?.visible == true
                feats = b.optJSONArray("feats")?.let { a -> (0 until a.length()).map(a::getString) } ?: emptyList()
                on = on.copy(guests = b.strings("guests"))
            }
        }
    }
}
