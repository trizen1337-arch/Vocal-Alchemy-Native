package org.paw.app.social

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.paw.app.ui.Colors

// Songs, battles, pictures, beats, people and crews, as they appear in the
// feed and in lists. The feed's cards run edge to edge like Rap Fame's.

/** How loud each of the [n] bars is, 0 to 1. Without a shape from the song, one that belongs to [seed]. */
private fun bars(peaks: String, seed: String, n: Int): FloatArray =
    if (peaks.length >= 8) FloatArray(n) { (peaks[it * peaks.length / n].digitToIntOrNull(36) ?: 0) / 35f }
    else { val r = java.util.Random(seed.hashCode().toLong()); FloatArray(n) { 0.3f + 0.7f * r.nextFloat() * r.nextFloat() + 0.12f * sin(it * 0.7f) }.also { a -> a.indices.forEach { a[it] = a[it].coerceIn(0.1f, 1f) } } }

/** A song's picture. One without gets a record drawn from its own sound, so no two look the same. */
@Composable
fun Cover(path: String?, seed: String, modifier: Modifier = Modifier, corner: Dp = 10.dp, peaks: String = "", art: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.clip(RoundedCornerShape(corner)), contentAlignment = Alignment.Center) {
        Picture(path, Modifier.matchParentSize().then(art).background(Colors.raised)) { Record(seed, peaks) }
        content()
    }
}

@Composable
private fun BoxScope.Record(seed: String, peaks: String) {
    val (a, b) = coverColors(seed)
    Canvas(Modifier.matchParentSize()) {
        val s = minOf(size.width, size.height)
        drawRect(Brush.linearGradient(listOf(lerp(a, Colors.bg, 0.12f), lerp(b, Colors.bg, 0.3f)), Offset.Zero, Offset(size.width, size.height)))
        val c = Offset(size.width / 2, size.height / 2)
        val inner = s * 0.2f
        val n = if (s > 300) 72 else 36
        val loud = bars(peaks, seed, n)
        val thick = (2 * PI.toFloat() * inner / n) * 0.52f
        for (i in 0 until n) {
            val t = (i.toFloat() / n) * 2f * PI.toFloat() - PI.toFloat() / 2
            val from = inner + s * 0.025f
            val to = from + s * (0.02f + 0.17f * loud[i])
            drawLine(Color.White.copy(alpha = 0.86f), c + Offset(cos(t) * from, sin(t) * from), c + Offset(cos(t) * to, sin(t) * to), thick, StrokeCap.Round)
        }
        drawCircle(Colors.bg.copy(alpha = 0.42f), inner, c)
        drawCircle(Color.White.copy(alpha = 0.86f), s * 0.022f, c)
    }
}

/** The song's shape along the bottom of its cover: lit as far as it has played, and a tap jumps there. */
@Composable
fun Waveform(peaks: String, seed: String, played: Float, modifier: Modifier = Modifier, color: Color = Colors.accent, rest: Color = Color.White.copy(alpha = 0.5f), onSeek: ((Float) -> Unit)? = null) {
    val loud = remember(peaks, seed) { bars(peaks, seed, 72) }
    Canvas(modifier.then(if (onSeek != null) Modifier.pointerInput(onSeek) { detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) } } else Modifier)) {
        val step = size.width / loud.size
        for (i in loud.indices) {
            val h = (size.height * loud[i]).coerceAtLeast(step * 0.6f)
            drawRoundRect(if ((i + 0.5f) / loud.size <= played) color else rest, Offset(i * step + step * 0.2f, size.height - h), Size(step * 0.6f, h), CornerRadius(step * 0.3f))
        }
    }
}

/** Play or pause on a dark disc. */
@Composable
fun PlayDisc(playing: Boolean, size: Dp, modifier: Modifier = Modifier, back: Color = Color.Black.copy(alpha = 0.42f), tint: Color = Color.White) {
    Box(modifier.size(size).clip(CircleShape).background(back).semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
        Icon(if (playing) Glyph.Pause else Glyph.Play, tint, size * 0.46f)
    }
}

