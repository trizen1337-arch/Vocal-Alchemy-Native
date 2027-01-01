package org.paw.app.snap

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.realMillis
import org.paw.app.model.ProjectStore
import org.paw.app.social.ApiException
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.Tab
import org.paw.app.ui.ProjectListScreen
import org.robolectric.Shadows.shadowOf

/** Getting in and staying in, against the real server; and the frame without an account. */
class SocialSnapshots : SnapshotBase() {
    private fun wait(what: String, until: () -> Boolean) {
        val end = realMillis() + 20_000
        while (!until()) {
            if (realMillis() > end) throw AssertionError("Never came: $what")
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30))
            // Screens that look again every few seconds do so in the test's own time.
            compose.mainClock.advanceTimeBy(60)
            compose.waitForIdle()
            Thread.sleep(5)
        }
    }
    private fun box(name: String) = compose.onAllNodesWithContentDescription(name).onFirst()
    private fun press(text: String) = compose.onAllNodesWithText(text).onFirst().performScrollTo().performClick()

    @Test fun frame_studio_tab() {
        val s = DemoTown.session(Tab.Studio, handle = null)
        content {
            SocialShell(s) {
                ProjectListScreen(
                    entries = listOf(ProjectStore.Entry("South Wicked", File("/x/South Wicked"), 1786043160000L), ProjectStore.Entry("Verse ideas", File("/x/Verse ideas"), 1785743160000L)),
                    onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
                )
            }
        }
        snap("social-frame-studio")
    }

    @Test fun joining_with_an_invite() {
        val s = DemoTown.session(Tab.Feed, handle = null)
        content { SocialShell(s) {} }
        compose.waitForIdle()
        press("Create a username-based account")
        compose.waitForIdle()
        snap("social-join")
        val invite = runBlocking { DemoTown.session().api.post("/v1/invites").getString("code") }
        // A stage name isn't a handle yet, and the nearest one is a tap away.
        box("yourname").performTextInput("Fresh-Face")
        compose.waitForIdle()
        snap("social-join-handle")
        press("Use fresh_face")
        box("How it's written on a cover").performTextInput("Fresh Face")
        box("Password").performTextInput("three words here")
        box("Confirm password").performScrollTo().performTextInput("three words here")
        box("From whoever told you").performScrollTo().performTextInput(invite.lowercase())
        box("MM").performScrollTo().performTextInput("01")
        box("DD").performScrollTo().performTextInput("01")
        box("YYYY").performScrollTo().performTextInput("1990")
        press("Join")
        // In, and the way back in shown once, over everything.
        wait("the recovery code") { s.freshRecoveryCode != null }
        val code = s.freshRecoveryCode!!
        assertEquals("fresh_face", s.me?.handle)
        settle()
        snap("social-recovery")
        press("I have it somewhere safe")
        compose.waitForIdle()
        assertEquals(null, s.freshRecoveryCode)

        // The right password gets in elsewhere, a wrong one doesn't, and the code replaces a lost one.
        val other = DemoTown.session(Tab.Studio, handle = null)
        val refused = runCatching { runBlocking { other.login("fresh_face", "three words her", null) } }.exceptionOrNull() as ApiException
        assertEquals("bad_login", refused.code)
        runBlocking { other.login("Fresh_Face", "three words here", null) }
        assertTrue(other.signedIn)
        val lost = DemoTown.session(Tab.Studio, handle = null)
        runBlocking { lost.claim("fresh_face", "a brand new one", code) }
        assertTrue(lost.freshRecoveryCode != null && lost.freshRecoveryCode != code)
        // Which put everyone else out.
        assertFalse(runCatching { runBlocking { s.api.me() } }.isSuccess)
    }

    @Test fun getting_back_in_after_joining_by_mail() {
        MailTown.mail()
        val first = MailTown.session(Tab.Studio, handle = null)
        val code = runBlocking {
            first.api.post("/v1/email/start", "email" to "mine@one.test", "dateOfBirth" to "1990-01-01")
            first.signup("by_mail", "", "", "1990-01-01", "three words here", email = "mine@one.test", emailCode = MailTown.mail().getString("text").take(6))
            first.freshRecoveryCode!!
        }
        assertEquals(null, first.emailOff)
        val s = MailTown.session(Tab.Studio, handle = null)
        runBlocking { s.claim("by_mail", "a brand new one", code) }
        assertEquals("mine@one.test", s.emailOff?.first)
        content { SocialShell(s) {} }
        settle()
        snap("social-recovery-mail")
        // Off until whoever it is says that the address is theirs.
        val other = MailTown.session(Tab.Studio, handle = null)
        assertTrue(runCatching { runBlocking { other.login("mine@one.test", "a brand new one", null) } }.isFailure)
        press("Turn email sign-in back on")
        wait("email sign-in") { compose.onAllNodes(androidx.compose.ui.test.hasText("You can sign in with mine@one.test", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        runBlocking { other.login("mine@one.test", "a brand new one", null) }
        assertTrue(other.signedIn)
        press("I have it somewhere safe")
        compose.waitForIdle()
        assertEquals(null, s.emailOff)
    }

    @Test fun the_days_mail_is_used_up() {
        MailTown.mail(full = true)
        val s = MailTown.session(Tab.Feed, handle = null)
        content { SocialShell(s) {} }
        wait("the way by mail") { compose.onAllNodes(androidx.compose.ui.test.hasText("Continue with email")).fetchSemanticsNodes().isNotEmpty() }
        press("Continue with email")
        box("you@example.com").performTextInput("late@one.test")
        box("MM").performTextInput("01")
        box("DD").performTextInput("01")
        box("YYYY").performTextInput("1990")
        press("Send me a code")
        wait("the answer") { compose.onAllNodes(androidx.compose.ui.test.hasText("No more codes can go out", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        snap("social-mail-full")
        press("Join with a username")
        compose.waitForIdle()
        box("yourname").assertExists()
    }

    @Test fun signing_in_with_two_steps() {
        val owner = DemoTown.session()
        val invite = runBlocking { owner.api.post("/v1/invites").getString("code") }
        val s = DemoTown.session(Tab.Studio, handle = null)
        runBlocking { s.signup("careful_one", "", invite, "1990-01-01", "correct horse battery") }
        runBlocking {
            s.confirm("correct horse battery")
            val secret = s.api.post("/v1/me/two-step").getString("secret")
            s.api.put("/v1/me/two-step", "code" to totp(secret))
            val other = DemoTown.session(Tab.Studio, handle = null)
            val asked = runCatching { other.login("careful_one", "correct horse battery", null) }.exceptionOrNull() as ApiException
            assertEquals("code_needed", asked.code)
            DemoTown.later(30_000) // each code works once
            other.login("careful_one", "correct horse battery", totp(secret))
            assertTrue(other.me!!.twoStep)
        }
    }

    @Test fun without_a_connection_the_studio_still_works() {
        val ctx = app
        val prefs = ctx.getSharedPreferences(SocialSession.FILE, android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().putString("token", "tok").commit()
        val s = SocialSession(ctx, kotlinx.coroutines.MainScope(), prefs, "http://127.0.0.1:9")
        content { SocialShell(s) {} }
        wait("the reason") { compose.onAllNodesWithText("Can't reach Deivox", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // A server that isn't there is no reason to forget who is signed in.
        assertTrue(s.signedIn)
        assertTrue(s.offline)
        snap("social-offline")
        assertTrue(runCatching { runBlocking { s.api.me() } }.exceptionOrNull() is IOException)
    }

    /** What an authenticator app shows for [secret] at the server's time. */
    private fun totp(secret: String): String {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val bits = secret.map { abc.indexOf(it).toString(2).padStart(5, '0') }.joinToString("")
        val key = bits.chunked(8).filter { it.length == 8 }.map { it.toInt(2).toByte() }.toByteArray()
        val clock = DemoTown.now() / 30_000
        val mac = javax.crypto.Mac.getInstance("HmacSHA1").apply { init(javax.crypto.spec.SecretKeySpec(key, "HmacSHA1")) }.doFinal(java.nio.ByteBuffer.allocate(8).putLong(clock).array())
        val at = mac.last().toInt() and 15
        val n = ((mac[at].toInt() and 127) shl 24) or ((mac[at + 1].toInt() and 255) shl 16) or ((mac[at + 2].toInt() and 255) shl 8) or (mac[at + 3].toInt() and 255)
        return "%06d".format(n % 1_000_000)
    }
}
