package com.aurral.tv.ui.screens

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.BrowsePlaylistSummary
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibrarySource
import com.aurral.tv.core.Track
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.deviceLabel
import com.aurral.tv.core.NewRelease
import com.aurral.tv.core.normalizeDiscoverLayout
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.components.Text
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.delay

/** Where the list under the hero starts, and how far below that a shelf in focus stops: its heading is always at the same height. */
internal val HeroListTop = 290.dp
internal val ShelfPin = 20.dp

/** A shelf stops a little below the list's top, where the last pixels of the one before it would still show. */
internal fun Modifier.underHero(list: LazyListState): Modifier = drawWithContent {
    val top = if (list.firstVisibleItemIndex > 0) 14.dp.toPx() else 0f
    clipRect(top = top) { this@drawWithContent.drawContent() }
}

private const val YOUR_RADIO = "Your Radio"

/**
 * A picture and a few words about the item in focus over what to play next:
 * eight shortcuts, then rows of what was played and added lately, Aurral's
 * playlists for the listener, and its recommendations. Rows with nothing in
 * them stay hidden.
 */
@Composable
fun HomeScreen() {
    val session = LocalSession.current
    val app = LocalApp.current
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val actions = rememberActions()

    val savedQueue = query("play-queue", staleMs = 15_000) { it.playQueue() }
    val played = query("albums/played") { api -> api.library("albums", pageSize = 24, sort = "played", direction = "asc").albums }
    val plays by app.playsTaken.collectAsState()
    val playsShown = remember { intArrayOf(plays) }
    LaunchedEffect(plays) {
        if (plays == playsShown[0]) return@LaunchedEffect
        playsShown[0] = plays
        played.refresh()
    }
    val added = query("albums/newest") { api -> api.library("albums", pageSize = 24, sort = "newest", direction = "asc").albums }
    val madeForYou = query("made-for-you", staleMs = 10 * 60_000) { it.madeForYou().all }
    // Daily mixes also come with the full Browse shelf; Made for you shows both.
    val forYou = query("browse/shelf", staleMs = 10 * 60_000) { it.browseShelf() }
    val discover = query("discover", staleMs = 10 * 60_000) { it.discover() }
    // The account's Discover layout, shared with the web app and Pocket, orders
    // and hides the rows that come from it.
    val layout = query("discover-layout", staleMs = 5 * 60_000) { it.discoverLayout() }
    val sections = (layout.data ?: normalizeDiscoverLayout(null)).filter { it.enabled }.map { it.id }
    // Only for those who have the row on: the server puts the list together anew each time.
    val releases = query(if ("recentReleases" in sections) "albums/releases" else "releases/off", staleMs = 30 * 60_000) { api ->
        if ("recentReleases" in sections) api.newReleases() else emptyList()
    }
    val playlists = query("playlists") { api -> if (session.user?.canOpenPlaylists == false) null else api.playlists() }
    val browse = query("browse/featured", staleMs = 60 * 60_000) { it.browseShelf(featured = true) }
    // Both of the Library's own rows failing means the server is out of reach,
    // rather than one row having a bad day. Home tries again by itself.
    val problem = played.error?.takeIf { added.error != null }
    fun retry() = listOf(savedQueue, played, added, madeForYou, forYou, discover, playlists, browse, layout, releases).forEach { it.refresh() }
    LaunchedEffect(problem != null) {
        while (problem != null) {
            delay(15_000)
            retry()
        }
    }
    if (problem != null && played.data == null && added.data == null) {
        ServerProblem(problem, session.serverUrl, onRetry = ::retry)
        return
    }

    // The hero at rest: the song playing, the queue left on another device or here, or else a mix.
    val stage = rememberHeroStage()
    val queue = savedQueue.data?.takeIf { it.tracks.isNotEmpty() }
    val current = player.current
    val song = current ?: queue?.let { (it.tracks.getOrNull(it.currentIndex) ?: it.tracks.first()).toTrack() }
    val radio = HeroInfo(YOUR_RADIO, "Mix", "Endless music like what you've played lately.", played.data?.firstOrNull()?.coverUrl)
    val start = when {
        current != null -> HeroInfo(current.title, facts(current.artist, current.album), artwork = current.artworkUrl, eyebrow = if (player.isPlaying) "Now playing" else "Paused")
        song != null -> HeroInfo(
            song.title, facts(song.artist, song.album),
            queue?.changedBy?.takeIf { it.isNotBlank() }?.let { "From ${deviceLabel(it)}." }, song.artworkUrl, "Pick up where you left off",
        )
        savedQueue.loading || !player.connected -> null
        else -> radio
    }
    var atStart by remember { mutableStateOf(false) }
    LaunchedEffect(start, atStart) {
        if (start == null) return@LaunchedEffect
        // A page come back to shows the card it was left at, which gets focus a moment later.
        if (!atStart) delay(400)
        if (atStart || stage.shown == null) stage.show(start)
    }

    val yours: (LazyListScope) -> Unit = { list ->
        val mine = playlists.data
        if (mine != null && (mine.flows.isNotEmpty() || mine.staticPlaylists.isNotEmpty())) {
            list.item("yours", "shelf") {
                Shelf("Your playlists") {
                    items(mine.flows, key = { "f:${it.id}" }) { FlowCard(it, "yours:f:${it.id}") }
                    items(mine.staticPlaylists, key = { "p:${it.id}" }) { PlaylistCard(it, "yours:p:${it.id}") }
                }
            }
        }
    }

    // For `adb logcat`, which then says how long Home took to fill.
    ReportDrawnWhen { stage.shown != null && played.data != null && added.data != null }

    CompositionLocalProvider(LocalHero provides stage) {
        Box(Modifier.fillMaxSize()) {
            HeroArt(stage.shown)
            HeroText(stage.shown, dimmed = LocalBar.current.hasFocus)
            if (problem != null) {
                Text(
                    "Can't reach your server, so this may be out of date. Trying again…",
                    style = MaterialTheme.typography.titleSmall, color = AurralColors.Warning,
                    modifier = Modifier.padding(start = ScreenPadding, top = 92.dp),
                )
            }
            val list = rememberLazyListState()
            PinnedScrolling(ShelfPin) {
                LazyColumn(
                    Modifier.padding(top = HeroListTop).fillMaxSize().underHero(list).startAtPrimary(),
                    state = list,
                    // Enough for the last shelf to come up to where the others stop.
                    contentPadding = PaddingValues(bottom = 60.dp),
                ) {
                    item("hero", "hero") {
                        Row(
                            Modifier.fillMaxWidth().height(61.dp).padding(start = 51.dp, top = 5.dp).onFocusChanged { atStart = it.hasFocus }.staysInRow(),
                            horizontalArrangement = Arrangement.spacedBy(13.dp),
                        ) {
                            PlayButton(
                                player.isPlaying, { if (player.hasQueue) player.toggle() else actions.resume() }, size = 36.dp, white = true,
                                focusKey = "hero:play", primary = true,
                            )
                            if (song?.favoriteId != null) {
                                SaveButton(song.favoriteId in app.favorites, { actions.toggleFavorite(song.favoriteId, song.title) }, focusKey = "hero:save")
                            }
                            if (song != null) {
                                RoundButton(Icons.More, "More", { actions.trackMenu(song) }, size = 36.dp, iconSize = 18.dp, container = AurralColors.Clear, focusKey = "hero:more")
                            }
                        }
                    }
                    item("shortcuts", "shortcuts") {
                        // Focus starts at the first one from above, and comes back to the one it left.
                        val recent = played.data.orEmpty().take(5)
                        val tiles = listOf<@Composable () -> Unit>(
                            {
                                ShortcutTile(
                                    FAVORITES, { nav.push(Route.Favorites) }, cover = Cover.Favorites, focusKey = "go:favorites",
                                    hero = HeroInfo(FAVORITES, "Playlist", "Every song you've saved.", cover = Cover.Favorites),
                                )
                            },
                            { ShortcutTile(YOUR_RADIO, { startYourRadio(actions) }, icon = Icons.Radio, focusKey = "go:radio", hero = radio) },
                            {
                                ShortcutTile(
                                    "Shuffle Library", { shuffleLibrary(actions) }, icon = Icons.Shuffle, focusKey = "go:shuffle",
                                    hero = HeroInfo("Shuffle Library", "Mix", "Everything you have, in any order.", added.data?.firstOrNull()?.coverUrl),
                                )
                            },
                        ) + recent.map { album -> { AlbumShortcut(album) } }
                        Column(Modifier.fillMaxWidth().wholeSection().staysInRow().padding(start = ScreenPadding, top = 6.5.dp, bottom = 13.5.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (row in tiles.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { row.forEach { it() } }
                        }
                    }

                    albumShelf("played", "Recently played", played.data)
                    if ("madeForYou" !in sections) yours(this)
                    val mixes = (madeForYou.data.orEmpty() + forYou.data?.forYou.orEmpty()).distinctBy { "${it.provider}:${it.id}" }
                        .takeIf { madeForYou.data != null || forYou.data != null }
                    val mixKeys = mixes.orEmpty().map { "${it.provider}:${it.id}" }.toSet()
                    sections.forEach { section ->
                        when (section) {
                            "recentlyAdded" -> albumShelf("added", "Recently added", added.data)
                            "madeForYou" -> {
                                playlistShelf("made", "Made for you", mixes)
                                yours(this)
                            }
                            "playlists" -> playlistShelf("browse", "Playlists to explore", browse.data?.forYou?.filterNot { "${it.provider}:${it.id}" in mixKeys })
                            "recentReleases" -> releaseShelf("new", "New releases", releases.data)
                            "recommended" -> artistShelf("rec", "Recommended for you", discover.data?.recommendations) { artist -> artist.sourceArtist?.let { "Like $it" } }
                            "globalTop" -> artistShelf("pop", "Popular now", discover.data?.globalTop) { null }
                        }
                    }

                    if (played.data?.isEmpty() == true && added.data?.isEmpty() == true) {
                        item("empty") {
                            Text(
                                "Your Library is empty. Add music in Aurral, or search for an artist to request their albums.",
                                style = MaterialTheme.typography.titleMedium,
                                color = AurralColors.Subtle,
                                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 20.dp).widthIn(max = 480.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShortcut(album: LibAlbum) {
    val nav = LocalNavigator.current
    ShortcutTile(
        album.displayTitle,
        { nav.push(Route.Album(albumId = album.id, title = album.displayTitle, artist = album.albumArtist.orEmpty())) },
        artwork = album.coverUrl,
        focusKey = "go:${album.id}",
        hero = HeroInfo(album.displayTitle, facts("Album", album.albumArtist, album.year), songCount(album.trackCount).takeIf { album.trackCount > 0 }, album.coverUrl),
    )
}

/** In place of Home when nothing could be loaded: what's wrong, and what to do about it. */
@Composable
private fun ServerProblem(error: Throwable, serverUrl: String, onRetry: () -> Unit) {
    val switch = switchUserMenu()
    // When the server answers, Home's first item takes focus from these buttons.
    val focus = LocalFocusMemory.current
    DisposableEffect(focus) { onDispose { focus?.startOver() } }
    val offline = (error as? ApiException)?.status == 0
    Column(
        Modifier.fillMaxSize().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (offline) "Couldn't reach your server" else "Couldn't load your music", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            if (offline) "Aurral at $serverUrl isn't answering. Check that it's running and that this TV is online. Home keeps trying." else error.friendly(),
            style = MaterialTheme.typography.bodyLarge,
            color = AurralColors.Subtle,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 22.dp).widthIn(max = 440.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ActionButton("Try again", Icons.Refresh, onRetry, emphasized = true, focusKey = "home:retry", primary = true)
            ActionButton("Switch user or server", Icons.Person, switch, focusKey = "home:switch")
        }
    }
}

private fun LazyListScope.artistShelf(key: String, title: String, artists: List<com.aurral.tv.core.DiscoverArtist>?, subtitle: (com.aurral.tv.core.DiscoverArtist) -> String?) {
    val known = artists.orEmpty().filter { it.id != null }.distinctBy { it.id }
    if (known.isEmpty()) return
    item(key, "shelf") {
        Shelf(title) {
            items(known, key = { it.id!! }) { artist ->
                CatalogArtistCard(artist.id!!, artist.name, artist.image ?: artist.imageUrl ?: artistImagePath(artist.id!!), subtitle(artist), "$key:${artist.id}")
            }
        }
    }
}

private fun LazyListScope.albumShelf(key: String, title: String, albums: List<LibAlbum>?) {
    if (albums.isNullOrEmpty()) return
    item(key, "shelf") {
        Shelf(title) { items(albums, key = { it.id }) { album -> AlbumCard(album, "$key:${album.id}") } }
    }
}

private fun LazyListScope.releaseShelf(key: String, title: String, releases: List<NewRelease>?) {
    val known = releases.orEmpty().distinctBy { it.releaseGroupMbid }
    if (known.isEmpty()) return
    item(key, "shelf") {
        Shelf(title) { items(known, key = { it.releaseGroupMbid }) { NewReleaseCard(it, "$key:${it.releaseGroupMbid}") } }
    }
}

private fun LazyListScope.playlistShelf(key: String, title: String, playlists: List<BrowsePlaylistSummary>?) {
    if (playlists.isNullOrEmpty()) return
    item(key, "shelf") {
        Shelf(title) {
            items(playlists, key = { "${it.provider}:${it.id}" }) { playlist -> BrowsePlaylistCard(playlist, "$key:${playlist.provider}:${playlist.id}") }
        }
    }
}

/** Radio from the Library songs played last, as Autoplay seeds it; before any play, a shuffle. */
fun startYourRadio(actions: Actions) {
    actions.playLoaded("Couldn't start Your Radio.", from = YOUR_RADIO to null) { api -> yourRadio(api) }
}

internal suspend fun yourRadio(api: AurralApi): List<Track> {
    val recent = api.library("tracks", pageSize = 5, sort = "played", direction = "asc", availableOnly = true).tracks
    return if (recent.isEmpty()) api.randomLibraryTracks().map { it.toTrack() }
    else api.radio(trackIds = recent.map { it.id }, limit = 50).map { it.toTrack() }
}

/** Shuffles the Library, or the part of it [source] picks. */
fun shuffleLibrary(actions: Actions, source: LibrarySource = LibrarySource(), from: String = "Your Library") {
    actions.playLoaded("Couldn't shuffle your Library.", shuffle = true, source = source, from = from to null) { api -> api.randomLibraryTracks(source).map { it.toTrack() } }
}
