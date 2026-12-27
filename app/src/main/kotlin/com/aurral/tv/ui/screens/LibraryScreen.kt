package com.aurral.tv.ui.screens

import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.Alphabet
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Track
import com.aurral.tv.core.toTracks
import com.aurral.tv.data.AppStore
import com.aurral.tv.data.LibraryFilter
import com.aurral.tv.data.PageResult
import com.aurral.tv.data.Paged
import com.aurral.tv.data.paged
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.launch

private data class Sort(val label: String, val sort: String, val direction: String = "asc")

// For date and play-count sorts the server puts the latest or most first
// when the direction is "asc".
private val sorts = listOf(
    Sort("Name A–Z", "name"),
    Sort("Name Z–A", "name", "desc"),
    Sort("Artist A–Z", "artist"),
    Sort("Artist Z–A", "artist", "desc"),
    Sort("Recently added", "newest"),
    Sort("Recently played", "played"),
    Sort("Most played", "plays"),
    Sort("Newest release", "released"),
)

// Artists can't be sorted by artist.
private val artistSorts = sorts.filter { it.sort != "artist" }

private data class Status(val label: String, val value: String?)

private val statuses = listOf(
    Status("Any status", null),
    Status("Monitored", "monitored"),
    Status("Not monitored", "unmonitored"),
    Status("Missing tracks", "missing"),
)

/** What a Library list shows: favorites only or all, a status, and an order. */
private data class ListFilter(val favorites: Boolean, val status: Status, val sort: Sort) {
    val key get() = "${if (favorites) "fav" else "all"}/${status.value.orEmpty()}/${sort.sort}/${sort.direction}"
    val isDefault get() = !favorites && status.value == null
    val source get() = LibrarySource(favorite = favorites, status = status.value)
}

/** The filter and sort picked on one tab, kept while the app runs. */
private class FilterState(val noun: String, val sortChoices: List<Sort>, private val store: AppStore) {
    private val saved = store.libraryFilter(noun)
    var favorites by mutableStateOf(saved.favorites)
        private set
    var status by mutableIntStateOf(statuses.indexOfFirst { it.value == saved.status }.coerceAtLeast(0))
        private set
    var sort by mutableIntStateOf(
        sortChoices.indexOfFirst { it.sort == saved.sort && it.direction == saved.direction }.coerceAtLeast(0),
    )
        private set
    val filter get() = ListFilter(favorites, statuses[status], sortChoices[sort])

    fun update(favorites: Boolean = this.favorites, status: Int = this.status, sort: Int = this.sort) {
        this.favorites = favorites
        this.status = status
        this.sort = sort
        val chosen = sortChoices[sort]
        store.saveLibraryFilter(noun, LibraryFilter(favorites, statuses[status].value, chosen.sort, chosen.direction))
    }
}

/** Where a grid's focused row stops, under the top bar, and the first row's place with chips above it. */
private val GridPin = 86.dp

/** Seven covers to a row, on every page that is a grid. */
@Composable
private fun CoverGrid(state: LazyGridState, content: LazyGridScope.() -> Unit) {
    PinnedScrolling(GridPin) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            state = state,
            modifier = Modifier.padding(top = BarBottom).fillMaxSize().fadeTop(20.dp) { state.canScrollBackward },
            contentPadding = PaddingValues(start = 52.dp, end = 46.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(CardGap),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            content = content,
        )
    }
}

/** Something as wide as the grid. */
fun LazyGridScope.wide(key: String, content: @Composable LazyGridItemScope.() -> Unit) = item(key, span = { GridItemSpan(maxLineSpan) }, contentType = "wide", content = content)

/** What is above the first row of a grid, in the height that puts that row at [GridPin]. */
@Composable
private fun AboveGrid(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.height(GridPin - 20.dp).padding(top = 14.dp).fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
    content = content,
)

/** A page with a title over a grid of covers. */
@Composable
fun GridPage(title: String, content: LazyGridScope.() -> Unit) = CoverGrid(rememberLazyGridState()) {
    wide("title") { AboveGrid { ScreenTitle(title) } }
    content()
}

private enum class LibraryTab(val label: String) { All("All"), Playlists("Playlists"), Artists("Artists"), Albums("Albums"), Songs("Songs") }

