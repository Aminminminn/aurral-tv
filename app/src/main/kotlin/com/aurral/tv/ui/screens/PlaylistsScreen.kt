package com.aurral.tv.ui.screens

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.PlaylistJob
import com.aurral.tv.core.Track
import com.aurral.tv.core.toTrack
import com.aurral.tv.core.toTracks
import com.aurral.tv.data.PageResult
import com.aurral.tv.data.Query
import com.aurral.tv.data.friendly
import com.aurral.tv.data.paged
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Reads the playlists again after one was changed, here or from a song's menu. */
@Composable
internal fun RefreshOnPlaylistChange(vararg queries: Query<*>) {
    val app = LocalApp.current
    val changes by app.playlistChanges.collectAsState()
    val seen = remember { changes }
    LaunchedEffect(changes) { if (changes != seen) queries.forEach { it.refresh() } }
}

private fun PlaylistJob.statusLabel(): String? = when (status) {
    "done", "saved" -> null
    "pending" -> "Queued"
    "downloading", "searching", "processing" -> "Downloading"
    "failed" -> "Failed"
    "blocked" -> "Blocked"
    "cancelled" -> "Cancelled"
    else -> status.replaceFirstChar { it.uppercase() }.ifBlank { null }
}

@Composable
fun PlaylistScreen(route: Route.Playlist) {
    val actions = rememberActions()
    val api = LocalApi.current
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val status = query("playlists/status", staleMs = 15_000) { it.playlists() }
    val jobs = query("playlist/${route.id}", staleMs = 10_000) { it.playlistJobs(route.id) }
    var running by remember { mutableStateOf(false) }

    val flow = status.data?.flows?.firstOrNull { it.id == route.id }
    val playlist = status.data?.staticPlaylists?.firstOrNull { it.id == route.id }
    val recordHistory = flow?.recordHistory ?: playlist?.recordHistory ?: true
    // Songs taken out or moved show so at once, before the server has done it.
    var removed by remember { mutableStateOf(emptySet<String>()) }
    var order by remember { mutableStateOf<List<String>?>(null) }
    var saveOrder by remember { mutableStateOf<Job?>(null) }
    RefreshOnPlaylistChange(status, jobs)
    val list = remember(jobs.data, removed, order) {
        val places = order?.withIndex()?.associate { (place, id) -> id to place }
        jobs.data.orEmpty().filterNot { it.id in removed }.let { left ->
            if (places == null) left else left.sortedBy { places[it.id] ?: Int.MAX_VALUE }
        }
    }
    val tracks = list.map { it.toTrack(recordHistory) }
    val labels = list.associate { "job:${it.id}" to it.statusLabel() }
    val busy = list.any { it.status in setOf("pending", "downloading", "searching", "processing") }

    // While songs are still being fetched, check on them every ten seconds.
    LaunchedEffect(busy || running) {
        while (busy || running) {
            delay(10_000)
            jobs.refresh()
            running = false
        }
    }

    val data = jobs.data ?: return if (jobs.error != null) ErrorView(jobs.error!!, jobs::refresh) else Loading(holdFocus = true)
    val ready = tracks.count { it.isPlayable }
    val pending = list.size - ready
    val menu = LocalMenu.current
    val editable = playlist?.takeIf { session.user?.canOpenPlaylists != false }

    fun remove(job: PlaylistJob) {
        removed = removed + job.id
        app.scope.launch {
            try {
                api.removeFromPlaylist(route.id, job.id)
                actions.toast("Removed ${job.trackName}")
                app.playlistsChanged()
            } catch (e: Exception) {
                removed = removed - job.id
                actions.toast("Couldn't remove it. ${e.friendly()}")
            }
        }
    }

    fun moveTo(id: String, to: Int) {
        val ids = (order ?: jobs.data.orEmpty().map { it.id }).filterNot { it in removed }.toMutableList()
        if (!ids.remove(id)) return
        ids.add(to.coerceIn(0, ids.size), id)
        order = ids
        // Several moves in a row are saved once, as they end up.
        saveOrder?.cancel()
        saveOrder = app.scope.launch {
            delay(800)
            try {
                api.reorderPlaylist(route.id, ids)
                app.playlistsChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                order = null
                actions.toast("Couldn't move it. ${e.friendly()}")
            }
        }
    }

    // Up and down leave the menu open, to move a song several places.
    fun moveMenu(job: PlaylistJob, at: Int, last: Int, movedDown: Boolean = false) {
        fun step(to: Int, stay: Boolean) {
            moveTo(job.id, to)
            if (stay) moveMenu(job, to, last, movedDown = to > at)
        }
        val up = MenuItem("Up", Icons.Up) { step(at - 1, stay = true) }.takeIf { at > 0 }
        val down = MenuItem("Down", Icons.Down) { step(at + 1, stay = true) }.takeIf { at < last }
        menu.show(
            "${job.trackName} is number ${at + 1} of ${last + 1}",
            // The way it was just moved comes first, so pressing OK again keeps going.
            (if (movedDown) listOfNotNull(down, up) else listOfNotNull(up, down)) + listOfNotNull(
                MenuItem("To the top", Icons.Move) { step(0, stay = false) }.takeIf { at > 0 },
                MenuItem("To the end", Icons.Move) { step(last, stay = false) }.takeIf { at < last },
                MenuItem("Done", Icons.Check) {},
            ),
        )
    }

    fun editItems(index: Int): List<MenuItem> {
        if (editable == null || editable.isSynced) return emptyList()
        val job = list[index]
        return listOfNotNull(
            MenuItem("Move", Icons.Move) { moveMenu(job, index, list.lastIndex) }.takeIf { list.size > 1 },
            MenuItem("Remove from playlist", Icons.Delete) { remove(job) },
        )
    }

    val title = flow?.name ?: playlist?.name ?: route.name
    val cover = route.artworkUrl ?: api.flowArtworkPath(route.id, flow?.artworkRevision ?: playlist?.artworkRevision)
    val from = title to cover
    CollectionPage(
        CollectionInfo(
            title, playlist?.ownerUsername,
            facts(if (route.isFlow) "Flow" else "Playlist", songCount(list.size), if (pending > 0) "$pending not ready yet" else totalLength(tracks), if (!recordHistory) "Not saved to listening history" else null),
            cover, Icons.Playlists, backdrop = true,
        ),
        tracks,
        onPlay = { actions.play(tracks, from = from) },
        buttons = {
            RoundButton(Icons.Shuffle, "Shuffle", { actions.play(tracks, shuffle = true, from = from) }, enabled = ready > 0, size = 36.dp, container = AurralColors.Clear, focusKey = "playlist:shuffle")
            if (flow != null && session.user?.canOpenPlaylists == true) {
                RoundButton(
                    Icons.Refresh, "Refresh flow",
                    {
                        actions.launch("Couldn't refresh the flow.") {
                            api.runFlow(flow.id)
                            running = true
                            app.cache.invalidate("${api.serverUrl}|playlist")
                            actions.toast("Aurral is refreshing ${flow.name}.")
                        }
                    },
                    enabled = !running, size = 36.dp, container = AurralColors.Clear, focusKey = "playlist:run",
                )
            }
            RoundButton(Icons.More, "More", {
                menu.show(title, listOfNotNull(
                    MenuItem("Play next", Icons.PlayNext) { actions.playNext(tracks, title) },
                    MenuItem("Add to queue", Icons.Queue) { actions.enqueue(tracks, title) },
                ) + if (editable == null || !editable.isManagedBy(session.user)) emptyList() else listOf(
                    MenuItem("Rename", Icons.Edit) { actions.renamePlaylist(editable) },
                    MenuItem("Delete playlist", Icons.Delete) { actions.deletePlaylist(editable) { if (nav.current == route) nav.pop() } },
                ))
            }, size = 36.dp, iconSize = 18.dp, container = AurralColors.Clear, focusKey = "playlist:more")
        },
    ) {
        if (list.isEmpty()) {
            item("empty") {
                EmptyView(
                    "Nothing here yet",
                    if (route.isFlow) "Aurral fills a flow when it runs. Choose Refresh flow to run it now." else "Hold OK on any song or album and choose Add to playlist.",
                )
            }
        }
        trackList(
            "playlisttrack", tracks,
            onPlay = { index -> if (tracks[index].isPlayable) actions.play(tracks, index, from = from) else actions.trackMenu(tracks[index], extra = editItems(index)) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it, editItems(it)) },
            onSave = { actions.toggleFavorite(tracks[it].favoriteId, tracks[it].title) },
            showAlbum = true,
            status = { labels[it.key] },
        )
    }
}

