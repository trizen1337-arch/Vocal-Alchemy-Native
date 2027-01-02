package org.paw.app.social

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.paw.app.ui.Colors

// One sheet for the team, the same wherever it is opened: picking what's good
// on top, keeping the place clean below, and what was done before at the end.
// It shows only what this member of the team may do; the server decides that,
// and checks it again when it's done.

private val Danger = Color(0xFFFF8A8F)

/** What a thing is called in the team's sheet and in what people are told. */
internal fun thing(type: String): String = when (type) {
    "track" -> "song"
    "room_message", "message" -> "message"
    "room" -> "chat"
    "user" -> "account"
    "quiet_page" -> "quiet page"
    else -> type
}

/** What a picture is called, by where it stands. */
internal fun pictureWords(which: String, type: String): String = when (which) {
    "avatar" -> "profile picture"
    "banner" -> if (type == "crew") "crew banner" else "banner"
    "cover" -> "cover"
    else -> if (type == "crew") "crew picture" else "picture"
}

private fun reasonWords(key: String) = REASONS.firstOrNull { it.first == key }?.second ?: key

/** What the team did, in words. The note says how long or why. */
internal fun Deed.words(): String {
    val it = if (name.isNotBlank()) name else "a ${thing(type)}"
    val key = note.substringBefore(' ')
    val given = note.endsWith(" granted")
    return when (action) {
        "hide" -> "hid $it"
        "restore" -> "put $it back"
        "remove" -> "took $it down"
        "picture_off" -> "took a picture off $it"
        "picture_on" -> "put a picture back on $it"
        "dismiss" -> "found nothing wrong with $it"
        "warn" -> if (type == "user") "warned $it" else "gave a warning about $it"
        "mute" -> if (type == "user") "muted $it" else "muted someone over $it"
        "unmute" -> if (type == "user") "unmuted $it" else "unmuted someone over $it"
        "ban" -> if (type == "user") "banned $it" else "banned someone over $it"
        "unban" -> if (type == "user") "let $it back in" else "let someone back in"
        "radio" -> "put $it on the radio"
        "unradio" -> "took $it off the radio"
        "spotlight" -> "featured the artist behind $it"
        "unspotlight" -> "ended the artist feature for $it"
        "feature" -> "featured $it"
        "unfeature" -> "took $it off Featured"
        "shelf" -> "put $it on a Deivox playlist"
        "kidshelf" -> "put $it on the shelf for children"
        "unkidshelf" -> "took $it off the shelf for children"
        "young_ok" -> "approved the guardian agreement for $it"
        "young_no" -> "sent $it back to ask a parent again"
        "official" -> "made $it a Deivox playlist"
        "unofficial" -> "gave $it back as a normal playlist"
        "beatday" -> "made $it the beat of the day"
        "verify" -> "verified $it"
        "unverify" -> "took the tick off $it"
        "member" -> "changed the membership of $it"
        "role" -> "changed what $it can do"
        "credits" -> "gave credits to $it"
        "reset_password" -> "made a reset code for $it"
        "contest" -> "opened the contest $it"
        "uncontest" -> "deleted the contest $it"
        "news" -> "wrote the news $it"
        "unnews" -> "deleted the news $it"
        "style" -> "changed how Barvis hears a style"
        "music" -> "said what $it sounds like"
        "editorial_permission" -> if (given) "made $it ${if (roleName(key).first() in "AEIOUaeiou") "an" else "a"} ${roleName(key)}" else "took ${roleName(key)} off $it"
        "editorial_title" -> if (given) "gave $it the title ${roleName(key)}" else "took the title ${roleName(key)} off $it"
        "age_hold" -> "put $it on hold to look at their age"
        "age_reviewed" -> "settled the age of $it"
        "review" -> "reviewed $it"
        "unshortlist" -> "took $it off the shortlist"
        "unshelf" -> "took $it off a Deivox playlist"
        "unpitch" -> "cleared $it from what people sent in"
        "battle_week" -> "picked $it as the battle of the week"
        "edit_contest" -> "changed the contest $it"
        "edit_news" -> "changed the news $it"
        "problem_done" -> "closed a problem"
        "problem_open" -> "opened a problem again"
        "release" -> "told people of a new version"
        "unrelease" -> "took back word of a version"
        "test_song" -> "set $it aside to check judges with"
        "untest_song" -> "put $it back where people hear it"
        "enrollment_policy" -> "changed how people join"
        "editorial_reward_policy" -> "changed what reviews and judging earn"
        else -> "$action, $it"
    }
}

