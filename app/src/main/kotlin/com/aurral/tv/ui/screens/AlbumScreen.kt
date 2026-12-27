package com.aurral.tv.ui.screens

import androidx.compose.runtime.*
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibTrack
import com.aurral.tv.core.ReleaseGroupDetails
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Route
import androidx.compose.ui.unit.dp

@Composable
fun AlbumScreen(route: Route.Album) {
    when {
        route.albumId != null -> LibraryAlbum(route.albumId, route)
        route.releaseGroupMbid != null -> CatalogAlbum(route.releaseGroupMbid, route)
        else -> EmptyView("Album not found")
    }
}

private data class LoadedAlbum(val album: LibAlbum?, val tracks: List<Track>)

/** Sorts by disc, then track number, on this album. */
private fun List<LibTrack>.inAlbumOrder(albumId: String) = sortedWith(
    compareBy<LibTrack>(
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.discNumber ?: 1 },
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.trackNumber ?: Int.MAX_VALUE },
    ),
)

@Composable
private fun LibraryAlbum(albumId: String, route: Route.Album) {
    val actions = rememberActions()
    val nav = LocalNavigator.current
    val menu = LocalMenu.current
    val favorites = LocalApp.current.favorites
    val loaded = query("album/$albumId", staleMs = 30_000) { api ->
        val album = api.album(albumId)
        LoadedAlbum(album, api.albumTracks(albumId).inAlbumOrder(albumId).map { it.toTrack(album, albumId) })
    }
    val data = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading()
    val album = data.album
    val tracks = data.tracks
    val title = album?.displayTitle ?: route.title
    val artist = album?.albumArtist ?: route.artist
    val favoriteId = album?.identityKey?.let { favoriteEntityId("album", it) }
    val missing = tracks.count { !it.isPlayable }
    val artistMbid = tracks.firstNotNullOfOrNull { it.artistMbid } ?: route.artistMbid
    val from = title to album?.coverUrl
    val band = coverColor(album?.coverUrl)

    CollectionPage(
        CollectionInfo(
            title, artist,
            facts("Album", album?.year, songCount(tracks.size), if (missing > 0) "$missing not downloaded" else totalLength(tracks)),
            album?.coverUrl,
        ),
        tracks,
        onPlay = { actions.play(tracks, from = from) },
        buttons = {
            if (favoriteId != null) SaveButton(favoriteId in favorites, { actions.toggleFavorite(favoriteId, title) }, focusKey = "album:save")
            RoundButton(Icons.Shuffle, "Shuffle", { actions.play(tracks, shuffle = true, from = from) }, size = 36.dp, container = AurralColors.Clear, focusKey = "album:shuffle")
            RoundButton(Icons.More, "More", {
                menu.show(title, listOfNotNull(
                    MenuItem("Play next", Icons.PlayNext) { actions.playNext(tracks, title) },
                    MenuItem("Add to queue", Icons.Queue) { actions.enqueue(tracks, title) },
                    MenuItem("Add to playlist", Icons.Playlists) { actions.addToPlaylist(title) { tracks } }.takeIf { actions.canEditPlaylists },
                    MenuItem("Start radio", Icons.Radio) { actions.radio(title, albumIds = listOf(albumId)) },
                    album?.artistId?.let { id -> MenuItem("Go to artist", Icons.Person) { nav.push(Route.Artist(libraryId = id, name = artist)) } },
                    MenuItem("Download missing songs", Icons.Download) { if (album != null) actions.downloadMissing(album, artistMbid, artist) }
                        .takeIf { album != null && missing > 0 && actions.canDownloadMissing(album, artistMbid) },
                    album?.let { MenuItem("About", Icons.Info) { actions.aboutAlbum(it, tracks) } },
                ))
            }, size = 36.dp, iconSize = 18.dp, container = AurralColors.Clear, focusKey = "album:more")
        },
    ) {
        if (tracks.isEmpty()) item("empty") { EmptyView("No songs on this album yet") }
        trackList(
            "albumtrack", tracks, thumb = AlbumThumb, band = band,
            onPlay = { actions.play(tracks, it, from = from) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            onSave = { actions.toggleFavorite(tracks[it].favoriteId, tracks[it].title) },
            status = { if (it.isPlayable) null else "Not downloaded" },
        )
    }
}

private data class LoadedRelease(val release: ReleaseGroupDetails, val tracks: List<Track>, val libraryAlbumId: String?, val status: String?)

/** An album Aurral knows from MusicBrainz. If it is in the Library, the Library album shows instead. */
@Composable
private fun CatalogAlbum(mbid: String, route: Route.Album) {
    val actions = rememberActions()
    val api = LocalApi.current
    val session = LocalSession.current
    val nav = LocalNavigator.current
    var requested by remember { mutableStateOf<String?>(null) }
    val loaded = query("release/$mbid", staleMs = 60_000) { api ->
        val release = api.releaseGroup(mbid)
        val lookup = runCatching { api.albumLookup(listOf(mbid))[mbid] }.getOrNull()
        val tracks = runCatching { api.releaseGroupTracks(mbid) }.getOrDefault(emptyList())
            .sortedWith(compareBy({ it.discNumber }, { it.trackNumber }))
            .map { it.toTrack(release) }
        LoadedRelease(release, tracks, lookup?.libraryAlbumId?.takeIf { lookup.inLibrary }, lookup?.status?.takeIf { it.isNotBlank() })
    }
    val data = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading()
    if (data.libraryAlbumId != null) return LibraryAlbum(data.libraryAlbumId, route)

    val release = data.release
    // The list shows at once; songs Aurral finds no preview for stop offering one when checked.
    val checked = query("release/previews/$mbid", staleMs = 10 * 60_000) { api -> api.withoutMissingPreviews(data.tracks) }
    val tracks = checked.data ?: data.tracks
    val artistMbid = release.artistMbid ?: route.artistMbid
    val title = release.title.ifBlank { route.title }
    val artist = release.artistName.ifBlank { route.artist }
    val status = requested ?: data.status
    val cover = release.coverUrl ?: releaseGroupCoverPath(mbid, artist, title)
    val from = title to cover
    val band = coverColor(cover)

    CollectionPage(
        CollectionInfo(title, artist, facts(release.primaryType ?: "Album", release.firstReleaseDate?.take(4), songCount(tracks.size).takeIf { tracks.isNotEmpty() }, "Previews"), cover),
        tracks,
        onPlay = { actions.play(tracks, from = from) },
        buttons = {
            if (session.canRequestHere() && artistMbid != null) {
                ActionButton(
                    status?.replaceFirstChar { it.uppercase() } ?: "Add",
                    if (status != null) Icons.Check else Icons.Download,
                    {
                        actions.launch("Couldn't request the album.") {
                            val result = api.requestAlbum(mbid, title, artistMbid, artist)
                            requested = result.status.ifBlank { "requested" }
                            actions.toast("Requested $title. Aurral will download it.")
                        }
                    },
                    enabled = status == null,
                    focusKey = "release:request",
                )
            }
            if (artistMbid != null) {
                RoundButton(Icons.Person, "Go to artist", { nav.push(Route.Artist(mbid = artistMbid, name = artist)) }, size = 36.dp, container = AurralColors.Clear, focusKey = "release:artist")
            }
        },
    ) {
        if (tracks.isEmpty()) item("empty") { EmptyView("No track list yet", "MusicBrainz has no track list for this release.") }
        trackList(
            "releasetrack", tracks, thumb = AlbumThumb, band = band,
            onPlay = { index -> if (tracks[index].isPlayable) actions.play(tracks, index, from = from) else actions.trackMenu(tracks[index]) },
            onMenu = { actions.trackMenu(tracks[it], tracks, it) },
            onSave = { actions.toggleFavorite(tracks[it].favoriteId, tracks[it].title) },
            status = { if (it.isPlayable) null else "No preview" },
        )
    }
}

private fun Session.canRequestHere() = user?.canRequest == true
