package org.paw.app.social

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import org.paw.app.ui.Colors

// Membership: what it brings and what it takes in credits, and every way to
// come by credits. All numbers are the server's, so they can change without an
// app. What is for sale is in ShopScreen.kt.

/** What a member has, and what everyone has, in words. Null for something a newer server made up. */
private fun givesWords(g: Give): Triple<String, String?, Glyph>? = when (g.id) {
    "sends" -> Triple("${count(g.to.toInt(), "free send")} to Hot a week", "Everyone has ${g.from}", Glyph.Fire)
    "space" -> Triple("${g.to shr 30} GB for what you post", "Everyone has ${g.from shr 30} GB", Glyph.Upload)
    "uploads" -> Triple("Up to ${g.to} songs a day", "Everyone can post ${g.from}", Glyph.Music)
    "checkin" -> Triple("Double credits for checking in", null, Glyph.Calendar)
    "barvis" -> Triple("Up to ${g.to} short reviews per day", "Everyone gets it on their first. Members also have a full read free every week", Glyph.Ear)
    "ring" -> Triple("A gold ring with your own sound wave", "Around your picture, wherever people see it", Glyph.Star)
    else -> null
}

private class EarnWay(val text: String, val about: String?, val icon: Glyph, val go: SocialSession.() -> Unit)

private fun wayOf(e: Earn): EarnWay? = when (e.id) {
    "judge" -> EarnWay("Judge a song", "Up to ${e.most} a day", Glyph.Gem) { open(Route.Judge) }
    "helpful" -> EarnWay("An artist finds your words helpful", null, Glyph.Comment) { open(Route.Judge) }
    "contest" -> EarnWay("Win a contest", "Second and third get some too, and ${e.least} go to everyone who was judged", Glyph.Trophy) { open(Route.Contests) }
    "battle" -> EarnWay("Win a battle", "Up to ${e.most} a day", Glyph.Battle) { open(Route.Battles()) }
    "chart" -> EarnWay("Top the week's chart", "Second and third get some too", Glyph.Chart) { open(Route.Charts()) }
    "beatday" -> EarnWay("Win the beat of the day", "Second and third get some too", Glyph.Beat) { open(Route.BeatDayPage) }
    "clash" -> EarnWay("Win the crew clash", "For everyone in the crew", Glyph.Group) { open(Route.Charts("crews")) }
    "beatUsed" -> EarnWay("An artist makes a song on your beat", "Once for each artist", Glyph.Disc) { open(Route.PostBeat) }
    "friend" -> EarnWay("A friend you invited posts a first song", null, Glyph.Follow) { open(Route.CareerPage) }
    "week" -> EarnWay("Finish the week's tasks", null, Glyph.Check) { open(Route.CareerPage) }
    "checkin" -> EarnWay("Check in seven days in a row", "Less on the days before", Glyph.Calendar) { open(Route.CareerPage) }
    else -> null
}

