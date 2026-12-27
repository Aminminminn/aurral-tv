package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import com.aurral.tv.core.Track
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.components.*

/** What an album's or playlist's page has at its left. */
class CollectionInfo(
    val title: String,
    /** The artist, or whose playlist it is. */
    val by: String?,
    /** Such as "Album • 2026 • 12 songs". */
    val facts: String,
    val artwork: String?,
    val placeholder: ImageVector = Icons.Album,
    val cover: Cover = Cover.Artwork,
    /** Whether the cover shows faintly behind the songs, as it does for a playlist. */
    val backdrop: Boolean = false,
)

/**
 * An album or playlist: its cover, title and buttons stay at the left while
 * its [songs] go past at the right, the one in focus halfway up the screen.
 * [buttons] go before the Play button, which has focus as the page opens and
 * pauses what it started.
 */
@Composable
fun CollectionPage(
    info: CollectionInfo,
    tracks: List<Track>,
    onPlay: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    songs: LazyListScope.() -> Unit,
) {
    val player = LocalPlayer.current
    val here = player.current != null && tracks.any { it.key == player.current?.key }
    Box(Modifier.fillMaxSize()) {
        if (info.backdrop) HeroArt(HeroInfo(info.title, artwork = info.artwork, cover = info.cover), strength = if (info.cover == Cover.Favorites) 0.35f else 0.9f, soft = true)
        Column(Modifier.padding(start = ScreenPadding, top = 168.dp).width(273.dp)) {
            val art = Modifier.padding(start = 67.dp).size(144.dp)
            if (info.cover == Cover.Favorites) FavoritesCover(art) else Artwork(info.artwork, art, sizeHint = 144.dp, placeholder = info.placeholder)
            Spacer(Modifier.height(30.dp))
            Text(info.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!info.by.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(info.by, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(9.dp))
            Text(info.facts, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(start = 4.dp, top = 11.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
                Spacer(Modifier.weight(1f))
                PlayButton(
                    here && player.isPlaying, { if (here) player.toggle() else onPlay() },
                    focusKey = "collection:play", primary = true,
                )
            }
        }
        val state = rememberLazyListState()
        val first = remember { FocusRequester() }
        CentredScrolling {
            LazyColumn(
                // Over a picture the list is a layer of its own, which needs room for the outline of what has focus.
                Modifier.padding(start = 346.dp, top = BarBottom).width(564.dp).fillMaxHeight().fadeTop(20.dp, overPicture = info.backdrop) { state.canScrollBackward }
                    // From the buttons, to the song left last, or else the first.
                    .focusRestorer(first),
                state = state,
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 36.dp, bottom = 60.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) { FirstRow(this, first).songs() }
        }
        Box(Modifier.padding(start = 909.dp, top = BarBottom + 36.dp).width(2.dp).height(392.dp).scrollbar(state))
    }
}

/** Passes a list's songs through, with [first] on the first of them. */
internal class FirstRow(private val scope: LazyListScope, val first: FocusRequester) : LazyListScope by scope

/** Where a list is, and how much of it shows, once it is longer than the screen. */
private fun Modifier.scrollbar(state: LazyListState): Modifier = drawBehind {
    val info = state.layoutInfo
    val shown = info.visibleItemsInfo
    if (shown.isEmpty() || !(state.canScrollBackward || state.canScrollForward)) return@drawBehind
    val row = shown.first().size + info.mainAxisItemSpacing
    val whole = (info.totalItemsCount * row).toFloat()
    val length = (size.height * info.viewportSize.height / whole).coerceIn(size.height * 0.08f, size.height)
    val gone = state.firstVisibleItemIndex * row + state.firstVisibleItemScrollOffset
    val most = (whole + info.beforeContentPadding + info.afterContentPadding - info.viewportSize.height).coerceAtLeast(1f)
    drawRoundRect(Color.White, Offset(0f, (size.height - length) * (gone / most).coerceIn(0f, 1f)), Size(size.width, length), CornerRadius(size.width / 2))
}

/** The songs of a [CollectionPage]. */
fun LazyListScope.trackList(
    keyPrefix: String,
    tracks: List<Track>,
    onPlay: (Int) -> Unit,
    onMenu: (Int) -> Unit,
    onSave: (Int) -> Unit,
    thumb: Dp = SquareThumb,
    band: Color? = null,
    showAlbum: Boolean = false,
    status: (Track) -> String? = { null },
) {
    itemsIndexed(tracks, key = { index, track -> "$keyPrefix:$index:${track.key}" }, contentType = { _, _ -> "song" }) { index, track ->
        TrackRow(
            track,
            onClick = { onPlay(index) },
            onMore = { onMenu(index) },
            onSave = { onSave(index) },
            thumb = thumb,
            band = band,
            showAlbum = showAlbum,
            focusKey = "$keyPrefix:$index",
            focusRequester = (this@trackList as? FirstRow)?.first?.takeIf { index == 0 },
            status = status(track),
        )
    }
}

fun totalLength(tracks: List<Track>): String? {
    val ms = tracks.sumOf { it.durationMs ?: 0L }
    if (ms <= 0) return null
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} hr ${minutes % 60} min" else "$minutes min"
}

fun songCount(count: Int) = if (count == 1) "1 song" else "$count songs"
