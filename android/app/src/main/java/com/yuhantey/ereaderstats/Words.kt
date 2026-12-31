package com.yuhantey.ereaderstats

/**
 * The words Stats puts into labels and awards. English by default, so tests and
 * logic never depend on a language; the screens pass the reader's language.
 * Award names stay English IDs in Stats; [awardName] translates them for display.
 */
class Words(
    val months: List<String> = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"),
    val weekdays: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
    /** Morning, afternoon, evening, night. */
    val readerTypes: List<String> = listOf("Morning reader", "Afternoon reader", "Evening reader", "Night reader"),
    val other: String = "Other",
    private val am: String = "am",
    private val pm: String = "pm",
    /** True when the period goes before the time, as in Chinese: 下午 9:41. */
    private val periodFirst: Boolean = false,
    private val highlightsFmt: String = "%d highlights",
    private val lastDaysFmt: String = "%1\$d of the last %2\$d days",
    private val finishedInFmt: String = "finished in %s",
    private val readOverFmt: String = "read over %s",
    private val readUntilFmt: String = "read until %s",
    private val chapterFmt: String = "%1\$d highlights · %2\$s",
    private val dayFmt: String = "%d day",
    private val daysFmt: String = "%d days",
    private val weeksFmt: String = "%d weeks",
    private val monthsFmt: String = "%d months",
    private val monthYearFmt: String = "%1\$s %2\$d",
    private val awardNames: Map<String, String> = emptyMap()
) {
    fun highlights(n: Int) = highlightsFmt.format(n)
    fun lastDays(days: Int, window: Int) = lastDaysFmt.format(days, window)
    fun finishedIn(span: String) = finishedInFmt.format(span)
    fun readOver(span: String) = readOverFmt.format(span)
    fun readUntil(time: String) = readUntilFmt.format(time)
    fun chapter(n: Int, book: String) = chapterFmt.format(n, book)
    fun monthYear(month: String, year: Int) = monthYearFmt.format(month, year)
    fun awardName(id: String) = awardNames[id] ?: id

    fun clock(h24: Int, minute: Int): String {
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val period = if (h24 < 12) am else pm
        return if (periodFirst) "$period %d:%02d".format(h12, minute) else "%d:%02d %s".format(h12, minute, period)
    }

    fun hour(h24: Int): String {
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val period = if (h24 < 12) am else pm
        return if (periodFirst) "$period $h12" else "$h12 $period"
    }

    fun span(days: Long): String = when {
        days < 14 -> (if (days == 1L) dayFmt else daysFmt).format(days)
        days < 60 -> weeksFmt.format(days / 7)
        else -> monthsFmt.format(days / 30)
    }

    companion object {
        val EN = Words()
    }
}
