package org.paw.app.social

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.paw.app.ui.Colors

// Who helps run Deivox, and who does what in it. A place in the team (mod,
// admin) is one thing, a role in the music another, and a title a third: any
// of them go together, and none brings another. Roles and titles are the
// owner's to give; the server checks that again. The website's is roles.js.

private val PLACES = listOf(
    Triple("user", "No place in the team", "Like everyone else here"),
    Triple("mod", "Mod", "Picks for the radio and Deivox's playlists. Hides things, warns and mutes. All of it can be undone"),
    Triple("admin", "Admin", "Also takes things down for good, bans, verifies and runs contests"),
)

private class MusicRole(val key: String, val name: String, val g: Glyph, val about: String)

private val ROLES = listOf(
    MusicRole("reviewer", "Reviewer", Glyph.Edit, "Hears the songs people paid to have reviewed, and writes to the artist"),
    MusicRole("judge", "Official Judge", Glyph.Gem, "Says who judges for Deivox. It changes nothing else until you switch judge rewards on"),
    MusicRole("curator", "Music Curator", Glyph.Award, "Picks Featured songs and 7-day spotlights, on the page of any song. In the Android app only mods and admins can do it so far"),
)
private val TITLES = listOf("founding_reviewer" to "Founding Reviewer", "founding_judge" to "Founding Judge", "founding_curator" to "Founding Curator")
private val PLACE = mapOf("owner" to "Owner", "admin" to "Admin", "mod" to "Mod")

/** What a role or a title is called, for the team's record as well. */
internal fun roleName(key: String): String = ROLES.firstOrNull { it.key == key }?.name ?: TITLES.firstOrNull { it.first == key }?.second ?: key

/** Someone who helps: their place in the team, what they were given or refused, and what they can do in the end. */
internal data class Helper(val person: Person, val role: String, val did: Int, val given: List<String>, val refused: List<String>, val can: List<String>, val titles: List<String>, val held: Boolean) {
    val inTeam get() = role == "mod" || role == "admin"

    /** What they are, in a line. Reviewing comes with a place in the team, so there it goes without saying. */
    fun words(): String = (listOfNotNull(PLACE[role]) + can.filter { it != "reviewer" || role !in PLACE }.map(::roleName)).joinToString(", ")
        .ifEmpty { if (titles.isNotEmpty()) "${titles.joinToString(", ", transform = ::roleName)}, a title only" else "Nothing special" }

    companion object {
        fun from(o: JSONObject): Helper? = Person.from(o)?.let { Helper(it, o.optString("role"), o.optInt("did"), o.strings("given"), o.strings("refused"), o.strings("can"), o.strings("titles"), o.optBoolean("held")) }
    }
}

/** Whom the owner was asked about already, and left as they are. */
private object Asked {
    private fun prefs(c: Context) = c.getSharedPreferences("helpers", Context.MODE_PRIVATE)
    fun load(c: Context): Set<String> = prefs(c).getStringSet("curators-asked", null).orEmpty().toSet()
    fun keep(c: Context, handles: Set<String>) = prefs(c).edit().putStringSet("curators-asked", handles).apply()
}

/** Everyone who helps, and what they are. */
@Composable
fun HelpersPage(session: SocialSession) {
    val owner = session.me?.owner == true
    val load = session.load("helpers") { session.api.get("/v1/admin/team?roles=1").list("people", Helper::from) }
    val add = {
        if (owner) session.askWho("Who helps?", "Go on", "Next you pick what they can do.") { session.open(Route.HelperPage(it)) }
        else session.show { close -> PlaceChoice(session, close) { load.again() } }
    }
    Page("Who helps", session, actions = { IconButton(Glyph.Plus, "Add someone", add) }) {
        Ready(load) { list ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                if (owner) item { WhoPicks(session, list) { load.again() } }
                items(list, key = { it.person.handle }) { h ->
                    val about = listOfNotNull(if (h.held) "On hold" else null, h.words(), if (h.did > 0) "${count(h.did, "thing")} done in 30 days" else null).joinToString(". ")
                    PersonRow(h.person, session, follow = false, lines = 3, about = about, trail = {
                        if (h.role != "owner" && !session.isMe(h.person) && (h.role != "admin" || owner)) TextAction("Change", { session.whatTheyCanDo(h.person.handle, h.role) { load.again() } })
                    })
                }
                if (list.size < 2) item { Empty(Glyph.Shield, "Just you so far", "A mod can pick songs and keep things clean, and everything a mod does can be undone.", "Add someone", onAction = add) }
            }
        }
    }
}

/** Mods and admins used to feature songs. Now that takes a role, so the owner is asked once about each who hasn't got it. */
@Composable
private fun WhoPicks(session: SocialSession, list: List<Helper>, again: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(Asked.load(context)) }
    val without = list.filter { it.inTeam && !it.held && "curator" !in it.can && "curator" !in it.refused && it.person.handle !in asked }
    if (without.isEmpty()) return
    Panel(Modifier.padding(vertical = 10.dp)) {
        Text("Who picks Featured songs?", style = Type.title)
        Text("That's a role of its own now. Without it, ${if (without.size == 1) "this person" else "these people"} can't feature songs or artists any more. You always can, except for songs you have a part in.", style = Type.small)
        for (h in without) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(h.person.label, style = Type.title); Text(PLACE[h.role].orEmpty(), style = Type.small) }
            Spacer(Modifier.width(10.dp))
            Push("Make curator", {
                session.guarded {
                    session.api.put("/v1/admin/editorial/${SocialApi.q(h.person.handle)}", "kind" to "permission", "key" to "curator", "enabled" to true)
                    again()
                    session.message = "${h.person.label} is a Music Curator"
                }
            }, height = 40.dp)
        }
        TextAction("Leave it at that", { asked = asked + without.map { it.person.handle }; Asked.keep(context, asked) }, color = Colors.dim)
    }
}

