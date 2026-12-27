package com.aurral.tv.ui.components

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.aurral.tv.core.Track
import com.aurral.tv.ui.fileDetails
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class MenuDetailsTest {
    @get:Rule val compose = createComposeRule()

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun `details too long for the screen can be read, with the choices in view`() {
        val host = MenuHost()
        compose.setContent { MenuDialog(host) }
        host.show("Sound", listOf(MenuItem("Settings", null) {}, MenuItem("Close", null) {}), List(60) { "Row $it" to "value" })
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Row 0").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        repeat(10) { press(Key.DirectionDown) }
        compose.onNodeWithText("Row 59").assertIsDisplayed()
        compose.onNodeWithText("Row 0").assertIsNotDisplayed()
        repeat(10) { press(Key.DirectionUp) }
        compose.onNodeWithText("Row 0").assertIsDisplayed()
    }

    @Test fun `a song's file is told in full, and what isn't known is left out`() {
        val song = Track("lib:1", "Song", "Artist")
        assertEquals(emptyList<Pair<String, String>>(), fileDetails(song))
        assertEquals(
            listOf("File type" to "FLAC (lossless)", "Bitrate" to "1,012 kbps", "Sample rate" to "44.1 kHz", "Bit depth" to "16-bit", "File" to "01 Song.flac"),
            fileDetails(song.copy(format = "flac", bitrateKbps = 1012, sampleRateHz = 44_100, bitDepth = 16, fileName = "01 Song.flac")),
        )
    }
}