/** The strip over a card that says what kind it is by its colour. */
@Composable
private fun Band(color: Color?, label: String?, content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (color != null) Modifier.background(Brush.verticalGradient(listOf(color.copy(alpha = 0.34f), Color.Transparent))) else Modifier)) {
        if (label != null) Text(label, style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = if (label != null) 13.dp else 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

private val PLAY_MARKS = listOf(1_000_000, 500_000, 250_000, 100_000, 50_000, 25_000, 10_000, 5_000, 2_500, 1_000, 500, 100)
fun playMark(plays: Int): Int? = PLAY_MARKS.firstOrNull { plays >= it }

val REACTIONS = listOf("fire" to "🔥 Fire", "dope" to "💎 Dope", "bars" to "🎤 Bars", "goat" to "🐐 GOAT", "smooth" to "🧈 Smooth", "cold" to "🧊 Cold")
fun emoji(kind: String): String = REACTIONS.firstOrNull { it.first == kind }?.second?.substringBefore(' ') ?: "👏"

/** A song or a photo, the size of the feed. [whole] is its own page, where nothing is cut short. */
@Composable
fun SongCard(track: Track, session: SocialSession, from: List<Track> = listOf(track), whole: Boolean = false) {
    val t = session.now(track)
    val openIt = { if (!whole) session.open(Route.TrackPage(t.id)) }
    // The picture's own colour stands around it and fades into what is said below.
    val tone = LocalPictures.current?.tones?.get(t.cover ?: "") ?: if (t.isPhoto) Colors.panel else lerp(coverColors(t.id).first, coverColors(t.id).second, 0.5f)
    Column(Modifier.fillMaxWidth().background(Colors.panel).background(Brush.verticalGradient(0f to Color.Transparent, 0.16f to tone.copy(alpha = 0.1f), 0.62f to tone.copy(alpha = 0.34f), 1f to Color.Transparent))) {
        Band(if (t.isPhoto) PhotoColor else if (t.together) FeatColor else null, if (t.isPhoto) "Photo" else if (t.together) "Collab" else null) {
            if (!t.together) Face(t.artist, 44.dp) { session.open(Route.ProfilePage(t.artist.handle)) }
            else Box(Modifier.clickable { session.peopleOf(t) }) { Faces(t.people, 42.dp) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).clickable { if (!t.together) session.open(Route.ProfilePage(t.artist.handle)) else session.peopleOf(t) }) {
                if (!t.together) Name(t.artist)
                else Text(t.names(" · "), style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!t.together) Text(if (t.artist.rookie) "New here" else "@${t.artist.handle}", style = Type.tiny.copy(color = if (t.artist.rookie) Colors.green else Colors.dim))
            }
            when (t.slot) {
                "boost" -> Tag("Boosted", Colors.warn, Glyph.Rocket)
                "push" -> Tag("Pushed", Color(0xFFFF9A4D), Glyph.Fire)
                "crew" -> Tag("Crew push", Colors.accent, Glyph.Group)
            }
        }
        if (t.isPhoto) PhotoArt(t, Modifier.clickable(onClick = openIt)) else SongArt(t, session, from)
        SongFoot(t, session, whole)
    }
}

@Composable
private fun PhotoArt(t: Track, modifier: Modifier) {
    // Its own shape, between a wide picture and a poster, as soon as it is known.
    val shape = LocalPictures.current?.shapes?.get(t.cover ?: "") ?: 1f
    Picture(t.cover, Modifier.padding(horizontal = 12.dp).fillMaxWidth().aspectRatio(shape.coerceIn(0.8f, 1.8f)).clip(ArtShape).border(1.dp, ArtEdge, ArtShape).then(modifier).background(Colors.well))
}

private val ArtShape = RoundedCornerShape(20.dp)
private val ArtEdge = Color.White.copy(alpha = 0.12f)

@Composable
private fun SongArt(t: Track, session: SocialSession, from: List<Track>) {
    val player = session.player
    val here = player.current == t.id
    val on = here && player.playing
    Cover(t.cover, t.id, Modifier.padding(horizontal = 12.dp).fillMaxWidth().aspectRatio(1f).clip(ArtShape).clickable { session.play(t, from) }, corner = 20.dp, peaks = t.peaks, art = swaying(session, t.id, on)) {
        Box(Modifier.matchParentSize().border(1.dp, ArtEdge, ArtShape))
        if (t.rank != null) {
            Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(PillShape).background(Color.Black.copy(alpha = 0.42f)).border(1.dp, ArtEdge, PillShape).clickable { session.open(Route.Charts()) }.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Chart, Colors.warn, 12.dp)
                Text(" #${t.rank}", style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.Bold))
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (t.featured) FameTag("Featured", Glyph.Award)
            playMark(t.plays)?.let {
                Text("%,d plays".format(it), style = Type.tiny.copy(color = Colors.ink, fontWeight = FontWeight.Bold), modifier = Modifier.clip(PillShape).background(Color(0xFFE4E8F4)).padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        if (t.audio != null) PlayRing(t.peaks, if (here) player.progress else 0f, on, here && player.loading)
    }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(t.title, style = Type.h2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (t.explicit) { Spacer(Modifier.width(7.dp)); Explicit() }
        }
        Spacer(Modifier.width(10.dp))
        Text(if (here && player.positionMs > 0) "${clock(player.positionMs)} / ${clock(t.durationMs)}" else clock(t.durationMs), style = Type.tiny.copy(fontFeatureSettings = "tnum"))
    }
    Scrubber(if (here) player.progress else 0f, Modifier.fillMaxWidth().padding(horizontal = 14.dp), onSeek = if (here) ({ f -> player.seekTo((f * player.durationMs).toLong()) }) else null)
}

/** The mark of rough words. */
@Composable
fun Explicit() = Text("E", style = Type.tiny.copy(color = Colors.ink, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 12.sp), textAlign = TextAlign.Center, modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(Colors.dim).width(14.dp).semantics { contentDescription = "Explicit" })

@Composable
private fun SongFoot(t: Track, session: SocialSession, whole: Boolean) {
    val mine = session.isMe(t.artist)
    val thrown = remember(t.id) { Thrown() }
    val view = LocalView.current
    var picking by remember(t.id) { mutableStateOf(false) }
    val pick: (String) -> Unit = { kind ->
        // Taking one back is quiet, and so is a visitor's, who is asked to sign in.
        if (session.signedIn && kind !in t.yourReactions) thrown.give(kind)
        picking = false
        session.react(t, kind)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = if (t.isPhoto) 8.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                LikeButton(t.youLiked, springing(if (thrown.kind == "like") thrown.turn else 0), onLong = if (mine) null else ({ picking = true })) { if (session.signedIn && !t.youLiked) thrown.give("like"); session.like(t) }
                Answers(thrown, { it == "like" }, view)
                if (picking) ReactionPicker(t.yourReactions, pick) { picking = false }
            }
            Text(compact(t.likes), style = Type.title, modifier = Modifier.clip(PillShape).clickable { session.open(Route.Likers(t.id)) }.padding(horizontal = 9.dp, vertical = 10.dp))
            // What people threw at it so far.
            for ((kind, n) in t.reactions.entries.sortedByDescending { it.value }.take(3)) Text("${emoji(kind)} $n", style = Type.small.copy(color = if (kind in t.yourReactions) Colors.accent else Colors.text), modifier = Modifier.padding(end = 10.dp))
            // The same as holding the like down, for everyone who can't or doesn't know to.
            if (!mine) Box(contentAlignment = Alignment.Center) {
                IconButton(Glyph.React, "React", { picking = true }, springing(if (thrown.kind != "like") thrown.turn else 0), tint = if (t.yourReactions.isEmpty()) Colors.dim else Colors.accent, icon = 21.dp)
                Answers(thrown, { it != "like" }, view)
            }
            Spacer(Modifier.weight(1f))
            if (!whole && t.collabId != null) TextAction("Collaborate", { session.open(Route.CollabPage(t.collabId)) })
            MoreMenu(session.trackMenu(t), Glyph.Dots, Colors.dim)
        }
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text(
                listOfNotNull(if (t.at > 0) ago(t.at) else null, if (t.isPhoto) null else count(t.plays, "play"), (t.sound + t.writing).joinToString(transform = ::kindName).ifEmpty { t.genre.ifBlank { null }?.let(::genreName) }, if (t.battleOnly) "Battle verse" else null).joinToString("  ·  "),
                style = Type.small,
            )
            if (t.description.isNotBlank()) {
                var all by remember(t.id) { mutableStateOf(whole) }
                var cut by remember(t.id) { mutableStateOf(false) }
                Words(t.description, session, Modifier.padding(top = 6.dp), maxLines = if (all) Int.MAX_VALUE else 2) { if (!all) cut = it }
                if (cut && !all) Text("more", style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable { all = true }.padding(vertical = 4.dp))
            }
            if (t.beat != null || t.beatCredit.isNotBlank()) {
                Row(
                    Modifier.padding(top = 9.dp).clip(PillShape).background(Colors.raised).then(if (t.beat != null) Modifier.clickable { session.open(Route.BeatPage(t.beat.id)) } else Modifier).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Glyph.Beat, Colors.on, 15.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(t.beat?.let { b -> b.title + (b.by?.let { " by ${it.label}" } ?: "") } ?: "Beat: ${t.beatCredit}", style = Type.small.copy(color = Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            FootAction(Glyph.Comment, if (t.comments > 0) compact(t.comments) else "Comment") { if (!whole) session.open(Route.TrackPage(t.id)) }
            FootAction(Glyph.Share, "Share") { session.share(t) }
            Spacer(Modifier.weight(1f))
            if (!mine && session.signedIn && !t.isPhoto && !t.battleOnly) IconButton(Glyph.Rocket, "Send it to Hot", { session.pushToHot(t) }, icon = 22.dp)
            if (!t.isPhoto) IconButton(Glyph.AddToList, "Add to a playlist", { session.addToPlaylist(t) }, icon = 22.dp)
        }
        if (mine && !t.isPhoto && !t.battleOnly) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Chart, "Numbers", { session.open(Route.StatsPage(t.id)) }, size = 46.dp, back = Colors.up, tint = Colors.warn)
            Push("Get feedback", { session.open(Route.GetFeedback(t.id)) }, Modifier.weight(1f), look = Look.Quiet, height = 46.dp)
            Push("Send to Hot", { session.pushToHot(t) }, Modifier.weight(1f), look = Look.Fame, icon = Glyph.Fire, height = 46.dp)
        }
    }
}

