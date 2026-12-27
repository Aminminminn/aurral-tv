package com.aurral.tv.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class ExactAudioTest {
    private fun song(type: String, encoding: Int = Format.NO_VALUE) =
        Format.Builder().setSampleMimeType(type).setSampleRate(44_100).setChannelCount(2).setPcmEncoding(encoding).build()

    @Test fun `every AAC song gets a new decoder`() {
        val aac = song(MimeTypes.AUDIO_AAC)
        assertNotEquals(0, needsNewDecoder(aac, aac))
    }

    @Test fun `songs of one depth share a decoder, and another depth gets a new one`() {
        val mp3 = song(MimeTypes.AUDIO_MPEG)
        val flac16 = song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_16BIT)
        val flac24 = song(MimeTypes.AUDIO_FLAC, C.ENCODING_PCM_24BIT)
        assertEquals(0, needsNewDecoder(mp3, mp3))
        assertEquals(0, needsNewDecoder(flac16, flac16))
        assertEquals(0, needsNewDecoder(flac24, flac24))
        assertNotEquals(0, needsNewDecoder(flac16, flac24))
        assertNotEquals(0, needsNewDecoder(flac24, flac16))
    }
}
