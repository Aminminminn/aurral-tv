package com.aurral.tv.ui

import android.content.ComponentName
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.MainActivity
import com.aurral.tv.core.Session
import com.aurral.tv.playback.PlaybackService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch

/** The whole app against a pretend server, worked with the remote's keys as on a TV. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val server = PretendAurral()
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val ana = server.session("ana", 1)
    private val ben = server.session("ben", 2)
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Robolectric can't run the playback service, so these tests cover everything but the player. */
    @Before fun withoutPlayer() {
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
    }

    @After fun close() {
        scenario?.close()
        server.close()
    }

    private fun open(user: Session? = ana, others: List<Session> = emptyList()) {
        user?.let(app::signIn)
        app.store.saveAccounts(others)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** What the item with focus says, or the title right under it, as a cover has. Null when nothing has focus. */
    private fun focused(): String? {
        val item = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull() ?: return null
        item.text()?.let { return it }
        val cover = item.boundsInRoot
        return compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
            .filter { it.boundsInRoot.center.x in cover.left..cover.right && it.boundsInRoot.top >= cover.bottom - 20 }
            .minByOrNull { it.boundsInRoot.top }?.text()
    }

    private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    private fun waitForFocus(text: String) = try {
        compose.waitUntil(10_000) { focused()?.contains(text) == true }
    } catch (e: Throwable) {
        throw AssertionError("Expected focus on \"$text\", but it is on \"${focused()}\"", e)
    }

    private fun waitForText(text: String) = compose.waitUntil("\"$text\" on screen", 10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() {
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun `Home starts on the saved queue`() {
        open()
        waitForFocus("Pick up where you left off")
    }

    @Test fun `a saved queue that loads slowly still takes focus, not the side menu`() {
        server.queueGate = CountDownLatch(1)
        open()
        waitForFocus("Your Radio")
        server.queueGate.countDown()
        waitForFocus("Pick up where you left off")
    }

    @Test fun `a slow saved queue leaves focus where the listener moved it`() {
        server.queueGate = CountDownLatch(1)
        open()
        waitForFocus("Your Radio")
        press(Key.DirectionRight)
        waitForFocus("Shuffle your Library")
        server.queueGate.countDown()
        waitForText("Pick up where you left off")
        compose.waitForIdle()
        assertTrue(focused(), focused()!!.contains("Shuffle your Library"))
    }

    @Test fun `Back returns to the album that was opened`() {
        open()
        waitForFocus("Pick up where you left off")
        waitForText("Album 1")
        press(Key.DirectionDown)
        waitForFocus("Album 1")
        press(Key.DirectionRight, times = 2)
        waitForFocus("Album 3")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { focused()?.contains("Album 3") != true }
        back()
        waitForFocus("Album 3")
    }

    @Test fun `a mistyped address is explained`() {
        open(user = null)
        waitForText("Connect to your server")
        for (typed in listOf("nas:30o1", "192.168.1.20:99999")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(typed)
            compose.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
            waitForText("doesn't look right")
        }
    }

    @Test fun `opening with several users asks who is listening`() {
        open(others = listOf(ben))
        waitForText("Who's listening?")
        waitForFocusOnFirstPerson()
        press(Key.DirectionCenter)
        waitForFocus("Pick up where you left off")
        assertEquals(ana.user, app.store.session.value?.user)
    }

    private fun waitForFocusOnFirstPerson() = compose.waitUntil(10_000) {
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun `a user can be removed from the TV, and Cancel comes first`() {
        open()
        waitForFocus("Pick up where you left off")
        app.store.saveAccounts(listOf(ben))

        fun chooseBen() {
            press(Key.DirectionLeft)
            waitForFocus("Home")
            press(Key.DirectionDown, times = 5)
            waitForFocus("Switch user")
            press(Key.DirectionCenter)
            waitForFocus("ben")
            press(Key.DirectionDown, times = 3)
            waitForFocus("Remove a user")
            press(Key.DirectionCenter)
            waitForFocus("ben")
            press(Key.DirectionCenter)
            waitForText("Remove ben and their settings from this TV?")
            waitForFocus("Cancel")
        }
        chooseBen()
        press(Key.DirectionCenter)
        assertEquals(listOf(ben), app.store.accounts.value)

        waitForFocus("Switch user")
        press(Key.DirectionRight)
        waitForFocus("Pick up where you left off")
        chooseBen()
        press(Key.DirectionDown)
        waitForFocus("Remove ben")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { app.store.accounts.value.isEmpty() }
        // Their session ends on the server; the one signed in here goes on.
        compose.waitUntil(10_000) { server.requests.any { it == "POST /auth/logout" to "token-ben" } }
        assertFalse(server.requests.any { it == "POST /auth/logout" to "token-ana" })
        assertEquals(ana.token, app.store.session.value?.token)
    }
}
