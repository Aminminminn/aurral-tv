package com.aurral.tv.playback

import androidx.media3.common.Player
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    /** Knows only its volume and how often it was paused. */
    private class Speaker {
        var volume = 1f
        var pauses = 0
        val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "setVolume" -> volume = args[0] as Float
                "pause" -> pauses += 1
                else -> error("Not expected: ${method.name}")
            }
            null
        } as Player
    }

    private val speaker = Speaker()
    private val mix = VolumeMix(speaker.player)

    /** A timer with a player already going, as there is one before anybody can set it. */
    private fun TestScope.timer() = SleepTimer { testScheduler.currentTime }.also { timer ->
        backgroundScope.launch { timer.run(mix) { speaker.player } }
        runCurrent()
    }

    private fun TestScope.pass(seconds: Int) {
        advanceTimeBy(seconds * 1_000L)
        runCurrent()
    }

    @Test fun `the music goes down over the last seconds, stops, and is as loud as before the next time`() = runTest {
        val timer = timer()
        timer.stopAfter(15)
        pass(15 * 60 - 10)
        assertEquals(1f, speaker.volume)
        pass(6)
        assertEquals("halfway down", 0.5f, speaker.volume, 0.02f)
        assertEquals(0, speaker.pauses)
        pass(4)
        assertEquals(0f, speaker.volume)
        assertEquals(1, speaker.pauses)
        pass(1)
        assertEquals(1f, speaker.volume)
        assertNull(timer.set.value)
        pass(3_600)
        assertEquals(1, speaker.pauses)
    }

    @Test fun `turned off or set again as the music goes down, it comes back up and plays on`() = runTest {
        val timer = timer()
        timer.stopAfter(15)
        pass(15 * 60 - 4)
        assertTrue(speaker.volume < 0.6f)
        timer.turnOff()
        pass(0)
        assertEquals(1f, speaker.volume)
        pass(60)
        assertEquals(0, speaker.pauses)

        timer.stopAfter(15)
        pass(15 * 60 - 4)
        timer.stopAfter(30)
        pass(0)
        assertEquals(1f, speaker.volume)
        pass(30 * 60 - 1)
        assertEquals(0, speaker.pauses)
        pass(1)
        assertEquals(1, speaker.pauses)
    }

    @Test fun `it leaves the other parts of the volume alone, and holds for a song on its way out`() = runTest {
        val timer = timer()
        mix.level = 0.8f
        mix.fade = 0.5f
        timer.stopAfter(15)
        pass(15 * 60 - 4)
        assertEquals(0.8f * 0.5f * 0.5f, speaker.volume, 0.02f)
        assertEquals(0.6f * 0.5f, mix.outgoing(0.6f), 0.02f)
        pass(5)
        assertEquals(0.4f, speaker.volume, 0.001f)
    }

    @Test fun `after this song is left to the player, and takes the place of a time`() = runTest {
        val timer = timer()
        timer.stopAfter(15)
        timer.stopAfterSong()
        pass(3_600)
        assertEquals(0, speaker.pauses)
        assertEquals(Sleep.EndOfSong, timer.set.value)
    }

    @Test fun `what an earlier player left behind doesn't stop the music started next, but a time still to come holds`() = runTest {
        val timer = SleepTimer { testScheduler.currentTime }
        fun play() = backgroundScope.launch { timer.run(mix) { speaker.player } }.also { runCurrent() }

        val first = play()
        timer.stopAfter(15)
        pass(60)
        first.cancel()
        pass(3_600)
        val second = play()
        pass(60)
        assertEquals(0, speaker.pauses)
        assertEquals(1f, speaker.volume)
        assertNull(timer.set.value)

        timer.stopAfterSong()
        second.cancel()
        val third = play()
        pass(0)
        assertNull(timer.set.value)

        timer.stopAfter(15)
        third.cancel()
        pass(5 * 60)
        play()
        pass(10 * 60 - 1)
        assertEquals(0, speaker.pauses)
        pass(1)
        assertEquals(1, speaker.pauses)
    }

    @Test fun `minutes left count the one under way`() {
        assertEquals(listOf(15, 15, 14, 1, 1), listOf(900_000L, 840_001L, 840_000L, 1L, -5L).map(::minutesLeft))
    }
}
