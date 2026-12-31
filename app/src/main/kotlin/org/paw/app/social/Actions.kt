package org.paw.app.social

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// What can be done with a song, a person or a battle from anywhere: the menus
// and the sheets they open.

/** The ⋯ of a song. */
fun SocialSession.trackMenu(t: Track): List<Pair<String, () -> Unit>> = buildList {
    val mine = isMe(t.artist)
    if (!signedIn) { add("Sign in" to { open(Route.Account) }); return@buildList }
    if (!t.isPhoto && t.audio != null && !t.battleOnly) {
        if (nowPlaying != null && player.current != t.id) { add("Play it next" to { queueUp(t, true) }); add("Add to the queue" to { queueUp(t, false) }) }
        add("Station from this song" to { open(Route.StationPage("song:${t.id}")) })
    }
    if (!t.isPhoto) add("Add to a playlist" to { addToPlaylist(t) })
    add("Send in a chat" to { shareInChat("track:${t.id}") })
    if (mine) {
        add("Edit" to { open(Route.EditTrack(t.id)) })
        if (!t.isPhoto && !t.battleOnly) {
            add("Pitch to Deivox playlists" to {
                ask("Submit for playlist review?", "This replaces your pending pitch. The team chooses songs for official playlists. Submission is free.", "Submit", danger = false) {
                    call { api.post("/v1/pitches/${t.id}"); message = "Sent for playlist review" }
                }
            })
            add("Start a battle with it" to { show { close -> BattleWith(this@trackMenu, t, close) } })
            add("Get judged on this one" to { call { api.put("/v1/judge/for", "trackId" to t.id); message = "Your listens go to ${t.title} now" } })
            add((if (me?.pinned?.id == t.id) "Take off the top of my page" else "Pin to my page") to {
                call { me = Profile.from(api.patch("/v1/me", "pinnedTrackId" to if (me?.pinned?.id == t.id) org.json.JSONObject.NULL else t.id).getJSONObject("user")); message = "Done" }
            })
            add("Get feedback" to { open(Route.GetFeedback(t.id)) })
            add("Get more judges" to { moreJudges(t) })
        }
        add("!Delete" to {
            ask("Delete ${if (t.isPhoto) "this photo" else t.title}?", "It goes for everyone, with its plays, likes and comments. The song in your studio stays.", "Delete") {
                call { api.delete("/v1/tracks/${t.id}"); if (nowPlaying?.id == t.id) stopPlaying(); gone += t.id; message = "Deleted"; if ((stack.lastOrNull() as? Route.TrackPage)?.id == t.id) back() }
            }
        })
    } else {
        if (t.feats.any { isMe(it) }) add("Take me off this song" to { ask("Take your name off?", "The song stays up without you on it.", "Take me off") { call { api.delete("/v1/tracks/${t.id}/feat"); message = "You're off it" } } })
        if (!t.isPhoto && !t.battleOnly) add("Send it to Hot" to { pushToHot(t) })
        if (!t.isPhoto) add("Call ${t.artist.label} to battle" to { open(Route.GetVerse(Goal.CallOut(t.artist.handle))) })
        add("Report" to { report("track", t.id) })
    }
    if (me?.isTeam == true) add("Team tools" to { teamTools("track", t.id) })
}

/** Everyone on a song with several artists. */
fun SocialSession.peopleOf(t: Track) = show { close -> SheetBody("On this song") {
    // Asked, and looking for themselves here: this is where they say yes.
    if (now(t).asksYou) Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { AskedOn(this@peopleOf, t, song = false) { close() } }
    for (p in t.people) PersonRow(p, this@peopleOf, follow = false)
    for (g in t.guests) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { NameSpot() }
        Spacer(Modifier.width(12.dp))
        Column { Text(g, style = Type.title); Text("Not on Deivox", style = Type.small) }
    }
} }

// Sharing --------------------------------------------------------------------

