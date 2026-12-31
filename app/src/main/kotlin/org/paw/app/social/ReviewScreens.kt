package org.paw.app.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.ui.Colors

// Getting heard by a person: the page where an artist picks how, the review
// itself, and the team's side of it, from the line of songs to the page that
// opens only when the song has been heard to its end. The website has the same
// (web/public/js/reviews.js).

private const val FAIR = "You're paying to be heard and reviewed. Being featured can't be bought."

data class ReviewPart(val id: String, val name: String, val step: Int, val of: Int, val means: String, val words: String)
data class ReviewMoment(val at: Long, val text: String)
data class TeamReview(
    val id: String, val at: Long, val by: Person?, val helped: Int, val shortlisted: Boolean, val parts: List<ReviewPart>, val moments: List<ReviewMoment>, val best: String, val fix: String,
) {
    companion object {
        fun from(o: JSONObject) = TeamReview(
            o.optString("id"), o.optLong("at"), Person.from(o.optJSONObject("by")), o.optInt("helped"), o.optBoolean("shortlisted"),
            o.list("parts") { ReviewPart(it.optString("id"), it.optString("name"), it.optInt("step"), it.optInt("of", 5), it.optString("means"), it.optString("words")) },
            o.list("moments") { ReviewMoment(it.optLong("at"), it.optString("text")) }, o.optString("best"), o.optString("fix"),
        )
    }
}
data class ReviewDesk(
    val price: Int, val hours: Int, val credits: Int, val why: String?, val looksAt: String, val running: String?, val dueAt: Long, val missed: Int, val done: List<TeamReview>,
) {
    companion object {
        fun from(o: JSONObject): ReviewDesk {
            val kinds = o.optJSONArray("looksAt").objects()
            val on = o.optJSONObject("running")
            return ReviewDesk(
                o.optInt("price"), o.optInt("hours"), o.optInt("credits"), o.str("why"), (kinds.firstOrNull { it.optString("id") == o.optString("kind") } ?: kinds.firstOrNull())?.strings("parts").orEmpty().joinToString(", ").lowercase(),
                on?.optString("status"), on?.optLong("dueAt") ?: 0, o.optJSONObject("missed")?.optInt("credits") ?: 0, o.list("done", TeamReview::from),
            )
        }
    }
}

/** A song that waits for the team, or that one of them has. */
data class ToReview(val id: String, val track: Track, val dueAt: Long, val review: TeamReview?) {
    companion object {
        fun from(o: JSONObject) = ToReview(
            o.optString("id"),
            Track(o.optString("trackId"), o.optString("title"), Person.from(o.optJSONObject("artist")) ?: Person(""), durationMs = o.optLong("durationMs"), cover = o.str("cover"), audio = o.str("audio"), peaks = o.str("peaks") ?: ""),
            o.optLong("dueAt"), o.optJSONObject("review")?.let(TeamReview::from),
        )
    }
}

/** A place in the song, to go there. */
@Composable
private fun Moment(session: SocialSession, t: Track?, at: Long) {
    val time = clock(at)
    Row(
        Modifier.height(26.dp).clip(PillShape).background(Colors.raised).clickable(enabled = t?.audio != null) { t?.let { session.playAt(it, (at / 1000.0 - 1).coerceAtLeast(0.0)) } }.padding(start = 8.dp, end = 10.dp).semantics { contentDescription = "Play from $time" },
        verticalAlignment = Alignment.CenterVertically,
    ) { Icon(Glyph.Play, Colors.on, 11.dp); Spacer(Modifier.width(4.dp)); Text(time, style = Type.tiny.copy(color = Colors.on, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")) }
}

@Composable
private fun Rungs(step: Int, of: Int) = Row(Modifier.semantics { contentDescription = "$step of $of" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    repeat(of) { Box(Modifier.size(14.dp, 6.dp).clip(PillShape).background(if (it < step) Colors.warn else Colors.up)) }
}

@Composable
private fun Verdict(label: String, text: String, first: Boolean = false) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.raised)) {
    if (first) Box(Modifier.width(3.dp).height(58.dp).background(Colors.warn))
    Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(label, style = Type.small); Text(text, style = Type.body) }
}

@Composable
fun ReviewCard(session: SocialSession, r: TeamReview, t: Track?, mine: Boolean) {
    var open by remember(r.id) { mutableStateOf(false) }
    var helped by remember(r.id, r.helped) { mutableIntStateOf(r.helped) }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            r.by?.let { Face(it, 40.dp, plain = true); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) { if (r.by != null) Name(r.by) else Text("Someone who was on the team", style = Type.title); Text("from the Deivox team, ${ago(r.at)}", style = Type.small) }
        }
        if (r.shortlisted) FameTag("Shortlisted for featuring", Glyph.Award)
        Verdict("The best thing about it", r.best)
        Verdict("Fix this first", r.fix, first = true)
        for (m in r.moments) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Moment(session, t, m.at); Text(m.text, style = Type.body, modifier = Modifier.weight(1f)) }
        if (open) for (p in r.parts) Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(p.name, style = Type.title, modifier = Modifier.weight(1f)); Rungs(p.step, p.of) }
            Text(p.means, style = Type.small)
            Text(p.words, style = Type.body)
        }
        TextAction(if (open) "Show less" else "Read all ${r.parts.size} parts", { open = !open })
        if (mine) {
            fun vote(yes: Boolean) { helped = if (yes) 1 else -1; session.call { session.api.put("/v1/team/reviews/${r.id}/helped", "yes" to yes); session.message = "Thank you" } }
            if (helped == 0) {
                Text("Did it help?", style = Type.small)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Push("Not really", { vote(false) }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
                    Push("It did", { vote(true) }, Modifier.weight(1f), height = 42.dp, icon = Glyph.Heart)
                }
            } else Text(if (helped > 0) "You said it helped. They hear about that." else "You said it didn't help.", style = Type.small)
        }
    }
}

