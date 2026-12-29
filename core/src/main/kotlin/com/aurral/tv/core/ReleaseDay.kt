package com.aurral.tv.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
private val wholeDate = Regex("""(\d{4})-(\d{2})-(\d{2}).*""")

/**
 * When an album came out, as "19 December", or "Out 9 January" for one still
 * to come. Null for a [date] that isn't a whole one. Without `java.time`,
 * which the oldest TVs the app runs on don't have. [short] has it as "19 Dec".
 */
fun releaseDay(date: String?, short: Boolean = false, today: String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())): String? {
    val (_, month, day) = wholeDate.matchEntire(date.orEmpty())?.destructured ?: return null
    val name = months.getOrNull(month.toInt() - 1) ?: return null
    val said = "${day.toInt()} ${if (short) name.take(3) else name}"
    val on = date!!.take(10)
    return when {
        on == today -> "Out today"
        on > today -> "Out $said"
        else -> said
    }
}
