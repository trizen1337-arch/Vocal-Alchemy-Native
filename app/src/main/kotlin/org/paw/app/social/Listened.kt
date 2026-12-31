package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import org.paw.app.barvis.HowTo
import org.paw.app.ui.Colors

// Barvis listens: what he says about a song, and what a song is tagged with so
// that he knows by whose ears to go. He is a program and says so everywhere;
// only the artist and whoever is on the song get to see any of this.

// What the server says ---------------------------------------------------------

data class BarvisPoint(val id: String, val key: String, val quote: String, val at: Double?, val text: String, val meant: Boolean) {
    companion object {
        fun from(o: JSONObject) = BarvisPoint(o.optString("id"), o.optString("key"), o.str("quote").orEmpty(), o.num("at"), o.optString("text"), o.optBoolean("meant"))
    }
}

/** One part of the song in the full read. */
data class BarvisPart(val number: Int?, val name: String?, val at: Double?, val first: String, val does: String?, val rhymes: String?, val best: BarvisPoint?, val also: BarvisPoint?, val work: BarvisPoint?, val puzzled: BarvisPoint?)

data class BarvisNote(
    val at: Long, val wentBy: List<String>, val other: String?, val about: String?, val good: List<BarvisPoint>, val fix: List<BarvisPoint>, val ask: BarvisPoint?, val puzzled: List<BarvisPoint>, val unsure: List<String>, val useful: Boolean?,
    val path: String?, val next: String?, val parts: List<BarvisPart>, val numbers: List<String>,
) {
    companion object {
        fun from(o: JSONObject) = BarvisNote(
            o.optLong("at"), o.str("wentBy")?.split(", ").orEmpty(), o.str("other"), o.str("about"), o.list("good", BarvisPoint::from), o.list("fix", BarvisPoint::from), o.optJSONObject("ask")?.let(BarvisPoint::from), o.list("puzzled", BarvisPoint::from),
            o.strings("unsure"), if (o.isNull("useful")) null else o.optBoolean("useful"), o.str("path"), o.str("next"),
            o.list("parts") { p -> BarvisPart(p.optInt("number").takeIf { it > 0 }, p.str("name"), p.num("at"), p.optString("first"), p.str("does"), p.str("rhymes"), p.optJSONObject("best")?.let(BarvisPoint::from), p.optJSONObject("also")?.let(BarvisPoint::from), p.optJSONObject("work")?.let(BarvisPoint::from), p.optJSONObject("puzzled")?.let(BarvisPoint::from)) },
            o.strings("numbers"),
        )
    }
}

/** What the full read would take. [why] says what is missing for it: lyrics, or a language he reads. */
data class BarvisOffer(val credits: Int, val free: Boolean, val have: Int, val open: Boolean, val why: String?, val includedRemaining: Int? = null)

data class BarvisSong(
    val here: Boolean, val off: Boolean, val mine: Boolean,
    /** none | waiting | later | done | failed */
    val state: String, val note: BarvisNote?, val fullState: String, val full: BarvisNote?,
    /** Whether he can be sent to this song: null when he was, true, or false and [askWhy]. */
    val ask: Boolean?, val askWhy: String?, val offer: BarvisOffer?,
) {
    companion object {
        fun from(o: JSONObject): BarvisSong {
            val short = o.getJSONObject("short")
            val full = o.getJSONObject("full")
            val ask = o.optJSONObject("ask")
            return BarvisSong(
                o.optBoolean("here"), !o.isNull("off"), o.optBoolean("mine"), short.optString("state"), short.optJSONObject("note")?.let(BarvisNote::from), full.optString("state"), full.optJSONObject("note")?.let(BarvisNote::from),
                ask?.optBoolean("open"), ask?.str("why"), o.optJSONObject("offer")?.let { BarvisOffer(it.optInt("credits"), it.optBoolean("free"), it.optInt("have"), it.optBoolean("open"), it.str("why"), o.optInt("includedRemaining", -1).takeIf { n -> n >= 0 }) },
            )
        }
    }
}

/** Whether he is here, switched off, and comes to the next song: member, first, today or members. */
data class BarvisSelf(val here: Boolean, val off: Boolean, val next: String, val latest: String?)
data class Kinds(val sound: List<String> = emptyList(), val writing: List<String> = emptyList(), val each: Int = 2, /** How many of them, the first ones, Barvis goes by. */ val barvis: Int = 2)

private suspend fun SocialApi.barvisOn(id: String) = BarvisSong.from(get("/v1/tracks/$id/barvis").getJSONObject("barvis"))
/** A server from before him has none of this. */
suspend fun SocialApi.barvisSelf(): BarvisSelf = runCatching { get("/v1/barvis").let { BarvisSelf(it.optBoolean("here"), it.optBoolean("off"), it.optString("next"), it.optJSONObject("latest")?.str("trackId")) } }
    .getOrElse { if (it is ApiException && it.status == 404) BarvisSelf(false, false, "", null) else throw it }

