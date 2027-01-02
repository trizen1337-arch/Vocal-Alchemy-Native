package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The studio with no song in it: three ways to begin, whatever somebody makes.
 * What is for later, a file or songs made with others, stands small under them.
 * [onFindBeat] leads to Deivox's own beats; without it the first one opens a
 * song with a place for a beat and the voice.
 */
@Composable
internal fun StartHere(
    onCreate: () -> Unit, onCreateVocal: () -> Unit, onOpenFile: () -> Unit, onMakeBeat: (() -> Unit)?, onFindBeat: (() -> Unit)?,
    library: StudioLibraryState?, onLessons: (() -> Unit)?, modifier: Modifier,
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Column(
        Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text("What do you want to make?", style = TitleStyle.copy(fontSize = 24.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        Way(MicGlyph, Colors.red, "Sing or rap on a beat", if (onFindBeat != null) "Pick a beat, then record over it" else "Add a beat you have, then record over it", "start-sing", onClick = onFindBeat ?: onCreateVocal)
        onMakeBeat?.let { Way(PadsGlyph, Colors.on, "Make a beat", "Pick a style, then change what you like", "make-a-beat", onClick = it) }
        Way(PlusGlyph, Colors.accent, "Start empty", "Add your voice, instruments or drums", "start-empty", onClick = onCreate)
        onLessons?.let { LessonsButton("New here? See the lessons", it) }
    }
    library?.status?.let { Text(it, style = DimStyle, modifier = Modifier.padding(bottom = 8.dp)) }
    Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppButton("Open a project file", accent = Colors.text, height = Dimens.touchBig, outlined = true, modifier = Modifier.weight(1f), onClick = onOpenFile)
        if (library != null) AppButton(if (library.signedIn) "Start a collab" else "Sign in", accent = Colors.text, height = Dimens.touchBig, outlined = true, modifier = Modifier.weight(1f), onClick = library.onStart)
    }
}

/** The way to the picture lessons: quiet, under what people came for. */
@Composable
internal fun LessonsButton(text: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    AppButton(text, onClick = onClick, accent = Colors.accent, height = 48.dp, outlined = true, modifier = Modifier.fillMaxWidth().testTag("open-lessons"))
}

/** One way to begin: a picture, its name and what comes of it. */
@Composable
private fun Way(glyph: Glyph, color: Color, title: String, about: String, tag: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.panel).border(1.dp, Colors.line, RoundedCornerShape(14.dp)).clickable(onClick = onClick).testTag(tag).padding(horizontal = 12.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Colors.raised), contentAlignment = Alignment.Center) { Canvas(Modifier.size(24.dp)) { glyph(color) } }
    Column(Modifier.weight(1f).padding(start = 16.dp)) {
        Text(title, style = NameStyle.copy(fontSize = 16.sp))
        Text(about, style = DimStyle)
    }
}