/** Sends a song into a chat, or out of the app as a link anyone can hear. */
fun SocialSession.share(t: Track) {
    if (!signedIn) return open(Route.Account)
    show { close ->
        val context = LocalContext.current
        val s = now(t)
        val mine = isMe(t.artist)
        SheetBody("Share ${if (t.isPhoto) "this photo" else t.title}") {
            MenuRow("Send in a chat", Glyph.Chat) { close(); shareInChat("track:${t.id}") }
            if (!s.isPhoto && (s.link != null || mine)) {
                fun withSongLink(use: (String) -> Unit) {
                    call {
                        val song = if (s.link != null) s else fresh(Track.from(api.put("/v1/tracks/${s.id}/share").getJSONObject("track")))
                        val url = publicSongLink(song.id, song.publicShareUrl, song.link)
                        if (url == null) {
                            message = "The song link isn't available. Try again."
                            return@call
                        }
                        close()
                        use(url)
                    }
                }
                val description = if (s.link != null) "Plays for anyone who opens it, without an account"
                    else "Makes a page where anyone can hear it, without an account"
                MenuRow("Send a link", Glyph.Share, about = description) {
                    withSongLink { sendOut(context, "${s.title} by ${s.names()}\n$it") }
                }
                MenuRow("Copy the link", Glyph.Copy, about = if (s.link == null) description else null) {
                    withSongLink { copy(context, it); message = "Copied" }
                }
            }
            if (s.link != null && mine) MenuRow("Take the link down", Glyph.Close, about = "The page stops working for everyone who has it") { call { fresh(Track.from(api.delete("/v1/tracks/${t.id}/share").getJSONObject("track"))); close(); message = "The link is gone" } }
            if (s.link == null && !mine && !t.isPhoto) Text("${t.artist.label} hasn't opened this one to people outside Deivox.", style = Type.small, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
    }
}

fun SocialSession.shareProfile(profile: Profile) {
    val mine = isMe(profile.person)
    show { close ->
        val context = LocalContext.current
        val url = profile.publicProfileUrl
        SheetBody("Share artist profile") {
            if (url != null) {
                MenuRow("Send a link", Glyph.Share) { close(); sendOut(context, url) }
                MenuRow("Copy the link", Glyph.Copy) { close(); copy(context, url); message = "Copied" }
                if (mine) MenuRow("Take the link down", Glyph.Close) {
                    call { api.delete("/v1/me/public-profile"); close(); refreshMe() }
                }
            } else if (mine) {
                Text("A public artist page shows your display name, artwork and the songs you’ve shared publicly.",
                    style = Type.small, modifier = Modifier.padding(horizontal = 20.dp))
                MenuRow("Make a public profile link", Glyph.Share) {
                    call {
                        val link = api.put("/v1/me/public-profile").str("url")
                        close(); refreshMe(); shareProfile(profile.copy(publicProfileUrl = link))
                    }
                }
            }
        }
    }
}

fun sendOut(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        copy(context, text)
        android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
    }
}

fun copy(context: Context, text: String) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Deivox", text))

fun openLink(context: Context, url: String) {
    try { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: android.content.ActivityNotFoundException) { /* no browser on this phone */ }
}

/** Picks a chat for [what] ("track:t_1") and sends it there with a word if there is one. */
fun SocialSession.shareInChat(what: String) {
    if (!signedIn) return open(Route.Account)
    show { close ->
        var note by remember { mutableStateOf("") }
        val sent = remember { mutableStateMapOf<String, Boolean>() }
        val chats = load("share-chats") { api.chats() }
        SheetBody("Send to") {
            Input(note, { note = it }, "Say something with it", Modifier.padding(horizontal = 16.dp), maxLength = 500, capitals = true)
            Column(Modifier.padding(top = 8.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Ready(chats) { list ->
                    if (list.rows.isEmpty()) Text("No chats yet. Start one from someone's page.", style = Type.small, modifier = Modifier.padding(20.dp))
                    for (row in list.rows) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (row.room != null) Emblem(row.room.picture, row.room.name, 42.dp) else row.person?.let { Face(it, 42.dp) }
                        Spacer(Modifier.width(12.dp))
                        Text(row.room?.name ?: row.person?.label ?: "", style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        val done = sent[row.key] == true
                        Push(if (done) "Sent" else "Send", {
                            sent[row.key] = true
                            scope.launch {
                                try {
                                    val path = row.room?.let { "/v1/rooms/${it.id}/messages" } ?: "/v1/messages/${SocialApi.q(row.person!!.handle)}"
                                    api.post(path, "body" to note.trim().ifEmpty { null }, "attach" to what)
                                } catch (e: IOException) { sent.remove(row.key); message = e.message }
                            }
                        }, look = if (done) Look.Quiet else Look.Main, enabled = !done, height = 38.dp)
                    }
                }
            }
            Push("Done", close, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), look = Look.Quiet)
        }
    }
}

// Playlists ------------------------------------------------------------------

fun SocialSession.addToPlaylist(t: Track) {
    if (!signedIn) return open(Route.Account)
    show { close ->
        val lists = load("lists-with-${t.id}") { api.listsFor(t.id) }
        SheetBody("Add to a playlist") {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                MenuRow("New playlist", Glyph.Plus) { newPlaylist(t.id) }
                Ready(lists) { (mine, ours) ->
                    fun toggled(list: List<Playlist>, id: String) = list.map { if (it.id == id) it.copy(has = !it.has, songs = it.songs + if (it.has) -1 else 1) else it }
                    // Deivox's own come first for the team: that's where everyone finds a song.
                    val team = me?.isTeam == true
                    if (team) MenuRow("New Deivox playlist", Glyph.Shield, about = "Everyone sees it, and the team fills it together", tint = Colors.warn) { newPlaylist(t.id, official = true) }
                    for (p in (if (team) ours else emptyList()) + mine) Row(
                        Modifier.fillMaxWidth().clickable {
                            lists.value = toggled(mine, p.id) to toggled(ours, p.id)
                            call { api.set("/v1/playlists/${p.id}/tracks/${t.id}", !p.has) }
                        }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistArt(p, Modifier.size(46.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(count(p.songs, "song"), style = Type.small)
                        }
                        if (p.official) { Tag("Deivox", Colors.warn, Glyph.Shield); Spacer(Modifier.width(10.dp)) }
                        Icon(if (p.has) Glyph.Check else Glyph.Plus, if (p.has) Colors.on else Colors.dim, 22.dp)
                    }
                }
            }
            Push("Done", close, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), look = Look.Quiet)
        }
    }
}

