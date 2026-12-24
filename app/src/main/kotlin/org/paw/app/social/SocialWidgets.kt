package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors
import org.paw.app.ui.DimStyle
import org.paw.app.ui.Dimens
import org.paw.app.ui.LabelStyle
import org.paw.app.ui.NameStyle
import org.paw.app.ui.TitleStyle

// Pieces the social screens share, in the studio's own visual language.

private val Shape = RoundedCornerShape(Dimens.corner)

@Composable
fun Avatar(person: Person, size: Dp = 40.dp, onClick: (() -> Unit)? = null) {
    val letter = person.label.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    // A steady colour per handle, from the track palette.
    val hue = org.paw.app.ui.trackColor(1 + Math.floorMod(person.handle.hashCode(), 8))
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(hue.copy(alpha = 0.25f))
            .border(1.dp, hue, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = NameStyle.copy(color = hue, fontSize = (size.value * 0.42f).sp))
    }
}

/** A small pill: "Boosted", "Crew push", "Judge". */
@Composable
fun Tag(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text.uppercase(), style = LabelStyle.copy(color = color, fontSize = 10.sp, letterSpacing = 1.sp))
    }
}

/** Multi-line text entry, the single-line field's sibling. */
@Composable
fun TextArea(value: String, onValueChange: (String) -> Unit, placeholder: String, maxLength: Int, modifier: Modifier = Modifier, minHeight: Dp = 80.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(Shape)
            .background(Colors.raised)
            .border(1.dp, Colors.line, Shape)
            .padding(12.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, style = DimStyle)
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.take(maxLength)) },
            textStyle = BodyStyle,
            cursorBrush = SolidColor(Colors.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A labeled single-line field. */
@Composable
fun Field(label: String, value: String, onValueChange: (String) -> Unit, maxLength: Int = 40, hint: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label.uppercase(), style = LabelStyle)
        org.paw.app.ui.NameField(value, onValueChange, Modifier.fillMaxWidth(), maxLength)
        if (hint != null) Text(hint, style = DimStyle)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Shape)
            .background(Colors.panel)
            .border(1.dp, Colors.line, Shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Heading(text: String) = Text(text, style = TitleStyle)

@Composable
fun Note(text: String, color: Color = Colors.dim) = Text(text, style = DimStyle.copy(color = color))

@Composable
fun Loading() = Note("Loading…")

/** A thin progress bar: heard against needed, upload done against total. */
@Composable
fun Bar(fraction: Float, color: Color = Colors.accent, mark: Float? = null) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Colors.raised)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).background(color))
        if (mark != null) {
            Row(Modifier.fillMaxWidth()) {
                if (mark > 0f) Spacer(Modifier.weight(mark.coerceIn(0.001f, 1f)))
                Box(Modifier.width(2.dp).height(6.dp).background(Colors.text))
                if (mark < 1f) Spacer(Modifier.weight((1f - mark).coerceIn(0.001f, 1f)))
            }
        }
    }
}

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * One song in a list: its cover (tap to play), who made it, and its numbers.
 * A boost is always labeled as one; so are pushed and crew-pushed songs.
 */
@Composable
fun TrackCard(
    track: Track,
    session: SocialSession,
    onOpen: () -> Unit,
    onArtist: () -> Unit,
    source: String = track.slot ?: "organic",
    rank: Int? = null,
) {
    val player = session.player
    val isCurrent = player.current == track.id
    var liked by remember(track.id) { mutableStateOf(track.youLiked) }
    var likes by remember(track.id) { mutableIntStateOf(track.likes) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (rank != null) {
            Text("$rank", style = Type.h2.copy(color = if (rank <= 3) Colors.warn else Colors.dim), modifier = Modifier.width(30.dp))
        }
        Cover(track.id, 64.dp, modifier = Modifier.clickable { session.playTrack(track, source) }) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(if (isCurrent && player.playing) Glyph.Pause else Glyph.Play, Color.White, 16.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(track.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                when (track.slot) {
                    "boost" -> { Spacer(Modifier.width(6.dp)); Tag("Boosted", Colors.warn) }
                    "push" -> { Spacer(Modifier.width(6.dp)); Tag("Fresh", Colors.green) }
                    "crew" -> { Spacer(Modifier.width(6.dp)); Tag("Crew", Colors.accent) }
                }
            }
            Text(
                track.artist.label,
                style = Type.small,
                maxLines = 1,
                modifier = Modifier.clickable(onClick = onArtist),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Glyph.Play, Colors.dim, 12.dp)
                Text(" ${compact(track.plays)}", style = Type.tiny)
                Spacer(Modifier.width(12.dp))
                Icon(Glyph.Comment, Colors.dim, 13.dp)
                Text(" ${compact(track.comments)}", style = Type.tiny)
                Spacer(Modifier.width(12.dp))
                Text(clock(track.durationMs), style = Type.tiny)
            }
            if (isCurrent) Bar(if (player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f)
        }
        Column(
            Modifier.clip(CircleShape).clickable {
                val want = !liked
                session.call {
                    session.api.like(track.id, want)
                    liked = want
                    likes += if (want) 1 else -1
                }
            }.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(if (liked) Glyph.HeartFilled else Glyph.Heart, if (liked) Colors.red else Colors.dim, 22.dp)
            Text(compact(likes), style = Type.tiny)
        }
    }
}

@Composable
fun ScoreRow(selected: Int?, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        for (n in 1..10) {
            val on = selected == n
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(Shape)
                    .background(if (on) Colors.accent.copy(alpha = 0.3f) else Colors.raised)
                    .border(1.dp, if (on) Colors.accent else Colors.line, Shape)
                    .clickable { onPick(n) },
                contentAlignment = Alignment.Center,
            ) {
                Text("$n", style = NameStyle.copy(color = if (on) Colors.accent else Colors.text, fontWeight = FontWeight.Bold))
            }
        }
    }
}
