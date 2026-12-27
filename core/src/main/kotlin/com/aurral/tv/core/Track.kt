package com.aurral.tv.core

import kotlinx.serialization.Serializable

/**
 * One thing the player can play: a Library track, a flow or playlist song, or
 * a 30-second preview clip of a song that isn't in the Library.
 *
 * Paths are as Aurral gives them: [streamPath] is relative to `/api`
 * (`/library/stream/…`, `/playlists/stream/…`), and [artworkUrl] and
 * [previewUrl] are either absolute or start with `/api/`. [AurralApi.resolve]
 * turns any of them into an absolute URL.
 */
@Serializable
data class Track(
    /** Unique within a queue's source: `lib:<id>`, `job:<id>` or `clip:<…>`. */
    val key: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val streamPath: String? = null,
    val previewUrl: String? = null,
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    /** The file's extension or codec, such as `flac` or `m4a`. */
    val format: String? = null,
    /** The file's bitrate, when Aurral has read it from a Library file. */
    val bitrateKbps: Int? = null,
    /** More about a Library file, for the song's About. */
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val fileSizeBytes: Long? = null,
    val fileName: String? = null,
    val artistMbid: String? = null,
    val albumMbid: String? = null,
    val trackMbid: String? = null,
    val libraryTrackId: String? = null,
    val libraryAlbumId: String? = null,
    val libraryArtistId: String? = null,
    /** What the favorites API addresses the song by, such as `song:mbid:…`. */
    val favoriteId: String? = null,
    /** A flow or playlist can opt out of listening history. */
    val reportPlays: Boolean = true,
) {
    val isPreview: Boolean get() = streamPath == null
    val isPlayable: Boolean get() = streamPath != null || previewUrl != null

    /**
     * How a saved queue names the song. The server can't place a playlist song it
     * already had in its Library by its playlist path, only by its Library path.
     */
    val queuePath: String?
        get() = streamPath?.let { path ->
            if (libraryTrackId != null && libraryAlbumId != null) "/library/stream/${urlSegment(libraryAlbumId)}/${urlSegment(libraryTrackId)}" else path
        }

    /** The Library album the song is played from, which a saved queue gives only in the path. */
    val playedFromAlbumId: String? get() = libraryAlbumId ?: streamPath?.let { LIBRARY_STREAM.find(it) }?.let { decodeSegment(it.groupValues[1]) }
}

private fun Double.toMillis(): Long? = takeIf { it > 0 }?.toLong()

/**
 * The file that represents a track on one album: an available file on that
 * album, then an available file on none, then any. Follows the server's
 * selectCanonicalFile.
 */
internal fun LibTrack.fileFor(albumId: String?): TrackFile? {
    val scoped = files.filter { it.albumId != null && it.albumId == albumId }
    val unscoped = files.filter { it.albumId == null }
    return scoped.firstOrNull { it.available }
        ?: unscoped.firstOrNull { it.available }
        ?: scoped.firstOrNull()
        ?: unscoped.firstOrNull()
}

/** The album a track streams from when none was asked for. */
internal fun LibTrack.streamAlbumId(): String? =
    files.firstOrNull { it.available && it.albumId != null }?.albumId ?: albums.firstOrNull()?.albumId

/**
 * A Library row as a playable track. `GET /api/library` sends files, not a
 * stream path, so the path is built here the way the server builds it for
 * `GET /api/library/tracks`.
 */