@Composable
fun MembershipPage(session: SocialSession) {
    val load = session.load("membership") { session.api.membership() }
    Page("Membership", session) {
        Ready(load) { m ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 30.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(Colors.warn.copy(alpha = 0.2f), Colors.panel))).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val until = m.until
                        session.me?.person?.let { you ->
                            Row(Modifier.padding(start = 14.dp, top = 14.dp, end = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                                Face(you.copy(online = false, member = true), 84.dp)
                                Text(if (until != null) "Your ring. The wave around it is drawn from your handle, so nobody else has it." else "This ring would be yours. The wave around it is drawn from your handle, so nobody else has it.", style = Type.small, modifier = Modifier.weight(1f))
                            }
                        }
                        if (until != null) {
                            Text("You're a member", style = Type.h1)
                            Text("Until ${day(until, "d MMMM")}. What you've posted stays when it ends.", style = Type.body.copy(color = Colors.dim))
                        } else {
                            Text("More room on Deivox", style = Type.h1)
                            Text("You pay for it with credits, and you earn those by taking part.", style = Type.body.copy(color = Colors.dim))
                        }
                        val shop = session.load("shop") { session.shop() }.value
                        if (shop?.open == true && shop.renews != true) Push("Be a member for ${shop.price("member")} a month", { session.open(Route.ShopPage) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Star)
                        if (m.weekOpen) {
                            for ((days, cost) in listOf(m.monthDays to m.monthCost, m.weekDays to m.weekCost)) if (days > 0) Push(if (until != null) "Another ${count(days, "day")} for $cost credits" else "${count(days, "day")} for $cost credits", {
                                session.ask("Spend $cost credits?", "You'll have ${m.credits - cost} left.", "Be a member", danger = false) {
                                    session.call { session.api.post("/v1/membership", "with" to "credits", "days" to days); load.again(); session.refreshMe(); session.message = "You're a member" }
                                }
                            }, Modifier.fillMaxWidth(), look = if (days == m.monthDays && (shop?.open != true || shop.renews == true)) Look.Fame else Look.Quiet, enabled = m.credits >= cost, icon = Glyph.Star)
                            Text("You have ${count(m.credits, "credit")}.", style = Type.small)
                        }
                    }
                }
                m.plus?.let { plus ->
                    item {
                        Section("Barvis Plus")
                        Line("Active through ${day(plus.until, "d MMMM")}", "Up to ${plus.shortPerDay} short reviews per 24 hours and ${plus.fullPerWeek} full lyric reviews per 7 days. These limits replace the standard review limits.", Glyph.Ear)
                    }
                }
                item { Section("What members get") }
                items(m.gives, key = { "g ${it.id}" }) { g ->
                    val (text, about, icon) = givesWords(g) ?: return@items
                    Line(text, about, icon)
                }
                item { Section("The same for everyone") }
                item {
                    Panel {
                        Text("Ratings, charts, wins and crowns. Neither membership nor credits can buy them.", style = Type.body)
                        Text("Recording, your own beats, every effect, exports and saving are free.", style = Type.body.copy(color = Colors.dim))
                    }
                }
                item { Section("What credits are for") }
                item {
                    Line("A review by the team", "A person hears your song and writes to you about it. Under Get feedback on your song", Glyph.Shield)
                    Line("A judge session", "So many judges within three days, or credits back. In the menu of your song", Glyph.Gem)
                    Line("A boost in Hot", "When your free send for the week is used. For your song or somebody else's", Glyph.Rocket)
                    Line("Membership for somebody else", "In the menu on their page", Glyph.Star)
                    Line("Extra listens", "One credit, one more judge", Glyph.Headphones)
                }
                item { Section("How to earn credits") }
                items(m.earns, key = { "e ${it.id}" }) { e ->
                    val w = wayOf(e) ?: return@items
                    Line(w.text, w.about, w.icon, "+${e.credits}") { w.go(session) }
                }
            }
        }
    }
}

@Composable
private fun Line(text: String, about: String?, icon: Glyph, trail: String? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(icon, Colors.warn, 19.dp) }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) { Text(text, style = Type.title); if (about != null) Text(about, style = Type.small) }
        if (trail != null) { Spacer(Modifier.width(8.dp)); Text(trail, style = Type.title.copy(color = Colors.warn)) }
    }
}

/** For whoever runs Deivox: gives someone membership, or ends it. */
fun SocialSession.giveMembership(name: String, handle: String, member: Boolean, then: () -> Unit) = show { close ->
    fun give(days: Int, done: String) { close(); guarded { api.post("/v1/admin/membership", "handle" to handle, "days" to days); message = done; then() } }
    SheetBody("Membership for $name", if (member) "They are a member now. More days are added on." else "They get a note about it.") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (d in listOf(7, 30, 90, 365)) Push(if (d == 365) "A year" else "$d days", { give(d, "$name is a member") }, Modifier.fillMaxWidth(), look = if (d == 30) Look.Main else Look.Quiet)
            if (member) Push("End it now", { give(0, "It's ended") }, Modifier.fillMaxWidth(), look = Look.Danger)
        }
    }
}
