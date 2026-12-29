package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.focusRing
import com.aurral.tv.ui.components.fadeTop
import com.aurral.tv.ui.components.Pressable
import com.aurral.tv.ui.components.CentredScrolling
import com.aurral.tv.ui.components.BarBottom
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import com.aurral.tv.ui.components.ScreenTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import com.aurral.tv.ui.components.Text
import com.aurral.tv.BuildConfig
import com.aurral.tv.core.normalizeDiscoverLayout
import com.aurral.tv.data.Updater
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.offerUpdate
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.launch

/** The list of settings pages, then About and signing out. */
@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val session = LocalSession.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val nav = LocalNavigator.current
    val user = session.user
    val scrobbling = if (user != null) query("settings/scrobbling", staleMs = 30_000) { it.scrobbleStatus() } else null
    val layout = query("discover-layout", staleMs = 5 * 60_000) { it.discoverLayout() }
    val settings by app.store.settings.collectAsState()

    SettingsList {
        item("title") { PageTitle("Settings") }
        item("account") {
            SettingRow(
                "Account",
                value = user?.username ?: "Sign-in is off",
                icon = Icons.Person,
                onClick = { nav.push(Route.SettingsPage(PAGE_ACCOUNT)) },
                focusKey = "settings:account",
                primary = true,
                opensPage = true,
            )
        }
        if (user != null) {
            item("listening") {
                val status = scrobbling?.data
                val linked = listOfNotNull(
                    "ListenBrainz".takeIf { status?.listenbrainz?.connected == true },
                    "Koito".takeIf { status?.koito?.connected == true },
                )
                SettingRow(
                    "Listening",
                    value = if (status == null) null else if (linked.isEmpty()) "Not connected" else "Scrobbling to ${linked.joinToString(" and ")}",
                    body = "ListenBrainz and Koito: scrobbling and listening history",
                    icon = Icons.Radio,
                    onClick = { nav.push(Route.SettingsPage(PAGE_LISTENING)) },
                    focusKey = "settings:listening",
                    opensPage = true,
                )
            }
        }
        item("playback") {
            SettingRow(
                "Playback",
                value = settings.streamFormat?.let { "${it.uppercase()} • ${settings.streamKbps} kbps" } ?: "Original quality",
                body = "Crossfade, quality, loudness levelling, autoplay",
                icon = Icons.Play,
                onClick = { nav.push(Route.SettingsPage(PAGE_PLAYBACK)) },
                focusKey = "settings:playback",
                opensPage = true,
            )
        }
        item("appearance") {
            val look by app.store.appearance.collectAsState()
            SettingRow(
                "Appearance",
                value = accentName(look.accent),
                body = "The accent color, for what is playing or switched on",
                icon = Icons.Palette,
                onClick = { nav.push(Route.SettingsPage(PAGE_APPEARANCE)) },
                focusKey = "settings:appearance",
                opensPage = true,
            )
        }
        item("idle") {
            SettingRow(
                "Idle screen",
                value = idleSummary(settings.idleAfterSeconds),
                body = "When Now Playing dims, how much, and how far the cover drifts",
                icon = Icons.Moon,
                onClick = { nav.push(Route.SettingsPage(PAGE_IDLE)) },
                focusKey = "settings:idle",
                opensPage = true,
            )
        }
        item("home") {
            val shown = (layout.data ?: normalizeDiscoverLayout(null)).count { it.enabled && it.id in HOME_SECTIONS }
            SettingRow(
                "Home screen",
                value = "$shown of ${HOME_SECTIONS.size} rows",
                body = "Which of Aurral's Discover rows Home shows",
                icon = Icons.Home,
                onClick = { nav.push(Route.SettingsPage(PAGE_HOME)) },
                focusKey = "settings:home",
                opensPage = true,
            )
        }
        item("downloads") {
            SettingRow(
                "Downloads",
                body = "What Aurral is fetching for your Library, and what it fetched lately",
                icon = Icons.Download,
                onClick = { nav.push(Route.Activity) },
                focusKey = "settings:downloads",
                opensPage = true,
            )
        }
        item("server") {
            SettingRow(
                "Server",
                value = session.serverUrl.removePrefix("http://").removePrefix("https://"),
                body = if (user?.isAdmin == true) "Scan the Library, proxy headers" else "Proxy headers",
                icon = Icons.Library,
                onClick = { nav.push(Route.SettingsPage(PAGE_SERVER)) },
                focusKey = "settings:server",
                opensPage = true,
            )
        }

        item("about-title") { SectionTitle("About") }
        item("version") {
            SettingRow(
                "Aurral for TV ${BuildConfig.VERSION_NAME}",
                value = session.serverVersion?.let { "Server: Aurral $it" },
                body = "An unofficial client for Aurral, built on Aurral TV by hjman65. Hold OK on any song, album or artist for more options.",
                onClick = null,
                focusKey = "settings:version",
            )
        }
        item("updates") { UpdateRow() }
        item("autoupdate") {
            val automatic by app.store.autoUpdate.collectAsState()
            SettingSwitch(
                "Automatic updates",
                "Looks for a new version on GitHub, downloads it, and asks before installing.",
                automatic, "settings:autoupdate", onChange = app.store::setAutoUpdate,
            )
        }
        item("licences") {
            SettingRow(
                "Licences",
                body = "Aurral's logo and the open-source libraries this app is built with, and their licences.",
                onClick = { nav.push(Route.SettingsPage(PAGE_LICENCES)) },
                focusKey = "settings:licences",
                opensPage = true,
            )
        }
        item("switchuser") {
            val accounts by app.store.accounts.collectAsState()
            SettingRow(
                "Switch user",
                value = accounts.size.takeIf { it > 0 }?.let { if (it == 1) "1 other user" else "$it other users" },
                body = "Change to another person's Aurral account, on this server or another one. You stay signed in, so switching back needs no password.",
                icon = Icons.Person,
                onClick = switchUserMenu(),
                focusKey = "settings:switchuser",
            )
        }
        item("signout") {
            SettingRow(
                if (user == null) "Disconnect" else "Sign out",
                icon = Icons.Close,
                destructive = true,
                onClick = {
                    menu.show(
                        if (user == null) "Disconnect from ${session.serverUrl}?" else "Sign out of ${session.serverUrl}?",
                        listOf(
                            MenuItem(if (user == null) "Disconnect" else "Sign out", Icons.Close) {
                                player.stop()
                                app.scope.launch { app.signOut() }
                            },
                            MenuItem("Cancel", null) {},
                        ),
                    )
                },
                focusKey = "settings:signout",
            )
        }
    }
}

