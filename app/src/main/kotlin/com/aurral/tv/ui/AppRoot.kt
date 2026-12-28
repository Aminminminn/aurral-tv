package com.aurral.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import com.aurral.tv.aurralApp
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Navigator
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.nav.rememberNavigator
import com.aurral.tv.ui.screens.*
import kotlinx.coroutines.delay

/** Signed out, the connect flow; signed in, the app. */
@Composable
fun AppRoot(player: PlayerController, nowPlayingRequests: Int) {
    val app = LocalContext.current.aurralApp
    val session by app.store.session.collectAsState()
    val api by app.api.collectAsState()
    val menu = remember { MenuHost() }

    CompositionLocalProvider(LocalApp provides app, LocalPlayer provides player, LocalMenu provides menu) {
        // The window has the page's color already; painting it again would cost every frame.
        Box(Modifier.fillMaxSize()) {
            val signedIn = session
            val currentApi = api
            val askWho by app.askWhoIsListening.collectAsState()
            if (signedIn == null || currentApi == null) {
                KeyboardLift { FocusScreen { ConnectScreen() } }
            } else if (askWho) {
                WhoIsListeningScreen(signedIn) { app.askWhoIsListening.value = false }
            } else {
                // Refresh what the server says about itself and this account; a
                // session the server no longer knows signs out here.
                LaunchedEffect(currentApi) {
                    runCatching { currentApi.bootstrap() }.onSuccess { boot ->
                        if (signedIn.token != null && boot.authRequired && boot.user == null) {
                            app.signOut(remote = false, reason = "Your session ended. Sign in again.")
                        } else {
                            app.updateSession {
                                it.copy(
                                    user = boot.user ?: it.user,
                                    features = boot.api?.features ?: it.features,
                                    serverVersion = boot.appVersion ?: it.serverVersion,
                                )
                            }
                        }
                    }
                }
                // Another user or server starts afresh at Home: open screens hold
                // ids that mean something else, or nothing, on the new one.
                androidx.compose.runtime.key(signedIn.serverUrl, signedIn.user?.username) {
                    val nav = rememberNavigator()
                    LaunchedEffect(nowPlayingRequests) {
                        if (nowPlayingRequests > 0 && player.hasQueue) nav.push(Route.NowPlaying)
                    }
                    CompositionLocalProvider(LocalApi provides currentApi, LocalSession provides signedIn, LocalNavigator provides nav) {
                        val request by app.voiceRequest.collectAsState()
                        val actions = rememberActions()
                        LaunchedEffect(request) {
                            request?.let(actions::playSpoken)
                            app.voiceRequest.value = null
                        }
                        com.aurral.tv.data.WatchLibrary()
                        AppShell(nav, player)
                    }
                }
            }
            WatchForUpdates()
            MenuDialog(menu)
            ToastHost(app.toaster)
        }
    }
}

