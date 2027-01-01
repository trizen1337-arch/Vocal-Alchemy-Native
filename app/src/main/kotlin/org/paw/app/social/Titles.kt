package org.paw.app.social

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.io.IOException
import org.json.JSONObject
import org.paw.app.RecordingService
import org.paw.app.ui.Colors

// Titles: the page with yours, where you pick what you wear, what is left and
// how far you are; the congratulations; and what an admin gives by hand. Who
// has earned what is the server's to say (social/worker/src/titling.js).

private const val MOST = 3
private val FAMILIES = listOf("music" to "Music", "together" to "Battles and making it together", "helping" to "Ears", "showing" to "Being here")

/** What is yours and what isn't yet. */
internal class MyTitles(val worn: List<String>, val have: List<Title>, val left: List<Title>, val found: Int, val hidden: Int) {
    companion object {
        fun from(o: JSONObject) = MyTitles(
            o.strings("worn"), titles(o, "have"), titles(o, "left"), o.optJSONObject("hidden")?.optInt("found") ?: 0, o.optJSONObject("hidden")?.optInt("all") ?: 0,
        )
    }
}
private fun titles(o: JSONObject, name: String): List<Title> = o.optJSONArray(name)?.let { a -> (0 until a.length()).mapNotNull { Title.from(a.optJSONObject(it)) } } ?: emptyList()

@Composable
fun TitlesScreen(session: SocialSession) {
    val load = session.load("titles") { MyTitles.from(session.api.get("/v1/me/titles")) }
    var worn by remember { mutableStateOf<List<String>?>(null) }
    fun wear(next: List<String>) {
        val was = worn
        worn = next
        session.call {
            try { session.api.put("/v1/me/titles", "worn" to next) } catch (e: IOException) { worn = was; throw e }
            load.again()
            session.refreshMe()
        }
    }
    Page("Titles", session) {
        Ready(load) { d ->
            val now = worn ?: d.worn
            val list = now.mapNotNull { k -> d.have.firstOrNull { it.key == k } }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 46.dp, end = 20.dp, top = 30.dp, bottom = 30.dp), verticalAlignment = Alignment.CenterVertically) {
                        session.me?.let { Face(it.person.copy(title = list.firstOrNull(), online = false), 116.dp) }
                        Spacer(Modifier.width(34.dp))
                        Column(Modifier.weight(1f)) { if (list.isEmpty()) Text("You wear none right now.", style = Type.small) else TitleTags(list) }
                    }
                }
                item {
                    Section("Yours")
                    Text(if (d.have.isEmpty()) "Your first one is on its way." else "Tap up to three to wear them. The first one goes on your picture.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
                }
                for (pair in d.have.chunked(2)) item(key = pair[0].key) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (t in pair) Tile(t, now.indexOf(t.key) + 1, Modifier.weight(1f).fillMaxHeight()) {
                            when {
                                t.key in now -> wear(now - t.key)
                                now.size >= MOST -> session.message = "Up to $MOST at a time. Take one off first"
                                else -> wear(now + t.key)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                if (now.isNotEmpty()) item { Push("Wear none", { wear(emptyList()) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), look = Look.Quiet, height = 40.dp) }
                for ((key, name) in FAMILIES) {
                    val left = d.left.filter { it.family == key }
                    if (left.isNotEmpty()) item(key = key) { Section(name); left.forEach { Left(it) } }
                }
                item { Section("Hidden"); Text("${d.found} of ${d.hidden} found. Nobody says how.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
                item { Section("Given by the team"); d.left.filter { it.family == null }.forEach { Left(it) } }
            }
        }
    }
}

@Composable
private fun Tile(t: Title, place: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.clip(shape).background(if (place > 0) lerp(Colors.panel, t.rim, 0.12f) else Colors.panel).border(1.dp, if (place > 0) t.rim else Colors.line, shape).clickable(onClick = onClick).semantics { selected = place > 0 }.padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            TitleBadge(t, 44.dp, gap = false)
            if (place > 0) Box(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-6).dp).size(20.dp).clip(CircleShape).background(Colors.accent), contentAlignment = Alignment.Center) { Text("$place", style = Type.tiny.copy(color = Colors.ink, fontWeight = FontWeight.Bold)) }
        }
        Text(t.spoken + if (t.times > 1) " ×${t.times}" else "", style = Type.title, textAlign = TextAlign.Center)
        Text(t.what, style = Type.tiny, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Left(t: Title) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        TitleBadge(t, 34.dp, Modifier.alpha(0.55f), gap = false)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.name, style = Type.title)
            Text(t.what, style = Type.small)
            if (t.needs > 1) Bar(t.has.toFloat() / t.needs, Modifier.padding(top = 7.dp), color = t.color, height = 4.dp)
        }
        if (t.needs > 1) { Spacer(Modifier.width(12.dp)); Text("${t.has} / ${t.needs}", style = Type.small.copy(fontFeatureSettings = "tnum")) }
    }
}

