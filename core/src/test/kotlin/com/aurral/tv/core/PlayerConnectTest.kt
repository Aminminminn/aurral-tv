package com.aurral.tv.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class PlayerConnectTest {
    private val song = Track(
        key = "lib:42", title = "Song", artist = "Artist", album = "Album",
        streamPath = "/library/stream/7/42", artworkUrl = "/api/library/albums/7/cover", durationMs = 200_000, format = "flac",
        libraryTrackId = "42", libraryAlbumId = "7", favoriteId = "song:mbid:x",
    )

    private fun state(current: ConnectTrack?) = ConnectState(
        revision = 1, windowStart = 0, currentIndex = if (current == null) -1 else 0, currentTrack = current,
        isPlaying = false, isStarting = false, isLoading = false, position = 0.0, duration = 0.0,
        isShuffleEnabled = false, repeatMode = "off", autoplayEnabled = true, playbackError = null,
    )

    private fun parse(text: String) = AurralJson.parseToJsonElement(text).jsonObject

    @Test fun `a song survives the trip to another player and back`() {
        val sent = song.toConnect("e1")
        assertEquals("/api/library/stream/7/42", sent.src)
        assertEquals("42", sent.id)
        assertEquals(song, sent.toTrack())
        val flow = song.copy(key = "job:9", streamPath = "/playlists/stream/9", reportPlays = false)
        assertEquals(flow, flow.toConnect("e2").toTrack())
        val clip = Track(key = "clip:5", title = "Clip", artist = "A", previewUrl = "/api/deezer/preview?artist=A&title=Wait...", reportPlays = false)
        assertEquals(clip, clip.toConnect("e3").toTrack())
    }

    @Test fun `another player's stream keeps neither its token nor its quality`() {
        val track = ConnectTrack(id = "1", src = "/api/library/stream/7/42?token=secret&format=mp3&maxBitRate=128").toTrack()
        assertEquals("/library/stream/7/42", track?.streamPath)
    }

    @Test fun `only this server's paths play`() {
        for (src in listOf("https://evil.example/a.mp3", "//evil.example/a.mp3", "", "/api/../secret", "/api/%2E%2e/secret", "\\\\evil")) {
            assertNull(src, ConnectTrack(id = "1", src = src).toTrack())
        }
    }

    @Test fun `only this server's artwork is loaded`() {
        fun artwork(sent: String?, src: String = "/api/playlists/stream/9") = ConnectTrack(id = "1", src = src, artwork = sent).toTrack()!!.artworkUrl
        for (sent in listOf("/api/library/albums/7/cover?v=2", "/api/playlists/artwork/3")) assertEquals(sent, artwork(sent))
        for (sent in listOf("https://evil.example/a.jpg", "http://192.168.1.1/reboot", "//evil.example/a.jpg", "file:///a", "/api/../a", "\\\\evil", " ", null)) {
            assertNull(sent, artwork(sent))
        }
        // A Library song still has a cover to show.
        assertEquals("/api/library/albums/7/cover", artwork("https://covers.example/a.jpg", "/api/library/stream/7/42"))
    }

    @Test fun `commands are read with ids as numbers or text`() {
        val message = parse(
            """{"channel":"player-connect","timestamp":1,"type":"player_command","requestId":"r1","fromClientId":"c1","command":
            {"type":"play_queue","startTrackId":42,"source":{"type":"album","id":7},"tracks":[{"entryId":"in:1","id":42,"title":"T","artist":"A",
            "album":"B","src":"/api/library/stream/7/42","artwork":null,"durationMs":1234.5,"libraryTrackId":42}]}}""",
        )
        val command = ConnectMessages.read(message) as ConnectMessage.Command
        assertEquals("play_queue", command.command.type)
        assertEquals("42", command.command.startTrackId)
        assertEquals(1234L, command.command.tracks.single().toTrack()?.durationMs)
        assertEquals(ConnectMessage.StateRequest, ConnectMessages.read(parse("""{"channel":"player-connect","type":"player_state_request"}""")))
        assertNull(ConnectMessages.read(parse("""{"channel":"library","type":"player_command"}""")))
    }

    private val names = listOf("Push", "Closure", "Florida", "Jerk", "Better")

    @Test fun `Pocket's Songs list is known to be a stretch of the Library`() {
        val songsList = parse("""{"type":"queue","id":"Songs","label":"Songs"}""")
        fun songs(count: Int, artist: (Int) -> String = { "${'a' + it % 26}".repeat(3) }) =
            (1..count).map { song.copy(key = "lib:$it", title = names[it % names.size], artist = artist(it), album = null, favoriteId = "song:$it") }
        fun source(songs: List<Track>, from: JsonObject? = songsList, starred: Boolean = false) = stretchSource(from, songs) { starred }

        assertEquals(LibrarySource(), source(songs(100)))
        assertEquals(LibrarySource(), source(songs(300)))
        assertEquals(LibrarySource(favorite = true), source(songs(100), starred = true))
        // Loaded to its end, one artist's, and other lists.
        assertNull(source(songs(37)))
        assertNull(source(songs(100) { if (it % 9 == 0) "Phoenix feat. Guest $it" else "Phoenix" }))
        assertNull(source(songs(100), parse("""{"type":"album","id":"Songs"}""")))
        assertNull(source(songs(100), parse("""{"type":"queue","id":"Top Tracks"}""")))
        assertNull(source(songs(100), null))
        // A player that names the list is taken at its word, however many songs it sends.
        val named = """"type":"queue","id":"Songs","libraryQueue":{"source":"all","query":"love","status":"monitored","sort":"name""""
        assertEquals(
            LibrarySource(parse("""{"source":"all","query":"love","status":"monitored"}""")),
            source(songs(37), parse("""{$named,"partial":true}}""")),
        )
        assertNull(source(songs(100), parse("""{$named,"hasMore":false}}""")))
    }

    @Test fun `a searched list is known by what its songs share`() {
        fun results(vararg of: Track) = List(100) { of[it % of.size].copy(key = "lib:$it") }
        val songsList = parse("""{"type":"queue","id":"Songs","label":"Songs"}""")
        fun source(songs: List<Track>) = stretchSource(songsList, songs) { false }

        // Found in a title, an artist and an album, whatever the case, accents and spaces.
        val love = results(
            song.copy(title = "Lovesong", artist = "The Cure", album = "Disintegration"),
            song.copy(title = "Alone", artist = "Clóver", album = null),
            song.copy(title = "Push", artist = "Jane Remover", album = "My LOVE"),
        )
        assertEquals(LibrarySource(query = "love"), source(love))
        // Some were found by a name that doesn't come with them.
        val hidden = List(100) { song.copy(key = "lib:x$it", title = "stay4ever $it", artist = "Powfu", album = null) }
        assertEquals(LibrarySource(query = "love"), source(love.take(90).mapIndexed { i, it -> it.copy(title = it.title + i) } + hidden.take(10)))
        val twoWords = results(
            song.copy(title = "Dark Night", artist = "Phoenix", album = null),
            song.copy(title = "Nightcall", artist = "Kavinsky", album = "Dark Star"),
        )
        assertEquals(setOf("dark", "night"), sharedSearch(twoWords)!!.split(" ").toSet())
        assertNull(sharedSearch(listOf(song)))
    }

    @Test fun `a moved queue says where it came from`() {
        val moved = ConnectJson.decodeFromJsonElement<ConnectTransfer>(parse("""{"source":{"type":"queue","id":"Songs","libraryQueue":{"favorite":true,"partial":true}}}"""))
        assertEquals(LibrarySource(favorite = true), stretchSource(moved.source, emptyList()) { false })
        assertNull(stretchSource(ConnectJson.decodeFromJsonElement<ConnectTransfer>(parse("""{"source":null}""")).source, listOf(song)) { false })
    }

    @Test fun `the roster names the account's players, leaving out one it can't read`() {
        val roster = ConnectMessages.read(parse(
            """{"channel":"player-connect","type":"player_roster","selfClientId":"tv","devices":[
            {"clientId":"tv","writerId":"w","name":"SHIELD","kind":"desktop","canSetVolume":false,"outputLabel":null,"hasQueue":true},
            {"clientId":"p1","name":"Pat's iPhone","kind":"mobile"},{"name":"no id"},7]}""",
        )) as ConnectMessage.Roster
        assertEquals(listOf("SHIELD", "Pat's iPhone"), roster.devices.map { it.name })
        assertEquals("mobile", roster.devices.last().kind)
        assertEquals(emptyList<ConnectDevice>(), (ConnectMessages.read(parse("""{"channel":"player-connect","type":"player_roster"}""")) as ConnectMessage.Roster).devices)
    }

    @Test fun `a state sends nulls where Aurral needs them and its queue only when given`() {
        val plain = parse(ConnectMessages.state(state(null))).getValue("state").jsonObject
        assertEquals(JsonNull, plain["currentTrack"])
        assertEquals(JsonNull, plain["outputLabel"])
        assertEquals("false", plain["queueIncluded"]?.jsonPrimitive?.content)
        assertFalse("queue" in plain)
        val queued = QueuedTrack(song.toConnect("e1"))
        val full = parse(ConnectMessages.state(state(queued.track), listOf(queued), listOf(0))).getValue("state").jsonObject
        assertEquals(1, full.getValue("queue").jsonArray.size)
        assertEquals("true", full["queueIncluded"]?.jsonPrimitive?.content)
    }

    @Test fun `a result leaves out what it has nothing for`() {
        val command = ConnectMessage.Command("r", "c", ConnectCommand())
        assertEquals(setOf("type", "requestId", "toClientId", "ok"), parse(ConnectMessages.result(command, ConnectOutcome.OK)).keys)
        assertEquals("Queue changed on target device", parse(ConnectMessages.result(command, ConnectOutcome.STALE))["error"]?.jsonPrimitive?.content)
    }

    @Test fun `a long queue is cut to what fits around the current song`() {
        val sizes = List(1500) { 500 }
        val window = queueWindow(sizes, 100)
        assertEquals(80, window.first)
        assertTrue(window.count() * 500 <= CONNECT_QUEUE_BUDGET)
        assertEquals(1499, queueWindow(sizes, 1499).last)
        assertEquals(245, queueWindow(sizes, 1499).count())
        assertEquals(0..9, queueWindow(List(10) { 500 }, 5))
        assertEquals(1000, queueWindow(List(1500) { 10 }, 700).count())
        assertEquals(3..3, queueWindow(List(10) { CONNECT_QUEUE_BUDGET * 2 }, 3))
        assertTrue(queueWindow(emptyList(), 0).isEmpty())
    }

    @Test fun `the largest state stays under the server's limit`() {
        val long = "é".repeat(400)
        val songs = List(1000) { QueuedTrack(song.copy(title = long, artist = long, album = long).toConnect("entry-$it")) }
        val window = queueWindow(songs.map { it.bytes }, 500)
        val message = ConnectMessages.state(state(songs[500].track), songs.slice(window), window.toList())
        assertTrue(message.encodeToByteArray().size <= 128 * 1024)
    }

    @Test fun `reordering part of what is next keeps the rest in place`() {
        assertEquals(listOf("c", "b", "a", "d"), mergeReordered(listOf("a", "b", "c", "d"), listOf("c", "a")))
        assertNull(mergeReordered(listOf("a", "b"), listOf("x")))
        assertNull(mergeReordered(listOf("a", "b"), listOf("a", "a")))
        assertNull(mergeReordered(listOf("a"), emptyList()))
    }

    @Test fun `a device shows without its tag`() {
        assertEquals("Living Room", deviceLabel(connectWriterId("Living Room", "0a1b")))
        assertEquals("Aurral web 1a2b3c4d", deviceLabel("Aurral web 1a2b3c4d"))
    }

    /** A server's end of the socket: signs the client in, and records what it says. */
    private class ServerEnd : WebSocketListener() {
        val heard = LinkedBlockingQueue<JsonObject>()
        val socket = CompletableDeferred<WebSocket>()
        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket.complete(webSocket)
            webSocket.send("""{"type":"connected","clientId":"tv"}""")
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            heard += AurralJson.parseToJsonElement(text).jsonObject
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }
        fun next() = heard.poll(5, TimeUnit.SECONDS)
    }

    @Test fun `the socket signs in, hears commands, and comes back after a drop`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val ends = List(2) { ServerEnd() }
            ends.forEach { server.enqueue(MockResponse.Builder().webSocketUpgrade(it).build()) }
            val messages = LinkedBlockingQueue<ConnectMessage>()
            lateinit var socket: PlayerConnectSocket
            socket = PlayerConnectSocket(
                OkHttpClient(),
                Session(server.url("/aurral").toString(), "a token", headers = mapOf("CF-Access" to "id")),
                onConnected = { socket.send(ConnectMessages.hello("w", "TV")) },
                onMessage = { messages += it },
                retryBaseMs = 10,
            )
            val job = launch(Dispatchers.Default) { socket.run() }
            val request = server.takeRequest()
            assertEquals("/aurral/ws", request.url.encodedPath)
            assertEquals("a token", request.url.queryParameter("token"))
            assertEquals("id", request.headers["CF-Access"])
            assertEquals("subscribe", ends[0].next()?.get("type")?.jsonPrimitive?.content)
            assertEquals("player_hello", ends[0].next()?.get("type")?.jsonPrimitive?.content)
            ends[0].socket.await().send("""{"channel":"player-connect","type":"player_state_request","reason":"attach"}""")
            assertEquals(ConnectMessage.StateRequest, messages.poll(5, TimeUnit.SECONDS))

            ends[0].socket.await().close(1001, "restarting")
            assertEquals("subscribe", ends[1].next()?.get("type")?.jsonPrimitive?.content)
            job.cancelAndJoin()
            assertFalse(socket.send("late"))
        }
    }

    @Test fun `the socket takes its proxy headers to no other host`() = runBlocking {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                server.start()
                other.start()
                val away = okhttp3.Headers.headersOf("Location", other.url("/ws").toString())
                repeat(2) { server.enqueue(MockResponse(code = 307, headers = away)) }
                val session = Session(server.url("/").toString(), "t", headers = mapOf("CF-Access" to "id"))
                val job = launch(Dispatchers.Default) { PlayerConnectSocket(OkHttpClient(), session, {}, {}, retryBaseMs = 10).run() }
                // The second try only comes once the first is over.
                repeat(2) { assertEquals("id", server.takeRequest(5, TimeUnit.SECONDS)?.headers?.get("CF-Access")) }
                job.cancelAndJoin()
                assertEquals(0, other.requestCount)
            }
        }
    }

    @Test fun `a refused session stops trying`() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.close(4401, "Unauthorized") }
            }).build())
            val socket = PlayerConnectSocket(OkHttpClient(), Session(server.url("/").toString(), "old"), {}, {}, retryBaseMs = 10)
            withTimeout(5_000) { async(Dispatchers.Default) { socket.run() }.await() }
            assertEquals(1, server.requestCount)
        }
    }
}
