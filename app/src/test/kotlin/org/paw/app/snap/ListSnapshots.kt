package org.paw.app.snap

import java.io.File
import org.junit.Test
import org.paw.app.model.ProjectStore
import org.paw.app.ui.OptionsScreen
import org.paw.app.ui.ProjectListScreen
import org.paw.app.ui.SongRowMode
import org.robolectric.annotation.Config
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import org.junit.Assert.assertTrue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

// The screens outside a song: the song list and Settings.

class ListSnapshots : SnapshotBase() {

    private fun projectList(row: Pair<String, SongRowMode>? = null) {
        val entries = listOf(
            ProjectStore.Entry("Demo Song", File("/x/Demo Song"), 1786043160000L),
            ProjectStore.Entry("Rehearsal 3 Aug", File("/x/Rehearsal 3 Aug"), 1785743160000L),
            ProjectStore.Entry("Riff ideas", File("/x/Riff ideas"), 1785443160000L),
        )
        val sr = 48_000L
        fun span(a: Double, b: Double) = (a * sr).toLong() to (b * sr).toLong()
        val summaries = mapOf(
            File("/x/Demo Song") to ProjectStore.Summary(
                clips = listOf(
                    listOf(span(0.0, 8.0), span(10.0, 21.0)),
                    listOf(span(4.0, 18.0)),
                    listOf(span(0.0, 21.0)),
                    listOf(span(6.0, 14.0)),
                    listOf(span(2.0, 4.0), span(4.0, 6.0), span(12.0, 16.0)),
                ),
                patternTracks = setOf(4),
                lengthFrames = 21 * sr, sampleRate = 48_000, tempoBpm = 112f,
            ),
            File("/x/Rehearsal 3 Aug") to ProjectStore.Summary(
                clips = listOf(listOf(span(0.0, 312.0)), listOf(span(0.0, 312.0))),
                patternTracks = emptySet(),
                lengthFrames = 312 * sr, sampleRate = 48_000, tempoBpm = 120f,
            ),
            File("/x/Riff ideas") to ProjectStore.Summary(
                clips = listOf(emptyList(), emptyList()),
                patternTracks = emptySet(),
                lengthFrames = 0, sampleRate = 48_000, tempoBpm = 120f,
            ),
        )
        content {
            ProjectListScreen(
                entries = entries,
                summaries = summaries,
                onOpen = {}, onCreate = {}, onRename = { _, _ -> true },
                onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
                initialRow = row,
            )
        }
    }

    @Test
    fun projects_portrait() {
        projectList()
        snap("projects-portrait")
    }

    @Test
    @Config(qualifiers = "+land")
    fun projects_landscape() {
        projectList()
        snap("projects-landscape")
    }

    @Test
    fun options_portrait() {
        val c = controller()
        content {
            OptionsScreen(
                prefs = org.paw.app.AppPrefs.of(ApplicationProvider.getApplicationContext()),
                songsPath = "Internal storage / Documents / Deivox",
                effectsPath = "/storage/emulated/0/Android/data/org.paw.app/files/effects",
                onBack = {},
                backLabel = "Song",
                controller = c,
                latencyMs = 10.4f,
            )
        }
        snap("options-portrait")
    }

    @Test
    @Config(qualifiers = "+land")
    fun options_landscape() {
        val c = controller()
        content {
            OptionsScreen(
                prefs = org.paw.app.AppPrefs.of(ApplicationProvider.getApplicationContext()),
                songsPath = "Internal storage / Documents / Deivox",
                effectsPath = "/storage/emulated/0/Android/data/org.paw.app/files/effects",
                onBack = {},
                backLabel = "Song",
                controller = c,
                latencyMs = 10.4f,
            )
        }
        snap("options-landscape")
    }

    @Test
    fun it_asks_after_a_crash() {
        content {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().padding(20.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                org.paw.app.ui.FaultCard("The sound engine stopped", {}, {})
            }
        }
        snap("fault-card")
    }

