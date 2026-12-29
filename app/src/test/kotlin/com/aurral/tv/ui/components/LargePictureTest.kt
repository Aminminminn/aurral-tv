package com.aurral.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.math.abs

/** Pictures drawn large must have the detail of the cover, not that of a card's. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargePictureTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    @Volatile private var broken = false

    /** What the place the larger pictures are from answers instead, or 0 for hanging up. */
    @Volatile private var catalogue: Int? = null

    /** Covers are 1,000 wide, of stripes seven pixels wide, and shrink to the width asked for. One playlist has a single song and no artwork. */
    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                asked += path + request.url.encodedQuery?.let { "?$it" }.orEmpty()
                return when {
                    path.startsWith("/catalogue/") && catalogue == 0 -> MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()
                    path.startsWith("/catalogue/") && catalogue != null -> MockResponse(code = catalogue!!)
                    broken && path.startsWith("/api/artists/") -> MockResponse(code = 502)
                    path.endsWith("/cover") && path !in OTHERS -> MockResponse.Builder().addHeader("Content-Type", "image/png")
                        .body(Buffer().write(stripes(request.url.queryParameter("w")?.toInt() ?: 1000))).build()
                    // Two albums the server has small covers of: the catalogue has the first one's larger, and for the second another picture.
                    path == "/api/library/albums/7/cover" || path == "/api/library/albums/8/cover" -> picture(photo(500))
                    path == "/catalogue/7.png" -> picture(photo(1200))
                    path == "/catalogue/8.png" -> picture(photo(1200, turned = true))
                    path == "/api/library" -> request.url.queryParameter("albumId").let { MockResponse(body = """{"albums":[{"id":"$it","releaseGroupMbid":"group-$it"}]}""") }
                    path.startsWith("/api/artists/release-group/group-") -> MockResponse(body = """{"coverUrl":"${server.url("/catalogue/${path.last()}.png")}"}""")
                    path == "/api/artists/ana/image" -> picture(photo(500))
                    path == "/api/artists/ana/cover" -> MockResponse(body = """{"images":[{"image":"${server.url("/catalogue/7.png")}","front":true,"types":["Poster"]}]}""")
                    path == "/api/playlists/jobs/one" -> MockResponse(body = """[{"id":"1","artworkUrl":"/api/library/albums/1/cover"}]""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "token", user = User(1, "ana")))
    }

    @After fun stop() = server.close()

    private fun picture(bytes: ByteArray) = MockResponse.Builder().addHeader("Content-Type", "image/png").body(Buffer().write(bytes)).build()

    /** Light and dark in large patches, which look alike in any size, or the same [turned] upside down. */
    private fun photo(side: Int, turned: Boolean = false): ByteArray {
        val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until side) for (y in 0 until side) {
            val down = if (turned) side - 1 - y else y
            image.setRGB(x, y, if (down < side / 3) 0xE0A030 else if (x < side / 2) 0x203060 else 0x90C0D0)
        }
        return java.io.ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun find(path: String, width: Int = 1240) = runBlocking { app.largePictures.find(server.url(path).toString(), width) }

    @Test fun `a cover the server has small comes larger from the catalogue`() {
        val larger = server.url("/catalogue/7.png").toString()
        assertEquals(larger, find("/api/library/albums/7/cover?v=1"))
        assertEquals(larger, app.largePictures.known(server.url("/api/library/albums/7/cover?v=1").toString(), 1240))
    }

    @Test fun `an artist's photo comes larger from where the server has it from`() {
        assertEquals(server.url("/catalogue/7.png").toString(), find("/api/artists/ana/image?w=960", 1920))
    }

    @Test fun `another picture never takes a cover's place`() {
        assertEquals(null, find("/api/library/albums/8/cover?v=1"))
        assertTrue("The catalogue's was looked at", "/catalogue/8.png" in asked)
    }

    @Test fun `nothing is asked for a picture large enough`() {
        assertEquals(null, find("/api/library/albums/1/cover?v=1"))
        assertEquals(null, find("/api/library/albums/7/cover?v=1", 500))
        assertEquals(listOf<String>(), asked.filter { it.startsWith("/api/library?") || "release-group" in it || "/catalogue/" in it })
    }

    @Test fun `a catalogue that failed is asked again later`() {
        broken = true
        assertEquals(null, find("/api/library/albums/7/cover?v=1"))
        broken = false
        assertEquals(server.url("/catalogue/7.png").toString(), find("/api/library/albums/7/cover?v=1"))
    }

    @Test fun `a larger picture that didn't load is tried again later, and one that isn't there is not`() {
        for (failure in listOf(0, 503, 429)) {
            catalogue = failure
            assertEquals("$failure", null, find("/api/library/albums/7/cover?v=1"))
        }
        catalogue = null
        assertEquals(server.url("/catalogue/7.png").toString(), find("/api/library/albums/7/cover?v=1"))

        catalogue = 404
        assertEquals(null, find("/api/library/albums/8/cover?v=1"))
        assertTrue("/catalogue/8.png" in asked)
        val before = asked.size
        catalogue = null
        assertEquals(null, find("/api/library/albums/8/cover?v=1"))
        assertEquals(before, asked.size)
    }

    private fun stripes(side: Int): ByteArray {
        val whole = BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 1000) for (y in 0 until 1000) whole.setRGB(x, y, if (x / 7 % 2 == 0) 0xFFFFFF else 0)
        val sized = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
        sized.createGraphics().apply { drawImage(whole.getScaledInstance(side, side, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null) }.dispose()
        return java.io.ByteArrayOutputStream().also { ImageIO.write(sized, "png", it) }.toByteArray()
    }

    @Test fun `the picture at the top of Home is as sharp as the cover`() {
        val api = app.api.value!!
        compose.setContent {
            CompositionLocalProvider(LocalApi provides api, LocalApp provides app) {
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("page")) { HeroArt(HeroInfo("Song", artwork = "/api/library/albums/1/cover")) }
            }
        }
        /**
         * The largest step between two pixels side by side, of the way from dark to light. An edge of the cover takes 1.24 pixels
         * here, so 0.8 of the way in one; in a picture made at half the size and stretched it can't be more than 0.5.
         */
        fun sharpness(): Float {
            val pixels = compose.onNodeWithTag("page").captureToImage().toPixelMap()
            val row = (1500..1700).map { pixels[it, 330].red }
            return row.zipWithNext { a, b -> abs(a - b) }.max() / (row.max() - row.min()).coerceAtLeast(0.2f)
        }
        compose.waitUntil(10_000) { asked.any { "/cover" in it } }
        val best = generateSequence { Thread.sleep(100); compose.mainClock.advanceTimeBy(100); sharpness() }.take(40).takeWhileInclusive { it < 0.7f }.max()
        assertTrue("Asked for $asked, sharpness $best", best >= 0.7f)
    }

    @Test fun `the picture at the top of Home becomes the larger one`() {
        val api = app.api.value!!
        compose.setContent {
            CompositionLocalProvider(LocalApi provides api, LocalApp provides app) { Box(Modifier.fillMaxSize()) { HeroArt(HeroInfo("Song", artwork = "/api/library/albums/7/cover")) } }
        }
        // Looked at to compare it, then loaded to be shown, from the TV's own copy.
        compose.waitUntil(10_000) { Thread.sleep(50); compose.mainClock.advanceTimeBy(100); app.largePictures.known(server.url("/api/library/albums/7/cover").toString(), 1240) != null }
        assertEquals(1, asked.count { it == "/catalogue/7.png" })
    }

    @Test fun `the only cover of a playlist fills its picture`() {
        val address = "${app.api.value!!.serverUrl}/api/playlists/artwork/one?v=1&w=512"
        val request = ImageRequest.Builder(app).data(address).size(400, 400).allowHardware(false).build()
        val image = runBlocking { SingletonImageLoader.get(app).execute(request).image }!!
        assertEquals(400 to 400, image.width to image.height)
    }
}

private val OTHERS = setOf("/api/library/albums/7/cover", "/api/library/albums/8/cover", "/api/artists/ana/cover")

/** These up to and including the first that isn't [more]. */
private fun <T> Sequence<T>.takeWhileInclusive(more: (T) -> Boolean) = sequence {
    for (item in this@takeWhileInclusive) { yield(item); if (!more(item)) break }
}
