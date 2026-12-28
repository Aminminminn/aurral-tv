package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.LibAlbum
import com.aurral.tv.core.LibArtist
import com.aurral.tv.core.RadioArtist
import com.aurral.tv.core.ReleaseGroup
import com.aurral.tv.core.Track
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.artistSongs
import com.aurral.tv.core.favoriteEntityId
import com.aurral.tv.core.releaseGroupCoverPath
import com.aurral.tv.core.toTrack
import com.aurral.tv.data.query
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.components.Text
import com.aurral.tv.ui.nav.Route

private data class LibrarySide(val artistId: String?, val artist: LibArtist?, val albums: List<LibAlbum>)

@Composable
fun ArtistScreen(route: Route.Artist) {
    val actions = rememberActions()
    val favorites = LocalApp.current.favorites

    // The Library side: the artist's albums, found by Library id or, failing that, by MBID.
    val library = query("artist/lib/${route.libraryId}/${route.mbid}", staleMs = 30_000) { api ->
        val id = route.libraryId ?: route.mbid?.let { mbid ->
            runCatching { api.artistLookup(mbid) }.getOrNull()?.takeIf { it.exists }?.libraryArtistId
        }
        if (id == null) LibrarySide(null, null, emptyList())
        else api.artistAlbums(id).let { (artist, albums) -> LibrarySide(id, artist, albums) }
    }
    val lib = library.data
    val mbid = route.mbid ?: lib?.artist?.mbid

    // The catalogue side, from MusicBrainz and Last.fm through Aurral. Each part may fail alone.
    val details = if (mbid != null) query("artist/details/$mbid", staleMs = 10 * 60_000) { api -> api.artistDetails(mbid) } else null
    val popular = if (mbid != null) query("artist/popular/$mbid", staleMs = 10 * 60_000) { api ->
        api.withoutMissingPreviews(api.artistPreview(mbid, route.name).map { it.toTrack(route.name, mbid) })
    } else null
    val similar = if (mbid != null) query("artist/similar/$mbid", staleMs = 10 * 60_000) { api -> api.similarArtists(mbid) } else null

    if (lib == null) {
        if (library.error != null && details?.data == null) return ErrorView(library.error!!, library::refresh)
        if (library.loading) return Loading()
    }
    val libraryId = lib?.artistId
    val albums = lib?.albums.orEmpty()
    val name = lib?.artist?.displayName ?: details?.data?.name?.takeIf { it.isNotBlank() } ?: route.name
    val favoriteId = lib?.artist?.identityKey?.let { favoriteEntityId("artist", it) }
    val inLibrary = albums.isNotEmpty()
    val ownedGroups = albums.mapNotNull { it.releaseGroupMbid }.toSet()
    val ownedTitles = albums.map { titleKey(it.displayTitle) }.toSet()
    val discography = details?.data?.releaseGroups.orEmpty()
        .filter { it.id !in ownedGroups && titleKey(it.title) !in ownedTitles }
        .sortedByDescending { it.firstReleaseDate ?: "" }
    val catalogue = discography.groupBy { it.kind }
    val bio = details?.data?.let { it.bio ?: it.overview }?.takeIf { it.isNotBlank() }

    // Aurral calls every Library album an album, so its kind comes from the discography,
    // by release group or title; one the discography doesn't list is judged by its length.
    val allGroups = details?.data?.releaseGroups.orEmpty()
    val groupsById = allGroups.associateBy { it.id }
    val groupsByTitle = allGroups.groupBy { titleKey(it.title) }
    val owned = albums.groupBy { album ->
        val group = album.releaseGroupMbid?.let(groupsById::get)
            ?: album.mbid?.let(groupsById::get)
            ?: groupsByTitle[titleKey(album.displayTitle)]?.let { same -> same.firstOrNull { it.kind == kindByLength(album.trackCount) } ?: same.first() }
        group?.kind ?: kindByLength(album.trackCount)
    }
    // Only one kind needs no kind in its title.
    val ownedTitle: (ReleaseKind) -> String = { kind -> if (owned.size == 1) "In your Library" else "${kind.plural} in your Library" }

    val artwork = lib?.artist?.coverUrl ?: mbid?.let { artistImagePath(it) }
    val genres = details?.data?.genres?.take(3)?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
    val about = HeroInfo(name, facts("Artist", if (inLibrary) "${albumCount(albums.size)} in your Library" else "Not in your Library", genres), bio, artwork, person = true)
    val from = name to artwork
    val load: suspend (AurralApi) -> List<Track> = { api -> api.artistSongs(mbid, libraryId) }
    val player = LocalPlayer.current
    val top = popular?.data.orEmpty().filter { it.isPlayable }.take(5)
    val here = player.current?.let { song -> (libraryId != null && song.libraryArtistId == libraryId) || (mbid != null && song.artistMbid == mbid) } == true

    Box(Modifier.fillMaxSize()) {
        HeroArt(about)
        HeroText(about, dimmed = LocalBar.current.hasFocus)
        PinnedScrolling(ShelfPin) {
            val list = rememberLazyListState()
            LazyColumn(Modifier.padding(top = HeroListTop).fillMaxSize().underHero(list).startAtPrimary(), state = list, contentPadding = PaddingValues(bottom = 60.dp)) {
                item("buttons") {
                    Row(Modifier.fillMaxWidth().height(61.dp).padding(start = 51.dp, top = 5.dp).staysInRow(), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        PlayButton(
                            here && player.isPlaying,
                            {
                                when {
                                    here -> player.toggle()
                                    inLibrary -> actions.playLoaded(from = from, load = load)
                                    else -> actions.play(top, from = from)
                                }
                            },
                            size = 36.dp, focusKey = "artist:play", primary = true,
                        )
                        val plain = AurralColors.Clear
                        if (inLibrary && libraryId != null) {
                            RoundButton(Icons.Shuffle, "Shuffle", { actions.playLoaded(shuffle = true, from = from, load = load) }, size = 36.dp, container = plain, focusKey = "artist:shuffle")
                            RoundButton(Icons.Radio, "Start radio", { actions.radio(name, artists = listOf(RadioArtist(libraryId, mbid, name))) }, size = 36.dp, container = plain, focusKey = "artist:radio")
                        }
                        if (favoriteId != null) SaveButton(favoriteId in favorites, { actions.toggleFavorite(favoriteId, name) }, focusKey = "artist:save")
                        if (inLibrary && libraryId != null) {
                            RoundButton(Icons.Info, "About", { actions.aboutArtist(libraryId, name, albums) }, size = 36.dp, container = plain, focusKey = "artist:about")
                        }
                    }
                }

                top.forEachIndexed { index, track ->
                    item("popular:${track.key}", "song") {
                        Column {
                            if (index == 0) {
                                Text("Popular", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = ScreenPadding, bottom = 8.dp))
                            }
                            // Every song stops where the first does, under the heading.
                            Box(Modifier.wholeSection(above = 28.dp).padding(start = ScreenPadding, bottom = if (index == top.lastIndex) 24.dp else 12.dp).width(544.dp)) {
                                TrackRow(
                                    track,
                                    onClick = { actions.play(top, index, from = from) },
                                    onMore = { actions.trackMenu(track, top, index) },
                                    onSave = { actions.toggleFavorite(track.favoriteId, track.title) },
                                    showAlbum = true,
                                    focusKey = "artist:popular:$index",
                                )
                            }
                        }
                    }
                }

                for (kind in ReleaseKind.entries) {
                    val list = owned[kind] ?: continue
                    item("library:$kind", "shelf") {
                        Shelf(ownedTitle(kind)) {
                            items(list, key = { it.id }) { AlbumCard(it, "artist:album:${it.id}", showArtist = false, artistMbid = mbid) }
                        }
                    }
                }
                for (kind in ReleaseKind.entries) {
                    val list = catalogue[kind] ?: continue
                    item("catalogue:$kind", "shelf") { ReleaseShelf(if (inLibrary) "More ${kind.plural.replaceFirstChar { it.lowercase() }}" else kind.plural, list, name, mbid) }
                }

                val similarArtists = similar?.data.orEmpty()
                if (similarArtists.isNotEmpty()) {
                    item("similar", "shelf") {
                        Shelf("Fans also like") {
                            items(similarArtists, key = { it.id }) {
                                CatalogArtistCard(it.id, it.name, it.image, subtitle = null, focusKey = "artist:similar:${it.id}")
                            }
                        }
                    }
                }
                if (details?.loading == true && details.data == null) {
                    item("loading") {
                        Text("Looking up the discography…", style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseShelf(title: String, releases: List<ReleaseGroup>, artistName: String, artistMbid: String?) {
    val nav = LocalNavigator.current
    Shelf(title) {
        items(releases, key = { it.id }) { release ->
            MediaCard(
                title = release.title,
                subtitle = facts(release.year, release.secondaryTypes.firstOrNull() ?: release.primaryType),
                artwork = releaseGroupCoverPath(release.id, artistName, release.title),
                onClick = {
                    nav.push(Route.Album(releaseGroupMbid = release.id, title = release.title, artist = artistName, artistMbid = artistMbid))
                },
                focusKey = "artist:release:${release.id}",
            )
        }
    }
}

/** The shelves an artist's releases are sorted into, in page order. */
private enum class ReleaseKind(val plural: String) { Album("Albums"), SingleOrEP("Singles and EPs"), Other("Live, compilations and more") }

private val ReleaseGroup.kind: ReleaseKind
    get() = when {
        primaryType.equals("Compilation", true) || secondaryTypes.isNotEmpty() -> ReleaseKind.Other
        primaryType.equals("Album", true) -> ReleaseKind.Album
        primaryType.equals("EP", true) || primaryType.equals("Single", true) -> ReleaseKind.SingleOrEP
        else -> ReleaseKind.Other
    }

/** A guess for a Library album the discography doesn't list. */
private fun kindByLength(trackCount: Int) = when (trackCount) {
    in 1..6 -> ReleaseKind.SingleOrEP
    else -> ReleaseKind.Album
}

/** Titles compared without case, punctuation or spacing, so "miss me when you’re drunk" finds "Miss Me When You're Drunk". */
private fun titleKey(title: String) = title.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { title.lowercase() }

private fun albumCount(count: Int) = if (count == 1) "1 release" else "$count releases"
