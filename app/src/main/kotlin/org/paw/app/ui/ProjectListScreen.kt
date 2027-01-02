package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.paw.app.model.ProjectStore
import org.paw.app.R
import org.paw.app.model.ProjectStore.LibraryAction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

// The song list. Tap a song to open it; everything else about a song lives
// behind its own menu. The one primary action on the screen is New song,
// which makes the song and opens it straight away: naming can wait.

/** What a song row shows: its facts, its actions, a rename field, or the delete choice. */
enum class SongRowMode { Idle, Actions, Renaming, Deleting }

@Composable
fun ProjectListScreen(
    entries: List<ProjectStore.Entry>,
    summaries: Map<java.io.File, ProjectStore.Summary> = emptyMap(),
    onOpen: (ProjectStore.Entry) -> Unit,
    onCreate: () -> Unit,
    onRename: (ProjectStore.Entry, String) -> Boolean,
    onDelete: (ProjectStore.Entry, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    loading: Boolean = false,
    initialRow: Pair<String, SongRowMode>? = null,
    onCreateVocal: () -> Unit = onCreate,
    /** Songs an earlier install left here, and how bringing them in is going. */
    leftBehind: List<String> = emptyList(),
    /** Whether those are in the folder of the app from before it was com.deivox. */
    oldApp: Boolean = false,
    rescue: RescueState? = null,
    onBringSongs: () -> Unit = {},
    onRescueSeen: () -> Unit = {},
    /** A song as one file, and one of those as a song. */
    onShare: (ProjectStore.Entry) -> Unit = {},
    onOpenFile: () -> Unit = {},
    /** Pick a style and hear a whole beat; null where there is none. */
    onMakeBeat: (() -> Unit)? = null,
    /** Deivox's own beats, for whoever is signed in; null where they can't be opened. */
    onFindBeat: (() -> Unit)? = null,
    library: StudioLibraryState? = null,
    removedProjects: suspend () -> List<ProjectStore.Entry> = { emptyList() },
    manage: (suspend (ProjectStore.Entry, LibraryAction) -> Unit)? = null,
    /** The picture lessons; null while they are off. */
    onLessons: (() -> Unit)? = null,
) {
    var filter by remember { mutableStateOf(StudioLibraryFilter.All) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var alphabetical by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(false) }
    var trash by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf(emptyList<ProjectStore.Entry>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(entries, loading) { if (!loading && manage != null) removed = removedProjects() }
    val runAction: (ProjectStore.Entry, LibraryAction) -> Unit = { entry, action ->
        if (!busy && manage != null) {
            busy = true
            message = null
            scope.launch {
                try {
                    manage(entry, action)
                    removed = removedProjects()
                    if (removed.isEmpty()) trash = false
                    message = when (action) {
                        LibraryAction.Duplicate -> "Independent copy saved on this device"
                        LibraryAction.Remove -> "Moved to Recently deleted"
                        LibraryAction.Restore -> "Project restored"
                        else -> null
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { message = e.message ?: "Could not update project" }
                finally { busy = false }
            }
        }
    }
    val rows = remember(entries, library?.localLinks, library?.projects, filter, query, alphabetical, favorites) {
        studioLibraryRows(entries, library?.localLinks.orEmpty(), library?.projects.orEmpty(), if (library == null) StudioLibraryFilter.All else filter, query, alphabetical, favorites)
    }
    // Nothing here and nothing shared: there is no list to show, only ways to begin. One song and it is the list again.
    val empty = !loading && entries.isEmpty() && library?.projects.isNullOrEmpty() && removed.isEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        val compact = maxWidth < COMPACT_WIDTH
        val narrowHeader = maxWidth < 360.dp
        Column(
            Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = if (compact) 16.dp else 24.dp)
                .padding(top = if (compact && !empty) 8.dp else if (compact) 16.dp else 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.deivox_mark), contentDescription = null, modifier = Modifier.size(48.dp))
                HSpace(12.dp)
                Image(painterResource(R.drawable.deivox_wordmark), contentDescription = "Deivox", modifier = Modifier.width(110.dp).height(18.dp))
                Spacer(Modifier.weight(1f))
                IconButton(LibrarySettingsGlyph, tint = Colors.dim, size = 44.dp, enabled = !busy, modifier = Modifier.testTag("library-settings").semantics { contentDescription = "Settings" }, onClick = onOpenSettings)
                // A wide window is short: the action stays in the header
                // instead of taking a row of the list.
                if (!empty && !compact && !busy && !trash) {
                    HSpace(8.dp)
                    onMakeBeat?.let { MakeBeatButton(it, !loading); HSpace(8.dp) }
                    NewProjectButton(onCreate = onCreate, onCreateVocal = onCreateVocal, onOpenFile = onOpenFile, enabled = !loading)
                }
            }
            VSpace(if (compact && !empty) 4.dp else 16.dp)
            if (rescue != null || (leftBehind.isNotEmpty() && !loading)) {
                SongRescueCard(leftBehind, rescue, onBringSongs, onRescueSeen, oldApp)
                VSpace(12.dp)
            }

            if (empty) Text("Studio Library", style = TitleStyle.copy(fontSize = 22.sp))
            if (!empty && !loading && !busy) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (searching && !trash) NameField(query, { query = it }, Modifier.weight(1f), maxLength = 80)
                    else Text(if (trash) "Recently deleted" else "Studio Library", style = TitleStyle.copy(fontSize = if (narrowHeader) 18.sp else 22.sp), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (trash) AppButton("Back", onClick = { trash = false })
                    else {
                        IconButton(if (searching) CheckGlyph else LibrarySearchGlyph, size = 44.dp, tint = if (searching) Colors.accent else Colors.dim,
                            modifier = Modifier.testTag("library-search").semantics { contentDescription = if (searching) "Done" else "Search" },
                            onClick = { searching = !searching; query = "" })
                        if (onLessons != null) IconButton(LibraryLessonsGlyph, size = 44.dp, tint = Colors.dim,
                            modifier = Modifier.testTag("open-lessons").semantics { contentDescription = "See the lessons" }, onClick = onLessons)
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(MoreGlyph, size = 44.dp, tint = if (favorites || alphabetical) Colors.accent else Colors.dim, modifier = Modifier.semantics { contentDescription = "Library options" }, onClick = { menu = true })
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(if (alphabetical) "Sort by recent" else "Sort by name", style = NameStyle) },
                                    onClick = { alphabetical = !alphabetical; menu = false })
                                DropdownMenuItem(text = { Text(if (favorites) "Show all" else "Favorites on device", style = NameStyle) },
                                    onClick = { favorites = !favorites; menu = false })
                                DropdownMenuItem(text = { Text("Recently deleted (${removed.size})", style = NameStyle) },
                                    onClick = { trash = true; menu = false })
                            }
                        }
                    }
                }
                if (favorites && !trash) Text("Favorites on device", style = DimStyle.copy(color = Colors.accent))
                if (trash) Text("Local copies stay here until you erase them. Shared projects are unaffected.", style = DimStyle)
            }
            message?.let { note -> Text(note, style = DimStyle, modifier = Modifier.clickable { message = null }) }
            if (library != null && !empty && !trash && !busy) {
                VSpace(8.dp)
                val segment = RoundedCornerShape(14.dp)
                Row(Modifier.fillMaxWidth().clip(segment).background(Colors.well).border(1.dp, Colors.line, segment).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    StudioLibraryFilter.entries.forEach { choice ->
                        val chosen = choice == filter
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (chosen) Colors.raised else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { filter = choice }.semantics { selected = chosen },
                            contentAlignment = Alignment.Center) {
                            Text(choice.label, style = ButtonStyle.copy(color = if (chosen) Colors.text else Colors.dim))
                        }
                    }
                }
                if (filter != StudioLibraryFilter.Mine) {
                    VSpace(8.dp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(library.status ?: "Shared projects", style = DimStyle, modifier = Modifier.weight(1f))
                        Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = library.onStart).padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center) {
                            Text(if (library.signedIn) "+ Start collab" else "Sign in", style = ButtonStyle.copy(color = Colors.accent))
                        }
                    }
                }
                VSpace(8.dp)
            }
            val listState = rememberLazyListState()
            LaunchedEffect(filter, query, trash, favorites, alphabetical) { listState.scrollToItem(0) }
            when {
                busy -> Text("Updating project…", style = DimStyle)
                trash -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (removed.isEmpty()) item { Text("No deleted projects", style = DimStyle) }
                    items(removed, key = { it.dir.absolutePath }) { entry ->
                        var confirm by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().card().padding(12.dp)) {
                            Text(entry.name, style = NameStyle)
                            Text(if (confirm) "Permanently erase this project and its recordings?" else editedAt(entry.lastModified), style = DimStyle)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AppButton(if (confirm) "Erase forever" else "Restore", accent = if (confirm) Colors.red else Colors.accent,
                                    onClick = { runAction(entry, if (confirm) LibraryAction.Erase else LibraryAction.Restore) })
                                AppButton(if (confirm) "Cancel" else "Erase…", onClick = { confirm = !confirm })
                            }
                        }
                    }
                }
                loading -> Text("Getting your songs…", style = DimStyle)
                empty -> StartHere(onCreate, onCreateVocal, onOpenFile, onMakeBeat, onFindBeat.takeIf { library?.signedIn == true }, library, onLessons, Modifier.weight(1f).fillMaxWidth())
                else -> LazyColumn(
                    Modifier.weight(1f).scrollCues(listState, vertical = true),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (library == null && manage == null) {
                        items(entries, key = { it.dir.absolutePath }) { entry ->
                            val start = initialRow?.takeIf { it.first == entry.name }?.second ?: SongRowMode.Idle
                            SongRow(entry, summaries[entry.dir], compact, start, onOpen, onRename, onDelete, onShare)
                        }
                    } else {
                        items(rows, key = { it.key }) { row ->
                            val entry = row.local
                            val shared = row.shared
                            if (entry != null) {
                                val start = initialRow?.takeIf { it.first == entry.name }?.second ?: SongRowMode.Idle
                                SongRow(entry, summaries[entry.dir], compact, start, onOpen, onRename, onDelete, onShare,
                                    sharedInfo = when {
                                        shared?.fresh == true -> "New shared version · v${shared.version}"
                                        shared != null -> "${shared.summary} · On device"
                                        row.linked -> "Collab · Local copy"
                                        else -> null
                                    },
                                    action = if (manage == null) null else runAction,
                                    invite = if (!row.linked && library?.signedIn == true && (summaries[entry.dir]?.lengthFrames ?: 0L) > 0L) library.onInvite else null,
                                    presence = shared?.presence,
                                    onCollabDetails = shared?.let { project -> { library?.onDetails?.invoke(project.id); Unit } })
                            } else if (shared != null) {
                                CloudProjectRow(shared, onOpen = { library?.onOpen?.invoke(shared) }, onDetails = { library?.onDetails?.invoke(shared.id) })
                            }
                        }
                        if (rows.isEmpty()) item {
                            Text(if (query.isNotBlank() || favorites) "No matching projects" else if (filter == StudioLibraryFilter.Collabs) "No collaborations to show" else "No projects yet", style = DimStyle)
                        }
                    }
                    if (onLessons != null) item(key = "lessons") { LessonsButton("See the lessons", onLessons) }
                }
            }
            // On a phone held upright the one primary action sits under the
            // thumb.
            if (!empty && compact && !busy && !trash) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    onMakeBeat?.let { MakeBeatButton(it, !loading, Modifier.weight(1f)) }
                    NewProjectButton(
                        onCreate = onCreate, onCreateVocal = onCreateVocal, onOpenFile = onOpenFile, enabled = !loading,
                        expand = true, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MakeBeatButton(onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) = AppButton(
    "Make a beat", onClick = onClick, enabled = enabled, height = Dimens.touchBig, fontSize = 15.sp, outlined = true, modifier = modifier.testTag("make-a-beat"),
)

/** One primary action, with a small popup of choices instead of more home-screen controls. */
@Composable
private fun NewProjectButton(
    onCreate: () -> Unit,
    onCreateVocal: () -> Unit,
    onOpenFile: () -> Unit,
    enabled: Boolean = true,
    expand: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        AppButton(
            "+  New song", accent = Colors.accent, filled = true,
            height = Dimens.touchBig, fontSize = 15.sp, enabled = enabled,
            modifier = if (expand) Modifier.fillMaxWidth() else Modifier,
            onClick = { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Column {
                Text("Vocal session", style = NameStyle)
                Text("Beat · Lead · Doubles · Ad-libs", style = DimStyle)
            } }, onClick = { open = false; onCreateVocal() })
            DropdownMenuItem(text = { Text("Blank project", style = NameStyle) },
                onClick = { open = false; onCreate() })
            DropdownMenuItem(text = { Column {
                Text("Open a project file", style = NameStyle)
                Text("A song someone sent you, or your own", style = DimStyle)
            } }, onClick = { open = false; onOpenFile() })
        }
    }
}

