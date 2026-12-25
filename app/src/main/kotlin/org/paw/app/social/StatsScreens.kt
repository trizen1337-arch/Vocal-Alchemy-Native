package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject
import org.paw.app.ui.Colors

/** What one month brought. */
data class MonthStats(val month: String, val plays: Int, val listeners: Int, val likes: Int, val comments: Int, val followers: Int, val visitors: Int) {
    /** "December", and with its year when that is another one. */
    val name: String get() = runCatching {
        val m = YearMonth.parse(month)
        m.format(DateTimeFormatter.ofPattern(if (m.year == YearMonth.now().year) "LLLL" else "LLLL yyyy"))
    }.getOrDefault(month)
}

data class PlayPlace(val country: String, val region: String, val plays: Int) {
    /** "Michigan", or with its country when that isn't the listeners' usual one: "Ontario, Canada". */
    fun name(home: String): String {
        val land = Locale("", country).displayCountry.ifEmpty { country }
        return if (region.isEmpty()) land else if (country == home) region else "$region, $land"
    }
}

/** An artist's own statistics, with [places] and [top] for [month]. */
data class MyStats(
    val plays: Int, val songs: Int, val followers: Int, val respect: Int, val since: Long, val nextMilestone: Int?, val week: Int, val weekBefore: Int,
    val months: List<MonthStats>, val days: List<Pair<String, Int>>, val month: String,
    /** Null while too few people listened to say it without saying who. */
    val places: List<PlayPlace>?, val placesFrom: Int, val top: List<Pair<Track, Int>>,
) {
    companion object {
        fun from(o: JSONObject): MyStats {
            val w = o.optJSONObject("week") ?: JSONObject()
            return MyStats(
                o.optInt("plays"), o.optInt("songs"), o.optInt("followers"), o.optInt("respect"), o.optLong("since"), if (o.isNull("nextMilestone")) null else o.optInt("nextMilestone"),
                w.optInt("plays"), w.optInt("before"),
                o.list("months") { MonthStats(it.optString("month"), it.optInt("plays"), it.optInt("listeners"), it.optInt("likes"), it.optInt("comments"), it.optInt("followers"), it.optInt("visitors")) },
                o.list("days") { it.optString("day") to it.optInt("plays") }, o.optString("month"),
                if (o.isNull("places")) null else o.list("places") { PlayPlace(it.optString("country"), it.optString("region"), it.optInt("n")) }, o.optInt("placesFrom", 5),
                o.list("top") { Track.from(it.getJSONObject("track")) to it.optInt("plays") },
            )
        }
    }
}

