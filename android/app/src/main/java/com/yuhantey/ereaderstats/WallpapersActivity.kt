package com.yuhantey.ereaderstats

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.yuhantey.ereaderstats.Wallpapers.AUTO
import com.yuhantey.ereaderstats.Wallpapers.MADE
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** Wallpapers screen: preview, make the sleep-screen pictures, setup steps, switches and troubleshooting. */
class WallpapersActivity : Activity() {

    private val ink = Color.BLACK
    private val paper = Color.WHITE
    private val soft = Color.rgb(51, 51, 51)

    private lateinit var previews: LinearLayout
    private lateinit var status: TextView
    private lateinit var report: TextView
    private lateinit var probe: LinearLayout
    private var snapshot: BooxData.Snapshot? = null
    private var previewDate: LocalDate? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val page = column().apply { setPadding(pad, pad, pad, pad); setBackgroundColor(paper) }

        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(chip(getString(R.string.w_back), false) { finish() })
        head.addView(text(getString(R.string.wallpapers), 26f, bold = true).apply { setPadding(dp(14), 0, 0, 0) })
        page.addView(head)
        page.addView(text(getString(R.string.w_intro), 15f, color = soft).apply {
            setPadding(0, dp(12), 0, dp(14))
        })

        previews = row().apply { gravity = Gravity.CENTER }
        previews.addView(text(getString(R.string.w_loading), 15f))
        page.addView(previews)

