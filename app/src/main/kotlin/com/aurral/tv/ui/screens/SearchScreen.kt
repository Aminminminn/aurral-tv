package com.aurral.tv.ui.screens

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import com.aurral.tv.core.BrowseCategory
import com.aurral.tv.core.CatalogAlbum
import com.aurral.tv.core.CatalogArtist
import com.aurral.tv.core.CatalogSearch
import com.aurral.tv.core.Genre
import com.aurral.tv.core.LibrarySearch
import com.aurral.tv.core.LibrarySearchAlbum
import com.aurral.tv.core.LibrarySearchArtist
import com.aurral.tv.core.LibrarySearchPlaylist
import com.aurral.tv.core.Track
import com.aurral.tv.core.VoiceRequest
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a search found, sorted into what the screen shows. */
private data class Results(
    val query: String,
    val libraryTracks: List<Track>,
    val ownedArtists: List<LibrarySearchArtist>,
    val ownedAlbums: List<LibrarySearchAlbum>,
    val playlists: List<LibrarySearchPlaylist>,
    val newArtists: List<CatalogArtist>,
    val newAlbums: List<CatalogAlbum>,
    val newTracks: List<Track>,
    val best: Best?,
    /** False while only the Library has answered. */
    val complete: Boolean,
    val catalogFailed: Boolean,
    val catalogUnavailable: Boolean,
    val error: String?,
) {
    val isEmpty: Boolean
        get() = libraryTracks.isEmpty() && ownedArtists.isEmpty() && ownedAlbums.isEmpty() && playlists.isEmpty() &&
            newArtists.isEmpty() && newAlbums.isEmpty() && newTracks.isEmpty()
}

/** What in the Library is most like what was typed. */
private sealed interface Best {
    data class OfArtist(val artist: LibrarySearchArtist) : Best
    data class OfAlbum(val album: LibrarySearchAlbum) : Best
    data class OfSong(val track: Track) : Best
    data class OfPlaylist(val playlist: LibrarySearchPlaylist) : Best
}

/** The name that is the query, else one that starts with it, else one with a word that does; an artist before an album before a song. */
private fun bestMatch(query: String, artists: List<LibrarySearchArtist>, albums: List<LibrarySearchAlbum>, songs: List<Track>, playlists: List<LibrarySearchPlaylist>): Best? {
    val asked = plain(query)
    if (asked.isEmpty()) return null
    fun score(name: String): Int = plain(name).let {
        when {
            it == asked -> 0
            it.startsWith(asked) -> 1
            it.contains(" $asked") -> 2
            it.contains(asked) -> 3
            else -> 9
        }
    }
    val all = artists.map { Best.OfArtist(it) to score(it.name) } + albums.map { Best.OfAlbum(it) to score(it.title) } +
        songs.map { Best.OfSong(it) to score(it.title) } + playlists.map { Best.OfPlaylist(it) to score(it.name) }
    return all.filter { it.second < 9 }.minByOrNull { it.second }?.first
}