// Tags ---------------------------------------------------------------------------

/** "west coast" as it is shown. */
fun kindName(t: String): String = if (t == "r&b") "R&B" else t.replaceFirstChar { it.uppercase() }
private fun bare(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

/** What an artist says of a song beside its two kinds of tags. [touched] is what was changed by hand; only that is sent, so that nothing is said that nobody said. */
data class SongDetails(val words: Map<String, List<String>> = emptyMap(), val energy: Int? = null, val bpm: String = "", val key: String = "", val touched: Set<String> = emptySet()) {
    fun with(facet: String, list: List<String>) = copy(words = words + (facet to list), touched = touched + facet)
    fun json(): JSONObject? = if (touched.isEmpty()) null else JSONObject().apply {
        for (f in touched) when (f) {
            "energy" -> put(f, energy ?: JSONObject.NULL)
            "bpm" -> put(f, bpm.toDoubleOrNull() ?: JSONObject.NULL)
            "key" -> put(f, key.trim().ifEmpty { null } ?: JSONObject.NULL)
            else -> put(f, org.json.JSONArray(words[f].orEmpty()))
        }
    }

    companion object {
        fun from(o: JSONObject?): SongDetails {
            if (o == null) return SongDetails()
            val keys = o.keys().asSequence().toSet()
            return SongDetails((keys - setOf("energy", "bpm", "key")).associateWith { o.strings(it) }, o.num("energy")?.toInt(), o.num("bpm")?.let(::tidy).orEmpty(), o.str("key").orEmpty(), keys)
        }
    }
}

/** What a form knows of how a song is meant, and whether Barvis listens. */
data class SongKind(val sound: List<String> = emptyList(), val writing: List<String> = emptyList(), val goingFor: String = "", val barvis: Boolean = true, val details: SongDetails = SongDetails()) {
    companion object {
        fun of(t: Track) = SongKind(t.sound, t.writing, t.goingFor, !t.barvisOff)
    }
}

/** One word of a list: what else it is called, what it is a kind of, and what stands next to it. */
class ListWord(val key: String, val name: String, val also: List<String>, val up: List<String>, val near: List<String>)
class WordGroup(val name: String?, val words: List<String>)
/** Everything there is to pick from for one side of a song. */
class WordList(val facet: String, val name: String, val most: Int, val groups: List<WordGroup>, val words: List<ListWord>) {
    val by = words.associateBy { it.key }
    fun nameOf(k: String) = by[k]?.name ?: kindName(k)

    /** How well a word goes with what was typed: its name first, then other ways to say it. 0 is not at all. */
    fun fits(w: ListWord, typed: String): Int {
        val t = bare(typed)
        val n = bare(w.key)
        return when {
            t.isEmpty() -> 1
            n == t -> 9
            w.also.any { bare(it) == t } -> 8
            n.startsWith(t) -> 7
            w.also.any { bare(it).startsWith(t) } -> 5
            t in n -> 4
            t.length > 2 && w.also.any { t in bare(it) } -> 3
            else -> 0
        }
    }

    companion object {
        fun all(o: JSONObject): Map<String, WordList> = o.list("lists") { l ->
            WordList(
                l.optString("facet"), l.optString("name"), l.optInt("most", 3), l.list("groups") { WordGroup(it.str("name"), it.strings("words")) },
                l.list("words") { ListWord(it.optString("key"), it.optString("name"), it.strings("also"), it.strings("up"), it.strings("near")) },
            )
        }.associateBy { it.facet }
    }
}
private class WordLists(val by: Map<String, WordList>)

@Composable
private fun KindChip(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.height(40.dp).clip(PillShape).background(if (on) Colors.text else Colors.raised).clickable(role = Role.Checkbox, onClick = onClick).semantics { selected = on }.padding(horizontal = 15.dp), contentAlignment = Alignment.Center,
) { Text(text, style = Type.title.copy(fontSize = 13.sp, color = if (on) Colors.ink else Colors.text), maxLines = 1) }

/** What the first taps are for, before anybody has picked something. */
private val QUICK = mapOf(
    "sound" to "hip hop,trap,boom bap,drill,melodic,r&b,lo-fi,pop,rock,gospel,country,afrobeats,electronic,jazz", "writing" to "lyrical,storytelling,personal,love,conscious,street,party,heartbreak,hustle,christian,funny,freestyle",
    "mood" to "dark,calm,sad,hype,warm,happy,confident,dreamy,aggressive,hopeful", "moment" to "driving,workout,late night,winding down,party time,focus", "voice" to "rapped,sung,half sung,instrumental,auto-tune,laid-back delivery,fast flow,ad-libs",
    "instrument" to "808,piano,electric guitar,strings,synth pad,live drums,sampled record,bass guitar", "production" to "polished,raw recording,heavy bass,stripped down,lo-fi sound,live take", "rhythm" to "half time,swung,four on the floor,bouncy,triplet feel,slow groove",
    "structure" to "verse and hook,hook first,no hook,build and drop", "language" to "english,spanish,french,portuguese,more than one language",
).mapValues { it.value.split(',') }

/** Every word of a list, to look through or to type for. [more] are ones that other artists have brought; [own] lets somebody add theirs. */
@OptIn(ExperimentalLayoutApi::class)
private fun SocialSession.pickWords(list: WordList, value: List<String>, most: Int, more: List<String>, own: Boolean, goesBy: Int, onChange: (List<String>) -> Unit) = show { close ->
    var on by remember { mutableStateOf(value) }
    var text by remember { mutableStateOf("") }
    val typed = text.trim().lowercase().replace(Regex("\\s+"), " ").take(30)
    fun flip(k: String) {
        if (k in on) on = on - k else if (on.size < most) on = on + k else { message = "$most is the most. Take one off first"; return }
        onChange(on)
    }
    val found = remember(typed) {
        if (typed.isEmpty()) emptyList() else (list.words.map { it to list.fits(it, typed) } + more.filter { bare(typed) in bare(it) }.map { ListWord(it, kindName(it), emptyList(), emptyList(), emptyList()) to 2 })
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(40)
    }
    SheetBody(list.name, if (own) "Up to $most. Barvis goes by ${if (goesBy < most) "the first two" else "all of them"}" else "Up to $most") {
        Box(Modifier.padding(horizontal = 16.dp)) { Input(text, { text = it }, "Type to find one", maxLength = 30, lead = Glyph.Search, onDone = { found.firstOrNull()?.let { flip(it.first.key) } }) }
        Box(Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (on.isEmpty()) Text("Nothing picked yet", style = Type.small)
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (k in on) KindChip(list.nameOf(k), true) { flip(k) } }
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 380.dp)) {
            if (typed.isNotEmpty()) item {
                Cloud {
                    for ((w, _) in found) {
                        // Found under another name, that name is shown, so that nobody wonders why.
                        val other = if (bare(typed) in bare(w.key)) null else w.also.firstOrNull { bare(typed) in bare(it) }
                        Pill(w.name, on = w.key in on, small = other) { flip(w.key) }
                    }
                    if (own && typed.length > 1 && found.none { it.second >= 8 }) Pill("Add “$typed”", g = Glyph.Plus) { flip(typed); text = "" }
                }
                if (found.isEmpty() && !own) Text("Nothing like that in here.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            } else {
                val groups = list.groups.ifEmpty { listOf(WordGroup(null, list.words.map { it.key })) }
                items(groups.size) { i ->
                    val g = groups[i]
                    if (g.name != null) Text(g.name, style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp))
                    Cloud { for (k in g.words) KindChip(list.nameOf(k), k in on) { flip(k) } }
                }
                if (more.isNotEmpty()) item {
                    Text("From other artists", style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp))
                    Cloud { for (k in more) KindChip(kindName(k), k in on) { flip(k) } }
                }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Push("Done", close, Modifier.fillMaxWidth()) }
    }
}

