package com.aurral.tv.playback

import android.os.SystemClock
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

/** When the music is to stop by itself. */
sealed interface Sleep {
    /** At [at], on [SystemClock.elapsedRealtime]'s clock. A class of its own each time, so setting the same time again starts anew. */
    class After(val at: Long) : Sleep

    /** With the song playing then, whichever it is. */
    data object EndOfSong : Sleep
}

/**
 * Pauses the music after a while, for falling asleep to. It is set from Now
 * Playing and kept by the app, and the playback service sees to it, so it holds
 * with the app out of sight. Pausing or skipping doesn't change it.
 */
class SleepTimer(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val _set = MutableStateFlow<Sleep?>(null)
    val set: StateFlow<Sleep?> = _set.asStateFlow()

    fun stopAfter(minutes: Int) {
        _set.value = Sleep.After(now() + minutes * 60_000L)
    }

    fun stopAfterSong() {
        _set.value = Sleep.EndOfSong
    }

    fun turnOff() {
        _set.value = null
    }

    /** Milliseconds until [sleep] is due; below 0 once it is past. */
    fun left(sleep: Sleep.After): Long = sleep.at - now()

    /**
     * Turns the music down over the last seconds and pauses it, each time the
     * timer is set to a time. [player] is asked for each time, as a crossfade
     * changes it. Turned off or set again along the way, the volume comes back.
     */
    suspend fun run(mix: VolumeMix, player: () -> Player): Nothing {
        // Android ends the player of music paused a while ago. A timer it leaves behind has
        // nothing more to stop, and would stop the music started next, perhaps another day.
        val old = set.value
        if (old == Sleep.EndOfSong || old is Sleep.After && left(old) <= 0) turnOff()
        set.collectLatest { sleep ->
            mix.sleep = 1f
            if (sleep !is Sleep.After) return@collectLatest
            while (true) {
                val left = left(sleep)
                if (left <= 0) break
                mix.sleep = (left.toFloat() / FADE_MS).coerceAtMost(1f)
                // Looked at once a second rather than slept through: the clock coroutines go by stops while a TV sleeps.
                delay(if (left > FADE_MS) (left - FADE_MS).coerceAtMost(1_000) else FRAME_MS)
            }
            mix.sleep = 0f
            player().pause()
            // What is still on its way to the speakers is heard at the volume set last.
            delay(500)
            mix.sleep = 1f
            _set.compareAndSet(sleep, null)
        }
    }

    private companion object {
        const val FADE_MS = 8_000L
        const val FRAME_MS = 50L
    }
}

/** "12 min" for the time [left], counting the minute under way, as a kitchen timer does. */
internal fun minutesLeft(left: Long): Int = ((left + 59_999) / 60_000).toInt().coerceAtLeast(1)