fun SocialSession.newPlaylist(first: String? = null, official: Boolean = false) = askLine(if (official) "New Deivox playlist" else "New playlist", "Name it", yes = "Make it") { name ->
    if (name.isNotEmpty()) call {
        val p = Playlist.from(api.post("/v1/playlists", "title" to name, "official" to official).getJSONObject("playlist"))
        if (first != null) { api.put("/v1/playlists/${p.id}/tracks/$first"); message = "Added to $name" } else open(Route.PlaylistPage(p.id))
    }
}

// Being seen -----------------------------------------------------------------

/** A day at the front of Hot, for your song or somebody else's: with a free send, and when those are used, for credits. */
fun SocialSession.pushToHot(t: Track) = show { close ->
    val desk = load("push-${t.id}") { api.pushDesk(t.id) }
    val mine = isMe(t.artist)
    val who = t.artist.label
    SheetBody("Send ${t.title} to Hot") {
        Ready(desk) { d ->
            val ends = d.endsAt ?: d.running[t.id]
            Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ends != null) { Text("It's in Hot now, for ${left(ends)} more.", style = Type.body.copy(color = Colors.dim)); return@Column }
                if (!d.allowed) { Text("$who would rather send their songs themselves.", style = Type.body.copy(color = Colors.dim)); return@Column }
                Text(
                    "For ${d.hours} hours ${if (mine) "your song" else "it"} gets fresh places near the top of Hot. " + if (d.freeEach > 1) "As a member you have ${d.freeEach} free sends a week." else "Everyone has one free send a week, whoever they are.",
                    style = Type.body.copy(color = Colors.dim),
                )
                if (!mine) Text("It counts as your send, and $who hears that it was you.", style = Type.small)
                if (d.available && d.freeOk) {
                    Push(if (d.freeEach > 1) "Use a free send" else "Use this week's free send", { close(); push(t, false) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Fire)
                    if (d.freeEach > 1) Text("${d.freeLeft} of ${d.freeEach} left this week.", style = Type.small)
                    return@Column
                }
                Text(if (d.available) "$who had enough free sends from others this week" else if (d.freeEach > 1) "Your free sends are used" else "Your free send is used", style = Type.title)
                Text("${if (d.freeEach > 1 && !d.available) "New ones come" else "A new one comes"} ${day(d.nextAt, "EEEE")}. You can send it now for ${d.cost} credits.", style = Type.small)
                when {
                    d.left == 0 -> Text("That was the last one for credits this week.", style = Type.small)
                    !d.room -> Text("Hot has too few songs right now for a boost to show. Your credits stay with you.", style = Type.small)
                    d.credits < d.cost -> Missing(this@pushToHot, d.cost, d.credits) { desk.again() }
                    else -> {
                        Push("Send it for ${d.cost} credits", { close(); push(t, true) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Rocket)
                        Text("You have ${d.credits}. ${count(d.left, "send")} for credits left this week.", style = Type.small)
                    }
                }
                Text("A boost gets one place in five and is marked as one. Its plays count for ${if (mine) "you" else "them"}, but for no chart.", style = Type.small)
                if (d.freeEach < d.memberEach) Push("Members have ${d.memberEach} free sends a week", { close(); open(Route.MembershipPage) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Star)
            }
        }
    }
}

private fun SocialSession.push(t: Track, paid: Boolean) = call {
    api.post("/v1/tracks/${t.id}/push", "with" to if (paid) "credits" else null)
    message = "${t.title} is in Hot"
    refreshMe()
}

/** More ears from judges: a session with a promise, or extra listens as they come. */
fun SocialSession.moreJudges(t: Track) = show { close ->
    val desk = load("session-${t.id}") { api.sessionDesk(t.id) }
    fun spend(cost: Int, what: String, about: String, go: suspend () -> Unit) = ask(what, "$about It takes $cost of your ${count(desk.value?.credits ?: 0, "credit")}.", "Yes, get them", danger = false) { call { go(); refreshMe() } }
    SheetBody("More judges for ${t.title}") {
        Ready(desk) { d ->
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val on = d.running
                if (on != null) {
                    Text("Your judge session is on", style = Type.title)
                    Bar(on.heard.toFloat() / on.judges.coerceAtLeast(1), color = Colors.warn, height = 7.dp)
                    Text("${on.heard} of ${on.judges} judges heard it, ${left(on.endsAt)} to go. If some are missing at the end, you get their credits back.", style = Type.small)
                } else {
                    Text("Judge session", style = Type.title)
                    Text("Free first listens go first. Your session runs for ${d.hours} hours. For every judge that's missing you get the credits back.", style = Type.body.copy(color = Colors.dim))
                    for (s in d.sizes) Push("${s.judges} judges for ${s.credits} credits", {
                        spend(s.credits, "Get ${s.judges} judges?", "They hear it within ${d.hours} hours, or you get credits back.") { api.post("/v1/tracks/${t.id}/session", "judges" to s.judges); message = "Your judge session is on" }
                    }, Modifier.fillMaxWidth(), enabled = s.open && d.credits >= s.credits, look = Look.Fame, icon = Glyph.Gem)
                    if (d.sizes.none { it.open }) Text("There aren't enough judges around for a session yet. It opens when ${d.sizes.firstOrNull()?.judges} of them can hear you.", style = Type.small)
                    else if (d.sizes.any { !it.open }) Text("${d.around} judges can hear you right now, so the bigger ones have to wait.", style = Type.small)
                    d.last?.let { Text(if (it.back > 0) "Last time ${it.heard} of ${it.judges} judges heard it, and ${it.back} credits came back." else "Last time all ${it.judges} judges heard it.", style = Type.small) }
                }
                Text(if (d.feedbackOnly) "Sessions and extra listens give you feedback. These scores stay out of charts and contests." else "Judges aren't told that you paid.", style = Type.small)
                Text("Extra listens", style = Type.title, modifier = Modifier.padding(top = 6.dp))
                Text("One credit brings one more judge, whenever one comes by.", style = Type.body.copy(color = Colors.dim))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in listOf(5, 10, 20)) Push("$n", { spend(n, "Get $n more listens?", "They come one by one, without a set time.") { api.post("/v1/tracks/${t.id}/listens", "count" to n); message = "$n more judges will hear it" } }, Modifier.weight(1f), enabled = d.credits >= n, look = Look.Quiet)
                }
                Text("You have ${count(d.credits, "credit")}.", style = Type.small)
                if (d.credits < 5) Push("Judge songs to earn credits", { close(); open(Route.Judge) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Gem)
            }
        }
    }
}

