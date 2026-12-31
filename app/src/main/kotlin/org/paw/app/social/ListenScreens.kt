package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.ui.Colors

// Listening: everything for somebody who came to hear music. A front page that
// starts with their own station, a player with its queue, what they liked and
// played, ways to look around by sound and feel, and what Deivox goes by when
// it suggests something. The same screens as web/public/js/listen.js.

// What the server says ---------------------------------------------------------

/** One word about music, in one of the lists. [sources] are who says it of a song. */
data class MusicWord(val facet: String, val term: String, val name: String, val songs: Int = 0, val group: String? = null, val sources: List<String> = emptyList()) {
    val key: String get() = "$facet:$term"

    companion object {
        fun from(o: JSONObject) = MusicWord(o.optString("facet"), o.optString("term"), o.optString("name"), o.optInt("songs"), o.str("group"), o.list("sources") { it.str("source") })
    }
}

/** A list of songs, and why each is in it. */
data class Picked(val line: List<Track>, val why: Map<String, Why>) {
    companion object { fun from(o: JSONObject) = Picked(o.list("line", Track::from), Why.all(o.optJSONObject("why"))) }
}
data class Fitting(val person: Person, val why: List<String>)
data class StationCard(val key: String, val name: String, val about: String?, val songs: Int, val cover: String?)
data class StationGroup(val id: String, val name: String, val by: String?, val stations: List<StationCard>)

private fun fitting(o: JSONObject, name: String = "artists") = o.list(name) { a -> Person.from(a.optJSONObject("person"))?.let { Fitting(it, a.strings("why")) } }

data class ListenHome(val personal: Boolean, val you: Picked, val again: List<Track>, val because: Pair<Track, Picked>?, val fresh: List<Track>, val newest: List<Track>, val artists: List<Fitting>, val stations: List<StationGroup>) {
    companion object {
        fun from(o: JSONObject) = ListenHome(
            o.optBoolean("personal"), Picked.from(o.optJSONObject("you") ?: JSONObject()), o.list("again", Track::from), o.optJSONObject("because")?.let { Track.from(it.getJSONObject("track")) to Picked.from(it) },
            o.list("fresh", Track::from), o.list("newest", Track::from), fitting(o),
            o.list("stations") { g -> StationGroup(g.optString("id"), g.optString("name"), g.str("by"), g.list("stations") { StationCard(it.optString("key"), it.optString("name"), it.str("about"), it.optInt("songs"), it.str("cover")) }) },
        )
    }
}

data class MusicNumber(val facet: String, val value: String, val sources: List<String>)
/** What is known of a song or a beat, and who says so. */
data class Music(
    val words: List<MusicWord>, val numbers: List<MusicNumber>, val notes: List<String>, val made: Boolean, val syllables: Pair<Int, Int>?, val yours: Boolean, val canSay: Boolean, val youSaid: Map<String, Boolean>,
    /** What the artist has put in by hand so far. */
    val own: SongDetails,
    /** What curators decided so far, for who may decide here. */
    val decided: Map<String, Decided>? = null,
) {
    companion object {
        fun from(o: JSONObject): Music {
            fun hand(x: JSONObject) = x.optJSONArray("sources").objects().firstOrNull { it.optString("source") == "artist" && it.optString("version") == "hand" }
            val words = o.optJSONArray("words").objects()
            val numbers = o.optJSONArray("numbers").objects()
            val said = numbers.mapNotNull { n -> hand(n)?.let { n.optString("facet") to it.optString("value") } }.toMap()
            return Music(
                words.map(MusicWord::from), numbers.map { n -> MusicNumber(n.optString("facet"), n.optString("value"), n.list("sources") { it.str("source") }) }, o.strings("notes"), !o.isNull("made"),
                o.optJSONObject("pocket")?.optJSONArray("syllables")?.let { it.optInt(0) to it.optInt(1) }, o.optBoolean("yours"), o.optBoolean("canSay"),
                o.optJSONArray("youSaid").objects().associate { "${it.optString("facet")}:${it.optString("term")}" to it.optBoolean("yes") },
                SongDetails(
                    words.filter { it.optString("facet") !in setOf("sound", "writing") && hand(it) != null }.groupBy({ it.optString("facet") }, { it.optString("term") }),
                    said["energy"]?.toIntOrNull(), said["bpm"].orEmpty(), said["key"].orEmpty(),
                ),
                o.optJSONObject("decided")?.let { d -> d.keys().asSequence().associateWith { f -> d.getJSONObject(f).let { Decided(it.strings("is"), it.strings("not")) } } },
            )
        }
    }
}

data class ListenSettings(val personal: Boolean, val clean: Boolean, val tell: Boolean, val fixed: Boolean, val more: List<MusicWord>, val less: List<MusicWord>, val taste: List<MusicWord>, val keys: Map<String, String>) {
    companion object {
        // Something wanted can be a song or an artist too, so its key is kept as it came.
        fun from(o: JSONObject): ListenSettings {
            fun all(name: String) = o.list(name) { MusicWord(it.optString("facet"), it.optString("key"), it.optString("name")) }
            return ListenSettings(o.optBoolean("personal"), o.optBoolean("clean"), o.optBoolean("tell"), o.optBoolean("fixed"), all("more"), all("less"), all("taste"), (o.optJSONArray("more").objects().map { it.optString("key") to "more" } + o.optJSONArray("less").objects().map { it.optString("key") to "less" }).toMap())
        }
    }
}

