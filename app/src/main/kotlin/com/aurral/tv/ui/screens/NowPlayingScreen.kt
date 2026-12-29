package com.aurral.tv.ui.screens

import android.content.Intent
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.components.Text
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.Lyrics
import com.aurral.tv.core.Track
import com.aurral.tv.core.artistImagePath
import com.aurral.tv.core.formatDuration
import com.aurral.tv.core.libraryArtistCoverPath
import com.aurral.tv.core.lineAt
import com.aurral.tv.data.query
import com.aurral.tv.playback.SHIELD_SOUND_SETTING
import com.aurral.tv.playback.Sleep
import com.aurral.tv.playback.SoundFix
import com.aurral.tv.playback.SoundPath
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.playback.minutesLeft
import com.aurral.tv.playback.rememberPlaybackPosition
import com.aurral.tv.playback.soundCheck
import com.aurral.tv.playback.soundPath
import com.aurral.tv.ui.*
import com.aurral.tv.ui.components.*
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class Panel { None, Lyrics, Queue }

private data class LyricsResult(val lyrics: Lyrics?)

/** How long the controls stay after the last press. */
private const val CONTROLS_MS = 5_000L

/** Where the cover's top is with nothing else on screen, and how far it moves up to make room for the controls. */
private val RestingTop = 406.dp
private val ControlsRise = 142.dp

/** How much further the page goes up to show who the artist is. */
private val AboutRise = 267.dp

/** Every Android TV lays out at 960 × 540 dp, whatever its resolution. */
private val ScreenHeight = 540.dp

/**
 * The song playing. Left alone it is the artist's photo, with the cover and
 * title in a corner. Any key brings the controls, which go again after a few
 * seconds or with Back; the queue and the lyrics open over the photo's right
 * side. Untouched for minutes, it dims to a drifting cover to spare the TV.
 */