/** For a curator, on somebody's song: the words they stand behind go before everybody else's. [set] sends one list of what was decided. */
@Composable
internal fun CuratorPicks(session: SocialSession, decided: Map<String, Decided>, set: (String, Decided) -> Unit) {
    val lists = session.load("music-words") { WordLists(WordList.all(session.api.get("/v1/music/words"))) }.value?.by ?: return
    fun of(f: String) = decided[f] ?: Decided()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("For curators", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
        for ((f, d) in decided) for (k in d.not) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Taken off: ${lists[f]?.nameOf(k) ?: k}", style = Type.small, modifier = Modifier.weight(1f)); KindChip("Put it back", false) { set(f, d.copy(not = d.not - k)) }
        }
        for ((f, text) in listOf("sound" to "How does it sound?", "mood" to "How does it feel?")) lists[f]?.let { KindPick(session, it, text, of(f).yes) { l -> set(f, Decided(l, of(f).not - l.toSet())) } }
    }
}

/** What curators decided about one list: words that fit, and words that don't. */
data class Decided(val yes: List<String> = emptyList(), val not: List<String> = emptyList())

/** One list in a form: what is picked, a few to tap at once, and the way to all of them. */
@Composable
private fun KindPick(session: SocialSession, list: WordList, text: String, value: List<String>, most: Int = list.most, offered: List<String> = emptyList(), own: Boolean = false, goesBy: Int = 2, onChange: (List<String>) -> Unit) {
    fun flip(k: String) { if (k in value) onChange(value - k) else if (value.size < most) onChange(value + k) else session.message = "$most is the most. Take one off first" }
    val rest = remember(list, value) {
        // Next to what is picked, its neighbours: they are what somebody most often looks for after it.
        val near = value.flatMap { k -> list.by[k]?.let { w -> list.words.filter { k in it.up }.map { it.key } + w.near }.orEmpty() }
        (near + QUICK[list.facet].orEmpty().filter { it in list.by }).distinct().filter { it !in value }.take(14)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row { Text(text, style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f)); Text("Up to $most", style = Type.tiny) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).semantics { contentDescription = text }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in value) KindChip(list.nameOf(k), true) { flip(k) }
            Row(Modifier.height(40.dp).clip(PillShape).border(1.5.dp, Colors.up, PillShape).clickable { session.pickWords(list, value, most, offered.filter { it !in list.by }, own, goesBy, onChange) }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Search, Colors.text, 15.dp); Spacer(Modifier.width(6.dp)); Text("All ${list.words.size}", style = Type.title.copy(fontSize = 13.sp), maxLines = 1)
            }
            for (k in rest) KindChip(list.nameOf(k), false) { flip(k) }
        }
    }
}