/** Everything the listener has: a row of chips picks what kind, over a grid of covers or a list of songs. */
@Composable
fun LibraryScreen() {
    val actions = rememberActions()
    // Playlists shows only to accounts allowed to open them.
    val canOpenPlaylists = LocalSession.current.user?.canOpenPlaylists != false
    var tab by rememberSaveable { mutableStateOf(LibraryTab.All) }
    // Each tab's filter and order are kept between launches.
    val store = LocalApp.current.store
    val albums = remember { FilterState("albums", sorts, store) }
    val artists = remember { FilterState("artists", artistSorts, store) }
    val songs = remember { FilterState("songs", sorts, store) }
    val grid = key(tab) { rememberLazyGridState() }
    val list = rememberLazyListState()
    val scrolled = {
        val (first, by) = if (tab == LibraryTab.Songs) list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        else grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
        if (first > 0) FAR else by
    }
    val room: @Composable () -> Unit = { Spacer(Modifier.height(GridPin - 20.dp)) }
    val below = remember { FocusRequester() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.focusRequester(below).focusGroup()) { when (tab) {
            LibraryTab.All -> Everything(grid, canOpenPlaylists, room)
            LibraryTab.Playlists -> PlaylistGrid(grid, room)
            LibraryTab.Artists -> ArtistGrid(grid, artists.filter, room)
            LibraryTab.Albums -> AlbumGrid(grid, albums.filter, above = room)
            LibraryTab.Songs -> SongList(list, songs.filter, room)
        } }
        // The chips scroll away with the list but aren't in it: a new tab is a
        // new list, and the chip just pressed would lose focus with the old one.
        Box(
            Modifier.padding(top = BarBottom, start = 52.dp, end = 46.dp).fillMaxWidth().height(GridPin - 20.dp)
                .drawWithContent { clipRect(left = -size.width, right = size.width * 2, bottom = size.height * 2) { this@drawWithContent.drawContent() } }
                .offset { IntOffset(0, -scrolled()) }
                // The list starts higher than the chips do, so Down wouldn't find it by itself.
                .focusProperties { down = below },
        ) {
            AboveGrid {
                for (choice in LibraryTab.entries) {
                    if (choice == LibraryTab.Playlists && !canOpenPlaylists) continue
                    Chip(choice.label, tab == choice, { tab = choice }, focusKey = "tab:${choice.label}", primary = tab == choice)
                }
                Spacer(Modifier.weight(1f))
                if (tab == LibraryTab.Songs) {
                    val from = if (songs.filter.favorites) FAVORITES else "Your Library"
                    RoundButton(Icons.Shuffle, "Shuffle", { shuffleLibrary(actions, songs.filter.source, from) }, size = 32.dp, iconSize = 14.dp, container = AurralColors.SurfaceHigh, focusKey = "songs:shuffle")
                }
                when (tab) {
                    LibraryTab.Artists -> artists
                    LibraryTab.Albums -> albums
                    LibraryTab.Songs -> songs
                    else -> null
                }?.let { FilterChips(it) }
            }
        }
    }
}

/** Further than the chips are tall, for when their place is scrolled away. */
private const val FAR = 10_000

/** What to show and in which order, each opening a menu. */
@Composable
private fun FilterChips(state: FilterState) {
    val menu = LocalMenu.current
    val all = "All ${state.noun}"
    ActionButton(
        if (state.favorites) "Favorites" else if (state.status == 0) null else statuses[state.status].label,
        if (state.favorites) Icons.Favorite else Icons.Filter,
        {
            menu.show("Show", listOf(
                MenuItem(all, if (state.filter.isDefault) Icons.Check else null) { state.update(favorites = false, status = 0) },
                MenuItem("Favorites", if (state.favorites) Icons.Check else null) { state.update(favorites = true, status = 0) },
            ) + statuses.drop(1).mapIndexed { index, status ->
                MenuItem(status.label, if (index + 1 == state.status) Icons.Check else null) { state.update(favorites = false, status = index + 1) }
            })
        },
        height = 32.dp,
        focusKey = "filter:${state.noun}:show",
    )
    ActionButton(
        state.sortChoices[state.sort].label,
        Icons.Sort,
        {
            menu.show("Sort ${state.noun} by", state.sortChoices.mapIndexed { index, sort ->
                MenuItem(sort.label, if (index == state.sort) Icons.Check else null) { state.update(sort = index) }
            })
        },
        height = 32.dp,
        focusKey = "filter:${state.noun}:sort",
    )
}

