package org.paw.app.social

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.paw.app.ui.Colors

// Deivox Radio: one line of songs for everyone, picked by the team, with the
// best of the week in between. It goes on by itself while you do other things.

private val Dial = Brush.linearGradient(listOf(Colors.warn.copy(alpha = 0.30f), Colors.accent.copy(alpha = 0.26f), Colors.panel))

/** Whether it is this line that is on, and not one of the stations beside it. */
private val SocialSession.here: Boolean get() = onAir && station == null
/** The song that is on for you: the one in the player when you're tuned in, or what the line starts with. */
private fun SocialSession.onNow(line: List<Track>): Track? = if (here) nowPlaying ?: line.firstOrNull() else line.firstOrNull()

/** Dark where the icon is, and hardly there at the rim. */
private val Shade = Brush.radialGradient(0f to Colors.bg.copy(alpha = 0.72f), 0.58f to Colors.bg.copy(alpha = 0.72f), 1f to Colors.bg.copy(alpha = 0.25f))

/** With [art] the song's cover fills the button, darkened in the middle so that play can be read on any picture. */
@Composable
private fun TuneButton(session: SocialSession, r: Station, size: Int, art: Track? = null) {
    val busy = session.here && (session.player.playing || session.player.loading)
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Colors.warn).clickable { session.tuneIn(r.line, why = r.why) }.semantics { contentDescription = if (busy) "Pause the radio" else "Play the radio" },
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) {
            // What is left of the gold is a ring around it.
            Cover(art.cover, art.id, Modifier.matchParentSize().padding(2.dp), corner = size.dp, peaks = art.peaks)
            Box(Modifier.matchParentSize().padding(2.dp).clip(CircleShape).background(Shade))
        }
        Icon(if (busy) Glyph.Pause else Glyph.Play, if (art != null) Color.White else Colors.ink, (size * 0.42f).dp)
    }
}

/** On Discover: what is on, and a button to tune in. Not there while nothing is on. */
@Composable
fun OnAir(session: SocialSession) {
    var r by remember { mutableStateOf(Station(emptyList(), emptyMap())) }
    Work(Unit) { session.quietly { session.api.radio() }?.let { r = it } }
    val t = session.onNow(r.line) ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp)).background(Colors.panel).background(Dial).clickable { session.open(Route.Radio) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TuneButton(session, r, 56, t)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Glyph.Radio, Colors.warn, 16.dp); Text("  Deivox Radio", style = Type.title.copy(color = Colors.warn)) }
            Text(t.title, style = Type.title.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Glyph.Right, Colors.dim, 18.dp)
    }
}

// The Radio tab ----------------------------------------------------------------------------
// A dial with Deivox Radio in front and the stations behind it, what is on, and
// under it everything else there is to hear. The same as in web/public/js/radio.js.

private const val LIVE = "live"
private const val SHORT = 4
private const val LONG = 24

/** What the dial has, by key and name: the line that is the same for everybody, your own, the team's, and some of each kind. */
private fun dialOf(d: ListenHome?): List<Pair<String, String>> {
    fun of(id: String, n: Int) = d?.stations?.firstOrNull { it.id == id }?.stations.orEmpty().take(n).map { it.key to it.name }
    return listOf(LIVE to "Deivox Radio") + of("top", 9) + of("team", 3) + of("mood", 6) + of("moment", 4)
}

