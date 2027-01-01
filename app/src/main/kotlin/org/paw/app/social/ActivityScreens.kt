package org.paw.app.social

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import org.paw.app.ui.Colors

// What happened while you were away, what waits for your answer, and songs
// passed back and forth.

/** A notice in words: *stars* mark what stands out. */
fun Notice.line(): String {
    val name = who?.label ?: "Someone"
    val by = "*$name*" + if (more == 1) " and one other" else if (more > 1) " and $more others" else ""
    val song = "*${title?.ifBlank { null } ?: if (trackId != null) "your photo" else "your song"}*"
    val said = if (body.isBlank()) "" else ": ${body.replace("*", "")}"
    fun place(s: String) = when (s.toIntOrNull()) { 1 -> "first"; 2 -> "second"; 3 -> "third"; else -> "${s}th" }
    return when (kind) {
        "like" -> "$by liked $song"
        "react" -> "$by threw ${emoji(body)} at $song"
        "comment" -> "$by on ${if (trackId != null) song else "your battle"}$said"
        "reply" -> "$by answered you$said"
        "comment_like" -> "$by liked what you said on $song"
        "mention" -> "$by mentioned you$said"
        "feat" -> "$by put you on $song"
        "feat_ask" -> "$by says you're on $song. Say yes, and it's on your page"
        "feat_yes" -> "$by is on $song now"
        "follow" -> "$by follows you now"
        "judged" -> if (more > 0) "${more + 1} judges heard $song$said" else "A judge heard $song$said"
        "helpful" -> "$by found your words on $song helpful. That's a credit for you"
        "mix" -> "*Your week* has new songs. They stay until Monday"
        "milestone" -> "$song passed *${body.toIntOrNull()?.let { "%,d".format(it) } ?: body} plays*"
        "featured" -> "$song is *featured* now"
        "verified" -> "You're *verified*. The tick is on your name"
        "signed_in" -> "Someone signed in on *$body*. If that wasn't you, change your password"
        "friend_joined" -> "$by joined with your invite"
        "friend_posted" -> "$by posted a first song. You get $body credits for bringing them"
        "beat_used" -> "$by made $song on your beat *$body*"
        "beat_saved" -> "$by saved your beat *$body*"
        "beatday_won" -> "$song came *${place(body)}* on the beat of the day"
        "chart_won" -> "$song finished the week in *${place(body)} place*"
        "clash_won" -> "*${body.ifBlank { "Your crew" }}* won the crew clash"
        "contest_won" -> "You came *${place(body.substringBefore('|'))}* in *${body.substringAfter('|')}*"
        "called_out" -> "$by calls you out" + if (body.isNotBlank()) ": *${body.replace("*", "")}*" else ""
        "battle_on" -> "$by answered. Voting is open"
        "battle_declined" -> "$by passed on your battle"
        "battle_expired" -> "$by didn't answer in time"
        "battle_won" -> "You *won* against $by, $body%"
        "battle_lost" -> "$by took this one, you got $body%"
        "battle_draw" -> "You and $by came out even"
        "shared_ask" -> "$by wants you on the song *$body*"
        "shared_yes" -> "$by is in on *$body*"
        "shared_want" -> "$by would like to join *$body*"
        "shared_let_in" -> "$by let you in on *$body*"
        "shared_turn" -> "$by would like a turn on *$body*. Save and leave the studio when you're done"
        "shared_saved" -> "$by worked on *$body*. The studio may be free"
        "shared_words" -> "$by wrote lyrics for *$body*. They go in with the next save"
        "shared_posted" -> "*$body* is out, with you on it"
        "shared_off" -> "$by called off *$body*"
        "cypher_ask" -> "$by wants you on the cypher *$body*"
        "cypher_in" -> "$by took a spot in *$body*"
        "cypher_verse" -> "$by sent a verse for *$body*"
        "cypher_ready" -> "Every verse for *$body* is in. Put it together"
        "cypher_again" -> "$by would like another take for *$body*"
        "cypher_posted" -> "The cypher *$body* is up, with you on it"
        "cypher_off" -> "$by called off the cypher *$body*"
        "collab_new" -> "$by started *$body* with you"
        "collab_ask" -> "$by wants to make *$body* with you"
        "collab_yes" -> "$by is in on *$body*"
        "collab_turn" -> "$by passed *$body* back. It's your turn"
        "collab_done" -> "$by marked *$body* as done"
        "crew_ask" -> "$by wants to join your crew$said"
        "crew_in" -> "You're in *$body*"
        "crew_joined" -> "$by joined *$body*"
        "crew_owner" -> "*$body* is yours to run now"
        "crew_push" -> "$by put $song in Hot with the crew's push"
        "review" -> "$by wrote a review of $song"
        "problem" -> "$by reported a problem$said"
        "member" -> "You're a member for *$body days*. $by gave it to you"
        "bought" -> if (body.isBlank()) "Thank you. You're a *member* now" else "Thank you. *$body credits* are yours"
        "gifted" -> "$by gave you *${long(body)}* of membership"
        "gifted_quiet" -> "Somebody gave you *${long(body)}* of membership"
        "gift_sent" -> "Thank you. $by is a *member* now, and hears about it"
        "sentup" -> "$by sent $song to *Hot*"
        "teamreview" -> "$by from the team reviewed $song" + if (body == "shortlist") ", and put it on the *shortlist for featuring*" else ""
        "teamreview_late" -> body.split('|').let { "${if (it.getOrNull(1) == "gone") "$song came down before the team got to it" else "The team didn't get to $song in time"}. You got *${it[0]} credits* back" }
        "teamreview_new" -> "An artist asked for a *team review*"
        "teamreview_helped" -> "$by says your review of $song helped"
        "card" -> "Your card didn't go through for your *membership*. Change it to stay a member"
        "fraud" -> "$by may have paid with a *stolen card*. Refund it in Stripe before the bank takes it back"
        "title" -> "You have a new title: *${body.replace("*", "")}*"
        "gift" -> "$by gave you *${body.substringBefore('|')} credits*" + body.substringAfter('|', "").let { if (it.isNotBlank()) ": ${it.replace("*", "")}" else "" }
        "session" -> body.split('|').let { (heard, of, back) -> if (back == "0") "All *$of judges* heard $song" else "*$heard of $of* judges heard $song. You got *$back credits* back" }
        "barvis" -> if (body == "full") "Barvis read $song line by line" else "Barvis listened to $song"
        "barvis_back" -> "Barvis couldn't read $song. " + if ((body.toIntOrNull() ?: 0) > 0) "You got *$body credits* back" else "Your free one is still there"
        "radio" -> "$song is on *Deivox Radio*" + if (body.isNotBlank()) ": ${body.replace("*", "")}" else ""
        "shelf" -> "$song is on the Deivox playlist *${body.replace("*", "")}*"
        "role" -> when (body) { "mod" -> "$by made you a *mod*. The shield on your page has your tools"; "admin" -> "$by made you an *admin*. The shield on your page has your tools"; else -> "$by made you a *reviewer*. Team reviews are in the menu on your page" }
        "role_music" -> if (body == "curator") "$by made you a *Music Curator*. On the website you can feature a song from its page" else "$by made you an *Official Judge*"
        "reports" -> "Something was *reported*. Take a look"
        "team" -> teamWords(body)
        else -> "$by did something new"
    }
}

/** Where a notice leads, in the words [SocialSession.follow] knows. */
fun Notice.target(): String = when (kind) {
    "called_out", "battle_on", "battle_declined", "battle_expired", "battle_won", "battle_lost", "battle_draw" -> "battle:$ref"
    "collab_new", "collab_ask", "collab_yes", "collab_turn", "collab_done" -> "collab:$ref"
    "shared_ask", "shared_yes", "shared_want", "shared_let_in", "shared_turn", "shared_saved", "shared_words", "shared_off" -> if (ref != null) "collab:$ref" else ""
    "cypher_ask", "cypher_in", "cypher_verse", "cypher_ready", "cypher_again", "cypher_off" -> if (ref != null) "cypher:$ref" else ""
    "crew_ask", "crew_in", "crew_joined", "crew_owner", "clash_won" -> "crew:$ref"
    "follow", "friend_joined", "friend_posted" -> "user:${who?.handle}"
    "mix" -> "station:week"
    "beat_saved" -> "beat:$ref"
    "sentup" -> "track:$trackId"
    "gifted", "gift_sent" -> "user:${who?.handle}"
    "gifted_quiet" -> "membership"
    "teamreview", "teamreview_late" -> "getfeedback:$trackId"
    "teamreview_new", "teamreview_helped" -> "teamreviews"
    "contest_won" -> "contest:$ref"
    "judged", "review" -> "feedback:$trackId"
    "signed_in" -> "devices"
    "problem" -> "problems"
    "member" -> "membership"
    "verified" -> "me"
    "bought", "card" -> "membership"
    "fraud" -> "user:${who?.handle}"
    "gift" -> "career"
    "title" -> "titles"
    "shelf" -> "playlist:$ref"
    "reports" -> "reports"
    "role" -> if (body == "reviewer") "teamreviews" else "team"
    "role_music" -> if (body == "curator") "top" else "judge"
    "session" -> "feedback:$trackId"
    "barvis", "barvis_back" -> "listened:$trackId"
    // Hidden things open for whoever made them; the rest is in the rules.
    "team" -> if (trackId != null) "track:$trackId" else "rules"
    else -> if (trackId != null) "track:$trackId" else if (ref != null) "battle:$ref" else ""
}

@Composable
private fun Lined(text: String) {
    Text(buildAnnotatedString { text.split('*').forEachIndexed { i, part -> if (i % 2 == 1) withStyle(SpanStyle(color = Colors.text, fontWeight = FontWeight.SemiBold)) { append(part) } else append(part) } }, style = Type.body.copy(color = Color(0xFFC3CADF), fontSize = 14.5.sp), maxLines = 4, overflow = TextOverflow.Ellipsis)
}

private fun long(days: String) = when (days) { "30" -> "a month"; "7" -> "a week"; else -> "$days days" }

private fun glyphOf(kind: String): Pair<Glyph, Color> = when {
    kind == "sentup" -> Glyph.Rocket to Colors.warn
    kind == "title" -> Glyph.Award to Colors.warn
    kind.startsWith("teamreview") -> Glyph.Shield to Colors.warn
    kind.startsWith("gift") -> Glyph.Star to Colors.warn
    kind.startsWith("battle") || kind == "called_out" -> Glyph.Battle to BattleColor
    kind.startsWith("collab") || kind.startsWith("feat") && kind != "featured" -> Glyph.Handshake to FeatColor
    kind.startsWith("crew") -> Glyph.Group to HiringColor
    kind.startsWith("cypher") -> Glyph.Mic to CypherColor
    kind.startsWith("beat") && kind != "beatday_won" -> Glyph.Beat to Colors.on
    kind.endsWith("_won") || kind == "milestone" || kind == "featured" -> Glyph.Trophy to Colors.warn
    kind == "judged" || kind == "helpful" || kind == "review" -> Glyph.Gem to Colors.warn
    kind == "like" || kind == "comment_like" -> Glyph.LikeFilled to Colors.accent
    kind == "react" -> Glyph.Fire to Color(0xFFFF9A4D)
    kind == "comment" || kind == "reply" || kind == "mention" -> Glyph.Comment to Color(0xFF45A6F5)
    kind == "follow" || kind.startsWith("friend") -> Glyph.Follow to Colors.accent
    kind == "signed_in" -> Glyph.Phone to Colors.on
    kind == "verified" -> Glyph.Verified to Colors.on
    kind == "problem" -> Glyph.Info to Colors.warn
    kind == "card" || kind == "fraud" -> Glyph.Info to Colors.red
    kind == "radio" -> Glyph.Radio to Colors.warn
    kind == "mix" -> Glyph.Headphones to Colors.accent
    kind == "shelf" -> Glyph.List to Colors.warn
    kind == "session" -> Glyph.Gem to Colors.warn
    kind.startsWith("barvis") -> Glyph.Ear to Colors.accent
    kind == "gift" || kind == "bought" || kind == "member" -> Glyph.Star to Colors.warn
    kind == "role_music" -> Glyph.Award to Colors.warn
    kind == "team" || kind == "role" -> Glyph.Shield to Colors.warn
    kind == "reports" -> Glyph.Flag to Colors.red
    else -> Glyph.Bell to Colors.dim
}

@Composable
fun ActivityPage(session: SocialSession) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val pages = session.pages("activity") { session.api.activity(it) }
    val asked = session.load("invites") { Asks(session.api.battles("mine").first.filter { it.status == "open" && it.yourSide != "by" }, session.api.collabs().filter { it.asked || it.yourTurn }, session.api.tags(), session.api.sharedSongs("mine").filter { it.you == "asked" }, session.api.cyphers("mine").filter { it.you == "asked" }) }
    // Looking at it is reading it.
    Work(pages.items?.firstOrNull()?.id) { if (pages.items != null) { session.quietly { session.api.post("/v1/activity/seen") }; session.unreadActivity = 0 } }
    val invites = asked.value?.let { it.battles.size + it.collabs.size + it.tags.size + it.shared.size + it.cyphers.size } ?: 0
    Page("Activity", session) {
        Tabs(listOf("You", if (invites > 0) "Invites ($invites)" else "Invites"), tab, { tab = it }, color = Colors.warn)
        if (tab == 0) {
            val list = rememberLazyListState()
            MoreNearEnd(list, pages)
            Pull(pages.busy, { pages.again() }) {
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 30.dp)) {
                    item { AskToNotify(session) }
                    val items = pages.items
                    if (items == null) item { if (pages.failed != null && !pages.busy) Empty(Glyph.Refresh, "Didn't load", pages.failed ?: "", "Try again", Look.Quiet) { pages.again() } else Waiting() }
                    else if (items.isEmpty()) item { Empty(Glyph.Bell, "Nothing yet", "Likes, judges, call-outs and answers show up here.") }
                    else {
                        val now = System.currentTimeMillis()
                        fun part(n: Notice) = if (now - n.at < 24 * 3600_000L) "Today" else if (now - n.at < 7 * 24 * 3600_000L) "This week" else "Earlier"
                        for ((title, those) in items.groupBy { part(it) }) {
                            item(key = title) { Text(title, style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp)) }
                            items(those, key = { it.id }) { NoticeRow(session, it) }
                        }
                    }
                }
            }
        } else Pull(asked.busy, { asked.again() }) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 10.dp)) {
                val w = asked.value
                if (w == null) item { Ready(asked) {} }
                else if (invites == 0) item { Empty(Glyph.Handshake, "Nobody's waiting on you", "Call-outs, invites to work together and songs you're on land here.") }
                else {
                    items(w.tags, key = { "tag ${it.id}" }) { t -> Box(Modifier.padding(bottom = 10.dp)) { AskedOn(session, t, song = true) { asked.again() } } }
                    items(w.battles, key = { it.id }) { b ->
                        Box(Modifier.padding(bottom = 10.dp)) {
                            Panel(onClick = { session.open(Route.BattlePage(b.id)) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    b.by?.artist?.let { Face(it, 46.dp) }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) { Text("${b.by?.artist?.label} calls you out", style = Type.title); Text("${left(b.answerBy)} to answer", style = Type.small.copy(color = Colors.warn)) }
                                    if (b.by?.audio != null) PlayDisc(session.player.current == b.by.id && session.player.playing, 44.dp, Modifier.clickable { session.play(b.by) }, back = Colors.up)
                                }
                                Push("Answer it", { session.answer(b) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Mic)
                            }
                        }
                    }
                    items(w.shared, key = { it.id }) { SharedRow(it, session) }
                    items(w.cyphers, key = { it.id }) { CypherRow(it, session) }
                    items(w.collabs, key = { it.id }) { c -> Box(Modifier.padding(bottom = 10.dp)) { CollabCard(session, c) { asked.again() } } }
                }
            }
        }
    }
}
private data class Asks(val battles: List<Battle>, val collabs: List<Collab>, val tags: List<Track>, val shared: List<Shared>, val cyphers: List<Cypher>)