private data class ExploreList(val facet: String, val words: List<MusicWord>)
private data class Lists(val all: List<ExploreList>)
private data class WordSongs(val word: MusicWord, val group: List<MusicWord>, val under: List<MusicWord>, val near: List<MusicWord>, val station: String?, val tracks: List<Track>)
private data class BeatMatch(val beats: List<Beat>, val why: Map<String, Why>)
private data class ArtistMusic(val words: List<MusicWord>, val artists: List<Fitting>, val station: String?)
private data class Goes(val picked: Picked, val artists: List<Fitting>, val known: Boolean)

suspend fun SocialApi.music(id: String): Music = Music.from((if (id.startsWith("e_")) get("/v1/beats/$id/music") else get("/v1/tracks/$id/music")).getJSONObject("music"))

/** What was fetched for the front page is asked for again: something it goes by has changed. */
private fun SocialSession.listenChanged() = forgetKept("listen")

// What they are made of ------------------------------------------------------------

private val SAID = mapOf("artist" to "Said by the artist", "barvis" to "Barvis's guess", "curator" to "Set by the team", "audience" to "Listeners agree", "measured" to "Measured", "generated" to "From its recipe")
private val ENERGY = listOf("", "Very calm", "Calm", "Steady", "Lively", "Full of energy")
private val SHORT = mapOf("sound" to "Sound", "writing" to "Writing", "mood" to "Feel", "moment" to "Moment", "voice" to "Voice", "instrument" to "Instruments", "production" to "Production", "rhythm" to "Rhythm", "structure" to "Build", "language" to "Language")

private fun back(seed: String) = coverColors(seed).let { (a, b) -> Brush.linearGradient(listOf(a.copy(alpha = 0.46f), b.copy(alpha = 0.26f))) }