/** Shown once, all of them together: never over the studio, a take, or something that is open. */
internal suspend fun SocialSession.congratulate() {
    fun busy() = sheet != null || (tab == Tab.Studio && stack.isEmpty()) || RecordingService.state != RecordingService.State.Down
    if (busy()) return
    val list = quietly { titles(api.get("/v1/me/titles/new"), "titles") } ?: return
    if (list.isEmpty() || busy()) return
    show { close -> Congratulations(this, list, close) }
    quietly { api.post("/v1/me/titles/seen") }
}

private fun article(name: String) = if (name.first() in "AEIOU") "an" else "a"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Congratulations(session: SocialSession, list: List<Title>, close: () -> Unit) {
    val first = list[0]
    val calm = calm()
    val shine = remember { Animatable(if (calm) 1f else 0.3f) }
    val view = LocalView.current
    LaunchedEffect(Unit) {
        view.feel(Tap.Double)
        shine.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val at = Offset(size.width / 2, 118.dp.toPx())
            val r = 210.dp.toPx() * shine.value
            drawCircle(Brush.radialGradient(0f to first.rim.copy(alpha = 0.34f * shine.value), 0.78f to Color.Transparent, center = at, radius = r), r, at)
        }.padding(start = 24.dp, end = 24.dp, top = 52.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        session.me?.let { Face(it.person.copy(title = first, online = false), 132.dp) }
        Spacer(Modifier.height(18.dp))
        Text(if (list.size == 1) "You're ${article(first.name)} ${first.spoken}" else "${list.size} titles are yours", style = Type.h1, textAlign = TextAlign.Center)
        if (list.size == 1) Text(first.what, style = Type.body, textAlign = TextAlign.Center)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) { list.take(12).forEach { TitleTag(it) } }
        Spacer(Modifier.height(4.dp))
        Push(if (list.size == 1) "Wear it" else "Pick what you wear", { close(); session.open(Route.Titles) }, Modifier.fillMaxWidth(), look = Look.Fame)
        Push("Later", close, Modifier.fillMaxWidth(), look = Look.Quiet)
    }
}

/** For admins: an award of a week or a year, or Ambassador. */
internal fun SocialSession.giveTitle(name: String, handle: String, then: () -> Unit) = show { close ->
    val load = load("titles-give") { api.get("/v1/admin/titles") }
    var pick by remember { mutableStateOf<JSONObject?>(null) }
    var whichOne by remember { mutableStateOf("") }
    val one = pick?.let(Title::from)
    val needs = pick?.str("needs")
    fun send(give: Boolean) {
        val t = one ?: return
        close()
        val body = listOfNotNull("handle" to handle, "title" to t.id, needs?.let { it to (if (it == "year") whichOne.trim().toIntOrNull() ?: 0 else whichOne.trim()) }).toTypedArray()
        call {
            if (give) message = if (api.post("/v1/admin/titles", *body).optBoolean("given")) "$name has it now" else "They have that one already"
            else message = if (api.delete("/v1/admin/titles", *body).optBoolean("taken")) "It's taken back" else "They don't have that one"
            then()
        }
    }
    SheetBody(
        if (one != null) "${one.name} for $name" else "A title for $name",
        if (one == null) "They hear of it, and can wear it." else if (one.id == "vocal_week") "A voice made by AI can't win this one." else one.what,
    ) {
        Ready(load) { d ->
            if (one == null) Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                d.list("titles") { it }.forEach { o ->
                    MenuRow(o.optString("name"), about = o.optString("what"), arrow = true) { pick = o; whichOne = when (o.str("needs")) { "year" -> "${d.optInt("year")}"; "week" -> d.optString("week"); else -> "" } }
                }
            } else Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (needs != null) Labeled(if (needs == "year") "Which year" else "Which week", whichOne, { whichOne = it }, if (needs == "year") "2026" else "2026-W52", maxLength = 8)
                Push("Give it", { send(true) }, Modifier.fillMaxWidth(), look = Look.Fame, enabled = needs == null || whichOne.isNotBlank())
                Push("Take it back", { send(false) }, Modifier.fillMaxWidth(), look = Look.Danger, enabled = needs == null || whichOne.isNotBlank())
            }
        }
    }
}
