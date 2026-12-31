package org.paw.app.social

import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The queue does on Android what the website's player test holds it to, and a form says only what was touched. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayQueueTest {
    private fun song(id: String) = Track(id, "Song $id", Person("h$id"), 180_000, audio = "/a/$id")
    private val list = "abcde".map { song("$it") }
    private val PlayQueue.ids get() = songs.joinToString("") { it.id }

    @Test fun mixing_starts_with_the_song_and_goes_back_to_the_list_as_it_was() {
        val q = PlayQueue(Random(7))
        q.play(list, "b")
        assertEquals("abcde", q.ids)
        q.mixing(true, "b")
        assertEquals('b', q.ids.first())
        assertEquals("abcde", q.ids.toList().sorted().joinToString(""))
        q.drop("d", "b")
        q.add(song("z"), "b", soon = false)
        q.mixing(false, "b")
        assertEquals("abcez", q.ids)
        assertEquals("cez", q.after("b").joinToString("") { it.id })
    }

    @Test fun every_song_is_as_likely_to_come_first() {
        val firsts = HashMap<String, Int>()
        val r = Random(1)
        repeat(3000) { val q = PlayQueue(r); q.play(list, "a"); q.mixing(true, "a"); firsts.merge(q.songs[1].id, 1, Int::plus) }
        for (n in firsts.values) assertTrue("$firsts", n in 640..860)
    }

    @Test fun a_station_is_not_mixed_again() {
        val q = PlayQueue()
        q.line(list)
        q.mixing(true, "a", mixed = true)
        assertEquals("abcde", q.ids)
        assertTrue(q.shuffle)
    }

    @Test fun songs_are_put_in_moved_and_taken_out_only_behind_the_one_that_is_on() {
        val q = PlayQueue()
        q.play(list, "a")
        q.add(list[4].copy(slot = "radio"), "a", soon = true)
        assertEquals("aebcd", q.ids)
        assertNull("Somebody chose it now", q.songs[1].slot)
        q.move("d", -1, "a"); assertEquals("aebdc", q.ids)
        q.move("d", -999, "a"); assertEquals("adebc", q.ids)
        q.move("a", 2, "a"); assertEquals("adebc", q.ids)
        q.drop("a", "a"); assertEquals("adebc", q.ids)
        q.clearAfter("e"); assertEquals("ade", q.ids)
    }

    @Test fun a_day_of_radio_does_not_pile_up() {
        val q = PlayQueue()
        q.line((0 until 5).map { song("s$it") })
        for (round in 1..60) { val at = q.songs.last().id; q.more((round * 5 until round * 5 + 6).map { song("s$it") }, at) }
        assertTrue("${q.songs.size}", q.songs.size < 30)
        assertEquals(q.songs.size, q.songs.map { it.id }.toSet().size)
    }

    @Test fun a_form_says_only_what_was_touched() {
        val d = SongDetails(words = mapOf("mood" to listOf("dark")), energy = 4, bpm = "92", key = "Am")
        assertNull(d.json())
        val o = d.with("mood", emptyList()).copy(bpm = "", touched = setOf("mood", "bpm")).json()!!
        assertEquals(setOf("mood", "bpm"), o.keys().asSequence().toSet())
        assertEquals(0, o.getJSONArray("mood").length())
        assertTrue(o.isNull("bpm"))
        val back = SongDetails.from(JSONObject("""{"voice":["sung"],"energy":2,"key":"F# major"}"""))
        assertEquals(listOf("sung"), back.words["voice"])
        assertEquals(2, back.energy)
        assertEquals("F# major", back.json()!!.getString("key"))
    }

    @Test fun a_tag_is_found_by_its_other_names() {
        val l = WordList("sound", "How does it sound?", 4, emptyList(), listOf(ListWord("r&b", "R&B", listOf("rnb", "rhythm and blues"), emptyList(), emptyList()), ListWord("boom bap", "Boom bap", listOf("golden era"), listOf("hip hop"), emptyList())))
        assertTrue(l.fits(l.words[0], "RnB") >= 8)
        assertTrue(l.fits(l.words[1], "boombap") == 9)
        assertTrue(l.fits(l.words[1], "gold") > 0)
        assertEquals(0, l.fits(l.words[1], "jazz"))
    }
}
