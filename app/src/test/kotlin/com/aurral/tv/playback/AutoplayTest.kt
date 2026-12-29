package com.aurral.tv.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.User
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper
import java.lang.reflect.Proxy

/** Radio that arrives only after the last song has ended. */
@RunWith(RobolectricTestRunner::class)
class AutoplayTest {
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val server = MockWebServer()
    private val done = mutableListOf<String>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if (request.url.encodedPath.endsWith("/library/radio")) MockResponse(body = """{"tracks":[{"id":"2","title":"Radio","artist":"Artist","libraryTrackId":"2","streamPath":"/library/stream/2/2"}]}""")
                else MockResponse(body = "{}")
        }
        server.start()
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "token", user = User(1, "ana")))
    }

    @After fun stop() = server.close()

    /** At the end of its only song, and still to play or paused with it. */
    private fun player(playing: Boolean): ExoPlayer {
        val items = mutableListOf(MediaItems.build(Track("lib:1", "Song", "Artist", libraryTrackId = "1", streamPath = "/library/stream/1/1"), app.api.value, MediaItems.options(app)))
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
            when (method.name) {
                "getMediaItemCount" -> items.size
                "getMediaItemAt" -> items[args[0] as Int]
                "getCurrentMediaItem" -> items[0]
                "getPlaybackState" -> Player.STATE_ENDED
                "getPlayWhenReady" -> playing
                "addMediaItems" -> { @Suppress("UNCHECKED_CAST") items.addAll(args[0] as List<MediaItem>); done += method.name; null }
                "seekToNextMediaItem", "prepare", "play", "setPlayWhenReady" -> { done += method.name; null }
                else -> when (method.returnType) {
                    Int::class.java -> 0
                    Long::class.java -> 0L
                    Boolean::class.java -> false
                    else -> null
                }
            }
        } as ExoPlayer
    }

    @Test fun `it is there for the next press of Play, and starts by itself only if the music wasn't paused`() {
        for (playing in listOf(true, false)) {
            done.clear()
            val reporter = PlaybackReporter(app, player(playing))
            reporter.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            reporter.moveTo(player(playing))
            val end = System.currentTimeMillis() + 10_000
            while ("prepare" !in done && System.currentTimeMillis() < end) { Thread.sleep(20); ShadowLooper.idleMainLooper() }
            // The player goes on by itself from here if it was playing: play() would start one that was paused.
            assertEquals("playing: $playing", listOf("addMediaItems", "seekToNextMediaItem", "prepare"), done)
        }
        assertTrue(app.store.settings.value.autoplay)
    }
}
