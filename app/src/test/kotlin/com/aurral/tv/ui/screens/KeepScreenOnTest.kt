package com.aurral.tv.ui.screens

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeepScreenOnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the TV stays on only while asked`() {
        var on by mutableStateOf(false)
        var there by mutableStateOf(true)
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            if (there) KeepScreenOn(on)
        }
        compose.runOnIdle { assertFalse(view.keepScreenOn); on = true }
        compose.runOnIdle { assertTrue(view.keepScreenOn); on = false }
        compose.runOnIdle { assertFalse(view.keepScreenOn); on = true }
        // Leaving Now Playing gives the TV its screensaver back.
        compose.runOnIdle { assertTrue(view.keepScreenOn); there = false }
        compose.runOnIdle { assertFalse(view.keepScreenOn) }
    }
}