/** Something to tap in a cloud of them. */
@Composable
fun Pill(text: String, on: Boolean = false, g: Glyph? = null, small: String? = null, onClick: () -> Unit) = Row(
    Modifier.height(40.dp).clip(PillShape).background(if (on) Colors.text else Colors.raised).clickable(onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val ink = if (on) Colors.ink else Colors.text
    if (g != null) { Icon(g, ink, 15.dp); Spacer(Modifier.width(6.dp)) }
    Text(text, style = Type.title.copy(fontSize = 13.sp, color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    if (small != null) { Spacer(Modifier.width(6.dp)); Text(small, style = Type.tiny.copy(color = if (on) Colors.ink else Colors.dim), maxLines = 1) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Cloud(inset: Dp = 16.dp, content: @Composable () -> Unit) =
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun PlaySpot(playing: Boolean, label: String, size: Dp, modifier: Modifier = Modifier, back: androidx.compose.ui.graphics.Color = Colors.text, onClick: () -> Unit) = Box(
    modifier.size(size).clip(CircleShape).background(back).clickable(onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center,
) { Icon(if (playing) Glyph.Pause else Glyph.Play, Colors.ink, size * 0.42f) }

/** A station as a tile. Its colours come from its name, so each keeps its own. */
@Composable
private fun StationTile(session: SocialSession, name: String, about: String, seed: String, on: Boolean, modifier: Modifier, cover: String? = null, open: () -> Unit, tune: () -> Unit) {
    val busy = on && (session.player.playing || session.player.loading)
    Box(modifier.height(112.dp).clip(RoundedCornerShape(18.dp)).background(Colors.panel).background(back(seed)).clickable(onClick = open)) {
        if (cover != null) Cover(cover, seed, Modifier.matchParentSize().alpha(0.28f), corner = 18.dp)
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
            Text(name, style = Type.title.copy(color = if (on) Colors.accent else Colors.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(about, style = Type.tiny.copy(color = Colors.text.copy(alpha = 0.82f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        PlaySpot(busy, if (busy) "Pause $name" else "Play $name", 40.dp, Modifier.align(Alignment.BottomEnd).padding(end = 0.dp).padding(6.dp), onClick = tune)
    }
}
@Composable
private fun StationTile(session: SocialSession, s: StationCard, by: String?, modifier: Modifier) =
    StationTile(session, s.name, s.about ?: if (by == "team") "Picked by the team" else count(s.songs, "song"), s.key, session.onAir && session.station?.key == s.key, modifier, s.cover, { session.open(Route.StationPage(s.key)) }) { session.tuneTo(s.key) }

/** Deivox Radio among the stations: the same line for everybody. */
@Composable
private fun RadioTile(session: SocialSession, modifier: Modifier) {
    val on = session.onAir && session.station == null
    val busy = on && (session.player.playing || session.player.loading)
    Box(modifier.height(112.dp).clip(RoundedCornerShape(18.dp)).background(Colors.panel).background(Brush.linearGradient(listOf(Colors.warn.copy(alpha = 0.42f), Colors.accent.copy(alpha = 0.26f)))).clickable { session.open(Route.Radio) }) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
            Text("Deivox Radio", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("The same line for everyone, live", style = Type.tiny.copy(color = Colors.text.copy(alpha = 0.82f)), maxLines = 2)
        }
        PlaySpot(busy, if (busy) "Pause the radio" else "Play the radio", 40.dp, Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
            if (on) session.player.toggle() else session.call { val r = session.api.radio(); if (r.line.isEmpty()) session.message = "Nothing on yet" else session.tuneIn(r.line, why = r.why) }
        }
    }
}

/** Songs in a sideways row, each with why it is there. */
@Composable
private fun Songs(session: SocialSession, line: List<Track>, why: Map<String, Why> = emptyMap()) = Shelf {
    for (t in line) Column(Modifier.width(148.dp)) {
        SongTile(t, session, line)
        why[t.id]?.let { Text(it.text, style = Type.tiny, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)) }
    }
}

@Composable
private fun Artists(session: SocialSession, list: List<Fitting>) = Shelf {
    for ((p, why) in list) Column(Modifier.width(118.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Face(p, 88.dp, onClick = { session.open(Route.ProfilePage(p.handle)) })
        Name(p)
        if (why.isNotEmpty()) Text(why.joinToString(", ") { kindName(it) }, style = Type.tiny, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!session.isMe(p)) { val on = session.following(p) == true; FollowButton(on) { session.follow(p, !on) } }
    }
}

/** On Discover, over everything else: the way in. */
@Composable
fun ListenLead(session: SocialSession) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(Colors.panel).clickable { session.open(Route.Listen) }.padding(horizontal = 14.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(Colors.accent.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) { Icon(Glyph.Headphones, Colors.accent, 26.dp) }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) { Text("Listen", style = Type.title.copy(fontSize = 16.sp)); Text("Your station, moods, sounds and new artists", style = Type.small) }
    Icon(Glyph.Right, Colors.dim, 18.dp)
}

// The front page -------------------------------------------------------------------

@Composable
fun ListenPage(session: SocialSession) {
    val load = session.load("listen") { ListenHome.from(session.api.get("/v1/listen")) }
    Page("Listen", session, actions = {
        IconButton(Glyph.Heart, "Songs you like", { session.open(Route.Liked) })
        IconButton(Glyph.Clock, "What you played", { session.open(Route.History) })
        IconButton(Glyph.Settings, "Your listening", { session.open(Route.Listening) })
    }) {
        Pull(load.busy, { load.again() }) {
            Ready(load, big = true) { d ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 34.dp)) {
                    val top = d.stations.firstOrNull()
                    if (top != null) item("top") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // The last one is Deivox Radio itself.
                            for (two in (top.stations.map<StationCard, StationCard?> { it } + null).chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (s in two) if (s == null) RadioTile(session, Modifier.weight(1f)) else StationTile(session, s, top.by, Modifier.weight(1f))
                                if (two.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    if (d.you.line.isEmpty()) item("none") { Empty(Glyph.Headphones, "Nothing to hear yet", "As soon as somebody posts a song, it can be heard here.") }
                    else item("you") { Section(if (d.personal) "For you" else "A bit of everything", "Play all") { session.play(d.you.line.first(), d.you.line) }; Songs(session, d.you.line, d.you.why) }
                    if (d.newest.isNotEmpty()) item("newest") { Section("New from artists you follow or like"); Songs(session, d.newest) }
                    if (d.again.isNotEmpty()) item("again") { Section("Played lately", "All") { session.open(Route.History) }; Songs(session, d.again) }
                    d.because?.let { (t, p) -> item("because") { Section("Because you like ${t.title}", "Station") { session.open(Route.StationPage("song:${t.id}")) }; Songs(session, p.line, p.why) } }
                    if (d.fresh.isNotEmpty()) item("fresh") { Section("Waiting for their first listeners"); Songs(session, d.fresh) }
                    if (d.artists.isNotEmpty()) item("artists") { Section("Artists that fit"); Artists(session, d.artists) }
                    items(d.stations.drop(1), key = { "s-${it.id}" }) { g ->
                        Section(g.name, if (g.id in setOf("mood", "sound", "voice", "moment")) "Look around" else null) { session.open(Route.Explore(g.id)) }
                        Shelf { for (s in g.stations.take(16)) StationTile(session, s, g.by, Modifier.width(150.dp)) }
                    }
                    item("yours") {
                        Section("Yours")
                        MenuRow("Songs you like", Glyph.Heart, arrow = true) { session.open(Route.Liked) }
                        MenuRow("Playlists", Glyph.List, arrow = true) { session.open(Route.Playlists(false)) }
                        MenuRow("What you played", Glyph.Clock, arrow = true) { session.open(Route.History) }
                        Section("Make something")
                        MenuRow("Beats that go with your songs", Glyph.Beat, arrow = true) { session.open(Route.BeatsLike()) }
                        MenuRow("Open the studio", Glyph.Mic, arrow = true) { session.select(Tab.Studio) }
                    }
                }
            }
        }
    }
}

// A station --------------------------------------------------------------------------

@Composable
fun StationPage(session: SocialSession, key: String) {
    val load = session.load("station-$key") { session.api.station(key) }
    val on = session.onAir && session.station?.key == key
    val facet = key.substringBefore(':')
    Page("Station", session) {
        Ready(load, big = true) { r ->
            // While it is on, what is shown is what is really coming.
            val line = if (on) session.queue.songs.drop(session.queue.at(session.player.current).coerceAtLeast(0)) else r.line
            val why = if (on) session.why else r.why
            val now = (if (on) session.nowPlaying else null) ?: line.firstOrNull()
            val s = r.station
            if (now == null || s == null) Empty(Glyph.Radio, "Nothing on yet", "There isn't enough music for this one.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(24.dp)).background(Colors.panel).background(back(key)).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(s.name, style = Type.h1, textAlign = TextAlign.Center)
                        Text(s.about, style = Type.small, textAlign = TextAlign.Center)
                        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            val busy = on && (session.player.playing || session.player.loading)
                            PlaySpot(busy, if (busy) "Pause the station" else "Play the station", 72.dp, back = Colors.warn) { session.tuneTo(key, r) }
                            if (on) IconButton(Glyph.Next, "Next", { session.skip(1) }, size = 50.dp)
                        }
                    }
                }
                item {
                    Text(
                        (if (s.by == "team") "Put together by people on the Deivox team." else "Put together by what the songs are like. Plays, likes and boosts don’t count.") + " Free, no ads, and you can skip as much as you like.",
                        style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
                    )
                }
                if (facet in setOf("sound", "mood", "moment", "voice")) item { Cloud { Wants(session, key); Pill("All its songs") { session.open(Route.WordPage(facet, key.substringAfter(':'))) } } }
                item { Section(if (on) "Coming up" else "It starts with") }
                items(line.filter { !on || it.id != now.id }.take(24), key = { it.id }) { t -> LineRow(session, t, why[t.id]) { if (on) session.jumpTo(t) else session.tuneTo(key, r, t) } }
            }
        }
    }
}

/** A song in a line that plays by itself: tapped, it plays. Why it is there stands under it. */
@Composable
private fun LineRow(session: SocialSession, t: Track, why: Why?, trail: @Composable () -> Unit = { MoreMenu(session.trackMenu(t), Glyph.Dots, Colors.dim, 40.dp) }, onClick: () -> Unit) {
    val here = session.player.current == t.id
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Play ${t.title}", onClick = onClick).padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.cover, t.id, Modifier.size(50.dp), corner = 10.dp, peaks = t.peaks)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = Type.title.copy(color = if (here) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { session.open(Route.ProfilePage(t.artist.handle)) })
            if (why != null) Text(why.text, style = Type.tiny.copy(color = if (why.kind == "team") Colors.warn else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(clock(t.durationMs), style = Type.small.copy(fontFeatureSettings = "tnum"))
        trail()
    }
}

// The player, with everything it can do -----------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayingPage(session: SocialSession) {
    val player = session.player
    val about = player.about
    val loaded = session.nowPlaying
    var show by rememberSaveable { mutableIntStateOf(0) }
    val queue = session.queue
    val now = loaded?.takeIf { it.artist.handle.isNotBlank() }?.let(session::now)
    val from = if (session.onAir) session.station?.name ?: "Deivox Radio" else null
    Page("Now playing", session, from, close = true, actions = { if (now != null) { IconButton(Glyph.Share, "Share", { session.share(now) }); MoreMenu(session.trackMenu(now), Glyph.Dots) } }) {
        if (about == null) return@Page Empty(Glyph.Headphones, "Nothing is playing", "Pick a station or a song, and it plays on while you look around.", "Listen") { session.back(); session.open(Route.Listen) }
        val busy = player.playing || player.loading
        val why = loaded?.let { session.why[it.id] }
        val next = queue.after(player.current)
        val related = if (show == 1 && now != null) session.load("related-${now.id}") { goes(session, now.id) }.value else null
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
            item("now") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(about.cover, player.current?.substringAfter(':') ?: "", Modifier.widthIn(max = 320.dp).fillMaxWidth(0.86f).aspectRatio(1f), corner = 20.dp, peaks = loaded?.peaks ?: "")
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(about.title, style = Type.h1, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = if (now != null) Modifier.clickable { session.open(Route.TrackPage(now.id)) } else Modifier)
                            Text(about.artist, style = Type.body.copy(color = Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (now != null) Modifier.clickable { session.open(Route.ProfilePage(now.artist.handle)) } else Modifier)
                            if (why != null) Text(why.text, style = Type.small.copy(color = if (why.kind == "team") Colors.warn else Colors.dim), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (now != null) {
                            if (!session.isMe(now.artist)) IconButton(if (now.youLiked) Glyph.LikeFilled else Glyph.Like, if (now.youLiked) "Take the like back" else "Like", { session.like(now) }, tint = if (now.youLiked) Colors.accent else Colors.text, size = 48.dp)
                            IconButton(Glyph.AddToList, "Add to a playlist", { session.addToPlaylist(now) }, size = 48.dp)
                        }
                    }
                    Seek(session, loaded)
                    Row(Modifier.widthIn(max = 380.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(Glyph.Shuffle, if (queue.shuffle) "Shuffle is on" else "Shuffle", { session.shuffle(!queue.shuffle) }, tint = if (queue.shuffle) Colors.accent else Colors.dim, enabled = !session.onAir && loaded != null, modifier = Modifier.alpha(if (session.onAir) 0.35f else 1f))
                        IconButton(Glyph.Previous, "Previous", { if (player.positionMs > 4_000) player.seekTo(0) else session.skip(-1) }, size = 54.dp, enabled = loaded != null)
                        PlaySpot(busy, if (busy) "Pause" else "Play", 68.dp) { player.toggle() }
                        IconButton(Glyph.Next, "Next", { session.skip(1) }, size = 54.dp, enabled = session.hasNext)
                        IconButton(
                            if (queue.repeat == Repeat.One) Glyph.RepeatOne else Glyph.Repeat, when (queue.repeat) { Repeat.Off -> "Repeat"; Repeat.All -> "Repeating the list"; Repeat.One -> "Repeating this song" }, { session.repeat() },
                            tint = if (queue.repeat == Repeat.Off) Colors.dim else Colors.accent, enabled = loaded != null,
                        )
                    }
                    if (now != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Station from this", g = Glyph.Radio) { session.open(Route.StationPage("song:${now.id}")) }
                        Pill("Song and comments", g = Glyph.Comment) { session.open(Route.TrackPage(now.id)) }
                        now.beat?.id?.ifEmpty { null }?.let { b -> Pill("Rap on this beat", g = Glyph.Mic) { session.open(Route.BeatPage(b)) } }
                    }
                }
            }
            if (loaded == null) return@LazyColumn
            item("tabs") { Chips(listOf("Up next", "Goes with it"), show, { show = it }, Modifier.padding(top = 16.dp, bottom = 6.dp)) }
            if (show == 0) {
                if (next.isEmpty()) item("last") { Note(if (session.goOn && now != null) "After this one, songs like it." else "This is the last one.") }
                itemsIndexed(next, key = { _, t -> "n-${t.id}" }) { i, t ->
                    LineRow(session, t, session.why[t.id], trail = {
                        MoreMenu(buildList {
                            if (i > 0) { add("Play it next" to { queue.move(t.id, -999, player.current) }); add("Move up" to { queue.move(t.id, -1, player.current) }) }
                            if (i < next.size - 1) add("Move down" to { queue.move(t.id, 1, player.current) })
                            add("Take it out" to { queue.drop(t.id, player.current) })
                            add("Open the song" to { session.open(Route.TrackPage(t.id)) })
                        }, Glyph.Dots, Colors.dim, 40.dp)
                    }) { session.jumpTo(t) }
                }
                if (next.size > 1) item("clear") { TextAction("Clear what's next", { queue.clearAfter(player.current) }, Modifier.padding(horizontal = 6.dp), Colors.dim) }
                item("on") { SwitchRow("Keep playing", session.goOn, about = "When a list is over, songs like the last one follow") { session.goOn(it) } }
            } else if (related != null) {
                val r = related.picked
                if (r.line.isEmpty()) item("nothing") { Note(NOTHING(related.known)) }
                items(r.line, key = { "r-${it.id}" }) { SongRow(it, session, r.line, about = r.why[it.id]?.text) }
                if (related.artists.isNotEmpty()) item("artists") { Section("Artists that fit"); Artists(session, related.artists) }
            }
        }
    }
}
private fun NOTHING(known: Boolean) = if (known) "Nothing here is like it yet." else "Not enough is known about this song. Its artist can say how it sounds and feels under “Edit”."
@Composable
private fun Note(text: String) = Text(text, style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))

/** Where in the song: its shape, tapped to go somewhere, and a slider for a screen reader. */
@Composable
private fun Seek(session: SocialSession, t: Track?) {
    val p = session.player
    val go = { f: Float -> p.seekTo((f * p.durationMs).toLong()) }
    Column(Modifier.fillMaxWidth()) {
        Waveform(
            t?.peaks ?: "", p.current ?: "", p.progress,
            Modifier.fillMaxWidth().height(44.dp).semantics {
                contentDescription = "Where in the song"
                stateDescription = "${clock(p.positionMs)} of ${clock(p.durationMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(p.progress, 0f..1f)
                setProgress { f -> go(f); true }
            },
            onSeek = go,
        )
        Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
            Text(clock(p.positionMs), style = Type.tiny.copy(fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
            Text(clock(p.durationMs), style = Type.tiny.copy(fontFeatureSettings = "tnum"))
        }
    }
}

// What goes with a song -----------------------------------------------------------------

private suspend fun goes(session: SocialSession, id: String) = session.api.get("/v1/tracks/$id/related").let { Goes(Picked.from(it), fitting(it), it.optBoolean("known")) }

/** On a song's page: what it is like and who says so, and what goes with it. */
@Composable
fun MusicCard(session: SocialSession, t: Track) {
    val load = session.load("music-${t.id}") { session.api.music(t.id) }
    val m = load.value ?: return
    var all by rememberSaveable { mutableStateOf(false) }
    val words = m.words.filter { it.facet != "structure" }
    fun say(w: MusicWord, yes: Boolean?) = session.call {
        load.value = Music.from(session.api.put("/v1/tracks/${t.id}/music/says", "facet" to w.facet, "term" to w.term, "yes" to (yes ?: JSONObject.NULL)).getJSONObject("music"))
    }
    fun set(facet: String, d: Decided) = session.call {
        load.value = Music.from(session.api.put("/v1/tracks/${t.id}/music", "as" to "curator", "is" to JSONObject().put(facet, JSONArray(d.yes)), "not" to JSONObject().put(facet, JSONArray(d.not))).getJSONObject("music"))
    }
    Column(Modifier.padding(top = 10.dp)) {
        Panel {
            Row(Modifier.fillMaxWidth().clickable { all = !all }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Music, Colors.dim, 18.dp); Spacer(Modifier.width(10.dp)); Text("What it's like", style = Type.title, modifier = Modifier.weight(1f)); Icon(if (all) Glyph.Up else Glyph.Down, Colors.dim, 18.dp)
            }
            Text(
                if (m.notes.isNotEmpty()) m.notes.joinToString(". ") + "." else if (m.yours) "Say how it sounds and feels, and people who like that will find it." else "Nobody has said yet how it sounds.",
                style = Type.small.copy(color = if (m.notes.isNotEmpty()) Colors.text else Colors.dim),
            )
            if (!all && words.isNotEmpty()) Cloud(0.dp) { for (w in words.take(5)) Pill(w.name) { session.open(Route.WordPage(w.facet, w.term)) } }
            if (all) {
                for (w in words) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f).clickable { session.open(Route.WordPage(w.facet, w.term)) }) { Text(w.name, style = Type.title.copy(fontSize = 14.sp)); Text(w.sources.mapNotNull(SAID::get).joinToString(", "), style = Type.tiny) }
                    if (m.canSay && w.facet !in setOf("writing", "language")) for ((yes, name) in listOf(true to "Fits", false to "Doesn't")) Pill(name, on = m.youSaid[w.key] == yes) { say(w, if (m.youSaid[w.key] == yes) null else yes) }
                    m.decided?.let { d -> val had = d[w.facet] ?: Decided(); Pill("Take it off") { set(w.facet, Decided(had.yes - w.term, had.not + w.term)) } }
                }
                for (n in m.numbers) numberSaid(n)?.let { Column { Text(it, style = Type.title.copy(fontSize = 14.sp)); Text(n.sources.mapNotNull(SAID::get).joinToString(", "), style = Type.tiny) } }
                m.decided?.let { CuratorPicks(session, it, ::set) }
            }
            Cloud(0.dp) {
                Pill("Station from this", g = Glyph.Radio) { session.open(Route.StationPage("song:${t.id}")) }
                if (m.yours) Pill("Say more about it", g = Glyph.Edit) { session.open(Route.EditTrack(t.id)) }
            }
        }
    }
}
/** Below what people said about a song: where to go from it. */
@Composable
fun GoesWith(session: SocialSession, id: String) {
    val r = session.load("related-$id") { goes(session, id) }.value ?: return
    if (r.picked.line.isNotEmpty()) Column { Section("Goes with it"); Songs(session, r.picked.line, r.picked.why) }
}
private fun numberSaid(n: MusicNumber): String? = when (n.facet) {
    "bpm" -> n.value.toDoubleOrNull()?.let { "${Math.round(it)} BPM" }
    "key" -> n.value
    "meter" -> "Counted in ${n.value}"
    "energy" -> n.value.toDoubleOrNull()?.let { ENERGY.getOrNull(it.toInt()) }
    else -> null
}

// Looking around ---------------------------------------------------------------------------

@Composable
fun ExplorePage(session: SocialSession, start: String) {
    val load = session.load("explore") { Lists(session.api.get("/v1/explore").list("lists") { l -> ExploreList(l.optString("facet"), l.list("words", MusicWord::from)) }) }
    var on by rememberSaveable { mutableStateOf(start) }
    var text by rememberSaveable { mutableStateOf("") }
    Page("Look around", session) {
        Ready(load) { (lists) ->
            if (lists.isEmpty()) return@Ready Empty(Glyph.Search, "Nothing to look through yet", "Once songs say how they sound and feel, they are sorted here.")
            val i = lists.indexOfFirst { it.facet == on }.coerceAtLeast(0)
            val list = lists[i]
            val words = list.words.filter { text.isBlank() || it.name.contains(text.trim(), ignoreCase = true) }
            Chips(lists.map { SHORT[it.facet] ?: it.facet }, i, { on = lists[it].facet })
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 34.dp)) {
                if (list.words.size > 14) item { Box(Modifier.padding(horizontal = 16.dp)) { Input(text, { text = it }, "Find one", lead = Glyph.Search) } }
                val groups = words.groupBy { it.group }
                for ((g, of) in groups) item {
                    if (groups.size > 1) Section(if (g == null) "More" else kindName(g))
                    Cloud { for (w in of) Pill(w.name, small = "${w.songs}") { session.open(Route.WordPage(list.facet, w.term)) } }
                }
            }
        }
    }
}

