package com.aurral.tv.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundCheckTest {
    private fun warns(path: SoundPath) = soundCheck("FLAC", transcoded = false, flacCopy = false, levelled = false, path = path)
        .details.any { (_, text) -> "first second of a song can be missing" in text }

    @Test fun `wherever a Shield's sound setting is named, so is what it can cost`() {
        assertEquals(
            listOf(SoundPath.ShieldDolby, SoundPath.ShieldPlain),
            listOf(SoundPath.ShieldDolby, SoundPath.ShieldPlain, SoundPath.Bluetooth, SoundPath.Unknown).filter(::warns),
        )
    }
}