/** Looks for a new version now, or installs the one that was found. */
@Composable
private fun UpdateRow() {
    val updater = LocalApp.current.updater
    val menu = LocalMenu.current
    val state by updater.state.collectAsState()
    val (title, body) = when (val now = state) {
        Updater.State.Idle -> "Check for updates" to "Looks for a new version on GitHub."
        Updater.State.Checking -> "Checking for updates…" to "Asking GitHub for the latest version."
        is Updater.State.UpToDate -> "Up to date" to "${now.version} is the latest version. Press OK to check again."
        is Updater.State.Downloading -> "Downloading ${now.version}…" to "You can carry on meanwhile."
        is Updater.State.Ready -> "Install ${now.update.version}" to "The new version is ready. Music stops while it installs."
        is Updater.State.Installing -> "Installing ${now.version}…" to "Say yes if the TV asks."
        is Updater.State.Failed -> "Couldn't update" to now.message
    }
    SettingRow(
        title, "settings:updates",
        onClick = {
            when (val now = state) {
                is Updater.State.Ready -> menu.offerUpdate(updater, now.update)
                Updater.State.Idle, is Updater.State.UpToDate, is Updater.State.Failed -> updater.check()
                else -> Unit
            }
        },
        value = (state as? Updater.State.Downloading)?.let { "${it.percent} %" },
        body = body,
        icon = Icons.Download,
    )
}