/** Said already, in the line above it. */
private val SAID = setOf("editorial_permission", "editorial_title", "enrollment_policy", "editorial_reward_policy")

/** The note of a deed, with the reason in words. */
internal fun Deed.why(): String = when (if (action == "role") note else "") {
    "mod" -> "Now a mod"
    "admin" -> "Now an admin"
    "reviewer" -> "Now a reviewer"
    "user" -> "Nothing special any more"
    else -> note.split(": ").joinToString(": ") { p -> REASONS.firstOrNull { it.first == p }?.second ?: Regex("(\\d+) h").matchEntire(p)?.let { howLong(it.groupValues[1].toInt()) } ?: if (action.startsWith("picture_") && p in setOf("avatar", "banner", "cover", "picture")) pictureWords(p, type).replaceFirstChar { it.uppercase() } else p }
}

private fun howLong(hours: Int) = if (hours == 1) "an hour" else if (hours < 48) "$hours hours" else "${hours / 24} days"

/** What the team tells someone: action|type|reason|hours, or which picture|name|note. */
internal fun teamWords(body: String): String {
    val p = body.split('|') + List(6) { "" }
    val what = "your ${thing(p[1])}" + if (p[4].isNotBlank() && p[1] != "user") " *${p[4].replace("*", "")}*" else ""
    val why = listOf(if (p[2].isNotBlank()) reasonWords(p[2]) else "", p[5].replace("*", "")).filter { it.isNotBlank() }.joinToString(". ")
    val told = when (p[0]) {
        "hide" -> "The team hid $what"
        "remove" -> "The team took down $what"
        "restore" -> "${what.replaceFirstChar { it.uppercase() }} is back up"
        "picture_off" -> "The team took down ${if (p[1] == "user") "your ${pictureWords(p[3], p[1])}" else "the ${pictureWords(p[3], p[1])} of $what"}"
        "picture_on" -> if (p[1] == "user") "Your ${pictureWords(p[3], p[1])} is back up" else "The ${pictureWords(p[3], p[1])} of $what is back up"
        "warn" -> "*A warning from the team*" + if (p[1] != "user") " about $what" else ""
        "mute" -> "You're *muted for ${howLong(p[3].toIntOrNull() ?: 24)}*. You can listen, but not post or write"
        "unmute" -> "You can post and write again"
        "test_song" -> "The team set $what aside to check judges with. Only you and the team see it until it's back"
        "untest_song" -> "${what.replaceFirstChar { it.uppercase() }} is back where people hear it"
        else -> "The team looked at $what"
    }
    return if (why.isBlank()) told else "$told: $why"
}

