package com.yuhantey.ereaderstats

import android.content.Context
import android.database.Cursor
import android.net.Uri

/**
 * Reads NeoReader's three lists and joins them into books, reading events and highlights.
 *
 * Counting rules, checked against Boox's own Reading Statistics on a Go 7:
 * - reading time = durationTime summed over every reading-log row (type 1 page rows + type 5 rows)
 * - highlights = Annotation rows whose status is not 1 (1 = deleted)
 * - books read (all time) = library books opened at least once
 */
object BooxData {

    private val LIBRARY = Uri.parse("content://com.onyx.content.database.ContentProvider/Metadata")
    private val READING_LOG = Uri.parse("content://com.onyx.kreader.statistics.provider/OnyxStatisticsModel")
    private val HIGHLIGHTS = Uri.parse("content://com.onyx.content.database.ContentProvider/Annotation")

    class Book(
        val key: String,
        var title: String,
        var author: String,
        var finished: Boolean = false,
        var finishedAt: Long = 0L,
        var tags: List<String> = emptyList()
    )

    class Event(
        val type: Int,
        val time: Long,
        val bookKey: String,
        val durationMs: Long
    )

    class Highlight(
        val quote: String,
        val chapter: String,
        val page: Int,
        val time: Long,
        val bookKey: String?
    )

    class Snapshot(
        val books: Map<String, Book>,
        val events: List<Event>,
        val highlights: List<Highlight>,
        val openedBooks: Int,
        val problems: List<String>
    )

    fun load(context: Context): Snapshot {
        val problems = mutableListOf<String>()

        // ---- Library ----
        class LibRow(val title: String, val author: String, val status: String?, val atLastPage: Boolean, val lastAccess: Long, val tags: List<String>)
        val libByHash = HashMap<String, LibRow>()
        val libByPath = HashMap<String, LibRow>()
        val libByTitle = HashMap<String, LibRow>()
        var opened = 0
        query(context, LIBRARY, problems, "library") { c ->
            val title = c.text("title")?.takeIf { it.isNotBlank() } ?: c.text("name").orEmpty().substringBeforeLast('.')
            val p = c.text("progress")?.split("/")
            val page = p?.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
            val total = p?.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            val lastAccess = millis(c.number("lastAccess"))
            if (lastAccess > 0) opened++
            val tags = (c.text("tags") ?: "").split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() && it != "[]" }
            val row = LibRow(title, c.text("authors").orEmpty().trim(), c.text("readingStatus"), total > 0 && page >= total, lastAccess, tags)
            c.text("hashTag")?.takeIf { it.isNotBlank() }?.let { libByHash[it] = row }
            c.text("digest")?.takeIf { it.isNotBlank() }?.let { libByHash[it] = row }
            c.text("nativeAbsolutePath")?.takeIf { it.isNotBlank() }?.let { libByPath[it] = row }
            if (title.isNotBlank()) libByTitle[norm(title)] = row
        }

        // ---- Reading log ----
        val events = ArrayList<Event>()
        val titleVotes = HashMap<String, HashMap<String, Int>>()
        val authorOf = HashMap<String, String>()
        val pathOf = HashMap<String, String>()
        val finishedEvents = HashMap<String, Long>()
        val quoteToBook = HashMap<String, String>()
        query(context, READING_LOG, problems, "reading log") { c ->
            val key = c.text("md5")?.takeIf { it.isNotBlank() } ?: c.text("docId")?.takeIf { it.isNotBlank() } ?: return@query
            val type = c.text("type")?.toIntOrNull() ?: return@query
            val action = c.text("action")
            val time = millis(c.number("eventTime"))
            (c.text("title")?.takeIf { it.isNotBlank() } ?: c.text("name")?.substringBeforeLast('.')?.takeIf { it.isNotBlank() })?.let { t ->
                val votes = titleVotes.getOrPut(key) { HashMap() }
                votes[t] = (votes[t] ?: 0) + 1
            }
            c.text("author")?.takeIf { it.isNotBlank() }?.let { authorOf[key] = it.trim() }
            c.text("path")?.takeIf { it.isNotBlank() }?.let { pathOf[key] = it }
            if (type == 6 && action != "delete") finishedEvents[key] = maxOf(finishedEvents[key] ?: 0L, time)
            if (type == 2 && action != "delete") c.text("orgText")?.let { quoteToBook[norm(it)] = key }
            val ms = c.number("durationTime")
            if (action != "delete" && time > 0) events += Event(type, time, key, ms)
        }

        // ---- Books ----
        val books = HashMap<String, Book>()
        val keys = HashSet<String>().apply { addAll(titleVotes.keys); events.forEach { add(it.bookKey) } }
        for (key in keys) {
            val logTitle = titleVotes[key]?.maxByOrNull { it.value }?.key
            val lib = libByHash[key] ?: pathOf[key]?.let { libByPath[it] } ?: logTitle?.let { libByTitle[norm(it)] }
            val title = lib?.title?.takeIf { it.isNotBlank() } ?: logTitle ?: "Untitled book"
            val author = lib?.author?.takeIf { it.isNotBlank() } ?: authorOf[key].orEmpty()
            val b = Book(key, title, author)
            val finishedLib = lib != null && (lib.status == "2" || lib.atLastPage)
            b.finished = finishedLib || finishedEvents.containsKey(key)
            b.finishedAt = finishedEvents[key] ?: if (finishedLib) lib!!.lastAccess else 0L
            b.tags = lib?.tags ?: emptyList()
            books[key] = b
        }

        // ---- Highlights ----
        val highlights = ArrayList<Highlight>()
        query(context, HIGHLIGHTS, problems, "highlights") { c ->
            if (c.text("status") == "1") return@query
            val quote = c.text("quote")?.trim().orEmpty()
            if (quote.isEmpty()) return@query
            val key = quoteToBook[norm(quote)]
                ?: c.text("md5")?.takeIf { books.containsKey(it) }
                ?: c.text("docId")?.takeIf { books.containsKey(it) }
            highlights += Highlight(
                quote = quote,
                chapter = c.text("chapter")?.trim().orEmpty(),
                page = c.text("pageNumber")?.toIntOrNull() ?: 0,
                time = millis(c.number("createdAt")),
                bookKey = key
            )
        }

        return Snapshot(books, events, highlights, opened, problems)
    }

    private fun query(context: Context, uri: Uri, problems: MutableList<String>, label: String, row: (Cursor) -> Unit) {
        try {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            if (cursor == null) {
                problems += "Couldn't open the $label."
                return
            }
            cursor.use { c -> while (c.moveToNext()) row(c) }
        } catch (e: Exception) {
            problems += "Couldn't read the $label: ${e.javaClass.simpleName}"
        }
    }

    private fun Cursor.text(column: String): String? {
        val i = getColumnIndex(column)
        if (i < 0 || isNull(i)) return null
        return getString(i)
    }

    private fun Cursor.number(column: String): Long = text(column)?.trim()?.toLongOrNull() ?: 0L

    /** NeoReader stores some times in seconds and some in milliseconds. */
    fun millis(v: Long): Long = if (v in 1 until 100_000_000_000L) v * 1000 else v

    fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }.take(120)
}
