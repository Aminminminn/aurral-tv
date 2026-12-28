package com.aurral.tv.playback

import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.artistImagePath
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkUrlTest {
    private val api = AurralApi(OkHttpClient(), "http://tv.test")
    private val cover = "/api/library/albums/1/cover?v=abc"

    @Test fun `a cover comes in the next size the server has`() {
        assertEquals("http://tv.test$cover&w=128", artworkUrl(api, cover, 96))
        assertEquals("http://tv.test$cover&w=256", artworkUrl(api, cover, 212))
        assertEquals("http://tv.test$cover&w=512", artworkUrl(api, cover, 512))
    }

    @Test fun `a cover larger than those comes whole`() {
        assertEquals("http://tv.test$cover", artworkUrl(api, cover, 1240))
        assertEquals("http://tv.test/api/playlists/artwork/p", artworkUrl(api, "/api/playlists/artwork/p", 1240))
    }

    @Test fun `an artist's picture grows with the place it is for`() {
        assertEquals("http://tv.test/api/artists/a/image?w=512", artworkUrl(api, artistImagePath("a"), 212))
        assertEquals("http://tv.test/api/artists/a/image?w=960", artworkUrl(api, artistImagePath("a"), 1240))
        assertEquals("http://tv.test/api/artists/a/image?w=1280", artworkUrl(api, artistImagePath("a", 1280), 1280))
    }

    @Test fun `other addresses stay as they are`() {
        assertEquals("https://covers.test/1.jpg", artworkUrl(api, "https://covers.test/1.jpg", 1240))
        assertNull(artworkUrl(api, null, 1240))
    }
}
