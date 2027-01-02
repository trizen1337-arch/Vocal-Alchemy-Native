package org.paw.app.social

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TitlesTest {
    @Test fun `what somebody wears comes with them, and a crew's own word for them is no title`() {
        val p = Person.from(JSONObject("""{"handle":"sots","staff":"admin","title":{"id":"song_year","name":"Song of the Year","kind":"year","color":"#E9BB68","icon":"M1 1","year":2026,"enamel":"#16204F"}}"""))!!
        assertEquals("Song of the Year 2026", p.title!!.spoken)
        assertEquals("admin", p.staff)
        assertNull(Person.from(JSONObject("""{"handle":"kaylo","title":"Producer"}"""))!!.title)
        assertNull(Person.from(JSONObject("""{"handle":"kaylo"}"""))!!.title)
    }

    @Test fun `every name fits its ribbon, and stands in the middle of it`() {
        for (name in listOf("Buzzing", "First W", "Lyricist of the Week", "Cypher Spitter", "Wild Card of the Week")) {
            val l = lettered(name)
            assertTrue(name, l.half * 180 / Math.PI <= 105.001)
            assertTrue(name, l.letters.all { it.second in -l.half..l.half } && l.letters.zipWithNext().all { (a, b) -> a.second < b.second })
            assertTrue(name, l.mark!! < l.letters.first().second)
        }
        val ring = lettered("Song of the Year", icon = false)
        assertEquals(0.0, ring.letters.first().second + ring.letters.last().second, 0.02)
    }
}