// One song row. Idle: open on tap, ⋮ at the end. The ⋮ opens a row of
// actions under the facts; renaming swaps the name for a text field;
// deleting swaps the row for the choice of what happens to the recordings.
@Composable
private fun SongRow(
    entry: ProjectStore.Entry,
    summary: ProjectStore.Summary?,
    compact: Boolean,
    initialMode: SongRowMode,
    onOpen: (ProjectStore.Entry) -> Unit,
    onRename: (ProjectStore.Entry, String) -> Boolean,
    onDelete: (ProjectStore.Entry, Boolean) -> Unit,
    onShare: (ProjectStore.Entry) -> Unit,
    action: ((ProjectStore.Entry, LibraryAction) -> Unit)? = null,
    invite: ((ProjectStore.Entry) -> Unit)? = null,
    sharedInfo: String? = null,
    presence: String? = null,
    onCollabDetails: (() -> Unit)? = null,
) {
    var mode by remember(entry.dir) { mutableStateOf(initialMode) }
    var name by remember(entry.dir) { mutableStateOf(entry.name) }
    var nameTaken by remember(entry.dir) { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .libraryRow(mode != SongRowMode.Idle)
            .let { if (mode == SongRowMode.Idle) it.clickable { onOpen(entry) } else it }
            .padding(start = 0.dp, end = 0.dp, top = 10.dp, bottom = 10.dp),
    ) {
        when (mode) {
            SongRowMode.Deleting -> {
                Text(
                    "Delete “${entry.name}”?",
                    style = BodyStyle.copy(color = Colors.red),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                VSpace(8.dp)
                // Stacked in a narrow window, all one width so they read as one choice.
                val w = if (compact || action != null) Modifier.fillMaxWidth() else Modifier
                val buttons: @Composable () -> Unit = {
                    AppButton(if (action != null) "Move to Recently deleted" else "Delete song and recordings", accent = Colors.red, filled = true, fontSize = 12.sp,
                        modifier = w, onClick = { if (action != null) action(entry, LibraryAction.Remove) else onDelete(entry, false) })
                    AppButton("Erase project only, keep audio", accent = Colors.accent, fontSize = 12.sp,
                        modifier = w, onClick = { onDelete(entry, true) })
                    AppButton("Cancel", accent = Colors.dim, fontSize = 12.sp, modifier = w,
                        onClick = { mode = SongRowMode.Idle })
                }
                if (compact || action != null) {
                    Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { buttons() }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
                }
            }
            SongRowMode.Renaming -> {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NameField(name, {
                        name = it
                        nameTaken = false
                    }, Modifier.weight(1f))
                    AppButton("Save", accent = Colors.accent, filled = true, enabled = name.isNotBlank(), onClick = {
                        if (onRename(entry, name)) mode = SongRowMode.Idle else nameTaken = true
                    })
                    AppButton("Cancel", accent = Colors.dim, onClick = { mode = SongRowMode.Idle; name = entry.name })
                }
                if (nameTaken) {
                    Text("A song with that name already exists", style = DimStyle.copy(color = Colors.red),
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
            SongRowMode.Idle, SongRowMode.Actions -> {
                val open = mode == SongRowMode.Actions
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SongThumbnail(summary, Modifier.size(width = 82.dp, height = 56.dp))
                    HSpace(12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (entry.favorite) "★  ${entry.name}" else entry.name,
                            style = NameStyle.copy(fontSize = 16.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        VSpace(2.dp)
                        Text(
                            summary?.let { songFacts(it) } ?: editedAt(entry.lastModified),
                            style = NumberDimStyle.copy(fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(listOfNotNull(sharedInfo ?: "Local · On device", editedAt(entry.lastModified).takeIf { summary != null }).joinToString(" · "),
                            style = DimStyle.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (presence != null) Text(presence, style = DimStyle.copy(color = Colors.accent), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(
                        MoreGlyph,
                        tint = if (open) Colors.accent else Colors.dim, size = 44.dp,
                        modifier = Modifier.semantics { contentDescription = "Options for ${entry.name}" },
                        onClick = { mode = if (open) SongRowMode.Idle else SongRowMode.Actions },
                    )
                }
                if (open) {
                    onCollabDetails?.let { details ->
                        VSpace(8.dp)
                        AppButton("Collaboration details", onClick = { mode = SongRowMode.Idle; details() }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp))
                    }
                    VSpace(8.dp)
                    AppButton("Share as a project file", accent = Colors.accent, onClick = { mode = SongRowMode.Idle; onShare(entry) },
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp))
                    if (action != null) {
                        VSpace(8.dp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton(if (entry.favorite) "Unfavorite" else "Favorite", modifier = Modifier.weight(1f),
                                onClick = { mode = SongRowMode.Idle; action(entry, LibraryAction.Favorite) })
                            AppButton("Duplicate", modifier = Modifier.weight(1f),
                                onClick = { mode = SongRowMode.Idle; action(entry, LibraryAction.Duplicate) })
                        }
                    }
                    if (invite != null) {
                        VSpace(8.dp)
                        AppButton("Invite collaborators", modifier = Modifier.fillMaxWidth(), onClick = { mode = SongRowMode.Idle; invite(entry) })
                    }
                    VSpace(8.dp)
                    Row(
                        Modifier.fillMaxWidth().padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppButton("Rename", onClick = { name = entry.name; mode = SongRowMode.Renaming },
                            modifier = Modifier.weight(1f))
                        AppButton("Delete…", accent = Colors.red, onClick = { mode = SongRowMode.Deleting },
                            modifier = Modifier.weight(1f))
                        AppButton("Cancel", accent = Colors.dim, onClick = { mode = SongRowMode.Idle },
                            modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** "4 tracks, 1:23" for a song with audio, "empty" before the first take. */
private fun songFacts(s: ProjectStore.Summary): String {
    val n = s.clips.size
    val tracks = "${s.tempoBpm.toInt()} BPM · " + if (n == 1) "1 track" else "$n tracks"
    return if (s.lengthFrames > 0) "$tracks · ${formatShortTime(s.lengthFrames, s.sampleRate)}"
    else "$tracks · empty"
}

/** The date without its year when it is this year's. */
private fun editedAt(millis: Long): String {
    val cal = java.util.Calendar.getInstance()
    val year = cal.get(java.util.Calendar.YEAR)
    cal.timeInMillis = millis
    val pattern = if (cal.get(java.util.Calendar.YEAR) == year) "d MMM HH:mm" else "d MMM yyyy"
    return SimpleDateFormat(pattern, Locale.US).format(Date(millis))
}

/**
 * The song's arrangement in miniature: a row per track, its clips as bars
 * along the song's length. Beat tracks draw in the accent, as on the timeline.
 */
@Composable
private fun SongThumbnail(summary: ProjectStore.Summary?, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(9.dp)).background(Colors.panel).border(1.dp, Colors.line, RoundedCornerShape(9.dp))) {
        val pad = 5.dp.toPx()
        val s = summary
        if (s == null || s.clips.isEmpty() || s.lengthFrames <= 0L) {
            // Nothing recorded yet: the empty lanes, so the box still reads
            // as a song and not as a missing image.
            val lanes = (s?.clips?.size ?: 2).coerceIn(1, 6)
            val rowH = (size.height - 2 * pad) / lanes
            for (i in 1 until lanes) {
                val y = pad + i * rowH
                drawLine(Colors.line, Offset(pad, y), Offset(size.width - pad, y))
            }
            return@Canvas
        }
        val w = size.width - 2 * pad
        val rowH = ((size.height - 2 * pad) / s.clips.size).coerceAtMost(7.dp.toPx())
        val top = (size.height - rowH * s.clips.size) / 2f
        s.clips.forEachIndexed { i, clips ->
            val color = if (i in s.patternTracks) Colors.accent.copy(alpha = 0.8f) else Colors.wave.copy(alpha = 0.7f)
            for ((a, b) in clips) {
                val x0 = pad + a.toFloat() / s.lengthFrames * w
                val x1 = pad + b.toFloat() / s.lengthFrames * w
                drawRoundRect(
                    color,
                    topLeft = Offset(x0, top + i * rowH + rowH * 0.15f),
                    size = Size((x1 - x0).coerceAtLeast(1.5f), rowH * 0.7f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun CloudProjectRow(project: StudioLibraryProject, onOpen: () -> Unit, onDetails: () -> Unit) {
    Row(Modifier.fillMaxWidth().libraryRow().clickable(onClick = onOpen).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SongThumbnail(null, Modifier.size(width = 82.dp, height = 56.dp))
        HSpace(12.dp)
        Column(Modifier.weight(1f)) {
            Text(project.title, style = NameStyle.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (project.canOpen) "Cloud · ${project.summary}" else project.summary, style = DimStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            project.presence?.let { Text(it, style = DimStyle.copy(color = Colors.accent), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(editedAt(project.updatedAt), style = NumberDimStyle.copy(fontSize = 11.sp))
        }
        IconButton(MoreGlyph, size = 44.dp, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Options for ${project.title}" }, onClick = onDetails)
    }
}

/** Shared metadata is fetched for the signed-in account, never written to disk. */
enum class StudioLibraryFilter(val label: String) { All("All"), Mine("Mine"), Collabs("Collabs") }

data class StudioLibraryProject(
    val id: String, val title: String, val summary: String, val updatedAt: Long,
    val presence: String?, val canOpen: Boolean,
    val owned: Boolean = false, val fresh: Boolean = false, val version: Int = 0,
)

data class StudioLibraryState(
    val localLinks: Map<java.io.File, String>,
    val projects: List<StudioLibraryProject>,
    val signedIn: Boolean,
    val status: String?,
    val onStart: () -> Unit,
    val onOpen: (StudioLibraryProject) -> Unit,
    val onDetails: (String) -> Unit,
    val onInvite: ((ProjectStore.Entry) -> Unit)? = null,
)

internal data class StudioLibraryRow(
    val local: ProjectStore.Entry? = null, val shared: StudioLibraryProject? = null, val linked: Boolean = false,
) {
    val key: String get() = local?.let { "local:${it.dir.absolutePath}" } ?: "shared:${shared!!.id}"
    val at: Long get() = maxOf(local?.lastModified ?: 0L, shared?.updatedAt ?: 0L)
}

/** Match by immutable shared ID, never title. Do not hide a local project,
 * including additional local copies or copies no longer accessible online. */
internal fun studioLibraryRows(
    entries: List<ProjectStore.Entry>,
    links: Map<java.io.File, String>,
    projects: List<StudioLibraryProject>,
    filter: StudioLibraryFilter,
    query: String = "", alphabetical: Boolean = false, favorites: Boolean = false,
): List<StudioLibraryRow> {
    val byId = projects.associateBy { it.id }
    val local = entries.map { entry ->
        val id = links[entry.dir]
        StudioLibraryRow(entry, id?.let { byId[it] }, id != null)
    }
    val ids = entries.mapNotNull { links[it.dir] }.toSet()
    val cloud = projects.distinctBy { it.id }.filter { it.id !in ids }.map { StudioLibraryRow(shared = it, linked = true) }
    val term = query.trim()
    val matches = (local + cloud).filter { row ->
        if (favorites && row.local?.favorite != true) return@filter false
        if (term.isNotEmpty() && listOfNotNull(row.local?.name, row.shared?.title, row.shared?.summary).none { it.contains(term, ignoreCase = true) }) return@filter false
        when (filter) {
            StudioLibraryFilter.All -> true
            StudioLibraryFilter.Mine -> !row.linked || row.shared?.owned == true
            StudioLibraryFilter.Collabs -> row.linked
        }
    }
    return if (alphabetical) matches.sortedBy { (it.local?.name ?: it.shared?.title.orEmpty()).lowercase() }
    else matches.sortedByDescending { it.at }
}



/** Actual arrangement thumbnails and a separator rather than another filled card. */
private fun Modifier.libraryRow(expanded: Boolean = false): Modifier = this
    .then(if (expanded) Modifier.clip(RoundedCornerShape(12.dp)).background(Colors.panel) else Modifier)
    .drawBehind { drawLine(Colors.line, Offset(0f, size.height - 0.5.dp.toPx()), Offset(size.width, size.height - 0.5.dp.toPx()), strokeWidth = 1.dp.toPx()) }

private val LibrarySearchGlyph: Glyph = { c ->
    val w = size.width
    drawCircle(c, radius = w * 0.27f, center = Offset(w * 0.42f, w * 0.42f), style = Stroke(w * 0.09f))
    drawLine(c, Offset(w * 0.62f, w * 0.62f), Offset(w * 0.87f, w * 0.87f), w * 0.09f, StrokeCap.Round)
}
private val LibraryLessonsGlyph: Glyph = { c ->
    val w = size.width
    val stroke = Stroke(w * 0.07f)
    drawRoundRect(c, Offset(w * 0.10f, w * 0.16f), Size(w * 0.38f, w * 0.68f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = stroke)
    drawRoundRect(c, Offset(w * 0.52f, w * 0.16f), Size(w * 0.38f, w * 0.68f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = stroke)
    drawLine(c, Offset(w * 0.50f, w * 0.24f), Offset(w * 0.50f, w * 0.85f), w * 0.06f, StrokeCap.Round)
}
private val LibrarySettingsGlyph: Glyph = { c ->
    val w = size.width
    val mid = Offset(w / 2f, w / 2f)
    drawCircle(c, w * 0.28f, mid, style = Stroke(w * 0.085f))
    drawCircle(c, w * 0.10f, mid, style = Stroke(w * 0.07f))
    repeat(8) { i ->
        val a = i * kotlin.math.PI / 4
        val x = kotlin.math.cos(a).toFloat(); val y = kotlin.math.sin(a).toFloat()
        drawLine(c, Offset(mid.x + x * w * 0.31f, mid.y + y * w * 0.31f),
            Offset(mid.x + x * w * 0.44f, mid.y + y * w * 0.44f), w * 0.1f, StrokeCap.Round)
    }
}