/** What the team can do about something. [then] runs when it was changed, so the page behind looks again. */
fun SocialSession.teamTools(type: String, id: String, then: () -> Unit = {}) {
    val again = { then(); blockTurn++; refreshMe(); Unit }
    fun act(action: String, done: String, vararg more: Pair<String, Any?>) = guarded {
        api.post("/v1/admin/actions", "action" to action, "targetType" to type, "targetId" to id, *more)
        message = done
        again()
    }
    show { close ->
        val load = load("team-$type-$id") { api.teamCard(type, id) }
        val c = load.value
        Column(Modifier.heightIn(max = 620.dp).verticalScroll(rememberScrollState())) {
            SheetBody(
                when { c == null -> "Team tools"; type == "user" -> c.who; c.name.isNotBlank() -> c.name; else -> "This ${thing(type)}" },
                c?.let { if (type == "user") standing(it) else listOfNotNull("by ${it.who}", when (it.status) { "hidden" -> "hidden now"; "removed" -> "down now"; else -> null }).joinToString(", ") },
            ) {
                Ready(load) { x ->
                    if (x.text.isNotBlank()) Text("“${x.text}”", style = Type.body, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp))
                    if (x.reports > 0) Panel(back = Colors.warn.copy(alpha = 0.14f)) {
                        Text("${count(x.reports, "report")}: ${x.reasons.joinToString(", ") { reasonWords(it) }}", style = Type.title)
                        for (n in x.notes) Text("“$n”", style = Type.small)
                        if (x.can("dismiss")) Push(if (x.status == "hidden") "It's fine, put it back" else "It's fine", { close(); if (x.status == "hidden") act("restore", "It's back up") else act("dismiss", "Closed") }, Modifier.fillMaxWidth(), look = Look.Quiet, height = 42.dp)
                    }
                    Picking(this@teamTools, type, id, x, load, then, close)
                    if (type == "track" && (me?.team ?: 0) > 1) {
                        val flags = this@teamTools.load("features") { api.features() }.value
                        if (flags?.kidsShelf == true) {
                            val shelf = this@teamTools.load("kids-shelf") { api.get("/v1/shelf") }.value
                            if (shelf != null) {
                                val there = shelf.list("songs") { it.optString("id") }.contains(id)
                                if (there) MenuRow("Take it off the shelf for children", Glyph.Trash) {
                                    close(); guarded { api.delete("/v1/shelf/$id"); forgetKept("kids-shelf"); again() }
                                } else if (x.status == "live") MenuRow("Put it on the shelf for children", Glyph.Music, about = "Only after listening to all of it") {
                                    close()
                                    ask("Put it on the shelf for children?", "Anybody hears it there without an account, children too. Only when you listened to all of it: no explicit words, nothing sexual, no drugs or weapons, nothing about where someone lives.", "I heard it all", danger = false) {
                                        guarded { api.put("/v1/shelf/$id", "heard" to true); forgetKept("kids-shelf"); again() }
                                    }
                                }
                            }
                        }
                    }
                    if (x.can("untest")) {
                        Section("Set aside")
                        MenuRow("Put it back where people hear it", Glyph.Refresh, about = "It's set aside to check judges with, and nobody else sees it") { close(); guarded { api.post("/v1/admin/calibration", "trackId" to id, "on" to false); message = "It's back"; again() } }
                    }
                    if (type != "user" && (x.can("hide") || x.can("restore") || x.can("remove"))) {
                        Section("The ${thing(type)}")
                        if (x.can("hide")) MenuRow(if (x.status == "hidden") "Keep it hidden" else "Hide it", Glyph.Eye, about = "Nobody sees it until it's put back. ${x.who} hears why") { why("Why hide it?", "Hide it") { r, n -> act("hide", "It's hidden", "reason" to r, "note" to n) } }
                        if (x.can("restore")) MenuRow("Put it back", Glyph.Refresh, about = "Everyone sees it again") { close(); act("restore", "It's back up") }
                        if (x.can("remove")) MenuRow("Take it down for good", Glyph.Trash, color = Danger, about = if (type == "track" || type == "beat") "Its files are deleted after 30 days" else null) { why("Why take it down?", "Take it down", danger = true) { r, n -> act("remove", "It's down", "reason" to r, "note" to n) } }
                    }
                    if (x.pictures.isNotEmpty()) {
                        Section(if (x.pictures.size == 1) "Its picture" else "Pictures")
                        for (p in x.pictures) TeamPictureRow(type, p, x.can(if (p.off) "picture_on" else "picture_off")) {
                            if (p.off) { close(); act("picture_on", "It's back up", "which" to p.which) }
                            else why("Why take it off?", "Take it off") { r, n -> act("picture_off", "It's off", "which" to p.which, "reason" to r, "note" to n) }
                        }
                    }
                    People(this@teamTools, type, x, close, again, ::act)
                    x.why?.let { Text(it, style = Type.small, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) }
                    if (x.log.isNotEmpty()) {
                        Section("What the team did")
                        for (d in x.log) DeedLine(d)
                    }
                }
            }
        }
    }
}