@Composable
fun LikeButton(on: Boolean, modifier: Modifier = Modifier, size: Dp = 40.dp, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).background(if (on) Colors.accent else Colors.up).combinedClickable(onLongClickLabel = "Choose a reaction", onLongClick = onLong, onClick = onClick).semantics { contentDescription = if (on) "Liked" else "Like" },
        contentAlignment = Alignment.Center,
    ) { Icon(if (on) Glyph.LikeFilled else Glyph.Like, if (on) Colors.ink else Colors.text, size * 0.5f) }
}

@Composable
private fun FootAction(g: Glyph, text: String, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = 44.dp).clip(PillShape).clickable(onClick = onClick).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(g, Colors.text, 20.dp)
        Spacer(Modifier.width(7.dp))
        Text(text, style = Type.title.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp))
    }
}

/** A song in a list: tap the cover to play it, the rest to open it. */
@Composable
fun SongRow(track: Track, session: SocialSession, from: List<Track> = listOf(track), rank: Int? = null, about: String? = null, inset: Dp = 16.dp, trail: @Composable RowScope.() -> Unit = {}) {
    val t = session.now(track)
    val player = session.player
    val here = player.current == t.id
    val shut = { session.message = SEALED }
    Row(Modifier.fillMaxWidth().clickable { if (t.sealed) shut() else session.open(Route.TrackPage(t.id)) }.padding(horizontal = inset, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) Rank(rank)
        Cover(t.cover, t.id, Modifier.size(54.dp).clickable { if (t.sealed) shut() else session.play(t, from) }, peaks = t.peaks) { if (t.sealed) LockDisc(28.dp) else if (t.audio != null) PlayDisc(here && player.playing, 28.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (t.isPhoto) t.description.ifBlank { "Photo" } else t.title, style = Type.title.copy(color = if (here) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (t.explicit) { Spacer(Modifier.width(6.dp)); Explicit() }
            }
            Text(t.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (about != null) Text(about, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.collabId != null) IconButton(Glyph.Handshake, "Collaborate", { session.open(Route.CollabPage(t.collabId)) }, tint = Colors.accent)
        trail()
    }
}

@Composable
fun Rank(n: Int) = Text("$n", style = Type.stat.copy(color = if (n <= 3) Colors.warn else Colors.dim, fontSize = if (n < 100) 17.sp else 14.sp, fontFeatureSettings = null), textAlign = TextAlign.Center, modifier = Modifier.width(34.dp).padding(end = 6.dp))

// Battles --------------------------------------------------------------------

/** What a tap on the verse of a blind call says. */
private const val SEALED = "Nobody hears this one until it's answered"

/** Where the play button would be, on a verse that is closed. */
@Composable
private fun LockDisc(size: Dp) = Box(Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) { Icon(Glyph.Lock, Color.White, size * 0.46f) }

/** Two verses against each other: both covers side by side, each half plays its own. */
@Composable
fun BattleCard(battle: Battle, session: SocialSession, whole: Boolean = false) {
    val b = session.now(battle)
    val openIt = { if (!whole) session.open(Route.BattlePage(b.id)) }
    val left = b.by?.artist
    val right = b.to?.artist ?: b.calledOut
    Column(Modifier.fillMaxWidth().background(Colors.panel)) {
        Band(BattleColor, if (b.status == "done") "Battle over" else if (b.status == "open" && b.direct) "Call-out" else if (b.status == "open") "Open battle" else "Battle") {
            Row(Modifier.weight(1f).clickable(enabled = left != null) { session.open(Route.ProfilePage(left!!.handle)) }, verticalAlignment = Alignment.CenterVertically) {
                if (left != null) { Face(left, 42.dp, ring = if (b.winner == "by") Colors.warn else null, plain = b.winner != null); Spacer(Modifier.width(8.dp)); Name(left, Modifier.weight(1f, fill = false), Type.title.copy(fontSize = 14.sp)) }
            }
            Spacer(Modifier.width(10.dp))
            Row(Modifier.weight(1f).clickable(enabled = right != null) { session.open(Route.ProfilePage(right!!.handle)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                if (right != null) { Name(right, Modifier.weight(1f, fill = false), Type.title.copy(fontSize = 14.sp)); Spacer(Modifier.width(8.dp)); Face(right, 42.dp, ring = if (b.winner == "to") Colors.warn else null, plain = b.winner != null) }
                else Text("You?", style = Type.title.copy(color = Colors.dim, fontSize = 14.sp))
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().aspectRatio(1.62f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Verse(b, "by", b.by, session, Modifier.weight(1f).fillMaxHeight(), whole)
                Verse(b, "to", b.to, session, Modifier.weight(1f).fillMaxHeight(), whole)
            }
            Box(Modifier.align(Alignment.Center).size(48.dp).clip(CircleShape).background(Colors.panel).padding(3.dp).clip(CircleShape).background(BattleColor), contentAlignment = Alignment.Center) {
                Icon(Glyph.Battle, Color.White, 22.dp)
            }
        }
        if (b.title.isNotBlank()) Text(b.title, style = Type.h2, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp).clickable(onClick = openIt))
        VoteBar(b, session)
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b.status == "open" && !whole) FootAction(Glyph.Battle, "Check it out", openIt)
            else FootAction(Glyph.Comment, if (b.comments > 0) compact(b.comments) else "Comment", openIt)
            FootAction(Glyph.Share, "Share") { session.shareInChat("battle:${b.id}") }
            Spacer(Modifier.weight(1f))
            Text(
                when (b.status) {
                    "voting" -> "${count(b.votes, "vote")}  ·  ${left(b.votingEnds)} left"
                    "open" -> "${left(b.answerBy)} to answer"
                    "done" -> count(b.votes, "vote")
                    else -> ""
                },
                style = Type.small,
            )
        }
    }
}

@Composable
private fun Verse(b: Battle, side: String, t: Track?, session: SocialSession, modifier: Modifier, whole: Boolean) {
    val player = session.player
    if (t == null) {
        Column(modifier.background(Colors.raised).padding(start = 30.dp, end = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Glyph.Mic, Colors.dim, 30.dp)
            Spacer(Modifier.height(8.dp))
            Text(if (b.direct) "Waiting for ${b.calledOut?.label ?: "an answer"}" else "Waiting for someone to step up", style = Type.small, textAlign = TextAlign.Center)
            // On the battle's own page the same button stands under the card.
            if (!whole && b.canAnswer(session)) {
                Spacer(Modifier.height(10.dp))
                Push(if (b.direct) "Answer it" else "Respond", { session.answer(b) }, look = Look.Fame, height = 42.dp)
            }
        }
        return
    }
    val here = player.current == t.id
    val heard = if (side == "by") b.heardBy else b.heardTo
    val need = if (side == "by") b.needBy else b.needTo
    Cover(t.cover, t.id, modifier.clickable { if (!t.sealed) session.playVerse(b, side) else if (whole) session.message = SEALED else session.open(Route.BattlePage(b.id)) }, corner = 0.dp, peaks = t.peaks) {
        Scrim(0.85f)
        if (t.sealed) LockDisc(56.dp) else PlayDisc(here && (player.playing || player.loading), 56.dp)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(9.dp)) {
            Text(t.title, style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            if (t.sealed) Text(if (b.status == "open") "Opens when answered" else "Never opened", style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else if (here) Bar(player.progress, height = 3.dp, back = Color.White.copy(alpha = 0.3f))
            else if (b.live && need > 0 && b.yourSide == null && b.yourVote == null) Row(verticalAlignment = Alignment.CenterVertically) {
                if (heard >= need) { Icon(Glyph.Check, Colors.green, 13.dp); Text(" Heard", style = Type.tiny.copy(color = Colors.green)) } else Text(clock(t.durationMs), style = Type.tiny)
            } else Text(clock(t.durationMs), style = Type.tiny)
        }
    }
}

/** Voting: a thumb for either side once both were heard, and the split after that. */
@Composable
private fun VoteBar(b: Battle, session: SocialSession) {
    val share = b.byShare
    if (b.status == "open") return Text(
        if (b.blind) (if (b.yourSide == "by") "Blind: nobody hears yours until it's answered." else if (session.isMe(b.calledOut)) "Your move. You hear theirs once yours is in." else "Blind: both verses open once it's answered.")
        else if (b.yourSide == "by") "They hear yours, then answer on the same beat." else if (session.isMe(b.calledOut)) "Your move: a verse on the same beat." else if (b.direct) "${b.calledOut?.label ?: "They"} can answer with a verse on the same beat." else "Anyone can answer with a verse on the same beat.",
        style = Type.small, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
    )
    val ready = b.needBy > 0 && b.needTo > 0 && b.heardBy >= b.needBy && b.heardTo >= b.needTo
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val can = b.live && b.yourSide == null && b.yourVote == null
        Thumb(b.yourVote == "by" || b.winner == "by", can && ready, Colors.accent, "Vote for ${b.by?.artist?.label}") { if (can) if (ready) session.vote(b, "by") else session.message = "Hear both verses first" }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (share != null) {
                Row(Modifier.fillMaxWidth()) {
                    Text("${Math.round(share * 100)}%", style = Type.stat.copy(color = Colors.accent), modifier = Modifier.weight(1f))
                    if (b.winner == "draw") Text("Draw", style = Type.title)
                    Text("${100 - Math.round(share * 100)}%", style = Type.stat.copy(color = Colors.warn), textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
                Bar(share, color = Colors.accent, back = Colors.warn, height = 7.dp)
            } else Text(
                when {
                    b.yourSide != null -> "The score shows when voting ends"
                    ready -> "Who took it?"
                    b.live -> "Hear both verses, then vote"
                    else -> ""
                },
                style = if (ready && can) Type.title else Type.small, textAlign = TextAlign.Center,
            )
        }
        Thumb(b.yourVote == "to" || b.winner == "to", can && ready, Colors.warn, "Vote for ${b.to?.artist?.label}") { if (can) if (ready) session.vote(b, "to") else session.message = "Hear both verses first" }
    }
}

@Composable
private fun Thumb(on: Boolean, ready: Boolean, color: Color, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (on) color else if (ready) color.copy(alpha = 0.25f) else Colors.raised).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(if (on) Glyph.LikeFilled else Glyph.Like, if (on) Colors.ink else if (ready) color else Colors.dim, 23.dp) }
}

// Smaller pieces of lists ----------------------------------------------------

/** A beat: its picture, tempo and kind, and a button that plays it. */
@Composable
fun BeatRow(beat: Beat, session: SocialSession, rank: Int? = null, onOpen: () -> Unit, trail: (@Composable () -> Unit)? = null) {
    val player = session.player
    val here = player.current == "beat:${beat.id}"
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Colors.panel).clickable(onClick = onOpen).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) Rank(rank)
        Cover(beat.cover, beat.id, Modifier.size(60.dp), peaks = beat.peaks)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(beat.title, style = Type.title.copy(color = if (here) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(beat.facts.ifEmpty { clock(beat.durationMs) }, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (here) Bar(player.progress, Modifier.padding(top = 3.dp, end = 10.dp), height = 3.dp)
            else Text(listOfNotNull(beat.by.label, if (beat.uses > 0) count(beat.uses, "song") else null).joinToString("  ·  "), style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trail?.invoke()
        Spacer(Modifier.width(6.dp))
        PlayDisc(here && (player.playing || player.loading), 44.dp, Modifier.clip(CircleShape).clickable { session.play(beat) }, back = if (here) Colors.accent else Colors.up, tint = if (here) Colors.ink else Colors.text)
    }
}

/** Someone in a list, with a Follow button where it makes sense. */
@Composable
fun PersonRow(person: Person, session: SocialSession, about: String? = null, rank: Int? = null, follow: Boolean = true, lines: Int = 1, onClick: () -> Unit = { session.open(Route.ProfilePage(person.handle)) }, trail: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) Rank(rank)
        Face(person, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Name(person)
            Text(about ?: "@${person.handle}", style = Type.small, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
        trail()
        if (follow && session.signedIn && !session.isMe(person)) session.following(person)?.let { FollowButton(it) { session.follow(person, !it) } }
    }
}

@Composable
fun FollowButton(on: Boolean, modifier: Modifier = Modifier, height: Dp = 36.dp, onClick: () -> Unit) {
    if (on) Row(modifier.heightIn(min = height).clip(PillShape).background(Colors.raised).clickable(onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(Glyph.Check, Colors.dim, 14.dp)
        Spacer(Modifier.width(4.dp))
        Text("Following", style = Type.title.copy(color = Colors.dim, fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else Push("Follow", onClick, modifier, height = height)
}

@Composable
fun CrewRow(crew: CrewCard, session: SocialSession, rank: Int? = null, trail: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable { session.open(Route.CrewPage(crew.slug)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rank != null) Rank(rank)
        Emblem(crew.picture, crew.name, 48.dp, hiring = crew.hiring)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(crew.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(count(crew.members, "member"), if (crew.hiring) "Hiring" else null).joinToString("  ·  "), style = Type.small.copy(color = if (crew.hiring) Color(0xFFBE93FF) else Colors.dim))
        }
        trail()
    }
}

/** A playlist as a square: its own picture, or its first four covers. */
@Composable
fun PlaylistTile(p: Playlist, side: Dp, onClick: () -> Unit) {
    Column(Modifier.width(side).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        PlaylistArt(p, Modifier.size(side))
        Text(p.title, style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text(p.by?.label ?: "Deivox", style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PlaylistArt(p: Playlist, modifier: Modifier) {
    if (p.cover != null || p.covers.size < 4) Cover(p.cover ?: p.covers.firstOrNull(), p.id, modifier)
    else Column(modifier.clip(RoundedCornerShape(10.dp))) {
        for (row in p.covers.take(4).chunked(2)) Row(Modifier.weight(1f)) { for (c in row) Picture(c, Modifier.weight(1f).fillMaxHeight().background(Colors.raised)) }
    }
}

/** A song as a tile in a sideways row. */
@Composable
fun SongTile(track: Track, session: SocialSession, from: List<Track>, side: Dp = 148.dp) {
    val here = session.player.current == track.id
    Column(Modifier.width(side).clip(RoundedCornerShape(12.dp)).clickable { session.open(Route.TrackPage(track.id)) }) {
        Cover(track.cover, track.id, Modifier.size(side), peaks = track.peaks) {
            PlayDisc(here && session.player.playing, 40.dp, Modifier.align(Alignment.BottomEnd).padding(0.dp).clip(CircleShape).clickable { session.play(track, from) }, back = Color.Black.copy(alpha = 0.5f))
        }
        Text(track.title, style = Type.title.copy(fontSize = 14.sp, color = if (here) Colors.accent else Colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        Text(track.names(), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row of tiles that runs past the edge. */
@Composable
fun Shelf(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