@Composable
private fun Energy(value: Int?, onChange: (Int?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("How much energy does it have?", style = Type.small.copy(color = Colors.text, fontWeight = FontWeight.Medium))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Very calm", "Calm", "Steady", "Lively", "Full of energy").forEachIndexed { i, name -> KindChip(name, value == i + 1) { onChange(if (value == i + 1) null else i + 1) } }
    }
}

/** What of a form is about how a song is meant, and whether Barvis listens. [posting] is a new song. */
@Composable
fun SongKinds(session: SocialSession, v: SongKind, posting: Boolean = false, onChange: (SongKind) -> Unit) {
    val kinds = session.load("kinds") { runCatching { session.api.get("/v1/kinds?v=2") }.getOrNull().let { r -> if (r == null) Kinds() else Kinds(r.strings("sound"), r.strings("writing"), r.optInt("each", 2), r.optInt("barvis", 2)) } }.value ?: Kinds()
    val lists = session.load("music-words") { WordLists(WordList.all(session.api.get("/v1/music/words"))) }.value?.by.orEmpty()
    var more by rememberSaveable { mutableStateOf(false) }
    val d = v.details
    lists["sound"]?.let { KindPick(session, it, "How does it sound?", v.sound, kinds.each, kinds.sound, own = true, goesBy = kinds.barvis) { l -> onChange(v.copy(sound = l)) } }
    lists["writing"]?.let { KindPick(session, it, "What kind of writing is it?", v.writing, kinds.each, kinds.writing, own = true, goesBy = kinds.barvis) { l -> onChange(v.copy(writing = l)) } }
    lists["mood"]?.let { KindPick(session, it, "How does it feel?", d.words["mood"].orEmpty()) { l -> onChange(v.copy(details = d.with("mood", l))) } }
    if (!more && lists.isNotEmpty()) Column {
        TextAction("Say more about it", { more = true })
        Text("Voice, instruments, tempo and more. It helps people who like that find your song. Leave out what you don't know", style = Type.tiny)
    }
    if (more) {
        Energy(d.energy) { onChange(v.copy(details = d.copy(energy = it, touched = d.touched + "energy"))) }
        for (f in listOf("moment", "voice", "instrument", "production", "rhythm", "structure", "language")) lists[f]?.let { l -> KindPick(session, l, l.name, d.words[f].orEmpty()) { x -> onChange(v.copy(details = d.with(f, x))) } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { Labeled("BPM", d.bpm, { x -> onChange(v.copy(details = d.copy(bpm = x.filter { it.isDigit() || it == '.' }, touched = d.touched + "bpm"))) }, "140", maxLength = 6, type = androidx.compose.ui.text.input.KeyboardType.Decimal) }
            Box(Modifier.weight(1f)) { Labeled("Key", d.key, { x -> onChange(v.copy(details = d.copy(key = x, touched = d.touched + "key"))) }, "Am, F# major", maxLength = 20) }
        }
    }
    val him = session.load("barvis") { session.api.barvisSelf() }.value
    if (him?.here != true || him.off) return
    Labeled("What were you going for?", v.goingFor, { onChange(v.copy(goingFor = it)) }, "Raw on purpose, one take, no hook", maxLength = 200, hint = "Only Barvis reads this. What you did on purpose, he won't call a mistake")
    if (posting && him.next == "members") {
        Column { Text("Members get Barvis's feedback on every song.", style = Type.small); TextAction("See membership", { session.open(Route.MembershipPage) }) }
        return
    }
    val about = if (!posting) null else when (him.next) {
        "member" -> "Automatic feedback on every song. Only you and who's on it see it"
        "first" -> "Automatic feedback, free on your first song. Only you see it"
        "today" -> "He's heard enough of yours for today. You can send him to it tomorrow"
        else -> null
    }
    SwitchRow("Let Barvis listen", v.barvis, about = about ?: "Automatic feedback. Only you and who's on the song see it") { onChange(v.copy(barvis = it)) }
}

