package com.aurral.tv.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.aurral.tv.core.artistSongs
import com.aurral.tv.core.BrowsePlaylistSummary
import com.aurral.tv.core.Flow
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.NewRelease
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.StaticPlaylist
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.releaseDay
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.CardSize
import com.aurral.tv.ui.components.HeroInfo
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions

/** A Library album, which opens its page and plays from a long press. */
@Composable
fun AlbumCard(
    album: LibAlbum,
    focusKey: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    width: Dp = CardSize,
    showArtist: Boolean = true,
    artistMbid: String? = null,
) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    val api = LocalApi.current
    MediaCard(
        title = album.displayTitle,
        subtitle = if (showArtist) album.albumArtist else album.year,
        artwork = album.coverUrl,
        onClick = { nav.push(Route.Album(albumId = album.id, title = album.displayTitle, artist = album.albumArtist.orEmpty())) },
        onLongClick = {
            actions.collectionMenu(
                album.displayTitle,
                load = { api -> api.albumTracks(album.id).map { it.toTrack(album) } },
                extra = listOfNotNull(
                    MenuItem("Start radio", Icons.Radio) { actions.radio(album.displayTitle, albumIds = listOf(album.id)) },
                    album.identityKey?.let { key ->
                        MenuItem("Add or remove favorite", Icons.FavoriteBorder) { actions.toggleFavorite(favoriteEntityId("album", key), album.displayTitle) }
                    },
                    // Offered when the account may; whether anything is missing is checked when chosen.
                    MenuItem("Download missing songs", Icons.Download) {
                        actions.launch("Couldn't check the album.") {
                            val tracks = api.albumTracks(album.id)
                            val mbid = artistMbid ?: tracks.firstNotNullOfOrNull { it.artistMbid }
                            when {
                                tracks.map { it.toTrack(album) }.all { it.isPlayable } -> actions.toast("Every song on ${album.displayTitle} is already downloaded.")
                                !actions.canDownloadMissing(album, mbid) -> actions.toast("Your account can't download albums.")
                                else -> actions.downloadMissing(album, mbid, album.albumArtist)
                            }
                        }
                    }.takeIf { actions.canRequestAnything() },
                    MenuItem("About", Icons.Info) { actions.aboutAlbum(album) },
                ),
            )
        },
        hero = HeroInfo(album.displayTitle, facts("Album", album.albumArtist, album.year), songCount(album.trackCount).takeIf { album.trackCount > 0 }, album.coverUrl),
        focusKey = focusKey,
        primary = primary,
        width = width,
        modifier = modifier,
    )
}

@Composable
fun LibArtistCard(artist: LibArtist, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false, width: Dp = CardSize) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    MediaCard(
        title = artist.displayName,
        subtitle = when (artist.albumCount) {
            0 -> null
            1 -> "1 album"
            else -> "${artist.albumCount} albums"
        },
        artwork = artist.coverUrl,
        round = true,
        onClick = { nav.push(Route.Artist(libraryId = artist.id, mbid = artist.mbid, name = artist.displayName)) },
        onLongClick = {
            actions.collectionMenu(
                artist.displayName,
                load = { api -> api.artistSongs(artist.mbid, artist.id) },
                extra = listOf(
                    MenuItem("Start radio", Icons.Radio) {
                        actions.radio(artist.displayName, artists = listOf(RadioArtist(artist.id, artist.mbid, artist.displayName)))
                    },
                    MenuItem("About", Icons.Info) { actions.aboutArtist(artist.id, artist.displayName) },
                ),
            )
        },
        focusKey = focusKey,
        primary = primary,
        width = width,
        modifier = modifier,
    )
}

/** An artist known only by MBID, from discovery or search. */
@Composable
fun CatalogArtistCard(mbid: String, name: String, image: String?, subtitle: String?, focusKey: String, modifier: Modifier = Modifier, onOpen: () -> Unit = {}) {
    val nav = LocalNavigator.current
    MediaCard(
        title = name,
        subtitle = subtitle,
        artwork = image ?: artistImagePath(mbid),
        round = true,
        onClick = { onOpen(); nav.push(Route.Artist(mbid = mbid, name = name)) },
        hero = HeroInfo(name, facts("Artist", subtitle), artwork = image ?: artistImagePath(mbid), person = true),
        focusKey = focusKey,
        modifier = modifier,
    )
}

/** An album out lately or soon, which may not be in the Library yet. */
@Composable
fun NewReleaseCard(release: NewRelease, focusKey: String) {
    val nav = LocalNavigator.current
    val cover = release.coverUrl ?: releaseGroupCoverPath(release.releaseGroupMbid, release.artistName, release.title)
    MediaCard(
        title = release.title,
        subtitle = facts(releaseDay(release.releaseDate, short = true), release.artistName),
        artwork = cover,
        onClick = {
            nav.push(Route.Album(release.libraryAlbumId, release.releaseGroupMbid, release.title, release.artistName, release.artistMbid))
        },
        hero = HeroInfo(release.title, facts(release.albumType ?: "Album", release.artistName, releaseDay(release.releaseDate)), artwork = cover),
        focusKey = focusKey,
    )
}

@Composable
fun BrowsePlaylistCard(playlist: BrowsePlaylistSummary, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false) {
    val nav = LocalNavigator.current
    MediaCard(
        title = playlist.name,
        subtitle = playlist.curator ?: "${playlist.trackCount} songs",
        artwork = playlist.artworkUrl,
        placeholder = Icons.Playlists,
        onClick = { nav.push(Route.BrowsePlaylist(playlist.provider, playlist.id, playlist.name, playlist.artworkUrl)) },
        hero = HeroInfo(playlist.name, facts("Playlist", playlist.curator, songCount(playlist.trackCount).takeIf { playlist.trackCount > 0 }), playlist.description, playlist.artworkUrl),
        focusKey = focusKey,
        primary = primary,
        modifier = modifier,
    )
}

/** One of the user's playlists. Holding OK offers what can be done with it. */
@Composable
fun PlaylistCard(playlist: StaticPlaylist, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false) {
    val nav = LocalNavigator.current
    val actions = rememberActions()
    val artwork = LocalApi.current.flowArtworkPath(playlist.id, playlist.artworkRevision)
    val about = facts("Playlist", playlist.ownerUsername, songCount(playlist.trackCount))
    MediaCard(
        title = playlist.name,
        subtitle = about,
        artwork = artwork,
        placeholder = Icons.Playlists,
        onClick = { nav.push(Route.Playlist(playlist.id, playlist.name, isFlow = false)) },
        onLongClick = { actions.playlistMenu(playlist) },
        hero = HeroInfo(playlist.name, about, artwork = artwork),
        focusKey = focusKey,
        primary = primary,
        modifier = modifier,
    )
}

/** A playlist Aurral keeps filling by itself. */
@Composable
fun FlowCard(flow: Flow, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false) {
    val nav = LocalNavigator.current
    val artwork = LocalApi.current.flowArtworkPath(flow.id, flow.artworkRevision)
    val about = if (flow.enabled) "Flow" else "Flow • paused"
    MediaCard(
        title = flow.name,
        subtitle = about,
        artwork = artwork,
        placeholder = Icons.Playlists,
        onClick = { nav.push(Route.Playlist(flow.id, flow.name, isFlow = true)) },
        hero = HeroInfo(flow.name, about, "Aurral fills it with new music by itself.", artwork),
        focusKey = focusKey,
        primary = primary,
        modifier = modifier,
    )
}

/** "Album • 2026 • 12 songs", without whatever isn't known. */
internal fun facts(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(" • ")