fun LibTrack.toTrack(album: LibAlbum? = null, albumId: String? = album?.id ?: streamAlbumId()): Track {
    val file = fileFor(albumId)
    val streamable = file?.available == true && albumId != null
    return Track(
        key = "lib:$id",
        title = title ?: "Unknown track",
        artist = artistName ?: album?.albumArtist ?: "Unknown artist",
        album = album?.title,
        streamPath = if (streamable) "/library/stream/${urlSegment(albumId!!)}/${urlSegment(id)}" else null,
        artworkUrl = album?.coverUrl ?: albumId?.let { "/api/library/albums/${urlSegment(it)}/cover" },
        durationMs = file?.durationMs?.toMillis(),
        // An .m4a can hold AAC or ALAC, and only the codec tells the player
        // whether it needs Aurral's FLAC copy.
        format = file?.quality?.format?.lowercase()?.takeIf { it == "alac" } ?: file?.format ?: file?.quality?.format?.lowercase(),
        // Aurral reports bits per second.
        bitrateKbps = file?.quality?.bitrate?.takeIf { it > 0 }?.let { Math.round(it / 1000).toInt() },
        sampleRateHz = file?.quality?.sampleRate?.takeIf { it > 0 }?.toInt(),
        bitDepth = file?.quality?.bitsPerSample?.takeIf { it > 0 }?.toInt(),
        fileSizeBytes = file?.size?.takeIf { it > 0 }?.toLong(),
        fileName = file?.path?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() },
        artistMbid = artistMbid,
        albumMbid = album?.releaseGroupMbid,
        trackMbid = mbid,
        libraryTrackId = id,
        libraryAlbumId = albumId,
        libraryArtistId = libraryArtistId ?: album?.artistId,
        favoriteId = identityKey?.let { favoriteEntityId("song", it) },
    )
}

/** A track in the shape radio returns. */
fun QueueTrack.toTrack(): Track = Track(
    key = if (libraryTrackId != null) "lib:$libraryTrackId" else "job:$id",
    title = title.ifBlank { "Unknown track" },
    artist = artist.ifBlank { "Unknown artist" },
    album = album,
    streamPath = streamPath,
    artworkUrl = artworkUrl,
    durationMs = durationMs,
    format = streamFormat,
    artistMbid = artistMbid,
    albumMbid = albumMbid,
    trackMbid = trackMbid,
    libraryTrackId = libraryTrackId,
    libraryAlbumId = libraryAlbumId,
    libraryArtistId = libraryArtistId,
)

/**
 * A flow or playlist song. A finished one plays its file; a `saved` one
 * (picked but not downloaded) redirects to its preview clip; others don't play.
 */
fun PlaylistJob.toTrack(recordHistory: Boolean = true): Track = Track(
    key = "job:$id",
    title = trackName.ifBlank { "Unknown track" },
    artist = artistName.ifBlank { "Unknown artist" },
    album = albumName,
    streamPath = if (status == "done") "/playlists/stream/${urlSegment(id)}" else null,
    previewUrl = if (status == "saved") "/api/playlists/stream/${urlSegment(id)}" else null,
    artworkUrl = artworkUrl ?: albumMbid?.let { releaseGroupCoverPath(it, artistName, albumName) },
    durationMs = durationMs,
    format = streamFormat,
    artistMbid = artistMbid,
    albumMbid = albumMbid,
    trackMbid = trackMbid,
    libraryTrackId = libraryTrackId,
    libraryAlbumId = libraryAlbumId,
    libraryArtistId = libraryArtistId,
    favoriteId = favoriteId,
    reportPlays = recordHistory,
)

fun BrowseTrack.toTrack(index: Int): Track =
    owned?.toTrack()?.copy(artworkUrl = owned.artworkUrl ?: artworkUrl)
        ?: Track(
            key = "clip:$index:$artistName:$trackName",
            title = trackName,
            artist = artistName,
            album = albumName,
            previewUrl = previewUrl,
            artworkUrl = artworkUrl,
            durationMs = durationMs,
            reportPlays = false,
        )

fun LibrarySearchTrack.toTrack(): Track = Track(
    key = "lib:$id",
    title = title,
    artist = artistName,
    album = albumTitle,
    streamPath = streamPath,
    artworkUrl = coverUrl,
    durationMs = durationMs,
    artistMbid = artistMbid,
    albumMbid = albumMbid,
    trackMbid = trackMbid,
    libraryTrackId = id,
    libraryAlbumId = libraryAlbumId,
    libraryArtistId = libraryArtistId,
)

fun PreviewTrack.toTrack(artistName: String, artistMbid: String?): Track = Track(
    key = "clip:$id",
    title = title,
    artist = artistName,
    album = album,
    previewUrl = previewUrl,
    artworkUrl = artworkUrl,
    durationMs = durationMs,
    artistMbid = artistMbid,
    albumMbid = albumMbid,
    trackMbid = trackMbid,
    reportPlays = false,
)

