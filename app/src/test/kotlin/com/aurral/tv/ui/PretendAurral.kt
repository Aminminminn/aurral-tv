package com.aurral.tv.ui

import com.aurral.tv.core.Session
import com.aurral.tv.core.User
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** An Aurral server with six albums, forty songs and artists, and a saved queue, for the screen tests. */
class PretendAurral : AutoCloseable {
    private val server = MockWebServer()

    /** Hold back the saved queue until this opens, as a slow server does. */
    @Volatile var queueGate = CountDownLatch(0)

    /** The album last played. */
    @Volatile var lastPlayed: Int? = null

    /** The artists a search of the Library finds, by the starts of their words as Aurral does. */
    val searchable = listOf("Mariah Carey", "The Paper Lanterns", "Paper Moon", "Marble Fox", "Blue Harbour", "Blue")

    /** Those only the wider catalog has. */
    val catalog = listOf("Radiohead", "Radio Dept.", "Metalica Is Dead", "Metallica", "Blur", "Many More", "Many Others")

    /** Holds back the wider catalog's answers until this opens. */
    @Volatile var catalogGate = CountDownLatch(0)

    /** Albums out lately, as `title|date`. */
    @Volatile var releases = emptyList<String>()

    /** What was searched for in the wider catalog, a service on the internet. */
    val catalogSearches = CopyOnWriteArrayList<String>()

    /** Each request as `METHOD /path`, with whose token it had. */
    val requests = CopyOnWriteArrayList<Pair<String, String?>>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/api")
                requests += "${request.method} $path" to request.headers["Authorization"]?.removePrefix("Bearer ")
                return answer(path, request)
            }
        }
        server.start()
    }

    val url get() = server.url("/").toString().trimEnd('/')

    fun session(name: String, id: Long) = Session(url, token = "token-$name", user = User(id, name))

    private fun answer(path: String, request: RecordedRequest): MockResponse = when (path) {
        "/health/bootstrap" -> {
            val name = request.headers["Authorization"]?.removePrefix("Bearer token-")
            val user = name?.let { ""","user":{"id":${if (it == "ana") 1 else 2},"username":"$it"}""" }.orEmpty()
            json("""{"status":"ok","authRequired":true,"api":{"version":2,"features":[]}$user}""")
        }
        "/play-queue" -> {
            queueGate.await(20, TimeUnit.SECONDS)
            json("""{"queue":{"changed":1,"changedBy":"Phone","currentIndex":0,"tracks":[{"id":"1","title":"Song","artist":"Artist","streamPath":"/library/stream/1/1"}]}}""")
        }
        "/library" -> if (request.url.queryParameter("kind") in listOf("tracks", "artists")) {
            val songs = (1..40).joinToString { """{"id":"$it","title":"Song $it","artistName":"Artist $it","available":true,"files":[{"id":"$it","available":true}]}""" }
            val artists = (1..40).joinToString { """{"id":"$it","name":"Artist $it"}""" }
            json("""{"page":1,"total":40,"hasMore":false,"tracks":[$songs],"artists":[$artists]}""")
        } else {
            val albums = (1..6).map { """{"id":"$it","title":"Album $it","albumArtist":"Artist $it"}""" }
            val asked = request.url.queryParameter("albumId")
            val played = request.url.queryParameter("sort") == "played"
            val shown = when {
                request.url.queryParameter("kind") != "albums" -> emptyList()
                asked != null -> listOf(albums[asked.toInt() - 1])
                played -> albums.sortedBy { it != albums.getOrNull((lastPlayed ?: 0) - 1) }
                else -> albums
            }
            json("""{"kind":"albums","page":1,"total":${shown.size},"hasMore":false,"albums":[${shown.joinToString()}]}""")
        }
        // Aurral knows the album by its Library id, and otherwise files the play under none.
        "/play-events" -> {
            lastPlayed = Regex(""""albumId":"?(\d+)""").find(request.body?.utf8().orEmpty())?.groupValues?.get(1)?.toInt()
            json("{}")
        }
        "/auth/logout" -> json("{}")
        "/search/library" -> {
            val found = searchable.matching(request).joinToString { """{"id":"$it","libraryId":"${searchable.indexOf(it) + 1}","name":"$it"}""" }
            // One word finds more than fits beside the keys.
            val many = if (request.url.queryParameter("q") == "many") 1..4 else IntRange.EMPTY
            val albums = many.joinToString { """{"libraryId":"$it","title":"Many Albums $it","artistName":"Artist"}""" }
            val tracks = many.joinToString { """{"id":"$it","libraryId":"$it","title":"Many Songs $it","artistName":"Artist"}""" }
            json("""{"query":"","artists":[$found],"albums":[$albums],"tracks":[$tracks],"playlists":[]}""")
        }
        "/search/unified" -> {
            catalogSearches += request.url.queryParameter("q").orEmpty()
            catalogGate.await(20, TimeUnit.SECONDS)
            // For one slip, enough that is only a little like it to fill the screen.
            val loose = if (request.url.queryParameter("q") == "metalica") 1..3 else IntRange.EMPTY
            val albums = loose.joinToString { """{"id":"album-$it","title":"Metalica Live $it","artistName":"Artist"}""" }
            val tracks = loose.joinToString { """{"id":"song-$it","title":"Metalica Forever $it","artistName":"Artist"}""" }
            json("""{"status":"ok","artists":[${catalog.matching(request).joinToString { """{"id":"mbid-$it","name":"$it"}""" }}],"albums":[$albums],"tracks":[$tracks]}""")
        }
        "/library/recent-releases" -> json(releases.mapIndexed { at, release ->
            val (title, date) = release.split('|')
            """{"id":"rg$at","releaseGroupMbid":"rg$at","title":"$title","artistName":"Artist $at","artistMbid":"a$at","releaseDate":"$date","coverUrl":null,"albumType":"Album","available":false}"""
        }.toString())
        else -> MockResponse(code = 404, body = """{"error":"not_found"}""")
    }

    /** The names in which every word asked for starts a word. */
    private fun List<String>.matching(request: RecordedRequest): List<String> {
        val words = request.url.queryParameter("q").orEmpty().lowercase().split(' ').filter { it.isNotEmpty() }
        return filter { name -> words.isNotEmpty() && words.all { word -> name.lowercase().split(' ').any { it.startsWith(word) } } }
    }

    private fun json(body: String) = MockResponse(body = body)

    override fun close() {
        queueGate.countDown()
        catalogGate.countDown()
        server.close()
    }
}
