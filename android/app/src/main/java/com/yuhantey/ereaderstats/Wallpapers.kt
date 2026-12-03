package com.yuhantey.ereaderstats

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sleep-screen pictures made from highlights, in two Garamond layouts:
 * "Clock First" (big date or time at the top, highlight below) and
 * "Title Page" (date set like a book's title page inside a double frame).
 *
 * A sleep screen is a still picture, so by default it shows only the date.
 * [putDownAt] adds "Put down at 11:42 pm" when the picture is drawn as the screen turns off.
 * No internet and no storage permission needed.
 */
object Wallpapers {

    const val FOLDER = "Pictures/e-reader-stats"
    private const val COUNT = 10

    enum class Style { CLOCK_FIRST, TITLE_PAGE }

    class Quote(val text: String, val book: String, val author: String)

    private var regular: Typeface? = null
    private var italic: Typeface? = null

    private fun garamond(context: Context, weight: Int, isItalic: Boolean): Typeface = try {
        Typeface.Builder(context.assets, if (isItalic) "fonts/EBGaramond-Italic.ttf" else "fonts/EBGaramond.ttf")
            .setFontVariationSettings("'wght' $weight")
            .build()
    } catch (e: Exception) {
        Typeface.create(Typeface.SERIF, if (isItalic) Typeface.ITALIC else Typeface.NORMAL)
    }

    private fun fonts(context: Context) {
        if (regular == null) regular = garamond(context, 500, false)
        if (italic == null) italic = garamond(context, 400, true)
    }

    /** Highlights that read well on a sleep screen: not too short, not too long. */
    fun pickQuotes(s: BooxData.Snapshot, count: Int): List<Quote> {
        val withBook = s.highlights.filter { it.quote.length in 30..260 && it.bookKey != null }
        val pool = if (withBook.size >= count) withBook else s.highlights.filter { it.quote.length in 10..400 }
        return pool.distinctBy { it.quote }.shuffled().take(count).map { h ->
            val b = h.bookKey?.let { s.books[it] }
            Quote(h.quote.trim(), b?.title.orEmpty(), b?.author.orEmpty())
        }
    }

    /** Draws one picture at the device's portrait screen size. */
    fun render(context: Context, q: Quote, style: Style, now: Date = Date(), putDownAt: Date? = null): Bitmap {
        fonts(context)
        val dm = context.resources.displayMetrics
        val w = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(600)
        val h = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(800)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        when (style) {
            Style.CLOCK_FIRST -> clockFirst(c, w.toFloat(), h.toFloat(), q, now, putDownAt)
            Style.TITLE_PAGE -> titlePage(c, w.toFloat(), h.toFloat(), q, now, putDownAt)
        }
        return bmp
    }

    // ---------------------------------------------------------------- layout 1

    private fun clockFirst(c: Canvas, W: Float, H: Float, q: Quote, now: Date, putDownAt: Date?) {
        val m = W * 0.11f
        val width = (W - 2 * m).toInt()
        var y = H * 0.09f

        // Big line: the time the Boox was put down, or else the date.
        val bigText = if (putDownAt != null) clock(putDownAt) else SimpleDateFormat("d MMM", Locale.getDefault()).format(now)
        val big = paint(regular, W * 0.25f)
        y += -big.fontMetrics.ascent * 0.9f
        c.drawText(bigText, m, y, big)

        // Small italic line under it.
        val smallText = if (putDownAt != null) "Put down · " + longDate(now)
        else SimpleDateFormat("EEEE", Locale.getDefault()).format(now)
        val small = paint(italic, W * 0.056f)
        y += W * 0.075f
        c.drawText(smallText, m, y, small)

        // Rule.
        y += W * 0.075f
        c.drawRect(m, y, W - m, y + W * 0.0035f, fill())
        y += W * 0.09f

        // Quote, as large as fits above the footer.
        val footerTop = H - m * 1.1f
        val quote = fitText("“" + q.text + "”", regular, width, W * 0.068f, W * 0.04f, footerTop - y - W * 0.08f, 1.22f)
        c.save(); c.translate(m, y); quote.draw(c); c.restore()

        // Book and author in small capitals at the bottom.
        val meta = paint(regular, W * 0.033f).apply { letterSpacing = 0.14f }
        c.drawText(bookLine(q).uppercase(Locale.getDefault()), m, footerTop, meta)
    }

    // ---------------------------------------------------------------- layout 2

    private fun titlePage(c: Canvas, W: Float, H: Float, q: Quote, now: Date, putDownAt: Date?) {
        // Double frame.
        val outer = W * 0.045f
        val inner = outer + W * 0.016f
        c.drawRect(RectF(outer, outer, W - outer, H - outer), stroke(W * 0.0035f))
        c.drawRect(RectF(inner, inner, W - inner, H - inner), stroke(W * 0.0018f))

        val cx = W / 2f
        val textWidth = (W * 0.74f).toInt()

        val day = paint(regular, W * 0.044f).apply { letterSpacing = 0.3f; textAlign = Paint.Align.CENTER }
        val date = paint(regular, W * 0.13f).apply { textAlign = Paint.Align.CENTER }
        val sub = paint(italic, W * 0.052f).apply { textAlign = Paint.Align.CENTER }
        val dots = paint(regular, W * 0.05f).apply { letterSpacing = 0.5f; textAlign = Paint.Align.CENTER }
        val book = paint(regular, W * 0.032f).apply { letterSpacing = 0.16f; textAlign = Paint.Align.CENTER }

        val dayText = SimpleDateFormat("EEEE", Locale.getDefault()).format(now).uppercase(Locale.getDefault())
        val dateText = SimpleDateFormat("d MMMM", Locale.getDefault()).format(now)
        val subText = putDownAt?.let { "put down at " + clock(it) }

        val quote = fitText(q.text, italic, textWidth, W * 0.058f, W * 0.036f, H * 0.38f, 1.3f, Layout.Alignment.ALIGN_CENTER)

        // Measure the whole block, then centre it vertically.
        val gap = W * 0.05f
        val heights = listOf(
            -day.fontMetrics.ascent,
            -date.fontMetrics.ascent + gap * 0.2f,
            if (subText != null) -sub.fontMetrics.ascent + gap * 0.3f else 0f,
            -dots.fontMetrics.ascent + gap,
            quote.height + gap,
            -book.fontMetrics.ascent + gap
        )
        var y = (H - heights.sum()) / 2f

        y += heights[0]; c.drawText(dayText, cx + day.letterSpacing * day.textSize / 2, y, day)
        y += heights[1]; c.drawText(dateText, cx, y, date)
        if (subText != null) { y += heights[2]; c.drawText(subText, cx, y, sub) }
        y += heights[3]; c.drawText("· · ·", cx, y, dots)
        y += gap
        c.save(); c.translate((W - textWidth) / 2f, y); quote.draw(c); c.restore()
        y += quote.height + heights[5]
        c.drawText(bookLine(q, short = true).uppercase(Locale.getDefault()), cx, y, book)
    }

    // ---------------------------------------------------------------- saving

    /** Makes [COUNT] pictures, alternating the two layouts, and saves them. Returns how many were saved. */
    fun makeSet(context: Context, s: BooxData.Snapshot): Int {
        val quotes = pickQuotes(s, COUNT)
        if (quotes.isEmpty()) return 0
        val now = Date()
        val bitmaps = quotes.mapIndexed { i, q -> render(context, q, if (i % 2 == 0) Style.CLOCK_FIRST else Style.TITLE_PAGE, now) }
        return saveToPictures(context, bitmaps)
    }

    /**
     * Saves pictures as highlight-1.png, highlight-2.png… in Pictures/e-reader-stats,
     * replacing the ones this app made before.
     */
    fun saveToPictures(context: Context, bitmaps: List<Bitmap>, startIndex: Int = 1): Int {
        if (Build.VERSION.SDK_INT < 29) return 0
        val resolver = context.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        var saved = 0
        bitmaps.forEachIndexed { i, bmp ->
            val name = "highlight-${startIndex + i}.png"
            try {
                resolver.delete(
                    collection,
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(name, "$FOLDER%")
                )
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
                }
                val uri = resolver.insert(collection, values) ?: return@forEachIndexed
                resolver.openOutputStream(uri)?.use { out ->
                    if (bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) saved++
                }
            } catch (e: Exception) {
                // Keep going with the rest.
            }
        }
        return saved
    }

    /** Tries Android's own lock-screen wallpaper. Boox may or may not use it. */
    fun setAsLockScreen(context: Context, bmp: Bitmap): Boolean = try {
        WallpaperManager.getInstance(context).setBitmap(bmp, null, true, WallpaperManager.FLAG_LOCK)
        true
    } catch (e: Exception) {
        false
    }

    // ---------------------------------------------------------------- helpers

    private fun paint(face: Typeface?, size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        typeface = face
        textSize = size
    }

    private fun fill() = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
    private fun stroke(width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = width }

    /** Largest text size between [max] and [min] whose layout fits in [maxHeight]. */
    private fun fitText(
        text: String, face: Typeface?, width: Int, max: Float, min: Float, maxHeight: Float, spacing: Float,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
    ): StaticLayout {
        val p = paint(face, max)
        var size = max
        while (true) {
            p.textSize = size
            val l = StaticLayout.Builder.obtain(text, 0, text.length, p, width)
                .setAlignment(align)
                .setLineSpacing(0f, spacing)
                .setIncludePad(false)
                .build()
            if (l.height <= maxHeight || size <= min) return l
            size *= 0.93f
        }
    }

    private fun bookLine(q: Quote, short: Boolean = false): String =
        if (short) q.book.ifBlank { q.author }.ifBlank { "From your reading" }
        else listOf(q.book, q.author).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "From your reading" }

    private fun longDate(d: Date) = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(d)

    fun clock(d: Date): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(d).lowercase(Locale.getDefault())
}