@Composable
fun WordPage(session: SocialSession, facet: String, term: String) {
    val at = "/v1/explore?facet=${SocialApi.q(facet)}&term=${SocialApi.q(term)}"
    var by by rememberSaveable { mutableIntStateOf(0) }
    val load = session.load("word-$facet-$term") {
        val o = session.api.get(at)
        WordSongs(MusicWord.from(o.getJSONObject("word")), o.list("group", MusicWord::from), o.list("under", MusicWord::from), o.list("near", MusicWord::from), o.str("station"), o.list("tracks", Track::from))
    }
    Page(load.value?.word?.name ?: "Look around", session, load.value?.let { count(it.word.songs, "song") }) {
        Ready(load) { r ->
            val state = rememberLazyListState()
            val fresh = if (by == 1) session.pages<Track>("word-new-$facet-$term") { from -> session.api.get("$at&sort=new${if (from != null) "&before=$from" else ""}").let { it.list("tracks", Track::from) to if (it.isNull("next")) null else it.optLong("next") } } else null
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 34.dp)) {
                item { Cloud { if (r.station != null) Push("Play the station", { session.tuneTo(r.station) }, icon = Glyph.Radio, height = 40.dp); Wants(session, r.word.key) } }
                for ((name, list) in listOf("Part of" to r.group, "In it" to r.under, "Next to it" to r.near)) if (list.isNotEmpty()) item {
                    Text(name, style = Type.small, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
                    Cloud { for (w in list.take(12)) Pill(w.name) { session.open(Route.WordPage(w.facet, w.term)) } }
                }
                item { Chips(listOf("A mix", "Newest"), by, { by = it }, Modifier.padding(vertical = 8.dp)) }
                val songs = if (fresh == null) r.tracks else fresh.items.orEmpty()
                if (songs.isEmpty() && (fresh == null || fresh.items != null)) item { Empty(Glyph.Music, "No songs yet", "Nobody has posted one like this so far.") }
                items(songs, key = { it.id }) { SongRow(it, session, songs, about = if (fresh != null) ago(it.at) else null) }
            }
            if (fresh != null) MoreNearEnd(state, fresh)
        }
    }
}