@Composable
private fun Way(g: Glyph, color: androidx.compose.ui.graphics.Color, title: String, about: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Row { Icon(g, color, 24.dp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, style = Type.h2); Text(about, style = Type.body.copy(color = Colors.dim)) } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** Everything that gets a song heard, in one place. */
@Composable
fun GetFeedbackPage(session: SocialSession, id: String) {
    val song = session.load("track-$id") { session.api.track(id) }
    val load = session.load("review-$id") { ReviewDesk.from(session.api.get("/v1/tracks/$id/review")) }
    val him = session.load("barvis") { session.api.barvisSelf() }.value?.here == true
    val t = song.value
    fun order(d: ReviewDesk) = session.ask("Send ${t?.title ?: "it"} to the team?", "It takes ${d.price} of your ${count(d.credits, "credit")}. Someone from the team hears all of it and writes to you within ${d.hours} hours, or the credits come back by themselves.", "Send it", danger = false) {
        session.call { session.api.post("/v1/tracks/$id/review"); load.again(); session.refreshMe(); session.message = "The team has it now" }
    }
    Page("Get feedback", session, t?.title) {
        Ready(load) { d ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel {
                    Way(Glyph.Shield, Colors.warn, "Team review", "A person from the Deivox team hears your whole song and writes to you about it.") {
                        if (d.running != null) {
                            Verdict(if (d.running == "taken") "Someone is on it right now" else "It's in the line", "${left(d.dueAt)} at the most. If nobody gets to it, your ${d.price} credits come back by themselves.")
                            if (d.running == "waiting") TextAction("Take it back", {
                                session.ask("Take it back?", "You get your ${d.price} credits back.", "Take it back") { session.call { session.api.delete("/v1/tracks/$id/review"); load.again(); session.refreshMe() } }
                            }, color = Colors.dim)
                        } else {
                            for (line in listOf("Six parts, always the same ones: ${d.looksAt}", "Moments in the song, marked where they are", "The best thing about it, and the one thing to fix first", "Signed by whoever wrote it, within ${d.hours} hours")) Row {
                                Box(Modifier.padding(top = 8.dp, end = 10.dp).size(5.dp).clip(PillShape).background(Colors.warn)); Text(line, style = Type.body.copy(color = Colors.dim))
                            }
                            if (d.missed > 0) Text("Last time nobody got to it in time. Your ${d.missed} credits are back.", style = Type.small.copy(color = Colors.warn))
                            when {
                                d.why == "full" -> Text("The team has as many songs as it can hear in time. Try again tomorrow.", style = Type.small)
                                d.why == "nobody" -> Text("Nobody on the team can review this one right now.", style = Type.small)
                                d.credits < d.price -> Missing(session, d.price, d.credits) { load.again() }
                                else -> { Push("Get a review for ${d.price} credits", { order(d) }, Modifier.fillMaxWidth(), look = Look.Fame); Text("You have ${d.credits}.", style = Type.small) }
                            }
                        }
                        Text("$FAIR It isn't a rating and counts for no chart.", style = Type.small)
                    }
                }
                for (r in d.done) ReviewCard(session, r, t, mine = true)
                if (t != null) Panel {
                    Way(Glyph.Gem, Colors.on, "Judges", "People like you, who hear it without your name. The first ten are free.") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Push("What they said", { session.open(Route.FeedbackPage(id)) }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
                            Push("Get more judges", { session.moreJudges(t) }, Modifier.weight(1f), height = 42.dp)
                        }
                    }
                }
                if (him) Panel(onClick = { session.open(Route.Listened(id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Way(Glyph.Ear, Colors.accent, "Barvis", "Automatic, and here in minutes.") }; Icon(Glyph.Right, Colors.dim, 18.dp) }
                }
            }
        }
    }
}

