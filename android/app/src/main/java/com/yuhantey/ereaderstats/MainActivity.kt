package com.yuhantey.ereaderstats

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A single journal. Changing a period reuses the snapshot, never re-queries NeoReader. */
class MainActivity : Activity() {
    private lateinit var scroll: ScrollView
    private lateinit var page: JournalPage
    private var snapshot: BooxData.Snapshot? = null
    private var years = emptyList<Int>()
    private var period: Int? = null
    private var updated = ""
    private var request = 0

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        period = if (savedInstanceState == null) Calendar.getInstance().get(Calendar.YEAR)
            else savedInstanceState.getInt("year").takeIf { it > 0 }
        window.statusBarColor = Color.WHITE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        page = JournalPage(this, ::choosePeriod, ::options)
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(page)
        }
        setContentView(scroll)
        load(refresh = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("year", period ?: 0)
    }

    private fun choosePeriod(anchor: View) {
        val choices = listOf(null) + years
        PopupMenu(this, anchor, Gravity.END).apply {
            choices.forEachIndexed { index, year -> menu.add(0, index, index, year?.toString() ?: getString(R.string.all_time)) }
            setOnMenuItemClickListener {
                val choice = choices[it.itemId]
                if (choice != period) {
                    period = choice
                    load(refresh = false)
                }
                true
            }
            show()
        }
    }

    private fun options(anchor: View) {
        PopupMenu(this, anchor, Gravity.END).apply {
            if (updated.isNotBlank()) menu.add(updated).isEnabled = false
            menu.add(getString(R.string.refresh)).setOnMenuItemClickListener { load(refresh = true); true }
            menu.add(getString(R.string.wallpapers)).setOnMenuItemClickListener {
                startActivity(Intent(this@MainActivity, WallpapersActivity::class.java))
                true
            }
            val languages = menu.addSubMenu(getString(R.string.language))
            val current = Lang.choice(this@MainActivity)
            Lang.Choice.values().forEach { choice ->
                languages.add(0, choice.ordinal, choice.ordinal, Lang.label(this@MainActivity, choice)).apply {
                    isCheckable = true
                    isChecked = choice == current
                    setOnMenuItemClickListener {
                        if (choice != current) {
                            Lang.set(this@MainActivity, choice)
                            recreate()
                        }
                        true
                    }
                }
            }
            languages.setGroupCheckable(0, true, true)
            show()
        }
    }

    private fun load(refresh: Boolean) {
        val id = ++request
        val cached = snapshot.takeUnless { refresh }
        val selected = period
        val previousYears = years
        scroll.scrollTo(0, 0)
        page.loading()
        Thread {
            val data = cached ?: BooxData.load(applicationContext)
            val now = System.currentTimeMillis()
            val available = if (cached != null) previousYears else Stats.years(data, now)
            val st = Stats.build(data, selected?.takeIf { it in available }, now, Lang.words(this))
            runOnUiThread {
                if (id != request || isFinishing || isDestroyed) return@runOnUiThread
                snapshot = data
                years = available
                period = st.year
                if (refresh) {
                    updated = if (data.problems.isEmpty())
                        getString(R.string.updated, SimpleDateFormat(
                            android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMhmma"),
                            Locale.getDefault()).format(Date(now)))
                    else ""
                    if (Wallpapers.isDue(this)) {
                        Thread { Wallpapers.refreshIfDue(applicationContext, data) }.start()
                    }
                }
                page.show(st, data)
            }
        }.start()
    }
}
