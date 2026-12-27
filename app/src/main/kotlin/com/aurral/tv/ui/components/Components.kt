@file:OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)

package com.aurral.tv.ui.components

import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import coil3.compose.AsyncImage
import com.aurral.tv.core.Track
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer
import kotlinx.coroutines.delay

/** Where pages start on the left; the focused card of a shelf stays here. */
val ScreenPadding = 46.dp

/** The bottom of the top bar, which every page starts below. */
val BarBottom = 88.dp

/** A shelf's cards, seven and a bit to the screen. */
val CardSize = 106.dp
val CardGap = 20.dp

/** From one shelf's heading to the next one's. */
val ShelfPitch = 184.dp

/** Artwork that falls back to an icon on a tile when there is none. */
@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    sizeHint: Dp = 200.dp,
    placeholder: ImageVector = Icons.Album,
    shape: Shape = RectangleShape,
) {
    val api = LocalApi.current
    val px = with(LocalDensity.current) { sizeHint.roundToPx() }
    val resolved = remember(url, px) { artworkUrl(api, url, px) }
    var missing by remember(resolved) { mutableStateOf(resolved == null) }
    Box(
        modifier.then(if (shape == RectangleShape) Modifier else Modifier.clip(shape)).background(AurralColors.SurfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (missing) {
            Icon(placeholder, contentDescription = null, tint = AurralColors.Tertiary, modifier = Modifier.fillMaxSize(0.4f))
        } else {
            AsyncImage(
                model = resolved,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { missing = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The Favorites cover: a heart on Aurral's own colors. */
@Composable
fun FavoritesCover(modifier: Modifier = Modifier) {
    Box(modifier.background(favoritesBrush()), contentAlignment = Alignment.Center) {
        Icon(Icons.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.34f))
    }
}

/** What a card shows in place of artwork from the server. */
enum class Cover { Artwork, Favorites }

/**
 * A square (or round, for artists) picture with a title and a grey line under
 * it. On a page with a hero, [hero] is what that shows while this has focus.
 */
@Composable
fun MediaCard(
    title: String,
    subtitle: String?,
    artwork: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = CardSize,
    round: Boolean = false,
    placeholder: ImageVector = if (round) Icons.Person else Icons.Album,
    focusKey: String? = null,
    primary: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    hero: HeroInfo? = null,
    cover: Cover = Cover.Artwork,
) {
    val stage = LocalHero.current
    Pressable(
        onClick, modifier.width(width), onLongClick, focusKey = focusKey, primary = primary,
        onFocused = { if (hero != null) stage?.show(hero) },
    ) { focused ->
        Column {
            val art = Modifier.size(width).focusRing(focused, if (round) Round else 0.dp)
            when (cover) {
                Cover.Artwork -> Artwork(artwork, art, sizeHint = width, placeholder = placeholder, shape = if (round) CircleShape else RectangleShape)
                Cover.Favorites -> FavoritesCover(art)
            }
            Spacer(Modifier.height(5.dp))
            val align = if (round) TextAlign.Center else null
            RunningText(title, focused, MaterialTheme.typography.titleSmall, Modifier.fillMaxWidth(), textAlign = align)
            Text(
                subtitle.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = AurralColors.Subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = align,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * One line of text that runs past while [running], if it is longer than its
 * place. A text that fits is left alone: laying it out again each time focus
 * comes and goes takes a good part of a frame on a TV.
 */
@Composable
fun RunningText(text: String, running: Boolean, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, textAlign: TextAlign? = null) {
    var long by remember(text) { mutableStateOf(false) }
    val run = running && long
    Text(
        text,
        style = style,
        color = color,
        maxLines = 1,
        overflow = if (run) TextOverflow.Clip else TextOverflow.Ellipsis,
        textAlign = textAlign,
        onTextLayout = { if (!run && it.hasVisualOverflow) long = true },
        modifier = if (run) modifier.basicMarquee() else modifier,
    )
}

/** One of Home's shortcuts: a small cover with a title of up to two lines. */
@Composable
fun ShortcutTile(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: String? = null,
    icon: ImageVector? = null,
    cover: Cover = Cover.Artwork,
    focusKey: String? = null,
    primary: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    hero: HeroInfo? = null,
) {
    val stage = LocalHero.current
    val shape = RoundedCornerShape(3.dp)
    Pressable(
        onClick, modifier.size(200.dp, 48.dp), onLongClick, focusKey = focusKey, primary = primary,
        onFocused = { if (hero != null) stage?.show(hero) },
    ) { focused ->
        Row(Modifier.fillMaxSize().focusRing(focused, 3.dp).clip(shape).background(AurralColors.Surface), verticalAlignment = Alignment.CenterVertically) {
            when {
                cover == Cover.Favorites -> FavoritesCover(Modifier.size(48.dp))
                icon != null -> Box(Modifier.size(48.dp).background(AurralColors.SurfaceHigh), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = AurralColors.Text, modifier = Modifier.size(20.dp))
                }
                else -> Artwork(artwork, Modifier.size(48.dp), sizeHint = 48.dp)
            }
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

/**
 * A titled row of cards. The one in focus stays at the left margin and the row
 * slides under it; at its end, focus goes on to the last cards instead. Up and
 * down land on the card a row was left at.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Shelf(title: String, modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    // Coming into a shelf from above or below lands on its first card, not on
    // whichever card happens to sit nearest; coming back lands where you were.
    val first = remember { FocusRequester() }
    // The page gets the next shelf ready while nothing else happens, down to the cards that will show.
    val ahead = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 8) }
    val state = rememberLazyListState(prefetchStrategy = ahead)
    StayAtStart(state)
    Column(modifier.fillMaxWidth().wholeSection().staysInRow()) {
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, modifier = Modifier.padding(start = ScreenPadding))
        PinnedScrolling(ScreenPadding) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().focusRestorer(first),
                state = state,
                // Room for the outline above and below the cards.
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 8.dp, bottom = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(CardGap),
                content = { FirstItemScope(this, first).content() },
            )
        }
    }
}

/**
 * Keeps a row that is at its start there when something arrives in front, such
 * as an album just played. A list holds on to the item it showed first, which
 * would leave the new one out of sight to the left.
 */
@Composable
private fun StayAtStart(state: LazyListState) {
    LaunchedEffect(state) {
        var start: Any? = null
        snapshotFlow { state.layoutInfo.visibleItemsInfo }.collect { shown ->
            val first = shown.firstOrNull() ?: return@collect
            val before = shown.find { it.key == start }
            when {
                first.index == 0 && first.offset == 0 -> start = first.key
                // What was first is still in its place, but no longer the first.
                before != null && before.index > 0 && before.offset == 0 -> state.scrollToItem(0)
                else -> start = null
            }
        }
    }
}

/** Passes a shelf's items through, wrapping the very first in a group [first] can focus. */
private class FirstItemScope(private val scope: LazyListScope, private val first: FocusRequester) : LazyListScope by scope {
    private var claimed = false

    private fun claim(): Boolean = !claimed.also { claimed = true }

    // Every item is in a box, first or not: a card that got one only while it was
    // first would be made anew, and lose focus, when another arrived before it.
    private fun place(isFirst: Boolean): Modifier = if (isFirst) Modifier.focusRequester(first).focusGroup() else Modifier

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val place = place(claim())
        scope.item(key, contentType) { Box(place) { content() } }
    }

    override fun items(
        count: Int,
        key: ((index: Int) -> Any)?,
        contentType: (index: Int) -> Any?,
        itemContent: @Composable LazyItemScope.(index: Int) -> Unit,
    ) {
        val firstPlace = place(count > 0 && claim())
        scope.items(count, key, contentType) { index ->
            Box(if (index == 0) firstPlace else Modifier) { itemContent(index) }
        }
    }
}

/** A pill with a word in it. White when [emphasized], such as the choice that is on or the main one of a few. */
@Composable
fun ActionButton(
    label: String?,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    enabled: Boolean = true,
    focusKey: String? = null,
    primary: Boolean = false,
    tint: Color? = null,
    height: Dp = 36.dp,
    onFocused: (() -> Unit)? = null,
) {
    Pressable(onClick, modifier.height(height), enabled = enabled, focusKey = focusKey, primary = primary, onFocused = onFocused) { focused ->
        Row(
            Modifier
                .focusRing(focused, Round)
                .fillMaxHeight()
                .background(if (emphasized && enabled) Color.White else AurralColors.SurfaceHigh, CircleShape)
                .alpha(if (enabled) 1f else 0.4f)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val color = if (emphasized && enabled) Color.Black else AurralColors.Text
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = tint ?: color)
            if (label != null) Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
        }
    }
}

/** One of a row of choices, the one that is on filled white. */
@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, focusKey: String? = null, primary: Boolean = false) =
    ActionButton(label, icon, onClick, modifier, emphasized = selected, focusKey = focusKey, primary = primary, height = 32.dp)

/** A round button with only an icon. [label] is what it does, for a screen reader. */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 16.dp,
    container: Color = Color(0x8C303030),
    tint: Color = AurralColors.Text,
    enabled: Boolean = true,
    focusKey: String? = null,
    primary: Boolean = false,
    onFocused: (() -> Unit)? = null,
) {
    Pressable(onClick, modifier.size(size), enabled = enabled, focusKey = focusKey, primary = primary, label = label, onFocused = onFocused) { focused ->
        Box(
            Modifier.fillMaxSize().focusRing(focused, Round, gap = 1.5.dp).background(container, CircleShape).alpha(if (enabled) 1f else 0.4f),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize)) }
    }
}

/** The one button in the accent color: plays, or pauses what it played. */
@Composable
fun PlayButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, enabled: Boolean = true, focusKey: String? = null, primary: Boolean = false, white: Boolean = false, onFocused: (() -> Unit)? = null) =
    RoundButton(
        if (playing) Icons.Pause else Icons.Play, if (playing) "Pause" else "Play", onClick, modifier, size,
        iconSize = size * 0.38f,
        container = if (white) Color.White else AurralColors.Brand,
        tint = if (white) Color.Black else AurralColors.OnBrand,
        enabled = enabled, focusKey = focusKey, primary = primary, onFocused = onFocused,
    )

/** A plus, or a check on the accent color once it is a favorite. */
@Composable
fun SaveButton(saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 36.dp, container: Color = Color.Transparent, focusKey: String? = null, onFocused: (() -> Unit)? = null) {
    Pressable(onClick, modifier.size(size), focusKey = focusKey, label = if (saved) "Remove from favorites" else "Add to favorites", onFocused = onFocused) { focused ->
        Box(Modifier.fillMaxSize().focusRing(focused, Round, gap = 1.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
            if (saved) SavedMark() else Icon(Icons.AddCircle, null, tint = AurralColors.Text, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
fun SavedMark(modifier: Modifier = Modifier) {
    Box(modifier.size(15.dp).background(AurralColors.Brand, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Check, "Favorite", tint = AurralColors.OnBrand, modifier = Modifier.size(10.dp))
    }
}

/** Three bars that dance while the song plays and stand still while it is paused. */
@Composable
fun PlayingBars(moving: Boolean, modifier: Modifier = Modifier, color: Color = AurralColors.Brand) {
    val step = remember { mutableIntStateOf(0) }
    LaunchedEffect(moving) {
        // A dozen times a second reads as movement, and is a fifth of the drawing.
        while (moving) {
            delay(83)
            step.intValue += 1
        }
    }
    // In a layer of its own, so only the bars are drawn again.
    Box(modifier.size(13.dp, 12.dp).graphicsLayer {}.drawBehind {
        val bar = size.width / 4.4f
        for (i in 0..2) {
            val high = BARS[i][step.intValue % BARS[i].size] * size.height
            drawRect(color, Offset(i * bar * 1.7f, size.height - high), Size(bar, high))
        }
    })
}

private val BARS = listOf(
    floatArrayOf(0.45f, 0.6f, 0.8f, 1f, 0.9f, 0.7f, 0.5f, 0.35f, 0.3f),
    floatArrayOf(1f, 0.85f, 0.65f, 0.5f, 0.4f, 0.55f, 0.75f),
    floatArrayOf(0.7f, 0.5f, 0.35f, 0.5f, 0.75f, 0.95f, 1f, 0.85f),
)

/** How wide the picture in a song's row is: the band an album's rows have, or a square. */
val AlbumThumb = 112.dp
val SquareThumb = 64.dp

/**
 * One song in a list: its cover, title and artist. The row in focus is filled,
 * and has Save and More to its right. The playing song is in the accent color,
 * with moving bars; OK pauses it rather than starting it over.
 */
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    thumb: Dp = SquareThumb,
    height: Dp = 63.dp,
    showAlbum: Boolean = false,
    /** What fills [thumb] beside a cover narrower than it. */
    band: Color? = null,
    focusKey: String? = null,
    primary: Boolean = false,
    onMore: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    status: String? = null,
    focusRequester: FocusRequester? = null,
) {
    val player = LocalPlayer.current
    val playing = player.current?.key == track.key
    val saved = track.favoriteId in LocalApp.current.favorites
    var here by remember { mutableStateOf(false) }
    val fill = AurralColors.SurfaceHigh
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .onFocusChanged { here = it.hasFocus }
            .drawBehind {
                if (!here) return@drawBehind
                val from = thumb.toPx() - 4.dp.toPx()
                drawRoundRect(fill, Offset(from, 0f), Size(size.width - from, size.height), CornerRadius(4.dp.toPx()))
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Pressable(
            onClick = if (playing) ({ player.toggle() }) else onClick,
            onLongClick = onMore,
            modifier = Modifier.weight(1f).fillMaxHeight().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            focusKey = focusKey,
            primary = primary,
        ) { focused ->
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(thumb).fillMaxHeight().focusRing(focused).background(band ?: AurralColors.Surface), contentAlignment = Alignment.Center) {
                    Artwork(track.artworkUrl, Modifier.size(height), sizeHint = height, placeholder = Icons.Note)
                }
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f).alpha(if (track.isPlayable && !track.isPreview) 1f else 0.5f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (playing) {
                            PlayingBars(player.isPlaying)
                            Spacer(Modifier.width(6.dp))
                        }
                        RunningText(track.title, focused, MaterialTheme.typography.titleLarge, color = if (playing) AurralColors.Brand else AurralColors.Text)
                    }
                    Text(
                        listOfNotNull(status, track.artist, track.album?.takeIf { showAlbum && it.isNotBlank() }).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AurralColors.Subtle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // Save is centred 97 from the row's right edge, More 41.
        Box(Modifier.width(120.dp).fillMaxHeight()) {
            val saveAt = Modifier.align(Alignment.CenterStart).offset(x = 5.dp)
            if (here && onSave != null && track.favoriteId != null) SaveButton(saved, onSave, saveAt)
            else if (saved) Box(saveAt.size(36.dp), contentAlignment = Alignment.Center) { SavedMark() }
            if (here && onMore != null) {
                RoundButton(Icons.More, "More", onMore, Modifier.align(Alignment.CenterEnd).offset(x = (-23).dp), size = 36.dp, iconSize = 18.dp, container = Color.Transparent)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(top = 16.dp, bottom = 6.dp))
}

/** A page's name, at the left under the top bar. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.fillMaxWidth())
}
