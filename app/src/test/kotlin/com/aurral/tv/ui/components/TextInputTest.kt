package com.aurral.tv.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class TextInputTest {
    @get:Rule val compose = createComposeRule()

    private var text by mutableStateOf("")
    private val told = mutableListOf<String>()
    private val field get() = compose.onNode(hasSetTextAction())

    @Test fun `only what is typed in the field is told, not what it is given`() {
        compose.setContent { TextInput(text, { told += it; text = it }, "Name") }
        for (typed in listOf("l", "ll", "ll ", "")) {
            compose.runOnIdle { text = typed }
            field.assertTextContains(typed)
        }
        assertEquals(emptyList<String>(), told)

        compose.runOnIdle { text = "pap" }
        field.performTextInput("er")
        compose.waitForIdle()
        assertEquals("paper", text)
        compose.runOnIdle { text = "pap" }
        field.assertTextContains("pap")
        assertEquals("paper", told.last())
    }

    @Test fun `arrows leave a field with keys elsewhere, but move its cursor while the TV's keyboard is on it`() {
        val keyboard = TvKeyboard()
        compose.setContent {
            Row {
                Box(Modifier.size(40.dp).testTag("beside").focusable())
                TextInput("paper", {}, "Name", Modifier.width(300.dp), onPress = {}, tvKeyboard = keyboard)
            }
        }
        fun left() = compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        field.requestFocus()
        left()
        compose.onNodeWithTag("beside").assertIsFocused()

        compose.runOnIdle { keyboard.open() }
        field.assertIsFocused()
        repeat(3) { left() }
        field.assertIsFocused()
    }
}