/** One picture as it stands there, or as the team took it off, and what can be done about it. */
@Composable
private fun TeamPictureRow(type: String, p: TeamPicture, can: Boolean, then: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Picture(p.path, Modifier.height(64.dp).width(if (p.which == "banner") 128.dp else 64.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(pictureWords(p.which, type).replaceFirstChar { it.uppercase() }, style = Type.title)
            Text(if (p.off) "Off. Its file is deleted after 30 days" else "Everyone sees it", style = Type.small)
        }
        if (can) TextAction(if (p.off) "Put it back" else "Take it off", then)
    }
}

private fun standing(c: TeamCard): String = listOfNotNull(
    c.handle?.let { "@$it" },
    when (c.role) { "owner" -> "the owner"; "admin" -> "an admin"; "mod" -> "a mod"; "reviewer" -> "a reviewer"; else -> null },
    c.since?.let { "here since ${day(it, "d MMM yyyy")}" },
    c.mutedUntil?.let { "muted for ${left(it)} more" },
    if (c.banned) "banned" else null,
).joinToString(", ")

/** What's worth hearing: the radio, Featured, Deivox's playlists, the beat of the day. */
@Composable
private fun Picking(session: SocialSession, type: String, id: String, c: TeamCard, load: Load<TeamCard>, then: () -> Unit, close: () -> Unit) {
    if (c.own && !c.can("radio") && !c.can("feature")) Text("You have a part in this one, so someone else on the team has to pick it.", style = Type.small, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    if (listOf("radio", "shelf", "beatday", "feature").none(c::can) && !c.canSpotlight) return
    Section("Pick it")
    if (c.can("radio")) {
        fun radio(on: Boolean, note: String? = null) = session.call {
            if (on) session.api.put("/v1/radio/$id", "note" to note) else session.api.delete("/v1/radio/$id")
            load.again(); then()
            session.message = if (on) "It's on Deivox Radio" else "It's off the radio"
        }
        SwitchRow("Deivox Radio", c.onRadio, about = if (c.onRadio && c.radioNote.isNotBlank()) "“${c.radioNote}”" else "Plays for everyone who tunes in", g = Glyph.Radio) { radio(it) }
        if (c.onRadio && !c.own) Row(Modifier.padding(start = 44.dp)) { TextAction(if (c.radioNote.isBlank()) "Say why you picked it" else "Change what you said", { session.askLine("Why this one?", "Listeners see it while it plays", c.radioNote, maxLength = 140, lines = 2) { radio(true, it.ifBlank { null }) } }) }
    }
    if (c.canSpotlight) {
        fun spotlight(on: Boolean, note: String = "") = session.call {
            session.api.post("/v1/admin/spotlight", "trackId" to id, "on" to on, "note" to note)
            load.again(); then()
            session.message = if (on) "Artist featured for 7 days" else "Artist feature ended"
        }
        SwitchRow("Feature artist", c.spotlightNote != null, about = c.spotlightNote ?: "Show this song on Discover for 7 days. Replaces their current feature.", g = Glyph.Star) { on ->
            if (!on) spotlight(false)
            else session.askLine("Why this artist?", "Introduce them to listeners", maxLength = 140, lines = 2) { spotlight(true, it) }
        }
    }
    if (c.can("feature")) SwitchRow("Featured song", c.featured, about = "Stays in Featured until someone explicitly revokes it", g = Glyph.Award) { on ->
        fun change() = session.call { session.api.post("/v1/admin/feature", "trackId" to id, "on" to on); load.again(); then(); session.message = if (on) "Featured" else "Not featured any more" }
        if (on) change()
        else session.ask("Revoke recognition?", "This removes the song from Featured and records who revoked it.", "Revoke recognition") { change() }
    }
    if (c.can("shelf")) MenuRow("Add to a playlist", Glyph.AddToList, about = if (c.shelves.isEmpty()) "One of Deivox's, or your own" else "On ${c.shelves.joinToString(", ")}", arrow = true) { session.call { session.addToPlaylist(session.api.track(id)) } }
    if (c.can("beatday")) MenuRow("Beat of the day", Glyph.Calendar, about = "In place of the one that is on today") { close(); session.call { session.api.post("/v1/admin/beatday", "beatId" to id); then(); session.message = "It's the beat of the day" } }
}

/** About whoever it belongs to. */
@Composable
private fun People(session: SocialSession, type: String, c: TeamCard, close: () -> Unit, again: () -> Unit, act: (String, String, Array<out Pair<String, Any?>>) -> Unit) {
    val name = c.who
    val rows = listOf("warn", "mute", "unmute", "ban", "unban", "verify", "member", "credits", "role", "reset").any { c.can(it) }
    if (!rows) return
    fun go(action: String, done: String, vararg more: Pair<String, Any?>) = act(action, done, more)
    if (type != "user") Section(name)
    val before = listOfNotNull(if (c.warned > 0) count(c.warned, "warning") else null, if (c.taken > 0) "${count(c.taken, "thing")} hidden or taken down" else null)
    if (before.isNotEmpty()) Text("In the last 90 days: ${before.joinToString(", ")}", style = Type.small.copy(color = Colors.warn), modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    if (c.can("warn")) MenuRow("Send a warning", Glyph.Flag, about = "They read it in their activity, and it's from the team, not from you") { session.why("What's the warning about?", "Send it") { r, n -> go("warn", "They've been warned", "reason" to r, "note" to n) } }
    if (c.can("mute")) MenuRow("Mute", Glyph.Mute, about = "They can listen, but not post or write") { session.muteFor(name) { h, r, n -> go("mute", "$name is muted", "hours" to h, "reason" to r, "note" to n) } }
    if (c.can("unmute")) MenuRow("Unmute", Glyph.Mic, about = c.mutedUntil?.let { "${left(it)} are left" }) { close(); go("unmute", "$name can post again") }
    if (c.can("ban")) MenuRow("Ban", Glyph.Block, color = Danger, about = "Signed out everywhere, until an admin lifts it") { session.ask("Ban $name?", "They're signed out everywhere and can't come back until you lift it. Whatever they were trusted with here ends too, and doesn't come back by itself.", "Ban them") { go("ban", "Banned") } }
    if (c.can("unban")) MenuRow("Lift the ban", Glyph.Follow) { close(); go("unban", "They can sign in again") }
    val handle = c.handle ?: return
    if (type != "user") { MenuRow("Everything about $name", Glyph.Person, arrow = true) { c.personId?.let { session.teamTools("user", it) } }; return }
    if (c.can("verify")) SwitchRow("Verified", c.verified, about = "The tick beside their name", g = Glyph.Verified) { on -> close(); session.call { session.api.post("/v1/admin/verify", "handle" to handle, "on" to on); again(); session.message = if (on) "Verified" else "The tick is gone" } }
    if (c.can("member")) MenuRow("Give membership", Glyph.Star, about = c.memberUntil?.let { "A member until ${day(it, "d MMMM")}" }, arrow = true) { session.giveMembership(name, handle, c.memberUntil != null, again) }
    if (c.can("verify") && session.me?.titlesOn == true) MenuRow("Give a title", Glyph.Award, about = "Of the week, of the year, or Ambassador", arrow = true) { session.giveTitle(name, handle, again) }
    if (c.can("credits")) MenuRow("Give credits", Glyph.Wallet, about = c.credits?.let { "They have $it" }, arrow = true) { session.giveCredits(name, handle, again) }
    if (c.can("role")) MenuRow("What they can do here", Glyph.Shield, about = when (c.role) { "admin" -> "An admin"; "mod" -> "A mod"; else -> if (c.helps) "Has a role in the music" else "Nothing special" }, arrow = true) { close(); session.whatTheyCanDo(handle, c.role, again) }
    if (c.can("reset")) MenuRow("Help them back in", Glyph.Key, about = "Makes a reset code that works for a day") { session.ask("Make a reset code for @$handle?", "Be sure it's really them who asked. Whoever has this code can take the account.", "Make it", danger = false) { session.resetCode(handle) } }
}

@Composable
internal fun DeedLine(d: Deed, onClick: (() -> Unit)? = null) {
    val row: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${d.by} ${d.words()}", style = Type.body, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Text(ago(d.at), style = Type.tiny)
            }
            if (d.note.isNotBlank() && d.action !in SAID) Text(d.why(), style = Type.small)
        }
    }
    if (onClick == null) row() else Box(Modifier.fillMaxWidth().clickable(onClick = onClick)) { row() }
}

