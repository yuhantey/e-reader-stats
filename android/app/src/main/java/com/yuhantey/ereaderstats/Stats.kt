package com.yuhantey.ereaderstats

import java.util.Calendar
import kotlin.math.max

/** Everything the dashboard shows for one period: all time (year = null) or one calendar year. */
class Stats private constructor(val year: Int?) {

    class BookLine(val book: BooxData.Book, val hours: Double, val highlights: Int?, val finishedHere: Boolean?)
    class Award(val name: String, val title: String, val detail: String)
    class Share(val label: String, val hours: Double)

    var booksRead = 0; private set
    var hours = 0.0; private set
    var highlights: Int? = null; private set
    var bestStreak = 0; private set
    var currentStreak = 0; private set
    var pagesRead = 0; private set
    var finished = 0; private set
    var notFinished = 0; private set

    var mostRead: BookLine? = null; private set
    var mostReadQuote: String? = null; private set

    /** Minutes read in each hour of the day, 0..23. */
    val minutesByHour = DoubleArray(24)
    /** Minutes read on each weekday, Monday first. */
    val minutesByWeekday = DoubleArray(7)
    var peakHour = -1; private set
    var readerType = ""; private set
    var nightsPastMidnight = 0; private set
    var latestNight: String? = null; private set
    var topWeekday = -1; private set
    var usualSittingMin = 0; private set

    var shareTitle = ""; private set
    val shares = ArrayList<Share>()

    val awards = ArrayList<Award>()

    /** Hours per month. Labels like "J", "F" or "Nov 25". */
    var chartLabels: List<String> = emptyList(); private set
    var chartHours: DoubleArray = DoubleArray(0); private set
    var chartTitle = ""; private set
    var chartNote = ""; private set

    val bookLines = ArrayList<BookLine>()

    companion object {
        val WEEKDAYS = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        private val MONTHS = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        private const val DAY = 86_400_000L

        fun years(s: BooxData.Snapshot, now: Long = System.currentTimeMillis()): List<Int> =
            (s.events.asSequence().map { it.time } + s.highlights.asSequence().map { it.time })
                .filter { it in 1..now }.map { cal(it).get(Calendar.YEAR) }.distinct().sortedDescending().toList()

        fun build(s: BooxData.Snapshot, year: Int?, now: Long = System.currentTimeMillis()): Stats {
            val st = Stats(year)
            st.compute(s, now)
            return st
        }

        fun cal(t: Long): Calendar = Calendar.getInstance().apply { timeInMillis = t }

        fun dayIndex(t: Long): Long {
            val c = cal(t)
            c.set(Calendar.HOUR_OF_DAY, 12); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            return (c.timeInMillis + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET)) / DAY
        }

        fun clock(t: Long): String {
            val c = cal(t)
            val h = c.get(Calendar.HOUR_OF_DAY)
            val m = c.get(Calendar.MINUTE)
            val h12 = if (h % 12 == 0) 12 else h % 12
            return "%d:%02d %s".format(h12, m, if (h < 12) "am" else "pm")
        }

        fun hourLabel(h: Int): String = when {
            h == 0 -> "12 am"
            h < 12 -> "$h am"
            h == 12 -> "12 pm"
            else -> "${h - 12} pm"
        }

