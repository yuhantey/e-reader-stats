package com.yuhantey.ereaderstats

import android.content.Context
import android.net.Uri

/**
 * Read NeoReader without guessing identities from paths or quoted text.
 * A reading-log book and a library book are joined by ID, or else only when their
 * title and author agree and neither side has any other possible partner.
 */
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
        val readingAvailable: Boolean = true,
        /** Reading time that couldn't be tied to a book, by reason. */
        val unmatchedMs: Map<String, Long> = emptyMap()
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
        ids.adoptLogAliases()

        val candidates = mutableMapOf<String, Evidence>()
        fun evidence(key: String) = candidates.getOrPut(key) { Evidence() }
        library.orEmpty().forEach { row ->
            val key = ids.resolve(row.digest ?: row.hash, row.doc) ?: return@forEach
            val e = evidence(key)
            e.fromLibrary = true
            e.describe(row.title, row.author, library = true)
            e.opened = e.opened || row.opened
            row.status?.let { e.statuses.add(it) }
            if (row.tags.isNotEmpty()) e.tags.add(row.tags)
        }
        logs.orEmpty().forEach { row ->
            val key = ids.resolve(row.hash, row.doc) ?: return@forEach
            val e = evidence(key)
            e.fromLog = true
            e.describe(row.title, row.author, weight = row.ms)
            if (row.type == 6) e.finishes.add(row.time)
        }
        val merged = joinByTitle(candidates)
        val books = mutableMapOf<String, Book>()
        candidates.forEach { (key, evidence) -> evidence.book(key)?.let { books[key] = it } }

        // A conflicting title or author invalidates the key even on earlier rows.
        fun confirmed(hash: String?, doc: String?) = ids.resolve(hash, doc)?.let { merged[it] ?: it }?.takeIf { it in books }
        val unmatched = linkedMapOf("no ID" to 0L, "ID shared by several books" to 0L, "no usable title" to 0L)
        val events = logs.orEmpty().map { row ->
            val key = confirmed(row.hash, row.doc)
            if (key == null) {
                val reason = when {
                    row.hash == null && row.doc == null -> "no ID"
                    ids.resolve(row.hash, row.doc) == null -> "ID shared by several books"
                    else -> "no usable title"
                }
                unmatched[reason] = unmatched.getValue(reason) + row.ms
            }
            Event(row.type, row.time, key, row.ms)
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
            highlightsAvailable = highlights != null, readingAvailable = logs != null,
            unmatchedMs = unmatched.filterValues { it > 0 })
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

        /**
         * When one document ID links exactly one library book and one log file the library
         * doesn't know, they are the same book under two IDs. Boox does this on some devices.
         */
        fun adoptLogAliases() {
            val library = hashes.values.flatten().toSet()
            val partners = mutableMapOf<String, MutableSet<String>>()
            docs.values.forEach { owners ->
                val lib = owners.filter { it in library }
                val other = owners.filter { it !in library }
                if (lib.size == 1 && other.size == 1) partners.getOrPut(other.single()) { mutableSetOf() }.add(lib.single())
            }
            // A log file paired with two library books stays ambiguous.
            val aliases = partners.filterValues { it.size == 1 }.mapValues { it.value.single() }
            if (aliases.isEmpty()) return
            aliases.forEach { (log, lib) -> hashes[log] = mutableSetOf(lib) }
            docs.values.forEach { owners ->
                val mapped = owners.map { aliases[it] ?: it }.toSet()
                owners.clear(); owners.addAll(mapped)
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

    /**
     * Joins a library-only book to a log-only book when their title and author agree and
     * each is the other's only possible partner. Two books that share a title stay apart.
     * The log's key is kept, so reading time and highlights stay where they were.
     * Returns library key -> log key for every join made.
     */
    private fun joinByTitle(candidates: MutableMap<String, Evidence>): Map<String, String> {
        fun compatible(a: Evidence, b: Evidence): Boolean {
            val title = a.normalTitle() ?: return false
            if (title != b.normalTitle()) return false
            val x = a.normalAuthor()
            val y = b.normalAuthor()
            return x == null || y == null || x == y
        }
        val libraryOnly = candidates.filter { it.value.fromLibrary && !it.value.fromLog && it.value.valid() }
        val logOnly = candidates.filter { it.value.fromLog && !it.value.fromLibrary && it.value.valid() }
        val joins = mutableMapOf<String, String>()
        for ((logKey, logEvidence) in logOnly) {
            val partner = libraryOnly.filter { compatible(logEvidence, it.value) }.keys.singleOrNull() ?: continue
            val partnerEvidence = libraryOnly.getValue(partner)
            if (logOnly.count { compatible(it.value, partnerEvidence) } != 1) continue
            joins[partner] = logKey
        }
        for ((libraryKey, logKey) in joins) {
            candidates.remove(libraryKey)?.let { candidates.getValue(logKey).absorb(it) }
        }
        return joins
    }

    /** Lower case, no file extension, single spaces: "Meditations.epub" and "meditations" agree. */
    internal fun normalTitle(title: String): String = title.trim()
        .replace(Regex("\\.(epub|pdf|mobi|azw3?|txt|fb2|djvu|cbz|cbr|docx?)$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+"), " ").trim().lowercase()

    /** Lower case, no dots, single spaces: "A. Lin" and "a lin" agree. */
    internal fun normalAuthor(author: String): String = author.replace(".", " ")
        .replace(Regex("\\s+"), " ").trim().lowercase()

    private class Evidence {
        // Original spellings by their normal form; the library's spelling wins for display.
        private val titles = mutableMapOf<String, MutableSet<String>>()
        private val titleWeight = mutableMapOf<String, Long>()
        private val libraryTitles = mutableMapOf<String, String>()
        private val authors = mutableMapOf<String, MutableSet<String>>()
        private val authorWeight = mutableMapOf<String, Long>()
        val statuses = mutableSetOf<String>()
        val finishes = mutableSetOf<Long>()
        val tags = mutableSetOf<List<String>>()
        var opened = false
        var fromLibrary = false
        var fromLog = false

        /** [weight] is reading time, so the spelling used most wins; library rows outweigh any log. */
        fun describe(title: String?, author: String?, library: Boolean = false, weight: Long = 1) {
            val w = if (library) Long.MAX_VALUE / 4 else weight.coerceAtLeast(1)
            title?.let {
                val n = normalTitle(it)
                if (n.isEmpty() || n in PLACEHOLDERS) return@let
                titles.getOrPut(n) { mutableSetOf() }.add(it)
                titleWeight[n] = (titleWeight[n] ?: 0L) + w
                if (library) libraryTitles.putIfAbsent(n, it)
            }
            author?.let { a -> normalAuthor(a).takeIf { it.any(Char::isLetterOrDigit) }?.let {
                authors.getOrPut(it) { mutableSetOf() }.add(a.trim())
                authorWeight[it] = (authorWeight[it] ?: 0L) + w
            } }
        }

        fun absorb(other: Evidence) {
            other.titles.forEach { (n, set) -> titles.getOrPut(n) { mutableSetOf() }.addAll(set) }
            other.titleWeight.forEach { (n, w) -> titleWeight[n] = (titleWeight[n] ?: 0L) + w }
            other.libraryTitles.forEach { (n, t) -> libraryTitles.putIfAbsent(n, t) }
            other.authors.forEach { (n, set) -> authors.getOrPut(n) { mutableSetOf() }.addAll(set) }
            other.authorWeight.forEach { (n, w) -> authorWeight[n] = (authorWeight[n] ?: 0L) + w }
            statuses.addAll(other.statuses)
            finishes.addAll(other.finishes)
            tags.addAll(other.tags)
            opened = opened || other.opened
            fromLibrary = fromLibrary || other.fromLibrary
            fromLog = fromLog || other.fromLog
        }

        fun normalTitle(): String? = titles.keys.singleOrNull()
        fun normalAuthor(): String? = authors.keys.singleOrNull()

        /** One stable ID is one file, so a book only needs a real title; the text may vary. */
        fun valid(): Boolean = titles.isNotEmpty()

        // Never pick by cursor order: most weight, then the shortest, then A–Z.
        private fun <T> pick(weights: Map<String, Long>, of: (String) -> T): T? = weights.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key.length }.thenBy { it.key })
            .firstOrNull()?.let { of(it.key) }

        fun book(key: String): Book? {
            if (!valid()) return null
            val n = pick(titleWeight) { it }!!
            val title = libraryTitles[n] ?: titles.getValue(n).sortedWith(compareBy({ it.length }, { it })).first()
            val author = pick(authorWeight) { a -> authors.getValue(a).sortedWith(compareBy({ it.length }, { it })).last() }.orEmpty()
            val status = statuses.singleOrNull()
            val finished = finishes.isNotEmpty() || status == "2"
            return Book(key, title, author, finished,
                finishes.minOrNull() ?: 0L, tags.singleOrNull().orEmpty(), opened,
                finished || status == "0" || status == "1")
        }
    }

    private val PLACEHOLDERS = setOf("untitled book", "untitled", "unknown", "null")

    /** NeoReader stores some times in seconds and some in milliseconds. */
    fun millis(v: Long): Long = if (v in 1 until 100_000_000_000L) v * 1000 else v
}
