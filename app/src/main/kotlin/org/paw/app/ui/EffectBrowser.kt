package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.paw.app.SongController
import org.paw.app.model.EffectKind
import org.paw.app.model.LibraryEffect
import org.paw.app.model.PluginInfo
import org.paw.app.model.TUNE_ID

/** What an effect is called on screen. */
internal fun effectTitle(plugin: PluginInfo): String =
    LibraryEffect.of(plugin.id)?.title ?: plugin.name.removePrefix("PAW ").removePrefix("paw ")

/**
 * Every effect there is: by kind, by a word, or the starred ones first. A tap
 * adds one, set so that it can be heard.
 */
@Composable
internal fun EffectBrowser(controller: SongController, onPick: (PluginInfo) -> Unit, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Add effect", style = NameStyle, modifier = Modifier.weight(1f))
        AppButton("Cancel", accent = Colors.dim, onClick = onCancel)
    }
    val catalog = controller.catalog
    if (catalog.isEmpty()) {
        Text("Scanning effects…", style = DimStyle, modifier = Modifier.padding(vertical = 12.dp))
        return
    }
    var words by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<EffectKind?>(null) }
    var starredOnly by remember { mutableStateOf(false) }
    val starred = controller.starredEffects
    val here = remember(catalog) { catalog.associateBy { it.id } }

    Box(contentAlignment = Alignment.CenterStart) {
        NameField(words, { words = it }, Modifier.fillMaxWidth().testTag("effect-search"))
        if (words.isEmpty()) Text("Search: echo, warm, wide…", style = DimStyle, modifier = Modifier.padding(horizontal = 13.dp))
        else IconButton(CloseGlyph, onClick = { words = "" }, tint = Colors.dim, modifier = Modifier.align(Alignment.CenterEnd).semantics { contentDescription = "Clear search" })
    }
    val chips = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).scrollCues(chips, vertical = false, color = Colors.panel).horizontalScroll(chips),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Toggle("All", kind == null && !starredOnly, Colors.accent, onClick = { kind = null; starredOnly = false })
        Toggle("Starred", starredOnly, Colors.warn, onClick = { starredOnly = !starredOnly; kind = null })
        for (k in EffectKind.entries) Toggle(k.title, kind == k, Colors.accent, onClick = { kind = k.takeIf { kind != k }; starredOnly = false })
    }

    val all = LibraryEffect.entries.filter { it.id in here && it.matches(words) }
    @Composable
    fun group(title: String?, some: List<LibraryEffect>) {
        if (some.isEmpty()) return
        if (title != null) SectionLabel(title, Modifier.padding(top = 10.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().panel()) {
            some.forEachIndexed { i, e ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
                PickRow(e.title, e.line, e.id in starred, { controller.starEffect(e.id, it) }) { onPick(here.getValue(e.id)) }
            }
        }
    }
    val external = catalog.filter { !it.isBuiltin && it.id != TUNE_ID && words.lowercase() in it.name.lowercase() }
    when {
        starredOnly -> group(null, all.filter { it.id in starred })
        kind != null -> group(null, all.filter { it.kind == kind })
        words.isNotBlank() -> group(null, all)
        else -> {
            group("Starred", all.filter { it.id in starred })
            for (k in EffectKind.entries) group(k.title, all.filter { it.kind == k })
        }
    }
    val none = if (starredOnly) all.none { it.id in starred } else all.none { kind == null || it.kind == kind }
    if (none && external.isEmpty()) Text(
        if (words.isBlank()) "Nothing here yet. Tap the star next to an effect to keep it here." else "Nothing that fits “$words”.",
        style = DimStyle, modifier = Modifier.padding(vertical = 12.dp),
    )
    if (external.isNotEmpty() && kind == null && !starredOnly) {
        SectionLabel("Effects folder", Modifier.padding(top = 16.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().panel()) {
            external.forEachIndexed { i, it ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
                PickRow(it.name, "${it.ports.size} controls", null, {}) { onPick(it) }
            }
        }
    }
}

@Composable
private fun PickRow(title: String, line: String, star: Boolean?, onStar: (Boolean) -> Unit, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onPick).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = DimStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (star != null) IconButton(
            if (star) StarGlyph else StarOutlineGlyph, onClick = { onStar(!star) }, tint = if (star) Colors.warn else Colors.dim, size = 48.dp,
            modifier = Modifier.semantics { contentDescription = if (star) "Take the star off $title" else "Star $title" },
        ) else HSpace(8.dp)
    }
}