// What is theirs ------------------------------------------------------------------------------

/** A list of songs that comes in pages. */
@Composable
private fun <T : Any> SongPages(pages: Pages<T>, empty: @Composable () -> Unit, key: (T) -> String, row: @Composable (T, List<T>) -> Unit) {
    val state = rememberLazyListState()
    val list = pages.items
    if (list == null) { if (pages.failed != null) Empty(Glyph.Refresh, "Didn't load", pages.failed ?: "", "Try again", Look.Quiet) { pages.again() } else Waiting(); return }
    if (list.isEmpty()) return empty()
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 34.dp)) { items(list, key = key) { row(it, list) } }
    MoreNearEnd(state, pages)
}
private fun next(o: JSONObject): Long? = if (o.isNull("next")) null else o.optLong("next")

@Composable
fun LikedPage(session: SocialSession) {
    val list = session.pages<Track>("liked") { from -> session.api.get("/v1/listen/liked${if (from != null) "?before=$from" else ""}").let { it.list("tracks", Track::from) to next(it) } }
    Page("Songs you like", session, actions = {
        val all = list.items.orEmpty()
        if (all.isNotEmpty()) IconButton(Glyph.Shuffle, "Play them mixed", { session.shuffle(true); session.play(all.random(), all) })
    }) { SongPages(list, { Empty(Glyph.Heart, "No likes yet", "Like a song and you find it again here.") }, { it.id }) { t, all -> SongRow(t, session, all) } }
}

