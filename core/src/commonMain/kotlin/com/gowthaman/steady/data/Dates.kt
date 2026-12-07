package com.gowthaman.steady.data

import kotlin.math.abs
import kotlin.math.round
import kotlin.random.Random
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn

/**
 * The handful of things the JVM gives away for free and a multiplatform build does not.
 *
 * Small on purpose. Each one replaces something that used to come from `java.*`, and each
 * is a few lines rather than a dependency, because every alternative is much larger than
 * the problem.
 */

/** Today, in the device's own zone. Replaces `LocalDate.now()`. */
fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** Now, in epoch milliseconds. Replaces `System.currentTimeMillis()`. */
fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

/**
 * A year and a month, which is how the log is filed.
 *
 * The only things ever asked of it are "which file does this date belong in" and "is this
 * month before that one".
 */
data class YearMonth(val year: Int, val month: Int) : Comparable<YearMonth> {

    override fun compareTo(other: YearMonth): Int =
        compareValuesBy(this, other, { it.year }, { it.month })

    fun plusMonths(n: Int): YearMonth {
        val zero = year * 12 + (month - 1) + n
        return YearMonth(zero.floorDiv(12), zero.mod(12) + 1)
    }

    fun minusMonths(n: Int): YearMonth = plusMonths(-n)

    override fun toString(): String = "${year.pad4()}-${month.pad2()}"

    /** "Jul 2026" -- for a sentence rather than a column. */
    fun readable(): String = "${MONTH_NAMES[month - 1]} $year"

    companion object {
        fun from(date: LocalDate): YearMonth = YearMonth(date.year, date.monthNumber)
    }
}

/**
 * A short random id for a row.
 *
 * Replaces `UUID.randomUUID()`. Ids only have to be unique inside one person's folder and
 * are never compared across devices, so twelve hex characters is far more than the job
 * needs. The same width as Uncomplicated's, since both write into the same files.
 */
fun newRowId(): String {
    val hex = "0123456789abcdef"
    return buildString(12) { repeat(12) { append(hex[Random.nextInt(16)]) } }
}

fun Int.pad2(): String = if (this < 10) "0$this" else toString()

internal fun Int.pad4(): String = toString().padStart(4, '0')

/**
 * `"%.Nf"` -- round to a fixed number of decimals, keeping trailing zeros.
 *
 * `toString()` will not do: it gives 42.5 as "42.5" but 1.0/3 as "0.3333333333333333", and
 * the point of this is a fixed width before [fmt] trims it back.
 */
internal fun Double.roundedTo(decimals: Int): String {
    if (decimals <= 0) return round(this).toLong().toString()
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val scaled = round(abs(this) * factor).toLong()
    val whole = scaled / factor
    val frac = (scaled % factor).toString().padStart(decimals, '0')
    val sign = if (this < 0 && scaled != 0L) "-" else ""
    return "$sign$whole.$frac"
}

/** Rounded to [decimals], with a trailing ".0" or ".00" trimmed back off. */
fun Double.fmt(decimals: Int = 1): String {
    if (!isFinite()) return "0"
    val rounded = roundedTo(decimals)
    // Only trim inside a fraction: "1440" must not become "144".
    if (!rounded.contains('.')) return rounded
    return rounded.trimEnd('0').trimEnd('.').ifEmpty { "0" }
}

/**
 * Seconds as `m:ss`, or `h:mm:ss` past an hour.
 *
 * Used for both clock times and paces, which is why there is no unit suffix: a pace is
 * printed as "6:00" and the "/km" is the caller's business.
 */
fun formatTime(totalSec: Int): String {
    val s = totalSec.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "$h:${m.pad2()}:${sec.pad2()}" else "$m:${sec.pad2()}"
}

/**
 * `mm:ss` or `h:mm:ss` back to seconds, or null.
 *
 * Forgiving about the separator because this parses things people type: a colon, a full
 * stop, or a space all mean the same thing. Bare digits are rejected rather than guessed
 * at -- "4030" could be 40:30 or 40 minutes 30 seconds of someone's imagination.
 */
fun parseTime(raw: String): Int? {
    val parts = raw.trim().split(':', '.', ' ').filter { it.isNotBlank() }
    if (parts.size !in 2..3) return null
    val nums = parts.map { it.trim().toIntOrNull() ?: return null }
    if (nums.any { it < 0 }) return null
    return when (nums.size) {
        2 -> if (nums[1] > 59) null else nums[0] * 60 + nums[1]
        else -> if (nums[1] > 59 || nums[2] > 59) null else nums[0] * 3600 + nums[1] * 60 + nums[2]
    }
}

/**
 * "7.2km", "7200m", "4.5mi", "5k", or a bare number meaning kilometres.
 *
 * "mi" is checked before "m" or every mile would be read as a few metres. Rejects nonsense
 * rather than guessing at it: a mistyped distance that silently becomes 4.5 metres is worse
 * than a message asking again.
 */
fun parseDistanceKm(raw: String): Double? {
    val text = raw.trim().lowercase().replace(" ", "")
    val (number, factor) = when {
        text.endsWith("mi") -> text.dropLast(2) to 1.609344
        text.endsWith("km") -> text.dropLast(2) to 1.0
        text.endsWith("k") -> text.dropLast(1) to 1.0
        text.endsWith("m") -> text.dropLast(1) to 0.001
        else -> text to 1.0
    }
    val value = number.replace(',', '.').toDoubleOrNull() ?: return null
    if (value <= 0) return null
    return value * factor
}

/**
 * "5 Dec 2026" -- a date in a message to another person.
 *
 * English month names, like Uncomplicated's, and for the same reason: multiplatform has no
 * locale-aware date formatting without pulling in something far larger than this app, and a
 * French month name next to English text would be worse than consistent English. ISO dates
 * stay everywhere else; this is only for text somebody else reads.
 */
fun LocalDate.readable(): String = "$dayOfMonth ${MONTH_NAMES[monthNumber - 1]} $year"

internal val MONTH_NAMES = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

/** "3 days ago", for the one place the CLI needs to say how stale something is. */
fun agoLabel(days: Int): String = when {
    days <= 0 -> "today"
    days == 1 -> "yesterday"
    days < 14 -> "$days days ago"
    days < 60 -> "${days / 7} weeks ago"
    else -> "${days / 30} months ago"
}