/** Favorites, the listener's playlists, then their albums, the last played first. */
@Composable
private fun Everything(state: LazyGridState, canOpenPlaylists: Boolean, chips: @Composable () -> Unit) {
    val mine = query("playlists/status", staleMs = 15_000) { if (canOpenPlaylists) it.playlists() else null }
    RefreshOnPlaylistChange(mine)
    val list = paged<LibAlbum>("library/albums/everything", keyOf = { it.id }) { api, page ->
        val result = api.library("albums", page = page, pageSize = 60, sort = "played", direction = "asc")
        PageResult(result.albums, result.hasMore, result.total)
    }
    // What was played comes first, then the rest of the Library, newest first.
    val rest = paged<LibAlbum>("library/albums/everything/newest", keyOf = { it.id }) { api, page ->
        val result = api.library("albums", page = page, pageSize = 60, sort = "newest", direction = "asc")
        PageResult(result.albums, result.hasMore, result.total)
    }
    val others by remember(list, rest) {
        derivedStateOf {
            val played = list.items.mapTo(HashSet()) { it.id }
            if (list.hasMore) emptyList() else rest.items.filter { it.id !in played }
        }
    }
    LoadMoreWhenNear(if (list.hasMore) list else rest) { state.lastVisible() }
    CoverGrid(state) {
        wide("chips") { chips() }
        item("favorites", contentType = "card") { FavoritesCard("all:favorites") }
        val status = mine.data
        items(status?.flows.orEmpty().size, key = { "f:${status!!.flows[it].id}" }, contentType = { "card" }) { FlowCard(status!!.flows[it], "all:f:${status.flows[it].id}") }
        items(status?.staticPlaylists.orEmpty().size, key = { "p:${status!!.staticPlaylists[it].id}" }, contentType = { "card" }) {
            PlaylistCard(status!!.staticPlaylists[it], "all:p:${status.staticPlaylists[it].id}")
        }
        itemsIndexed(list.items, key = { _, album -> album.id }, contentType = { _, _ -> "card" }) { _, album -> AlbumCard(album, "all:${album.id}") }
        itemsIndexed(others, key = { _, album -> album.id }, contentType = { _, _ -> "card" }) { _, album -> AlbumCard(album, "all:${album.id}") }
        statusOf(if (list.hasMore) list else rest, "No albums yet")
    }
}

@Composable
private fun FavoritesCard(focusKey: String) {
    val nav = LocalNavigator.current
    MediaCard(FAVORITES, "Playlist", null, { nav.push(Route.Favorites) }, cover = Cover.Favorites, focusKey = focusKey)
}

@Composable
private fun PlaylistGrid(state: LazyGridState, chips: @Composable () -> Unit) {
    val mine = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val actions = rememberActions()
    RefreshOnPlaylistChange(mine)
    CoverGrid(state) {
        wide("chips") { chips() }
        val status = mine.data
        if (status == null) {
            wide("status") { if (mine.error != null && !mine.loading) ErrorView(mine.error!!, mine::refresh) else Loading(holdFocus = false) }
            return@CoverGrid
        }
        item("favorites") { FavoritesCard("pl:favorites") }
        item("new") {
            MediaCard("New playlist", null, null, { actions.newPlaylist() }, placeholder = Icons.Add, focusKey = "pl:new")
        }
        items(status.flows.size, key = { "f:${status.flows[it].id}" }) { FlowCard(status.flows[it], "pl:f:${status.flows[it].id}") }
        items(status.staticPlaylists.size, key = { status.staticPlaylists[it].id }) { PlaylistCard(status.staticPlaylists[it], "pl:static:${status.staticPlaylists[it].id}") }
    }
}