/** Without case or accents, as the server compares names. */
private fun plain(text: String) = java.text.Normalizer.normalize(text.trim().lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

/** Sorts the answers off the main thread, once, so drawing the screen only reads them. */
private suspend fun resultsOf(query: String, library: LibrarySearch?, catalog: CatalogSearch?, complete: Boolean, error: String? = null): Results =
    withContext(Dispatchers.Default) {
        val found = catalog?.takeIf { it.status != "unavailable" }
        val ownedArtists = library?.artists.orEmpty()
        val ownedNames = ownedArtists.mapTo(HashSet()) { it.name.lowercase() }
        val songs = library?.tracks.orEmpty().map { it.toTrack() }
        Results(
            query = query,
            best = bestMatch(query, ownedArtists, library?.albums.orEmpty(), songs, library?.playlists.orEmpty()),
            libraryTracks = songs,
            ownedArtists = ownedArtists,
            ownedAlbums = library?.albums.orEmpty(),
            playlists = library?.playlists.orEmpty(),
            newArtists = found?.artists.orEmpty().filter { !it.inLibrary && it.name.lowercase() !in ownedNames },
            newAlbums = found?.albums.orEmpty().filter { !it.inLibrary && it.id != null },
            newTracks = found?.tracks.orEmpty().filter { !it.inLibrary }.map { it.toTrack() },
            complete = complete,
            catalogFailed = catalog == null,
            catalogUnavailable = catalog?.status == "unavailable",
            error = error,
        )
    }

@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val api = LocalApi.current
    val nav = LocalNavigator.current
    val actions = rememberActions()
    // Read only by the field, so typing doesn't redraw the results.
    val text = rememberSaveable { mutableStateOf("") }
    fun cacheKey(query: String) = "${api.serverUrl}|search|$query"
    // Coming back from an album shows the results at once while they refresh.
    var results by remember { mutableStateOf(app.cache.get<Results>(cacheKey(text.value.trim()))?.first) }
    var searching by remember { mutableStateOf(false) }

    // The Library is searched on every character. The wider catalog, which asks
    // a service on the internet, waits for a moment's pause.
    LaunchedEffect(api) {
        val scope = this
        var typed = 0
        var shown = 0 // Which character's results are on screen, so a slow older answer can't replace a newer one.
        var lastCatalog: CatalogSearch? = null
        val running = ArrayDeque<Job>()
        snapshotFlow { text.value.trim() }.collectLatest { q ->
            val turn = ++typed
            if (q.isEmpty()) {
                shown = turn
                lastCatalog = null
                results = null
                searching = false
                return@collectLatest
            }
            app.cache.get<Results>(cacheKey(q))?.let {
                shown = turn
                results = it.first
            }
            searching = true
            // Started outside this block, which the next character cancels: typing
            // faster than the server answers still shows results along the way.
            val library = scope.async { runCatching { api.searchLibrary(q) } }
            running.addLast(library)
            while (running.size > 3) running.removeFirst().cancel()
            scope.launch {
                val lib = library.await().getOrNull() ?: return@launch
                // The last catalog results stay until the new ones come, so the page doesn't jump at each character.
                val partial = resultsOf(q, lib, lastCatalog.takeIf { q.length > 1 }, complete = false)
                if (turn > shown) {
                    shown = turn
                    results = partial
                }
            }
            if (q.length > 1) {
                delay(300)
                val catalog = runCatching { api.searchCatalog(q) }.getOrNull()
                val lib = library.await()
                val all = resultsOf(q, lib.getOrNull(), catalog, complete = true, error = lib.exceptionOrNull()?.friendly())
                if (all.error == null && !all.catalogFailed) app.cache.put(cacheKey(q), all)
                lastCatalog = catalog
                shown = turn
                results = all
            } else {
                library.await()
            }
            searching = false
        }
    }
    // "Play …" plays it; anything else is searched for.
    val speak = rememberVoiceInput { said ->
        val request = VoiceRequest.parse(said)
        if (request != null) app.voiceRequest.value = request else text.value = said
    }
    // A spoken request that matched nothing is searched for instead.
    LaunchedEffect(Unit) {
        app.searchFor.filterNotNull().collect {
            text.value = it
            app.searchFor.value = null
        }
    }

    val genres = query("library/genres", staleMs = 10 * 60_000) { api -> api.library("genres", pageSize = 100).genres.sortedByDescending { it.tracks } }
    val shelf = query("browse/shelf", staleMs = 10 * 60_000) { it.browseShelf() }

    val r = results
    val state = rememberLazyListState()
    // Another search starts at the top of its results.
    LaunchedEffect(r?.query) { state.scrollToItem(0) }
    // The keyboard's Search key goes on to the first result, once there is one.
    var submitted by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(submitted, r) {
        if (!submitted || r == null || r.isEmpty || r.query != text.value.trim()) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        focusManager.moveFocus(FocusDirection.Down)
        submitted = false
    }
    PinnedScrolling(SectionTop) {
        LazyColumn(
            Modifier.padding(top = BarBottom).fillMaxSize().fadeTop(20.dp) { state.canScrollBackward },
            state = state,
            contentPadding = PaddingValues(bottom = 60.dp),
        ) {
            item("field") {
                Row(Modifier.height(SectionTop).padding(start = ScreenPadding, top = 40.dp, bottom = 23.dp).width(866.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (speak != null) {
                        RoundButton(Icons.Mic, "Search by voice", speak::press, container = Color.White, tint = Color.Black, focusKey = "search:mic")
                        Spacer(Modifier.width(12.dp))
                    }
                    TextInput(
                        value = if (speak?.listening == true) speak.heard else text.value,
                        onValueChange = { text.value = it; submitted = false },
                        onSubmit = { submitted = true },
                        placeholder = if (speak?.listening == true) "Listening… say a song, album or artist, or “play” and its name" else "What do you want to listen to?",
                        imeAction = ImeAction.Search,
                        leading = Icons.Search,
                        keyboardOnFocus = false,
                        focusKey = "search:field",
                        primary = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            when {
                r == null && !searching -> browseAll(genres.data.orEmpty(), shelf.data?.categories.orEmpty())
                r == null || (!r.complete && r.isEmpty) -> item("loading") { Loading(Modifier.height(200.dp), "Searching…", holdFocus = false) }
                r.error != null && r.catalogFailed -> item("error") { EmptyView("Search didn't work", r.error) }
                r.isEmpty -> item("none") { EmptyView("Nothing found for “${r.query}”", "Check the spelling, or try fewer words.") }
                else -> found(r, actions, nav)
            }
            if (r?.catalogUnavailable == true) {
                item("offline") {
                    Text(
                        "Aurral's metadata service is unreachable, so only your Library was searched.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AurralColors.Subtle,
                        modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

/** Where a section in focus stops, under the search field as it stands at the top, and the height of its heading. */
private val SectionTop = 103.dp
private val Heading = 41.dp

@Composable
private fun SectionHeading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.height(Heading).padding(start = ScreenPadding, top = 0.dp))

/** Before anything is typed: the Library's genres, then Aurral's moods and charts, as colored tiles, four to a row. */
private fun LazyListScope.browseAll(genres: List<Genre>, categories: List<BrowseCategory>) {
    val tiles = genres.take(12).map { BrowseTile(it.name, null, Route.Genre(it.name), genre = true) } +
        categories.filter { it.playlists.isNotEmpty() }.map { category ->
            BrowseTile(category.name, category.playlists.firstNotNullOfOrNull { it.artworkUrl }, Route.Category(category.id, category.name))
        }
    if (tiles.isEmpty()) {
        item("hint") { EmptyView("Search Aurral", "Your Library first, then everything Aurral can find for you.") }
        return
    }
    itemsIndexed(tiles.chunked(4), key = { index, _ -> "tiles:$index" }, contentType = { _, _ -> "tiles" }) { index, row ->
        Column {
            if (index == 0) SectionHeading("Browse all")
            // Every row stops where the first does, under the heading.
            Row(Modifier.wholeSection(above = Heading).padding(start = 56.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { Tile(it) }
            }
        }
    }
}

private class BrowseTile(val name: String, val artwork: String?, val route: Route, val genre: Boolean = false)

private val TileColors = listOf(0xFFE8115B, 0xFF006450, 0xFF1E3264, 0xFF8D67AB, 0xFFB95D07, 0xFF608108, 0xFF8C1932, 0xFF477D95, 0xFF148A08, 0xFF0D73EC, 0xFFDC148C, 0xFF777777).map { Color(it) }

@Composable
private fun Tile(tile: BrowseTile) {
    val nav = LocalNavigator.current
    val shape = RoundedCornerShape(4.dp)
    // A genre of the Library has no picture of its own, so it borrows its newest album's.
    val artwork = if (!tile.genre) tile.artwork else query("genre/cover/${tile.name}", staleMs = 60 * 60_000) { api ->
        api.library("albums", pageSize = 6, sort = "newest", direction = "asc", genre = tile.name).albums.firstNotNullOfOrNull { it.coverUrl }.orEmpty()
    }.data?.ifEmpty { null }
    Pressable({ nav.push(tile.route) }, Modifier.size(201.dp, 104.dp), focusKey = if (tile.genre) "genre:${tile.name}" else "tile:${tile.name}") { focused ->
        // The same name always has the same color.
        val color = TileColors[Math.floorMod(tile.name.lowercase().hashCode(), TileColors.size)]
        Box(Modifier.fillMaxSize().focusRing(focused, 4.dp).clip(shape).background(color)) {
            if (artwork != null) {
                Artwork(artwork, Modifier.align(Alignment.BottomEnd).offset(12.dp, 8.dp).size(72.dp).graphicsLayer { rotationZ = 25f }, sizeHint = 72.dp, placeholder = Icons.Playlists)
            }
            Column(Modifier.padding(start = 9.dp, top = 9.dp).width(130.dp)) {
                Text(tile.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (tile.genre) Text("In your Library", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun LazyListScope.found(r: Results, actions: Actions, nav: com.aurral.tv.ui.nav.Navigator) {
    if (r.best != null) item("best", "best") { BestMatch(r.best, r.libraryTracks) }
    songs("Songs", "search:song", r.libraryTracks.take(5), onPlay = { actions.play(r.libraryTracks, it) }, onMore = { actions.trackMenu(r.libraryTracks[it], r.libraryTracks, it) }, actions)
    if (r.ownedArtists.isNotEmpty() || r.newArtists.isNotEmpty()) {
        item("artists", "shelf") {
            Shelf("Artists") {
                items(r.ownedArtists, key = { "own:${it.id}:${it.libraryId}" }) { artist ->
                    MediaCard(artist.name, "In your Library", artist.image, { nav.push(artist.route()) }, round = true, focusKey = "search:artist:${artist.id}")
                }
                items(r.newArtists, key = { "cat:${it.id}" }) { artist ->
                    CatalogArtistCard(artist.id, artist.name, artist.image, artist.disambiguation, "search:catartist:${artist.id}")
                }
            }
        }
    }
    if (r.ownedAlbums.isNotEmpty() || r.newAlbums.isNotEmpty()) {
        item("albums", "shelf") {
            Shelf("Albums") {
                items(r.ownedAlbums, key = { "own:${it.libraryId}" }) { album ->
                    MediaCard(
                        album.title, album.artistName, album.coverUrl, { nav.push(album.route()) },
                        onLongClick = {
                            actions.collectionMenu(album.title, load = { api -> api.albumTracks(album.libraryId).map { it.toTrack(albumId = album.libraryId) } })
                        },
                        focusKey = "search:album:${album.libraryId}",
                    )
                }
                items(r.newAlbums, key = { "cat:${it.id}" }) { album ->
                    val mbid = album.id!!
                    MediaCard(
                        album.title,
                        facts("Not in Library", album.artistName),
                        album.coverUrl ?: releaseGroupCoverPath(mbid, album.artistName, album.title),
                        { nav.push(Route.Album(releaseGroupMbid = mbid, title = album.title, artist = album.artistName, artistMbid = album.artistMbid)) },
                        focusKey = "search:catalbum:$mbid",
                    )
                }
            }
        }
    }
    if (r.playlists.isNotEmpty()) {
        item("playlists", "shelf") {
            Shelf("Playlists") {
                items(r.playlists, key = { it.id }) { playlist ->
                    MediaCard(
                        playlist.name, playlist.trackCount?.let { songCount(it) }, playlist.artwork(), { nav.push(playlist.route()) },
                        placeholder = Icons.Playlists, focusKey = "search:playlist:${playlist.id}",
                    )
                }
            }
        }
    }
    val more = r.newTracks.take(5)
    songs("More songs", "search:catsong", more, onPlay = { actions.trackMenu(more[it]) }, onMore = { actions.trackMenu(more[it]) }, actions, "Not in Library")
}

private fun LibrarySearchArtist.route() = Route.Artist(libraryId = libraryId.ifBlank { null }, mbid = id.takeIf { hasMbid }, name = name)
private fun LibrarySearchAlbum.route() = Route.Album(albumId = libraryId, title = title, artist = artistName)
private fun LibrarySearchPlaylist.route() = Route.Playlist(id, name, isFlow = sourceFlowId != null)
private fun LibrarySearchPlaylist.artwork() = "/api/playlists/artwork/$id"

private fun LazyListScope.songs(title: String, keyPrefix: String, tracks: List<Track>, onPlay: (Int) -> Unit, onMore: (Int) -> Unit, actions: Actions, status: String? = null) {
    itemsIndexed(tracks, key = { _, track -> "$keyPrefix:${track.key}" }, contentType = { index, _ -> if (index == 0) "song-first" else "song" }) { index, track ->
        Column {
            if (index == 0) SectionHeading(title)
            Box(Modifier.wholeSection(above = Heading).padding(start = ScreenPadding, bottom = if (index == tracks.lastIndex) 24.dp else 12.dp).width(854.dp)) {
                TrackRow(
                    track, onClick = { onPlay(index) }, onMore = { onMore(index) }, onSave = { actions.toggleFavorite(track.favoriteId, track.title) },
                    showAlbum = true, focusKey = "$keyPrefix:${track.key}", status = status,
                )
            }
        }
    }
}

@Composable
private fun BestMatch(best: Best, songs: List<Track>) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    val round = best is Best.OfArtist
    val (title, about, artwork) = when (best) {
        is Best.OfArtist -> Triple(best.artist.name, "Artist", best.artist.image)
        is Best.OfAlbum -> Triple(best.album.title, facts("Album", best.album.artistName), best.album.coverUrl)
        is Best.OfSong -> Triple(best.track.title, facts("Song", best.track.artist), best.track.artworkUrl)
        is Best.OfPlaylist -> Triple(best.playlist.name, "Playlist", best.playlist.artwork())
    }
    Column(Modifier.wholeSection().padding(bottom = 24.dp)) {
        SectionHeading("Best match")
        Pressable(
            {
                when (best) {
                    is Best.OfArtist -> nav.push(best.artist.route())
                    is Best.OfAlbum -> nav.push(best.album.route())
                    is Best.OfSong -> actions.play(songs, songs.indexOf(best.track).coerceAtLeast(0))
                    is Best.OfPlaylist -> nav.push(best.playlist.route())
                }
            },
            Modifier.padding(start = ScreenPadding).size(418.dp, 84.dp),
            onLongClick = if (best is Best.OfSong) ({ actions.trackMenu(best.track) }) else null,
            focusKey = "search:best",
        ) { focused ->
            Row(Modifier.fillMaxSize().focusRing(focused, 4.dp).clip(RoundedCornerShape(4.dp)).background(AurralColors.Surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(artwork, Modifier.size(64.dp), sizeHint = 64.dp, placeholder = if (round) Icons.Person else Icons.Album, shape = if (round) CircleShape else androidx.compose.ui.graphics.RectangleShape)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(about, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
