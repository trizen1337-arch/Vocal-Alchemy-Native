package org.paw.app.social

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Asking the store how old somebody is: only when the server wants it, once, and never in anybody's way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StoreAgeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("store-age-test", Context.MODE_PRIVATE)
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private lateinit var server: HttpServer
    private val told = mutableListOf<JSONObject>()
    private var wanted = true
    private var status = 200

    private class Store(var says: AgeSaid?) : StoreAge {
        var asked = 0
        override val here = true
        override val source = "google_play"
        override suspend fun ask(activity: Activity): AgeSaid? { asked++; return says }
    }

    @Before
    fun up() {
        prefs.edit().clear().putString(SocialSession.KEY_TOKEN, "t").commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val signal = ex.requestURI.path == "/v1/me/age-signal"
            if (signal) told += JSONObject(body)
            val out = (if (ex.requestURI.path == "/v1/features") """{"ages":{"ask":$wanted,"groups":[],"shelf":false}}""" else "{}").toByteArray()
            ex.sendResponseHeaders(if (signal) status else 200, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        server.start()
    }

    @After fun down() = server.stop(0)

    private fun session(store: StoreAge) = SocialSession(context, MainScope(), prefs, "http://127.0.0.1:${server.address.port}", store)

    @Test
    fun the_server_hears_the_lower_end_and_nothing_else() = runBlocking {
        val store = Store(AgeSaid(16)); val s = session(store)
        s.askAge(activity)
        assertEquals(1, told.size)
        assertEquals(setOf("source", "lower"), told[0].keys().asSequence().toSet())
        assertEquals("google_play", told[0].getString("source"))
        assertEquals(16, told[0].getInt("lower"))
        assertFalse("what it said stays off the phone", prefs.all.values.any { it.toString() == "16" })
        assertTrue(prefs.contains(SocialSession.KEY_AGE_ASKED))
        session(store).askAge(activity)
        assertEquals("not at every start", 1, store.asked)
    }

    @Test
    fun nobody_is_asked_while_the_server_does_not_want_it() = runBlocking {
        wanted = false
        val store = Store(AgeSaid(18))
        session(store).askAge(activity)
        assertEquals(0, store.asked)
        assertEquals(0, told.size)
    }

    @Test
    fun a_store_that_does_not_answer_is_asked_again_the_next_time() = runBlocking {
        val store = Store(null)
        session(store).askAge(activity)
        assertEquals(0, told.size)
        assertFalse(prefs.contains(SocialSession.KEY_AGE_ASKED))
        store.says = AgeSaid(0)
        session(store).askAge(activity)
        assertEquals(0, told.single().getInt("lower"))
    }

    @Test
    fun not_sharing_and_a_server_in_trouble_change_nothing() = runBlocking {
        val no = Store(AgeSaid(null))
        session(no).askAge(activity)
        assertEquals(0, told.size)
        prefs.edit().remove(SocialSession.KEY_AGE_ASKED).commit()
        status = 500
        val s = session(Store(AgeSaid(18)))
        s.askAge(activity)
        assertTrue("still signed in", s.signedIn)
    }

    @Test
    fun an_ordinary_copy_has_no_store_to_ask() = assertFalse(OurStoreAge().here)
}