    /** Every step of making and opening a project file, at its fullest. */
    @Test
    fun project_file() {
        val dir = File.createTempFile("snap", "").apply { delete(); mkdirs() }
        fun f(name: String, mb: Int) = File(dir, name).apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(mb * 1_000_000L) } }
        val song = org.paw.app.model.Song(name = "South Wicked")
        val steps = listOf<Pair<String, org.paw.app.ui.ProjectState>>(
            "asking" to org.paw.app.ui.ProjectState.Asking(dir, org.paw.app.model.ProjectContents(
                song, listOf(f("a.wav", 180)), listOf(f("b.wav", 12), f("c.wav", 9)), listOf(org.paw.app.model.SoundFont("x", "Rhodes 73", f("d.sf2", 34)), org.paw.app.model.SoundFont("y", "Dusty strings", f("e.sf2", 61))), listOf("audio/z.wav"),
            )),
            "making" to org.paw.app.ui.ProjectState.Working("Making the file…", "South Wicked", 0.42f),
            "made" to org.paw.app.ui.ProjectState.Made(f("South Wicked.deivox", 275), 275_000_000L),
            "offered" to org.paw.app.ui.ProjectState.Offered(org.paw.app.model.ProjectCard("South Wicked", 6, 184.0, 93f, 275_000_000L)),
            "opened" to org.paw.app.ui.ProjectState.Opened(org.paw.app.model.OpenedProject("South Wicked 2", dir, besides = "South Wicked", notes = listOf(
                "Keys plays the SoundFont Rhodes 73. Import it under Sounds and it plays again", "One recording was missing where it was made"))),
            "failed" to org.paw.app.ui.ProjectState.Failed("That file wasn't opened", "The file is incomplete. Have it sent again"),
        )
        val at = androidx.compose.runtime.mutableStateOf(steps[0].second)
        content {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().padding(20.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                org.paw.app.ui.ProjectFileCard(at.value, org.paw.app.ui.ProjectActions())
            }
        }
        for ((name, state) in steps) { at.value = state; compose.waitForIdle(); snap("project-file-$name") }
        dir.deleteRecursively()
    }

    @Test
    fun a_song_can_be_shared_and_opened_from_the_list() {
        var shared: String? = null
        var opened = false
        val entry = ProjectStore.Entry("Demo Song", File("/x/Demo Song"), 1786043160000L)
        content {
            ProjectListScreen(entries = listOf(entry), onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
                initialRow = "Demo Song" to SongRowMode.Actions, onShare = { shared = it.name }, onOpenFile = { opened = true })
        }
        snap("project-share-row")
        compose.onNodeWithText("Share as a project file").performClick()
        org.junit.Assert.assertEquals("Demo Song", shared)
        compose.onNodeWithText("+  New song").performClick()
        snap("project-new-song-menu")
        compose.onNodeWithText("Open a project file").performClick()
        assertTrue(opened)
    }

    @Test
    fun projects_empty_portrait() {
        content {
            ProjectListScreen(
                entries = emptyList(),
                onOpen = {}, onCreate = {}, onRename = { _, _ -> true },
                onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
            )
        }
        snap("projects-empty-portrait")
    }

    @Test
    fun vocalSessionIsAnExplicitNewProjectChoice() {
        var selected = false
        content {
            ProjectListScreen(
                entries = listOf(ProjectStore.Entry("Demo Song", File("/x/Demo Song"), 1786043160000L)), onOpen = {}, onCreate = {},
                onCreateVocal = { selected = true },
                onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
            )
        }
        compose.onNodeWithText("+  New song").performTouchInput { click() }
        compose.onNodeWithText("Vocal session").performClick()
        compose.waitForIdle()
        assertTrue(selected)
    }

    private fun library(signedIn: Boolean, projects: List<org.paw.app.ui.StudioLibraryProject> = emptyList(), start: () -> Unit = {}) =
        org.paw.app.ui.StudioLibraryState(emptyMap(), projects, signedIn, null, start, {}, {})

    /** With nothing here yet there are three ways to begin, and each goes where it says. */
    @Test
    fun an_empty_studio_offers_three_ways_to_begin() {
        val went = mutableListOf<String>()
        val signedIn = androidx.compose.runtime.mutableStateOf(true)
        content {
            ProjectListScreen(
                entries = emptyList(), onOpen = {}, onCreate = { went += "empty" }, onCreateVocal = { went += "voice" },
                onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = { went += "beat" }, onFindBeat = { went += "beats" },
                onOpenFile = { went += "file" }, library = library(signedIn.value) { went += "collab" },
            )
        }
        snap("studio-start-portrait")
        compose.onNodeWithText("No projects yet").assertDoesNotExist()
        for (t in listOf("Sing or rap on a beat", "Make a beat", "Start empty", "Open a project file", "Start a collab")) compose.onNodeWithText(t).performClick()
        // Without an account there are no beats to pick from: a song with a place for one.
        signedIn.value = false; compose.waitForIdle()
        compose.onNodeWithText("Sing or rap on a beat").performClick()
        compose.onNodeWithText("Sign in").performClick()
        org.junit.Assert.assertEquals(listOf("beats", "beat", "empty", "file", "collab", "voice", "collab"), went)
    }

    @Test
    @Config(qualifiers = "+land")
    fun an_empty_studio_landscape() {
        content {
            ProjectListScreen(entries = emptyList(), onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {}, library = library(true))
        }
        snap("studio-start-landscape")
    }

    /** One song, or one that is shared, and it is the list, a tap away from it. */
    @Test
    fun whoever_has_a_song_sees_their_songs() {
        val shared = org.paw.app.ui.StudioLibraryProject("s1", "Porch Song", "Mina Ray", 1786043160000L, null, true)
        val mine = androidx.compose.runtime.mutableStateOf(emptyList<ProjectStore.Entry>())
        var opened = ""
        content {
            ProjectListScreen(entries = mine.value, onOpen = { opened = it.name }, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
                library = library(true, if (mine.value.isEmpty()) listOf(shared) else emptyList()))
        }
        compose.onNodeWithText("Porch Song").assertExists()
        compose.onNodeWithText("What do you want to make?").assertDoesNotExist()
        mine.value = listOf(ProjectStore.Entry("Demo Song", File("/x/Demo Song"), 1786043160000L)); compose.waitForIdle()
        compose.onNodeWithText("What do you want to make?").assertDoesNotExist()
        compose.onNodeWithText("Demo Song").performClick()
        org.junit.Assert.assertEquals("Demo Song", opened)
    }

    @Test
    fun projects_row_actions_portrait() {
        projectList("Rehearsal 3 Aug" to SongRowMode.Actions)
        snap("projects-row-actions-portrait")
    }

    @Test
    fun projects_delete_portrait() {
        projectList("Rehearsal 3 Aug" to SongRowMode.Deleting)
        snap("projects-delete-portrait")
    }

    @Test
    @Config(qualifiers = "+land")
    fun projects_delete_landscape() {
        projectList("Rehearsal 3 Aug" to SongRowMode.Deleting)
        snap("projects-delete-landscape")
    }

    @Test
    fun projects_rename_portrait() {
        projectList("Riff ideas" to SongRowMode.Renaming)
        snap("projects-rename-portrait")
    }
}