@Composable
private fun NoticeRow(session: SocialSession, n: Notice) {
    val (g, color) = glyphOf(n.kind)
    Row(
        Modifier.fillMaxWidth().background(if (n.fresh) Colors.accent.copy(alpha = 0.09f).compositeOver(Colors.bg) else Colors.bg).clickable { session.follow(n.target()) }.padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp)) {
            if (n.who != null) Face(n.who, 46.dp) { session.open(Route.ProfilePage(n.who.handle)) }
            else Box(Modifier.size(46.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(g, color, 21.dp) }
            if (n.who != null) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(Colors.bg).padding(2.dp).clip(CircleShape).background(color.copy(alpha = 0.3f).compositeOver(Colors.raised)), contentAlignment = Alignment.Center) { Icon(g, Color.White, 10.dp) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Lined(n.line()); Text(ago(n.at), style = Type.tiny) }
        if (n.trackId != null) { Spacer(Modifier.width(10.dp)); Cover(n.cover, n.trackId, Modifier.size(50.dp), corner = 8.dp) }
    }
}

/** Offers phone notifications once, where it makes sense. */
@Composable
private fun AskToNotify(session: SocialSession) {
    val context = LocalContext.current
    var hidden by remember { mutableStateOf(session.flag("notify_asked") || PulseJob.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> hidden = true; session.flag("notify_asked", true); if (ok) PulseJob.schedule(context) }
    if (hidden || android.os.Build.VERSION.SDK_INT < 33) return
    Row(Modifier.fillMaxWidth().background(Colors.panel).padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyph.Bell, Colors.warn, 24.dp)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) { Text("Hear about it on your phone", style = Type.title); Text("Call-outs, messages and what judges say", style = Type.small) }
        Push("Turn on", { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) }, height = 38.dp)
        IconButton(Glyph.Close, "Not now", { hidden = true; session.flag("notify_asked", true) }, tint = Colors.dim, size = 40.dp, icon = 16.dp)
    }
}