/** Starts a battle with a song that is up already. */
@Composable
private fun BattleWith(session: SocialSession, t: Track, close: () -> Unit) {
    var who by remember { mutableStateOf("") }
    SheetBody("Battle with ${t.title}", "Call someone out by name, or leave it empty and anyone can step up.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HandleInput(session, who) { who = it }
            Push(if (who.isBlank()) "Open it to anyone" else "Call them out", {
                close()
                session.call {
                    val b = session.api.post("/v1/battles", "trackId" to t.id, "to" to who.trim().removePrefix("@").lowercase().ifEmpty { null }).getJSONObject("battle")
                    session.open(Route.BattlePage(b.getString("id")))
                }
            }, Modifier.fillMaxWidth(), icon = Glyph.Battle)
        }
    }
}

/** A handle, with the people it could mean as it is typed. */
@Composable
fun HandleInput(session: SocialSession, value: String, placeholder: String = "@handle", onChange: (String) -> Unit) {
    val start = value.trim().removePrefix("@").lowercase()
    val found = if (start.isEmpty()) null else session.load("suggest-$start") { session.api.suggest(start) }
    Column {
        Input(value, onChange, placeholder, maxLength = 21, lead = Glyph.Person)
        for (p in found?.value.orEmpty().filter { it.handle != start }.take(4)) Row(
            Modifier.fillMaxWidth().clickable { onChange("@${p.handle}") }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Face(p, 34.dp)
            Spacer(Modifier.width(10.dp))
            Name(p, Modifier.weight(1f, fill = false))
            Text("  @${p.handle}", style = Type.small, maxLines = 1)
        }
    }
}

