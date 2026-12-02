package com.yuhantey.ereaderstats

import java.util.Calendar
import kotlin.math.max

/** Everything the dashboard shows for one period: all time (year = null) or one calendar year. */
class Stats private constructor(val year: Int?) {

    class BookLine(val book: BooxData.Book, val hours: Double, val highlights: Int, val finishedHere: Boolean)
    class Award(val name: String, val title: String, val detail: String)
    class Share(val label: String, val hours: Double)

    var booksRead = 0; private set
    var hours = 0.0; private set
    var highlights = 0; private set
    var bestStreak = 0; private set
    var currentStreak = 0; private set
    var pagesRead = 0; private set
    var finished = 0; private set
    var notFinished = 0; private set

    var favourite: BookLine? = null; private set
    var favouriteQuote: String? = null; private set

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

        fun years(s: BooxData.Snapshot): List<Int> =
            s.events.map { cal(it.time).get(Calendar.YEAR) }.distinct().sortedDescending()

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

    private fun compute(s: BooxData.Snapshot, now: Long) {
        val events = s.events.filter { inPeriod(it.time) }
        val timed = events.filter { it.durationMs > 0 }.sortedBy { it.time }
        val hls = s.highlights.filter { it.time > 0 && inPeriod(it.time) }

        // ---- per book ----
        val msByBook = HashMap<String, Long>()
        val firstSeen = HashMap<String, Long>()
        val lastSeen = HashMap<String, Long>()
        for (e in events) {
            msByBook[e.bookKey] = (msByBook[e.bookKey] ?: 0L) + e.durationMs
            firstSeen[e.bookKey] = minOf(firstSeen[e.bookKey] ?: Long.MAX_VALUE, e.time)
            lastSeen[e.bookKey] = maxOf(lastSeen[e.bookKey] ?: 0L, e.time)
        }
        val hlByBook = HashMap<String, Int>()
        hls.forEach { h -> h.bookKey?.let { hlByBook[it] = (hlByBook[it] ?: 0) + 1 } }

        val activeKeys = (msByBook.keys + hlByBook.keys).filter { s.books.containsKey(it) }
        for (k in activeKeys) {
            val b = s.books.getValue(k)
            val finishedHere = b.finished && (year == null || (b.finishedAt > 0 && inPeriod(b.finishedAt)))
            bookLines += BookLine(b, (msByBook[k] ?: 0L) / 3_600_000.0, hlByBook[k] ?: 0, finishedHere)
        }
        bookLines.sortWith(compareByDescending<BookLine> { it.hours }.thenByDescending { it.highlights })

        // ---- headline numbers ----
        booksRead = if (year == null) max(s.openedBooks, activeKeys.size) else activeKeys.size
        hours = events.sumOf { it.durationMs } / 3_600_000.0
        highlights = if (year == null) s.highlights.size else hls.size
        pagesRead = events.count { it.type == 1 }
        finished = bookLines.count { it.finishedHere }
        notFinished = max(0, booksRead - finished)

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

        // ---- favourite ----
        val maxHl = max(1, bookLines.maxOfOrNull { it.highlights } ?: 1)
        val maxH = maxOf(0.01, bookLines.maxOfOrNull { it.hours } ?: 0.01)
        favourite = bookLines.maxByOrNull { 0.55 * it.highlights / maxHl + 0.45 * it.hours / maxH + if (it.finishedHere) 0.1 else 0.0 }
        favourite?.let { f ->
            val all = s.highlights.filter { it.bookKey == f.book.key }
            val own = all.filter { inPeriod(it.time) }.ifEmpty { all }
            favouriteQuote = (own.filter { it.quote.length in 40..220 }.maxByOrNull { it.quote.length } ?: own.minByOrNull { it.quote.length })?.quote
        }

        // ---- when you read ----
        val nights = HashSet<Long>()
        var latestMinute = -1
        var latestEvent: BooxData.Event? = null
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
                if (m > latestMinute) { latestMinute = m; latestEvent = e }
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
            s.books[e.bookKey]?.let { b -> awards += Award("Latest Night", b.title, "read until ${clock(e.time)}") }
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
        bookLines.filter { it.highlights > 0 }.maxByOrNull { it.highlights }?.let {
            awards.add(0, Award("Most Highlights", it.book.title, "${it.highlights} highlights"))
        }
        val periodEnd = if (year == null) now else minOf(now, cal(now).apply { set(year, 11, 31, 23, 59, 59) }.timeInMillis)
        if (year == null || year == cal(now).get(Calendar.YEAR)) {
            val since = periodEnd - 7 * DAY
            val recent = timed.filter { it.time >= since }
            recent.groupBy { it.bookKey }.maxByOrNull { g -> g.value.sumOf { it.durationMs } }?.let { (k, list) ->
                val nightsRead = list.map { dayIndex(it.time) }.distinct().size
                s.books[k]?.let { awards += Award("Most Read Lately", it.title, "$nightsRead of the last 7 days") }
            }
        }
        bookLines.filter { it.finishedHere && it.book.finishedAt > 0 && firstSeen[it.book.key] != null }
            .minByOrNull { it.book.finishedAt - firstSeen.getValue(it.book.key) }?.let {
                val d = (it.book.finishedAt - firstSeen.getValue(it.book.key)) / DAY + 1
                awards += Award("Fastest Read", it.book.title, "finished in ${duration(d)}")
            }
        bookLines.filter { firstSeen[it.book.key] != null && it.hours > 0.5 }
            .maxByOrNull { lastSeen.getValue(it.book.key) - firstSeen.getValue(it.book.key) }?.let {
                val d = (lastSeen.getValue(it.book.key) - firstSeen.getValue(it.book.key)) / DAY + 1
                if (d > 7) awards += Award("Slowest Read", it.book.title, "read over ${duration(d)}")
            }
        hls.filter { it.chapter.isNotBlank() && it.bookKey != null }
            .groupBy { it.bookKey + "\u0000" + it.chapter }
            .maxByOrNull { it.value.size }?.let { (_, list) ->
                if (list.size >= 2) {
                    val b = s.books[list.first().bookKey]
                    awards += Award("Most Highlighted Chapter", list.first().chapter.take(40), "${list.size} highlights" + (b?.let { " · ${it.title}" } ?: ""))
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
