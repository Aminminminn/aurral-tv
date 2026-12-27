@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.nav.Route

/** The pages the top bar leads to. */
enum class BarTab(val route: Route, val label: String, val icon: ImageVector, val filled: ImageVector) {
    Home(Route.Home, "Home", Icons.Home, Icons.HomeFilled),
    Search(Route.Search, "Search", Icons.Search, Icons.SearchFilled),
    Library(Route.Library, "Library", Icons.Library, Icons.LibraryFilled),
    Settings(Route.Settings, "Settings", Icons.Settings, Icons.Settings),
}

/** What the top bar and the page under it know of each other. */
@Stable
class BarState {
    /** Whether the remote is in the bar. */
    var hasFocus by mutableStateOf(false)
        internal set

    /** Set by a page that fills the screen, as Now Playing does at rest. */
    var hidden by mutableStateOf(false)

    /** Counts key presses in the bar, for a page that hides it when the remote is left alone. */
    var presses by mutableIntStateOf(0)
        internal set

    internal val tabs = BarTab.entries.associateWith { FocusRequester() }

    /** Moves focus to the tab of [section]. */
    fun focus(section: Route): Boolean {
        val tab = BarTab.entries.firstOrNull { it.route == section } ?: BarTab.Home
        return runCatching { tabs.getValue(tab).requestFocus() }.getOrDefault(false)
    }
}

val LocalBar = staticCompositionLocalOf { BarState() }

/**
 * The bar over every page: the playing song at the left, the pages in the
 * middle, settings and who is listening at the right. Coming up from a page
 * lands on that page's own tab, and going down returns to where the page was.
 */
@Composable
fun TopBar(
    state: BarState,
    section: Route,
    onNowPlaying: Boolean,
    /** Whether [section]'s own page shows, rather than one opened from it. */
    onSection: Boolean,
    onOpen: (Route) -> Unit,
    onUser: () -> Unit,
    /** Focus back to the page. False when there is nowhere to go yet. */
    onDown: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(!state.hidden, modifier, enter = fadeIn(tween(200)), exit = fadeOut(tween(300))) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(BarBottom)
                .onFocusChanged { state.hasFocus = it.hasFocus }
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown) state.presses++
                    it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown && onDown()
                }
                .focusProperties {
                    onEnter = {
                        if (requestedFocusDirection == FocusDirection.Up && state.focus(section)) cancelFocusChange()
                    }
                    // Only down leads out. What a page has scrolled away is above the bar, out of sight.
                    onExit = { if (requestedFocusDirection in listOf(FocusDirection.Left, FocusDirection.Right, FocusDirection.Up)) cancelFocusChange() }
                }
                .focusGroup(),
        ) {
            Box(Modifier.padding(start = 48.dp, top = 40.dp)) { if (onNowPlaying) PlayingFrom() else MiniPlayer { onOpen(Route.NowPlaying) } }
            val color = if (state.hasFocus) AurralColors.Text else AurralColors.Subtle
            Row(Modifier.align(Alignment.TopCenter).padding(top = 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (tab in listOf(BarTab.Home, BarTab.Search, BarTab.Library)) {
                    Pressable({ onOpen(tab.route) }, Modifier.height(36.dp).focusRequester(state.tabs.getValue(tab)), label = "bar:${tab.name}") { focused ->
                        Row(
                            // The bar's outline sits on the edge of its pill, with no gap.
                            Modifier.fillMaxHeight().focusRing(focused, Round, gap = (-2).dp).padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Icon(if (onSection && section == tab.route) tab.filled else tab.icon, null, Modifier.size(17.dp), tint = color)
                            Text(tab.label, style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 52.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pressable(
                    { onOpen(Route.Settings) }, Modifier.size(36.dp).focusRequester(state.tabs.getValue(BarTab.Settings)), label = "bar:Settings",
                    contentAlignment = Alignment.Center,
                ) { focused ->
                    Box(Modifier.fillMaxSize().focusRing(focused, Round, gap = (-2).dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Settings, null, Modifier.size(17.dp), tint = if (section == Route.Settings) AurralColors.Text else color)
                    }
                }
                val name = LocalSession.current.displayName
                Pressable(onUser, Modifier.size(36.dp), label = "bar:User, $name") { focused ->
                    Box(Modifier.fillMaxSize().focusRing(focused, Round).background(AurralColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) {
                        Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** The song playing, on every page but its own. */
@Composable
private fun MiniPlayer(onClick: () -> Unit) {
    val player = LocalPlayer.current
    val track = player.current ?: return
    Pressable(onClick, Modifier.size(201.dp, 36.dp), label = "bar:Now playing") { focused ->
        Row(
            Modifier.fillMaxSize().focusRing(focused, 3.dp).clip(RoundedCornerShape(2.dp)).background(AurralColors.Surface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track.artworkUrl, Modifier.size(36.dp), sizeHint = 48.dp, placeholder = Icons.Note)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PlayingBars(player.isPlaying, Modifier.padding(end = 8.dp).size(11.dp, 10.dp))
        }
    }
}

/** On Now Playing, in the mini player's place: what the song is playing from. */
@Composable
private fun PlayingFrom() {
    val track = LocalPlayer.current.current ?: return
    val chosen by LocalApp.current.playingFrom.collectAsState()
    val from = chosen?.takeIf { track.key in it.keys }
    Row(Modifier.size(240.dp, 36.dp), verticalAlignment = Alignment.CenterVertically) {
        val art = Modifier.padding(start = 3.dp).size(36.dp)
        if (from?.favorites == true) FavoritesCover(art)
        else Artwork(from?.artwork ?: track.artworkUrl, art, sizeHint = 48.dp, placeholder = Icons.Note)
        Text(
            from?.label ?: track.album ?: track.artist,
            style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}
