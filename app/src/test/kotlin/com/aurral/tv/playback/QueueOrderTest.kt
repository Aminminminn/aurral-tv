package com.aurral.tv.playback

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun `a song taken out while shuffled is gone from the list as well, also one that was drawn`() {
        order.play(player, songs(1..10), null, 0, paused = true, source = LibrarySource())
        order.setShuffled(player, true)
        order.remove(player, queue().indexOf(3))
        // Song 5 is drawn as an entry of its own, besides the one the list has.
        order.drawFrom(player, songs(101..103) + songs(5..5))
        order.remove(player, queue().indexOf(5))
        assertEquals(listOf(1, 101, 102, 103), queue())
        order.setShuffled(player, false)
        assertEquals(listOf(1, 2, 4, 6, 7, 8, 9, 10), queue())
    }

    @Test fun `a song the listener queued isn't drawn a second time`() {
        order.play(player, songs(1..5), null, 0, paused = true, source = LibrarySource())
        player.addMediaItem(1, songs(102..102).single())
        order.setShuffled(player, true)
        order.drawFrom(player, songs(101..104))
        assertEquals(listOf(1, 102, 101, 103, 104), queue())
        order.remove(player, 1)
        assertEquals(listOf(1, 101, 103, 104), queue())
    }

    @Test fun `a song heard while shuffled doesn't come back with the list`() {
        order.play(player, songs(1..5), null, 0, paused = true, source = LibrarySource())
        order.setShuffled(player, true)
        order.drawFrom(player, songs(4..4) + songs(101..103))
        player.seekTo(1, 0)
        order.setShuffled(player, false)
        assertEquals(listOf(1, 4, 2, 3, 5), queue())
        assertEquals(1, player.currentMediaItemIndex)
    }

    @Test fun `another queue may have the song again`() {
        val taken = MediaItems.track(songs(2..2).single())!!
        order.play(player, songs(1..3), null, 0, paused = true)
        order.remove(player, 1)
        assertTrue(order.wasRemoved(taken))
        order.play(player, songs(1..3), null, 0, paused = true)
        assertFalse(order.wasRemoved(taken))
    }

    @Test fun `songs from nowhere in particular stay as they are`() {
        order.play(player, songs(1..10), songs(1..10), 0, paused = true)
        order.drawFrom(player, songs(101..130))
        assertTrue(queue().all { it <= 10 })
    }
}
