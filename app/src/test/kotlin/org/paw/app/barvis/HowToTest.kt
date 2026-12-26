package org.paw.app.barvis

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/** The answers name buttons. When a button is called something else, this says which answers are wrong now. */
class HowToTest {
    @Test fun everyButtonAnAnswerNamesIsInTheApp() {
        val app = File("src/main/kotlin").walk().filter { it.extension == "kt" && "/barvis/" !in it.path.replace('\\', '/') && !it.name.startsWith("Barvis") }.joinToString("\n") { it.readText() }
        val answers = HowTo.entries.map { it.name to it.answer } + Cannot.entries.map { it.name to it.answer }
        val gone = answers.flatMap { (who, a) -> Regex("“([^”]+)”").findAll(a).map { who to it.groupValues[1] } }.filter { (_, label) -> !label[0].isLowerCase() && label !in app }  // Small letters are things to say
        assertEquals("not on any screen", emptyList<Any>(), gone)
    }

    @Test fun answersAreShortEnoughToRead() {
        assertEquals(emptyList<String>(), HowTo.entries.filter { it.answer.length > 420 }.map { it.name })
    }
}
