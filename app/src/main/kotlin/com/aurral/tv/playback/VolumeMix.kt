package com.aurral.tv.playback

import android.util.Log
import androidx.media3.common.Player

/** The player's volume, made of what levels a song and what fades it, so none undoes another. */
class VolumeMix(private var player: Player) {
    /** From levelling loud songs. */
    var level = 1f
        set(value) {
            field = value
            apply()
        }

    /** From a crossfade. */
    var fade = 1f
        set(value) {
            field = value
            apply()
        }

    /** From the sleep timer, as the music is about to stop. */
    var sleep = 1f
        set(value) {
            if (field == value) return
            field = value
            apply()
        }

    /** What [volume] comes to for the song a crossfade is taking out, which has a player to itself. */
    fun outgoing(volume: Float): Float = if (Silence.on) 0f else volume * sleep

    /** Works [next] from now on, starting it at [fade]. The player before keeps the volume it has. */
    fun moveTo(next: Player, fade: Float) {
        player = next
        this.fade = fade
    }

    private fun apply() {
        player.volume = if (Silence.on) 0f else level * fade * sleep
    }
}

/**
 * Plays without a sound, for tests on a TV others are near:
 * `adb shell setprop log.tag.AurralSilent DEBUG`, before the app starts. Only
 * this app's own volume changes, not the TV's.
 */
object Silence {
    val on = runCatching { Log.isLoggable("AurralSilent", Log.DEBUG) }.getOrDefault(false)
}
