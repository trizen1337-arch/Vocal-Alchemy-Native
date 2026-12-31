package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Where people go up against each other: battles, beats to do it on, the beat
// of the day, contests and the charts.

private val BATTLE_TABS = listOf("live" to "Voting", "open" to "Wanted", "mine" to "Yours", "done" to "Finished", "leagues" to "Leagues", "station" to "Radio")

@Composable
fun BattlesPage(session: SocialSession, start: Int) {
    var tab by rememberSaveable { mutableIntStateOf(start) }
    val (kind, _) = BATTLE_TABS[tab]
    Page("Battles", session, actions = { IconButton(Glyph.Trophy, "Charts", { session.open(Route.Charts("battles")) }) }) {
        Tabs(BATTLE_TABS.map { it.second }, tab, { tab = it }, color = BattleColor)
        if (kind == "leagues") { LeagueBoard(session); return@Page }
        if (kind == "station") { BattleRadio(session); return@Page }
        if (kind == "live") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextAction("Leagues", { tab = 4 })
            TextAction("Battle Radio", { tab = 5 })
        }
        val pages = session.pages("battles-$kind") { session.api.battles(kind, it) }
        val list = rememberLazyListState()
        MoreNearEnd(list, pages)
        Box(Modifier.weight(1f)) {
            Pull(pages.busy, { pages.again() }) {
                LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 90.dp)) {
                    val items = pages.items
                    if (items == null) item { if (pages.failed != null && !pages.busy) Empty(Glyph.Refresh, "Didn't load", pages.failed ?: "", "Try again", Look.Quiet) { pages.again() } else Waiting(big = true) }
                    else if (items.isEmpty()) item {
                        when (kind) {
                            "live" -> Empty(Glyph.Battle, "Nothing to vote on right now", "Start one and get people picking sides.")
                            "open" -> Empty(Glyph.Battle, "Nobody is waiting for an answer", "Put a verse up and let someone step to it.")
                            "mine" -> Empty(Glyph.Battle, "You haven't battled yet", "Call someone out from their page, or open one to anyone.")
                            else -> Empty(Glyph.Battle, "No battle is over yet", "They'll be kept here with how they ended.")
                        }
                    } else items(items, key = { it.id }) { BattleCard(it, session) }
                }
            }
            Push("Start a battle", { session.open(Route.GetVerse(Goal.CallOut(null))) }, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), icon = Glyph.Battle)
        }
    }
}

@Composable
fun BattleScreen(session: SocialSession, id: String) {
    val load = session.load("battle-$id") { session.api.battle(id) }
    val talk = rememberComments(session, "/v1/battles/$id/comments")
    val b = load.value
    Page("Battle", session, actions = {
        if (b != null) {
            if (session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("battle", id) }, tint = Colors.warn)
            IconButton(Glyph.Share, "Share", { session.shareInChat("battle:$id") })
            MoreMenu(buildList {
                if (b.live && b.yourSide != null) add("Promote both sides on Battle Radio" to { session.boostBattle(id) })
                if (session.me?.isTeam == true && (b.live || b.status == "done")) add("Pick as Battle of the Week" to {
                    session.ask("Feature this battle?", "This replaces the current weekly pick.", "Feature", danger = false) {
                        session.call { session.api.put("/v1/spotlights/$id"); session.message = "Featured on Battle Radio" }
                    }
                })
                if (b.yourSide == "by" && b.status == "open") add("!Take it back" to { session.ask("Take it back?", "The battle closes without an answer.", "Take it back") { session.call { session.api.delete("/v1/battles/$id"); load.again(); session.message = "Closed" } } })
                if (b.yourSide != "by") add("Report" to { session.report("battle", id) })
            })
        }
    }) {
        if (b == null) Ready(load, big = true) {}
        else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = talk.list) {
                item { BattleCard(b, session, whole = true) }
                item { Step(session, b) { load.again() } }
                comments(talk, session, artist = null, pinned = null)
            }
            CommentBar(talk, session, "Who's got it?") {}
        }
    }
}

/** Whether the person looking may put a verse against it: whoever was called out, or anyone when it's open. */
internal fun Battle.canAnswer(session: SocialSession) = status == "open" && (session.isMe(calledOut) || (!direct && yourSide == null))
internal fun SocialSession.answer(b: Battle) = open(Route.GetVerse(Goal.Answer(b.id, b.by?.artist?.handle ?: "")))

