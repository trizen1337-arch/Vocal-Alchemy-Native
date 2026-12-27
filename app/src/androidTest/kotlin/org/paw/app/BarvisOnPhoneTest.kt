package org.paw.app

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.barvis.Where
import org.paw.app.barvis.reply

/** Barvis in the app as it is installed, shrunk and all: his table is in it, and what he knows kept its names. */
@RunWith(AndroidJUnit4::class)
class BarvisOnPhoneTest {
    @Test fun hearsWithHisTable() {
        ActivityScenario.launch(MainActivity::class.java).use {
            runBlocking { BarvisHome.load() }
            val b = BarvisHome.barvis!!
            // The wordings alone get none of the last four.
            val lines = listOf(
                Triple("open the charts", Where.App, "charts"), Triple("new song, 92 bpm, then record", Where.App, "new_song+set_tempo+record"), Triple("turn the voice up", Where.Song, "volume"),
                Triple("why does my bell have a red dot", Where.App, "activity"), Triple("time to cook, get me in da booth fam", Where.App, "which new_song or record"),
                Triple("show me every take i did", Where.Song, "takes"), Triple("plugged in a usb mic and its not picking it up", Where.Song, "how:usb_mic"),
            )
            for ((line, where, took) in lines) assertEquals(line, took, b.reply(line, where).took)
            // Nothing that is theirs runs by itself, here as in the tests off the phone.
            for (l in listOf("delete my song", "follow kaylo", "text kaylo that i'm late")) assertTrue(l, b.reply(l, Where.App).go.isEmpty())
            val t0 = System.nanoTime()
            repeat(20) { for ((line, where) in lines) b.reply(line, where) }
            Log.i("BarvisOnPhone", "DID ${lines.size * 20} lines, ${(System.nanoTime() - t0) / 1_000 / (lines.size * 20)} µs each")
        }
    }
}
