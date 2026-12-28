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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import com.aurral.tv.ui.LocalApi
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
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

    /** Covers are 1,000 wide, of stripes seven pixels wide, and shrink to the width asked for. One playlist has a single song and no artwork. */
    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                asked += path + request.url.encodedQuery?.let { "?$it" }.orEmpty()
                return when {
                    path.endsWith("/cover") -> MockResponse.Builder().addHeader("Content-Type", "image/png")
                        .body(Buffer().write(stripes(request.url.queryParameter("w")?.toInt() ?: 1000))).build()
                    path == "/api/playlists/jobs/one" -> MockResponse(body = """[{"id":"1","artworkUrl":"/api/library/albums/1/cover"}]""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "token", user = User(1, "ana")))
    }

    @After fun stop() = server.close()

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
            CompositionLocalProvider(LocalApi provides api) {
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

    @Test fun `the only cover of a playlist fills its picture`() {
        val address = "${app.api.value!!.serverUrl}/api/playlists/artwork/one?v=1&w=512"
        val request = ImageRequest.Builder(app).data(address).size(400, 400).allowHardware(false).build()
        val image = runBlocking { SingletonImageLoader.get(app).execute(request).image }!!
        assertEquals(400 to 400, image.width to image.height)
    }
}

/** These up to and including the first that isn't [more]. */
private fun <T> Sequence<T>.takeWhileInclusive(more: (T) -> Boolean) = sequence {
    for (item in this@takeWhileInclusive) { yield(item); if (!more(item)) break }
}