/** What the person looking can do about the battle now. */
@Composable
private fun Step(session: SocialSession, b: Battle, again: () -> Unit) {
    val called = session.isMe(b.calledOut)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        when {
            b.canAnswer(session) -> {
                Text(if (called) "${b.by?.artist?.label} is calling you out. You have ${left(b.answerBy)}." else "Anyone can step up. First answer is in.", style = Type.small.copy(fontSize = 14.sp))
                Push(if (called) "Answer it" else "Respond", { session.answer(b) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Mic)
                if (called) Push("Not this time", { session.ask("Pass on this one?", "${b.by?.artist?.label} hears that you passed. It doesn't count as a loss.", "Pass", danger = false) { session.call { session.api.post("/v1/battles/${b.id}/decline"); again() } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
            }
            b.status == "expired" -> Text("Nobody answered in time.", style = Type.small)
            b.status == "declined" -> Text("${b.calledOut?.label ?: "They"} passed on this one.", style = Type.small)
            b.status == "cancelled" -> Text("This one was taken back.", style = Type.small)
            b.status == "done" && b.yourSide != null -> Text(if (b.winner == "draw") "A draw. Run it back?" else if (b.winner == b.yourSide) "You took it." else "They took this one. Run it back?", style = Type.title)
        }
    }
}

// Beats ----------------------------------------------------------------------

@Composable
fun BeatsPage(session: SocialSession, goal: Goal?) {
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    var genre by rememberSaveable { mutableIntStateOf(0) }
    var text by rememberSaveable { mutableStateOf("") }
    var asked by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(text) { delay(350); asked = text.trim() }
    val query = buildString {
        append(if (shelf == 3) "sort=new&by=${SocialApi.q(session.me?.handle ?: "")}" else if (shelf == 2) "sort=new&saved=1" else if (shelf == 1) "sort=new" else "sort=top")
        if (genre > 0) append("&genre=${GENRES[genre - 1].first}")
        if (asked.isNotEmpty()) append("&q=${SocialApi.q(asked)}")
    }
    val pages = session.pages("beats-$query") { next -> session.api.beats(query, next?.toInt() ?: 0).let { it.first to it.second?.toLong() } }
    val today = session.load("beatday") { listOfNotNull(session.api.beatDay()) }.value?.firstOrNull()
    val list = rememberLazyListState()
    MoreNearEnd(list, pages)
    Page(if (goal == null) "Beats" else "Pick a beat", session, goal?.says(), actions = { Push("Share yours", { session.open(Route.PostBeat) }, look = Look.Quiet, icon = Glyph.Plus, height = 38.dp); Spacer(Modifier.width(8.dp)) }) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    Input(text, { text = it }, "Search by name or feel", Modifier.padding(horizontal = 16.dp), lead = Glyph.Search)
                    Chips(listOf("Most used", "New", "Saved", "Yours"), shelf, { shelf = it })
                    Chips(listOf("Any kind") + GENRES.map { it.second }, genre, { genre = it })
                }
            }
            if (today != null && shelf == 0 && genre == 0 && asked.isEmpty()) {
                item { Section("Beat of the day", if (goal == null) "Today's songs" else null, Glyph.Calendar) { session.open(Route.BeatDayPage) } }
                item { BeatRow(today.beat, session, onOpen = { session.open(Route.BeatPage(today.beat.id, goal)) }, trail = { UseBeat(session, today.beat, goal) }) }
                item { Section("All beats") }
            }
            val items = pages.items
            if (items == null) item { if (pages.failed != null && !pages.busy) Empty(Glyph.Refresh, "Didn't load", pages.failed ?: "", "Try again", Look.Quiet) { pages.again() } else Waiting() }
            else if (items.isEmpty()) item {
                when {
                    shelf == 2 -> Empty(Glyph.Beat, "Nothing saved", "Save a beat from its page and it waits for you here.")
                    shelf == 3 -> Empty(Glyph.Beat, "None of yours yet", "Share one, and every song made on it carries your name.", "Share a beat") { session.open(Route.PostBeat) }
                    genre == 0 && asked.isEmpty() -> Empty(Glyph.Beat, "No beats yet", "Share the first one. Whoever records on it credits you.", "Share a beat") { session.open(Route.PostBeat) }
                    else -> Empty(Glyph.Beat, "Nothing like that yet", "Try another kind, or share one of your own.", "Share a beat") { session.open(Route.PostBeat) }
                }
            } else items(items, key = { it.id }) { b -> BeatRow(b, session, onOpen = { session.open(Route.BeatPage(b.id, goal)) }, trail = { UseBeat(session, b, goal) }) }
        }
    }
}

