package com.aurral.tv.data

import android.content.pm.PackageInfo
import android.content.pm.Signature
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.components.MenuDialog
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.components.UpdatePrompt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

/** The updater against a pretend GitHub. What the TV's own installer does can only be tried on a TV. */
@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val github = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val folder = File(app.cacheDir, "updates")

    private var version = "9.1.0"
    private var apk = "the new app"
    private var digest: String? = null
    private var address: String? = null
    private var signer = "aa"
    private var packageName = app.packageName
    private var up = true

    private fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    @Before fun start() {
        github.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                asked += path
                val base = address ?: github.url("/files").toString()
                return when {
                    !up -> MockResponse(code = 503)
                    path == "/latest" -> MockResponse(
                        body = """{"tag_name":"v$version","body":"Intro\n\n- **Sharper** pictures\n- See [the notes](https://x.test)\n","assets":[
                            {"name":"aurral-tv.apk","browser_download_url":"$base/aurral-tv.apk","size":${apk.length},"digest":"sha256:${digest ?: sha(apk)}"},
                            {"name":"aurral-tv-android12.dm","browser_download_url":"$base/12.dm","size":7,"digest":"sha256:${sha("profile")}"},
                            {"name":"aurral-tv-android9.dm","browser_download_url":"$base/9.dm","size":7,"digest":"sha256:${sha("another")}"}]}""",
                    )
                    path == "/files/aurral-tv.apk" -> MockResponse(body = apk)
                    path == "/files/12.dm" -> MockResponse(body = "profile")
                    else -> MockResponse(code = 404)
                }
            }
        }
        github.start()
        folder.deleteRecursively()
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).signed("aa")
    }

    @After fun stop() = github.close()

    @Suppress("DEPRECATION")
    private fun PackageInfo.signed(by: String) = apply { signatures = arrayOf(Signature(by)); signingInfo = null }

    private fun updater() = Updater(app, CoroutineScope(Dispatchers.Unconfined), github.url("/latest").toString(), github.url("/files").toString(), "1.1.0")

    /** What a check comes to. */
    private fun Updater.checked(quiet: Boolean = false): Updater.State {
        shadowOf(app.packageManager).setPackageArchiveInfo(
            File(folder, "$version.apk").path,
            PackageInfo().also { it.packageName = packageName; it.versionCode = 900 }.signed(signer),
        )
        check(quiet)
        return runBlocking { withTimeout(10_000) { state.first { it !is Updater.State.Checking && it !is Updater.State.Downloading } } }
    }

    @Test fun `a newer version is downloaded with what is new in it`() {
        val found = (updater().checked() as Updater.State.Ready).update
        assertEquals("9.1.0", found.version)
        assertEquals(listOf("Sharper pictures", "See the notes"), found.news)
        assertEquals(apk, found.apk.readText())
        assertEquals("profile", found.profile?.readText())
    }

    @Test fun `the same or an older version isn't an update, and what was kept of it goes`() {
        folder.mkdirs()
        File(folder, "1.1.0.apk").writeText("installed by now")
        for (v in listOf("1.1.0", "1.0.9")) {
            version = v
            assertEquals(Updater.State.UpToDate("1.1.0"), updater().checked())
        }
        assertEquals(listOf("/latest", "/latest"), asked)
        assertEquals(emptyList<File>(), folder.listFiles().orEmpty().toList())
    }

    @Test fun `an update already here isn't downloaded again`() {
        updater().checked()
        asked.clear()
        assertTrue(updater().checked() is Updater.State.Ready)
        assertEquals(listOf("/latest"), asked)
    }

    @Test fun `a damaged download is thrown away`() {
        digest = sha("something else")
        assertTrue(updater().checked() is Updater.State.Failed)
        assertEquals(emptyList<File>(), folder.listFiles().orEmpty().toList())
    }

    @Test fun `an update signed with another key is refused`() {
        signer = "bb"
        assertTrue((updater().checked() as Updater.State.Failed).message.contains("key"))
    }

    @Test fun `another app is refused`() {
        packageName = "some.other.app"
        assertTrue((updater().checked() as Updater.State.Failed).message.contains("another app"))
    }

    @Test fun `a file that isn't among this app's releases is never asked for`() {
        address = github.url("/elsewhere").toString()
        assertTrue(updater().checked() is Updater.State.Failed)
        assertEquals(listOf("/latest"), asked)
    }

    @Test fun `a look nobody asked for says nothing when it fails`() {
        up = false
        assertEquals(Updater.State.Idle, updater().checked(quiet = true))
        assertTrue(updater().checked() is Updater.State.Failed)
    }

    @Test fun `an update found before stays when GitHub can't be reached`() {
        val updater = updater()
        val found = updater.checked()
        up = false
        assertEquals(found, updater.checked(quiet = true))
    }

    @Test fun `Home asks once a day, and only while nothing is going on`() {
        val updater = updater()
        updater.checked()
        val menu = MenuHost()
        var calm by mutableStateOf(false)
        val screen = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalMenu provides menu, LocalLifecycleOwner provides screen) {
                UpdatePrompt(calm, updater)
                MenuDialog(menu)
            }
        }
        fun waited() { ShadowSystemClock.advanceBy(Duration.ofSeconds(5)); compose.mainClock.advanceTimeBy(5_000); compose.waitForIdle() }
        waited()
        assertFalse("While music plays", menu.isOpen)
        calm = true
        waited()
        assertFalse("Behind the screensaver", menu.isOpen)
        compose.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.RESUMED }
        waited()
        compose.onNode(hasText("Aurral 9.1.0 is ready")).assertExists()
        compose.runOnIdle { menu.dismiss() }
        calm = false
        waited()
        calm = true
        waited()
        assertFalse("Again on the same day", menu.isOpen)
        app.store.updateAsked = "9.1.0" to System.currentTimeMillis() - 25 * 60 * 60_000L
        calm = false
        waited()
        calm = true
        waited()
        assertTrue("The day after", menu.isOpen)
    }

    @Test fun `with automatic updates off, Home doesn't ask`() {
        app.store.setAutoUpdate(false)
        val updater = updater()
        updater.checked()
        val menu = MenuHost()
        compose.setContent { CompositionLocalProvider(LocalApp provides app, LocalMenu provides menu) { UpdatePrompt(true, updater) } }
        compose.mainClock.advanceTimeBy(10_000)
        compose.waitForIdle()
        assertFalse(menu.isOpen)
        assertNull(app.store.updateAsked.first)
    }
}
