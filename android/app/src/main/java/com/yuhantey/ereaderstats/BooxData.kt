package com.yuhantey.ereaderstats

import android.content.Context
import android.net.Uri

/** Read NeoReader without guessing identities from paths, titles or quoted text. */
object BooxData {
    internal enum class Source(val label: String, val uri: String) {
        LIBRARY("library", "content://com.onyx.content.database.ContentProvider/Metadata"),
        LOG("reading log", "content://com.onyx.kreader.statistics.provider/OnyxStatisticsModel"),
        MARKS("highlights", "content://com.onyx.content.database.ContentProvider/Annotation")
    }

    class Book(
        val key: String,
        val title: String,
        val author: String,
        val finished: Boolean = false,
        val finishedAt: Long = 0L,
        val tags: List<String> = emptyList(),
        val opened: Boolean = false,
        val statusKnown: Boolean = finished
    )

    class Event(val type: Int, val time: Long, val bookKey: String?, val durationMs: Long)
    class Highlight(val quote: String, val chapter: String, val page: Int, val time: Long, val bookKey: String?)

    class Snapshot(
        val books: Map<String, Book>,
        val events: List<Event>,
        val highlights: List<Highlight>,
        val problems: List<String>,
        val highlightsAvailable: Boolean = true,
        val readingAvailable: Boolean = true
    )

    // Keep the reader injectable so that tests exercise the same joins as the device.
    internal fun interface Row {
        fun value(column: String): String?
        fun text(column: String) = value(column)?.trim()?.takeIf { it.isNotEmpty() }
        fun number(column: String) = text(column)?.toLongOrNull() ?: 0L
        fun id(column: String) = text(column)?.takeUnless { it == "0" || it.equals("null", true) }
    }

    fun load(context: Context): Snapshot = read { source, accept ->
        val cursor = context.contentResolver.query(Uri.parse(source.uri), null, null, null, null)
            ?: error("No cursor")
        cursor.use { c ->
            val required = when (source) {
                Source.LIBRARY -> listOf("title")
                Source.LOG -> listOf("type", "eventTime", "durationTime")
                Source.MARKS -> listOf("quote")
            }
            check(required.all { c.getColumnIndex(it) >= 0 }) { "Missing columns" }
            val row = Row { column ->
                val i = c.getColumnIndex(column)
                if (i < 0 || c.isNull(i)) null else c.getString(i)
            }
            while (c.moveToNext()) accept(row)
        }
    }

    private data class Library(
        val hash: String?, val digest: String?, val doc: String?,
        val title: String?, val author: String?, val status: String?,
        val opened: Boolean, val tags: List<String>
    )

    private data class Log(
        val hash: String?, val doc: String?, val title: String?, val author: String?,
        val type: Int, val time: Long, val ms: Long
    )