@Composable
fun NowPlayingScreen() {
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val track = player.current
    if (track == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyView("Nothing is playing", "Pick an album, a playlist or Your Radio to start.")
            ActionButton("Back", null, { nav.pop() }, focusKey = "np:back", primary = true)
        }
        return
    }
    val app = LocalApp.current
    val api = LocalApi.current
    val bar = LocalBar.current
    val menu = LocalMenu.current
    val settings by app.store.settings.collectAsState()
    val look by app.store.appearance.collectAsState()

    var panel by rememberSaveable { mutableStateOf(Panel.None) }
    var controls by remember { mutableStateOf(true) }
    var about by remember { mutableStateOf(false) }
    // Focus goes back to the button that opened a panel when it closes.
    val playFocus = remember { FocusRequester() }
    val lyricsFocus = remember { FocusRequester() }
    val queueFocus = remember { FocusRequester() }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val close = {
        returnTo = if (panel == Panel.Lyrics) lyricsFocus else queueFocus
        panel = Panel.None
        controls = true
    }
    LaunchedEffect(returnTo) {
        val target = returnTo ?: return@LaunchedEffect
        target.askUntilTaken()
        returnTo = null
    }

    var presses by remember { mutableIntStateOf(0) }
    // The key that woke the screen does nothing else, however long it's held.
    var woke by remember { mutableStateOf<Key?>(null) }
    var idle by remember { mutableStateOf(false) }
    val inMenu = menu.isOpen

    // The controls go once the remote is left alone, and with them the top bar, which gives focus back first.
    LaunchedEffect(controls, presses, bar.presses, panel, inMenu, player.playRequested) {
        if (!controls || panel != Panel.None || inMenu || !player.playRequested) return@LaunchedEffect
        delay(CONTROLS_MS)
        playFocus.askUntilTaken()
        controls = false
    }
    SideEffect { bar.hidden = panel != Panel.None || !controls || about }
    DisposableEffect(bar) { onDispose { bar.hidden = false } }

    val idleAfter = settings.idleAfterSeconds
    val watching = idleAfter > 0 && panel != Panel.Lyrics && !inMenu
    // The TV would dim or start its screensaver when no key is pressed for a while. Not over
    // the idle screen, nor on the way to it, while music plays; paused, the TV may rest.
    // Nor over lyrics, which are meant to be read.
    KeepScreenOn(if (panel == Panel.Lyrics) settings.keepScreenOnWithLyrics else watching && player.underWay)
    // Play or pause from a phone brings the player back too, as the remote's buttons do.
    LaunchedEffect(watching, idleAfter, presses, bar.presses, player.playRequested) {
        idle = false
        if (!watching) return@LaunchedEffect
        delay(idleAfter * 1_000L)
        idle = true
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AurralColors.Background)
            .onPreviewKeyEvent { event ->
                val fresh = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                if (fresh) {
                    val asleep = idle || (!controls && panel == Panel.None)
                    // Back means what it always does, except over the idle screen.
                    woke = event.key.takeIf { asleep && it !in MediaKeys && (idle || it != Key.Back) }
                    presses += 1
                    idle = false
                    if (woke != null && panel == Panel.None) controls = true
                    // These go to the player by themselves; the rest of the TV's buttons say so as they're used.
                    if (event.key in MediaKeys) app.controlledFrom.value = null
                }
                event.key == woke
            },
    ) {
        ArtistPhoto(track, show = !look.hidePhoto)
        val dark by animateFloatAsState(if (controls && panel == Panel.None) 0.72f else 0f, tween(250), label = "dark")
        Box(
            Modifier.fillMaxSize().drawBehind {
                // Light words are lost on a light photo, so the corner they are in is always a little darker.
                drawRect(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), center = Offset(0f, size.height), radius = size.width * 0.6f))
                drawRect(AurralColors.Background, alpha = dark)
            },
        )

        val raised by animateFloatAsState(if (controls && panel == Panel.None) 1f else 0f, tween(280, easing = FastOutSlowInEasing), label = "raised")
        val lower by animateFloatAsState(if (about && controls && panel == Panel.None) 1f else 0f, tween(320, easing = FastOutSlowInEasing), label = "about")
        SongTitle(
            track,
            Modifier.padding(start = 48.dp, top = RestingTop).graphicsLayer {
                translationY = -raised * ControlsRise.toPx() - lower * AboutRise.toPx()
                alpha = 1f - lower
            },
        )
        if (panel == Panel.None) {
            // As tall as what it holds: Android 9 leaves out text cut with an ellipsis when it lies outside its layer.
            Box(
                Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(ScreenHeight + AboutRise)
                    .graphicsLayer { alpha = raised; translationY = (1f - raised) * 24.dp.toPx() - lower * AboutRise.toPx() },
            ) {
                Controls(track, controls, playFocus, lyricsFocus, queueFocus, barAlpha = { 1f - lower }, onPanel = { panel = it })
                AboutArtist(track, Modifier.padding(start = 48.dp, top = 481.dp).onFocusChanged { about = it.hasFocus })
            }
        }
        // The panel that is open, or the one sliding away after it closes.
        var shown by remember { mutableStateOf(Panel.Queue) }
        if (panel != Panel.None) shown = panel
        AnimatedVisibility(
            visible = panel != Panel.None,
            modifier = Modifier.align(Alignment.CenterEnd).width(333.dp).fillMaxHeight(),
            enter = slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(220)),
            exit = slideOutHorizontally(tween(180)) { it / 3 } + fadeOut(tween(140)),
        ) {
            Box(
                Modifier.fillMaxSize().background(Color(0xE6121212))
                    // The player beside a panel has nothing to go to.
                    .onKeyEvent { it.key == Key.DirectionLeft || it.key == Key.DirectionRight },
            ) {
                when (shown) {
                    Panel.Lyrics -> LyricsPanel(track)
                    else -> QueuePanel()
                }
            }
        }
        AnimatedVisibility(rememberServerLost(), Modifier.align(Alignment.TopCenter).padding(top = 92.dp), enter = fadeIn(tween(300)), exit = fadeOut(tween(300))) {
            Notice(Icons.Offline, if (player.isPlaying && !track.isPreview) "Can't reach your server. Playing what's already loaded." else "Can't reach your server. Trying again…")
        }
        IdleNowPlaying(track, idle, settings.idleDrift, settings.idleBrightness)
    }
    BackHandler(enabled = panel != Panel.None) { close() }
    // Back takes the controls away first, unless the music is paused, when they stay.
    BackHandler(enabled = panel == Panel.None && controls && player.playRequested && !bar.hasFocus) { playFocus.tryRequest(); controls = false }
    // Where Back doesn't arrive as a key.
    BackHandler(enabled = idle) { presses += 1; idle = false }
}

private fun FocusRequester.tryRequest(): Boolean = runCatching { requestFocus() }.getOrDefault(false)