@Composable
private fun UseBeat(session: SocialSession, b: Beat, goal: Goal?) { if (goal != null) Push("Use it", { session.recordOn(b, goal) }, height = 38.dp, enabled = session.fetching == null) }

@Composable
fun BeatScreen(session: SocialSession, id: String, goal: Goal?) {
    val load = session.load("beat-$id") { session.api.beat(id).let { BeatWithSongs(it.first, it.second) } }
    val context = LocalContext.current
    val b = load.value?.beat
    Page("Beat", session, actions = {
        if (b != null && session.me?.isTeam == true) IconButton(Glyph.Shield, "Team tools", { session.teamTools("beat", id) }, tint = Colors.warn)
        if (b != null) MoreMenu(buildList {
            add("Send in a chat" to { session.shareInChat("beat:$id") })
            add("Save it to Downloads" to { session.call { val at = saveToDownloads(context, session.api, b.audio ?: return@call, "${b.title}.opus", "audio/ogg"); session.message = "Saved to $at" } })
            if (b.yours) add("!Take it down" to { session.ask("Take ${b.title} down?", "Nobody can start a new song on it. Songs already made on it stay.", "Take it down") { session.call { session.api.delete("/v1/beats/$id"); session.back(); session.message = "It's down" } } })
            if (!b.yours) add("Report" to { session.report("beat", id) })
        })
    }) {
        Ready(load, big = true) { (beat, songs) ->
            var saved by remember(beat.youSaved) { mutableStateOf(beat.youSaved) }
            val here = session.player.current == "beat:$id"
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(beat.cover, beat.id, Modifier.fillMaxWidth(0.72f).aspectRatio(1f).clickable { session.play(beat) }, corner = 22.dp, peaks = beat.peaks) { PlayDisc(here && session.player.playing, 72.dp) }
                        Spacer(Modifier.height(14.dp))
                        Waveform(beat.peaks, beat.id, if (here) session.player.progress else 0f, Modifier.fillMaxWidth().height(34.dp), onSeek = if (here) ({ f -> session.player.seekTo((f * session.player.durationMs).toLong()) }) else null)
                        Spacer(Modifier.height(14.dp))
                        Text(beat.title, style = Type.h1, textAlign = TextAlign.Center)
                        Text(beat.facts, style = Type.small.copy(fontSize = 14.sp), modifier = Modifier.padding(top = 3.dp))
                        if (beat.about.isNotBlank()) Words(beat.about, session, Modifier.padding(top = 10.dp), Type.body.copy(textAlign = TextAlign.Center))
                    }
                }
                item { PersonRow(beat.by, session, about = "Made it  ·  ${count(beat.uses, "song")}, ${count(beat.saves, "save")}") }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(if (saved) Glyph.Check else Glyph.AddToList, if (saved) "Saved" else "Save it", { saved = !saved; session.call { session.api.set("/v1/beats/$id/save", saved); session.message = if (saved) "Saved" else "Not saved any more" } }, size = 50.dp, back = Colors.up, tint = if (saved) Colors.on else Colors.text)
                        Push(if (goal != null) "Use it" else "Record on it", { session.recordOn(beat, goal) }, Modifier.weight(1f), icon = Glyph.Record, height = 50.dp, enabled = session.fetching == null)
                    }
                }
                if (goal == null) item { Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Push("Battle someone on it", { session.open(Route.GetVerse(Goal.CallOut(null), BeatTag(beat.id, beat.title, beat.by))) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Battle); Push("Start a collab on it", { session.open(Route.NewCollab(beat = beat.id)) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Handshake) } }
                item { BeatMusic(session, beat.id) }
                item { Section("Songs on this beat") }
                if (songs.isEmpty()) item { Text("Nobody has recorded on it yet.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
                items(songs, key = { it.id }) { SongRow(it, session, songs, about = "${count(it.plays, "play")}  ·  ${ago(it.at)}") }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
private data class BeatWithSongs(val beat: Beat, val songs: List<Track>)

@Composable
fun BeatDayScreen(session: SocialSession) {
    val load = session.load("beatday") { listOfNotNull(session.api.beatDay()) }
    Page("Beat of the day", session) {
        Ready(load, big = true) { days ->
            val d = days.firstOrNull()
            if (d == null) Empty(Glyph.Calendar, "No beat today", "The first beats people share become the beat of the day in turn.", "Share a beat") { session.open(Route.PostBeat) }
            else LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Colors.warn.copy(alpha = 0.22f), Color.Transparent))).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cover(d.beat.cover, d.beat.id, Modifier.size(116.dp).clickable { session.play(d.beat) }, corner = 18.dp, peaks = d.beat.peaks) { PlayDisc(session.player.current == "beat:${d.beat.id}" && session.player.playing, 50.dp) }
                            Spacer(Modifier.width(16.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(d.beat.title, style = Type.h1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(d.beat.facts, style = Type.small)
                                Text("by ${d.beat.by.label}", style = Type.small.copy(color = Colors.text), modifier = Modifier.clickable { session.open(Route.ProfilePage(d.beat.by.handle)) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Glyph.Clock, Colors.warn, 16.dp)
                            Text("${left(d.endsAt)} left. Top three get ${d.crowns.joinToString(", ")} crowns.", style = Type.small.copy(color = Colors.text))
                        }
                        Push("Record on it", { session.recordOn(d.beat) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Record, enabled = session.fetching == null)
                    }
                }
                item { Section("Today's songs") }
                if (d.songs.isEmpty()) item { Text("Nobody yet. First one up leads.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
                itemsIndexed(d.songs, key = { _, t -> t.id }) { i, t -> SongRow(t, session, d.songs, rank = i + 1, about = "${count(t.likes, "like")}  ·  ${count(t.plays, "play")}") }
                if (d.lastBeat != null) {
                    item { Section("Yesterday, on ${d.lastBeat.title}") }
                    if (d.lastSongs.isEmpty()) item { Text("Nobody recorded on it.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
                    itemsIndexed(d.lastSongs, key = { _, t -> "y${t.id}" }) { i, t -> SongRow(t, session, d.lastSongs, rank = i + 1, trail = { if (i < d.crowns.size) Crowns(d.crowns[i]) }) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
fun Crowns(n: Int) = Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Crown, Colors.warn, 16.dp); Text(" $n", style = Type.title.copy(color = Colors.warn)) }

// Contests -------------------------------------------------------------------

@Composable
fun ContestsPage(session: SocialSession) {
    var past by rememberSaveable { mutableStateOf(false) }
    val load = session.load("contests-$past") { session.api.contests(past) }
    Page("Contests", session, actions = { if (session.me?.isAdmin == true) IconButton(Glyph.Plus, "New contest", { session.open(Route.NewContest) }) }) {
        Tabs(listOf("Open", "Finished"), if (past) 1 else 0, { past = it == 1 }, color = Colors.warn)
        Pull(load.busy, { load.again() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val list = load.value
                if (list == null) item { Ready(load) {} }
                else if (list.isEmpty()) item { Empty(Glyph.Trophy, if (past) "None finished yet" else "No contest right now", if (past) "Winners will be kept here." else "The beat of the day pays crowns too.", if (past) null else "Beat of the day") { session.open(Route.BeatDayPage) } }
                else items(list, key = { it.id }) { ContestCard(it, session) }
            }
        }
    }
}

@Composable
fun ContestCard(c: Contest, session: SocialSession) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Colors.panel).clickable { session.open(Route.ContestPage(c.id)) }) {
        ContestBanner(c, Modifier.fillMaxWidth().aspectRatio(2.4f))
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(c.title, style = Type.h2)
            if (c.prize.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Trophy, Colors.warn, 15.dp); Text("  ${c.prize}", style = Type.title.copy(color = Colors.warn, fontSize = 14.sp)) }
            Text(listOf(if (c.open) "${left(c.endsAt)} left" else if (c.endsAt < System.currentTimeMillis()) "Ended ${day(c.endsAt, "d MMM")}" else "Starts ${day(c.startsAt, "d MMM")}", count(c.entries, "entry", "entries")).joinToString("  ·  "), style = Type.small)
        }
    }
}

@Composable
private fun ContestBanner(c: Contest, modifier: Modifier) = Picture(c.banner, modifier.background(Brush.linearGradient(listOf(Color(0xFF3A2B0B), Color(0xFF8A6420), Color(0xFF3A2B0B))))) { Icon(Glyph.Trophy, Colors.warn, 54.dp, Modifier.align(Alignment.Center)) }

@Composable
fun ContestScreen(session: SocialSession, id: String) {
    val load = session.load("contest-$id") { session.api.contest(id) }
    val context = LocalContext.current
    Page("Contest", session, actions = {
        val c = load.value?.contest
        if (c != null && session.me?.isAdmin == true) {
            val banner = rememberPicturePick(session) { b -> val h = b.width * Frame.Banner.height / Frame.Banner.width; session.api.picture("/v1/admin/contests/$id/banner", cutPicture(b, 0f, ((b.height - h) / 2f).coerceAtLeast(0f), b.width.toFloat(), Frame.Banner)); load.again() }
            MoreMenu(listOf("Change the banner" to banner, "!Delete" to { session.ask("Delete ${c.title}?", "Songs entered in it stay up.", "Delete") { session.call { session.api.delete("/v1/admin/contests/$id"); session.back() } } }))
        }
    }) {
        Ready(load, big = true) { (c, places, yours) ->
            val beat = Beat("", c.beatTitle.ifBlank { "Contest beat" }, Person("", c.title), "", "", c.bpm, "", 0, null, "", 0, 0, 0, 0, c.beat, false, false)
            val goal = Goal.Enter(c.id, c.title)
            LazyColumn(Modifier.fillMaxSize()) {
                item { ContestBanner(c, Modifier.fillMaxWidth().aspectRatio(2.4f)) }
                item {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(c.title, style = Type.h1)
                        if (c.prize.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Trophy, Colors.warn, 18.dp); Text("  ${c.prize}", style = Type.title.copy(color = Colors.warn)) }
                        Text(listOfNotNull(if (c.open) "${left(c.endsAt)} left" else "Ended ${day(c.endsAt)}", count(c.entries, "entry", "entries"), if (c.crowns.isNotEmpty()) "${c.crowns.joinToString(", ")} crowns for the top ${c.crowns.size}" else null).joinToString("  ·  "), style = Type.small)
                        if (c.credits.any { it > 0 }) Row { Icon(Glyph.Gem, Colors.warn, 16.dp, Modifier.padding(top = 2.dp)); Spacer(Modifier.width(8.dp)); Text("${c.credits.joinToString(", ")} credits for the first places, ${c.entryCredits} for everyone who was judged", style = Type.small) }
                        if (c.rules.isNotBlank()) Words(c.rules, session)
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlayDisc(session.player.current == "beat:" && session.player.playing, 46.dp, Modifier.clickable { session.play(beat) }, back = Colors.up)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) { Text(beat.title, style = Type.title); Text(c.bpm?.let { "${tidy(it)} BPM" } ?: "The beat for this one", style = Type.small) }
                            IconButton(Glyph.Download, "Save the beat", { session.call { val at = saveToDownloads(context, session.api, c.beat, "${beat.title}${c.bpm?.let { " ${Math.round(it)}bpm" } ?: ""}.opus", "audio/ogg"); session.message = "Saved to $at" } }, tint = Colors.dim)
                        }
                        if (c.open && yours == null) {
                            Push("Record on it", { session.recordOn(beat, goal) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Record, enabled = session.fetching == null)
                            Push("Enter a finished song", { session.open(Route.Post(goal = goal)) }, Modifier.fillMaxWidth(), look = Look.Quiet)
                        } else if (yours != null) Push("See your entry", { session.open(Route.TrackPage(yours)) }, Modifier.fillMaxWidth(), look = Look.Quiet)
                    }
                }
                item { Section(if (c.open) "So far" else "How it ended") }
                if (places.isEmpty()) item { Text(if (c.open) "No entries yet." else "Nobody entered.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
                items(places.filter { it.track != null }, key = { it.track!!.id }) { p -> SongRow(p.track!!, session, places.mapNotNull { it.track }, rank = p.rank, trail = {
                    // Marks stay out of it while people can still enter; who judged how much doesn't.
                    if (c.open) Text(if (p.judged > 0) count(p.judged, "judge") else "Not judged yet", style = Type.small)
                    else if (p.rank <= c.crowns.size) Crowns(c.crowns[p.rank - 1]) else Text("%.1f".format(p.points), style = Type.stat)
                }) }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

// Charts ---------------------------------------------------------------------

private val CHARTS = listOf(
    "songs" to "Songs", "artists" to "Artists", "rookies" to "Rookies", "beats" to "Beats", "battlers" to "Battlers", "battles" to "Battles", "crews" to "Crews", "judges" to "Judges",
)
private val POINTS = mapOf(
    "songs" to "What judges say, and plays. Boosts don't count.", "artists" to "Your three best songs, the best one counting most.", "rookies" to "Artists in their first 30 days.",
    "beats" to "Songs made on a beat count most, then saves.", "battlers" to "Three points for a win, one for standing up, and a little for every vote.", "battles" to "The most votes.",
    "crews" to "A crew's five best artists, and three points for each battle won.", "judges" to "A point for every song judged, and four more when the artist found it helpful.",
)

@Composable
fun ChartsPage(session: SocialSession, start: String) {
    var kind by rememberSaveable { mutableIntStateOf(CHARTS.indexOfFirst { it.first == start }.coerceAtLeast(0)) }
    var span by rememberSaveable { mutableIntStateOf(0) }
    val (key, _) = CHARTS[kind]
    val load = session.load("top-$key-$span") { session.api.top(key, listOf("now", "last", "all")[span]) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF4A3A12), 0.22f to Colors.bg))) {
        Page("Top charts", session, clear = true) {
            Tabs(CHARTS.map { it.second }, kind, { kind = it }, back = Color.Transparent, color = Colors.warn)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Chips(listOf("This week", "Last week", "All time"), span, { span = it })
                        Text((if (span == 0 && load.value != null && load.value!!.endsAt > 0) "${left(load.value!!.endsAt)} to go. " else "") + POINTS[key], style = Type.small, modifier = Modifier.padding(horizontal = 16.dp))
                        if (key == "crews") Push("Start a crew", { session.open(Route.NewCrew) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), look = Look.Fame, icon = Glyph.Group)
                    }
                }
                val chart = load.value
                if (chart == null) item { Ready(load) {} }
                else if (chart.places.isEmpty()) item { Empty(Glyph.Chart, "Nobody on it yet", if (span == 1) "Last week was quiet." else "The first one here takes the top.") }
                else {
                    val songs = chart.places.mapNotNull { it.track }
                    itemsIndexed(chart.places) { _, p ->
                        val end: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { Points(p) }
                        when {
                            p.track != null -> SongRow(p.track, session, songs, rank = p.rank, trail = end)
                            p.artist != null -> PersonRow(p.artist, session, rank = p.rank, follow = false, trail = end)
                            p.beat != null -> BeatRow(p.beat, session, rank = p.rank, onOpen = { session.open(Route.BeatPage(p.beat.id)) })
                            p.crew != null -> CrewRow(p.crew, session, rank = p.rank, trail = end)
                            p.battle != null -> BattleRow(p.battle, session, p.rank, end)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Points(p: Place) {
    Column(horizontalAlignment = Alignment.End) {
        Text("%,d".format(Math.round(p.points)), style = Type.stat.copy(fontSize = 15.sp))
        when {
            p.fresh -> Text("new", style = Type.tiny.copy(color = Colors.on, fontWeight = FontWeight.SemiBold))
            p.move == null -> {}
            p.move == 0 -> Text("same", style = Type.tiny)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (p.move > 0) Glyph.Up else Glyph.Down, if (p.move > 0) Colors.green else Colors.red, 13.dp)
                Text("${Math.abs(p.move)}", style = Type.tiny.copy(color = if (p.move > 0) Colors.green else Colors.red, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

/** A battle as one line: both artists over each other's edge, and both names. */
@Composable
fun BattleRow(b: Battle, session: SocialSession, rank: Int? = null, trail: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    val both = listOfNotNull(b.by?.artist, b.to?.artist ?: b.calledOut)
    Row(Modifier.fillMaxWidth().clickable { session.open(Route.BattlePage(b.id)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) Rank(rank)
        Faces(both, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(both.joinToString(" vs ") { it.label }, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (b.status) {
                    "voting" -> "${count(b.votes, "vote")}  ·  ${left(b.votingEnds)} left"
                    "open" -> "Waiting for an answer"
                    "done" -> if (b.winner == "draw") "Draw" else "${(if (b.winner == "by") b.by else b.to)?.artist?.label ?: "Someone"} took it"
                    else -> "Closed"
                }, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        trail()
    }
}
