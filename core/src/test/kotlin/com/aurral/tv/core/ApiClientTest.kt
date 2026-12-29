package com.aurral.tv.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private val server = MockWebServer()
    private val other = MockWebServer()
    private var session: Session? = null
    private lateinit var http: OkHttpClient

    @Before fun start() {
        server.start()
        other.start()
        http = defaultHttpClient("AurralTV-test") { session }
    }

    @After fun stop() {
        server.close()
        other.close()
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    @Test fun `token goes only to the server's own origin`() {
        session = Session(base(), "secret")
        server.enqueue(MockResponse(body = "ok"))
        other.enqueue(MockResponse(body = "ok"))
        http.newCall(Request.Builder().url(server.url("/api/library/albums/1/cover")).build()).execute().close()
        http.newCall(Request.Builder().url(other.url("/image.jpg")).build()).execute().close()
        assertEquals("Bearer secret", server.takeRequest().headers["Authorization"])
        assertNull(other.takeRequest().headers["Authorization"])
    }

    @Test fun `a client for a session keeps its user after switching to another server`() {
        val first = Session(base(), "first")
        session = first
        val bound = http.forSession { first }
        session = Session(other.url("/").toString().trimEnd('/'), "second")
        server.enqueue(MockResponse(body = "ok"))
        other.enqueue(MockResponse(body = "ok"))
        bound.newCall(Request.Builder().url(server.url("/api/play-queue")).build()).execute().close()
        bound.newCall(Request.Builder().url(other.url("/api/play-queue")).build()).execute().close()
        assertEquals("Bearer first", server.takeRequest().headers["Authorization"])
        assertNull(other.takeRequest().headers["Authorization"])
    }

    @Test fun `a session is named by its user, or its address without sign-in`() {
        assertEquals("sam", Session("http://192.168.1.20:3001", "t", User(username = "sam")).displayName)
        assertEquals("192.168.1.20:3002", Session("http://192.168.1.20:3002").displayName)
    }

    @Test fun `errors carry Aurral's message and code`() = runTest {
        session = Session(base(), "t")
        server.enqueue(MockResponse(code = 401, body = """{"error":"reauth_required","message":"Confirm your password"}"""))
        var expired = false
        val api = AurralApi(http, base()).apply { onUnauthorized = { expired = true } }
        try {
            api.me()
            fail("expected an error")
        } catch (e: ApiException) {
            assertEquals(401, e.status)
            assertEquals("reauth_required", e.code)
            assertEquals("Confirm your password", e.message)
        }
        assertEquals(false, expired) // reauth_required is not a lost session

        server.enqueue(MockResponse(code = 401, body = """{"error":"Unauthorized"}"""))
        runCatching { api.library("albums") }
        assertTrue(expired)
    }

    @Test fun `a proxy page is reported, not parsed`() = runTest {
        server.enqueue(MockResponse(body = "<html>Just a moment...</html>"))
        try {
            AurralApi(http, base()).recentArtists()
            fail("expected an error")
        } catch (e: ApiException) {
            assertTrue(e.message, e.message.contains("web page"))
        }
    }

    @Test fun `a mistyped address is explained`() = runTest {
        for (typed in listOf("nas:30o1", "192.168.1.20:99999", "192.168.1.20:3001:1", "fd00::1", "[fd00::1", "http://nas:port", "na[s")) {
            val error = runCatching { AurralApi.probe(http, typed) }.exceptionOrNull()
            assertTrue("$typed: $error", error is ApiException && error.message.contains("doesn't look right"))
        }
    }

    @Test fun `a header that can't be sent is left out rather than crashing`() = runTest {
        val headers = mapOf("CF-Id" to "id", "CF-Secret" to "café", "CF Name" to "x", "CF-Dash" to "a—b")
        session = Session(base(), "t", headers = headers)
        repeat(2) { server.enqueue(MockResponse(body = """{"user":{"id":1,"username":"sam"}}""")) }
        AurralApi(http, base()).me()
        AurralApi(defaultHttpClient("x") { null }.withProxyHeaders(listOf(base()), headers), base()).me()
        repeat(2) {
            val sent = server.takeRequest().headers
            assertEquals("id", sent["CF-Id"])
            assertNull(sent["CF-Secret"])
            assertNull(sent["CF-Dash"])
        }
        assertTrue(isSendableHeader("CF-Access-Client-Id", "abc.access"))
        assertFalse(isSendableHeader("CF-Access-Client-Id", "café"))
        assertFalse(isSendableHeader("CF Access", "id"))
    }

    @Test fun `probe refuses an older contract and an unfinished setup`() = runTest {
        server.enqueue(MockResponse(body = """{"status":"ok","api":{"version":1,"features":[]}}"""))
        val older = runCatching { AurralApi.probe(http, base()) }.exceptionOrNull()
        assertTrue(older?.message, older?.message?.contains("older Aurral") == true)

        server.enqueue(MockResponse(body = """{"status":"ok","onboardingRequired":true,"api":{"version":2}}"""))
        val setup = runCatching { AurralApi.probe(http, base()) }.exceptionOrNull()
        assertTrue(setup?.message, setup?.message?.contains("Finish setting up") == true)

        server.enqueue(MockResponse(body = """{"status":"ok","authRequired":true,"api":{"version":2,"features":["pairing"]}}"""))
        val found = AurralApi.probe(http, base())
        assertEquals(base(), found.serverUrl)
        assertTrue(found.bootstrap.hasFeature("pairing"))
        assertEquals("/api/health/bootstrap", server.takeRequest().url.encodedPath)
    }

    @Test fun `activity reads what can be cancelled, and cancels by job, album or all`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"view":"queue","total":2,"cancelable":1,"paused":false,"items":[
                {"id":"h1","kind":"track_download","title":"Song","status":"pending","jobId":"j 1","canControl":true,"inQueue":true},
                {"id":"g1","kind":"album_download","title":"Album","status":"processing","jobId":null,"libraryAlbumId":"42","inQueue":true}]}""",
            ),
        )
        val api = AurralApi(http, base())
        val page = api.activity()
        assertEquals(1, page.cancelable)
        assertEquals("j 1", page.items[0].jobId)
        assertTrue(page.items[0].canControl)
        assertEquals("42", page.items[1].libraryAlbumId)

        repeat(3) { server.enqueue(MockResponse(body = """{"cancelled":1}""")) }
        server.takeRequest()
        api.cancelJob("j 1")
        api.cancelAlbum("42")
        api.cancelAllDownloads()
        listOf("/playlists/jobs/j%201/cancel", "/library/albums/42/cancel", "/playlists/jobs/cancel").forEach { path ->
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertTrue(request.url.encodedPath, request.url.encodedPath.endsWith(path))
        }
    }

    @Test fun `playlist changes go to the playlist routes`() = runTest {
        val api = AurralApi(http, base())
        server.enqueue(MockResponse(body = """{"success":true,"playlistId":"p 1","queued":true}"""))
        val track = Track("lib:7", "Song", "Artist", libraryTrackId = "7", libraryAlbumId = "3")
        assertEquals("p 1", api.createPlaylist(" Mine ", listOf(track)))
        val created = server.takeRequest()
        assertEquals("/api/playlists/static-playlists", created.url.encodedPath)
        assertEquals(
            """{"name":"Mine","tracks":[{"trackName":"Song","artistName":"Artist","libraryTrackId":"7","libraryAlbumId":"3"}]}""",
            created.body!!.utf8(),
        )
        repeat(6) { server.enqueue(MockResponse(body = "{}")) }
        api.addToPlaylist("p 1", listOf(track))
        api.removeFromPlaylist("p 1", "j")
        api.reorderPlaylist("p 1", listOf("b", "a"))
        api.renamePlaylist("p 1", "New")
        api.deletePlaylist("p 1")
        api.retryJob("j")
        val root = "/api/playlists/static-playlists/p%201"
        listOf("POST $root/tracks", "DELETE $root/tracks/j", "PUT $root/track-order", "PUT $root", "DELETE $root", "POST /api/playlists/jobs/j/retry")
            .forEach { expected -> server.takeRequest().let { assertEquals(expected, "${it.method} ${it.url.encodedPath}") } }
    }

    @Test fun `only the owner or an admin manages a playlist`() {
        val playlist = StaticPlaylist("p", ownerUserId = 1, importSource = ImportSource("spotify", syncEnabled = true))
        assertTrue(playlist.isSynced)
        assertTrue(playlist.isManagedBy(User(id = 1)))
        assertTrue(playlist.isManagedBy(User(id = 2, role = "admin")))
        assertEquals(false, playlist.isManagedBy(User(id = 2)))
    }

    @Test fun `library reads send the contract's required parameters`() = runTest {
        server.enqueue(MockResponse(body = """{"kind":"albums","page":1,"total":0,"hasMore":false}"""))
        AurralApi(http, base()).library("albums", sort = "newest", direction = "asc", favorite = true, pageSize = 500)
        val url = server.takeRequest().url
        assertEquals("albums", url.queryParameter("kind"))
        assertEquals("100", url.queryParameter("pageSize"))
        assertEquals("true", url.queryParameter("favorite"))
        assertEquals("all", url.queryParameter("source"))
    }

    @Test fun `proxy headers and token stay off a redirect to another host`() {
        session = Session(base(), "secret", headers = mapOf("CF-Access-Client-Id" to "id"))
        server.enqueue(MockResponse(code = 302, headers = okhttp3.Headers.headersOf("Location", other.url("/clip.mp3").toString())))
        other.enqueue(MockResponse(body = "ok"))
        http.newCall(Request.Builder().url(server.url("/api/playlists/stream/1")).build()).execute().close()
        val first = server.takeRequest()
        assertEquals("id", first.headers["CF-Access-Client-Id"])
        assertEquals("Bearer secret", first.headers["Authorization"])
        val second = other.takeRequest()
        assertNull(second.headers["CF-Access-Client-Id"])
        assertNull(second.headers["Authorization"])
    }

    @Test fun `passwords, codes and tokens don't follow a redirect`() = runTest {
        val api = AurralApi(http, base())
        val sends = listOf<suspend () -> Any?>(
            { api.login("sam", "hunter2") },
            { api.pair("123456") },
            { api.changePassword("old", "new") },
            { api.linkScrobbler("listenbrainz", "t") },
        )
        for (send in sends) for (code in listOf(302, 307, 308)) {
            server.enqueue(MockResponse(code = code, headers = okhttp3.Headers.headersOf("Location", other.url("/api/auth/login").toString())))
            try {
                send()
                fail("expected an error")
            } catch (e: ApiException) {
                assertEquals(code, e.status)
                assertTrue(e.message, e.message.contains("another address"))
            }
        }
        assertEquals(sends.size * 3, server.requestCount)
        assertEquals(0, other.requestCount)
    }

    @Test fun `sign-in still works, with proxy headers for the server itself`() = runTest {
        server.enqueue(MockResponse(body = """{"token":"t","user":{"id":1,"username":"sam"}}"""))
        val login = AurralApi(http.withProxyHeaders(listOf(base()), mapOf("CF-Access" to "id")), base()).login("sam", "hunter2")
        assertEquals("t", login.token)
        val request = server.takeRequest()
        assertEquals("id", request.headers["CF-Access"])
        assertEquals("""{"username":"sam","password":"hunter2"}""", request.body!!.utf8())
    }

    @Test fun `probing keeps proxy headers from another port of the same host`() = runTest {
        server.enqueue(MockResponse(code = 307, headers = okhttp3.Headers.headersOf("Location", other.url("/api/health/bootstrap").toString())))
        other.enqueue(MockResponse(body = """{"status":"ok","authRequired":true,"api":{"version":2}}"""))
        AurralApi.probe(http, base(), mapOf("CF-Access" to "id"))
        assertEquals("id", server.takeRequest().headers["CF-Access"])
        assertNull(other.takeRequest().headers["CF-Access"])
    }

    @Test fun `proxy headers follow a standard http server to https, and nothing else`() {
        fun takes(server: String, url: String) = takesProxyHeaders(server, url.toHttpUrl())
        assertTrue(takes("http://nas.lan/aurral", "http://nas.lan/api/x"))
        assertTrue(takes("http://nas.lan", "https://nas.lan/api/x"))
        assertFalse(takes("https://nas.lan", "http://nas.lan/api/x"))
        assertFalse(takes("http://nas.lan:3001", "https://nas.lan/api/x"))
        assertFalse(takes("https://nas.lan", "https://nas.lan:8443/api/x"))
        assertFalse(takes("https://nas.lan", "https://evil.example/api/x"))
    }

    @Test fun `loudness comes from a HEAD request's header`() = runTest {
        server.enqueue(MockResponse(headers = okhttp3.Headers.headersOf("X-Aurral-Loudness", "-9.5")))
        assertEquals(-9.5, AurralApi(http, base()).streamLoudness("/library/stream/1/2")!!, 0.001)
        val request = server.takeRequest()
        assertEquals("HEAD", request.method)
        assertEquals("/api/library/stream/1/2", request.url.encodedPath)
        server.enqueue(MockResponse(code = 404))
        assertNull(AurralApi(http, base()).streamLoudness("/library/stream/1/3"))
    }

    @Test fun `a blank listening-history value clears that service`() = runTest {
        server.enqueue(MockResponse(body = """{"listenbrainz":null,"koito":null}"""))
        AurralApi(http, base()).updateListeningHistory(mapOf("listenbrainz" to "  "))
        val body = server.takeRequest().body!!.utf8()
        assertEquals("""{"listenbrainz":null}""", body)
    }

    @Test fun `new releases are read whether or not songs of them are in the Library`() = runTest {
        server.enqueue(MockResponse(body = """[
            {"id":"g1","artistId":"3915","artistName":"One","artistMbid":"m1","releaseGroupMbid":"g1","albumName":"New","title":"New","releaseDate":"2026-12-18","coverUrl":"https://x/1.jpg","albumType":"Album","secondaryTypes":[],"available":false},
            {"id":"g2","artistName":"Two","artistMbid":null,"releaseGroupMbid":"g2","title":"Half here","releaseDate":"2026-12-04","coverUrl":null,"albumType":null,"available":true,"libraryAlbumId":77}]"""))
        val (new, here) = AurralApi(http, base()).newReleases()
        assertEquals("/api/library/recent-releases", server.takeRequest().url.encodedPath)
        assertEquals(NewRelease("g1", "New", "One", "m1", "2026-12-18", "https://x/1.jpg", "Album", null), new)
        assertEquals("77", here.libraryAlbumId)
    }

    @Test fun `a stored layout is completed like the server does`() {
        val layout = normalizeDiscoverLayout(
            listOf(DiscoverLayoutEntry("globalTop", false), DiscoverLayoutEntry("globalTop", true), DiscoverLayoutEntry("removed", true)),
        )
        assertEquals(DISCOVER_SECTION_IDS.size, layout.size)
        assertEquals(DiscoverLayoutEntry("globalTop", false), layout.first())
        assertTrue(layout.drop(1).all { it.enabled })
        assertEquals(DISCOVER_SECTION_IDS, normalizeDiscoverLayout(null).map { it.id })
    }

    @Test fun `a Library shuffle is drawn by the server, each page leaving out the ones before`() = runTest {
        fun page(ids: IntRange, more: Boolean) = MockResponse(
            body = ids.joinToString(",", """{"tracks":[""", """],"hasMore":$more}""") { """{"id":"$it","libraryTrackId":$it}""" },
        )
        server.enqueue(page(1..100, true))
        server.enqueue(page(101..130, false))
        val drawn = AurralApi(http, base()).randomLibraryTracks(LibrarySource(genre = "jazz"))
        assertEquals((1..130).map { "$it" }, drawn.map { it.id })
        val first = server.takeRequest()
        assertEquals("/api/library/tracks/queue", first.url.encodedPath)
        val asked = first.body!!.utf8()
        assertTrue(asked, asked.contains("\"shuffle\":true") && asked.contains("\"genre\":\"jazz\"") && !asked.contains("exclude"))
        assertTrue(server.takeRequest().body!!.utf8().contains("\"exclude\":[\"1\",\"2\","))
    }

    @Test fun `a play says which Library album it is from, however the song was found`() = runTest {
        val api = AurralApi(http, base())
        suspend fun reported(track: Track): String? {
            server.enqueue(MockResponse(body = "{}"))
            api.recordPlay(track, 1, "google-tv")
            return Regex(""""albumId":"?([^",}]+)""").find(server.takeRequest().body!!.utf8())?.groupValues?.get(1)
        }
        val song = Track("lib:9", "Song", "Artist")
        assertEquals("4", reported(song.copy(libraryAlbumId = "4", streamPath = "/library/stream/4/9")))
        assertEquals("4", reported(song.copy(streamPath = "/library/stream/4/9")))
        assertEquals("null", reported(song.copy(streamPath = "/playlists/stream/5")))
    }

    @Test fun `songs of an artist without an MBID come album by album from the Library`() = runTest {
        fun song(id: Int, album: Int, number: Int) =
            """{"id":$id,"title":"Song $id","artistName":"A","available":true,"albums":[{"albumId":$album,"discNumber":1,"trackNumber":$number}],"files":[{"id":$id,"available":true}]}"""
        server.enqueue(MockResponse(body = """{"kind":"albums","hasMore":false,"albums":[{"id":7,"title":"New"},{"id":3,"title":"Old"}]}"""))
        server.enqueue(MockResponse(body = """{"kind":"tracks","hasMore":true,"tracks":[${song(1, 3, 2)},${song(2, 7, 1)}]}"""))
        server.enqueue(MockResponse(body = """{"kind":"tracks","hasMore":false,"tracks":[${song(3, 3, 1)}]}"""))
        val songs = AurralApi(http, base()).artistSongs(mbid = null, libraryId = "5")
        assertEquals(listOf("Song 2", "Song 3", "Song 1"), songs.map { it.title })
        assertEquals(listOf("New", "Old", "Old"), songs.map { it.album })
        repeat(3) { assertEquals("5", server.takeRequest().url.queryParameter("artistId")) }
    }

    @Test fun `songs of an artist with an MBID come from the server's own list`() = runTest {
        server.enqueue(MockResponse(body = """{"tracks":[{"id":"1","title":"Song","streamPath":"/library/stream/1/1"}]}"""))
        val songs = AurralApi(http, base()).artistSongs(mbid = "f27ec8db-af05-4f36-916e-3d57f91ecf5e", libraryId = "5")
        assertEquals(listOf("Song"), songs.map { it.title })
        assertEquals("/api/library/artists/f27ec8db-af05-4f36-916e-3d57f91ecf5e/queue", server.takeRequest().url.encodedPath)
    }
}
