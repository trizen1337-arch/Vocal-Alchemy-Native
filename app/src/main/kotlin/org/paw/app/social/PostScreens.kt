package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.ui.Colors

// Putting things up: a song, a verse for a battle or a contest, a photo, a beat.

/** Every mix the studio exported, read off the disk once per visit. */
@Composable
fun rememberMixes(session: SocialSession): List<Mixdown>? {
    var mixes by remember { mutableStateOf<List<Mixdown>?>(null) }
    Work(Unit) { mixes = withContext(Dispatchers.IO) { session.studio?.mixes() ?: emptyList() } }
    return mixes
}

/** What a posted song is for, in words. */
fun Goal.says(): String = when (this) {
    is Goal.CallOut -> if (handle != null) "Calls out @$handle" else "Open to anyone who steps up"
    is Goal.Answer -> "Answers @$against"
    is Goal.Enter -> "Entry for $title"
}

@Composable
fun PostPage(session: SocialSession, start: Mixdown?, goal: Goal?) {
    var mix by remember { mutableStateOf(start) }
    val m = mix
    if (m == null) PickSong(session, "Post a song", goal) { mix = it } else PostForm(session, m, goal ?: m.goal, if (start == null) ({ mix = null }) else null)
}

/** Where the song comes from: the studio's mixes, or any file on the phone. */
@Composable
private fun PickSong(session: SocialSession, title: String, goal: Goal?, onPick: (Mixdown) -> Unit) {
    var copying by remember { mutableStateOf(false) }
    val file = rememberSoundPick(session, { copying = it }) { onPick(Mixdown(titleOf(it.name), it.file, System.currentTimeMillis())) }
    val mixes = rememberMixes(session)
    Page(title, session, goal?.says(), close = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            Choice(Glyph.Upload, if (copying) "Opening it" else "A file on this phone", "MP3, WAV, M4A, FLAC or OGG, from any app", Colors.accent) { if (!copying) file() }
            Section("From the studio")
            if (mixes == null) Waiting(3)
            else if (mixes.isEmpty()) Text("Open a song in the studio and export it. The mix shows up here.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            else for (x in mixes.take(40)) MixRow(x) { onPick(x) }
        }
    }
}

