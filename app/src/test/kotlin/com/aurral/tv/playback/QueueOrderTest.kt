package com.aurral.tv.playback

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class QueueOrderTest {
    private val player = ExoPlayer.Builder(RuntimeEnvironment.getApplication()).build()
    private val order = QueueOrder()

    @After fun release() = player.release()

    private fun songs(range: IntRange): List<MediaItem> = range.map {
        MediaItems.build(
            Track(key = "lib:$it", title = "Song $it", artist = "Artist", streamPath = "/library/stream/1/$it"),
            null, MediaItems.StreamOptions(canConvertToFlac = false),
        ).buildUpon().setUri("http://127.0.0.1:1/$it").build()
    }

    private fun queue() = player.items().map { MediaItems.track(it)!!.key.removePrefix("lib:").toInt() }

    @Test fun `a list started shuffled draws from all of the Library, and comes back in order`() {
        val list = songs(1..10)
        val first = list[3]
        order.play(player, list, listOf(first) + (list - first).shuffled(), 0, paused = true, source = LibrarySource())
        order.drawFrom(player, songs(101..130))
        assertEquals(listOf(4) + (101..130), queue())

        order.setShuffled(player, false)
        assertEquals((1..10).toList(), queue())
        assertEquals(3, player.currentMediaItemIndex)
    }

    @Test fun `a list shuffled as it plays does the same`() {
        order.play(player, songs(1..10), null, 3, paused = true, source = LibrarySource())
        order.setShuffled(player, true)
        order.drawFrom(player, songs(101..130))
        assertEquals(listOf(4) + (101..130), queue())
        order.setShuffled(player, false)
        assertEquals((1..10).toList(), queue())
    }

    @Test fun `songs from nowhere in particular stay as they are`() {
        order.play(player, songs(1..10), songs(1..10), 0, paused = true)
        order.drawFrom(player, songs(101..130))
        assertTrue(queue().all { it <= 10 })
    }
}
