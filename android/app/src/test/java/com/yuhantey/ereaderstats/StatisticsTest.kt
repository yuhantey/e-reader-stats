package com.yuhantey.ereaderstats

import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Feed synthetic NeoReader rows through the production reader and dashboard. */
class StatisticsTest {
    private val original = TimeZone.getDefault()
    @Before fun useReaderZone() { TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore")) }
    @After fun restoreZone() { TimeZone.setDefault(original) }

    private fun time(day: String, at: String = "12:00") =
        LocalDateTime.parse("${day}T$at").atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val now get() = time("2026-12-27")
    private val quote = "A quiet afternoon offered time to read and write."
    private fun log(id: String, title: String, minutes: Int = 60, day: String = "2026-12-26", type: Int = 1) =
        mapOf("md5" to id, "title" to title, "type" to type.toString(), "durationTime" to (minutes * 60_000L).toString(),
            "eventTime" to time(day).toString())
    private fun end(id: String, title: String, day: String) = log(id, title, 0, day, 6)
    private fun mark(id: String, text: String = quote, day: String = "2026-12-26") =
        mapOf("md5" to id, "quote" to text, "createdAt" to time(day).toString(), "status" to "0")
    private fun lib(id: String, title: String, author: String, done: Boolean = false) =
        mapOf("hashTag" to id, "title" to title, "authors" to author, "readingStatus" to if (done) "2" else "0",
            "lastAccess" to time("2026-12-26").toString())
    private val orchard get() = log("a", "Orchard", 120) + ("author" to "A. Lin")
    private val harbour get() = log("b", "Harbour", 10) + ("author" to "B. Lee")
    private val sharedText get() = listOf(orchard, harbour).map { it + mapOf(
        "type" to "2", "orgText" to quote, "durationTime" to "0") }

    private fun read(
        logs: List<Map<String, String>>,
        marks: List<Map<String, String>> = emptyList(),
        books: List<Map<String, String>> = emptyList(),
        failAfterRows: BooxData.Source? = null
    ) = BooxData.read(now) { source, accept ->
        val rows = when (source) {
            BooxData.Source.LIBRARY -> books
            BooxData.Source.LOG -> logs
            BooxData.Source.MARKS -> marks
        }
        rows.forEach { data -> accept(BooxData.Row { data[it] }) }
        if (source == failAfterRows) error("simulated cursor failure")
    }

    private fun BooxData.Snapshot.stats(year: Int? = 2026) = Stats.build(this, year, now)
    private fun Stats.award(name: String) = awards.singleOrNull { it.name == name }

    @Test fun stableIdBeatsSharedTextInEitherOrderIncludingWallpaper() {
        for (order in listOf(sharedText, sharedText.reversed(), sharedText.takeLast(1))) {
            val s = read(listOf(orchard, harbour) + order, listOf(mark("a")))
            assertEquals("a", s.highlights.single().bookKey)
            val stats = s.stats()
            assertEquals(listOf(1, 0), stats.bookLines.map { it.highlights })
            assertEquals("Orchard", stats.mostRead?.book?.title)
            assertEquals("Orchard", stats.award("Most Highlights")?.title)
            assertEquals("Orchard", Wallpapers.pickQuotes(s, 1).single().book)
        }
    }

    @Test fun noMatchByTextEvenWhenOnlyOneLogContainsIt() {
        for (order in listOf(sharedText, sharedText.take(1))) {
            val s = read(listOf(orchard, harbour) + order, listOf(mark("") - "md5"))
            assertNull(s.highlights.single().bookKey)
            assertEquals(1, s.stats().highlights)
            assertEquals(0, s.stats().bookLines.sumOf { it.highlights ?: 0 })
            assertNull(s.stats().award("Most Highlights"))
            assertNull(s.stats().mostReadQuote)
            assertEquals("", Wallpapers.pickQuotes(s, 1).single().book)
        }
    }

    @Test fun longQuotesWithTheSamePrefixDoNotCollide() {
        val prefix = "abcdef".repeat(20)
        val b = sharedText.last() + ("orgText" to prefix + "another ending")
        val s = read(listOf(orchard, harbour, b), listOf(mark("a", prefix + "my ending")))
        assertEquals("a", s.highlights.single().bookKey)
    }

    @Test fun titlesPathsAndAuthorsCannotOverrideLogIdentity() {
        val cpp = log("old", "C++") + mapOf("author" to "A. Lin", "path" to "/Books/today")
        val library = listOf(lib("one", "C++", "A. Lin"),
            lib("two", "C#", "B. Lee", true) + ("nativeAbsolutePath" to "/Books/today"))
        for (order in listOf(library, library.reversed())) {
            val line = read(listOf(cpp), books = order).stats().mostRead!!
            assertEquals("C++", line.book.title)
            assertEquals("A. Lin", line.book.author)
            assertNotEquals(true, line.finishedHere)
        }
        val exact = read(listOf(cpp + ("md5" to "one")), books = library)
        assertEquals("C++", exact.books.getValue("one").title)
        val twins = listOf(lib("one", "The Journey", "A. Lin"), lib("two", "The Journey", "B. Lee", true))
        val s = read(listOf(cpp + ("title" to "The Journey")), books = twins)
        assertEquals("A. Lin", s.books.getValue("old").author)
        assertFalse(s.books.getValue("old").finished)
    }

    @Test fun combineMixedIdRowsWithoutLosingTimeOrCountingABookTwice() {
        val doc = orchard + ("docId" to "doc-a")
        for (rows in listOf(listOf(doc, doc - "md5"), listOf(doc - "md5", doc))) {
            val s = read(rows, listOf(mark("") + ("docId" to "doc-a")))
            assertEquals("a", s.highlights.single().bookKey)
            assertEquals(1, s.stats().booksRead)
            assertEquals(4.0, s.stats().bookLines.single().hours, 0.0)
        }
    }

    @Test fun conflictingIdsOrReusedDocCannotAssignMarks() {
        val logs = listOf(orchard + ("docId" to "first"), harbour + ("docId" to "second"))
        val marks = listOf(mark("a") + ("docId" to "second"), mark("unknown") + ("docId" to "first"))
        assertTrue(read(logs, marks).highlights.all { it.bookKey == null })
        val reused = listOf(orchard, harbour, orchard - "md5").map { it + ("docId" to "shared") }
        val s = read(reused, listOf(mark("") + ("docId" to "shared")))
        assertNull(s.highlights.single().bookKey)
        assertTrue(s.stats().bookLines.isEmpty())
    }

    @Test fun deletedRowsCannotChangeIdentityOrCounts() {
        val old = log("a", "Former name") + ("action" to "delete")
        val s = read(listOf(orchard, old, old), listOf(mark("a"), mark("b") + ("status" to "1")))
        assertEquals("Orchard", s.stats().mostRead?.book?.title)
        assertEquals(2.0, s.stats().hours, 0.0)
        assertEquals("a", s.highlights.single().bookKey)
    }

    @Test fun varyingTextUnderOneIdIsStillOneBook() {
        // Same ID means same file. Boox can log a file under its file name and its real title.
        for (variant in listOf(orchard + mapOf("title" to "Orchard (Z-Library).pdf", "durationTime" to "60000"),
                               orchard + mapOf("author" to "Other", "durationTime" to "60000"))) {
            val s = read(listOf(orchard, variant, harbour), listOf(mark("a") + ("chapter" to "One"),
                mark("a", "A second note") + ("chapter" to "One")))
            val stats = s.stats()
            assertEquals(listOf("Orchard", "Harbour"), stats.bookLines.map { it.book.title })
            assertEquals("A. Lin", stats.bookLines.first().book.author)
            assertEquals("Orchard", stats.mostRead?.book?.title)
            assertTrue(s.events.none { it.bookKey == null })
            assertEquals(2, stats.highlights)
            assertTrue(s.highlights.all { it.bookKey == "a" })
        }
    }

    @Test fun libraryAndLogLinkThroughOneSharedDocumentId() {
        // This Boox gives the library and the log different IDs, but the same document ID.
        val library = lib("lib-1", "Cracking the Coding Interview", "Gayle Laakmann McDowell", true) + ("docId" to "d1")
        val logged = log("md5-1", "Cracking the Coding Interview (Z-Library).pdf", 90) + ("docId" to "d1")
        val s = read(listOf(logged, harbour), listOf(mark("md5-1")), listOf(library))
        val st = s.stats()
        assertEquals("Cracking the Coding Interview", st.mostRead?.book?.title)
        assertEquals(true, st.mostRead?.finishedHere)
        assertEquals(2, st.booksRead)
        assertTrue(s.events.none { it.bookKey == null })
        assertNotNull(s.highlights.single().bookKey)
    }

    @Test fun unreadableAuthorsAreIgnored() {
        val st = read(listOf(log("a", "Orchard") + ("author" to "\uFFFD"))).stats()
        assertEquals("", st.bookLines.single().book.author)
    }

    @Test fun missingIdentityCannotInventBookOrWinAwards() {
        val s = read(listOf(orchard - "title", harbour - "md5", log("c", "Untitled book")))
        val st = s.stats()
        assertEquals(0, st.booksRead)
        assertNull(st.mostRead)
        assertTrue(st.awards.isEmpty())
        assertTrue(st.hours > 0)
    }

    @Test fun rankByTimeOnlyAndDoNotInventATieBreaker() {
        val s = read(listOf(orchard, harbour), listOf(mark("b")))
        assertEquals("Orchard", s.stats().mostRead?.book?.title)
        assertNull(s.stats().mostReadQuote)
        assertEquals("Harbour", s.stats().award("Most Highlights")?.title)
        assertNull(read(listOf(orchard, log("b", "Harbour", 120))).stats().mostRead)
        assertNull(read(listOf(log("empty", "Demo", 0, type = 2))).stats().mostRead)
    }

    @Test fun yearIncludesHighlightOnlyYearsButNeverBorrowsQuotes() {
        val s = read(listOf(orchard), listOf(mark("a", day = "2025-06-30")))
        assertEquals(listOf(2026, 2025), Stats.years(s, now))
        assertEquals(0, s.stats().highlights)
        assertNull(s.stats().mostReadQuote)
        assertEquals(1, s.stats(2025).highlights)
        assertEquals(quote, s.stats(null).mostReadQuote)
    }

    @Test fun crossYearSpeedUsesRealStartEvenWithNoJanuaryPage() {
        val logs = listOf(log("a", "Orchard", day = "2025-10-01"), end("a", "Orchard", "2026-01-02"),
            log("b", "Harbour", day = "2026-01-03"), end("b", "Harbour", "2026-01-05"))
        for (rows in listOf(logs, logs + log("a", "Orchard", day = "2026-01-01"))) {
            val s = read(rows)
            for (stats in listOf(s.stats(), s.stats(null))) {
                assertEquals("Harbour", stats.award("Fastest Read")?.title)
                assertEquals("finished in 3 days", stats.award("Fastest Read")?.detail)
                assertEquals("Orchard", stats.award("Slowest Read")?.title)
            }
        }
    }

    @Test fun noSpeedFromFinishOnlyLastAccessOrRereading() {
        val s = read(listOf(end("x", "Demo", "2026-01-01"), orchard, harbour, end("b", "Harbour", "2025-11-13")),
            books = listOf(lib("a", "Orchard", "A. Lin", true)))
        assertNull(s.stats().award("Fastest Read"))
        assertNull(s.stats(null).award("Fastest Read"))
        assertEquals(3, s.stats().finished)
        assertEquals(0, s.stats().notFinished)
        assertEquals(0L, s.books.getValue("a").finishedAt)
    }

    @Test fun openedLibraryBooksAreNotAssumedUnfinishedWhenLogsAreMissing() {
        val a = lib("a", "Orchard", "A. Lin", true)
        val b = lib("b", "Harbour", "B. Lee", true)
        val stats = read(listOf(orchard), books = listOf(a, b, b)).stats(null)
        assertEquals(2, stats.booksRead)
        assertEquals(2, stats.bookLines.size)
        assertEquals(2, stats.finished)
        assertEquals(0, stats.notFinished)
    }

    @Test fun errorsNeverExposePartialResultsAsCompleteCounts() {
        val s = read(listOf(orchard), listOf(mark("a")), failAfterRows = BooxData.Source.MARKS)
        assertFalse(s.highlightsAvailable)
        assertTrue(s.problems.isNotEmpty())
        assertNull(s.stats().highlights)
        assertNull(s.stats().bookLines.single().highlights)
        assertEquals(0, read(listOf(orchard)).stats().highlights)
        val failedLog = read(listOf(orchard), failAfterRows = BooxData.Source.LOG)
        assertFalse(failedLog.readingAvailable)
        assertTrue(failedLog.events.isEmpty())
    }

    @Test fun sevenLocalDatesExcludeFutureAndTheEighthDate() {
        val rows = (20..28).map { log("a", "Orchard", day = "2026-12-$it") }
        val stats = read(rows).stats()
        assertEquals("7 of the last 7 days", stats.award("Most Read Lately")?.detail)
        assertEquals(8.0, stats.hours, 0.0)
        assertEquals(8, stats.currentStreak)
    }

    @Test fun docOnlyBookAndConflictingAnnotationAreNotMerged() {
        val docBook = (harbour - "md5") + ("docId" to "doc-b")
        val marks = listOf(mark("a") + ("docId" to "doc-b"), mark("") + ("docId" to "doc-b"))
        val s = read(listOf(orchard, docBook), marks)
        assertNull(s.highlights.first().bookKey)
        assertEquals("Harbour", s.books[s.highlights.last().bookKey]?.title)
        assertNull(s.stats().award("Most Highlights"))
    }

    @Test fun libraryAliasesDoNotDuplicateAFileOrCopyAnUnrelatedFinish() {
        val library = lib("alias", "Orchard", "A. Lin", true) + ("digest" to "a")
        val s = read(listOf(orchard), listOf(mark("alias")), listOf(library))
        assertEquals("a", s.highlights.single().bookKey)
        assertEquals(1, s.stats(null).booksRead)
        assertTrue(s.stats(null).bookLines.single().finishedHere == true)
        // Different IDs, same title and author, and no other candidate: one book, and its finish counts.
        val separate = read(listOf(orchard), books = listOf(library - "digest")).stats(null)
        assertEquals(1, separate.bookLines.size)
        assertTrue(separate.bookLines.single().finishedHere == true)
    }

    @Test fun titleJoinIgnoresCaseFileExtensionAndAuthorDots() {
        val log = log("x", "orchard.epub", 120) + ("author" to "A Lin")
        val s = read(listOf(log, harbour), books = listOf(lib("lib-1", "Orchard", "A. Lin", true)))
        val st = s.stats(null)
        assertEquals(listOf("Orchard", "Harbour"), st.bookLines.map { it.book.title })
        assertEquals(1, st.finished)
        assertEquals("Orchard", st.mostRead?.book?.title)
        assertEquals("x", st.bookLines.first().book.key)
    }

    @Test fun titleJoinNeverPicksBetweenTwoCandidates() {
        val twins = listOf(lib("l1", "Orchard", "", true), lib("l2", "Orchard", "", false))
        val st = read(listOf(log("x", "Orchard", 120)), books = twins).stats(null)
        val line = st.bookLines.single { it.book.key == "x" }
        assertNull(line.finishedHere)
        val twoLogs = read(listOf(log("x", "Orchard", 120), log("y", "Orchard", 30)),
            books = listOf(lib("l1", "Orchard", "", true))).stats(null)
        assertTrue(twoLogs.bookLines.none { it.finishedHere == true && it.book.key in setOf("x", "y") })
    }

    @Test fun titleJoinNeedsMatchingAuthors() {
        val st = read(listOf(orchard), books = listOf(lib("l1", "Orchard", "Someone Else", true))).stats(null)
        assertNull(st.bookLines.single { it.book.key == "a" }.finishedHere)
    }

    @Test fun spellingsOfOneTitleInTheLogDoNotHideTheBook() {
        val s = read(listOf(log("a", "Orchard", 60), log("a", "orchard.EPUB", 60), harbour))
        val st = s.stats()
        assertEquals("Orchard", st.mostRead?.book?.title)
        assertEquals(2.0, st.bookLines.first().hours, 0.0)
        assertTrue(s.events.none { it.bookKey == null })
    }

    @Test fun mostReadLatelyLooksBackThirtyDaysInAQuietWeek() {
        val rows = listOf(log("a", "Orchard", 40, "2026-12-10"), log("a", "Orchard", 40, "2026-12-12"))
        assertEquals("2 of the last 30 days", read(rows).stats().award("Most Read Lately")?.detail)
        val peek = read(listOf(log("a", "Orchard", 5, "2026-12-26"))).stats()
        assertNull(peek.award("Most Read Lately"))
    }

    @Test fun doNotPromoteRunnerUpWhenMissingDataCanChangeAwards() {
        val unknown = log("", "Unconfirmed", 60)
        val s = read(listOf(orchard, log("b", "Harbour", 100), unknown),
            listOf(mark("a"), mark("a"), mark("b"), mark("")))
        val stats = s.stats()
        assertEquals(2, stats.booksRead)
        assertNull(stats.mostRead)
        assertNull(stats.award("Most Read Lately"))
        assertNull(stats.award("Most Highlights"))
    }

    @Test fun unknownTimeExplainsWhyThereIsNoLeader() {
        val s = read(listOf(orchard, log("b", "Harbour", 100), orchard - "md5" + ("durationTime" to (30 * 60_000L).toString())))
        val stats = s.stats()
        assertEquals(2, stats.booksRead)
        assertNull(stats.mostRead)
        assertEquals(0.5, stats.unassignedHours, 0.00001)
        assertEquals(mapOf("no ID" to 30 * 60_000L), s.unmatchedMs)
    }

    @Test fun inclusiveCalendarDaysAcrossMidnightAndConfirmedChapters() {
        val page = orchard + ("eventTime" to time("2026-12-24", "23:59").toString())
        val finish = end("a", "Orchard", "2026-12-25") + ("eventTime" to time("2026-12-25", "00:01").toString())
        val marks = listOf(mark("a"), mark("a", "Second marked passage")).map { it + ("chapter" to "Opening") }
        val stats = read(listOf(page, finish), marks).stats()
        assertEquals("finished in 2 days", stats.award("Fastest Read")?.detail)
        assertEquals("2 highlights · Orchard", stats.award("Most Highlighted Chapter")?.detail)
    }

    @Test fun rankedCoversStopAtFirstUncertainPlace() {
        val third = log("c", "Cliff", 9)
        val fourth = log("d", "Forest", 2)
        val books = listOf(orchard, harbour, third, fourth)
        assertEquals(listOf("a", "b", "c"), read(books).stats().featured.map { it.book.key })
        val unknown = log("x", "Unidentified", 1) - "md5"
        assertEquals(listOf("a"), read(books + unknown).stats().featured.map { it.book.key })
        assertEquals(listOf("a"), read(books + log("c", "Cliff", 1)).stats().featured.map { it.book.key })
        assertTrue(read(books + (orchard - "md5")).stats().featured.isEmpty())
        assertTrue(read(emptyList(), listOf(mark("a")), listOf(lib("a", "Orchard", "A. Lin"))).stats().featured.isEmpty())
    }

    @Test fun sameTitleDetailsAndAwardsUseExactBookAndYear() {
        val sameName = log("b", "Orchard", 80) + ("author" to "B. Lee")
        val marks = listOf(mark("a", "Only the first book"), mark("b", "Only the second book"),
            mark("b", "A second mark for B"), mark("a", quote, "2025-01-01"), mark("missing", "Unassigned"))
        val data = read(listOf(orchard, sameName), marks)
        val st = data.stats()
        assertEquals(listOf("Only the first book", "A second mark for B"), st.featured.map { it.quote })
        assertNull(st.award("Most Highlights"))
        val winner = read(listOf(orchard, sameName), marks.dropLast(1)).stats().award("Most Highlights")
        assertEquals("b", winner?.bookKey)
        assertEquals(quote, data.stats(2025).bookLines.single().quote)
        assertEquals(4, st.highlights)
    }

    @Test fun monthChartIncludesGapsAndLabelsAcrossYears() {
        val data = read(listOf(orchard, log("b", "Harbour", 30, "2025-12-31")))
        val all = data.stats(null)
        assertEquals(13, all.chartHours.size)
        assertEquals("Dec 2025", all.chartLabels.first())
        assertEquals("Dec 2026", all.chartLabels.last())
        assertEquals(0.0, all.chartHours[1], 0.0)
        assertEquals(all.hours, all.chartHours.sum(), 1e-8)
        assertEquals(12, data.stats().chartHours.size)
        assertEquals("Dec", data.stats().chartLabels.last())
    }

    @Test fun genreAndAuthorViewsOnlyUseVerifiedLabels() {
        val st = read(listOf(orchard, harbour, orchard - "md5"), books = listOf(
            lib("a", "Orchard", "A. Lin") + ("tags" to "Essays,Other")
        )).stats()
        assertEquals(listOf("Essays"), st.genres.map { it.label })
        assertEquals(listOf("A. Lin", "B. Lee"), st.authors.map { it.label })
        assertEquals(2.0, st.genres.single().hours, 0.0)
        assertTrue(st.authors.sumOf { it.hours } < st.hours)
    }

    @Test fun aLongPageDoesNotSplitASessionAndBriefOpensDoNotCount() {
        // 30-minute pages logged 30 minutes apart are one 90-minute session; a 20-second open is ignored.
        val pages = listOf("20:00", "20:30", "21:00").map { log("a", "Orchard", 30) + ("eventTime" to time("2026-12-26", it).toString()) }
        val glance = log("a", "Orchard") + mapOf("durationTime" to "20000", "eventTime" to time("2026-12-25", "08:00").toString())
        assertEquals(90, read(pages + glance).stats().usualSittingMin)
    }
}