    internal fun read(
        now: Long = System.currentTimeMillis(),
        query: (Source, (Row) -> Unit) -> Unit
    ): Snapshot {
        val problems = mutableListOf<String>()
        // A cursor can fail halfway through. Never rank an incomplete portion of a source.
        fun <T> rows(source: Source, parse: (Row) -> T?): List<T>? = try {
            val output = ArrayList<T>()
            query(source) { r -> parse(r)?.let { output.add(it) } }
            output
        } catch (e: Exception) {
            problems += "Couldn't read the ${source.label}: ${e.javaClass.simpleName}"
            null
        }

        val library = rows(Source.LIBRARY) { r ->
            val opened = millis(r.number("lastAccess")) in 1..now
            val tags = r.text("tags").orEmpty().split(',', ';', '\n').map { it.trim() }
                .filter { it.isNotEmpty() && it != "[]" }
            Library(r.id("hashTag"), r.id("digest"), r.id("docId"), r.text("title"),
                r.text("authors"), r.text("readingStatus"), opened, tags)
        }

        // Page logs repeat the same strings thousands of times on a well-used reader.
        val strings = HashMap<String, String>()
        fun shared(s: String?) = s?.let { strings.getOrPut(it) { it } }
        val logs = rows(Source.LOG) { r ->
            if (r.text("action").equals("delete", true)) return@rows null
            val time = millis(r.number("eventTime"))
            if (time !in 1..now) return@rows null
            val type = r.text("type")?.toIntOrNull() ?: return@rows null
            Log(shared(r.id("md5")), shared(r.id("docId")), shared(r.text("title")), shared(r.text("author")),
                type, time, r.number("durationTime").coerceAtLeast(0L))
        }

        val ids = BookIds()
        library.orEmpty().forEach { ids.addLibrary(it.hash, it.digest) }
        library.orEmpty().forEach { ids.link(it.digest ?: it.hash, it.doc) }
        logs.orEmpty().forEach { ids.link(it.hash, it.doc) }

        val candidates = mutableMapOf<String, Evidence>()
        fun evidence(key: String) = candidates.getOrPut(key) { Evidence() }
        library.orEmpty().forEach { row ->
            val key = ids.resolve(row.digest ?: row.hash, row.doc) ?: return@forEach
            val e = evidence(key)
            e.describe(row.title, row.author)
            e.opened = e.opened || row.opened
            row.status?.let { e.statuses.add(it) }
            if (row.tags.isNotEmpty()) e.tags.add(row.tags)
        }
        logs.orEmpty().forEach { row ->
            val key = ids.resolve(row.hash, row.doc) ?: return@forEach
            val e = evidence(key)
            e.describe(row.title, row.author)
            if (row.type == 6) e.finishes.add(row.time)
        }
        val books = mutableMapOf<String, Book>()
        candidates.forEach { (key, evidence) -> evidence.book(key)?.let { books[key] = it } }

        // A conflicting title or author invalidates the key even on earlier rows.
        fun confirmed(hash: String?, doc: String?) = ids.resolve(hash, doc)?.takeIf { it in books }
        val events = logs.orEmpty().map { row ->
            Event(row.type, row.time, confirmed(row.hash, row.doc), row.ms)
        }
        val highlights = rows(Source.MARKS) { r ->
            if (r.text("status") == "1") return@rows null
            val quote = r.text("quote") ?: return@rows null
            val time = millis(r.number("createdAt"))
            if (time > now) return@rows null
            val key = confirmed(r.id("md5"), r.id("docId"))
            Highlight(quote, r.text("chapter").orEmpty(), r.text("pageNumber")?.toIntOrNull() ?: 0, time, key)
        }
        return Snapshot(books, events, highlights.orEmpty(), problems,
            highlightsAvailable = highlights != null, readingAvailable = logs != null)
    }

    /** Resolve aliases after seeing every live row. A reused document ID has no single owner. */
    private class BookIds {
        private val hashes = mutableMapOf<String, MutableSet<String>>()
        private val docs = mutableMapOf<String, MutableSet<String>>()

        fun addLibrary(hash: String?, digest: String?) {
            val primary = digest ?: hash ?: return
            hashes.getOrPut(primary) { mutableSetOf() }.add(primary)
            if (hash != null) hashes.getOrPut(hash) { mutableSetOf() }.add(primary)
        }

        fun link(hash: String?, doc: String?) {
            if (doc == null) return
            val owners = docs.getOrPut(doc) { mutableSetOf() }
            if (hash != null) {
                val aliases = hashes[hash]
                if (aliases == null) owners.add(hash) else owners.addAll(aliases)
            }
        }

        fun resolve(hash: String?, doc: String?): String? {
            val aliases = hashes[hash]
            val direct = if (aliases == null) hash else aliases.singleOrNull() ?: return null
            if (doc == null) return direct
            val owners = docs[doc] ?: return direct
            // A known doc-only book and a different hash on an annotation are
            // not a confirmed alias. An annotation cannot establish a new link.
            if (owners.isEmpty()) return if (direct == null) "doc:$doc" else null
            val owner = owners.singleOrNull() ?: return null
            return owner.takeIf { direct == null || direct == owner }
        }
    }

    private class Evidence {
        private val titles = mutableSetOf<String>()
        private val authors = mutableSetOf<String>()
        val statuses = mutableSetOf<String>()
        val finishes = mutableSetOf<Long>()
        val tags = mutableSetOf<List<String>>()
        var opened = false

        fun describe(title: String?, author: String?) {
            title?.let { titles.add(it) }
            author?.let { authors.add(it) }
        }

        fun book(key: String): Book? {
            // Keep punctuation and the complete title. Never pick a winner by cursor order.
            val title = titles.singleOrNull() ?: return null
            if (authors.size > 1 || title.lowercase() in setOf("untitled book", "untitled", "unknown", "null")) return null
            val status = statuses.singleOrNull()
            val finished = finishes.isNotEmpty() || status == "2"
            return Book(key, title, authors.singleOrNull().orEmpty(), finished,
                finishes.minOrNull() ?: 0L, tags.singleOrNull().orEmpty(), opened,
                finished || status == "0" || status == "1")
        }
    }

    /** NeoReader stores some times in seconds and some in milliseconds. */
    fun millis(v: Long): Long = if (v in 1 until 100_000_000_000L) v * 1000 else v
}