/** A list beside its [AlphabetStrip], and what ties the two together. */
private class Letters(val show: Boolean, val here: MutableIntState, val target: MutableIntState, val focus: FocusRequester) {
    /** For each item: notes when it has focus, and lets a jump, or Left from the strip, give it focus. */
    fun item(index: Int): Modifier = if (!show) Modifier else Modifier
        .onFocusChanged { if (it.hasFocus) { here.intValue = index; target.intValue = index } }
        .then(if (index == target.intValue) Modifier.focusRequester(focus) else Modifier)
}

/**
 * [content] with the alphabet to its right, when the list is ordered by name
 * and long enough to need it. [nameOf] gives what an item is ordered by, and
 * [scrollTo] brings one on screen.
 */
@Composable
private fun <T> WithAlphabet(
    list: Paged<T>,
    sort: Sort,
    nameOf: (T) -> String,
    scrollTo: suspend (Int) -> Unit,
    content: @Composable (Letters) -> Unit,
) {
    val app = LocalApp.current
    val scope = rememberCoroutineScope()
    val here = remember(list) { mutableIntStateOf(0) }
    val target = remember(list) { mutableIntStateOf(0) }
    val focus = remember(list) { FocusRequester() }
    var finding by remember(list) { mutableStateOf(false) }
    val descending = sort.direction == "desc"
    val show = (sort.sort == "name" || sort.sort == "artist") && (list.total ?: list.items.size) > 24
    Box(Modifier.fillMaxSize()) {
        content(remember(list, show) { Letters(show, here, target, focus) })
        if (show) {
            AlphabetStrip(
                current = list.items.getOrNull(here.intValue)?.let { Alphabet.letterOf(nameOf(it)) } ?: Alphabet.OTHER,
                descending = descending,
                finding = finding,
                list = focus,
                onJump = { letter ->
                    scope.launch {
                        finding = true
                        val index = try {
                            list.loadUntil(app.scope) { items -> Alphabet.indexOf(items.map(nameOf), letter, descending) }
                        } finally {
                            finding = false
                        }
                        if (index == null) return@launch
                        scrollTo(index)
                        target.intValue = index
                        // The item takes focus once the list has placed it.
                        repeat(10) {
                            withFrameNanos {}
                            if (runCatching { focus.requestFocus() }.getOrDefault(false)) return@launch
                        }
                    }
                },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, top = 12.dp, bottom = 27.dp),
            )
        }
    }
}

/** Loads the next page when the focus nears the end of what is loaded. */
@Composable
private fun <T> LoadMoreWhenNear(list: Paged<T>, lastVisible: () -> Int) {
    val app = LocalApp.current
    LaunchedEffect(list) {
        // Asked again once a read under way is done, as after a change in the Library: it lets this one pass by.
        snapshotFlow { !list.loading && lastVisible() >= list.items.size - 18 }.collect { near ->
            if (near) list.loadMore(app.scope)
        }
    }
}

@Composable
private fun <T> PagedState(list: Paged<T>, empty: String, content: @Composable () -> Unit) {
    when {
        list.items.isEmpty() && list.error != null -> {
            val app = LocalApp.current
            ErrorView(list.error!!, onRetry = { list.retry(app.scope) })
        }
        list.items.isEmpty() && list.loading -> Loading(holdFocus = false)
        list.isEmptyAndDone -> EmptyView(empty)
        else -> content()
    }
}

/** What a grid says in place of, or after, its covers. */
private fun LazyGridScope.statusOf(list: Paged<*>, empty: String) {
    if (list.items.isNotEmpty()) return
    wide("status") { PagedState(list, empty) {} }
}

private fun LazyGridState.lastVisible() = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0

@Composable
private fun AlbumGrid(state: LazyGridState, filter: ListFilter, genre: String? = null, above: @Composable () -> Unit) {
    val list = paged<LibAlbum>("library/albums/${filter.key}/${genre.orEmpty()}", keyOf = { it.id }) { api, page ->
        val result = api.library(
            "albums", page = page, pageSize = 60, sort = filter.sort.sort, direction = filter.sort.direction,
            genre = genre, favorite = filter.favorites, status = filter.status.value,
        )
        PageResult(result.albums, result.hasMore, result.total)
    }
    LoadMoreWhenNear(list) { state.lastVisible() }
    WithAlphabet(
        list,
        filter.sort,
        nameOf = { if (filter.sort.sort == "artist") it.albumArtist.orEmpty() else it.title.orEmpty() },
        // One past the chips, which come first.
        scrollTo = { state.scrollToItem(it + 1) },
    ) { letters ->
        CoverGrid(state) {
            wide("chips") { above() }
            itemsIndexed(list.items, key = { _, album -> album.id }, contentType = { _, _ -> "card" }) { index, album ->
                AlbumCard(album, "album:${album.id}", letters.item(index))
            }
            statusOf(list, if (filter.isDefault) "No albums yet" else "No albums match")
        }
    }
}

