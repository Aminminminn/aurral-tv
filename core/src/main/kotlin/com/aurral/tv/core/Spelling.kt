package com.aurral.tv.core

import java.text.Normalizer

/**
 * Finds what somebody meant when a search found nothing. Aurral matches whole
 * words and the starts of words, so one wrong letter hides everything. It is
 * asked again for parts of what was typed that may be right ([parts]), and the
 * names that come back are compared with the whole of it ([closest]).
 */
object Spelling {
    private val marks = Regex("\\p{Mn}+")
    private val others = Regex("[^\\p{L}\\p{N}]+")

    /** [text] as names are compared: no case, accents or punctuation, and "Joey Bada$$" as it is said. */
    fun plain(text: String): String {
        val spoken = text.lowercase().replace('$', 's').replace("&", " and ").replace("'", "").replace("’", "")
        return Normalizer.normalize(spoken, Normalizer.Form.NFD).replace(marks, "").replace(others, " ").trim()
    }

    /** How many letters may be wrong in something this long. */
    private fun allowance(length: Int) = when {
        length < 4 -> 0
        length < 8 -> 1
        length < 13 -> 2
        else -> 3
    }

    /**
     * What to search for in place of [typed], the most telling first: for
     * several words each of the longest, as the mistake is likely in only one,
     * and then the start of a word, for a mistake further on in it.
     */
    fun parts(typed: String): List<String> {
        val whole = plain(typed)
        val words = whole.split(' ').filter { it.length >= 3 && it != "the" }.sortedByDescending { it.length }
        val longest = words.firstOrNull() ?: return emptyList()
        val parts = mutableListOf<String>()
        if (words.size > 1) parts += words.take(2)
        if (longest.length >= 7) parts += longest.dropLast(3)
        if (longest.length >= 5) parts += longest.take((longest.length + 1) / 2)
        parts += longest.take(3)
        return parts.filter { it != whole }.distinct()
    }

    /** Whether [typed] is [name] to the letter, but for case, accents, punctuation and a "the". */
    fun same(typed: String, name: String): Boolean = plain(typed).let { it.isNotEmpty() && withoutThe(it) == withoutThe(plain(name)) }

    /**
     * [closest] among what a search found: artists before titles, as people have
     * named songs after misspelt artists. None at all for the name of an artist.
     */
    fun closest(typed: String, artists: Collection<String>, titles: Collection<String>): List<String> =
        if (artists.any { same(typed, it) }) emptyList() else closest(typed, artists).ifEmpty { closest(typed, titles) }

    /** The [names] that [typed] is a slip away from, closest first, at most [limit]. None if it is one of them. */
    fun closest(typed: String, names: Collection<String>, limit: Int = 4): List<String> {
        val asked = withoutThe(plain(typed))
        val allowed = allowance(asked.length)
        if (allowed == 0) return emptyList()
        val scored = names.distinctBy(::plain).map { it to distance(asked, withoutThe(plain(it))) }
        if (scored.any { it.second == 0f }) return emptyList()
        // The order they came in decides between equals: the server puts the best known first.
        return scored.filter { it.second <= allowed + 0.5f }.sortedBy { it.second }.take(limit).map { it.first }
    }

    private fun withoutThe(name: String) = if (name.length > 6) name.removePrefix("the ") else name

    /**
     * How many letters to add, drop, change or swap with their neighbour to
     * make [typed] of [name]. Only the start of the name may have been typed,
     * and then it counts half a letter more.
     */
    internal fun distance(typed: String, name: String): Float {
        var before = IntArray(0)
        var last = IntArray(name.length + 1) { it }
        for (i in 1..typed.length) {
            val row = IntArray(name.length + 1)
            row[0] = i
            for (j in 1..name.length) {
                val same = typed[i - 1] == name[j - 1]
                var least = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (same) 0 else 1)
                if (i > 1 && j > 1 && typed[i - 1] == name[j - 2] && typed[i - 2] == name[j - 1]) least = minOf(least, before[j - 2] + 1)
                row[j] = least
            }
            before = last
            last = row
        }
        // Words, not letters, may be missing at the end: "bill" is not a slip of "billie".
        val start = name.indices.filter { name[it] == ' ' }.minOfOrNull { last[it] + 0.5f } ?: Float.MAX_VALUE
        return minOf(last[name.length].toFloat(), start)
    }
}
