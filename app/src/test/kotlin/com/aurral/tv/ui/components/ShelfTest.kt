package com.aurral.tv.ui.components

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ShelfTest {
    @get:Rule val compose = createComposeRule()

    /** Lists scroll by Android TV's rule only on a device that says it is one. */
    @Before fun asTv() = shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    private var albums by mutableStateOf((1..20).map { "album $it" })

    private fun show() = compose.setContent {
        Shelf("Recently played") {
            items(albums, key = { it }) { Box(Modifier.size(180.dp).testTag(it).focusable()) }
        }
    }

    private fun left(album: String) = compose.onNodeWithTag(album).fetchSemanticsNode().boundsInRoot.left

    @Test fun `an album just played shows at the start of the row`() {
        show()
        val start = compose.runOnIdle { left("album 1") }
        albums = listOf("new") + albums
        compose.waitForIdle()
        assertEquals(start, left("new"))
        // And another, or one that was further along.
        albums = listOf("album 9") + (albums - "album 9")
        compose.waitForIdle()
        assertEquals(start, left("album 9"))
    }

    @Test fun `focus on the first album stays on it`() {
        show()
        val start = compose.runOnIdle { left("album 1") }
        compose.onNodeWithTag("album 1").requestFocus()
        albums = listOf("new") + albums
        compose.waitForIdle()
        assertEquals(start, left("new"))
        compose.onNodeWithTag("album 1").assertIsFocused()
    }

    @Test fun `a row the listener has moved along stays where it is`() {
        show()
        for (album in 1..10) {
            compose.onNodeWithTag("album $album").requestFocus()
            compose.waitForIdle()
        }
        val before = left("album 10")
        albums = listOf("new") + albums
        compose.waitForIdle()
        assertTrue(before > 0f)
        assertEquals(before, left("album 10"))
    }
}