/** The dial. The station you pick comes to the needle. */
@Composable
private fun Dial(list: List<Pair<String, String>>, at: String, onPick: (String) -> Unit) {
    val scroll = rememberScrollState()
    val wide = remember { mutableStateMapOf<String, Int>() }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(62.dp).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.18f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        },
    ) {
        val room = constraints.maxWidth
        val side = maxWidth * 0.42f
        val before = with(LocalDensity.current) { side.roundToPx() }
        val i = list.indexOfFirst { it.first == at }
        // Where the needle has to go, once every station before it has been measured.
        val to = if (i < 0 || list.take(i + 1).any { it.first !in wide }) null else before + list.take(i).sumOf { wide[it.first] ?: 0 } + (wide[at] ?: 0) / 2 - room / 2
        var there by remember { mutableStateOf(false) }
        LaunchedEffect(to) {
            if (to == null) return@LaunchedEffect
            if (there) scroll.animateScrollTo(to.coerceAtLeast(0)) else scroll.scrollTo(to.coerceAtLeast(0))
            there = true
        }
        Row(
            Modifier.fillMaxHeight().horizontalScroll(scroll).selectableGroup().drawBehind {
                var x = 0f
                while (x < size.width) { drawLine(Colors.text.copy(alpha = 0.35f), Offset(x, size.height - 9.dp.toPx()), Offset(x, size.height), 1.5.dp.toPx()); x += 11.dp.toPx() }
            },
        ) {
            Spacer(Modifier.width(side))
            for ((key, name) in list) {
                val on = key == at
                Box(Modifier.fillMaxHeight().onSizeChanged { wide[key] = it.width }.selectable(on, role = Role.RadioButton) { onPick(key) }.padding(horizontal = 17.dp)) {
                    Text(name, style = Type.title.copy(color = if (on) Colors.warn else Colors.text.copy(alpha = 0.68f), fontSize = if (on) 17.sp else 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold), maxLines = 1, modifier = Modifier.padding(top = 9.dp))
                    Box(Modifier.align(Alignment.BottomCenter).width(if (on) 3.dp else 2.dp).height(if (on) 26.dp else 16.dp).clip(PillShape).background(if (on) Colors.warn else Colors.text.copy(alpha = 0.5f)))
                }
            }
            Spacer(Modifier.width(side))
        }
    }
}

/** The song's own colours behind the page, fading into it. */
@Composable
private fun Glow(t: Track) {
    val (a, b) = coverColors(t.id)
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.74f).background(Brush.linearGradient(listOf(a.copy(alpha = 0.46f), b.copy(alpha = 0.30f)))).clipToBounds()) {
        // An older phone can't blur, and shows less of the picture instead.
        val blurs = Build.VERSION.SDK_INT >= 31
        Cover(t.cover, t.id, Modifier.matchParentSize().scale(1.3f).then(if (blurs) Modifier.blur(46.dp) else Modifier).alpha(if (blurs) 0.55f else 0.14f), corner = 0.dp, peaks = t.peaks)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Colors.bg.copy(alpha = 0.44f), 0.35f to Colors.bg.copy(alpha = 0.44f), 1f to Colors.bg)))
    }
}