// Working on a song together -------------------------------------------------

@Composable
private fun CollabCard(session: SocialSession, c: Collab, again: () -> Unit) {
    val other = if (session.isMe(c.owner)) c.partner else c.owner
    Panel(onClick = { session.open(Route.CollabPage(c.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            other?.let { Face(it, 46.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(c.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("with ${other?.label ?: "someone"}  ·  " + when { c.asked -> "wants you in"; c.status == "asked" -> "waiting for a yes"; c.status == "done" -> "done"; c.status == "declined" -> "they passed"; c.yourTurn -> "your turn"; else -> "their turn" }, style = Type.small.copy(color = if (c.asked || c.yourTurn) Colors.warn else Colors.dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Glyph.Right, Colors.dim, 18.dp)
        }
        if (c.asked) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val answer = { yes: Boolean -> session.call { session.api.post("/v1/collabs/${c.id}/answer", "yes" to yes); again(); if (yes) session.open(Route.CollabPage(c.id)) }; Unit }
            Push("Not now", { answer(false) }, Modifier.weight(1f), look = Look.Quiet, height = 42.dp)
            Push("I'm in", { answer(true) }, Modifier.weight(1f), height = 42.dp)
        }
    }
}

@Composable
fun CollabScreen(session: SocialSession, id: String) {
    val load = session.load("collab-$id") { session.api.collab(id) }
    val context = LocalContext.current
    val c = load.value
    fun send(file: File, name: String, kind: String) = session.call {
        val type = when (file.extension.lowercase()) { "wav" -> "audio/wav"; "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; else -> "audio/ogg" }
        session.message = "Sending ${name.take(30)}"
        session.api.upload("/v1/collabs/$id/files?kind=$kind&name=${SocialApi.q(name)}", file, type)
        load.again()
        session.message = "It's in"
    }
    Page(c?.title ?: "Song together", session, c?.let { "with ${(if (session.isMe(it.owner)) it.partner else it.owner)?.label}" }, actions = {
        if (c != null && c.status == "open") MoreMenu(listOf("It's done" to { session.ask("Is ${c.title} done?", "The files stay for 30 more days, then they're deleted. Save what you need.", "It's done", danger = false) { session.call { session.api.post("/v1/collabs/$id/done"); load.again() } } }))
    }) {
        Ready(load) { x ->
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
                item {
                    val (text, color) = when { x.asked -> "They want you in on this" to Colors.warn; x.status == "asked" -> "Waiting for a yes" to Colors.dim; x.status == "done" -> "Done" to Colors.green; x.status == "declined" -> "They passed on this one" to Colors.dim; x.yourTurn -> "Your turn" to Colors.warn; else -> "Their turn. You'll hear when it's back" to Colors.dim }
                    Text(text, style = Type.title.copy(color = color), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (x.files.isEmpty()) item { Empty(Glyph.Music, "Nothing in it yet", if (x.yourTurn) "Put a beat, a stem or a take in and pass it on." else "The first file will be here soon.") }
                items(x.files.asReversed(), key = { it.id }) { f ->
                    val key = "beat:${f.id}"
                    val beat = Beat(f.id, f.name, f.from ?: Person("?"), "", "", null, "", 0, null, "", 0, 0, 0, f.at, f.download, false, f.mine)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(Colors.panel).padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlayDisc(session.player.current == key && session.player.playing, 42.dp, Modifier.clickable { session.play(beat) }, back = Colors.up)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${when (f.kind) { "beat" -> "Beat"; "stem" -> "Stem"; else -> "Take" }}  ·  ${f.from?.label ?: ""}  ·  ${"%.1f MB".format(f.bytes / 1e6)}  ·  ${ago(f.at)}", style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        MoreMenu(buildList {
                            add("Open in the studio" to { session.recordOn(beat.copy(id = ""), null, f.name.substringAfterLast('.', "wav")) })
                            add("Save to Downloads" to { session.call { val at = saveToDownloads(context, session.api, f.download, f.name, "audio/*"); session.message = "Saved to $at" } })
                            if (f.mine && x.status == "open") add("!Take it out" to { session.call { session.api.delete("/v1/collabs/$id/files/${f.id}"); load.again() } })
                        }, Glyph.Dots, Colors.dim, 42.dp)
                    }
                }
            }
            if (x.asked) Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val answer = { yes: Boolean -> session.call { session.api.post("/v1/collabs/$id/answer", "yes" to yes); load.again() }; Unit }
                Push("Not now", { answer(false) }, Modifier.weight(1f), look = Look.Quiet)
                Push("I'm in", { answer(true) }, Modifier.weight(1f))
            }
            if (x.yourTurn) Column(Modifier.background(Colors.panel).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Push("Put something in", { session.show { close -> PutIn(session, close, ::send) } }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Plus)
                Push("Pass it over", { session.call { session.api.post("/v1/collabs/$id/pass"); load.again(); session.message = "Passed on" } }, Modifier.fillMaxWidth(), enabled = x.files.isNotEmpty())
            }
        }
    }
}

@Composable
private fun PutIn(session: SocialSession, close: () -> Unit, send: (File, String, String) -> Unit) {
    var kind by remember { mutableIntStateOf(2) }
    val kinds = listOf("beat", "stem", "take")
    val file = rememberSoundPick(session) { close(); send(it.file, it.name, kinds[kind]) }
    val mixes = rememberMixes(session)
    SheetBody("Put something in") {
        Chips(listOf("A beat", "A stem", "A take"), kind, { kind = it })
        MenuRow("A file on this phone", Glyph.Upload) { file() }
        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) { for (x in mixes.orEmpty().take(20)) MixRow(x) { close(); send(x.file, "${x.song}.${x.file.extension}", kinds[kind]) } }
    }
}