        page.addView(chip(getString(R.string.w_make), true) { make() }.apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(18) }
            textSize = 18f
        })
        status = text(lastMadeText(), 14f, color = soft).apply { setPadding(0, dp(8), 0, 0); gravity = Gravity.CENTER }
        page.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Setup steps.
        val steps = column().apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply { setStroke(dp(2), ink); setCornerRadius(dp(10).toFloat()); setColor(paper) }
        }
        steps.addView(text(getString(R.string.w_steps_title), 16f, bold = true))
        steps.addView(text(
            getString(R.string.w_steps), 15f
        ).apply { setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.3f) })
        steps.addView(text(
            getString(R.string.w_unfreeze), 13f, color = soft
        ).apply { setPadding(0, dp(10), 0, 0) })
        page.addView(steps, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })

        // Switches.
        page.addView(rule(dp(18)))
        page.addView(switchRow("Change the quote every day", App.prefs(this).getBoolean(AUTO, true)) { on ->
            App.prefs(this).edit().putBoolean(AUTO, on).apply()
            WallpaperJob.scheduleIfWanted(this)
        })
        page.addView(rule(0, thin = true))
        page.addView(switchRow(getString(R.string.w_put_down), App.isPutDownTestOn(this)) { on ->
            App.prefs(this).edit().putBoolean("putDownTest", on).apply()
            val app = application as App
            if (on) app.startPutDownTest() else app.stopPutDownTest()
            if (on) Toast.makeText(this, getString(R.string.w_put_down_on), Toast.LENGTH_LONG).show()
        })
        page.addView(rule(0, thin = true))
        val actions = row().apply { setPadding(0, dp(14), 0, 0) }
        actions.addView(chip(getString(R.string.w_try_lock), false) { tryLockScreen() })
        actions.addView(chip(getString(R.string.w_remove), false) { removeAll() }.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8) })
        page.addView(actions)

        // Troubleshooting.
        page.addView(text(getString(R.string.w_troubleshooting), 15f).apply {
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setPadding(0, dp(24), 0, dp(8))
            minHeight = dp(44)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { toggleTroubleshooting() }
        })
        // Sleep-screen check: before/after copy of the settings.
        probe = column().apply { visibility = View.GONE; setPadding(0, dp(4), 0, dp(12)) }
        probe.addView(text("Sleep-screen check", 15f, bold = true))
        probe.addView(text(
            "Finds where Boox saves your sleep picture. 1) Tap Take \"before\" copy. 2) Change your sleep picture in Boox Settings. 3) Come back and tap Compare. It only reads settings.", 13f, color = soft
        ).apply { setPadding(0, dp(4), 0, dp(8)) })
        val probeRow = row()
        probeRow.addView(chip("Take \"before\" copy", false) {
            val n = SettingsProbe.takeBefore(this)
            Toast.makeText(this, "Saved a copy of $n settings. Now change your sleep picture.", Toast.LENGTH_LONG).show()
        })
        probeRow.addView(chip("Compare", false) { showComparison() }.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(8) })
        probe.addView(probeRow)
        page.addView(probe)

        report = text("", 13f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        page.addView(report)

        setContentView(ScrollView(this).apply { setBackgroundColor(paper); addView(page) })
    }

    override fun onResume() {
        super.onResume()
        val today = LocalDate.now()
        if (previewDate != today) {
            previewDate = today
            status.text = lastMadeText()
            loadPreviews()
        }
    }

    // ---------------------------------------------------------------- actions

    private fun loadPreviews() {
        Thread {
            val s = BooxData.load(this)
            val quotes = Wallpapers.pickQuotes(s, 2)
            val shots = if (quotes.isNotEmpty()) listOf(
                Wallpapers.render(this, quotes[0], Wallpapers.Style.CLOCK_FIRST),
                Wallpapers.render(this, quotes.last(), Wallpapers.Style.TITLE_PAGE)
            ) else emptyList()
            runOnUiThread {
                snapshot = s
                previews.removeAllViews()
                if (shots.isEmpty()) {
                    previews.addView(text(getString(R.string.w_no_highlights), 15f))
                } else {
                    shots.forEachIndexed { i, b -> previews.addView(preview(b), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i == 1) leftMargin = dp(14)
                    }) }
                }
            }
        }.start()
    }

    private fun make() {
        val s = snapshot ?: run { Toast.makeText(this, getString(R.string.w_still_reading), Toast.LENGTH_SHORT).show(); return }
        status.text = getString(R.string.w_making)
        Thread {
            val ok = Wallpapers.refresh(this, s)
            if (ok) WallpaperJob.scheduleIfWanted(this)
            runOnUiThread {
                status.text = if (ok) getString(R.string.w_saved) else getString(R.string.w_save_failed)
            }
        }.start()
    }

    private fun removeAll() {
        val n = Wallpapers.removeAll(this)
        App.prefs(this).edit().remove(MADE).remove(Wallpapers.PRINTED_DATE).remove(Wallpapers.LAST_QUOTE).apply()
        WallpaperJob.scheduleIfWanted(this)
        status.text = lastMadeText()
        Toast.makeText(this, if (n > 0) getString(R.string.w_removed, n) else getString(R.string.w_nothing_removed), Toast.LENGTH_SHORT).show()
    }

    private fun showComparison() {
        report.text = "Comparing…"
        Thread {
            val text = SettingsProbe.compare(this)
            runOnUiThread {
                report.text = text
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("e-reader-stats sleep-screen check", text))
                Toast.makeText(this, getString(R.string.w_copied), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun tryLockScreen() {
        val s = snapshot ?: return
        Thread {
            val q = Wallpapers.pickQuotes(s, 1).firstOrNull()
            val ok = q != null && Wallpapers.setAsLockScreen(this, Wallpapers.render(this, q, Wallpapers.Style.CLOCK_FIRST))
            runOnUiThread {
                Toast.makeText(this, if (ok) getString(R.string.w_lock_set) else getString(R.string.w_lock_failed), Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun toggleTroubleshooting() {
        if (probe.visibility == View.VISIBLE) { report.text = ""; probe.visibility = View.GONE; return }
        probe.visibility = View.VISIBLE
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
                // How reading time was matched to books, so a wrong count can be explained.
                runCatching { BooxData.load(this@WallpapersActivity) }.getOrNull()?.let { snap ->
                    val total = snap.events.sumOf { it.durationMs }
                    val matched = snap.events.filter { it.bookKey != null }.sumOf { it.durationMs }
                    append("Book matching\n")
                    append("  Books found: ").append(snap.books.size).append('\n')
                    append("  Time matched to a book: %.1f h of %.1f h\n".format(matched / 3.6e6, total / 3.6e6))
                    snap.unmatchedMs.forEach { (why, ms) -> append("  Unmatched, %s: %.1f h\n".format(why, ms / 3.6e6)) }
                    append('\n')
                }
                append(putDownStatus())
                append(lastMadeText()).append('\n')
                val printed = App.prefs(this@WallpapersActivity).getString(Wallpapers.PRINTED_DATE, null)
                if (printed != null) append("Date on last saved PNG: $printed\n")
                append("Auto-update: " + when {
                    !Wallpapers.autoEnabled(this@WallpapersActivity) -> "inactive"
                    Wallpapers.isDue(this@WallpapersActivity) -> "today's picture is due"
                    else -> "up to date"
                } + "\n")
                val job = App.prefs(this@WallpapersActivity).getLong("jobLast", 0L)
                append("Last background job: " + if (job == 0L) "hasn't run yet\n" else
                    SimpleDateFormat("d MMM h:mm a", Locale.getDefault()).format(Date(job)) +
                        (if (App.prefs(this@WallpapersActivity).getBoolean("jobLastOk", false)) " · ok\n" else " · failed\n"))
            }
            runOnUiThread {
                report.text = text
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("e-reader-stats troubleshooting", text))
                Toast.makeText(this, getString(R.string.w_copied), Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun putDownStatus(): String {
        val p = App.prefs(this)
        if (!p.getBoolean("putDownTest", false)) return "Put-down time: off\n"
        val last = p.getLong("putDownLast", 0L)
        if (last == 0L) return "Put-down time: on, no screen-off seen yet\n"
        return "Put-down time: last screen-off ${SimpleDateFormat("d MMM h:mm a", Locale.getDefault()).format(Date(last))}" +
            " · picture saved: ${if (p.getBoolean("putDownSaved", false)) "yes" else "no"}\n"
    }

    private fun lastMadeText(): String {
        val t = App.prefs(this).getLong(MADE, 0L)
        return if (t == 0L) getString(R.string.w_not_made) else getString(R.string.w_last_made,
            SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMhmma"), Locale.getDefault()).format(Date(t)))
    }

    // ---------------------------------------------------------------- building blocks

    private fun preview(b: Bitmap) = ImageView(this).apply {
        setImageBitmap(b)
        adjustViewBounds = true
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(2), dp(2), dp(2), dp(2))
        background = GradientDrawable().apply { setStroke(dp(2), ink); setColor(paper) }
    }

    private fun switchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        addView(text(label, 16f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Switch(context).apply {
            isChecked = on
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        })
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
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, if (thin) 1 else dp(2)).apply { this.topMargin = topMargin }
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
