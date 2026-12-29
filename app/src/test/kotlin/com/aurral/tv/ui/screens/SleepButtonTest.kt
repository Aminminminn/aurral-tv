package com.aurral.tv.ui.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SleepButtonTest {
    @get:Rule val compose = createComposeRule()

    private var left by mutableStateOf<String?>(null)

    private fun show() = compose.setContent {
        val more = remember { FocusRequester() }
        Row {
            Box(Modifier.size(40.dp).testTag("other").focusable())
            Box(Modifier.size(40.dp).testTag("more").focusRequester(more).focusable())
            SleepButton(left, more, {})
        }
    }

    @Test fun `it hands focus to the one beside it as the timer goes`() {
        show()
        compose.onNodeWithText("15 min").assertDoesNotExist()
        compose.runOnIdle { left = "15 min" }
        compose.onNodeWithText("15 min", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("more").requestFocus()
        compose.runOnIdle { left = "14 min" }
        compose.onNodeWithText("14 min").requestFocus()
        compose.onNodeWithText("14 min").assertIsFocused()
        compose.runOnIdle { left = null }
        compose.waitForIdle()
        compose.onNodeWithText("14 min").assertDoesNotExist()
        compose.onNodeWithTag("more").assertIsFocused()
    }

    @Test fun `it takes focus from nowhere else`() {
        left = "End of song"
        show()
        compose.onNodeWithTag("other").requestFocus()
        compose.runOnIdle { left = null }
        compose.waitForIdle()
        compose.onNodeWithText("End of song").assertDoesNotExist()
        compose.onNodeWithTag("other").assertIsFocused()
    }
}