private data class Heard(val track: Track, val at: Long)
@Composable
fun HistoryPage(session: SocialSession) {
    val list = session.pages<Heard>("history") { from -> session.api.get("/v1/listen/history${if (from != null) "?before=$from" else ""}").let { o -> o.list("plays") { p -> p.optJSONObject("track")?.let { Heard(Track.from(it), p.optLong("at")) } } to next(o) } }
    Page("What you played", session, "Only you can see this", actions = {
        if (!list.items.isNullOrEmpty()) IconButton(Glyph.Trash, "Clear the list", {
            session.ask("Clear what you played?", "The list starts over. Artists keep their play counts, which never say who it was.", "Clear it") { session.call { session.api.delete("/v1/listen/history"); session.listenChanged(); list.again() } }
        })
    }) { SongPages(list, { Empty(Glyph.Clock, "Nothing here yet", "Songs you hear show up here.") }, { it.track.id }) { h, all -> SongRow(h.track, session, all.map { it.track }, about = ago(h.at)) } }
}

@Composable
private fun SocialSession.listening() = load("listening") { ListenSettings.from(api.get("/v1/listen/settings")) }

/** More or less of something, as two buttons. */
@Composable
private fun Wants(session: SocialSession, key: String) {
    val load = session.listening()
    val v = load.value ?: return
    if (v.fixed) return
    val now = v.keys[key]
    for ((says, text) in listOf("more" to "More of this", "less" to "Less of this")) Pill(text, on = now == says) {
        session.call { load.value = ListenSettings.from(session.api.put("/v1/listen/settings", "want" to key, "says" to if (now == says) JSONObject.NULL else says)); session.listenChanged() }
    }
}