@Composable
fun RadioPage(session: SocialSession) {
    val onKey = if (session.onAir) session.station?.key ?: LIVE else null
    var at by rememberSaveable { mutableStateOf(onKey ?: LIVE) }
    var all by rememberSaveable(at) { mutableStateOf(false) }
    // Whatever is tuned in to elsewhere, the dial stands on it.
    LaunchedEffect(onKey) { if (onKey != null) at = onKey }
    val live = at == LIVE
    val home = session.load("listen") { ListenHome.from(session.api.get("/v1/listen")) }
    val load = session.load(if (live) "radio" else "station-$at") { if (live) session.api.radio() else session.api.station(at) }
    val got = load.value
    val on = onKey == at
    val busy = on && (session.player.playing || session.player.loading)
    // While it is on, what is shown is what is really coming.
    val line = if (on && session.queue.songs.isNotEmpty()) session.queue.songs.drop(session.queue.at(session.player.current).coerceAtLeast(0)) else got?.line.orEmpty()
    val why = if (on) session.why else got?.why.orEmpty()
    val now = (if (on) session.nowPlaying else null) ?: line.firstOrNull()
    val next = line.filter { it.id != now?.id }
    fun tune(from: Track?) { if (live) session.tuneIn(got?.line ?: line, from, why) else session.tuneTo(at, got, from) }
    // With the radio on, turning the dial is hearing the next station. With it off, it is only looking.
    var follow by remember { mutableStateOf(false) }
    LaunchedEffect(got != null, at) { if (got != null && follow) { follow = false; if (!on) tune(null) } }
    val dial = dialOf(home.value).let { l -> if (l.any { it.first == at }) l else listOf(l.first(), at to ((if (on) session.station?.name else null) ?: got?.station?.name ?: "Station")) + l.drop(1) }

    Box(Modifier.fillMaxSize().background(Colors.bg)) {
        if (now != null) Glow(now)
        Page("Radio", session, clear = true, root = true, actions = {
            if (session.me?.isTeam == true) IconButton(Glyph.Shield, "The team's picks", { session.open(Route.RadioPicks) }, tint = Colors.warn)
            IconButton(Glyph.Heart, "Songs you like", { session.open(Route.Liked) })
            IconButton(Glyph.Clock, "What you played", { session.open(Route.History) })
            IconButton(Glyph.Settings, "Your listening", { session.open(Route.Listening) })
        }) {
            if (!session.listener && session.tab == Tab.Radio) FeedTabs(session)
            Pull(load.busy || home.busy, { load.again(); home.again() }) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 34.dp)) {
                    item("dial") { Dial(dial, at) { key -> if (key != at) { follow = session.onAir && (session.player.playing || session.player.loading); at = key } } }
                    if (now != null) {
                        item("now") {
                            val pick = if (live) got?.picks?.get(now.id) else null
                            val about = if (live) "Picked by the team, with new songs in between" else got?.station?.about
                            OnNow(session, session.now(now), pick, why[now.id], busy, about, if (live) null else at, { tune(if (on) null else now) }) { if (on) session.skip(1) else tune(line.getOrNull(1)) }
                        }
                        if (next.isNotEmpty()) item("next") { Section("Coming up", if (next.size > SHORT) (if (all) "Fewer" else "All") else null) { all = !all } }
                        items(next.take(if (all) LONG else SHORT), key = { "n-${it.id}" }) { t ->
                            RadioRow(session, t, if (live) got?.picks?.get(t.id)?.note?.ifBlank { null } else null, why[t.id]) { if (on) session.jumpTo(t) else tune(t) }
                        }
                    } else item("now") {
                        if (got != null) Empty(Glyph.Radio, "Nothing on yet", if (live) "The team is picking the first songs." else "There isn't enough music for this one.")
                        else if (load.failed != null && !load.busy) Ready(load) {}
                        // As tall as what comes, so that nothing jumps.
                        else Box(Modifier.fillMaxWidth().height(coverSide() + 252.dp).padding(top = 22.dp), contentAlignment = Alignment.TopCenter) { Box(Modifier.size(coverSide()).clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.07f))) }
                    }
                    val d = home.value
                    if (d != null) radioShelves(session, d) else if (got != null) item("rest") { Ready(home) {} }
                }
            }
        }
    }
}

/** How large the cover is: on a small phone the buttons have to fit under it. */
@Composable
private fun coverSide() = LocalConfiguration.current.run { minOf(256f, screenHeightDp * 0.34f, screenWidthDp * 0.66f) }.dp

/** What is on, large, with what to do about it. */
@Composable
private fun OnNow(session: SocialSession, t: Track, pick: Pick?, why: Why?, busy: Boolean, about: String?, station: String?, onPlay: () -> Unit, onNext: () -> Unit) {
    val side = coverSide()
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(side).shadow(18.dp, RoundedCornerShape(24.dp))) {
            Cover(t.cover, t.id, Modifier.matchParentSize(), corner = 24.dp, peaks = t.peaks, art = swaying(session, t.id, busy && session.nowPlaying?.id == t.id))
            if (busy) Row(Modifier.padding(12.dp).height(26.dp).clip(PillShape).background(Colors.bg.copy(alpha = 0.8f)).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Colors.red)); Spacer(Modifier.width(6.dp))
                Text("On air", style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.Bold))
            }
        }
        Text(t.title, style = Type.h1, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.dp).clickable { session.open(Route.TrackPage(t.id)) })
        Text(t.names(), style = Type.body.copy(color = Colors.text.copy(alpha = 0.82f), fontSize = 16.sp), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { session.open(Route.ProfilePage(t.artist.handle)) }.padding(4.dp))
        val note = if (pick != null) (if (pick.note.isBlank()) "Picked by ${pick.by?.label ?: "the team"}" else "“${pick.note}”  ${pick.by?.label ?: "The team"}") else why?.text
        if (note != null) Text(note, style = Type.small.copy(color = if (pick != null || why?.kind == "team") Colors.warn else Colors.text.copy(alpha = 0.78f)), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            IconButton(if (t.youLiked) Glyph.LikeFilled else Glyph.Like, if (t.youLiked) "Take the like back" else "Like", { session.like(t) }, tint = if (t.youLiked) Colors.accent else Colors.text, size = 52.dp)
            Box(Modifier.size(80.dp).clip(CircleShape).background(Colors.warn).clickable(onClick = onPlay).semantics { contentDescription = if (busy) "Pause the radio" else "Play the radio" }, contentAlignment = Alignment.Center) { Icon(if (busy) Glyph.Pause else Glyph.Play, Colors.ink, 34.dp) }
            IconButton(Glyph.Next, "Next", onNext, size = 52.dp)
        }
        Text((if (about.isNullOrBlank()) "" else about.removeSuffix(".") + ". ") + "No ads, and skip as much as you like.", style = Type.tiny.copy(color = Colors.text.copy(alpha = 0.72f)), textAlign = TextAlign.Center)
        if (station != null) TextAction("More about this station", { session.open(Route.StationPage(station)) })
    }
}

