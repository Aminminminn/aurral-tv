package com.aurral.tv.ui.components

import android.view.View
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Android hands out focus by itself as a window opens, now and then before the screen has. */
@RunWith(RobolectricTestRunner::class)
class FocusStartTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `focus given by Android goes to the primary item and stays there`() {
        lateinit var view: View
        compose.mainClock.autoAdvance = false
        compose.setContent {
            view = LocalView.current
            FocusScreen {
                Column(Modifier.startAtPrimary()) {
                    for (item in listOf("above", "primary", "below")) {
                        Box(Modifier.size(100.dp).testTag(item).rememberFocus(item, primary = item == "primary").focusable())
                    }
                }
            }
        }
        compose.runOnUiThread { view.requestFocus(View.FOCUS_DOWN) }
        compose.onNodeWithTag("primary").assertIsFocused()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag("primary").assertIsFocused()
    }
}