@Composable
fun ListeningPage(session: SocialSession) {
    val load = session.listening()
    fun put(vararg what: Pair<String, Any?>) = session.call { load.value = ListenSettings.from(session.api.put("/v1/listen/settings", *what)); session.listenChanged() }
    Page("Your listening", session) {
        Ready(load) { v ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 34.dp)) {
                if (v.fixed) item { Note("On this account suggestions don't go by what you play, and songs marked explicit are left out.") }
                else {
                    item {
                        SwitchRow("Suggest by what I play", v.personal, about = "Off, you get a bit of everything, and what was worked out is deleted", g = Glyph.Star) { put("personal" to it) }
                        SwitchRow("Leave out explicit songs", v.clean, about = "On stations and in suggestions", g = Glyph.Block) { put("clean" to it) }
                        SwitchRow("Tell me about my new week", v.tell, about = "One note on Mondays, when “Your week” has new songs", g = Glyph.Bell) { put("tell" to it) }
                    }
                    if (v.personal) item {
                        Section("What it goes by")
                        if (v.taste.isEmpty()) Note("Nothing yet. Play and like a few songs.")
                        else { Note("This is all that is kept about it. Nothing about what songs say, and nobody else can see it."); Cloud { for (x in v.taste) Box(Modifier.heightIn(min = 34.dp).clip(PillShape).background(Colors.raised).padding(horizontal = 14.dp, vertical = 8.dp)) { Text(kindName(x.name), style = Type.title.copy(fontSize = 13.sp)) } } }
                    }
                    for ((name, list) in listOf("More of" to v.more, "Less of" to v.less)) if (list.isNotEmpty()) item {
                        Section(name)
                        for (x in list) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text(kindName(x.name), style = Type.title, modifier = Modifier.weight(1f)); TextAction("Undo", { put("want" to x.term, "says" to JSONObject.NULL) }, color = Colors.dim) }
                    }
                    item {
                        Spacer(Modifier.height(10.dp))
                        MenuRow("Start over", Glyph.Refresh, about = "Forget what I play and what I asked for") {
                            session.ask("Start over?", "What was worked out and what you asked for is deleted, and nothing you heard until now counts any more. Your likes and playlists stay.", "Start over") {
                                session.call { load.value = ListenSettings.from(session.api.delete("/v1/listen/taste")); session.listenChanged(); session.message = "Started over" }
                            }
                        }
                        MenuRow("What you played", Glyph.Clock, arrow = true) { session.open(Route.History) }
                    }
                }
                item { Text("Stations and suggestions go by how songs sound and feel. How often a song was played, its likes and what was paid for it don't move it up. Some seats are kept for songs hardly anybody has heard.", style = Type.tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            }
        }
    }
}