/** The artist's photo over the whole screen; their Library cover, or the album cover's colors, without one. */
@Composable
private fun ArtistPhoto(track: Track, show: Boolean) {
    val api = LocalApi.current
    val candidates = remember(track.libraryArtistId, track.artistMbid, track.artist) {
        listOfNotNull(
            track.artistMbid?.let { artistImagePath(it, 1280) },
            track.libraryArtistId?.let { libraryArtistCoverPath(it) },
        ).mapNotNull { artworkUrl(api, it, 1280) }
    }
    var failed by remember(candidates) { mutableIntStateOf(0) }
    val url = candidates.getOrNull(failed)
    if (!show) return
    CoverBackdrop(track.artworkUrl, api)
    Crossfade(candidates to url, Modifier.fillMaxSize(), tween(700), label = "photo") { (of, photo) ->
        if (photo != null) SharpeningPhoto(photo, onError = { if (of === candidates) failed += 1 })
    }
}

/** The photo at [url], with a larger version coming up over it if it is too small for the screen and there is one. */
@Composable
internal fun SharpeningPhoto(url: String, onError: () -> Unit) {
    val context = LocalContext.current
    val large = LocalApp.current.largePictures
    val width = context.resources.displayMetrics.widthPixels.coerceAtMost(1920)
    val larger by produceState(large.known(url, width), url) { if (value == null) value = large.find(url, width) }
    var arrived by remember(larger) { mutableStateOf(false) }
    val over by animateFloatAsState(if (arrived) 1f else 0f, tween(500), label = "larger photo")
    if (over < 1f) Photo(url, onError = onError)
    larger?.let { address ->
        // As much memory as the covers of a few shelves, which would have to make room for it.
        val request = remember(address) { ImageRequest.Builder(context).data(address).memoryCachePolicy(CachePolicy.READ_ONLY).build() }
        Photo(request, Modifier.graphicsLayer { alpha = over; compositingStrategy = CompositingStrategy.ModulateAlpha }, onSuccess = { arrived = true })
    }
}

@Composable
private fun Photo(model: Any, modifier: Modifier = Modifier, onSuccess: () -> Unit = {}, onError: () -> Unit = {}) {
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = BiasAlignment(0f, 2 * FACE_TOP - 1),
        onSuccess = { onSuccess() },
        onError = { onError() },
        modifier = modifier.fillMaxSize(),
    )
}

/** The cover with the title and artist to its right, and whatever else has to be said about the song now. */
@Composable
private fun SongTitle(track: Track, modifier: Modifier) {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val waiting by app.waitingForServer.collectAsState()
    val controller by app.controlledFrom.collectAsState()
    Row(modifier.height(88.dp).width(820.dp)) {
        Artwork(track.artworkUrl, Modifier.size(88.dp), sizeHint = 128.dp, placeholder = Icons.Note)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
            val (note, color) = when {
                waiting -> "Waiting for your server" to AurralColors.Warning
                player.error != null -> player.error.orEmpty() to AurralColors.Error
                controller != null -> "Controlled from ${controller!!.name}" to AurralColors.Subtle
                track.isPreview -> "Preview" to AurralColors.Subtle
                else -> null to AurralColors.Subtle
            }
            if (note != null) Text(note, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.title, style = MaterialTheme.typography.displaySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 1.dp))
        }
    }
}