/** A reason, and a word to go with it. The person reads both. */
internal fun SocialSession.why(title: String, yes: String, danger: Boolean = false, then: (String, String?) -> Unit) = show { close ->
    var reason by remember { mutableIntStateOf(-1) }
    var note by remember { mutableStateOf("") }
    val some = REASONS.filter { it.first != "self_harm" }
    SheetBody(title, "They're told the reason, and never who decided.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Reasons(some.map { it.second }, reason) { reason = it }
            Input(note, { note = it }, "A word to them. You can leave this empty", maxLength = 90, lines = 2, capitals = true)
            Push(yes, { close(); then(some[reason].first, note.trim().ifEmpty { null }) }, Modifier.fillMaxWidth(), look = if (danger) Look.Danger else Look.Main, enabled = reason >= 0)
        }
    }
}

@Composable
private fun Reasons(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column { options.forEachIndexed { i, o -> Row(Modifier.fillMaxWidth().clickable { onSelect(i) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Text(o, style = Type.title.copy(color = if (i == selected) Colors.text else Colors.dim), modifier = Modifier.weight(1f)); if (i == selected) Icon(Glyph.Check, Colors.accent, 20.dp) } } }
}

private fun SocialSession.muteFor(name: String, then: (Int, String, String?) -> Unit) = show { _ ->
    SheetBody("Mute $name for how long?", "It ends by itself.") {
        for ((hours, text) in listOf(1 to "An hour", 24 to "A day", 168 to "A week", 720 to "30 days")) MenuRow(text, Glyph.Clock, arrow = true) { why("Why mute them?", "Mute them") { r, n -> then(hours, r, n) } }
    }
}

private fun SocialSession.giveCredits(name: String, handle: String, then: () -> Unit) = show { close ->
    var n by remember { mutableStateOf("50") }
    var note by remember { mutableStateOf("") }
    SheetBody("Credits for $name", "A thank-you, a prize, or making good on something. They get a note about it.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Labeled("Credits", n, { x -> n = x.filter { it.isDigit() } }, maxLength = 4, type = KeyboardType.Number)
            Labeled("What for", note, { note = it }, maxLength = 140, capitals = true)
            Push("Give them", { close(); guarded { api.post("/v1/admin/credits", "handle" to handle, "credits" to n.toInt(), "note" to note.trim().ifEmpty { null }); message = "$name got $n credits"; then() } }, Modifier.fillMaxWidth(), enabled = (n.toIntOrNull() ?: 0) > 0)
        }
    }
}

/** Makes the code and shows it once. */
internal fun SocialSession.resetCode(handle: String) = guarded {
    val r = api.post("/v1/admin/password-reset", "handle" to handle)
    val code = r.optString("code")
    show {
        val context = LocalContext.current
        SheetBody("Reset code for @${r.optString("handle")}", "Works once, for a day.") {
            Text(code, style = Type.h1, modifier = Modifier.padding(horizontal = 20.dp))
            Push("Copy it", { copy(context, code); message = "Copied" }, Modifier.fillMaxWidth().padding(20.dp), look = Look.Quiet)
        }
    }
}
