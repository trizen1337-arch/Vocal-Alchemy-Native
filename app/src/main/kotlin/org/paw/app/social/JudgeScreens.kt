package org.paw.app.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// Judge for judge. You hear a song without knowing whose it is, give it three
// marks and a word, and your own song gets a pair of ears back.

private sealed interface Round {
    data object Start : Round
    data object Looking : Round
    data class Hear(val a: Assignment) : Round
    data class Won(val v: Verdict) : Round
    data object Nothing : Round
}

@Composable
fun JudgePage(session: SocialSession) {
    var round by remember { mutableStateOf<Round>(Round.Start) }
    val desk = session.load("judge-desk") { session.api.judgeDesk() }
    fun next() {
        round = Round.Looking
        session.scope.launch {
            round = try { session.api.judgeNext()?.let { Round.Hear(it) } ?: Round.Nothing } catch (e: IOException) { session.message = e.message; Round.Start }
        }
    }
    DisposableEffect(Unit) { onDispose { if (session.player.current?.startsWith("judge:") == true) session.player.release() } }
    when (val r = round) {
        is Round.Hear -> Hearing(session, r.a, onSkip = { next() }) { v -> round = Round.Won(v); desk.again(); session.refreshMe() }
        is Round.Won -> Reveal(session, r.v) { next() }
        else -> Page("Judge", session, close = true, actions = { TextAction("How it works", { howItWorks(session, desk.value?.rank != null) }) }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val d = desk.value
                if (r == Round.Nothing) Empty(Glyph.Headphones, "You've heard everything", "Nothing new to judge right now. Look again in a while.")
                else {
                    Spacer(Modifier.height(14.dp))
                    Text("Hear one, get heard", style = Type.h1, textAlign = TextAlign.Center)
                    Text(if (d?.rank != null) "Judge a song without knowing whose it is. Say something that helps, and someone judges yours." else "Judge a song without knowing whose it is. For every one you judge, someone judges yours.", style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, start = 10.dp, end = 10.dp))
                    Spacer(Modifier.height(30.dp))
                    Box(
                        Modifier.size(172.dp).clip(CircleShape).background(Colors.warn.copy(alpha = 0.14f)).padding(14.dp).clip(CircleShape).background(Gold).clickable(enabled = r == Round.Start) { next() }.semantics { contentDescription = "Go" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (r == Round.Looking) "Finding one" else "Go", style = Type.h1.copy(color = Colors.ink, fontSize = if (r == Round.Looking) 19.sp else 46.sp, lineHeight = 52.sp, fontWeight = FontWeight.ExtraBold))
                    }
                    Spacer(Modifier.height(30.dp))
                }
                if (d != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((n, label) in listOf("${d.credits}" to "credits", "${d.today}" to "judged today", compact(d.respect) to "respect")) Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Colors.panel).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        ) { Text(n, style = Type.h2); Text(label, style = Type.tiny) }
                    }
                    val ear = earName(d.rank)
                    if (ear != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { howItWorks(session, true) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Glyph.Gem, Colors.warn, 22.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ear, style = Type.title.copy(color = Colors.warn))
                                Text(if (d.rank == "new") "Your rank shows after ten ratings" else "Your rank. Artists see it beside your words, never your name", style = Type.small)
                            }
                            Icon(Glyph.Right, Colors.dim, 18.dp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { pickSong(session) { desk.again() } }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (d.judgeFor != null) Cover(d.judgeFor.cover, d.judgeFor.id, Modifier.size(48.dp), peaks = d.judgeFor.peaks) else Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(Glyph.Wallet, Colors.warn, 22.dp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.judgeFor?.title ?: "Saving up credits", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (d.judgeFor != null) "Gets judged in return" else "Pick a song to get judged in return", style = Type.small)
                        }
                        Text("Change", style = Type.title.copy(color = Colors.accent, fontSize = 14.sp))
                    }
                    if (d.unread > 0) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { session.open(Route.FeedbackPage()) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Glyph.Comment, Colors.on, 20.dp); Spacer(Modifier.width(12.dp)); Text("${count(d.unread, "judge")} said something about your songs", style = Type.title.copy(fontSize = 14.sp), modifier = Modifier.weight(1f)); Icon(Glyph.Right, Colors.dim, 18.dp)
                        }
                    }
                    if (d.creditsToday >= d.dailyCap) Text("You've earned today's ${d.dailyCap} credits. You can go on judging, for the love of it.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/** What a judge's rank is called. */
fun earName(rank: String?): String? = when (rank) {
    "new" -> "New judge"
    "shaky" -> "Shaky ear"
    "fair" -> "Fair ear"
    "good" -> "Good ear"
    "sharp" -> "Sharp ear"
    "golden" -> "Golden ear"
    else -> null
}

/** What a judge's words brought, and what would have brought more. */
private fun Verdict.Words.said(): String = when (kind) {
    "useful" -> "That's something they can work with."
    "thin" -> "You talked about the ${parts.firstOrNull() ?: "song"}. Say what to change or keep about it, and it earns a credit."
    "none" -> "Write what to change or keep, and it earns a credit."
    "insult", "hate" -> "That gives them nothing to work with, and it takes your rank down."
    "pasted" -> "You wrote that on another song already. Say something about this one."
    "off" -> "Your words say one thing and your marks another, so there's no credit."
    "unread" -> "If the artist finds it helpful, you get a credit for it."
    else -> "Name a part, like the hook or the mix, and say what to change or keep. That earns a credit."
}

private fun howItWorks(session: SocialSession, ranks: Boolean) = session.show { close ->
    SheetBody("How judging works") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((g, text) in listOfNotNull(
                Glyph.Headphones to "You hear a song with no name on it, so it's about the music and nothing else. Whose it was shows after you rate it.",
                Glyph.Gem to "New songs go first, whoever made them, to ten judges each. Nobody learns who judged them.",
                Glyph.Star to "Bars is the writing, delivery is the voice, impression is whether it stays with you.",
                if (ranks) Glyph.Comment to "The credit is for words that help: name a part of the song and say what to change or keep. Harsh is fine. Insults and copied words earn nothing." else null,
                if (ranks) Glyph.Trophy to "What you write, how well you hear and what artists say about it make your rank. They see the rank and never your name." else null,
                Glyph.Like to if (ranks) "Artists mark what judges wrote as helpful or generic. A helpful one earns a credit too." else "Artists mark what judges wrote as helpful or generic. Helpful ones earn more, and their marks count for more.",
            )) Row { Icon(g, Colors.warn, 20.dp); Spacer(Modifier.width(13.dp)); Text(text, style = Type.body.copy(color = Colors.dim)) }
            Push("Got it", close, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

/** Which of your songs gets the ears you earn. */
private fun pickSong(session: SocialSession, done: () -> Unit) = session.show { close ->
    val songs = session.load("mine-posted") { session.api.userTracks(session.me?.handle ?: "") }
    SheetBody("Who gets judged in return?") {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            MenuRow("Save the credits up", Glyph.Wallet, about = "For a send to Hot, or more judges later") { close(); session.call { session.api.put("/v1/judge/for", "trackId" to org.json.JSONObject.NULL); done() } }
            Ready(songs) { list ->
                for (t in list.filter { session.isMe(it.artist) && !it.isPhoto && !it.battleOnly && it.status == "live" }) Row(
                    Modifier.fillMaxWidth().clickable { close(); session.call { session.api.put("/v1/judge/for", "trackId" to t.id); done() } }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                ) { Cover(t.cover, t.id, Modifier.size(46.dp), peaks = t.peaks); Spacer(Modifier.width(12.dp)); Text(t.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
private fun Hearing(session: SocialSession, a: Assignment, onSkip: () -> Unit, onDone: (Verdict) -> Unit) {
    val player = session.player
    val key = "judge:${a.id}"
    var heard by remember(a.id) { mutableLongStateOf(a.heardMs) }
    var bars by remember(a.id) { mutableIntStateOf(0) }
    var delivery by remember(a.id) { mutableIntStateOf(0) }
    var impression by remember(a.id) { mutableIntStateOf(0) }
    var words by remember(a.id) { mutableStateOf("") }
    var sending by remember(a.id) { mutableStateOf(false) }
    var skips by remember(a.id) { mutableIntStateOf(a.skipsLeft) }
    LaunchedEffect(a.id) { player.play(key, session.api.url(a.audio), session.api.authHeaders(), lengthMs = a.durationMs) }
    // How far it was heard is the server's to say; the phone only tells it where the song is.
    Work(a.id) {
        while (true) {
            if (player.current == key) session.quietly { session.api.post("/v1/judge/${a.id}/ping", "positionMs" to player.positionMs) }?.let { heard = it.optLong("heardMs") }
            delay(3_000)
        }
    }
    val ready = heard >= a.needMs
    val skip = { why: String ->
        session.call { skips = session.api.post("/v1/judge/${a.id}/skip", "why" to why).optInt("skipsLeft"); player.release(); onSkip() }
        Unit
    }
    Page("Who is it?", session, "You'll see once you've rated it", close = true, actions = {
        MoreMenu(listOf(
            "Skip it, ${count(skips, "skip")} left" to { skip("skip") }, "I know this song" to { skip("heard_before") }, "The sound is broken" to { skip("bad_audio") },
            "This isn't music" to { skip("not_music") }, "It's stolen" to { skip("stolen") }, "It's hateful or dangerous" to { skip("offensive") },
        ))
    }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cover(null, a.id, Modifier.fillMaxWidth(0.6f).aspectRatio(1f).clickable { player.toggle() }, corner = 24.dp, peaks = a.peaks) { PlayDisc(player.playing || player.loading, 70.dp, back = Color.Black.copy(alpha = if (player.playing) 0.2f else 0.42f)) }
            Spacer(Modifier.height(14.dp))
            Waveform(a.peaks, a.id, if (player.current == key) player.progress else 0f, Modifier.fillMaxWidth().height(36.dp), onSeek = { f -> player.seekTo((f * player.durationMs).toLong()) })
            Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                Text(clock(player.positionMs), style = Type.tiny.copy(fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
                Text(if (ready) "Heard enough to rate it" else "Rate it after ${clock(a.needMs - heard)} more", style = Type.tiny.copy(color = if (ready) Colors.green else Colors.dim))
                Text(clock(a.durationMs), style = Type.tiny.copy(fontFeatureSettings = "tnum"), textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            MarkSlider("Bars", bars) { bars = it }
            MarkSlider("Delivery", delivery) { delivery = it }
            MarkSlider("Impression", impression) { impression = it }
            Spacer(Modifier.height(10.dp))
            Input(words, { words = it }, "What works, and what would make it better?", maxLength = 500, lines = 2, back = Colors.panel)
            if (a.wordsPay) Text("Name a part and say what to change or keep. That earns the credit.", style = Type.small, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp))
            if (a.lyrics.isNotBlank()) {
                var all by remember { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Colors.panel).clickable { all = !all }.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Lyrics, Colors.dim, 17.dp); Text("  Lyrics", style = Type.title, modifier = Modifier.weight(1f)); Icon(if (all) Glyph.Up else Glyph.Down, Colors.dim, 18.dp) }
                    if (all) Text(a.lyrics, style = Type.body, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        val set = bars > 0 && delivery > 0 && impression > 0
        Push(
            if (sending) "Sending" else if (!ready) "Keep listening" else if (!set) "Set all three" else "Rate it",
            {
                sending = true
                session.scope.launch {
                    try {
                        val v = session.api.judgeRate(a.id, bars, delivery, impression, words.trim())
                        player.release()
                        onDone(v)
                    } catch (e: IOException) { session.message = e.message } finally { sending = false }
                }
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), look = Look.Fame, enabled = ready && set && !sending, height = 52.dp,
        )
    }
}

/** One mark, one to ten, with what it means in a word. Nothing is set until it is touched. */
@Composable
fun MarkSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Type.title, modifier = Modifier.weight(1f))
            Text(if (value == 0) "Slide to rate" else word(value), style = Type.title.copy(color = if (value == 0) Colors.dim else Colors.warn, fontSize = 14.sp, fontWeight = if (value == 0) FontWeight.Normal else FontWeight.Bold))
            if (value > 0) Text("  $value", style = Type.small.copy(fontFeatureSettings = "tnum"))
        }
        Canvas(
            Modifier.fillMaxWidth().height(42.dp)
                .semantics { contentDescription = label; stateDescription = if (value == 0) "Not set" else word(value); progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 1f..10f, 8); setProgress { latest(Math.round(it).coerceIn(1, 10)); true } }
                .pointerInput(Unit) {
                    fun at(x: Float) = (1 + Math.round((x - 14.dp.toPx()) / (size.width - 28.dp.toPx()) * 9)).coerceIn(1, 10)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        // A sideways pull moves it; up and down still scrolls the page.
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        if (drag != null) { latest(at(drag.position.x)); horizontalDrag(drag.id) { it.consume(); latest(at(it.position.x)) } }
                        else if (currentEvent.changes.none { it.pressed } && currentEvent.changes.none { it.isConsumed }) latest(at(down.position.x))
                    }
                },
        ) {
            val r = 13.dp.toPx()
            val y = size.height / 2
            val thick = 7.dp.toPx()
            val x = if (value == 0) r else r + (size.width - 2 * r) * (value - 1) / 9f
            drawRoundRect(Colors.up, Offset(0f, y - thick / 2), Size(size.width, thick), CornerRadius(thick))
            if (value > 0) drawRoundRect(Gold, Offset(0f, y - thick / 2), Size(x, thick), CornerRadius(thick))
            drawCircle(Colors.bg, r + 2.dp.toPx(), Offset(x, y))
            drawCircle(if (value == 0) Colors.dim else Colors.warn, r, Offset(x, y))
        }
    }
}

@Composable
private fun Reveal(session: SocialSession, v: Verdict, again: () -> Unit) {
    val fresh = session.load("feedback-fresh") { session.api.feedback(fresh = true) }
    Page("Well done", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Colors.warn.copy(alpha = 0.16f), Color.Transparent))).padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val nothing = v.words != null && v.creditsEarned == 0 && v.listensFor == null && !v.capReached
                if (nothing) Text("No credit this time", style = Type.h1.copy(color = Colors.warn)) else Text("You've earned", style = Type.title.copy(color = Colors.dim))
                if (!nothing) Text(
                    when { v.listensFor != null -> "+${v.listens} ${if (v.listens == 1) "listen" else "listens"}"; v.creditsEarned > 0 -> "+${v.creditsEarned} credit"; else -> "Respect" },
                    style = Type.h1.copy(color = Colors.warn, fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold),
                )
                Text(when { v.listensFor != null -> "for ${v.listensFor}"; v.capReached -> "Today's credits are all in"; else -> "You have ${v.credits} now" }, style = Type.small.copy(fontSize = 14.sp))
                if (v.words != null) Text(v.words.said(), style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, start = 28.dp, end = 28.dp))
            }
            Text("It was", style = Type.small, modifier = Modifier.padding(bottom = 4.dp))
            Box(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Colors.panel)) {
                Column {
                    SongRow(v.track, session)
                    // Whose it was is new to the judge, so is whether they follow them.
                    val who = session.load("user-${v.track.artist.handle}") { session.api.profile(v.track.artist.handle) }.value
                    PersonRow(who?.let { it.person.copy(youFollow = it.youFollow) } ?: v.track.artist, session)
                }
            }
            val mine = fresh.value?.firstOrNull()
            if (mine != null) {
                Section("And yours got this")
                FeedbackCard(session, mine) { fresh.again() }
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Push("Judge again", again, Modifier.fillMaxWidth(), look = Look.Fame, height = 52.dp)
            Push("That's it for now", { session.back() }, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

/** What one judge thought: three words, what they wrote, and whether that was worth something. */
@Composable
fun FeedbackCard(session: SocialSession, f: Feedback, done: () -> Unit) {
    var mark by remember(f.commentId, f.mark) { mutableIntStateOf(f.mark) }
    Panel {
        Row(Modifier.clickable { session.open(Route.TrackPage(f.track.id)) }, verticalAlignment = Alignment.CenterVertically) {
            Cover(f.track.cover, f.track.id, Modifier.size(44.dp), peaks = f.track.peaks)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(f.track.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(listOfNotNull(earName(f.rank), ago(f.at)).joinToString("  ·  "), style = Type.small) }
            Text("%.1f".format(f.score), style = Type.h1.copy(color = Colors.warn))
        }
        for ((label, n) in listOf("Bars" to f.bars, "Delivery" to f.delivery, "Impression" to f.impression)) if (n != null) Row {
            Text(label, style = Type.body.copy(color = Colors.dim), modifier = Modifier.width(98.dp)); Text(word(n), style = Type.title.copy(color = if (n >= 9) Colors.warn else Colors.text)); Text("  $n", style = Type.small)
        }
        if (f.body.isNotBlank()) Text(f.body, style = Type.body)
        if (f.commentId != null && f.body.isNotBlank()) {
            if (mark == 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val say = { helpful: Boolean -> mark = if (helpful) 1 else -1; session.mark(f.commentId, helpful, done) }
                Push("Generic", { say(false) }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
                Push("Helpful", { say(true) }, Modifier.weight(1f), height = 42.dp, icon = Glyph.Heart)
            } else Text(if (mark > 0) "You found it helpful. The judge earned a credit for it." else "You found it generic.", style = Type.small)
        }
    }
}

@Composable
fun FeedbackScreen(session: SocialSession, track: String?) {
    val load = session.load("feedback-${track ?: "all"}") { session.api.feedback(track) }
    Page("What judges said", session, if (track != null) load.value?.firstOrNull()?.track?.title else null) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val list = load.value
            if (list == null) item { Ready(load) {} }
            else if (list.isEmpty()) item { Empty(Glyph.Gem, "Nobody yet", "A new song goes to ten judges first, as they come by. Judging others brings more.", "Judge now", Look.Fame) { session.open(Route.Judge) } }
            else {
                item { Text("They don't see your name, and you don't see theirs.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
                items(list, key = { "${it.track.id}${it.at}${it.commentId}" }) { FeedbackCard(session, it) {} }
            }
        }
    }
}