// The team's side ------------------------------------------------------------

@Composable
private fun Waits(r: ToReview, about: String, trail: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Cover(r.track.cover, r.track.id, Modifier.size(54.dp), peaks = r.track.peaks)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Text(r.track.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${r.track.artist.label}, ${clock(r.track.durationMs)}", style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(about, style = Type.tiny)
    }
    trail()
}

private class TeamLine(val mine: List<ToReview>, val waiting: List<ToReview>, val shortlist: List<ToReview>, val holdHours: Int)

@Composable
fun ReviewQueuePage(session: SocialSession) {
    val load = session.load("team-reviews") { session.api.get("/v1/team/reviews").let { TeamLine(it.list("mine", ToReview::from), it.list("waiting", ToReview::from), it.list("shortlist", ToReview::from), it.optInt("holdHours", 24)) } }
    var tab by remember { mutableIntStateOf(0) }
    Page("Team reviews", session) {
        Tabs(listOf("To write", "Shortlist"), tab, { tab = it })
        Ready(load) { d ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 30.dp)) {
                if (tab == 0) {
                    if (d.mine.isEmpty() && d.waiting.isEmpty()) item { Empty(Glyph.Edit, "Nothing to write", "When an artist asks for a review, it shows up here for the whole team.") }
                    if (d.mine.isNotEmpty()) item { Section("You have this one") }
                    items(d.mine, key = { it.id }) { r -> Waits(r, "${left(r.dueAt)} left") { Push("Go on", { session.open(Route.WriteReview(r.id)) }, look = Look.Fame, height = 40.dp) } }
                    if (d.waiting.isNotEmpty()) item { Section("Waiting, the oldest first") }
                    items(d.waiting, key = { it.id }) { r ->
                        Waits(r, "${left(r.dueAt)} left") {
                            Push("Take it", { session.call { session.api.post("/v1/team/reviews/${r.id}/take"); load.again(); session.open(Route.WriteReview(r.id)) } }, look = if (r == d.waiting.first()) Look.Main else Look.Quiet, enabled = d.mine.isEmpty(), height = 40.dp)
                        }
                    }
                    if (d.waiting.isNotEmpty()) item { Text("These people paid to be heard. Take one when you have time for the whole song: it's yours for ${d.holdHours} hours, then it goes back into the line.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                } else {
                    if (d.shortlist.isEmpty()) item { Empty(Glyph.Award, "Nothing on the shortlist", "Whoever writes a review can put the song up for featuring. It lands here, with the review beside it.") }
                    items(d.shortlist, key = { it.id }) { r ->
                        val review = r.review ?: return@items
                        Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Waits(r, "Put up by ${review.by?.label ?: "the team"}, ${ago(review.at)}")
                            ReviewCard(session, review, r.track, mine = false)
                            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if ((session.me?.team ?: 0) > 1) Push("Not this time", { session.call { session.api.delete("/v1/team/shortlist/${review.id}"); load.again() } }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
                                if (session.me?.canCurate == true) Push("Feature it", { session.call { session.api.post("/v1/admin/feature", "trackId" to r.track.id, "on" to true); load.again(); session.message = "${r.track.title} is featured" } }, Modifier.weight(1f), look = Look.Fame, icon = Glyph.Award, height = 42.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private class FormPart(val id: String, val name: String, val ask: String, val steps: List<String>)
private class FormKind(val id: String, val name: String, val parts: List<FormPart>)
private class Writing(val what: ToReview, val heard: Long, val need: Long, val lyrics: String, val goingFor: String, val kind: String, val form: List<FormKind>?) {
    companion object {
        fun from(o: JSONObject): Writing {
            val r = o.getJSONObject("review")
            return Writing(
                ToReview.from(r), r.optLong("heardMs"), r.optLong("needMs"), r.optString("lyrics"), r.optString("goingFor"), r.optString("kind"),
                o.optJSONObject("form")?.list("kinds") { k -> FormKind(k.optString("id"), k.optString("name"), k.list("parts") { p -> FormPart(p.optString("id"), p.optString("name"), p.optString("ask"), p.strings("steps")) }) },
            )
        }
    }
}

/** What is written so far. It stays on this phone until it is sent, whatever happens to the app. */
private data class Draft(val kind: String? = null, val marks: Map<String, Int> = emptyMap(), val words: Map<String, String> = emptyMap(), val moments: List<ReviewMoment> = emptyList(), val best: String = "", val fix: String = "", val feature: Boolean = false) {
    fun json(kindOr: String) = JSONObject().put("kind", kind ?: kindOr).put("marks", JSONObject(marks)).put("words", JSONObject(words))
        .put("moments", JSONArray(moments.filter { it.text.isNotBlank() }.map { JSONObject().put("at", it.at).put("text", it.text.trim()) })).put("best", best).put("fix", fix).put("feature", feature)
    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("reviews", Context.MODE_PRIVATE)
        fun load(c: Context, id: String): Draft = runCatching {
            val o = JSONObject(prefs(c).getString(id, null) ?: return Draft())
            val marks = o.getJSONObject("marks"); val words = o.getJSONObject("words")
            Draft(o.str("kind")?.ifEmpty { null }, marks.keys().asSequence().associateWith { marks.getInt(it) }, words.keys().asSequence().associateWith { words.getString(it) }, o.list("all") { ReviewMoment(it.optLong("at"), it.optString("text")) }, o.optString("best"), o.optString("fix"), o.optBoolean("feature"))
        }.getOrDefault(Draft())
        fun keep(c: Context, id: String, d: Draft?) = prefs(c).edit().apply {
            if (d == null) remove(id) else putString(id, d.json("").put("all", JSONArray(d.moments.map { JSONObject().put("at", it.at).put("text", it.text) })).toString())
        }.apply()
    }
}

/** Hear it, and then write about it. */
@Composable
fun WriteReviewPage(session: SocialSession, id: String) {
    val context = LocalContext.current
    val load = session.load("write-$id") { Writing.from(session.api.get("/v1/team/reviews/$id")) }
    var newer by remember { mutableStateOf<Writing?>(null) }
    var f by remember { mutableStateOf(Draft.load(context, id)) }
    var sending by remember { mutableStateOf(false) }
    fun put(d: Draft) { f = d; Draft.keep(context, id, d) }
    val player = session.player
    val key = "review:$id"
    val on = player.current == key
    val d = newer ?: load.value
    DisposableEffect(Unit) { onDispose { if (player.current == key) player.release() } }
    // How far it was heard is the server's to say; here is only told where the song is.
    LaunchedEffect(on, player.playing, d?.form != null) {
        while (on && player.playing && d != null && d.form == null) {
            delay(4_000)
            session.quietly { session.api.post("/v1/team/reviews/$id/ping", "positionMs" to player.positionMs) }?.let { newer = Writing.from(it) }
        }
    }
    if (d == null) return Page("Review", session, close = true) { Ready(load) {} }
    val t = d.what.track
    val kinds = d.form
    val kind = f.kind ?: d.kind
    val form = kinds?.firstOrNull { it.id == kind }
    Page(t.title, session, "by ${t.artist.label}, ${left(d.what.dueAt)} left", close = true, actions = {
        MoreMenu(listOf("Give it back" to {
            session.ask("Give it back?", "It goes back into the line, for somebody else on the team.", "Give it back") { session.call { session.api.delete("/v1/team/reviews/$id"); Draft.keep(context, id, null); session.back() } }
        }))
    }) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(if (on && player.playing) Glyph.Pause else Glyph.Play, if (on && player.playing) "Pause" else "Play", {
                    if (on) player.toggle() else t.audio?.let { player.play(key, session.api.url(it), session.api.authHeaders(), lengthMs = t.durationMs) }
                }, size = 48.dp, back = Colors.up)
                Spacer(Modifier.width(12.dp))
                Waveform(t.peaks, t.id, if (on) player.progress else 0f, Modifier.weight(1f).height(44.dp), onSeek = if (form != null && on) { x -> player.seekTo((x * player.durationMs).toLong()) } else null)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val at = if (on) player.positionMs else 0
                Text(clock(at), style = Type.tiny, modifier = Modifier.weight(1f))
                if (form != null) TextAction("Mark ${clock(at)}", { put(f.copy(moments = (f.moments + ReviewMoment(at, "")).sortedBy { it.at })) }) else Text("The page to write on opens in ${clock((d.need - d.heard).coerceAtLeast(0))}", style = Type.tiny, modifier = Modifier.padding(end = 10.dp))
                Text(clock(t.durationMs), style = Type.tiny)
            }
            if (form == null) Bar(d.heard.toFloat() / d.need.coerceAtLeast(1), color = Colors.warn)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (form == null || kinds == null) Panel {
                Text("Hear all of it first", style = Type.title)
                Text("They paid to be heard. The clock runs while the song plays, and jumping ahead doesn't count.", style = Type.body.copy(color = Colors.dim))
                if (d.goingFor.isNotBlank()) { Text("What they were going for", style = Type.small); Text(d.goingFor, style = Type.body) }
                if (d.lyrics.isNotBlank()) { Text("Lyrics", style = Type.small); Text(d.lyrics, style = Type.body) }
            } else {
                Chips(kinds.map { it.name }, kinds.indexOf(form), { put(f.copy(kind = kinds[it].id)) })
                for (p in form.parts) Panel {
                    Text(p.name, style = Type.title)
                    Text(p.ask, style = Type.small)
                    p.steps.forEachIndexed { i, s ->
                        val picked = f.marks[p.id] == i + 1
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { put(f.copy(marks = f.marks + (p.id to i + 1))) }.semantics { role = Role.RadioButton; selected = picked }.padding(horizontal = 4.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${i + 1}", style = Type.title.copy(color = if (picked) Colors.warn else Colors.dim), textAlign = TextAlign.Center, modifier = Modifier.width(24.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s, style = Type.body.copy(color = if (picked) Colors.text else Colors.dim, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                            if (picked) Icon(Glyph.Check, Colors.warn, 18.dp)
                        }
                    }
                    Input(f.words[p.id] ?: "", { put(f.copy(words = f.words + (p.id to it))) }, "About this song, in a sentence or two", maxLength = 600, lines = 2, back = Colors.raised)
                }
                Panel {
                    Text("Moments", style = Type.title)
                    Text("At least one. Play the song and tap Mark up there when it comes.", style = Type.small)
                    f.moments.forEachIndexed { i, m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(clock(m.at), style = Type.title.copy(color = Colors.warn), modifier = Modifier.width(48.dp))
                            Input(m.text, { v -> put(f.copy(moments = f.moments.mapIndexed { n, x -> if (n == i) x.copy(text = v) else x })) }, "What happens there", Modifier.weight(1f), maxLength = 200, back = Colors.raised)
                            IconButton(Glyph.Close, "Take it out", { put(f.copy(moments = f.moments.filterIndexed { n, _ -> n != i })) }, size = 36.dp, icon = 18.dp, tint = Colors.dim)
                        }
                    }
                }
                Panel {
                    Text("The best thing about it", style = Type.title)
                    Input(f.best, { put(f.copy(best = it)) }, "So they keep it", maxLength = 600, lines = 2, back = Colors.raised)
                    Text("The one thing to fix first", style = Type.title)
                    Input(f.fix, { put(f.copy(fix = it)) }, "Something they can do", maxLength = 600, lines = 2, back = Colors.raised)
                }
                SwitchRow("Put this up for featuring?", f.feature, about = "It goes on the shortlist, with your review beside it. The artist sees that", g = Glyph.Award) { put(f.copy(feature = it)) }
            }
        }
        if (form != null) {
            val open = form.parts.firstOrNull { f.marks[it.id] == null || f.words[it.id].isNullOrBlank() }?.name ?: when { f.moments.none { it.text.isNotBlank() } -> "A moment in the song"; f.best.isBlank() -> "The best thing"; f.fix.isBlank() -> "The one thing to fix"; else -> null }
            Push(if (sending) "Sending" else if (open != null) "Still open: $open" else "Send it to ${t.artist.label}", {
                sending = true
                session.call {
                    try {
                        session.api.post("/v1/team/reviews/$id", f.json(kind))
                        Draft.keep(context, id, null)
                        session.back()
                        session.refreshMe()
                        session.message = "${t.artist.label} has your review"
                    } finally { sending = false }
                }
            }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), look = Look.Fame, enabled = open == null && !sending, height = 52.dp)
        }
    }
}
