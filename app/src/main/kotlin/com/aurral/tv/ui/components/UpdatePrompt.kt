package com.aurral.tv.ui.components

import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.aurral.tv.BuildConfig
import com.aurral.tv.data.Updater
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import kotlinx.coroutines.delay

private const val RECHECK_MS = 6 * 60 * 60_000L
private const val ASK_AGAIN_MS = 24 * 60 * 60_000L

/** Nobody has pressed a key for this long, so a question can't take a press meant for the page. */
private const val CALM_MS = 3_000L

/** Looks for a new version when the app opens, and every few hours after, unless the user has switched that off. */
@Composable
fun WatchForUpdates() {
    val app = LocalApp.current
    val automatic by app.store.autoUpdate.collectAsState()
    LaunchedEffect(automatic) {
        if (app.store.updatingTo == BuildConfig.VERSION_NAME) app.toaster.show("Aurral is now version ${BuildConfig.VERSION_NAME}")
        app.store.updatingTo = null
        // A debug build isn't among the releases, and the tests don't go to GitHub.
        if (!automatic || BuildConfig.DEBUG) return@LaunchedEffect
        // Home comes first.
        delay(4_000)
        while (true) {
            app.updater.check(quiet = true)
            delay(RECHECK_MS)
        }
    }
}

/** Asks to install a downloaded version, once a day at most, and only while [calm]: on Home, with nothing playing, and not behind a screensaver. */
@Composable
fun UpdatePrompt(calm: Boolean, updater: Updater = LocalApp.current.updater) {
    val app = LocalApp.current
    val menu = LocalMenu.current
    val state by updater.state.collectAsState()
    val automatic by app.store.autoUpdate.collectAsState()
    val seen by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val now = calm && automatic && seen == Lifecycle.State.RESUMED
    val update = (state as? Updater.State.Ready)?.update
    LaunchedEffect(update?.version, now) {
        if (update == null || !now) return@LaunchedEffect
        val (version, at) = app.store.updateAsked
        val since = System.currentTimeMillis() - at
        if (version == update.version && since in 0 until ASK_AGAIN_MS) return@LaunchedEffect
        while (menu.isOpen || SystemClock.uptimeMillis() - app.lastKeyAt < CALM_MS) delay(500)
        app.store.updateAsked = update.version to System.currentTimeMillis()
        menu.offerUpdate(updater, update)
    }
}

/** The question whether to install [update], with what is new in it. */
fun MenuHost.offerUpdate(updater: Updater, update: Updater.Update) = show(
    "Aurral ${update.version} is ready",
    listOf(
        MenuItem("Install now", Icons.Download) { if (updater.mayInstall()) updater.install(update) else explainAllowing(updater, update) },
        MenuItem("Later", null) {},
    ),
    details = listOfNotNull(
        update.news.takeIf { it.isNotEmpty() }?.let { "What's new" to it.joinToString("\n") },
        // Android's own question comes up with nothing selected.
        "Installing" to when {
            Build.VERSION.SDK_INT < 29 -> "The TV asks once more: press Down, then Right for Install. Aurral opens again after about 15 seconds, and you stay signed in."
            Build.VERSION.SDK_INT < 31 -> "The TV asks once more. Aurral closes while it installs: open it again after about 15 seconds. You stay signed in."
            else -> "Aurral closes while it installs: open it again after about 15 seconds. You stay signed in."
        },
    ),
)

/** Android wants the user's word, once, before an app may install anything. */
private fun MenuHost.explainAllowing(updater: Updater, update: Updater.Update) = show(
    "Allow Aurral to update itself",
    listOf(MenuItem("Open settings", Icons.Settings) { updater.askToAllow(update) }, MenuItem("Later", null) {}),
    details = listOf(
        "Only once" to "Your TV asks this for every app that isn't from its store.",
        "What to do" to "Open “Install unknown apps” if the TV shows it, and turn on Aurral. Then press Back until you are here again.",
    ),
)
