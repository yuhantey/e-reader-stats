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
import java.text.SimpleDateFormat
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
    private var snapshot: BooxData.Snapshot? = null

    companion object {
        private const val AUTO = "wallpaperAutoUpdate"
        private const val MADE = "wallpaperMadeAt"

        /** Refresh on app open only once the person has made wallpapers and left the switch on. */
        fun shouldAutoUpdate(context: Context): Boolean {
            val p = App.prefs(context)
            return p.getBoolean(AUTO, true) && p.getLong(MADE, 0L) > 0L
        }

        fun markMade(context: Context) = App.prefs(context).edit().putLong(MADE, System.currentTimeMillis()).apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val page = column().apply { setPadding(pad, pad, pad, pad); setBackgroundColor(paper) }

        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(chip("‹ Back", false) { finish() })
        head.addView(text("Wallpapers", 26f, bold = true).apply { setPadding(dp(14), 0, 0, 0) })
        page.addView(head)
        page.addView(text("Your highlights as sleep screens, in two Garamond styles. A different quote each time your Boox sleeps.", 15f, color = soft).apply {
            setPadding(0, dp(12), 0, dp(14))
        })

        previews = row().apply { gravity = Gravity.CENTER }
        previews.addView(text("Loading your highlights…", 15f))
        page.addView(previews)

        page.addView(chip("Make my wallpapers", true) { make() }.apply {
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
        steps.addView(text("Then, once in Boox Settings", 16f, bold = true))
        steps.addView(text(
            "1. Open the sleep screen (screensaver) setting\n" +
                "2. Pick the pictures in Pictures › e-reader-stats\n" +
                "3. Done. Your Boox shows a new quote each time it sleeps", 15f
        ).apply { setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.3f) })
        page.addView(steps, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })

        // Switches.
        page.addView(rule(dp(18)))
        page.addView(switchRow("Update when I open the app", App.prefs(this).getBoolean(AUTO, true)) { on ->
            App.prefs(this).edit().putBoolean(AUTO, on).apply()
        })
        page.addView(rule(0, thin = true))
        page.addView(switchRow("\"Put down at…\" time (experimental)", App.isPutDownTestOn(this)) { on ->
            App.prefs(this).edit().putBoolean("putDownTest", on).apply()
            val app = application as App
            if (on) app.startPutDownTest() else app.stopPutDownTest()
            if (on) Toast.makeText(this, "On. When the screen turns off, the app tries to add the time.", Toast.LENGTH_LONG).show()
        })
        page.addView(rule(0, thin = true))
        page.addView(chip("Try as lock screen", false) { tryLockScreen() }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(14)
        })

        // Troubleshooting.
        page.addView(text("Troubleshooting", 15f).apply {
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setPadding(0, dp(24), 0, dp(8))
            minHeight = dp(44)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { toggleTroubleshooting() }
        })
        report = text("", 13f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        page.addView(report)

        setContentView(ScrollView(this).apply { setBackgroundColor(paper); addView(page) })
        loadPreviews()
    }

    // ---------------------------------------------------------------- actions

    private fun loadPreviews() {
        Thread {
            val s = BooxData.load(this)
            val quotes = Wallpapers.pickQuotes(s, 2)
            val shots = if (quotes.size >= 2) listOf(
                Wallpapers.render(this, quotes[0], Wallpapers.Style.CLOCK_FIRST),
                Wallpapers.render(this, quotes[1], Wallpapers.Style.TITLE_PAGE)
            ) else emptyList()
            runOnUiThread {
                snapshot = s
                previews.removeAllViews()
                if (shots.isEmpty()) {
                    previews.addView(text("No highlights yet. Highlight something in NeoReader, then come back.", 15f))
                } else {
                    shots.forEachIndexed { i, b -> previews.addView(preview(b), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i == 1) leftMargin = dp(14)
                    }) }
                }
            }
        }.start()
    }

    private fun make() {
        val s = snapshot ?: run { Toast.makeText(this, "Still reading your highlights…", Toast.LENGTH_SHORT).show(); return }
        status.text = "Making wallpapers…"
        Thread {
            val n = Wallpapers.makeSet(this, s)
            if (n > 0) markMade(this)
            runOnUiThread {
                status.text = if (n > 0) "Saved $n wallpapers to Pictures › e-reader-stats" else "Couldn't save the wallpapers. Open Troubleshooting and send a screenshot."
            }
        }.start()
    }

    private fun tryLockScreen() {
        val s = snapshot ?: return
        Thread {
            val q = Wallpapers.pickQuotes(s, 1).firstOrNull()
            val ok = q != null && Wallpapers.setAsLockScreen(this, Wallpapers.render(this, q, Wallpapers.Style.CLOCK_FIRST))
            runOnUiThread {
                Toast.makeText(this, if (ok) "Set. Press the power button to see if Boox uses it." else "Couldn't set the lock screen", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun toggleTroubleshooting() {
        if (report.text.isNotEmpty()) { report.text = ""; return }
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
                append(putDownStatus())
                append(lastMadeText()).append('\n')
            }
            runOnUiThread {
                report.text = text
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("e-reader-stats troubleshooting", text))
                Toast.makeText(this, "Copied. Paste it into a message to share.", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun putDownStatus(): String {
        val p = App.prefs(this)
        if (!p.getBoolean("putDownTest", false)) return "Put-down time: off\n"
        val last = p.getLong("putDownLast", 0L)
        if (last == 0L) return "Put-down time: on, no screen-off seen yet\n"
        return "Put-down time: last screen-off ${SimpleDateFormat("d MMM h:mm a", Locale.getDefault()).format(Date(last))}" +
            " · picture saved: ${if (p.getBoolean("putDownSaved", false)) "yes" else "no"}" +
            " · lock screen: ${if (p.getBoolean("putDownLock", false)) "yes" else "no"}\n"
    }

    private fun lastMadeText(): String {
        val t = App.prefs(this).getLong(MADE, 0L)
        return if (t == 0L) "Not made yet" else "Last made " + SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(t))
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