/** One person: their place in the team, their roles in the music, their titles. Each switch counts at once. */
@Composable
fun HelperPage(session: SocialSession, handle: String) {
    val at = "/v1/admin/editorial/${SocialApi.q(handle)}"
    val load = session.load("helper-${handle.lowercase()}") { Helper.from(session.api.get(at).getJSONObject("person")) ?: throw ApiException(404, "no_user", "Nobody by that name") }
    fun set(kind: String, key: String, on: Boolean) = session.guarded {
        val now = session.api.put(at, "kind" to kind, "key" to key, "enabled" to on).optJSONObject("person")?.let(Helper::from)
        if (now != null) load.value = now else load.again()
        session.message = if (on) "${load.value?.person?.label ?: "@$handle"}: ${roleName(key)}" else "${roleName(key)} is off"
    }
    fun place(p: Helper, role: String) {
        fun go() = session.guarded {
            session.api.post("/v1/admin/roles", "handle" to p.person.handle, "role" to role)
            load.again()
            session.message = if (role == "user") "No place in the team any more" else "${p.person.label} is ${if (role == "admin") "an admin" else "a mod"}"
        }
        if (role != "admin") go()
        else session.ask("Make ${p.person.label} an admin?", "Admins ban people, take things down for good and read what people report about the app. Only you can take it back.", "Make them an admin", danger = false) { go() }
    }
    fun nothing(p: Helper) = session.ask("Take everything off ${p.person.label}?", "Their place in the team and their roles end now. Their titles stay, and so does their account.", "Take it all off") {
        session.guarded {
            if (p.inTeam) session.api.post("/v1/admin/roles", "handle" to p.person.handle, "role" to "user")
            for (key in p.can) if (key in p.given || p.role == "reviewer") session.api.put(at, "kind" to "permission", "key" to key, "enabled" to false)
            load.again()
            session.message = "All of it is off"
        }
    }
    Page("What @${handle.lowercase()} can do", session) {
        Ready(load) { p ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                PersonRow(p.person, session, follow = false, lines = 3, about = p.words())
                if (p.role == "owner") { Text("This is the owner. There is nothing to give.", style = Type.body, modifier = Modifier.padding(16.dp)); return@Column }
                if (p.held) Panel(back = Colors.warn.copy(alpha = 0.14f)) {
                    Text("None of this works for them right now", style = Type.title)
                    Text("Their age is being looked at, or it's under 18. What you set here waits until that is settled.", style = Type.small)
                }
                Section("Their place in the team")
                Places(PLACES, if (p.inTeam) p.role else "user", Modifier.padding(horizontal = 16.dp)) { place(p, it) }
                Section("Their roles in the music")
                for (r in ROLES) {
                    val on = r.key in p.can
                    val about = if (r.key == "reviewer" && p.inTeam && r.key !in p.given) (if (on) "Comes with being ${if (p.role == "admin") "an admin" else "a mod"}. ${r.about}" else "You took this off. ${r.about}") else r.about
                    SwitchRow(r.name, on, about = about, g = r.g) { set("permission", r.key, it) }
                }
                Note("They can have any of these together. They get a note when you give one, and everything here is written down in what the team did.")
                Section("Titles")
                for ((key, name) in TITLES) SwitchRow(name, key in p.titles, g = Glyph.Medal) { set("title", key, it) }
                Note("A title is an honor. It never lets anyone do anything, and it doesn't show on their page yet.")
                if (p.inTeam || p.can.isNotEmpty()) Push("Take everything off", { nothing(p) }, Modifier.fillMaxWidth().padding(16.dp), look = Look.Danger)
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

/** One of these, with what it means under each. */
@Composable
private fun Places(options: List<Triple<String, String, String>>, now: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    Column(modifier) {
        for ((key, name, about) in options) Row(
            Modifier.fillMaxWidth().selectable(selected = key == now, role = Role.RadioButton) { if (key != now) onPick(key) }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { Text(name, style = Type.title.copy(color = if (key == now) Colors.text else Colors.dim)); Text(about, style = Type.small) }
            Spacer(Modifier.width(10.dp))
            if (key == now) Icon(Glyph.Check, Colors.accent, 20.dp) else Spacer(Modifier.width(20.dp))
        }
    }
}

/** What an admin decides: who is a mod. The rest is the owner's. */
@Composable
private fun PlaceChoice(session: SocialSession, close: () -> Unit, start: String = "", now: String = "user", then: () -> Unit = {}) {
    var who by remember { mutableStateOf(start) }
    var role by remember { mutableStateOf(if (start.isEmpty() || now == "mod") "mod" else "user") }
    SheetBody(if (start.isEmpty()) "Who helps?" else "What $start can do", "Roles in the music, titles and admins are the owner's to give.") {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (start.isEmpty()) HandleInput(session, who) { who = it }
            Places(PLACES.filter { it.first != "admin" }, role) { role = it }
            Push("Save", { close(); session.guarded { session.api.post("/v1/admin/roles", "handle" to who.trim().removePrefix("@").lowercase(), "role" to role); session.message = "Done"; then() } }, Modifier.fillMaxWidth(), enabled = who.trim().length > 2)
        }
    }
}

/** From the list, or from the team's sheet about a person. */
internal fun SocialSession.whatTheyCanDo(handle: String, role: String, then: () -> Unit) {
    if (me?.owner == true) open(Route.HelperPage(handle)) else show { close -> PlaceChoice(this, close, "@$handle", role, then) }
}