@Composable
private fun RadioRow(session: SocialSession, t: Track, note: String?, why: Why? = null, trail: @Composable () -> Unit = { MoreMenu(session.trackMenu(t), Glyph.Dots, Colors.dim, 40.dp) }, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.cover, t.id, Modifier.size(50.dp), corner = 10.dp, peaks = t.peaks)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (note != null) Text("“$note”", style = Type.tiny.copy(color = Colors.warn), maxLines = 2, overflow = TextOverflow.Ellipsis)
            else if (why != null) Text(why.text, style = Type.tiny.copy(color = if (why.kind == "team") Colors.warn else Type.tiny.color), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(clock(t.durationMs), style = Type.small.copy(fontFeatureSettings = "tnum"))
        trail()
    }
}

/** For the team: every pick, and a way to add one. */
@Composable
fun RadioPicksPage(session: SocialSession) {
    val load = session.load("radio-picks") { session.api.radioPicks() }
    fun off(t: Track) = session.call { session.api.delete("/v1/radio/${t.id}"); load.value = load.value?.filter { it.track?.id != t.id }; session.message = "${t.title} is off the radio" }
    Page("The team's picks", session, "On Deivox Radio", actions = { IconButton(Glyph.Plus, "Add a song", { session.pickForRadio { load.again() } }) }) {
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.Radio, "No picks yet", "Add songs here, or with the shield on any song. Until then the radio plays the best of the week.", "Add a song") { session.pickForRadio { load.again() } }
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
                item { Text("${count(list.size, "song")}, in a new order every day. New picks are on within five minutes.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(list, key = { it.track!!.id }) { p ->
                    val t = p.track!!
                    RadioRow(session, t, p.note.ifBlank { null }, trail = { IconButton(Glyph.Close, "Take it off", { off(t) }, tint = Colors.dim, size = 40.dp) }) { session.teamTools("track", t.id) { load.again() } }
                }
            }
        }
    }
}

/** Finds a song and puts it on. */
private fun SocialSession.pickForRadio(then: () -> Unit) = show { close ->
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Track>?>(null) }
    Work(q) {
        if (q.isBlank()) { found = null; return@Work }
        delay(300)
        quietly { api.search(q.trim(), "songs") }?.let { found = it.songs }
    }
    SheetBody("Add a song", "Search by its name or its artist.") {
        Column(Modifier.padding(horizontal = 16.dp)) { Input(q, { q = it }, "Song or artist", lead = Glyph.Search) }
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            val list = found
            if (list != null && list.isEmpty()) Text("Nothing by that name.", style = Type.small, modifier = Modifier.padding(20.dp))
            for (t in list.orEmpty()) RadioRow(this@pickForRadio, t, null, trail = { Icon(Glyph.Plus, Colors.dim, 22.dp); Spacer(Modifier.width(10.dp)) }) {
                close()
                askLine("Why this one?", "Listeners see it while it plays", yes = "Put it on", maxLength = 140, lines = 2, about = "You can leave it empty.") { note ->
                    call { api.put("/v1/radio/${t.id}", "note" to note.ifBlank { null }); message = "${t.title} is on Deivox Radio"; then() }
                }
            }
        }
    }
}
