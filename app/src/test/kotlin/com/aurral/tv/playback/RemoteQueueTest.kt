package com.aurral.tv.playback

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.test.utils.FakeMediaSource
import androidx.media3.test.utils.FakeRenderer
import androidx.media3.test.utils.FakeTimeline
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** The queue as a phone works it, with real players and the app's own code around them. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class RemoteQueueTest {
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val server = MockWebServer()
    private val heard = LinkedBlockingQueue<JsonObject>()
    @Volatile private var line: WebSocket? = null
    /** What Autoplay is offered, but for the songs it asks to leave out. */
    private var radio: List<String> = emptyList()
    /** What shuffle draws from the Library: also songs the list has itself, and ones the listener queued. */
    @Volatile private var drawnAtRandom = ((3..5) + (500..510)).map(Int::toString)

    private lateinit var player: ExoPlayer
    private lateinit var reporter: PlaybackReporter
    private lateinit var remote: RemotePlayback
    private lateinit var crossfade: Crossfade
    private lateinit var leveler: Leveler
    private val made = mutableListOf<ExoPlayer>()

    /** What the phone shows: the queue in the order it plays, as (entry, song), and the playing entry. */
    private var rows: List<Pair<String, String>> = emptyList()
    private var playing: String? = null
    private var revision = 0L
    private var asked = 0
    private var undoToken = ""
    private var answerRevision = ""
    private var undoRevision = ""
    private val log = mutableListOf<String>()
    private var now = 0L

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/ws") -> MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: Response) { line = webSocket; webSocket.send("""{"type":"connected"}""") }
                        override fun onMessage(webSocket: WebSocket, text: String) { heard += Json.parseToJsonElement(text).jsonObject }
                    }).build()
                    path.endsWith("/library/radio") -> MockResponse(body = queueOf(radio - excludedBy(request)))
                    path.endsWith("/library/tracks/queue") -> MockResponse(body = queueOf(drawnAtRandom - excludedBy(request)))
                    else -> MockResponse(code = 404, body = "{}")
                }
            }
        }
        server.start()
    }

    private fun excludedBy(request: RecordedRequest): Set<String> =
        (Json.parseToJsonElement(request.body!!.utf8()).jsonObject["exclude"] as? JsonArray).orEmpty().mapTo(HashSet()) { it.jsonPrimitive.content }

    private fun queueOf(ids: List<String>) = """{"tracks":[${ids.joinToString { """{"id":"$it","title":"Song $it","artist":"Artist $it","libraryTrackId":"$it","streamPath":"/library/stream/$it/$it","durationMs":$LENGTH_MS}""" }}],"hasMore":false}"""

    private fun newPlayer(): ExoPlayer {
        val renderers = RenderersFactory { _, _, _, _, _ -> arrayOf<Renderer>(FakeRenderer(C.TRACK_TYPE_AUDIO)) }
        return ExoPlayer.Builder(app, renderers).setMediaSourceFactory(Sources).build().also { made += it }
    }

    private object Sources : MediaSource.Factory {
        val SOUND: Format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setChannelCount(2).setSampleRate(44_100).setAverageBitrate(128_000).build()
        override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this
        override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this
        override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_OTHER)
        override fun createMediaSource(item: MediaItem): MediaSource = FakeMediaSource(
            FakeTimeline(FakeTimeline.TimelineWindowDefinition.Builder().setDurationUs(LENGTH_MS * 1000).setWindowPositionInFirstPeriodUs(0).setMediaItem(item).build()),
            SOUND,
        )
    }

    private fun wire(crossfadeSeconds: Int, autoplay: Boolean) {
        app.store.updateSettings { it.copy(crossfadeSeconds = crossfadeSeconds, autoplay = autoplay) }
        app.queueOrder.clear()
        player = newPlayer()
        app.signIn(Session(server.url("/").toString().trimEnd('/'), token = "token", user = User(1, "ana")))
        val mix = VolumeMix(player)
        reporter = PlaybackReporter(app, player).also { it.start() }
        leveler = Leveler(app, player, mix).also { it.start() }
        crossfade = Crossfade(app, player, mix, leveler, ::newPlayer, { _, _ -> }) { next ->
            player = next; reporter.moveTo(next); remote.moveTo(next)
        }.also { it.start() }
        remote = RemotePlayback(app, player).also { it.start() }
        until("the phone to be told of the TV") { line != null && heard.any { it.type == "player_hello" } }
    }

    private fun unwire() {
        reporter.stop(); crossfade.stop(); leveler.stop(); remote.stop()
        made.forEach { runCatching { it.release() } }
        made.clear()
        line?.close(1000, null); line = null
        settle()
        heard.clear(); rows = emptyList(); playing = null; log.clear(); now = 0
    }

    @After fun stop() {
        if (made.isNotEmpty()) unwire()
        runCatching { server.close() }
    }

    private val JsonObject.type get() = this["type"]?.jsonPrimitive?.content

    private fun settle() {
        shadowOf(Looper.getMainLooper()).idle()
        made.forEach { runCatching { shadowOf(it.playbackLooper).idle() } }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun until(what: String, met: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!met()) {
            check(System.currentTimeMillis() < end) { "waited for $what\n${log.joinToString("\n")}" }
            Thread.sleep(1); settle()
        }
    }

    private fun current(): String? = MediaItems.track(player.currentMediaItem)?.libraryTrackId

    /** Lets [ms] go by on the TV; [each] looks every little while. */
    private fun pass(ms: Long, each: () -> Unit = {}) {
        var left = ms
        while (left > 0) {
            val step = minOf(left, 50)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step)); settle()
            left -= step; now += step
            each()
        }
    }

    private fun listen() { while (true) hear(heard.poll() ?: return) }

    private fun hear(message: JsonObject) {
        if (message.type != "player_state") return
        val state = message.getValue("state").jsonObject
        revision = state.getValue("revision").jsonPrimitive.content.toLong()
        if (state.getValue("queueIncluded").jsonPrimitive.content == "true") {
            val queue = state.getValue("queue").jsonArray.map { it.jsonObject.getValue("entryId").jsonPrimitive.content to it.jsonObject.getValue("libraryTrackId").jsonPrimitive.content }
            rows = state.getValue("playbackOrder").jsonArray.map { queue[it.jsonPrimitive.int] }
        }
        playing = (state["currentTrack"] as? JsonObject)?.get("entryId")?.jsonPrimitive?.content
    }

    /** What the TV says to [command], and what it then shows. */
    private fun ask(type: String, vararg with: Pair<String, String>): Boolean {
        listen()
        val id = "r${++asked}"
        line!!.send("""{"channel":"player-connect","type":"player_command","requestId":"$id","fromClientId":"phone","command":{"type":"$type"${with.joinToString("") { (k, v) -> ""","$k":$v""" }}}}""")
        var answer: JsonObject? = null
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            check(System.currentTimeMillis() < end) { "no answer to $type\n${log.joinToString("\n")}" }
            val message = heard.poll(1, TimeUnit.MILLISECONDS)
            settle()
            if (message == null) continue
            if (message.type == "player_command_result" && message.getValue("requestId").jsonPrimitive.content == id) answer = message
            else hear(message)
            // The TV shows what became of its queue right after its answer.
            if (answer != null && message.type == "player_state") break
        }
        val ok = answer!!.getValue("ok").jsonPrimitive.content == "true"
        undoToken = answer["undoToken"]?.jsonPrimitive?.content.orEmpty()
        answerRevision = answer["revision"]?.jsonPrimitive?.content.orEmpty()
        log += "%6.2f s  %s %s -> %s".format(now / 1000.0, type, with.joinToString { (k, v) -> "$k=${v.take(60)}" }, if (ok) "ok" else answer["error"])
        return ok
    }

    private fun songs(ids: List<String>) = ids.joinToString(",", "[", "]") {
        """{"entryId":"in:$it","id":"$it","title":"Song $it","artist":"Artist $it","album":"","src":"/api/library/stream/$it/$it","artwork":null,"libraryTrackId":"$it","durationMs":$LENGTH_MS}"""
    }

    private fun upNext(): List<Pair<String, String>> = rows.drop(rows.indexOfFirst { it.first == playing } + 1)

    private fun playSongs(shuffled: Boolean = false, ids: IntRange = 1..6) =
        ask("play_queue", "tracks" to songs(ids.map(Int::toString)), "startTrackId" to "\"1\"", "source" to SONGS, "shuffle" to "$shuffled")

    private fun removes(song: String): Boolean {
        listen()
        return ask("remove_entry", "entryId" to "\"${upNext().first { it.second == song }.first}\"")
    }

    /** The songs that play in the next [ms]. */
    private fun heardIn(ms: Long): Set<String?> = LinkedHashSet<String?>().also { seen -> pass(ms) { seen += current() } }

    @Test fun `a song queued and removed again doesn't play, however late it is removed`() {
        for (seconds in listOf(0, 5)) for (left in listOf(9_500L, 6_000L, 5_100L, 3_000L, 900L, 200L, 50L)) {
            wire(seconds, autoplay = false)
            ask("play_queue", "tracks" to songs(listOf("1", "2")), "startTrackId" to "\"1\"")
            ask("queue_next", "tracks" to songs(listOf("77")))
            pass(LENGTH_MS - left - player.currentPosition)
            // Once it fades in it is the playing song, which a phone skips instead.
            if (current() == "1") {
                assertTrue(removes("77"))
                assertEquals("crossfade $seconds, $left ms left", setOf("1", "2"), heardIn(left + 1_000) + "1")
            }
            unwire()
        }
    }

    @Test fun `a song removed while shuffled doesn't come back as shuffle goes off`() {
        wire(crossfadeSeconds = 0, autoplay = false)
        drawnAtRandom = drawnAtRandom + "77"
        playSongs()
        ask("queue_next", "tracks" to songs(listOf("77")))
        ask("set_shuffle", "enabled" to "true")
        until("Aurral's draw") { listen(); rows.any { it.second == "500" } }
        assertEquals("the listener's own song first", "77", upNext().first().second)
        assertTrue(removes("77"))
        assertTrue("not drawn a second time", upNext().none { it.second == "77" })
        ask("set_shuffle", "enabled" to "false")
        assertEquals(listOf("2", "3", "4", "5", "6"), upNext().map { it.second })
        assertEquals(setOf("1", "2"), heardIn(LENGTH_MS + 1_000))
    }

    @Test fun `songs cleared while shuffled stay away too, unless that is undone`() {
        wire(crossfadeSeconds = 0, autoplay = false)
        playSongs()
        ask("set_shuffle", "enabled" to "true")
        until("Aurral's draw") { listen(); rows.any { it.second == "500" } }
        val drawn = upNext()
        assertTrue(ask("clear_upcoming", "revision" to "$revision"))
        assertEquals(emptyList<Any>(), upNext())
        assertTrue(ask("undo_clear", "undoToken" to "\"$undoToken\"", "expectedRevision" to answerRevision))
        assertEquals(drawn, upNext())
        ask("clear_upcoming", "revision" to "$revision")
        ask("set_shuffle", "enabled" to "false")
        assertEquals(emptyList<Any>(), upNext())
    }

    @Test fun `Autoplay leaves out a song that was removed`() {
        wire(crossfadeSeconds = 0, autoplay = true)
        radio = listOf("77", "900", "901")
        ask("play_queue", "tracks" to songs(listOf("1", "2", "3")), "startTrackId" to "\"1\"")
        ask("queue_next", "tracks" to songs(listOf("77")))
        assertTrue(removes("77"))
        ask("next")
        until("Autoplay's songs") { listen(); rows.any { it.second == "900" } }
        assertEquals(listOf("3", "900", "901"), upNext().map { it.second })
    }

    @Test fun `whatever a phone does, a song it removed stays away`() {
        for (seed in listOf(105, 118, 135, 142, 240, 250, 290, 305, 335, 360, 365, 370, 380, 385, 390)) {
            wire(crossfadeSeconds = listOf(0, 3, 8)[seed % 3], autoplay = seed % 2 == 0)
            val found = session(Random(seed), withSource = seed % 5 == 0)
            assertEquals("session $seed\n${log.joinToString("\n")}", emptyList<String>(), found)
            unwire()
        }
    }

    /** Whether a copy of [song] that has played is still in the queue: going back or repeating plays that one again. */
    private fun hasPlayed(song: String) = player.items().take(player.currentMediaItemIndex).any { MediaItems.track(it)?.libraryTrackId == song }

    /** Sixty things a phone may ask, at random moments. Returns the removed songs that played after all. */
    private fun session(dice: Random, withSource: Boolean): List<String> {
        val removed = HashMap<String, String>()
        val found = mutableListOf<String>()
        var fresh = 100
        radio = (900..905).map(Int::toString)
        drawnAtRandom = ((3..5) + (500..510)).map(Int::toString)
        var was: String? = null
        val look = {
            val on = current()
            if (on != was) { log += "%6.2f s  now playing %s".format(now / 1000.0, on); was = on }
            if (on in removed) { found += "$on, removed at ${removed[on]}, plays at %.2f s".format(now / 1000.0); removed.remove(on) }
        }
        ask("play_queue", "tracks" to songs((1..6).map(Int::toString)), "startTrackId" to "\"1\"", "source" to if (withSource) SONGS else "null", "shuffle" to "${dice.nextInt(3) == 0}")
        look()
        val added = mutableListOf<String>()
        var undo: Pair<String, List<String>>? = null
        repeat(60) {
            pass(dice.nextLong(0, 4_000), look)
            listen()
            when (dice.nextInt(23)) {
                in 0..4 -> {
                    val x = "${++fresh}"; added += x
                    ask(if (dice.nextBoolean()) "queue_next" else "add_to_queue", "tracks" to songs(listOf(x)))
                    // Not before: one drawn already when the phone queues it is the list's own, and stays.
                    drawnAtRandom = drawnAtRandom + x
                }
                in 5..10 -> upNext().filter { it.second in added || dice.nextInt(4) == 0 }.randomOrNull(dice)?.let { (entry, song) ->
                    val with = if (dice.nextBoolean()) arrayOf("entryId" to "\"$entry\"") else arrayOf("entryId" to "\"$entry\"", "revision" to "$revision")
                    val at = "%.2f s, %.2f s before the end".format(now / 1000.0, (player.duration - player.currentPosition) / 1000.0)
                    val onNow = current()
                    if (ask("remove_entry", *with) && onNow != song && !hasPlayed(song)) { removed[song] = at; log += "        (that was song $song)" }
                }
                in 11..14 -> ask("seek", "position" to "${LENGTH_MS / 1000.0 - dice.nextDouble(0.2, 12.0)}")
                15 -> ask("set_shuffle", "enabled" to "${!app.queueOrder.shuffled}")
                16 -> upNext().map { "\"${it.first}\"" }.shuffled(dice).takeIf { it.isNotEmpty() }?.let { ask("reorder_upcoming", "entryIds" to it.joinToString(",", "[", "]"), "revision" to "$revision") }
                17 -> ask("next")
                18 -> ask("toggle_play_pause")
                20 -> {
                    val gone = upNext().map { it.second }.filter { it.toInt() < 900 }
                    if (ask("clear_upcoming", "revision" to "$revision")) {
                        (gone - current()).filterNotNull().filterNot(::hasPlayed).forEach { removed[it] = "%.2f s, by clearing".format(now / 1000.0) }
                        undo = undoToken to gone
                        undoRevision = answerRevision
                    }
                }
                21 -> undo?.let { (token, gone) -> undo = null; if (ask("undo_clear", "undoToken" to "\"$token\"", "expectedRevision" to undoRevision)) removed.keys -= gone.toSet() }
                22 -> ask("toggle_repeat")
                else -> ask("previous")
            }
            look()
        }
        return found
    }

    private companion object {
        const val LENGTH_MS = 20_000L
        /** Says the songs are only what had loaded of the Library's list, so shuffle draws from all of it. */
        const val SONGS = """{"type":"queue","id":"Songs","libraryQueue":{"source":"library","partial":true}}"""
    }
}