// On the song's page ---------------------------------------------------------------

@Composable
private fun Him(size: Dp = 40.dp) = Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Colors.accent, Colors.on))), contentAlignment = Alignment.Center) { Icon(Glyph.Ear, Colors.ink, size * 0.52f) }

@Composable
private fun SocialSession.noteOn(id: String) = load("barvis-$id") { api.barvisOn(id) }
private fun many(n: Int, one: String, more: String) = if (n == 1) "1 $one" else "$n $more"
private fun SocialSession.sendHim(id: String, load: Load<BarvisSong>, said: String, vararg body: Pair<String, Any?>) = call {
    val r = api.post("/v1/tracks/$id/barvis", *body)
    load.value = BarvisSong.from(r.getJSONObject("barvis"))
    refreshMe()
    message = said
}

/** For the artist and who is on the song. Apart from what people say, and never mistaken for it. */
@Composable
fun ListenedCard(session: SocialSession, id: String) {
    val load = session.noteOn(id)
    val v = load.value ?: return
    if (!v.here || v.off) return
    val note = v.note
    if (note != null) {
        val best = note.good.firstOrNull { it.quote.isNotEmpty() } ?: note.good.firstOrNull()
        val look = note.fix.count { !it.meant }
        Box(Modifier.padding(top = 10.dp)) {
            Panel(onClick = { session.open(Route.Listened(id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Him(); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text("Barvis listened", style = Type.title); Text("Automatic feedback, ${ago(note.at)}", style = Type.small) }
                    Icon(Glyph.Right, Colors.dim, 18.dp)
                }
                if (best != null) Text(buildAnnotatedString {
                    if (best.quote.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("“${best.quote}” ") }
                    append(best.text)
                }, style = Type.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(if (note.good.isNotEmpty()) many(note.good.size, "thing works", "things work") else null, if (look > 0) many(look, "thing worth a look", "things worth a look") else "no specific change suggested").joinToString(", ") +
                        if (v.state == "later" || v.state == "waiting") ". He listens again soon" else "",
                    style = Type.small.copy(color = Colors.text),
                )
            }
        }
        return
    }
    @Composable
    fun row(title: String, about: String, more: @Composable () -> Unit = {}) = Box(Modifier.padding(top = 10.dp)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) { Him(); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(title, style = Type.title); Text(about, style = Type.small) } }
            more()
        }
    }
    when {
        v.state == "waiting" -> row("Barvis is listening", "You'll get a note. It takes a few minutes.")
        v.state == "later" -> row("Barvis comes back tomorrow", "He has heard all he can today. Yours is next, and you'll get a note.")
        v.ask == true -> {
            val again = v.state == "failed"
            row(if (again) "Barvis couldn't listen" else "Let Barvis listen", if (again) "Something was in the way. You can send him again." else "Automatic feedback on your words and your sound. Only you see it.") {
                Push(if (again) "Try again" else "Send him", { session.sendHim(id, load, "He's on his way", "kind" to "short") }, icon = Glyph.Ear, height = 38.dp)
            }
        }
        v.askWhy == "members" -> Box(Modifier.padding(top = 10.dp)) {
            Panel(onClick = { session.open(Route.MembershipPage) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { Him(); Spacer(Modifier.width(12.dp)); Text("Members get Barvis's feedback on every song", style = Type.small, modifier = Modifier.weight(1f)); Icon(Glyph.Right, Colors.dim, 18.dp) }
            }
        }
    }
}

// Everything he says -----------------------------------------------------------------

/** Where the assistant can show how it's done. */
private val HOW = mapOf(
    "buried_voice" to HowTo.Mix, "dip" to HowTo.Mix, "one_sided" to HowTo.Mix, "cancels" to HowTo.Effects, "distorted" to HowTo.Master, "flat_loud" to HowTo.Master, "quiet_parts" to HowTo.Effects, "dark" to HowTo.Effects, "bright" to HowTo.Effects,
    "big_low" to HowTo.Effects, "thin_low" to HowTo.Effects, "silent_start" to HowTo.EditClip, "silent_end" to HowTo.EditClip, "gap" to HowTo.EditClip, "cut_end" to HowTo.EditClip,
)

