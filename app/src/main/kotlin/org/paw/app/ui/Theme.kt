package org.paw.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.R

// The look of the logo: an obsidian navy field, cyan, violet and gold on it,
// lettering that is nearly white. Surfaces are told apart by how light they
// are and not by lines around them: the song lies deepest, panels over it,
// cards on the panels, controls on the cards. Every tappable thing is at least
// 40 dp tall.

/** Below this the layouts stack instead of sitting side by side: portrait on
 *  a phone, or any narrow window. */
val COMPACT_WIDTH = 640.dp

/** Landscape on a phone is short, not narrow: rows collapse to one. */
val SHORT_HEIGHT = 520.dp

/** The one place for the app's colours: violet for what you do, gold for what is won. The website's are the same (web/public/app.css), and a test holds them together. */
object Colors {
    /** Where the song lies. */
    val bg = Color(0xFF0C101B)
    /** What is cut into a card: grooves, wells, empty meters. */
    val well = Color(0xFF101524)
    val panel = Color(0xFF151B2D)
    /** Cards on a panel. */
    val raised = Color(0xFF1E2640)
    /** Controls on a card. */
    val up = Color(0xFF2A3457)
    val line = Color(0xFF262F4B)
    val text = Color(0xFFF1F0FA)
    val dim = Color(0xFF9AA3BF)
    /** On anything bright. */
    val ink = Color(0xFF0B1020)
    val accent = Color(0xFFA694FA)
    /** Switched on. */
    val on = Color(0xFF55D4E6)
    val red = Color(0xFFF0474E)
    val green = Color(0xFF5DBB74)
    val warn = Color(0xFFE9BB68)

    /** Waveforms where no track lends its colour: takes and the song list. */
    val clip = Color(0xFF19213A)
    val wave = Color(0xFFB4BEDA)
}

/** Each track's own colour: its name, its clips, its place in the tools. */
internal val TrackColors = listOf(
    Color(0xFF9E8CFF), Color(0xFFFF6F61), Color(0xFF45A6F5), Color(0xFFF2B13C),
    Color(0xFF3FC48F), Color(0xFFEE6BB0), Color(0xFFA5C84B), Color(0xFF38BCCB),
)

internal fun trackColor(track: org.paw.app.model.Track): Color =
    track.colorIndex?.let { TrackColors.getOrNull(it) } ?: trackColor(track.id)

/** By id, so a track keeps its colour when others come and go. */
fun trackColor(trackId: Int): Color =
    if (trackId < 0) Colors.accent else TrackColors[Math.floorMod(trackId - 1, TrackColors.size)]

object Dimens {
    val touch: Dp = 40.dp
    val touchBig: Dp = 52.dp
    val corner: Dp = 12.dp
    val card: Dp = 18.dp
    val gap: Dp = 8.dp
    val pad: Dp = 12.dp
}

// One face for everything: Onest (assets/third-party-licenses). Numbers
// that change under the eye (clock, dB, times) have figures of one width: in
// others a moving number jitters sideways.

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun face(weight: Int) = Font(R.font.onest, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
val Face = FontFamily(face(400), face(500), face(600), face(700), face(800))
private const val EVEN_FIGURES = "tnum"

val TitleStyle = TextStyle(
    fontFamily = Face,
    fontSize = 20.sp,
    fontWeight = FontWeight.Bold,
    color = Colors.text,
)

val NameStyle = TextStyle(
    fontFamily = Face,
    fontSize = 15.sp,
    fontWeight = FontWeight.SemiBold,
    color = Colors.text,
)

val BodyStyle = TextStyle(
    fontFamily = Face,
    fontSize = 14.sp,
    color = Colors.text,
    lineHeight = 20.sp,
)

val DimStyle = BodyStyle.copy(color = Colors.dim, fontSize = 13.sp, lineHeight = 18.sp)

/** Headings inside panels, and the smallest words. */
val LabelStyle = TextStyle(
    fontFamily = Face,
    fontSize = 13.sp,
    fontWeight = FontWeight.SemiBold,
    color = Colors.dim,
)

val ButtonStyle = TextStyle(
    fontFamily = Face,
    color = Colors.text,
    fontSize = 13.5.sp,
    fontWeight = FontWeight.SemiBold,
)

val NumberStyle = TextStyle(
    fontFamily = Face,
    fontSize = 13.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = EVEN_FIGURES,
    color = Colors.text,
)

val NumberDimStyle = NumberStyle.copy(color = Colors.dim, fontSize = 12.sp)

val ClockStyle = NumberStyle.copy(fontSize = 28.sp, fontWeight = FontWeight.Bold)
