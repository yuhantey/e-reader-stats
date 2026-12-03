package com.yuhantey.ereaderstats

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The one-page stats dashboard, drawn in black and white for e-ink. */
class MainActivity : Activity() {

    private val ink = Color.BLACK
    private val paper = Color.WHITE
    private val soft = Color.rgb(51, 51, 51)

    private lateinit var periodRow: LinearLayout
    private lateinit var periodNote: TextView
    private lateinit var updated: TextView
    private lateinit var content: LinearLayout
    private lateinit var report: TextView
    private lateinit var tools: LinearLayout
    private lateinit var putDownButton: TextView

    private var snapshot: BooxData.Snapshot? = null
    private var period: Int? = null // null = all time
    private var showAllBooks = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(paper)
        }

        val head = row()
        head.addView(text("Your reading", 28f, bold = true), LinearLayout.LayoutParams(0, wrap(), 1f))
        head.addView(chip("Refresh", selected = false) { load() })
        page.addView(head)
        updated = text("", 13f, color = soft).apply {
            // Hidden troubleshooting: long-press "Updated…" to show or hide the data check.
            setOnLongClickListener { toggleDataCheck(); true }
        }
        page.addView(updated)

        periodRow = row().apply { setPadding(0, dp(14), 0, dp(4)) }
        page.addView(periodRow)
        periodNote = text("", 14f, color = soft)
        page.addView(periodNote)

        content = column()
        page.addView(content)

        // Hidden test tools, shown together with the data check.
        tools = column().apply { visibility = View.GONE; setPadding(0, dp(20), 0, dp(8)) }
        tools.addView(text("Wallpaper test", 15f, bold = true))
        tools.addView(chip("Make 10 wallpapers", false) { makeWallpapers() }.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) })
        tools.addView(chip("Set one as lock screen", false) { setLockScreen() }.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) })
        putDownButton = chip(putDownLabel(), false) { togglePutDown() }.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8) }
        tools.addView(putDownButton)
        page.addView(tools)

        report = text("", 13f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        page.addView(report)
        page.addView(text("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}", 12f, color = soft).apply {
            setPadding(0, dp(12), 0, 0)
        })

        setContentView(ScrollView(this).apply { setBackgroundColor(paper); addView(page) })
        load()
    }

    // ---------------------------------------------------------------- data

    private fun load() {
        content.removeAllViews()
        content.addView(text("Reading your Boox…", 18f).apply { setPadding(0, dp(24), 0, dp(24)) })
        Thread {
            val s = BooxData.load(this)
            runOnUiThread {
                snapshot = s
                updated.text = "Updated " + SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date())
                val years = Stats.years(s)
                if (period != null && period !in years) period = null
                render()
            }
        }.start()
    }

    private fun render() {
        val s = snapshot ?: return
        val years = Stats.years(s)
        periodRow.removeAllViews()
        periodRow.addView(chip("All time", period == null) { period = null; showAllBooks = false; render() })
        for (y in years) {
            periodRow.addView(chip(y.toString(), period == y) { period = y; showAllBooks = false; render() }.apply {
                (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8)
            })
        }
        val st = Stats.build(s, period)
        val thisYear = Calendar.getInstance().get(Calendar.YEAR)
        periodNote.text = when {
            period == null -> s.events.minByOrNull { it.time }?.let { "Since " + SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(it.time)) } ?: ""
            period == thisYear -> "So far this year"
            else -> "Full year"
        }

        content.removeAllViews()
        if (s.events.isEmpty() && s.highlights.isEmpty()) {
            content.addView(text(
                if (s.problems.isNotEmpty()) s.problems.joinToString("\n") + "\n\nLong-press \"Updated\" at the top for a data check, and send a screenshot."
                else "No reading found yet. Read something in NeoReader, then tap Refresh.", 17f
            ).apply { setPadding(0, dp(24), 0, 0) })
            return
        }
        headline(st)
        favourite(st)
        whenYouRead(st)
        whatYouRead(st)
        awards(st)
        months(st)
        books(st)
    }

    // ---------------------------------------------------------------- sections

    private fun headline(st: Stats) {
        val grid = row().apply { setPadding(0, dp(16), 0, 0) }
        grid.addView(bigNumber(st.booksRead.toString(), "books read"), weight())
        grid.addView(bigNumber(hoursText(st.hours), "hours read"), weight())
        grid.addView(bigNumber(st.highlights.toString(), "highlights"), weight())
        grid.addView(bigNumber(st.bestStreak.toString(), if (st.currentStreak > 0) "days in a row · now ${st.currentStreak}" else "most days in a row"), weight())
        content.addView(rule(dp(14)))
        content.addView(grid)
        content.addView(rule(dp(10)))

        val second = row().apply { setPadding(0, dp(10), 0, 0) }
        second.addView(smallNumber("%,d".format(st.pagesRead), "pages read"), weight())
        second.addView(smallNumber("${st.finished} / ${st.notFinished}", "finished / not finished"), weight())
        content.addView(second)
    }

    private fun favourite(st: Stats) {
        val f = st.favourite ?: return
        val card = column().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { setColor(ink); setCornerRadius(dp(10).toFloat()) }
        }
        val label = if (period == null) "Favourite book of all time" else "Favourite book of $period"
        card.addView(text(label.uppercase(), 12f, color = paper, bold = true).apply { letterSpacing = 0.08f })
        card.addView(text(f.book.title, 22f, color = paper, bold = true).apply { setPadding(0, dp(4), 0, 0) })
        val meta = listOfNotNull(
            f.book.author.takeIf { it.isNotBlank() },
            hoursText(f.hours) + " h",
            "${f.highlights} highlights",
            if (f.finishedHere) "finished" else null
        ).joinToString(" · ")
        card.addView(text(meta, 14f, color = paper))
        st.favouriteQuote?.let { q ->
            card.addView(text("“$q”", 15f, color = paper).apply {
                setTypeface(Typeface.SERIF, Typeface.ITALIC)
                setPadding(0, dp(8), 0, 0)
            })
        }
        content.addView(card, LinearLayout.LayoutParams(match(), wrap()).apply { topMargin = dp(18) })
    }

    private fun whenYouRead(st: Stats) {
        if (st.peakHour < 0) return
        section("When you read", null)
        val labels = (0..23).map { Stats.hourLabel(it) }
        content.addView(BarsView(this, st.minutesByHour, labels, highlight = st.peakHour, stripeOthers = true, heightDp = 100))

        val facts = column().apply { setPadding(0, dp(10), 0, 0) }
        facts.addView(text(st.readerType, 20f, bold = true))
        facts.addView(text("You read most at ${Stats.hourLabel(st.peakHour)}", 15f))
        if (st.nightsPastMidnight > 0) {
            facts.addView(text("Read after midnight on ${st.nightsPastMidnight} night" + (if (st.nightsPastMidnight == 1) "" else "s") +
                (st.latestNight?.let { " · latest $it" } ?: ""), 15f))
        }
        if (st.topWeekday >= 0) facts.addView(text("You read most on ${fullDay(st.topWeekday)}s", 15f))
        if (st.usualSittingMin > 0) facts.addView(text("Usually you read ${st.usualSittingMin} min at a time", 15f))
        content.addView(facts)

        content.addView(BarsView(this, st.minutesByWeekday, Stats.WEEKDAYS.toList(), highlight = st.topWeekday, stripeOthers = true, heightDp = 44).apply {
            setPadding(0, dp(10), 0, 0)
        }, LinearLayout.LayoutParams(match(), wrap()).apply { topMargin = dp(10) })
    }

    private fun whatYouRead(st: Stats) {
        if (st.shares.isEmpty()) return
        section("What you read", st.shareTitle)
        val total = st.shares.sumOf { it.hours }
        content.addView(ShareBarView(this, st.shares.map { it.hours }.toDoubleArray()))
        st.shares.forEachIndexed { i, sh ->
            val r = row().apply { setPadding(0, dp(8), 0, 0); setGravity(Gravity.CENTER_VERTICAL) }
            r.addView(SwatchView(this, i))
            r.addView(text(sh.label, 15f, bold = true).apply { setPadding(dp(8), 0, 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, weight())
            r.addView(text("${(sh.hours / total * 100).toInt()}% · ${hoursText(sh.hours)} h", 15f))
            content.addView(r)
        }
    }

    private fun awards(st: Stats) {
        if (st.awards.isEmpty()) return
        section("Your awards", null)
        st.awards.chunked(2).forEach { pair ->
            val r = row().apply { setPadding(0, dp(8), 0, 0) }
            pair.forEachIndexed { i, a ->
                val tile = column().apply {
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply { setStroke(dp(2), ink); setCornerRadius(dp(8).toFloat()); setColor(paper) }
                }
                tile.addView(text(a.name.uppercase(), 11f, bold = true).apply { letterSpacing = 0.06f })
                tile.addView(text(a.title, 16f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                tile.addView(text(a.detail, 13f))
                r.addView(tile, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i == 1) leftMargin = dp(8) })
            }
            if (pair.size == 1) r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = dp(8) })
            content.addView(r)
        }
    }

    private fun months(st: Stats) {
        if (st.chartHours.isEmpty()) return
        section(st.chartTitle, st.chartNote)
        val best = st.chartHours.indices.maxByOrNull { st.chartHours[it] } ?: -1
        content.addView(BarsView(this, st.chartHours, st.chartLabels, highlight = best, stripeOthers = false, heightDp = 120))
    }

    private fun books(st: Stats) {
        if (st.bookLines.isEmpty()) return
        section(if (period == null) "Your books" else "Books in $period", "${st.bookLines.size} books")
        val list = if (showAllBooks) st.bookLines else st.bookLines.take(8)
        for (b in list) {
            val r = row().apply { setPadding(0, dp(9), 0, dp(9)); setGravity(Gravity.CENTER_VERTICAL) }
            r.addView(text(b.book.title, 15f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, weight())
            r.addView(text(if (b.hours > 0) hoursText(b.hours) + " h" else "", 15f).apply { gravity = Gravity.END; minWidth = dp(56) })
            r.addView(text(if (b.finishedHere) "Finished" else "${b.highlights} hl", 15f).apply { gravity = Gravity.END; minWidth = dp(84) })
            content.addView(r)
            content.addView(rule(0, thin = true))
        }
        if (st.bookLines.size > 8) {
            content.addView(chip(if (showAllBooks) "Show fewer" else "Show all ${st.bookLines.size} books", false) {
                showAllBooks = !showAllBooks; render()
            }.apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10) })
        }
    }

    // ---------------------------------------------------------------- data check

    private fun toggleDataCheck() {
        if (report.text.isNotEmpty()) {
            report.text = ""
            tools.visibility = View.GONE
            return
        }
        tools.visibility = View.VISIBLE
        runDataCheck()
    }

    private fun runDataCheck() {
        report.text = "Checking…"
        Thread {
            val results = NeoReaderProbe.runAll(this)
            val text = buildString {
                for (r in results) {
                    append(if (r.ok) "✓ " else "✗ ").append(r.source.label).append('\n')
                    if (r.ok) {
                        append("  Rows: ").append(r.rows).append('\n')
                        r.facts.forEach { append("  ").append(it).append('\n') }
                    } else append("  ").append(r.error).append('\n')
                    append('\n')
                }
                snapshot?.problems?.forEach { append("! ").append(it).append('\n') }
                append(putDownStatus())
            }
            runOnUiThread {
                report.text = text
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("e-reader-stats data check", text))
                Toast.makeText(this, "Data check copied", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    // ---------------------------------------------------------------- wallpaper test

    private fun makeWallpapers() {
        val s = snapshot ?: return
        Toast.makeText(this, "Making wallpapers…", Toast.LENGTH_SHORT).show()
        Thread {
            val n = Wallpapers.makeSet(this, s)
            runOnUiThread {
                Toast.makeText(this, if (n > 0) "Saved $n wallpapers to ${Wallpapers.FOLDER}" else "Couldn't save wallpapers", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun setLockScreen() {
        val s = snapshot ?: return
        Thread {
            val q = Wallpapers.pickQuotes(s, 1).firstOrNull()
            val ok = q != null && Wallpapers.setAsLockScreen(this, Wallpapers.render(this, q, Wallpapers.Style.CLOCK_FIRST))
            runOnUiThread {
                Toast.makeText(this, if (ok) "Set as lock screen. Press the power button to check." else "Couldn't set the lock screen", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun putDownLabel() = if (App.isPutDownTestOn(this)) "\"Put down at\" test: on" else "\"Put down at\" test: off"

    private fun togglePutDown() {
        val on = !App.isPutDownTestOn(this)
        App.prefs(this).edit().putBoolean("putDownTest", on).apply()
        val app = application as App
        if (on) app.startPutDownTest() else app.stopPutDownTest()
        putDownButton.text = putDownLabel()
        Toast.makeText(this, if (on) "On. Turn the screen off, wait a few seconds, then check." else "Off", Toast.LENGTH_LONG).show()
    }

    private fun putDownStatus(): String {
        val p = App.prefs(this)
        if (!p.getBoolean("putDownTest", false)) return "Put-down test: off\n"
        val last = p.getLong("putDownLast", 0L)
        if (last == 0L) return "Put-down test: on, no screen-off seen yet\n"
        return "Put-down test: last screen-off ${SimpleDateFormat("d MMM h:mm a", Locale.getDefault()).format(Date(last))}" +
            " · saved picture: ${if (p.getBoolean("putDownSaved", false)) "yes" else "no"}" +
            " · lock screen: ${if (p.getBoolean("putDownLock", false)) "yes" else "no"}\n"
    }

    // ---------------------------------------------------------------- building blocks

    private fun section(title: String, note: String?) {
        val r = row().apply { setPadding(0, dp(26), 0, dp(4)); setGravity(Gravity.BOTTOM) }
        r.addView(text(title.uppercase(), 13f, bold = true).apply { letterSpacing = 0.08f }, weight())
        if (!note.isNullOrBlank()) r.addView(text(note, 13f, color = soft))
        content.addView(r)
        content.addView(rule(0))
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(10)))
    }

    private fun bigNumber(value: String, label: String) = column().apply {
        setPadding(0, dp(8), dp(6), dp(8))
        addView(text(value, 30f, bold = true))
        addView(text(label, 12f, color = soft))
    }

    private fun smallNumber(value: String, label: String) = column().apply {
        addView(text(value, 18f, bold = true))
        addView(text(label, 12f, color = soft))
    }

    private fun chip(label: String, selected: Boolean, onTap: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(if (selected) paper else ink)
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(16), 0, dp(16), 0)
        background = GradientDrawable().apply {
            setCornerRadius(dp(22).toFloat())
            setStroke(dp(2), ink)
            setColor(if (selected) ink else paper)
        }
        isClickable = true
        setOnClickListener { onTap() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44))
    }

    private fun text(s: String, size: Float, bold: Boolean = false, color: Int = ink) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun rule(topMargin: Int, thin: Boolean = false) = View(this).apply {
        setBackgroundColor(ink)
        layoutParams = LinearLayout.LayoutParams(match(), if (thin) 1 else dp(2)).apply { this.topMargin = topMargin }
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun weight() = LinearLayout.LayoutParams(0, wrap(), 1f)
    private fun match() = LinearLayout.LayoutParams.MATCH_PARENT
    private fun wrap() = LinearLayout.LayoutParams.WRAP_CONTENT
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun hoursText(h: Double) = if (h < 10) "%.1f".format(h) else "%.0f".format(h)

    private fun fullDay(i: Int) = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")[i]
}
