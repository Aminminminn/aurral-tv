package com.aurral.tv.ui.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.aurral.tv.ui.components.InTheMiddle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LyricsInTheMiddleTest {
    @get:Rule val compose = createComposeRule()

    private var sung by mutableIntStateOf(20)
    private val state = LazyListState()

    /** Lines of one, two and three rows, as lyrics wrap. */
    private fun show() = compose.setContent {
        LaunchedEffect(sung) { state.centerOn(sung) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides InTheMiddle) {
            LazyColumn(Modifier.height(400.dp).testTag("list"), state, contentPadding = PaddingValues(top = 24.dp, bottom = 180.dp)) {
                items(40) { Box(Modifier.fillMaxWidth().height((40 * (1 + it % 3)).dp).testTag("line $it").focusable()) }
            }
        }
    }

    private fun middleOf(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.center.y

    @Test fun `the sung line is in the middle, however long the lines are`() {
        show()
        for (line in listOf(20, 21, 22, 23, 35, 38, 8)) {
            sung = line
            compose.waitForIdle()
            assertEquals("line $line", middleOf("list"), middleOf("line $line"), 2f)
        }
    }

    @Test fun `focus on the sung line moves nothing, and the next one takes its place`() {
        show()
        compose.waitForIdle()
        for (line in 20..23) {
            compose.onNodeWithTag("line $line").requestFocus()
            compose.waitForIdle()
            assertEquals("line $line", middleOf("list"), middleOf("line $line"), 2f)
        }
    }
}