/** The moment he means. A tap plays the song from there. */
@Composable
private fun When(session: SocialSession, t: Track?, at: Double?) {
    if (at == null || t?.audio == null) return
    val time = clock((at * 1000).toLong())
    Row(
        Modifier.height(26.dp).clip(PillShape).background(Colors.raised).clickable { session.playAt(t, (at - 0.6).coerceAtLeast(0.0)) }.padding(start = 8.dp, end = 10.dp).semantics { contentDescription = "Play from $time" },
        verticalAlignment = Alignment.CenterVertically,
    ) { Icon(Glyph.Play, Colors.on, 11.dp); Spacer(Modifier.width(4.dp)); Text(time, style = Type.tiny.copy(color = Colors.on, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, fontFeatureSettings = "tnum")) }
}

/** One thing he says. [say] keeps "That's on purpose"; without it, it can only be read. */
@Composable
private fun Point(session: SocialSession, p: BarvisPoint, t: Track?, how: Boolean = true, say: ((BarvisPoint, Boolean) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Column(Modifier.alpha(if (p.meant) 0.5f else 1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (p.quote.isNotEmpty()) Text("“${p.quote}”", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            Text(p.text, style = Type.body)
            When(session, t, p.at)
        }
        if (say == null) return@Column
        Row(Modifier.padding(start = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.meant) { Text("You said that's on purpose", style = Type.tiny, modifier = Modifier.weight(1f)); TextAction("Undo", { say(p, false) }, color = Colors.dim) }
            else {
                TextAction("That's on purpose", { say(p, true) })
                val h = HOW[p.id]
                if (how && h != null) TextAction("Show me how", { session.askBarvis(how = h) }, color = Colors.on)
            }
        }
    }
}

@Composable
private fun Points(session: SocialSession, title: String, list: List<BarvisPoint>, t: Track?, how: Boolean = true, say: ((BarvisPoint, Boolean) -> Unit)? = null) {
    if (list.isEmpty()) return
    Section(title)
    Panel {
        list.forEachIndexed { i, p ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
            Point(session, p, t, how, say)
        }
    }
}

@Composable
fun ListenedPage(session: SocialSession, id: String) {
    val load = session.noteOn(id)
    val t = session.load("track-$id") { session.fresh(session.api.track(id)) }.value
    fun put(vararg body: Pair<String, Any?>) = session.call { load.value = BarvisSong.from(session.api.put("/v1/tracks/$id/barvis", *body).getJSONObject("barvis")) }
    Page("Barvis listened", session, t?.title) {
        Ready(load) { v ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 30.dp)) {
                val n = v.note
                val say: ((BarvisPoint, Boolean) -> Unit)? = if (v.mine) { p, on -> put("point" to p.key, "purpose" to on) } else null
                if (n == null) { ListenedCard(session, id); Full(session, v, t, id, load) { p, on -> put("point" to p.key, "purpose" to on, "kind" to "full") }; return@Column }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Him(46.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) { Text("Automatic feedback", style = Type.title); Text(ago(n.at) + if (n.wentBy.isNotEmpty()) ". Went by: ${n.wentBy.joinToString(transform = ::kindName)}" else "", style = Type.small) }
                    }
                    n.about?.let { Text("What I read in it: ${it.replaceFirstChar { c -> c.lowercase() }}.", style = Type.body) }
                    n.other?.let { Text(it, style = Type.small) }
                    if (v.state == "waiting" || v.state == "later") Text("Something changed in the song, so he listens again soon.", style = Type.small.copy(color = Colors.warn))
                }
                Points(session, "What works", n.good, t)
                if (n.fix.isNotEmpty()) Points(session, "Worth a look", n.fix, t, say = say)
                else { Section("Worth a look"); Text("No specific change stood out from the evidence available.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp)) }
                Points(session, "Is this on purpose?", listOfNotNull(n.ask), t, say = say)
                Points(session, "What I couldn't place", n.puzzled, t, how = false, say = say)
                if (n.puzzled.isNotEmpty()) Text("If it means two things at once, I missed it.", style = Type.tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                if (n.unsure.isNotEmpty()) {
                    Section("What I couldn't tell")
                    Panel {
                        for (u in n.unsure) Text(u, style = Type.small)
                        if (v.mine && n.unsure.any { "lyrics" in it }) TextAction("Add lyrics", { session.open(Route.EditTrack(id)) })
                    }
                }
                if (v.mine) Box(Modifier.padding(top = 10.dp)) {
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (n.useful == null) "Was this useful?" else if (n.useful) "Good, that helps" else "Thank you. He learns from that", style = Type.title, modifier = Modifier.weight(1f))
                            for ((x, name) in listOf(true to "Yes", false to "No")) KindChip(name, n.useful == x) { put("useful" to if (n.useful == x) JSONObject.NULL else x) }
                        }
                    }
                }
                Full(session, v, t, id, load) { p, on -> put("point" to p.key, "purpose" to on, "kind" to "full") }
                Text(
                    "Barvis is a program, and he gets things wrong. What he says counts for no chart, score or rank. " + if (v.mine) "You can switch him off for this song under “Edit”, and for all of them in Settings." else "",
                    style = Type.tiny, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}

// The full read ------------------------------------------------------------------------

private val PART = mapOf("verse" to "Verse", "hook" to "Hook", "chorus" to "Chorus", "refrain" to "Refrain", "bridge" to "Bridge", "intro" to "Intro", "outro" to "Outro", "prechorus" to "Before the chorus", "prehook" to "Before the hook")

@Composable
private fun Full(session: SocialSession, v: BarvisSong, t: Track?, id: String, load: Load<BarvisSong>, purpose: (BarvisPoint, Boolean) -> Unit) {
    val note = v.full
    val o = v.offer
    val waits = v.fullState == "waiting" || v.fullState == "later"
    if (note == null && !waits && o == null) return
    val say = if (v.mine) purpose else null
    Section("The full read")
    if (waits) Panel { Text(if (v.fullState == "later") "He's back tomorrow for it" else "He's reading every line", style = Type.title); Text("You'll get a note when it's there.", style = Type.small) }
    if (note != null) {
        if (note.path != null || note.next != null) Panel {
            note.path?.let { Text(it, style = Type.body) }
            note.next?.let { Text(buildAnnotatedString { withStyle(SpanStyle(color = Colors.text, fontWeight = FontWeight.SemiBold)) { append("For the next draft:") }; append(" $it") }, style = Type.small) }
        }
        note.parts.forEachIndexed { i, p ->
            Box(Modifier.padding(top = 10.dp)) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(PART[p.name] ?: "Part ${p.number ?: (i + 1)}", style = Type.title, modifier = Modifier.weight(1f)); When(session, t, p.at) }
                    Text(p.first, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    p.does?.let { Text(it, style = Type.body) }
                    val head = Type.tiny.copy(color = Colors.text, fontWeight = FontWeight.SemiBold)
                    p.best?.let { Text("Close reading", style = head); Point(session, it, t) }
                    p.also?.let { Point(session, it, t) }
                    p.work?.let { Text("Work on", style = head); Point(session, it, t, how = false, say = say) }
                    p.puzzled?.let { Text("Couldn't place", style = head); Point(session, it, t, how = false, say = say) }
                    p.rhymes?.let { Text(it, style = Type.small) }
                }
            }
        }
        if (note.numbers.isNotEmpty()) Box(Modifier.padding(top = 10.dp)) { Panel { Text("In numbers", style = Type.title); for (x in note.numbers) Text(x, style = Type.small) } }
    } else if (!waits && o != null) Panel {
        Text("A closer read of how the song develops, with specific passages, sound measurements when available, and options to explore.", style = Type.body)
        if (v.fullState == "failed") Text("He couldn't do it last time.", style = Type.small.copy(color = Colors.warn))
        if (!o.open) {
            Text(if (o.why == "lyrics") "Add lyrics, or start your song’s goal with “Instrumental” for a full review if sound measurements are available." else "He only reads English so far.", style = Type.small)
            if (o.why == "lyrics") Push("Add lyrics", { session.open(Route.EditTrack(id)) }, look = Look.Quiet, height = 38.dp)
        } else {
            o.includedRemaining?.let { left -> Text("Membership · ${count(left, "full review")} available on your rolling 7-day plan", style = Type.small) }
            Push(if (o.free) "Use included review" else "Read it for ${o.credits} credits", { if (o.free) session.sendHim(id, load, "He's on it", "kind" to "full") else session.payForRead(id, o, load) }, Modifier.fillMaxWidth(), icon = Glyph.Ear)
            if (!o.free && o.includedRemaining == null) Text("Membership includes weekly full reviews.", style = Type.tiny)
        }
    }
}