/** One person, looked for while you type. [onYes] gets the handle. */
fun SocialSession.askWho(title: String, yes: String, about: String? = null, onYes: (String) -> Unit) = show { close ->
    var who by remember { mutableStateOf("") }
    val handle = who.trim().removePrefix("@").lowercase()
    SheetBody(title, about) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            HandleInput(this@askWho, who) { who = it }
            Push(yes, { close(); onYes(handle) }, Modifier.fillMaxWidth(), enabled = handle.isNotEmpty())
        }
    }
}

// Keeping it clean -----------------------------------------------------------

internal val REASONS = listOf(
    "spam" to "Spam", "harassment" to "Harassment or bullying", "hate" to "Hate", "sexual" to "Sexual content", "violence" to "Violence or threats", "copyright" to "It uses someone's work without permission",
    "self_harm" to "Someone may be in danger", "other" to "Something else",
)

/** Offered while the safety desk is on, and first. */
private val SAFETY = "child_safety" to "Sexual, and about someone under 18"

fun SocialSession.report(type: String, id: String) {
    if (!signedIn) return open(Route.Account)
    // Asked before the sheet opens, so that nothing jumps in under a finger. A slow line doesn't hold it up for long.
    scope.launch {
        val on = kotlinx.coroutines.withTimeoutOrNull(2_500) { quietly { api.features() } }?.safety == true
        reportSheet(type, id, if (on) listOf(SAFETY) + REASONS else REASONS)
    }
}

private fun SocialSession.reportSheet(type: String, id: String, reasons: List<Pair<String, String>>) {
    show { close ->
        var reason by remember { mutableStateOf<String?>(null) }
        var note by remember { mutableStateOf("") }
        SheetBody(if (reason == null) "What's wrong with it?" else "Anything to add?", if (reason == null) null else "A person looks at every report. They won't be told it was you.") {
            if (reason == null) Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) { for ((key, label) in reasons) MenuRow(label, arrow = true) { reason = key } }
            else Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Input(note, { note = it }, "What should we know? You can leave this empty", maxLength = 500, lines = 3)
                Push("Report it", { close(); call { api.report(type, id, reason!!, note.trim()); message = "Thank you. We'll look at it" } }, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The ⋮ of someone else's page. */
fun SocialSession.personMenu(p: Profile): List<Pair<String, () -> Unit>> = buildList {
    add("Call to battle" to { open(Route.GetVerse(Goal.CallOut(p.handle))) })
    add("Invite to collab" to { open(Route.NewCollab(p.handle)) })
    add("Message" to { open(Route.Chat(p.handle)) })
    add("Give membership" to { giftTo(p.person) })
    add("Report" to { report("user", p.person.id) })
    add((if (p.youBlocked) "Unblock" else "!Block") to {
        if (p.youBlocked) block(p.handle, false)
        else ask("Block ${p.person.label}?", "You won't see or hear each other anywhere on Deivox. They aren't told.", "Block") { block(p.handle, true) }
    })
    if (me?.isTeam == true) add("Team tools" to { teamTools("user", p.person.id) })
}

fun SocialSession.block(handle: String, on: Boolean) = call { api.set("/v1/users/${SocialApi.q(handle)}/block", on); message = if (on) "Blocked" else "Unblocked"; blockTurn++ }

/** The password again, before something that matters. */
@Composable
fun ConfirmSheet(session: SocialSession, close: () -> Unit, then: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val go = {
        busy = true
        session.scope.launch {
            try { session.confirm(password); close(); then() } catch (e: IOException) { wrong = e.message } finally { busy = false }
        }
        Unit
    }
    SheetBody("Your password", "To make sure it's you.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PasswordInput("Password", password, { password = it; wrong = null }, onDone = go)
            wrong?.let { Text(it, style = Type.small.copy(color = Colors.red)) }
            Push(if (busy) "Checking" else "Go on", go, Modifier.fillMaxWidth(), enabled = password.isNotEmpty() && !busy)
        }
    }
}
