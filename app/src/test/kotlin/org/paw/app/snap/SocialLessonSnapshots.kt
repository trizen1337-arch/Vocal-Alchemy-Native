package org.paw.app.snap

import android.graphics.BitmapFactory
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.ProjectStore
import org.paw.app.social.Lessons
import org.paw.app.social.LessonsPage
import org.paw.app.ui.ProjectListScreen

/** The picture lessons: what comes with the app is whole, off until somebody says so, and can be gone through. */
class SocialLessonSnapshots : SnapshotBase() {
    private val phone get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun everyStepHasItsPictureAndNothingLiesAround() {
        val lessons = Lessons.of(phone)
        assertFalse("off until the owner says so", lessons.on)
        assertEquals(lessons.all.map { it.id }.distinct(), (1..lessons.all.size).map { "$it" })
        val pictures = lessons.all.flatMap { l -> l.steps.map { it.picture } }
        assertEquals(pictures.toSet(), phone.assets.list("lessons")!!.filter { Regex("\\d+-\\d+\\.webp").matches(it) }.toSet())
        assertEquals(pictures.size, pictures.toSet().size)
        for (p in pictures) assertNotNull(p, phone.assets.open("lessons/$p").use { BitmapFactory.decodeStream(it) })
        val words = lessons.all.flatMap { l -> listOf(l.title, l.about) + l.steps.flatMap { listOfNotNull(it.say, it.more) } }
        assertTrue(words.all { it.isNotBlank() && "http" !in it })
        assertTrue("for every kind of music", words.none { Regex("\\brappers?\\b", RegexOption.IGNORE_CASE) in it })
    }

    @Test fun whatIsForUnder18IsWholeToo() {
        val all = Lessons.of(phone).all.map { it.id }.toSet()
        val young = Lessons.of(phone, young = true)
        assertEquals("staying safe and reporting come first", listOf("safe", "report", "flag"), young.all.take(3).map { it.id })
        assertEquals(young.all.size, young.all.map { it.id }.distinct().size)
        // Joining, posting to everybody, following and judging aren't theirs.
        assertTrue(young.all.none { it.id in setOf("1", "2", "4", "5", "6") } && young.all.count { it.id in all } > 10)
        for (s in young.all.flatMap { it.steps }) if (s.picture != null) assertNotNull(s.picture, phone.assets.open("lessons/${s.picture}").use { BitmapFactory.decodeStream(it) }) else assertNotNull(s.say, s.icon)
        assertEquals(young.all.flatMap { it.steps }.mapNotNull { it.picture }.filter { it.startsWith("young/") }.toSet(), phone.assets.list("lessons/young")!!.map { "young/$it" }.toSet())
        // They are numbered anew, so none may point at another by its number.
        assertTrue(young.all.flatMap { l -> listOf(l.title, l.about) + l.steps.flatMap { listOfNotNull(it.say, it.more) } }.none { Regex("lessons? \\d") in it })
        content { LessonsPage({ false }, {}, {}, young = true) }
        snap("social-lessons-young")
    }

    @Test fun goneThroughToTheNextOne() {
        val done = mutableSetOf<String>()
        content { LessonsPage({ it in done }, { done += it }, {}) }
        snap("social-lessons-list")
        val first = Lessons.of(phone).all.first()
        compose.onNodeWithTag("lesson-1").performClick()
        snap("social-lessons-step")
        repeat(first.steps.size - 1) { compose.onNodeWithText("Next").performClick(); settle() }
        compose.onNodeWithText(first.steps.last().say).assertExists()
        assertEquals(setOf("1"), done)
        snap("social-lessons-last-step")
        compose.onNodeWithText("Next lesson").performClick(); settle()
        compose.onNodeWithText(Lessons.of(phone).all[1].steps.first().say).assertExists()
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; settle()
        compose.onNodeWithText("Done").assertExists()
        snap("social-lessons-list-done")
    }

    @Test fun theStudioLeadsThereOnlyWhenTheyAreOn() {
        var opened = 0
        val on = androidx.compose.runtime.mutableStateOf(false)
        val songs = androidx.compose.runtime.mutableStateOf(emptyList<ProjectStore.Entry>())
        content {
            ProjectListScreen(entries = songs.value, onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
                onLessons = if (on.value) ({ opened++ }) else null)
        }
        compose.onNodeWithTag("open-lessons").assertDoesNotExist()
        on.value = true; settle()
        compose.onNodeWithText("New here? See the lessons").assertExists()
        snap("social-lessons-first-screen")
        compose.onNodeWithTag("open-lessons").performClick()
        songs.value = listOf(ProjectStore.Entry("Demo Song", File("/x/Demo Song"), 1786043160000L)); settle()
        compose.onNodeWithText("New here? See the lessons").assertDoesNotExist()
        compose.onNodeWithText("See the lessons").assertDoesNotExist()
        compose.onNodeWithContentDescription("See the lessons").assertExists()
        snap("social-lessons-header")
        compose.onNodeWithTag("open-lessons").performClick()
        assertEquals(2, opened)
        on.value = false; settle()
        compose.onNodeWithTag("open-lessons").assertDoesNotExist()
        compose.onNodeWithContentDescription("See the lessons").assertDoesNotExist()
        compose.onNodeWithText("See the lessons").assertDoesNotExist()
    }
}