@Composable
fun BrowsePlaylistScreen(route: Route.BrowsePlaylist) {
    val actions = rememberActions()
    val api = LocalApi.current
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val session = LocalSession.current
    val loaded = query("browse/${route.provider}/${route.id}", staleMs = 5 * 60_000) { it.browsePlaylist(route.provider, route.id) }
    var savedId by remember { mutableStateOf<String?>(null) }

    val playlist = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading(holdFocus = true)
    val tracks = playlist.tracks.mapIndexed { index, track -> track.toTrack(index) }
    val owned = playlist.tracks.count { it.owned != null }
    val libraryId = savedId ?: playlist.libraryPlaylistId
    val name = playlist.name.ifBlank { route.name }

    val cover = playlist.artworkUrl ?: route.artworkUrl
    val from = name to cover
    CollectionPage(
        CollectionInfo(name, playlist.curator, facts("Playlist", songCount(tracks.size), "$owned in your Library"), cover, Icons.Playlists, backdrop = true),
        tracks,
        onPlay = { actions.play(tracks, from = from) },
        buttons = {
            if (libraryId != null) {
                RoundButton(Icons.Check, "Open in Library", {
                    nav.push(Route.Playlist(libraryId, name, isFlow = false, artworkUrl = playlist.artworkUrl))
                }, size = 36.dp, container = AurralColors.Clear, focusKey = "browse:open")
            } else if (session.user?.canOpenPlaylists == true) {
                RoundButton(Icons.AddCircle, "Save to Library", {
                    actions.launch("Couldn't save the playlist.") {
                        val result = api.saveBrowsePlaylist(route.provider, route.id)
                        savedId = result.playlistId.ifBlank { null }
                        app.cache.invalidate("${api.serverUrl}|playlists")
                        actions.toast(
                            if (result.alreadyAdded) "$name is already in your Library."
                            else "Saved $name. Aurral will fetch the songs you don't have.",
                        )
                    }
                }, size = 36.dp, iconSize = 17.dp, container = AurralColors.Clear, focusKey = "browse:save")
            }
            RoundButton(Icons.Shuffle, "Shuffle", { actions.play(tracks, shuffle = true, from = from) }, size = 36.dp, container = AurralColors.Clear, focusKey = "browse:shuffle")
        },
    ) {
        trackList(
            "browsetrack", tracks,
            onPlay = { index -> actions.play(tracks, index, from = from) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            onSave = { actions.toggleFavorite(tracks[it].favoriteId, tracks[it].title) },
            showAlbum = true,
            status = { if (it.isPreview) "Preview" else null },
        )
    }
}

/** Every favorite song, the last one saved first, as Spotify has its Liked Songs. */
@Composable
fun FavoritesScreen() {
    val actions = rememberActions()
    val session = LocalSession.current
    val app = LocalApp.current
    val source = com.aurral.tv.core.LibrarySource(favorite = true)
    val list = paged<Track>("library/songs/fav/page", keyOf = { it.key }) { api, page ->
        val result = api.library("tracks", page = page, pageSize = 100, sort = "newest", direction = "asc", favorite = true, availableOnly = false)
        PageResult(result.toTracks(), result.hasMore, result.total)
    }
    if (list.items.isEmpty() && list.error != null) return ErrorView(list.error!!, { list.retry(app.scope) })
    if (list.items.isEmpty() && list.loading) return Loading()
    val tracks = list.items.toList()
    val from = FAVORITES to null
    CollectionPage(
        CollectionInfo(FAVORITES, session.displayName, facts("Playlist", songCount(list.total ?: tracks.size)), null, cover = Cover.Favorites, backdrop = true),
        tracks,
        onPlay = { actions.play(tracks, source = source, from = from) },
        buttons = {
            RoundButton(Icons.Shuffle, "Shuffle", { shuffleLibrary(actions, source, FAVORITES) }, enabled = tracks.isNotEmpty(), size = 36.dp, container = AurralColors.Clear, focusKey = "favorites:shuffle")
        },
    ) {
        if (tracks.isEmpty()) {
            item("empty") {
                EmptyView("No favorites yet", "Choose the plus beside a song to keep it here.")
            }
        }
        trackList(
            "favorite", tracks,
            onPlay = { actions.play(tracks, it, source = source, from = from) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it, source = source) },
            onSave = { actions.toggleFavorite(tracks[it].favoriteId, tracks[it].title) },
            showAlbum = true,
        )
        if (list.hasMore) item("more") { LaunchedEffect(tracks.size) { list.loadMore(app.scope) } }
    }
}

/** The playlists of one of Browse's categories. */
@Composable
fun CategoryScreen(route: Route.Category) {
    val shelf = query("browse/shelf", staleMs = 10 * 60_000) { it.browseShelf() }
    val data = shelf.data ?: return if (shelf.error != null) ErrorView(shelf.error!!, shelf::refresh) else Loading()
    val playlists = data.categories.firstOrNull { it.id == route.id }?.playlists.orEmpty()
    GridPage(route.name) {
        if (playlists.isEmpty()) wide("empty") { EmptyView("Nothing here right now") }
        items(playlists.size, key = { "${playlists[it].provider}:${playlists[it].id}" }) { index ->
            val playlist = playlists[index]
            BrowsePlaylistCard(playlist, "category:${playlist.provider}:${playlist.id}", primary = index == 0)
        }
    }
}
