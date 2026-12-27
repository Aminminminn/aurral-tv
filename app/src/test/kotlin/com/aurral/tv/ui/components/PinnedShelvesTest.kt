package com.aurral.tv.ui.components

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Eight shelves of twenty cards, placed as Home places its own: the page moves past the card in focus. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PinnedShelvesTest {
    @get:Rule val compose = createComposeRule()

    @Before fun asTv() = shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    private fun show() {
        compose.setContent {
            PinnedScrolling(20.dp) {
                LazyColumn(Modifier.padding(top = 290.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
                    for (shelf in 1..8) item(shelf) {
                        Shelf("Shelf $shelf") { items(20) { Box(Modifier.size(CardSize).testTag("$shelf/${it + 1}").focusable()) } }
                    }
                }
            }
        }
        compose.onNodeWithTag("1/1").requestFocus()
        compose.waitForIdle()
    }

    private fun focused() = compose.onNode(isFocused()).fetchSemanticsNode().let { it.config[SemanticsProperties.TestTag] to it.boundsInRoot }

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun `through five shelves and back, the row in focus stays at one height`() {
        show()
        press(Key.DirectionDown)
        val (_, start) = focused()
        for (shelf in 3..6) {
            press(Key.DirectionDown)
            val (tag, at) = focused()
            assertEquals("$shelf/1", tag)
            assertEquals("shelf $shelf", start.top, at.top, 1f)
        }
        for (shelf in 5 downTo 2) {
            press(Key.DirectionUp)
            val (tag, at) = focused()
            assertEquals("$shelf/1", tag)
            assertEquals("back on shelf $shelf", start.top, at.top, 1f)
        }
    }

    @Test fun `through ten cards and back, the card in focus stays at one place`() {
        show()
        val (_, start) = focused()
        for (card in (2..11) + (10 downTo 1)) {
            press(if (card > 1 && focused().first.substringAfter('/').toInt() < card) Key.DirectionRight else Key.DirectionLeft)
            val (tag, at) = focused()
            assertEquals("1/$card", tag)
            assertEquals("card $card", start.left, at.left, 1f)
            assertEquals("card $card", start.top, at.top, 1f)
        }
    }

    @Test fun `near the end the row stops, and focus moves on to the last card`() {
        show()
        val (_, start) = focused()
        repeat(25) { press(Key.DirectionRight) }
        val (tag, at) = focused()
        assertEquals("1/20", tag)
        assertTrue(at.left > start.left)
        assertTrue("the last card is whole", at.right <= 960 * 2f)
    }

    @Test fun `a shelf come back to is on the card it was left at`() {
        show()
        repeat(4) { press(Key.DirectionRight) }
        press(Key.DirectionDown)
        assertEquals("a shelf entered for the first time starts at its first card", "2/1", focused().first)
        press(Key.DirectionUp)
        assertEquals("1/5", focused().first)
    }
}