fun ReleaseGroupTrack.toTrack(release: ReleaseGroupDetails): Track = Track(
    key = "clip:$id",
    title = title,
    artist = release.artistName,
    album = release.title,
    previewUrl = previewUrl,
    artworkUrl = releaseGroupCoverPath(release.id, release.artistName, release.title),
    durationMs = length,
    artistMbid = release.artistMbid,
    albumMbid = release.id,
    trackMbid = id,
    reportPlays = false,
)

/** Server path of a release group's cover, which redirects to the image. */
fun releaseGroupCoverPath(mbid: String, artist: String? = null, title: String? = null): String {
    val query = buildList {
        if (!artist.isNullOrBlank()) add("artist=${urlQuery(artist)}")
        if (!title.isNullOrBlank()) add("title=${urlQuery(title)}")
    }
    val suffix = if (query.isEmpty()) "" else "?" + query.joinToString("&")
    return "/api/artists/release-group/${urlSegment(mbid)}/cover/image$suffix"
}

/** Server path of an artist's image by MBID: Library art, or a redirect. */
fun artistImagePath(mbid: String, width: Int = 512): String =
    "/api/artists/${urlSegment(mbid)}/image?w=$width"

/** A Library artist's picture. 404 when there is none. */
fun libraryArtistCoverPath(artistId: String): String = "/api/library/artists/${urlSegment(artistId)}/cover"

/** A song found in the catalogue: nothing to play, but it can be requested or opened. */
fun CatalogTrack.toTrack(): Track = Track(
    key = "cat:$id",
    title = title,
    artist = artistName,
    album = albumTitle,
    artworkUrl = coverUrl,
    artistMbid = artistMbid,
    albumMbid = albumMbid,
    trackMbid = id,
    reportPlays = false,
)

/**
 * Every playable song by an artist, album by album. The server has a list of
 * them, but only for artists with an MBID; for others, such as from files
 * without MusicBrainz tags, it is put together here.
 */
suspend fun AurralApi.artistSongs(mbid: String?, libraryId: String?): List<Track> {
    if (!mbid.isNullOrBlank()) return artistQueue(mbid).map { it.toTrack() }
    val id = libraryId ?: return emptyList()
    val albums = artistAlbums(id).second
    val order = albums.withIndex().associate { (index, album) -> album.id to index }
    val songs = mutableListOf<LibTrack>()
    var page = 1
    do {
        val result = library("tracks", page = page++, pageSize = 100, artistId = id, availableOnly = true)
        songs += result.tracks
    } while (result.hasMore && result.tracks.isNotEmpty())
    return songs
        .sortedWith(compareBy({ order[it.albums.firstOrNull()?.albumId] ?: albums.size }, { it.albums.firstOrNull()?.discNumber ?: 0 }, { it.albums.firstOrNull()?.trackNumber ?: 0 }))
        .map { song -> song.toTrack(albums.getOrNull(order[song.albums.firstOrNull()?.albumId] ?: -1)) }
        .filter { it.isPlayable }
}

/** By disc, then track number, on this album. */
fun List<LibTrack>.inAlbumOrder(albumId: String): List<LibTrack> = sortedWith(
    compareBy<LibTrack>(
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.discNumber ?: 1 },
        { track -> track.albums.firstOrNull { it.albumId == albumId }?.trackNumber ?: Int.MAX_VALUE },
    ),
)

/** An album's songs, for when only its ID is known. The songs don't say who their Library artist is; the album does. */
suspend fun AurralApi.albumSongs(albumId: String): List<Track> {
    val album = album(albumId)
    return albumTracks(albumId).inAlbumOrder(albumId).map { it.toTrack(album, albumId) }
}

/** The page's songs as tracks, each with its album (and so its artwork) from the same page. */
fun LibraryPage.toTracks(): List<Track> {
    val byId = albums.associateBy { it.id }
    return tracks.map { it.toTrack(byId[it.albums.firstOrNull()?.albumId]) }
}