@Composable
fun MixRow(x: Mixdown, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(null, x.song, Modifier.size(50.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(x.song, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(ago(x.modified), x.goal?.says() ?: x.beat?.let { "On ${it.title}" }).joinToString("  ·  "), style = Type.small.copy(color = if (x.goal != null) Colors.warn else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

/** A way to go on, as a card. */
@Composable
fun Choice(g: Glyph, title: String, about: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(18.dp)).background(Colors.panel).clickable(onClick = onClick).padding(15.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(g, color, 23.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(title, style = Type.title); Text(about, style = Type.small) }
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

@Composable
private fun PostForm(session: SocialSession, m: Mixdown, goal: Goal?, change: (() -> Unit)?) {
    val battle = goal is Goal.CallOut || goal is Goal.Answer
    var title by rememberSaveable { mutableStateOf(nameFor(m.song)) }
    var about by rememberSaveable { mutableStateOf("") }
    var lyrics by rememberSaveable { mutableStateOf(m.lyrics) }
    var genre by rememberSaveable { mutableStateOf("") }
    var explicit by rememberSaveable { mutableStateOf(false) }
    var credit by rememberSaveable { mutableStateOf("") }
    var who by rememberSaveable { mutableStateOf("") }
    var feats by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var cover by remember { mutableStateOf<ByteArray?>(null) }
    val key = "file:${m.file.name}"
    val hearing = session.player.current == key && session.player.playing
    Page(if (battle) "Your verse" else "Post a song", session, goal?.says(), close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PicturePick(session, Frame.Cover, cover, Modifier.size(138.dp)) { cover = it }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(m.file.name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("%.1f MB".format(m.file.length() / 1e6), style = Type.small)
                    Row {
                        Push(if (hearing) "Pause" else "Listen", { if (session.player.current == key) session.player.toggle() else session.player.play(key, android.net.Uri.fromFile(m.file).toString(), emptyMap()) }, look = Look.Quiet, icon = if (hearing) Glyph.Pause else Glyph.Play, height = 38.dp)
                        if (change != null) TextAction("Change", change)
                    }
                }
            }
            Labeled("Name", title, { title = it }, "What's it called?", maxLength = 80, capitals = true)
            Labeled("About it", about, { about = it }, "What it's about. #tags and @names work here", maxLength = 1000, lines = 3)
            Labeled("Lyrics", lyrics, { lyrics = it }, "Judges read along when you add them", maxLength = 6000, lines = 4)
            if (!battle) {
                GenrePick(genre) { genre = it }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Who else is on it", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
                    for (f in feats) Row(Modifier.clip(PillShape).background(Colors.raised).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text("@$f", style = Type.title.copy(fontSize = 14.sp)); IconButton(Glyph.Close, "Take @$f off", { feats = feats - f }, size = 40.dp, icon = 15.dp, tint = Colors.dim) }
                    if (feats.size < 9) HandleInput(session, who, "@handle") { who = it }
                    if (who.trim().removePrefix("@").length >= 3) TextAction("Add ${"@" + who.trim().removePrefix("@").lowercase()}", { feats = (feats + who.trim().removePrefix("@").lowercase()).distinct(); who = "" })
                }
            }
            if (m.beat != null) Row(Modifier.clip(PillShape).background(Colors.raised).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Beat, Colors.on, 16.dp); Spacer(Modifier.width(8.dp)); Text(m.beat.title + (m.beat.by?.let { " by ${it.label}" } ?: ""), style = Type.small.copy(color = Colors.text))
            } else Labeled("Beat by", credit, { credit = it }, "Name whoever made it", maxLength = 80)
            SwitchRow("Rough words in it", explicit, about = "Marks it with an E") { explicit = it }
        }
        Column(Modifier.background(Colors.panel).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Push(
                when (goal) { is Goal.CallOut -> if (goal.handle != null) "Call out @${goal.handle}" else "Open the battle"; is Goal.Answer -> "Send your answer"; is Goal.Enter -> "Enter it"; null -> "Post it" },
                {
                    session.player.release()
                    session.post(NewSong(m.file, title.trim(), about.trim(), lyrics.trim(), genre, explicit, feats, m.beat?.id, credit.trim(), cover, goal))
                },
                Modifier.fillMaxWidth(), enabled = title.isNotBlank() && session.posting == null, icon = if (battle) Glyph.Battle else Glyph.Upload,
            )
            Text(
                if (goal is Goal.CallOut && goal.handle != null) "They get your verse and have three days to answer on the same beat." else if (goal is Goal.CallOut) "Whoever answers first is in. Voting opens after that."
                else if (goal is Goal.Answer) "Voting opens the moment it's up." else "It goes to Recent right away, and to ten judges as they come by.",
                style = Type.tiny,
            )
        }
    }
}

/** What a studio song would be called out here: without the date the studio puts behind it, and nothing where nobody named it. */
internal fun nameFor(song: String): String = song.replace(Regex(" \\d{1,2} \\p{L}+\\.?, \\d{2}\\.\\d{2}( \\d+)?$"), "").let { if (it == "Vocal Session" || it == "Idea") "" else it }

/** A verse to get: record it on a beat or bare, or send something that is done. */
@Composable
fun GetVersePage(session: SocialSession, goal: Goal, beat: BeatTag?) {
    var who by rememberSaveable { mutableStateOf("") }
    // Calling out anyone: a name can still be given here.
    val aim = if (goal is Goal.CallOut && goal.handle == null) Goal.CallOut(who.trim().removePrefix("@").lowercase().ifEmpty { null }) else goal
    val battle = if (goal is Goal.Answer) session.load("battle-${goal.battle}") { session.api.battle(goal.battle) }.value else null
    val on = beat ?: battle?.by?.beat
    val mixes = rememberMixes(session)
    var copying by remember { mutableStateOf(false) }
    val file = rememberSoundPick(session, { copying = it }) { session.open(Route.Post(Mixdown(titleOf(it.name), it.file, System.currentTimeMillis(), beat = on), aim)) }
    val mine = session.me?.handle?.let { h -> session.load("mine-posted") { session.api.userTracks(h) } }?.value
    Page(
        when (goal) { is Goal.CallOut -> if (goal.handle != null) "Battle @${goal.handle}" else "Start a battle"; is Goal.Answer -> "Answer @${goal.against}"; is Goal.Enter -> goal.title }, session, close = true,
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            if (goal is Goal.CallOut && goal.handle == null) Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Who are you calling out?", style = Type.title)
                HandleInput(session, who, "@handle, or leave it empty for anyone") { who = it }
            }
            if (battle?.by != null) { SongRow(battle.by, session, about = "The verse you're answering"); Spacer(Modifier.height(8.dp)) }
            if (on != null) Choice(Glyph.Record, "Record on ${on.title}", if (goal is Goal.Answer) "The same beat they used, opened in the studio" else "Opens in the studio with the beat in place", Colors.red) { session.recordOnTag(on, aim) }
            if (goal !is Goal.Answer || on == null) Choice(Glyph.Beat, "Pick a beat", "From the library, your saved ones, or upload your own", Colors.on) { session.open(Route.Beats(aim)) }
            Choice(Glyph.Mic, "Acapella", "No beat, just you", Colors.warn) { session.recordBare(aim) }
            Section("Or send what you have")
            Choice(Glyph.Upload, if (copying) "Opening it" else "A file on this phone", "From any app", Colors.accent) { if (!copying) file() }
            for (x in mixes.orEmpty().take(12)) MixRow(x) { session.open(Route.Post(x, aim)) }
            val songs = mine.orEmpty().filter { session.isMe(it.artist) && !it.isPhoto && !it.battleOnly && it.status == "live" }.take(12)
            if (songs.isNotEmpty() && goal !is Goal.Enter) {
                Section("Songs you've posted")
                for (t in songs) SongRow(t, session, trail = { Push("Use it", { session.useSong(t, aim) }, height = 38.dp) })
            }
        }
    }
}

