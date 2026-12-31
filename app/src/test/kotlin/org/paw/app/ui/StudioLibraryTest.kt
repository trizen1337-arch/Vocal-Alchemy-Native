package org.paw.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.paw.app.model.ProjectStore

class StudioLibraryTest {
    private fun local(name: String, at: Long) = ProjectStore.Entry(name, File("studio/$name"), at)
    private fun cloud(id: String, title: String, at: Long) = StudioLibraryProject(id, title, "Host", at, null, true)

    @Test fun combinesByIdNotTitleAndSortsByRecentWork() {
        val personal = local("Same title", 2)
        val linked = local("Local copy", 1)
        val rows = studioLibraryRows(listOf(personal, linked), mapOf(linked.dir to "id"),
            listOf(cloud("id", "Same title", 5), cloud("other", "Same title", 3)), StudioLibraryFilter.All)
        assertEquals(listOf("id", "other", null), rows.map { it.shared?.id })
        assertEquals(linked, rows.first().local)
        assertEquals(personal, rows.last().local)
    }

    @Test fun offlineCopiesRemainAndPresenceDisappears() {
        val personal = local("Solo", 2)
        val linked = local("Shared", 1)
        val links = mapOf(linked.dir to "id")
        val all = studioLibraryRows(listOf(personal, linked), links, emptyList(), StudioLibraryFilter.All)
        assertEquals(2, all.size)
        val collabs = studioLibraryRows(listOf(personal, linked), links, emptyList(), StudioLibraryFilter.Collabs)
        assertEquals(linked, collabs.single().local)
        assertNull(collabs.single().shared)
        val mine = studioLibraryRows(listOf(personal, linked), links, emptyList(), StudioLibraryFilter.Mine)
        assertEquals(personal, mine.single().local)
    }

    @Test fun multipleLocalCopiesAreNeverHidden() {
        val a = local("Copy one", 1)
        val b = local("Copy two", 2)
        val rows = studioLibraryRows(listOf(a, b), mapOf(a.dir to "id", b.dir to "id"),
            listOf(cloud("id", "Shared", 3)), StudioLibraryFilter.Collabs)
        assertEquals(setOf(a, b), rows.mapNotNull { it.local }.toSet())
        assertEquals(2, rows.map { it.key }.toSet().size)
    }
}