/** Everything about your own songs in one page: the total, the last week, and what each month brought. */
@Composable
fun MyStatsPage(session: SocialSession) {
    var month by rememberSaveable { mutableStateOf<String?>(null) }
    val load = session.load("my-stats-${month ?: "now"}") { session.api.myStats(month) }
    // While another month comes in, the page stays as it is.
    val last = remember { arrayOfNulls<MyStats>(1) }
    load.value?.let { last[0] = it }
    Page("Statistics", session) {
        val s = load.value ?: last[0]
        if (s == null) Ready(load) {}
        else Pull(load.busy && load.value != null, { load.again() }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel {
                    Label(Glyph.Play, "Total plays", Colors.warn)
                    Text("%,d".format(s.plays), style = Type.h1.copy(fontSize = 44.sp, lineHeight = 50.sp, fontFeatureSettings = "tnum"))
                    if (s.nextMilestone != null) {
                        Bar(s.plays.toFloat() / s.nextMilestone, color = Colors.warn, height = 9.dp)
                        Row {
                            Text("${"%,d".format(s.nextMilestone - s.plays)} to go", style = Type.small, modifier = Modifier.weight(1f))
                            Text("%,d".format(s.nextMilestone), style = Type.small.copy(color = Colors.warn, fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
                Pair2 {
                    Number(Glyph.Heart, "Respect", "%,d".format(s.respect), Color(0xFFEE6BB0), "From artists you judged well")
                    Number(Glyph.Calendar, "Here since", day(s.since, "yyyy"), FeatColor, day(s.since, "d MMMM"))
                }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Label(Glyph.Play, "Last 7 days", Colors.on, Modifier.weight(1f))
                        Text("${"%,d".format(s.weekBefore)} the week before", style = Type.small)
                    }
                    Text("%,d".format(s.week), style = Type.h1.copy(fontSize = 34.sp, lineHeight = 40.sp, fontFeatureSettings = "tnum"))
                    PlaysByDay(s.days, "Last 30 days", "Nothing in the last 30 days.")
                }
                val at = s.months.indexOfFirst { it.month == (month ?: s.months.firstOrNull()?.month) }.coerceAtLeast(0)
                val m = s.months.getOrNull(at)
                if (m != null) {
                    Text("Month by month", style = Type.h2, modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp))
                    if (s.months.size > 1) Chips(s.months.map { it.name }, at, { month = s.months[it].month })
                    val before = s.months.getOrNull(at + 1)
                    fun was(of: (MonthStats) -> Int) = if (before != null) "${"%,d".format(of(before))} in ${before.name.substringBefore(' ')}" else "Your first month"
                    Pair2 {
                        Number(Glyph.Play, "Plays", "%,d".format(m.plays), Colors.warn, was { it.plays })
                        Number(Glyph.Headphones, "Listeners", "%,d".format(m.listeners), Colors.on, was { it.listeners })
                    }
                    Pair2 {
                        Number(Glyph.Like, "Likes", "%,d".format(m.likes), Colors.accent, was { it.likes })
                        Number(Glyph.Comment, "Comments", "%,d".format(m.comments), Color(0xFFEE6BB0), was { it.comments })
                    }
                    Pair2 {
                        Number(Glyph.Follow, "New followers", "%,d".format(m.followers), Colors.green, was { it.followers })
                        Number(Glyph.Eye, "Visited your page", "%,d".format(m.visitors), FeatColor, was { it.visitors })
                    }
                    // For the month that was picked, once it is here.
                    if (s.month == m.month) {
                        Panel {
                            Label(Glyph.Place, "Where your listeners are", Colors.on)
                            val places = s.places.orEmpty()
                            if (places.isEmpty()) Text(
                                if (s.places == null) "Shows up in a month with at least ${s.placesFrom} listeners. With fewer it would say who they are." else "Nobody's place is known for ${m.name}.", style = Type.small,
                            ) else {
                                val home = places.groupBy { it.country }.maxBy { (_, l) -> l.sumOf { it.plays } }.key
                                val most = places.maxOf { it.plays }
                                for (x in places) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row { Text(x.name(home), style = Type.small.copy(color = Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); Text(count(x.plays, "play"), style = Type.small.copy(color = Colors.text, fontFeatureSettings = "tnum")) }
                                    Bar(x.plays.toFloat() / most, height = 7.dp)
                                }
                            }
                        }
                        Row(Modifier.padding(horizontal = 16.dp).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Label(Glyph.Fire, "Hottest songs in ${m.name}", Colors.red) }
                        if (s.top.isEmpty()) Text(if (s.songs == 0) "Post a song, and this is where you see how it does." else "Nothing was played in ${m.name}.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp))
                        else Column { s.top.forEachIndexed { i, (t, n) -> SongRow(t, session, s.top.map { it.first }, rank = i + 1, about = "${count(n, "play")} in ${m.name}", trail = { IconButton(Glyph.Chart, "Numbers of ${t.title}", { session.open(Route.StatsPage(t.id)) }, tint = Colors.warn, icon = 19.dp) }) } }
                    } else Waiting(3)
                }
                Text("A play is five seconds of a song. Each listener counts once a day for each song, and your own listens don't count.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun Label(g: Glyph, text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(g, color, 17.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Two side by side. */
@Composable
private fun Pair2(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** One number with what it is and what to hold it against. */
@Composable
private fun RowScope.Number(g: Glyph, what: String, n: String, color: Color, about: String) {
    Column(Modifier.weight(1f).clip(org.paw.app.ui.CardShape).background(Colors.panel).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(g, color, 15.dp)
            Spacer(Modifier.width(7.dp))
            Text(what, style = Type.small.copy(color = Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Text(n, style = Type.h1.copy(fontSize = 28.sp, lineHeight = 34.sp, fontFeatureSettings = "tnum"), maxLines = 1)
        Text(about, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