// Beats, and an artist ------------------------------------------------------------------------

@Composable
fun BeatsLikePage(session: SocialSession, of: String?) {
    val load = session.load("beats-like-$of") {
        val o = session.api.get("/v1/beats/match" + if (of == null) "" else "?${if (of.startsWith("e")) "like" else "track"}=${SocialApi.q(of)}")
        BeatMatch(o.list("beats", Beat::from), Why.all(o.optJSONObject("why")))
    }
    Page("Beats that go with it", session, if (of == null) "With the songs you make" else null) {
        Ready(load) { r ->
            if (r.beats.isEmpty()) return@Ready Empty(Glyph.Beat, "No beats yet", "Nobody has shared one that fits so far.", "All beats") { session.open(Route.Beats()) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 34.dp)) {
                items(r.beats, key = { it.id }) { b ->
                    BeatRow(b, session, onOpen = { session.open(Route.BeatPage(b.id)) })
                    r.why[b.id]?.let { Text(it.text, style = Type.tiny, modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)) }
                }
            }
        }
    }
}

/** On a beat's page: what it is like, whether the beat maker made it, and how a voice fits on it. */
@Composable
fun BeatMusic(session: SocialSession, id: String) {
    val m = session.load("music-$id") { session.api.music(id) }.value ?: return
    Box(Modifier.padding(top = 10.dp)) {
        Panel {
            Text("What it's like", style = Type.title)
            if (m.made) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Beat, Colors.on, 16.dp); Spacer(Modifier.width(6.dp)); Text("Made with the beat maker", style = Type.small) }
            if (m.notes.isNotEmpty()) Text(m.notes.joinToString(". ") + ".", style = Type.small.copy(color = Colors.text)) else Text("Nobody has said yet how it sounds.", style = Type.small)
            m.syllables?.let { (a, b) -> Text("A bar holds about $a to $b syllables at an easy pace.", style = Type.small) }
            Cloud(0.dp) {
                for (w in m.words.filter { it.facet != "structure" }.take(10)) Pill(w.name) { session.open(Route.WordPage(w.facet, w.term)) }
                Pill("Beats like this one", g = Glyph.Beat) { session.open(Route.BeatsLike(id)) }
            }
        }
    }
}

/** On an artist's page: what their songs have in common, their station and who sounds related. */
@Composable
fun SoundsLike(session: SocialSession, handle: String) {
    val v = session.load("sounds-$handle") { session.api.get("/v1/users/${SocialApi.q(handle)}/music").let { ArtistMusic(it.list("words", MusicWord::from), fitting(it), it.str("station")) } }.value ?: return
    if (v.words.isEmpty()) return
    Column {
        Section("Sounds like")
        Cloud {
            for (w in v.words) Pill(w.name) { session.open(Route.WordPage(w.facet, w.term)) }
            if (v.station != null) Pill("Their station", on = true, g = Glyph.Radio) { session.open(Route.StationPage(v.station)) }
        }
        if (v.artists.isNotEmpty()) { Section("Artists that fit"); Artists(session, v.artists) }
    }
}