/** A song that is up already, sent into a battle as it is. */
private fun SocialSession.useSong(t: Track, goal: Goal) = call {
    val id = when (goal) {
        is Goal.CallOut -> api.post("/v1/battles", "trackId" to t.id, "to" to goal.handle).getJSONObject("battle").getString("id")
        is Goal.Answer -> { api.post("/v1/battles/${goal.battle}/answer", "trackId" to t.id); goal.battle }
        is Goal.Enter -> return@call
    }
    swap(Route.BattlePage(id))
}

/** Opens a beat that is only known by name, as the one under a verse. */
fun SocialSession.recordOnTag(b: BeatTag, goal: Goal?) = call { recordOn(api.beat(b.id).first, goal) }

// Photos ---------------------------------------------------------------------

@Composable
fun PostPhotoPage(session: SocialSession) {
    var about by rememberSaveable { mutableStateOf("") }
    var picture by remember { mutableStateOf<ByteArray?>(null) }
    val pick = rememberPicturePick(session) { b ->
        val scale = (1080f / minOf(b.width, b.height)).coerceAtMost(1f)
        picture = withContext(Dispatchers.Default) { jpeg(android.graphics.Bitmap.createScaledBitmap(b, (b.width * scale).toInt(), (b.height * scale).toInt(), true)) }
    }
    val shown = remember(picture) { picture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    Page("Post a photo", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (shown == null) Column(
                Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(20.dp)).background(Colors.panel).clickable(onClick = pick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(62.dp).clip(CircleShape).background(PhotoColor.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(Glyph.Image, PhotoColor, 28.dp) }
                Spacer(Modifier.height(12.dp))
                Text("Pick a photo", style = Type.title)
                Text("A flyer, the booth, the crew", style = Type.small)
            } else androidx.compose.foundation.Image(shown, null, Modifier.fillMaxWidth().aspectRatio((shown.width.toFloat() / shown.height).coerceIn(0.8f, 1.8f)).clip(RoundedCornerShape(20.dp)).clickable(onClick = pick), contentScale = ContentScale.Crop)
            Labeled("Say something", about, { about = it }, "#tags and @names work here", maxLength = 1000, lines = 3)
        }
        Push("Post it", { session.postPhoto(about.trim(), picture!!) }, Modifier.fillMaxWidth().padding(16.dp), enabled = picture != null && session.posting == null)
    }
}

// Beats ----------------------------------------------------------------------

@Composable
fun PostBeatPage(session: SocialSession) {
    var sound by remember { mutableStateOf<PickedSound?>(null) }
    var copying by remember { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    var bpm by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    var mine by rememberSaveable { mutableStateOf(false) }
    var cover by remember { mutableStateOf<ByteArray?>(null) }
    val take = { s: PickedSound ->
        sound = s
        if (title.isBlank()) title = titleOf(s.name)
        if (bpm.isBlank()) Regex("(\\d{2,3})[ _-]?bpm", RegexOption.IGNORE_CASE).find(s.name)?.let { bpm = it.groupValues[1] }
    }
    val file = rememberSoundPick(session, { copying = it }, take)
    val mixes = rememberMixes(session)
    val s = sound
    Page("Share a beat", session, close = true) {
        if (s == null) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
            Text("Anyone can record on it, and every song made with it carries your name.", style = Type.small.copy(fontSize = 14.sp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            Choice(Glyph.Upload, if (copying) "Opening it" else "A file on this phone", "MP3, WAV, M4A, FLAC or OGG", Colors.accent) { if (!copying) file() }
            if (!mixes.isNullOrEmpty()) { Section("Made in the studio"); for (x in mixes.take(30)) MixRow(x) { take(PickedSound(x.file, "${x.song}.${x.file.extension}")) } }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PicturePick(session, Frame.Cover, cover, Modifier.size(120.dp)) { cover = it }
                    Spacer(Modifier.width(16.dp))
                    Column { Text(s.name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis); TextAction("Change", { sound = null }) }
                }
                Labeled("Name", title, { title = it }, maxLength = 80, capitals = true)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { Labeled("Tempo", bpm, { x -> bpm = x.filter { it.isDigit() || it == '.' } }, "BPM", maxLength = 6, type = KeyboardType.Decimal) }
                    Box(Modifier.weight(1f)) { Labeled("Key", key, { key = it }, "Am, F#", maxLength = 12) }
                }
                GenrePick(genre) { genre = it }
                Labeled("About it", about, { about = it }, "How it feels, what it's for", maxLength = 300, lines = 2)
                SwitchRow("I made it, or I may share it", mine, about = "Others will record on it. Only share beats that are yours to give") { mine = it }
            }
            Push("Share it", { session.postBeat(NewBeat(s.file, title.trim(), about.trim(), genre, bpm.toDoubleOrNull(), key.trim(), cover)) }, Modifier.fillMaxWidth().padding(16.dp), enabled = title.isNotBlank() && mine && session.posting == null)
        }
    }
}
