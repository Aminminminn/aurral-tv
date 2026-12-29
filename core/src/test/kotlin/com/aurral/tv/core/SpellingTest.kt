package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpellingTest {
    /** Artists as the catalogue listed them for parts of the words below, best known first. */
    private val artists = listOf(
        "Mariah Carey", "Maria Callas", "Mary J. Blige", "the pillows", "Pillowsnake", "Beyoncé", "Radiohead", "Metallica", "Metalite",
        "Rihanna", "Ariana Grande", "Tyler, The Creator", "Taylor Swift", "Gorillaz", "Coldplay", "Drake", "Drake Bell", "Drakeo the Ruler",
        "Stromae", "Daft Punk", "Joey Bada$$", "Erykah Badu", "Lana Del Rey", "Arctic Monkeys", "Kendrick Lamar", "SZA", "Elodie Brûlée",
    )

    @Test fun `a slip or two leads to the artist`() {
        val meant = mapOf(
            "maria carey" to "Mariah Carey", "mariah cary" to "Mariah Carey", "pilows" to "the pillows", "the pilows" to "the pillows",
            "beyonse" to "Beyoncé", "radiohed" to "Radiohead", "metalica" to "Metallica", "rihana" to "Rihanna", "arianna grande" to "Ariana Grande",
            "tyler the creater" to "Tyler, The Creator", "taylor swfit" to "Taylor Swift", "gorilaz" to "Gorillaz", "colplay" to "Coldplay",
            "drakke" to "Drake", "stromea" to "Stromae", "dafy punk" to "Daft Punk", "joey badas" to "Joey Bada$$", "erikah badu" to "Erykah Badu",
            "lana del ray" to "Lana Del Rey", "arctic monkey" to "Arctic Monkeys", "kendrik lamar" to "Kendrick Lamar", "elodie brule" to "Elodie Brûlée",
        )
        for ((typed, artist) in meant) assertEquals(typed, artist, Spelling.closest(typed, artists).firstOrNull())
    }

    @Test fun `what is spelled right, or is something else, brings up nothing`() {
        for (typed in listOf("Drake", "daft punk", "beyonce", "The Pillows", "pillows", "joey badass", "queen", "xyz", "sz", "", "  ", "nirvana")) {
            assertEquals(typed, emptyList<String>(), Spelling.closest(typed, artists))
        }
    }

    @Test fun `a name half typed isn't a slip`() {
        assertEquals(emptyList<String>(), Spelling.closest("cold", listOf("Coldplay")))
        assertEquals(emptyList<String>(), Spelling.closest("radio", listOf("Radiohead")))
        assertEquals(listOf("Garden Signal (Deluxe Edition)"), Spelling.closest("gardn signal", listOf("Garden Signal (Deluxe Edition)")))
    }

    @Test fun `artists come before songs named after a slip`() {
        assertEquals(listOf("Lana Del Rey"), Spelling.closest("lana del ray", listOf("Lana Del Rey"), listOf("Lana Del Ray")))
        assertEquals(listOf("Garden Signal"), Spelling.closest("gardn signal", listOf("Signal"), listOf("Garden Signal")))
    }

    @Test fun `the name of an artist brings up no songs like it`() {
        assertEquals(emptyList<String>(), Spelling.closest("queen", listOf("Queen"), listOf("Queen II")))
        assertEquals(emptyList<String>(), Spelling.closest("beyonce", listOf("Beyoncé", "Beyonde"), listOf("Beyoncé Live")))
        assertTrue(Spelling.same("the pillows", "Pillows"))
        assertFalse(Spelling.same("", "???"))
    }

    @Test fun `the search is tried again with parts that may be right`() {
        assertEquals(listOf("maria", "carey", "mar"), Spelling.parts("Maria  Carey"))
        assertEquals(listOf("radio", "radi", "rad"), Spelling.parts("radiohed"))
        assertEquals(listOf("pil"), Spelling.parts("pilows"))
        assertEquals(listOf("pil"), Spelling.parts("the pilows"))
        assertEquals(emptyList<String>(), Spelling.parts("sza"))
        assertEquals(emptyList<String>(), Spelling.parts(" "))
        assertTrue(Spelling.parts("tyler the creater").size <= 4)
    }

    @Test fun `the day an album comes out`() {
        val today = "2026-12-29"
        assertEquals("19 December", releaseDay("2026-12-19", today = today))
        assertEquals("Out today", releaseDay("2026-12-29", today = today))
        assertEquals("Out 9 January", releaseDay("2027-01-09T00:00:00Z", today = today))
        assertEquals("Out 9 Jan", releaseDay("2027-01-09", short = true, today = today))
        for (unknown in listOf(null, "", "2026", "2026-12", "2026-00-10")) assertEquals(null, releaseDay(unknown, today = today))
    }
}