@Composable
private fun Controls(
    track: Track,
    active: Boolean,
    playFocus: FocusRequester,
    lyricsFocus: FocusRequester,
    queueFocus: FocusRequester,
    barAlpha: () -> Float,
    onPanel: (Panel) -> Unit,
) {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val nav = LocalNavigator.current
    val menu = LocalMenu.current
    val actions = rememberActions()
    val settings by app.store.settings.collectAsState()
    val look by app.store.appearance.collectAsState()
    val waiting by app.waitingForServer.collectAsState()
    val path = rememberSoundPath()
    Box(Modifier.fillMaxWidth().height(ScreenHeight).graphicsLayer { alpha = barAlpha() }) {
        val saveFocus = remember { FocusRequester() }
        val moreFocus = remember { FocusRequester() }
        val favoriteId = track.favoriteId
        if (favoriteId != null) {
            SaveButton(
                favoriteId in app.favorites, { actions.toggleFavorite(favoriteId, track.title) },
                Modifier.padding(start = 868.dp, top = 308.dp).focusRequester(saveFocus), size = 40.dp, container = Color(0x8C303030), focusKey = "np:save",
            )
        }
        PlayButton(
            player.isPlaying || waiting, { player.clearError(); player.toggle() },
            Modifier.padding(start = 51.dp, top = 371.dp).focusRequester(playFocus), size = 36.dp, white = true, focusKey = "np:toggle", primary = true,
        )
        SeekBar(active, playFocus, Modifier.padding(start = 107.dp, top = 377.dp).width(805.dp))
        Row(Modifier.padding(start = 50.dp, top = 420.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Up from these goes to Play, not to whichever part of the long bar is nearest.
            val up = Modifier.focusProperties { up = playFocus }
            RoundButton(Icons.Previous, "Previous", player::previous, up, focusKey = "np:prev")
            RoundButton(Icons.Next, "Next", player::next, up, focusKey = "np:next")
            RoundButton(Icons.Shuffle, if (player.shuffled) "Shuffle is on" else "Shuffle", player::toggleShuffle, up, tint = if (player.shuffled) AurralColors.Brand else AurralColors.Text, focusKey = "np:shuffle")
            RoundButton(
                if (player.repeatMode == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, "Repeat", player::cycleRepeat, up,
                tint = if (player.repeatMode != Player.REPEAT_MODE_OFF) AurralColors.Brand else AurralColors.Text, focusKey = "np:repeat",
            )
            RoundButton(Icons.More, "More", {
                actions.trackMenu(track, extra = listOfNotNull(
                    MenuItem("Sleep timer", Icons.Timer) { sleepMenu(menu, app) },
                    soundCheck(app, track, player.currentUsesFlacCopy(), path)?.let { check ->
                        MenuItem("Sound quality", Icons.Equalizer) {
                            menu.show(
                                check.title,
                                buildList {
                                    if (SoundFix.App in check.fixes) add(MenuItem("Open Playback settings", Icons.Settings) { nav.push(Route.SettingsPage(PAGE_PLAYBACK)) })
                                    if (SoundFix.Device in check.fixes) add(MenuItem("Open the TV's settings", Icons.Settings) {
                                        runCatching { app.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    })
                                    add(MenuItem("Close", Icons.Close) {})
                                },
                                fileDetails(track) + listOfNotNull(app.audioOutput?.let { "Sent to Android" to it }) + check.details,
                            )
                        }
                    },
                ))
            }, up.focusRequester(moreFocus), iconSize = 18.dp, focusKey = "np:more")
            SleepButton(sleepLabel(), moreFocus, { sleepMenu(menu, app) }, up)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(end = 51.dp, top = 420.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            ActionButton("Lyrics", Icons.Lyrics, { onPanel(Panel.Lyrics) }, Modifier.focusRequester(lyricsFocus), height = 40.dp, focusKey = "np:lyrics")
            ActionButton("Queue", Icons.Queue, { onPanel(Panel.Queue) }, Modifier.focusRequester(queueFocus), height = 40.dp, focusKey = "np:queue")
            ActionButton("Dark mode", Icons.Moon, { app.store.updateAppearance { it.copy(hidePhoto = !it.hidePhoto) } }, height = 40.dp, tint = if (look.hidePhoto) AurralColors.Brand else null, focusKey = "np:dark")
        }
    }
}

/**
 * Says when the sleep timer stops the music, while it is on. It outlives the
 * timer until focus is on to [next]: gone from under the listener, it would
 * leave the remote with nothing.
 */
@Composable
internal fun SleepButton(left: String?, next: FocusRequester, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(left) }
    var inFocus by remember { mutableStateOf(false) }
    LaunchedEffect(left) {
        if (left == null && inFocus) next.askUntilTaken()
        shown = left
    }
    val text = left ?: shown ?: return
    ActionButton(text, Icons.Timer, onClick, modifier.onFocusChanged { inFocus = it.hasFocus }, height = 40.dp, tint = AurralColors.Brand, focusKey = "np:sleep")
}

/** When the sleep timer stops the music, kept up to date; null while it is off. */
@Composable
private fun sleepLabel(): String? {
    val app = LocalApp.current
    val sleep by app.sleepTimer.set.collectAsState()
    val left by produceState(0L, sleep) {
        while (true) {
            value = (sleep as? Sleep.After)?.let(app.sleepTimer::left) ?: return@produceState
            delay(1_000)
        }
    }
    return when (sleep) {
        null -> null
        Sleep.EndOfSong -> "End of song"
        is Sleep.After -> if (left > 0) minutesText(minutesLeft(left)) else "Stopping"
    }
}

private fun minutesText(minutes: Int) = if (minutes == 60) "1 hour" else "$minutes min"

/** How long the music plays on for, for whoever falls asleep to it. */
private fun sleepMenu(menu: MenuHost, app: AurralTvApp) {
    val timer = app.sleepTimer
    val on = timer.set.value
    menu.show(
        "Sleep timer",
        buildList {
            if (on != null) add(MenuItem("Turn off the timer", Icons.Close) { timer.turnOff(); app.toaster.show("The music plays on.") })
            for (minutes in listOf(15, 30, 60)) {
                val text = if (minutes == 60) "1 hour" else "$minutes minutes"
                add(MenuItem(text, Icons.Timer) { timer.stopAfter(minutes); app.toaster.show("The music stops in $text.") })
            }
            add(MenuItem("End of this song", Icons.Note) { timer.stopAfterSong(); app.toaster.show("The music stops after this song.") })
        },
        listOfNotNull(on?.let { "Stops" to if (it is Sleep.After) "In ${minutesText(minutesLeft(timer.left(it)))}" else "After this song" }),
    )
}

/**
 * The progress bar. In focus, Left and Right move ten seconds a press, and
 * faster when held; the song goes there once the presses stop, or at once
 * with OK. It only moves while [active], when it can be seen.
 */
@Composable
private fun SeekBar(active: Boolean, playFocus: FocusRequester, modifier: Modifier) {
    val player = LocalPlayer.current
    val duration = player.durationMs.takeIf { it > 0 } ?: player.current?.durationMs ?: 0L
    var focused by remember { mutableStateOf(false) }
    var target by remember(player.current?.key) { mutableStateOf<Long?>(null) }
    var position by remember { mutableLongStateOf(player.position()) }
    LaunchedEffect(player.current?.key, player.jumps, active, player.isPlaying) {
        while (active) {
            position = player.position()
            // Half a pixel of a four-minute song goes by in this time.
            delay(150)
        }
    }
    LaunchedEffect(target) {
        val to = target ?: return@LaunchedEffect
        delay(500)
        player.moveTo(to)
        // Until the player is there, the bar would jump back to where it was.
        delay(400)
        target = null
    }
    fun move(direction: Int, repeats: Int) {
        if (duration <= 0 || !player.canMove) return
        // Held, the presses come many times a second, in steps that cross a long mix as fast as a song.
        val step = if (repeats > 0) maxOf(3_000L, duration / 60) else 10_000L
        // Short of the very end, which would skip to the next song.
        target = ((target ?: player.position()) + direction * step).coerceIn(0, (duration - 1_000).coerceAtLeast(0))
    }
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .rememberFocus("np:seek")
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    val down = event.type == KeyEventType.KeyDown
                    when (event.key) {
                        Key.DirectionLeft -> { if (down) move(-1, event.nativeKeyEvent.repeatCount); true }
                        Key.DirectionRight -> { if (down) move(1, event.nativeKeyEvent.repeatCount); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (down && event.nativeKeyEvent.repeatCount == 0) {
                                val to = target
                                if (to != null) player.moveTo(to) else player.toggle()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .semantics { contentDescription = "Position in the song" }
                .focusable()
                .graphicsLayer {}
                .drawBehind {
                    val at = if (duration > 0) ((target ?: position).toFloat() / duration).coerceIn(0f, 1f) else 0f
                    val mid = size.height / 2
                    val line = (if (focused) 4.dp else 2.dp).toPx()
                    drawLine(Color.White.copy(alpha = 0.28f), Offset(0f, mid), Offset(size.width, mid), line, StrokeCap.Round)
                    if (at > 0f) drawLine(Color.White, Offset(0f, mid), Offset(size.width * at, mid), line, StrokeCap.Round)
                    if (focused) drawCircle(Color.White, 7.dp.toPx(), Offset(size.width * at, mid))
                },
        )
        Row(Modifier.fillMaxWidth().offset(y = (-5).dp)) {
            val at = target ?: position
            Text(formatDuration(at), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            if (duration > 0) Text("-" + formatDuration((duration - at).coerceAtLeast(0)), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Who the artist is, under the controls. */
@Composable
private fun AboutArtist(track: Track, modifier: Modifier) {
    val actions = rememberActions()
    val mbid = track.artistMbid
    val details = if (mbid != null) query("artist/details/$mbid", staleMs = 10 * 60_000) { api -> api.artistDetails(mbid) }.data else null
    Column(modifier) {
        Text("About the artist", style = MaterialTheme.typography.titleLarge, modifier = Modifier.alpha(0.85f))
        Row(Modifier.padding(top = 10.dp)) {
            val photo = mbid?.let { artistImagePath(it) } ?: track.libraryArtistId?.let { libraryArtistCoverPath(it) }
            Artwork(photo, Modifier.size(289.dp, 234.dp), sizeHint = 289.dp, placeholder = Icons.Person, shape = RoundedCornerShape(8.dp))
            Column(Modifier.padding(start = 20.dp, top = 36.dp).width(500.dp)) {
                Text(track.artist, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val genres = details?.genres?.take(3)?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
                if (!genres.isNullOrBlank()) Text(genres, style = MaterialTheme.typography.labelLarge, color = AurralColors.Subtle)
                (details?.bio ?: details?.overview)?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = HeroBody, color = AurralColors.Subtle, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                }
                ActionButton("Go to artist", null, { actions.openArtist(track) }, Modifier.padding(top = 16.dp), focusKey = "np:artist")
            }
        }
    }
}

@Composable
private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(
        Modifier.background(AurralColors.Toast, RoundedCornerShape(4.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = AurralColors.Warning)
        Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** These work the player from the idle screen too, rather than only waking it. */
private val MediaKeys = setOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaNext, Key.MediaPrevious, Key.MediaFastForward, Key.MediaRewind, Key.MediaStop)

/**
 * Whether the server has stopped answering, asked only while Now Playing is
 * on screen. One missed answer, or a few seconds of Wi-Fi trouble, isn't
 * enough: it takes three in a row, at least ten seconds from first to last.
 * Any answer at all, even an error, means it's there.
 */
@Composable
private fun rememberServerLost(): Boolean {
    val api = LocalApi.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var lost by remember(api) { mutableStateOf(false) }
    LaunchedEffect(api, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Coming back to the app starts over: a TV that just woke may not have its network yet.
            lost = false
            var missed = 0
            while (true) {
                val answered = try {
                    api.bootstrap()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    (e as? ApiException)?.status != 0
                }
                missed = if (answered) 0 else missed + 1
                if (answered) lost = false else if (missed >= 3) lost = true
                delay(if (answered) 20_000 else 5_000)
            }
        }
    }
    return lost
}

@Composable
private fun PanelTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 37.dp, top = 38.dp))

/**
 * The lyrics, with the line being sung in the middle. Up and Down pick
 * another line, and OK sings from there; left alone for a while, they follow
 * the song again. It is one stop for the remote, however many lines there are.
 */
@Composable
private fun LyricsPanel(track: Track) {
    val player = LocalPlayer.current
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val loaded = query("lyrics/${track.key}", staleMs = 60 * 60_000) { api -> LyricsResult(api.lyrics(track)) }
    val lyrics = loaded.data?.lyrics
    val lines = lyrics?.lines.orEmpty()
    val synced = lyrics?.synced == true
    val position = rememberPlaybackPosition(player)
    val current = lyrics?.lineAt(position) ?: -1
    var picked by remember(track.key) { mutableStateOf<Int?>(null) }
    val state = rememberLazyListState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.askUntilTaken() }
    LaunchedEffect(picked, if (picked == null) current else null, lines.size) {
        val line = picked ?: current
        if (synced && line in lines.indices) state.centerOn(line)
    }
    LaunchedEffect(picked) {
        if (picked == null) return@LaunchedEffect
        delay(8_000)
        picked = null
    }
    fun step(by: Int) {
        if (lines.isEmpty()) return
        if (synced) picked = ((picked ?: current) + by).coerceIn(lines.indices)
        else scope.launch { state.animateScrollBy(with(density) { (by * 110).dp.toPx() }) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onFocusChanged { FocusLog.write("np:lyrics-panel", it.isFocused) }
            .onKeyEvent { event ->
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    Key.DirectionUp -> { if (down) step(-1); true }
                    Key.DirectionDown -> { if (down) step(1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down && event.nativeKeyEvent.repeatCount == 0) {
                            val line = picked?.let(lines::getOrNull)
                            val start = line?.start
                            if (start != null) player.seekTo(start) else player.toggle()
                            picked = null
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        PanelTitle("Lyrics")
        when {
            loaded.data == null && loaded.error != null -> EmptyView("Couldn't load lyrics")
            loaded.data == null -> Loading(holdFocus = false)
            lines.isEmpty() -> EmptyView("No lyrics for this song")
            else -> LazyColumn(
                Modifier.padding(top = 10.dp).fillMaxSize(),
                state = state,
                contentPadding = PaddingValues(start = 27.dp, end = 30.dp, top = 12.dp, bottom = if (synced) 220.dp else 40.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(lines) { index, line ->
                    Text(
                        line.value.ifBlank { "♪" },
                        style = MaterialTheme.typography.headlineSmall,
                        color = when {
                            !synced || index == current -> AurralColors.Text
                            index < current -> AurralColors.Tertiary
                            else -> AurralColors.Subtle
                        },
                        modifier = Modifier.fillMaxWidth().focusRing(index == picked, 4.dp, gap = (-2).dp).padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/**
 * The song playing and what comes after it. OK on a song plays it. Holding OK
 * offers to move or remove it: Up and Down then carry it along the queue, and
 * OK or Back leaves it there.
 */
@Composable
private fun QueuePanel() {
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val from by LocalApp.current.playingFrom.collectAsState()
    val queue = player.queue
    val ids = player.entryIds
    val state = rememberLazyListState()
    val currentFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    var moving by remember { mutableStateOf<String?>(null) }
    // Whether OK went down since the move began: its release then ends the move.
    var pressed by remember { mutableStateOf(false) }
    // The song to put focus on after a change to the queue, or NOW.
    var focusId by remember { mutableStateOf<String?>(null) }
    val rowFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { currentFocus.askUntilTaken() }

    /** A queue entry's place in the list: after the heading, the song playing, and the heading over the rest. */
    fun row(index: Int) = if (index <= player.index) 0 else index - player.index + 1
    LaunchedEffect(focusId, ids) {
        val id = focusId ?: return@LaunchedEffect
        val at = ids.indexOf(id)
        if (at > player.index) {
            withFrameNanos {}
            // Only rows on screen can take focus.
            if (state.layoutInfo.visibleItemsInfo.none { it.index == row(at) }) state.scrollToItem((row(at) - 1).coerceAtLeast(0))
            rowFocus.askUntilTaken()
        } else {
            withFrameNanos {}
            if (state.layoutInfo.visibleItemsInfo.none { it.index == 0 }) state.scrollToItem(0)
            currentFocus.askUntilTaken()
        }
        focusId = null
    }
    val movingAt = moving?.let(ids::indexOf) ?: -1
    // Its turn to play, or its removal from the phone, ends the move.
    LaunchedEffect(movingAt, player.index) { if (moving != null && movingAt <= player.index) moving = null }
    BackHandler(enabled = moving != null) { moving = null }

    Column(Modifier.fillMaxSize()) {
        PanelTitle("Queue")
        PinnedScrolling(120.dp) {
            LazyColumn(Modifier.padding(top = 10.dp).fillMaxSize(), state = state, contentPadding = PaddingValues(start = 37.dp, end = 48.dp, top = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(3.5.dp)) {
                item("now") {
                    Column {
                        Text("Now playing", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val track = player.current
                            if (track != null) {
                                QueueRow(
                                    track, playing = true, onClick = player::toggle, onMore = null, focusKey = "np:q:now",
                                    modifier = Modifier.weight(1f).focusRequester(currentFocus).onKeyEvent {
                                        it.key == Key.DirectionRight && (it.type != KeyEventType.KeyDown || skipFocus.tryRequest())
                                    },
                                )
                            }
                            RoundButton(
                                Icons.Next, "Next", player::next,
                                Modifier.focusRequester(skipFocus).onKeyEvent { it.key == Key.DirectionLeft && (it.type != KeyEventType.KeyDown || currentFocus.tryRequest()) },
                                focusKey = "np:q:next",
                            )
                        }
                    }
                }
                val upcoming = queue.size - 1 - player.index
                item("next") {
                    Row(Modifier.padding(top = 6.dp).height(26.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val label = from?.takeIf { source -> queue.getOrNull(player.index + 1)?.key in source.keys }?.label
                        Text(
                            if (upcoming <= 0) "Nothing after this" else if (label != null) "Next from $label" else "Next up",
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        if (upcoming > 0) {
                            ActionButton("Clear", null, {
                                menu.show(if (upcoming == 1) "Clear the song up next?" else "Clear the $upcoming songs up next?", listOf(
                                    MenuItem("Clear", Icons.Close) { focusId = NOW; player.clearUpcoming() },
                                    MenuItem("Cancel", null) {},
                                ))
                            }, height = 24.dp, focusKey = "np:q:clear")
                        }
                    }
                }
                if (upcoming > 0) items(upcoming, key = { ids.getOrNull(player.index + 1 + it) ?: it }, contentType = { "song" }) { place ->
                    val index = player.index + 1 + place
                    val track = queue.getOrNull(index) ?: return@items
                    val id = ids.getOrNull(index)
                    val held = id != null && id == moving
                    QueueRow(
                        track,
                        playing = false,
                        held = held,
                        onClick = { player.skipTo(index); focusId = NOW },
                        onMore = {
                            menu.show(track.title, listOfNotNull(
                                MenuItem("Play now", Icons.Play) { player.skipTo(index); focusId = NOW },
                                MenuItem("Play next", Icons.PlayNext) { player.move(index, player.index + 1); focusId = id }.takeIf { place > 0 },
                                MenuItem("Move", Icons.Sort) { pressed = false; moving = id }.takeIf { upcoming > 1 },
                                MenuItem("Remove from queue", Icons.Close) {
                                    focusId = ids.getOrNull(index + 1) ?: ids.getOrNull(index - 1)
                                    player.removeAt(index)
                                },
                            ))
                        },
                        focusKey = "np:q:${id ?: index}",
                        modifier = Modifier
                            .animateItem(fadeInSpec = null, fadeOutSpec = null)
                            .then(if (id != null && id == focusId) Modifier.focusRequester(rowFocus) else Modifier)
                            .onPreviewKeyEvent { event ->
                                if (!held) return@onPreviewKeyEvent false
                                val down = event.type == KeyEventType.KeyDown
                                when (event.key) {
                                    Key.DirectionUp -> { if (down && place > 0) player.move(index, index - 1); true }
                                    Key.DirectionDown -> { if (down && place < upcoming - 1) player.move(index, index + 1); true }
                                    Key.DirectionLeft, Key.DirectionRight -> true
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                        if (down) pressed = true else if (pressed) moving = null
                                        true
                                    }
                                    else -> false
                                }
                            },
                    )
                }
            }
        }
    }
}

/** In place of a queue entry: the song playing, whichever that is. */
private const val NOW = "now"

@Composable
private fun QueueRow(track: Track, playing: Boolean, onClick: () -> Unit, onMore: (() -> Unit)?, focusKey: String, modifier: Modifier = Modifier, held: Boolean = false) {
    val player = LocalPlayer.current
    Pressable(onClick, modifier.fillMaxWidth().height(56.dp).padding(start = 3.dp), onLongClick = onMore, focusKey = focusKey) { focused ->
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(98.dp, 56.dp).focusRing(focused, 1.dp).background(AurralColors.Surface), contentAlignment = Alignment.Center) {
                Artwork(track.artworkUrl, Modifier.size(56.dp), sizeHint = 56.dp, placeholder = Icons.Note)
                if (playing && focused) {
                    Box(Modifier.fillMaxSize().background(Color(0x80000000)), contentAlignment = Alignment.Center) {
                        Icon(if (player.isPlaying) Icons.Pause else Icons.Play, null, Modifier.size(20.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, color = if (playing) AurralColors.Brand else AurralColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (held) "▲ ▼ moves, OK drops" else track.artist, style = MaterialTheme.typography.bodyMedium, color = if (held) AurralColors.Brand else AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Glides the item at [index] to the middle of the list, or as near as the list's start allows. */
internal suspend fun LazyListState.centerOn(index: Int) {
    // Just opened, the list has no size yet.
    snapshotFlow { layoutInfo.viewportSize.height }.first { it > 0 }
    fun item() = layoutInfo.visibleItemsInfo.find { it.index == index }
    // How tall a line is shows only once it's on screen.
    if (item() == null) animateScrollToItem(index, -layoutInfo.viewportSize.height / 2)
    val line = item() ?: return
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    animateScrollBy(line.offset + line.size / 2f - middle)
}

/** What the device does with the sound, read again when its settings or outputs change. */
@Composable
private fun rememberSoundPath(): SoundPath {
    val app = LocalApp.current
    var path by remember { mutableStateOf(soundPath(app)) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val setting = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) { path = soundPath(app) }
        }
        val outputs = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { path = soundPath(app) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { path = soundPath(app) }
        }
        val audio = app.getSystemService(AudioManager::class.java)
        app.contentResolver.registerContentObserver(Settings.Global.getUriFor(SHIELD_SOUND_SETTING), false, setting)
        audio?.registerAudioDeviceCallback(outputs, main)
        onDispose {
            app.contentResolver.unregisterContentObserver(setting)
            audio?.unregisterAudioDeviceCallback(outputs)
        }
    }
    return path
}

/** Keeps the TV from dimming or starting its screensaver while [on]. One place decides for the whole screen: the last to say so wins. */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