        fun duration(daysOrMs: Long): String {
            val days = max(1L, daysOrMs)
            return when {
                days < 14 -> "$days day" + if (days == 1L) "" else "s"
                days < 60 -> "${days / 7} weeks"
                else -> "${days / 30} months"
            }
        }
    }

    private fun inPeriod(t: Long) = year == null || cal(t).get(Calendar.YEAR) == year

    // A tie is not evidence for naming a single winner.
    private fun <T, R : Comparable<R>> Iterable<T>.uniqueMax(score: (T) -> R): T? {
        val winner = maxByOrNull(score) ?: return null
        val best = score(winner)
        return winner.takeIf { count { score(it) == best } == 1 }
    }

    // Do not name a winner if unassigned time or marks could change the result.
    private fun <K> leader(scores: Map<K, Long>, unassigned: Long): K? {
        val best = scores.maxByOrNull { it.value } ?: return null
        val second = scores.entries.asSequence().filter { it.key != best.key }.maxOfOrNull { it.value } ?: 0L
        return best.key.takeIf { best.value - second > unassigned }
    }

    private fun compute(s: BooxData.Snapshot, now: Long) {
        val history = s.events.filter { it.time in 1..now }
        val events = history.filter { inPeriod(it.time) }
        val timed = events.filter { it.durationMs > 0 }.sortedBy { it.time }
        val hls = s.highlights.filter { it.time <= now && (year == null || (it.time > 0 && inPeriod(it.time))) }
        val currentYear = cal(now).get(Calendar.YEAR)

        // Unattributed activity still counts toward totals, never toward a named book.
        val msByBook = HashMap<String, Long>()
        val active = mutableSetOf<String>()
        for (e in events) {
            val key = e.bookKey ?: continue
            if (e.durationMs > 0) msByBook[key] = (msByBook[key] ?: 0L) + e.durationMs
            if (e.durationMs > 0 || e.type == 1 || e.type == 6) active.add(key)
        }
        val hlByBook = hls.mapNotNull { it.bookKey }.groupingBy { it }.eachCount()
        active.addAll(hlByBook.keys)
        if (year == null) {
            // A different edition or a changed file ID can leave an extra library
            // row. Do not count a possible duplicate or borrow its metadata.
            val logged = active.mapNotNull { s.books[it] }.groupBy { it.title.lowercase() }
            for (book in s.books.values) {
                if (!book.opened || book.key in active) continue
                val duplicate = logged[book.title.lowercase()].orEmpty().any {
                    it.author.isBlank() || book.author.isBlank() || it.author.equals(book.author, true)
                }
                if (!duplicate) active.add(book.key)
            }
        }
        for (key in active) {
            val b = s.books[key] ?: continue
            // Status at the end of the period is distinct from finishing *during* it.
            val finished = when {
                b.finishedAt in 1..now -> year == null || cal(b.finishedAt).get(Calendar.YEAR) <= year
                !b.statusKnown -> null
                year == null || year == currentYear -> b.finished
                else -> null // A current library flag does not date a historical finish.
            }
            val marks = if (s.highlightsAvailable) hlByBook[key] ?: 0 else null
            bookLines += BookLine(b, (msByBook[key] ?: 0L) / 3_600_000.0, marks, finished)
        }
        bookLines.sortWith(compareByDescending<BookLine> { it.hours }.thenByDescending { it.highlights }
            .thenBy { it.book.title }.thenBy { it.book.key })

        booksRead = bookLines.size
        hours = timed.sumOf { it.durationMs } / 3_600_000.0
        highlights = if (s.highlightsAvailable) hls.size else null
        pagesRead = events.count { it.type == 1 }
        finished = bookLines.count { it.finishedHere == true }
        notFinished = bookLines.count { it.finishedHere == false }

        // ---- streaks ----
        val days = timed.map { dayIndex(it.time) }.distinct().sorted()
        var run = 0
        var prev = Long.MIN_VALUE
        for (d in days) {
            run = if (d == prev + 1) run + 1 else 1
            bestStreak = max(bestStreak, run)
            prev = d
        }
        val today = dayIndex(now)
        if (days.isNotEmpty() && (days.last() == today || days.last() == today - 1)) {
            var cur = 1
            var i = days.size - 1
            while (i > 0 && days[i - 1] == days[i] - 1) { cur++; i-- }
            currentStreak = cur
        }

        // Never promote a runner-up if the actual leader has no reliable identity.
        val unassignedMs = timed.filter { it.bookKey == null }.sumOf { it.durationMs }
        leader(msByBook, unassignedMs)?.let { key ->
            mostRead = bookLines.find { it.book.key == key }
            mostRead?.let { line ->
                val own = hls.filter { it.bookKey == line.book.key }
                mostReadQuote = (own.filter { it.quote.length in 40..220 }.maxByOrNull { it.quote.length }
                    ?: own.minByOrNull { it.quote.length })?.quote
            }
        }

        // ---- when you read ----
        val nights = HashSet<Long>()
        var latestMinute = -1
        var latestEvent: BooxData.Event? = null
        var nightTie = false
        for (e in timed) {
            val c = cal(e.time)
            val h = c.get(Calendar.HOUR_OF_DAY)
            val min = e.durationMs / 60_000.0
            minutesByHour[h] += min
            val wd = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
            minutesByWeekday[wd] += min
            if (h < 5) {
                nights += dayIndex(e.time) - 1
                val m = h * 60 + c.get(Calendar.MINUTE)
                if (m > latestMinute) {
                    latestMinute = m
                    latestEvent = e
                    nightTie = false
                } else if (m == latestMinute && latestEvent?.bookKey != e.bookKey) nightTie = true
            }
        }
        if (timed.isNotEmpty()) {
            peakHour = minutesByHour.indices.maxByOrNull { minutesByHour[it] } ?: -1
            topWeekday = minutesByWeekday.indices.maxByOrNull { minutesByWeekday[it] } ?: -1
            val morning = (5..11).sumOf { minutesByHour[it] }
            val afternoon = (12..16).sumOf { minutesByHour[it] }
            val evening = (17..21).sumOf { minutesByHour[it] }
            val night = (listOf(22, 23) + (0..4)).sumOf { minutesByHour[it] }
            readerType = listOf("Morning reader" to morning, "Afternoon reader" to afternoon, "Evening reader" to evening, "Night reader" to night)
                .maxByOrNull { it.second }!!.first
        }
        nightsPastMidnight = nights.size
        latestEvent?.let { e ->
            latestNight = clock(e.time)
            if (!nightTie) s.books[e.bookKey]?.let { b -> awards += Award("Latest Night", b.title, "read until ${clock(e.time)}") }
        }

        // usual sitting: events closer than 10 minutes belong to one sitting
        val sittings = ArrayList<Long>()
        var sit = 0L
        var lastT = Long.MIN_VALUE
        for (e in timed) {
            if (lastT != Long.MIN_VALUE && e.time - lastT > 10 * 60_000L) { sittings += sit; sit = 0L }
            sit += e.durationMs
            lastT = e.time
        }
        if (sit > 0) sittings += sit
        if (sittings.isNotEmpty()) usualSittingMin = (sittings.sorted()[sittings.size / 2] / 60_000L).toInt()

        // ---- what you read: genres when the library has tags, else authors ----
        val tagged = bookLines.filter { it.book.tags.isNotEmpty() && it.hours > 0 }
        val byLabel = HashMap<String, Double>()
        if (tagged.size >= max(3, bookLines.size / 3)) {
            shareTitle = "Genres"
            tagged.forEach { byLabel[it.book.tags.first()] = (byLabel[it.book.tags.first()] ?: 0.0) + it.hours }
        } else {
            shareTitle = "Top authors"
            bookLines.filter { it.hours > 0 && it.book.author.isNotBlank() }
                .forEach { byLabel[it.book.author] = (byLabel[it.book.author] ?: 0.0) + it.hours }
        }
        val sorted = byLabel.entries.sortedByDescending { it.value }
        sorted.take(4).forEach { shares += Share(it.key, it.value) }
        val rest = sorted.drop(4).sumOf { it.value }
        if (rest > 0) shares += Share("Other", rest)

        // ---- awards ----
        val unassignedMarks = hls.count { it.bookKey == null }.toLong()
        leader(hlByBook.mapValues { it.value.toLong() }, unassignedMarks)?.let { key ->
            val book = s.books[key] ?: return@let
            awards.add(0, Award("Most Highlights", book.title, "${hlByBook[key]} highlights"))
        }
        if (year == null || year == currentYear) {
            // Seven local dates, including today. A rolling 168 hours can span eight dates.
            val recent = timed.filter { dayIndex(it.time) in (today - 6)..today }
            val totals = recent.groupBy { it.bookKey }.mapValues { entry -> entry.value.sumOf { it.durationMs } }
            leader(totals.filterKeys { it != null }, totals[null] ?: 0L)?.let { key ->
                val daysRead = recent.filter { it.bookKey == key }.map { dayIndex(it.time) }.distinct().size
                s.books[key]?.let { awards += Award("Most Read Lately", it.title, "$daysRead of the last 7 days") }
            }
        }

        // Use the entire reading history up to the first confirmed finish. Reopening
        // a book, a library status and a finish event alone cannot establish a duration.
        val firstRead = mutableMapOf<String, Long>()
        for (e in history) {
            val key = e.bookKey ?: continue
            if (e.durationMs > 0 && e.type != 6) firstRead[key] = minOf(firstRead[key] ?: e.time, e.time)
        }
        val spans = bookLines.mapNotNull { line ->
            val end = line.book.finishedAt
            val start = firstRead[line.book.key] ?: return@mapNotNull null
            if (end !in start..now || !inPeriod(end)) return@mapNotNull null
            line.book to (dayIndex(end) - dayIndex(start) + 1)
        }
        spans.uniqueMax { -it.second }?.let { (book, daysRead) ->
            awards += Award("Fastest Read", book.title, "finished in ${duration(daysRead)}")
        }
        spans.filter { it.second > 7 }.uniqueMax { it.second }?.let { (book, daysRead) ->
            awards += Award("Slowest Read", book.title, "read over ${duration(daysRead)}")
        }
        val chapters = hls.filter { it.chapter.isNotBlank() && it.bookKey in s.books }
            .groupingBy { it.bookKey to it.chapter }.eachCount().mapValues { it.value.toLong() }
        leader(chapters, unassignedMarks)?.let { entry ->
            val count = chapters.getValue(entry)
            val book = s.books[entry.first] ?: return@let
            if (count >= 2) {
                awards += Award("Most Highlighted Chapter", entry.second.take(40), "$count highlights · ${book.title}")
            }
        }

        // ---- chart: hours per month ----
        if (year != null) {
            chartHours = DoubleArray(12)
            timed.forEach { chartHours[cal(it.time).get(Calendar.MONTH)] += it.durationMs / 3_600_000.0 }
            chartLabels = MONTHS.map { it.substring(0, 1) }
            chartTitle = "Hours read each month"
        } else if (timed.isNotEmpty()) {
            val first = cal(timed.first().time)
            val last = cal(timed.last().time)
            val months = (last.get(Calendar.YEAR) - first.get(Calendar.YEAR)) * 12 + last.get(Calendar.MONTH) - first.get(Calendar.MONTH) + 1
            chartHours = DoubleArray(months)
            timed.forEach {
                val c = cal(it.time)
                val i = (c.get(Calendar.YEAR) - first.get(Calendar.YEAR)) * 12 + c.get(Calendar.MONTH) - first.get(Calendar.MONTH)
                chartHours[i] += it.durationMs / 3_600_000.0
            }
            chartLabels = (0 until months).map { i ->
                val m = (first.get(Calendar.MONTH) + i) % 12
                val y = first.get(Calendar.YEAR) + (first.get(Calendar.MONTH) + i) / 12
                if (i == 0 || m == 0) MONTHS[m].substring(0, 1) + " '" + (y % 100) else MONTHS[m].substring(0, 1)
            }
            chartTitle = "Hours read each month"
        }
        val best = chartHours.indices.maxByOrNull { chartHours[it] }
        if (best != null && chartHours[best] > 0) {
            val name = if (year != null) MONTHS[best] else {
                val first = cal(timed.first().time)
                val m = (first.get(Calendar.MONTH) + best) % 12
                MONTHS[m] + " " + (first.get(Calendar.YEAR) + (first.get(Calendar.MONTH) + best) / 12)
            }
            chartNote = "Most reading: $name (${"%.0f".format(chartHours[best])} h)"
        }
    }
}
