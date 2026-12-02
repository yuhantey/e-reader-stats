package com.yuhantey.ereaderstats

import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * First step of e-reader-stats: find out what this Boox lets us read.
 *
 * NeoReader shares three lists with other apps. None of this is documented by Boox,
 * so the probe reads every column it is given and reports what it found, instead of
 * assuming names. It never writes anything.
 */
object NeoReaderProbe {

    data class Source(val label: String, val uri: Uri)

    val LIBRARY = Source("Library", Uri.parse("content://com.onyx.content.database.ContentProvider/Metadata"))
    val READING_LOG = Source("Reading log", Uri.parse("content://com.onyx.kreader.statistics.provider/OnyxStatisticsModel"))
    val HIGHLIGHTS = Source("Highlights", Uri.parse("content://com.onyx.content.database.ContentProvider/Annotation"))

    data class Result(
        val source: Source,
        val rows: Int,
        val columns: List<String>,
        val facts: List<String>,
        val error: String?
    ) {
        val ok get() = error == null
    }

    fun runAll(context: Context): List<Result> = listOf(
        read(context, LIBRARY) { c, facts -> libraryFacts(c, facts) },
        read(context, READING_LOG) { c, facts -> readingLogFacts(c, facts) },
        read(context, HIGHLIGHTS) { c, facts -> highlightFacts(c, facts) }
    )

    private fun read(context: Context, source: Source, summarise: (Cursor, MutableList<String>) -> Unit): Result {
        return try {
            val cursor = context.contentResolver.query(source.uri, null, null, null, null)
                ?: return Result(source, 0, emptyList(), emptyList(), "Boox returned nothing. NeoReader may be missing or blocked this app.")
            cursor.use { c ->
                val facts = mutableListOf<String>()
                summarise(c, facts)
                Result(source, c.count, c.columnNames.toList(), facts, null)
            }
        } catch (e: SecurityException) {
            Result(source, 0, emptyList(), emptyList(), "Permission refused: ${e.message}")
        } catch (e: Exception) {
            Result(source, 0, emptyList(), emptyList(), "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun Cursor.text(column: String): String? {
        val i = getColumnIndex(column)
        if (i < 0 || isNull(i)) return null
        return getString(i)
    }

    private fun Cursor.number(column: String): Long = text(column)?.toLongOrNull() ?: 0L

    private fun libraryFacts(c: Cursor, facts: MutableList<String>) {
        var withTitle = 0
        var opened = 0
        var atLastPage = 0
        val statuses = sortedMapOf<String, Int>()
        while (c.moveToNext()) {
            val st = c.text("readingStatus") ?: "-"
            statuses[st] = (statuses[st] ?: 0) + 1
            if (!c.text("title").isNullOrBlank()) withTitle++
            if (c.number("lastAccess") > 0) opened++
            val p = c.text("progress")?.split("/")
            val page = p?.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val total = p?.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            if (total > 0 && page >= total) atLastPage++
        }
        facts += "Books with a title: $withTitle"
        facts += "Opened at least once: $opened"
        facts += "Reached last page: $atLastPage"
        facts += "readingStatus: " + statuses.entries.joinToString { "${it.key}=${it.value}" }
    }

    /** Totals for one group of reading-log rows. */
    private class Bucket { var rows = 0; var ms = 0L }

    private fun readingLogFacts(c: Cursor, facts: MutableList<String>) {
        var first = Long.MAX_VALUE
        var last = 0L
        val books = HashSet<String>()
        // key: type|action|hidden
        val buckets = sortedMapOf<String, Bucket>()
        val typeTotals = sortedMapOf<String, Bucket>()
        var maxMs = 0L
        var over10min = 0
        val textCols = sortedMapOf<String, Int>()
        while (c.moveToNext()) {
            val type = c.text("type") ?: "?"
            val action = c.text("action") ?: "-"
            val hidden = c.text("hideRecord") ?: "-"
            val ms = c.number("durationTime")
            val b = buckets.getOrPut("$type|$action|$hidden") { Bucket() }
            b.rows++; b.ms += ms
            val t = typeTotals.getOrPut(type) { Bucket() }
            t.rows++; t.ms += ms
            if (type == "1") {
                if (ms > maxMs) maxMs = ms
                if (ms > 600_000) over10min++
            }
            val time = c.number("eventTime")
            if (time > 0) {
                if (time < first) first = time
                if (time > last) last = time
            }
            (c.text("md5") ?: c.text("docId"))?.let { books += it }
            for (col in listOf("orgText", "note", "comment")) {
                if (!c.text(col).isNullOrBlank()) textCols["$col(type $type)"] = (textCols["$col(type $type)"] ?: 0) + 1
            }
        }
        facts += "Different books in the log: ${books.size}"
        facts += "Text in log: " + (if (textCols.isEmpty()) "none" else textCols.entries.joinToString { "${it.key}=${it.value}" })
        if (last > 0) facts += "From ${day(first)} to ${day(last)}"
        facts += "Hours by type:"
        typeTotals.forEach { (k, v) -> facts += "  type $k: ${v.rows} rows, ${hours(v.ms)} h" }
        facts += "Hours by type | action | hidden:"
        buckets.forEach { (k, v) -> facts += "  $k: ${v.rows} rows, ${hours(v.ms)} h" }
        facts += "Longest single page: ${hours(maxMs)} h · pages over 10 min: $over10min"
    }

    private fun highlightFacts(c: Cursor, facts: MutableList<String>) {
        var withQuote = 0
        val notes = sortedMapOf<String, Int>()
        val statuses = sortedMapOf<String, Int>()
        val quotes = HashSet<String>()
        while (c.moveToNext()) {
            val q = c.text("quote")
            if (!q.isNullOrBlank()) { withQuote++; quotes += q.trim() }
            for (col in listOf("note", "linkNote", "customAttr")) {
                if (!c.text(col).isNullOrBlank()) notes[col] = (notes[col] ?: 0) + 1
            }
            val st = c.text("status") ?: "-"
            statuses[st] = (statuses[st] ?: 0) + 1
        }
        facts += "With highlighted text: $withQuote (${quotes.size} different)"
        facts += "Filled-in columns: " + (if (notes.isEmpty()) "none" else notes.entries.joinToString { "${it.key}=${it.value}" })
        facts += "status: " + statuses.entries.joinToString { "${it.key}=${it.value}" }
    }

    private fun hours(ms: Long) = "%.1f".format(ms / 3_600_000.0)

    private fun day(ms: Long): String {
        // NeoReader may store seconds or milliseconds; treat small values as seconds.
        val millis = if (ms < 100_000_000_000L) ms * 1000 else ms
        return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))
    }
}
