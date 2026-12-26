package org.paw.app.model

import android.os.Looper
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.paw.app.SongController
import org.robolectric.Shadows.shadowOf

/**
 * Closes the song and waits until nothing of it is rendering any more. There
 * is one render at a time in the whole app, and mastering wants the main
 * thread now and then while it has its turn. On a phone it gets it. Here the
 * main thread stands still when a test ends and what waits for it is thrown
 * away, so the turn was never over and the next test's export waited forever.
 */
internal fun SongController.letGo() {
    stop()
    val free = CoroutineScope(Dispatchers.IO).async { offline { } }
    val end = realMillis() + 20_000
    while (!free.isCompleted) {
        check(realMillis() < end) { "Something still renders for a song that is closed" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(2)
    }
}

/**
 * The time on the wall, for how long a test waits. System.currentTimeMillis is
 * Android's own clock here, which idleFor turns ahead: twenty seconds of it
 * were over in two, and a slow machine failed for it.
 */
internal fun realMillis(): Long = java.time.Clock.systemUTC().millis()