/** Credits only, and only ones they have: the app sells nothing. */
private fun SocialSession.payForRead(id: String, o: BarvisOffer, load: Load<BarvisSong>) = show { close ->
    SheetBody("The full read") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("It takes ${o.credits} credits, and you have ${o.have}. If he can't do it, you get them back.", style = Type.body.copy(color = Colors.dim))
            if (o.have >= o.credits) Push("Use ${o.credits} credits", { close(); sendHim(id, load, "He's on it", "kind" to "full", "with" to "credits") }, Modifier.fillMaxWidth(), icon = Glyph.Ear)
            else Push("Earn them by judging", { close(); open(Route.Judge) }, Modifier.fillMaxWidth())
            Push("Not now", close, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

// For the team: by whose ears he goes ------------------------------------------------------

private val TAKES = listOf("wanted" to "Wanted", "fine" to "Fine", "depends" to "Depends", "wrong" to "Mistake")

@Composable
fun StylesPage(session: SocialSession) {
    val load = session.load("styles") { session.api.get("/v1/admin/styles").list("styles") { it } }
    Page("How Barvis hears styles", session) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            Text("What the people who love a style expect of it. He asks a model once for each, and you have the last word.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            Ready(load) { l ->
                if (l.isEmpty()) Empty(Glyph.Ear, "None yet", "They come with the first songs he listens to.")
                else Column {
                    for (s in l) {
                        val sound = s.optString("kind") == "sound"
                        val about = listOfNotNull(
                            if (sound) "A sound" else "Writing" + (s.str("within")?.let { ", in ${kindName(it)}" } ?: ""), if (s.optInt("no") > 0) "${s.optInt("no")} of ${s.optInt("told")} artists disagree" else null,
                            s.str("changedBy")?.let { "changed by ${if (it == "artists") "the artists" else "the team"}" },
                        ).joinToString(", ")
                        MenuRow(kindName(s.optString("name")), if (sound) Glyph.Headphones else Glyph.Lyrics, about = about, arrow = true) { session.open(Route.StylePage(s.optString("key"), s.optString("name"))) }
                    }
                }
            }
        }
    }
}

