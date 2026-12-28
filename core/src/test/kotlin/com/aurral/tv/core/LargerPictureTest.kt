package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LargerPictureTest {
    private val deezer = "https://cdn-images.dzcdn.net/images/artist/261911a1161e80959375db2321222d51"

    @Test fun `Aurral's copy of an artist's photo is Deezer's, which has it larger`() {
        val copy = "https://img.aurral.org/artist/261911a1161e80959375db2321222d51.webp"
        assertEquals("$deezer/1900x1900-000000-80-0-0.jpg", largerPicture(copy, 1920))
        assertEquals("$deezer/1400x1400-000000-80-0-0.jpg", largerPicture(copy, 1240))
        // A name that isn't one of Deezer's.
        assertEquals("https://img.aurral.org/artist/abc.webp", largerPicture("https://img.aurral.org/artist/abc.webp", 1920))
    }

    @Test fun `each host is asked for a size it has`() {
        assertEquals("$deezer/1400x1400-000000-80-0-0.jpg", largerPicture("$deezer/500x500-000000-80-0-0.jpg", 1240))
        assertEquals("https://coverartarchive.org/release/a/1-1200.jpg", largerPicture("https://coverartarchive.org/release/a/1-500.jpg", 1240))
        assertEquals("https://caa.aurral.org/release/a/1-1200.png", largerPicture("https://caa.aurral.org/release/a/1-250.png", 1920))
        val apple = "https://is1-ssl.mzstatic.com/image/thumb/Music115/v4/b6/dj.jpg"
        assertEquals("$apple/1200x1200bb.jpg", largerPicture("$apple/600x600bb.jpg", 1240))
    }

    @Test fun `a picture that is large already, or from anywhere else, stays`() {
        listOf(
            "$deezer/1900x1900-000000-80-0-0.jpg", "https://coverartarchive.org/release/a/1-1200.jpg", "https://coverartarchive.org/release/a/1.jpg",
            "https://assets.fanart.tv/fanart/apiary.jpg", "http://tv.test/api/library/albums/1/cover?v=2",
        ).forEach { assertEquals(it, largerPicture(it, 1240)) }
    }

    private val side = 64
    private fun picture(color: (x: Int, y: Int) -> Int) = IntArray(side * side) { color(it % side, it / side) or (0xFF shl 24) }
    private val cover = picture { x, y -> if (y < 20) 0xE0A030 else if (x < 32) 0x203060 else 0x90C0D0 }

    @Test fun `a picture is the same however it was saved`() {
        val noise = java.util.Random(1)
        val saved = IntArray(cover.size) { i ->
            (0..2).fold(0xFF) { all, c -> all shl 8 or ((cover[i] shr (16 - 8 * c) and 0xFF) + noise.nextInt(25) - 12).coerceIn(0, 255) }
        }
        assertTrue(samePicture(cover, saved, side))
    }

    @Test fun `another picture isn't, nor the same one in other colors`() {
        assertFalse(samePicture(cover, picture { x, y -> if (x < 20) 0xE0A030 else if (y < 32) 0x203060 else 0x90C0D0 }, side))
        assertFalse(samePicture(cover, picture { x, y -> if (y < 20) 0x30A0E0 else if (x < 32) 0x603020 else 0xD0C090 }, side))
        // Another scan of it, a little greener throughout.
        assertFalse(samePicture(cover, IntArray(cover.size) { i -> cover[i] and 0x00FF00.inv() or ((cover[i] shr 8 and 0xFF) + 24).coerceAtMost(255).shl(8) }, side))
        // Of a picture in one color nothing can be said.
        assertFalse(samePicture(picture { _, _ -> 0x202020 }, picture { _, _ -> 0x202020 }, side))
    }
}
