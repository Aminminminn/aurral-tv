package com.aurral.tv.ui.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A list of fifty lines under a button, as the lyrics are under their X. */
@RunWith(RobolectricTestRunner::class)
class EnterLineTest {
    @get:Rule val compose = createComposeRule()

    private var entering by mutableStateOf(false)
    private var sung by mutableIntStateOf(0)
    private var focused by mutableIntStateOf(-1)
    private val state = LazyListState()
    private val button = FocusRequester()

    private fun show() {
        compose.setContent {
            val target = remember { FocusRequester() }
            Column {
                Box(Modifier.size(40.dp).focusRequester(button).focusable())
                val at = enterLine(entering, { sung }, state, target, { focused == it }) { entering = false }
                LazyColumn(Modifier.height(300.dp).focusRestorer(), state) {
                    items(50) { line ->
                        Box(
                            Modifier.fillMaxWidth().height(40.dp)
                                .then(if (line == at) Modifier.focusRequester(target) else Modifier)
                                .onFocusChanged { if (it.isFocused) focused = line else if (focused == line) focused = -1 }
                                .focusable(),
                        )
                    }
                }
            }
        }
        compose.runOnIdle { button.requestFocus() }
    }

    private fun enterAt(line: Int) {
        compose.runOnIdle { sung = line; entering = true }
        compose.runOnIdle {
            assertEquals(line, focused)
            assertFalse(entering)
        }
    }

    @Test fun `focus goes to the line being sung, not the nearest`() {
        show()
        enterAt(4)
    }

    @Test fun `a line off the screen is scrolled to`() {
        show()
        enterAt(30)
    }

    @Test fun `it goes to the line now sung, not the one that had focus last`() {
        show()
        enterAt(4)
        compose.runOnIdle { button.requestFocus() }
        enterAt(6)
    }
}