internal const val PAGE_ACCOUNT = "account"
internal const val PAGE_LISTENING = "listening"
internal const val PAGE_PLAYBACK = "playback"
internal const val PAGE_APPEARANCE = "appearance"
internal const val PAGE_IDLE = "idle"
internal const val PAGE_HOME = "home"
internal const val PAGE_SERVER = "server"
internal const val PAGE_LICENCES = "licences"

/** The Discover sections Home can show, with their names on the TV. */
internal val HOME_SECTIONS = linkedMapOf(
    "recentlyAdded" to "Recently added",
    "madeForYou" to "Made for you",
    "playlists" to "Playlists to explore",
    "recentReleases" to "New releases",
    "recommended" to "Recommended for you",
    "globalTop" to "Popular now",
)

// ------------------------------------------------------------------ parts

@Composable
internal fun SettingsList(content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    CentredScrolling {
        LazyColumn(
            Modifier.padding(top = BarBottom).fillMaxSize().fadeTop(20.dp) { state.canScrollBackward },
            state = state,
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 18.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
internal fun PageTitle(text: String, subtitle: String? = null) {
    Column(Modifier.widthIn(max = SettingsWidth).padding(bottom = 10.dp)) {
        ScreenTitle(text)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Lines longer than this are hard to follow across a TV. */
internal val SettingsWidth = 640.dp

@Composable
internal fun SettingsNote(text: String, warning: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (warning) AurralColors.Warning else AurralColors.Subtle,
        modifier = Modifier.widthIn(max = SettingsWidth).padding(top = 2.dp, bottom = 6.dp),
    )
}

/** One setting: a title with its value on the right, and a line saying what it does. */
@Composable
internal fun SettingRow(
    title: String,
    focusKey: String,
    onClick: (() -> Unit)?,
    value: String? = null,
    body: String? = null,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    opensPage: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val color = if (!enabled) AurralColors.Tertiary else if (destructive) AurralColors.Error else AurralColors.Text
    Pressable(onClick ?: {}, Modifier.widthIn(max = SettingsWidth).fillMaxWidth(), enabled = enabled, focusKey = focusKey, primary = primary) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .focusRing(focused, 4.dp)
                .background(if (focused) AurralColors.SurfaceHigh else AurralColors.Surface, RoundedCornerShape(4.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!body.isNullOrBlank()) Text(body, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle)
            }
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(14.dp))
                Text(value, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
            }
            if (trailing != null) {
                Spacer(Modifier.width(14.dp))
                trailing()
            }
            if (opensPage) {
                Spacer(Modifier.width(10.dp))
                Text("›", style = MaterialTheme.typography.titleLarge, color = AurralColors.Subtle)
            }
        }
    }
}

@Composable
internal fun SettingSwitch(title: String, body: String?, checked: Boolean, focusKey: String, enabled: Boolean = true, primary: Boolean = false, onChange: (Boolean) -> Unit) {
    SettingRow(title, focusKey, onClick = { onChange(!checked) }, body = body, enabled = enabled, primary = primary) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = AurralColors.Brand, checkedThumbColor = AurralColors.Background),
        )
    }
}

/** A setting with a few choices, picked from a menu. */
@Composable
internal fun <T> SettingChoice(
    title: String,
    body: String?,
    choices: List<Pair<T, String>>,
    selected: T,
    focusKey: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    onSelect: (T) -> Unit,
) {
    val menu = LocalMenu.current
    SettingRow(
        title,
        focusKey,
        onClick = {
            menu.show(title, choices.map { (value, label) -> MenuItem(label, if (value == selected) Icons.Check else null) { onSelect(value) } })
        },
        value = choices.firstOrNull { it.first == selected }?.second,
        body = body,
        enabled = enabled,
        primary = primary,
    )
}
