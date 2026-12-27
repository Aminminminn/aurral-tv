package com.aurral.tv.ui.components

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusMemoryTest {
    private val item = FocusRequester()

    private fun FocusMemory.give(key: String) = claimPrimary { focusChanged(key, item, true); true }
    private fun FocusMemory.move(from: String, to: String?) {
        focusChanged(from, item, false)
        if (to != null) focusChanged(to, item, true)
    }

    @Test fun `a screen settles only once an item has taken focus`() {
        val memory = FocusMemory(null)
        assertFalse(memory.claim { false })
        assertFalse(memory.claim { error("not attached yet") })
        assertFalse(memory.settled)
        assertTrue(memory.claim { true })
        assertTrue(memory.settled)
        memory.startOver()
        assertFalse(memory.settled)
    }

    @Test fun `the primary item starts, or the one Back returns to`() {
        assertTrue(FocusMemory(null).wants("radio", primary = true))
        assertFalse(FocusMemory(null).wants("shuffle", primary = false))
        assertTrue(FocusMemory("album").wants("album", primary = false))
        assertFalse(FocusMemory("album").wants("radio", primary = true))
    }

    @Test fun `a primary item that arrives late takes over from the one before it`() {
        val memory = FocusMemory(null)
        memory.give("radio")
        assertFalse(memory.wants("radio", primary = true))
        assertFalse(memory.wants("shuffle", primary = false))
        assertTrue(memory.wants("resume", primary = true))
        memory.focusChanged("radio", item, false)
        memory.give("resume")
        assertEquals("resume", memory.key)
        assertFalse(memory.wants("resume", primary = true))
    }

    @Test fun `Back lands on the card opened, though its row sends focus to the first`() {
        val memory = FocusMemory("second")
        var asked = 0
        val taken = memory.claim {
            memory.goTo("second") {
                // Entering the row goes to its first card; from there, any card can be reached.
                if (asked++ == 0) memory.focusChanged("first", item, true) else memory.move("first", "second")
                true
            }
        }
        assertTrue(taken)
        assertEquals("second", memory.key)
        assertEquals(2, asked)
        // Nothing more is asked of a card that took focus, or that couldn't.
        assertTrue(memory.goTo("second") { asked++; true })
        assertFalse(memory.goTo("other") { asked++; false })
        assertEquals(4, asked)
    }

    @Test fun `it doesn't take focus from where the listener went`() {
        val memory = FocusMemory(null)
        memory.give("radio")
        memory.move("radio", "shuffle")
        assertFalse(memory.wants("resume", primary = true))
        // Nor once they come back to where they started.
        memory.move("shuffle", "radio")
        assertFalse(memory.wants("resume", primary = true))
        // Or are in the side menu.
        val other = FocusMemory(null)
        other.give("radio")
        other.move("radio", null)
        assertFalse(other.wants("resume", primary = true))
    }
}