@Composable
private fun ArtistGrid(state: LazyGridState, filter: ListFilter, above: @Composable () -> Unit) {
    val list = paged<LibArtist>("library/artists/${filter.key}", keyOf = { it.id }) { api, page ->
        val result = api.library(
            "artists", page = page, pageSize = 60, sort = filter.sort.sort, direction = filter.sort.direction,
            favorite = filter.favorites, status = filter.status.value,
        )
        PageResult(result.artists, result.hasMore, result.total)
    }
    LoadMoreWhenNear(list) { state.lastVisible() }
    WithAlphabet(list, filter.sort, nameOf = { it.name.orEmpty() }, scrollTo = { state.scrollToItem(it + 1) }) { letters ->
        CoverGrid(state) {
            wide("chips") { above() }
            itemsIndexed(list.items, key = { _, artist -> artist.id }, contentType = { _, _ -> "card" }) { index, artist ->
                LibArtistCard(artist, "artist:${artist.id}", letters.item(index))
            }
            statusOf(list, if (filter.isDefault) "No artists yet" else "No artists match")
        }
    }
}

@Composable
private fun SongList(state: LazyListState, filter: ListFilter, chips: @Composable () -> Unit) {
    val actions = rememberActions()
    val list = paged<Track>("library/songs/${filter.key}", keyOf = { it.key }) { api, page ->
        val result = api.library(
            "tracks", page = page, pageSize = 100, sort = filter.sort.sort, direction = filter.sort.direction,
            favorite = filter.favorites, status = filter.status.value,
            // Every favorite shows, even one whose file is missing.
            availableOnly = !filter.favorites,
        )
        PageResult(result.toTracks(), result.hasMore, result.total)
    }
    LoadMoreWhenNear(list) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    val from = (if (filter.favorites) FAVORITES else "Your Library") to null
    WithAlphabet(
        list,
        filter.sort,
        nameOf = { if (filter.sort.sort == "artist") it.artist else it.title },
        scrollTo = { state.scrollToItem(it + 1) },
    ) { letters ->
        PinnedScrolling(GridPin) {
            LazyColumn(
                Modifier.padding(top = BarBottom).fillMaxSize().fadeTop(20.dp) { state.canScrollBackward },
                state = state,
                contentPadding = PaddingValues(start = 52.dp, end = 60.dp, bottom = 60.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item("chips") { chips() }
                itemsIndexed(list.items, key = { _, track -> track.key }, contentType = { _, _ -> "song" }) { index, track ->
                    TrackRow(
                        track,
                        onClick = { actions.play(list.items.toList(), index, source = filter.source, from = from) },
                        onMore = { actions.trackMenu(track, list.items.toList(), index, source = filter.source) },
                        onSave = { actions.toggleFavorite(track.favoriteId, track.title) },
                        modifier = letters.item(index),
                        showAlbum = true,
                        focusKey = "song:${track.key}",
                    )
                }
                if (list.items.isEmpty()) item("status") { PagedState(list, if (filter.isDefault) "No songs yet" else "No songs match") {} }
            }
        }
    }
}

/** A genre's albums, with a button to shuffle its songs. */
@Composable
fun GenreScreen(route: Route.Genre) {
    val actions = rememberActions()
    AlbumGrid(rememberLazyGridState(), ListFilter(favorites = false, status = statuses[0], sort = sorts[0]), genre = route.name) {
        AboveGrid {
            PlayButton(false, { shuffleLibrary(actions, LibrarySource(genre = route.name), route.name) }, focusKey = "genre:shuffle", primary = true)
            Spacer(Modifier.width(6.dp))
            ScreenTitle(route.name)
        }
    }
}