/** Every page, under one top bar. */
@Composable
private fun AppShell(nav: Navigator, player: PlayerController) {
    val focusReturn = remember { FocusReturn() }
    val bar = remember { BarState() }
    val savedKeys = remember { mutableSetOf<String>() }
    val actions = rememberActions()
    val focusManager = LocalFocusManager.current

    // Whether Home was come to with Back from the top bar, where focus then stays.
    var stayInBar by remember { mutableStateOf(false) }

    // Back walks the pages opened. From a main page it goes up to the top bar, then Home, and from there leaves the app.
    BackHandler(enabled = nav.stack.size > 1 || nav.current != Route.Home || !bar.hasFocus) {
        when {
            nav.stack.size > 1 -> nav.pop()
            !bar.hasFocus -> bar.focus(nav.current)
            else -> {
                stayInBar = true
                nav.select(Route.Home)
                bar.focus(Route.Home)
            }
        }
    }

    val holder = rememberSaveableStateHolder()
    // Library opens afresh each time it is chosen from the bar, while Back from an album still returns to that album.
    var libraryVisit by rememberSaveable { mutableIntStateOf(0) }
    fun stateKey(index: Int) = nav.keyOf(index) + if (nav.stack[index] == Route.Library) "#$libraryVisit" else ""
    fun open(route: Route) {
        stayInBar = false
        when {
            route == Route.NowPlaying -> nav.push(route)
            // Already there: just hand focus back to the page.
            nav.stack.size == 1 && nav.current == route -> focusReturn.restoreNow()
            else -> {
                if (route == Route.Library) libraryVisit++
                nav.select(route)
            }
        }
    }
    val content: @Composable () -> Unit = {
        val index = nav.stack.lastIndex
        val key = stateKey(index)
        // Drop the saved state of screens that have left the stack.
        LaunchedEffect(nav.stack.size, key) {
            val live = nav.stack.indices.map(::stateKey).toSet()
            savedKeys.retainAll { k -> (k in live).also { if (!it) holder.removeState(k) } }
            savedKeys.add(key)
        }
        holder.SaveableStateProvider(key) {
            Box(Modifier.motionIn(key, durationMs = 160)) {
                FocusScreen(stayOut = stayInBar && nav.current == Route.Home) { Screen(nav.current) }
            }
        }
    }

    UpdatePrompt(calm = nav.stack.size == 1 && nav.current == Route.Home && !player.isPlaying)

    // Something always has focus: a page whose item in focus went away gives it to another, or to the top bar.
    var anyFocus by remember { mutableStateOf(false) }
    LaunchedEffect(anyFocus, nav.stack.size) {
        if (anyFocus) return@LaunchedEffect
        delay(1_500)
        while (!focusReturn.restoreNow() && !bar.focus(nav.section)) delay(500)
    }

    CompositionLocalProvider(LocalFocusReturn provides focusReturn, LocalBar provides bar) {
        Box(
            Modifier
                .fillMaxSize()
                .onFocusChanged { anyFocus = it.hasFocus }
                .onPreviewKeyEvent { event -> mediaKey(event, player, actions) }
                .onKeyEvent { event ->
                    val direction = directionOf(event.key) ?: return@onKeyEvent false
                    // Taken even when there is nowhere to go. Otherwise Android would look for something itself.
                    if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                    true
                },
        ) {
            KeyboardLift(content)
            TopBar(
                bar,
                section = nav.section,
                onNowPlaying = nav.current == Route.NowPlaying,
                onSection = nav.current == nav.section,
                onOpen = ::open,
                onUser = switchUserMenu(),
                onDown = focusReturn::restoreNow,
            )
        }
    }
}

private fun directionOf(key: Key): FocusDirection? = when (key) {
    Key.DirectionUp -> FocusDirection.Up
    Key.DirectionDown -> FocusDirection.Down
    Key.DirectionLeft -> FocusDirection.Left
    Key.DirectionRight -> FocusDirection.Right
    else -> null
}

/**
 * The remote's media keys, on every page. A Fire TV remote has no Next or
 * Previous; its fast forward and rewind do that. With nothing in the queue
 * they are kept from whichever other app played last, and Play carries on
 * where the listener left off.
 */
private fun mediaKey(event: KeyEvent, player: PlayerController, actions: Actions): Boolean {
    val act: () -> Unit = when (event.key) {
        Key.MediaPlayPause -> ({ if (player.hasQueue) player.toggle() else actions.resume() })
        Key.MediaPlay -> ({ if (!player.hasQueue) actions.resume() else if (!player.isPlaying) player.toggle() })
        Key.MediaPause -> ({ if (player.isPlaying) player.toggle() })
        Key.MediaNext, Key.MediaFastForward -> player::next
        Key.MediaPrevious, Key.MediaRewind -> player::previous
        else -> return false
    }
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) act()
    return true
}

@Composable
private fun Screen(route: Route) {
    when (route) {
        Route.Home -> HomeScreen()
        Route.Search -> SearchScreen()
        Route.Library -> LibraryScreen()
        Route.Favorites -> FavoritesScreen()
        Route.Activity -> ActivityScreen()
        Route.Settings -> SettingsScreen()
        Route.NowPlaying -> NowPlayingScreen()
        is Route.Album -> AlbumScreen(route)
        is Route.Artist -> ArtistScreen(route)
        is Route.Playlist -> PlaylistScreen(route)
        is Route.BrowsePlaylist -> BrowsePlaylistScreen(route)
        is Route.Genre -> GenreScreen(route)
        is Route.Category -> CategoryScreen(route)
        is Route.SettingsPage -> SettingsPageScreen(route)
    }
}
