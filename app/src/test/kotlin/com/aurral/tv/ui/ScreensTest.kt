package com.aurral.tv.ui

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.MainActivity
import com.aurral.tv.core.HeldPlay
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.playback.PlaybackService
import com.aurral.tv.ui.components.FocusLog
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
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch

/** The whole app against a pretend server, worked with the remote's keys on a screen the size of a TV's. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val server = PretendAurral()
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val ana = server.session("ana", 1)
    private val ben = server.session("ben", 2)
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Lists scroll by Android TV's rule only on a device that says it is one. */
    @Before fun asTv() = shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    /** Robolectric can't run the playback service, so these tests cover everything but the player. */
    @Before fun withoutPlayer() {
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
    }

    @Before fun followFocus() {
        FocusLog.on = true
        FocusLog.clear()
    }

    @After fun close() {
        scenario?.close()
        FocusLog.on = false
        server.close()
    }

    private fun open(user: Session? = ana, others: List<Session> = emptyList()) {
        user?.let(app::signIn)
        app.store.saveAccounts(others)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** Waits until the item whose key starts with [key] has focus. */
    private fun waitForFocus(key: String) = try {
        compose.waitUntil(10_000) { FocusLog.now?.startsWith(key) == true }
    } catch (e: Throwable) {
        throw AssertionError("Expected focus on \"$key\", but it is on \"${FocusLog.now}\"", e)
    }

    private fun waitForText(text: String) = compose.waitUntil("\"$text\" on screen", 10_000) { shows(text) }

    private fun shows(text: String) = compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** Where the item with focus is. */
    private fun place() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().last().boundsInRoot

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() {
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun openHome() {
        open()
        waitForFocus("hero:play")
        waitForText("Pick up where you left off")
        waitForText("Recently played")
    }

    /** From Home's first item to the Library, on the chip of its [tab]. */
    private fun openLibrary(tab: String) {
        openHome()
        press(Key.DirectionUp)
        waitForFocus("bar:Home")
        press(Key.DirectionRight, times = 2)
        waitForFocus("bar:Library")
        press(Key.DirectionCenter)
        waitForFocus("tab:All")
        // Playlists isn't among them for this account, which may not open any.
        press(Key.DirectionRight, times = listOf("All", "Artists", "Albums", "Songs").indexOf(tab))
        waitForFocus("tab:$tab")
        press(Key.DirectionCenter)
        waitForFocus("tab:$tab")
    }

    // Home

    @Test fun `Home starts on Play, with the saved queue in the hero`() {
        openHome()
        assertTrue(shows("From Phone."))
    }

    @Test fun `a slow saved queue leaves focus where the listener moved it`() {
        server.queueGate = CountDownLatch(1)
        open()
        waitForFocus("hero:play")
        waitForText("Recently played")
        press(Key.DirectionDown)
        waitForFocus("go:favorites")
        press(Key.DirectionRight)
        waitForFocus("go:radio")
        server.queueGate.countDown()
        compose.waitUntil(10_000) { server.requests.any { it.first == "GET /play-queue" } }
        compose.waitForIdle()
        assertEquals("go:radio", FocusLog.now)
        // The hero is about the item in focus, not the queue that has come in.
        waitForText("Endless music")
    }

    @Test fun `the hero follows the card in focus`() {
        openHome()
        press(Key.DirectionDown, times = 3)
        waitForFocus("played:1")
        waitForText("Album • Artist 1")
        press(Key.DirectionRight)
        waitForFocus("played:2")
        waitForText("Album • Artist 2")
    }

    @Test fun `shelves stop at the same height, and cards at the same left edge`() {
        openHome()
        press(Key.DirectionDown, times = 3)
        waitForFocus("played:1")
        val first = place()
        press(Key.DirectionRight)
        waitForFocus("played:2")
        // Six cards fit a TV, so this row can't move and focus does.
        assertTrue(place().left > first.left)
        press(Key.DirectionDown)
        waitForFocus("added:")
        assertEquals("the next shelf takes the first one's place", first.top, place().top, 1f)
    }

    @Test fun `sideways, a row's ends are ends`() {
        openHome()
        press(Key.DirectionDown, times = 3)
        waitForFocus("played:1")
        press(Key.DirectionLeft)
        assertEquals("played:1", FocusLog.now)
        press(Key.DirectionRight, times = 5)
        waitForFocus("played:6")
        press(Key.DirectionRight)
        assertEquals("played:6", FocusLog.now)
    }

    @Test fun `an album just played goes to the front of Recently played`() {
        openHome()
        val song = Track("lib:9", "Song", "Artist 6", streamPath = "/library/stream/6/9")
        app.recordPlay(HeldPlay(song, System.currentTimeMillis(), server.url, 1))
        press(Key.DirectionDown, times = 2)
        // The first of the shortcuts for what was played lately.
        fun left(title: String) = compose.onAllNodes(hasText(title)).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.width > 0 }.minOfOrNull { it.left }
        compose.waitUntil("Album 6 first in a row", 10_000) { left("Album 6")?.let { it <= (left("Album 1") ?: 0f) } == true }
        press(Key.DirectionDown)
        waitForFocus("played:6")
    }

    // Back and focus return

    @Test fun `Back from an album returns to its card`() {
        openHome()
        press(Key.DirectionDown, times = 3)
        press(Key.DirectionRight, times = 2)
        waitForFocus("played:3")
        val before = place()
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { FocusLog.now.let { it != null && !it.startsWith("played:") } }
        waitForText("Album 3")
        back()
        waitForFocus("played:3")
        assertEquals("the page is where it was", before.top, place().top, 1f)
        assertEquals(before.left, place().left, 1f)
    }

    @Test fun `Back from an artist returns to the Library's Artists, on the same one`() {
        openLibrary("Artists")
        waitForText("Artist 1")
        press(Key.DirectionDown, times = 3)
        press(Key.DirectionRight, times = 2)
        val card = FocusLog.now!!
        assertTrue(card, card.contains("17"))
        val before = place()
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { FocusLog.now.let { it != null && it != card } }
        back()
        waitForFocus(card)
        assertEquals(before.top, place().top, 1f)
    }

    @Test fun `Back from a main page goes to the top bar, then Home, and leaves from there`() {
        openLibrary("Albums")
        waitForText("Album 1")
        press(Key.DirectionDown)
        back()
        waitForFocus("bar:Library")
        back()
        waitForFocus("bar:Home")
        waitForText("Pick up where you left off")
        assertEquals("bar:Home", FocusLog.now)
        scenario!!.onActivity { assertFalse(it.isFinishing || it.onBackPressedDispatcher.hasEnabledCallbacks()) }
    }

    @Test fun `Down from the top bar returns to where the page was`() {
        openHome()
        press(Key.DirectionDown)
        press(Key.DirectionRight, times = 2)
        waitForFocus("go:shuffle")
        press(Key.DirectionUp, times = 2)
        // Back up through the hero's buttons to the tab of this page.
        waitForFocus("bar:Home")
        press(Key.DirectionRight)
        waitForFocus("bar:Search")
        press(Key.DirectionDown)
        waitForFocus("hero:")
    }

    // Library

    @Test fun `Down from the chips goes to the first song, and Up comes back to the chip`() {
        openLibrary("Songs")
        waitForText("Song 1")
        press(Key.DirectionDown)
        val top = place().top
        assertTrue(shows("Song 1"))
        press(Key.DirectionDown, times = 12)
        assertTrue("the list moves, not the outline", place().top < 540 * 2 * 0.75f)
        press(Key.DirectionUp, times = 12)
        assertEquals(top, place().top, 1f)
        press(Key.DirectionUp)
        waitForFocus("tab:")
    }

    @Test fun `choosing a chip keeps focus on it while the grid changes`() {
        openLibrary("Artists")
        waitForText("Artist 1")
        press(Key.DirectionRight)
        waitForFocus("tab:Albums")
        press(Key.DirectionCenter)
        waitForText("Album 1")
        assertEquals("tab:Albums", FocusLog.now)
        press(Key.DirectionDown)
        compose.waitUntil(10_000) { FocusLog.now?.startsWith("tab:") == false }
    }

    @Test fun `Up from the top bar doesn't go to chips that have scrolled away`() {
        openLibrary("Artists")
        waitForText("Artist 1")
        press(Key.DirectionDown, times = 5)
        val card = FocusLog.now!!
        assertTrue(card, card.startsWith("artist:"))
        back()
        waitForFocus("bar:Library")
        press(Key.DirectionUp)
        assertEquals("bar:Library", FocusLog.now)
        press(Key.DirectionDown)
        waitForFocus(card)
    }

    // Search

    private fun openSearch() {
        openHome()
        press(Key.DirectionUp)
        waitForFocus("bar:Home")
        press(Key.DirectionRight)
        waitForFocus("bar:Search")
        press(Key.DirectionCenter)
        waitForFocus("search:field")
    }

    /** Works the keys beside the results, from whichever has focus, as a listener would: up or down first, then across. */
    private fun type(text: String) {
        val rows = (('a'..'z') + ('1'..'9') + '0').chunked(6)
        fun spot(key: String): Pair<Int, Int> = when (key) {
            "space" -> 6 to 0
            else -> rows.indexOfFirst { key.single() in it }.let { it to rows[it].indexOf(key.single()) }
        }
        for (char in text) {
            val key = if (char == ' ') "space" else "$char"
            val (row, column) = spot(key)
            val (fromRow, fromColumn) = spot(FocusLog.now!!.removePrefix("key:"))
            press(if (row > fromRow) Key.DirectionDown else Key.DirectionUp, times = kotlin.math.abs(row - fromRow))
            val at = if (row == 6) 0 else if (fromRow == 6) spot(FocusLog.now!!.removePrefix("key:")).second else fromColumn
            press(if (column > at) Key.DirectionRight else Key.DirectionLeft, times = if (row == 6) 0 else kotlin.math.abs(column - at))
            if (row == 6 && FocusLog.now != "key:space") press(Key.DirectionLeft, times = 3)
            assertEquals("key:$key", FocusLog.now)
            press(Key.DirectionCenter)
        }
    }

    @Test fun `typing with the remote shows results beside the keys, and Back shows them all`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("pa")
        waitForText("The Paper Lanterns")
        assertEquals("the keys keep focus as results come", "key:a", FocusLog.now)
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:artist:3")
        press(Key.DirectionRight)
        waitForFocus("hit:artist:3")
        press(Key.DirectionDown)
        waitForFocus("hit:artist:2")
        press(Key.DirectionLeft)
        waitForFocus("key:f")
        press(Key.DirectionRight)
        waitForFocus("hit:artist:2")
        press(Key.DirectionLeft)

        back()
        waitForFocus("search:field")
        waitForText("Best match")
        press(Key.DirectionDown)
        waitForFocus("search:best")

        // The field has text in it, whose cursor doesn't get in the way.
        press(Key.DirectionUp)
        waitForFocus("search:field")
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        assertEquals("search:field", FocusLog.now)
        press(Key.DirectionUp)
        waitForFocus("bar:Search")
        press(Key.DirectionDown)
        waitForFocus("search:field")
    }

    @Test fun `a result opened from the keys is one Back away, and is a recent search from then on`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("mar")
        waitForText("Marble Fox")
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:artist:")
        val opened = FocusLog.now!!
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { FocusLog.now.let { it != null && !it.startsWith("hit:") } }
        assertEquals("opened $opened, now on ${FocusLog.now}, requests ${server.requests.takeLast(4).map { it.first }}", 1, app.store.recentSearches.value.size)
        val name = app.store.recentSearches.value.single()
        back()
        waitForFocus(opened)

        // Closing the keys and emptying the field brings the recent searches up.
        back()
        waitForFocus("search:field")
        press(Key.DirectionCenter)
        waitForFocus("key:")
        repeat(3) { compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.Backspace) } }
        waitForFocus("key:")
        waitForText("Clear recent searches")
        back()
        waitForFocus("search:field")
        waitForText("Recent searches")
        press(Key.DirectionDown)
        waitForFocus("recent:$name")
        press(Key.DirectionCenter)
        waitForFocus("search:best")

        app.store.clearRecentSearches()
        assertFalse(shows("Recent searches"))
    }

    @Test fun `a slip in a name in the Library is caught there`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("maria")
        waitForText("Mariah Carey")
        type(" cary")
        waitForText("Did you mean this?")
        assertEquals("only what was typed went to the internet", emptyList<String>(), server.catalogSearches.filterNot { "maria cary".startsWith(it) })
        back()
        waitForFocus("search:field")
        waitForText("Did you mean")
        press(Key.DirectionDown)
        waitForFocus("close:Mariah Carey")
        press(Key.DirectionCenter)
        waitForFocus("search:best")
        assertFalse(shows("Did you mean"))
    }

    @Test fun `a slip in a name outside the Library is looked up a few times at most`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("radiohed")
        waitForText("Did you mean this?")
        assertTrue(shows("Radiohead"))
        val before = server.catalogSearches.size
        back()
        press(Key.DirectionCenter)
        waitForFocus("key:")
        type("xq")
        waitForText("Nothing found for")
        compose.mainClock.advanceTimeBy(3_000)
        Thread.sleep(500)
        compose.waitForIdle()
        assertTrue("${server.catalogSearches}", server.catalogSearches.size - before <= 6)
    }

    @Test fun `correcting on the keys what the TV's keyboard sent off leaves focus on the keys`() {
        openSearch()
        compose.onNode(hasSetTextAction()).performTextReplacement("qqq")
        waitForText("Nothing found for")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForFocus("search:field")
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        repeat(3) { compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.Backspace) } }
        // One letter: the next would be looked for from wherever focus had gone.
        type("p")
        waitForText("The Paper Lanterns")
        waitForText("Show all results")
        repeat(10) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
        assertEquals("key:p", FocusLog.now)
    }

    @Test fun `Back from a result far down returns to it, beside the keys and on the page`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("many")
        waitForText("Many Albums 1")
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:")
        val top = FocusLog.now
        // What the wider catalog has comes in above the last line, so not below focus once that is there.
        compose.waitUntil("the catalog's results", 10_000) { app.cache.get<Any>("${ana.serverUrl}|search|many") != null }
        goDownTo("hit:catartist:mbid-Many Others")
        assertEquals("the first line has gone off the top", emptyList<Any>(), compose.onAllNodes(hasText("Best match")).fetchSemanticsNodes())
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { FocusLog.now?.startsWith("artist:") == true }
        back()
        waitForFocus("hit:catartist:mbid-Many Others")
        press(Key.DirectionLeft)
        waitForFocus("key:")
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:catartist:mbid-Many Others")
        assertFalse(top == FocusLog.now)

        back()
        waitForFocus("search:field")
        goDownTo("search:album:")
        press(Key.DirectionRight)
        val card = FocusLog.now!!
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { FocusLog.now?.startsWith("search:") == false }
        back()
        waitForFocus(card)
    }

    private fun goDownTo(key: String) {
        repeat(20) { if (FocusLog.now?.startsWith(key) != true) press(Key.DirectionDown) }
        waitForFocus(key)
    }

    @Test fun `any name can be a recent search`() {
        openSearch()
        scenario!!.onActivity { for (name in listOf("clear", "end", "field")) app.store.addRecentSearch(name) }
        waitForText("Recent searches")
        press(Key.DirectionDown)
        waitForFocus("recent:field")
        press(Key.DirectionUp)
        waitForFocus("search:field")
        press(Key.DirectionCenter)
        waitForText("Clear recent searches")
        press(Key.DirectionRight, times = 6)
        waitForFocus("recent:field")
        press(Key.DirectionDown, times = 3)
        waitForFocus("clear:recent")
        press(Key.DirectionCenter)
        waitForFocus("key:")
        assertEquals(emptyList<String>(), app.store.recentSearches.value)
    }

    @Test fun `what may have been meant shows above results found already`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("metalica")
        waitForText("Metalica Is Dead")
        // In sight, not above the top of the list.
        compose.waitUntil("\"Did you mean this?\" in sight", 10_000) { compose.onAllNodes(hasText("Did you mean this?")).fetchSemanticsNodes().any { it.boundsInRoot.height > 0 } }
        press(Key.DirectionRight, times = 6)
        waitForFocus("close:Metallica")
    }

    @Test fun `exactly the name typed comes before what else may have been meant`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("blur")
        waitForText("Did you mean this?")
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:catartist:mbid-Blur")
        press(Key.DirectionDown)
        waitForFocus("close:Blue")
        back()
        waitForFocus("search:field")
        press(Key.DirectionDown)
        waitForFocus("search:catartist:mbid-Blur")
        press(Key.DirectionDown)
        waitForFocus("close:Blue")
    }

    @Test fun `one letter that finds nothing says so`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("x")
        waitForText("Nothing in your Library matches")
        back()
        waitForFocus("search:field")
        waitForText("Type more to search beyond your Library")
    }

    @Test fun `a result that goes while it has focus hands it to the first`() {
        openSearch()
        press(Key.DirectionCenter)
        waitForFocus("key:a")
        type("radio")
        waitForText("Radio Dept.")
        server.catalogGate = CountDownLatch(1)
        type("h")
        press(Key.DirectionRight, times = 6)
        waitForFocus("hit:catartist:mbid-Radiohead")
        press(Key.DirectionDown)
        waitForFocus("hit:catartist:mbid-Radio Dept.")
        server.catalogGate.countDown()
        compose.waitUntil(10_000) { !shows("Radio Dept.") }
        waitForFocus("hit:catartist:mbid-Radiohead")
    }

    @Test fun `new releases are on Home when there are any`() {
        server.releases = listOf("Abominable|2026-12-18", "Not Out Yet|2999-01-09")
        openHome()
        compose.waitUntil(10_000) { server.requests.any { it.first == "GET /library/recent-releases" } }
        press(Key.DirectionDown, times = 4)
        waitForFocus("added:")
        waitForText("New releases")
        press(Key.DirectionDown)
        waitForText("New releases")
        waitForFocus("new:rg0")
        waitForText("18 December")
        press(Key.DirectionRight)
        waitForFocus("new:rg1")
        waitForText("Out 9 January")
        assertTrue(shows("Out 9 Jan • Artist 1"))
    }

    // Users and servers

    @Test fun `a mistyped address is explained`() {
        open(user = null)
        waitForText("Connect to")
        for (typed in listOf("nas:30o1", "192.168.1.20:99999")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(typed)
            compose.onNode(hasSetTextAction()).performImeAction()
            waitForText("doesn't look right")
        }
    }

    @Test fun `opening with several users asks who is listening`() {
        open(others = listOf(ben))
        waitForText("Who's listening?")
        compose.waitUntil(10_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        press(Key.DirectionCenter)
        waitForFocus("hero:play")
        assertEquals(ana.user, app.store.session.value?.user)
    }

    @Test fun `a user can be removed from the TV, and Cancel comes first`() {
        openHome()
        app.store.saveAccounts(listOf(ben))

        fun chooseBen() {
            press(Key.DirectionRight, times = 4)
            waitForFocus("bar:User, ana")
            press(Key.DirectionCenter)
            waitForFocus("menu:ben")
            // Robolectric's dialogs don't get the first key; a TV's do.
            for (i in 1..4) if (FocusLog.now?.startsWith("menu:Remove a user") != true) press(Key.DirectionDown)
            waitForFocus("menu:Remove a user")
            press(Key.DirectionCenter)
            waitForText("Remove which user?")
            waitForFocus("menu:ben")
            press(Key.DirectionCenter)
            waitForText("Remove ben and their settings from this TV?")
            waitForFocus("menu:Cancel")
        }
        press(Key.DirectionUp)
        waitForFocus("bar:Home")
        chooseBen()
        press(Key.DirectionCenter)
        assertEquals(listOf(ben), app.store.accounts.value)

        waitForFocus("bar:User")
        press(Key.DirectionLeft, times = 4)
        waitForFocus("bar:Home")
        chooseBen()
        for (i in 1..2) if (FocusLog.now != "menu:Remove ben") press(Key.DirectionDown)
        waitForFocus("menu:Remove ben")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { app.store.accounts.value.isEmpty() }
        // Their session ends on the server; the one signed in here goes on.
        compose.waitUntil(10_000) { server.requests.any { it == "POST /auth/logout" to "token-ben" } }
        assertFalse(server.requests.any { it == "POST /auth/logout" to "token-ana" })
        assertEquals(ana.token, app.store.session.value?.token)
    }
}