@Composable
fun StylePage(session: SocialSession, key: String, name: String) {
    val path = "/v1/admin/styles/${SocialApi.q(key)}"
    val load = session.load("style-$key") { session.api.get(path).getJSONObject("style") }
    Page(kindName(name), session, load.value?.let { s -> if (s.optString("kind") == "sound") "How it sounds" else "A kind of writing" + (s.str("within")?.let { ", in ${kindName(it)}" } ?: "") }) {
        Ready(load) { s ->
            val all = s.getJSONObject("allCares")
            val judges = s.getJSONObject("judges")
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 12.dp, bottom = 30.dp)) {
                Panel {
                    Text("People come for", style = Type.title)
                    Text(s.strings("cares").joinToString { all.optString(it) }.ifEmpty { "Not known" }, style = Type.body)
                    Text((if (s.optString("known") == "partly") "The model only half knows this style. " else "") + when (val by = s.str("changedBy")) { null -> "As the model said it."; "artists" -> "Artists have softened it."; else -> "Last changed by @$by." }, style = Type.small)
                }
                Section("What judges ask for")
                Panel {
                    val asks = judges.optJSONObject("asks")
                    if (asks == null) Text("Shown from ${judges.optInt("needs")} judges on. So far ${judges.optInt("judges")}.", style = Type.small)
                    else {
                        Text(listOf("bars" to "the bars", "delivery" to "the delivery", "song" to "the song itself").joinToString { (k, n) -> "${count(asks.optInt(k), "time")} $n" } + ". Told to keep something ${count(asks.optInt("keep"), "time")}.", style = Type.body)
                        Text("From ${count(judges.optInt("judges"), "judge")} and ${count(judges.optInt("comments"), "comment")}. Only counts, no words.", style = Type.small)
                    }
                }
                Section("How they take it")
                for (x in s.list("traits") { it }) Box(Modifier.padding(top = 10.dp)) {
                    val now = TAKES.indexOfFirst { it.first == x.optString("take") }
                    Panel {
                        Text(x.optString("says").replaceFirstChar { it.uppercase() }, style = Type.body)
                        if (s.optBoolean("can")) Chips(TAKES.map { it.second }, now, { i ->
                            if (i != now) session.call { load.value = session.api.patch(path, "takes" to JSONObject().put(x.optString("id"), TAKES[i].first)).getJSONObject("style") }
                        }, inset = 0.dp) else Text(TAKES[now].second, style = Type.title)
                        val told = x.optInt("told")
                        if (told > 0 || x.optBoolean("fixed")) Text(listOfNotNull(if (told > 0) "Told to ${count(told, "artist")}: ${x.optInt("purpose")} on purpose, ${x.optInt("no")} not useful" else null, if (x.optBoolean("fixed")) "Set by the team" else null).joinToString(". "), style = Type.tiny)
                    }
                }
            }
        }
    }
}
