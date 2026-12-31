package com.yuhantey.ereaderstats

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/** Illustrated, tab-free reading journal. All names and excerpts come from the selected Stats. */
class JournalPage(
    context: Context,
    choosePeriod: (View) -> Unit,
    options: (View) -> Unit
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val widthDp = resources.configuration.screenWidthDp
    private val gap = pct(5.6)
    private val regular = Typeface.createFromAsset(context.assets, "fonts/EBGaramond.ttf")
    private val italic = Typeface.createFromAsset(context.assets, "fonts/EBGaramond-Italic.ttf")
    private val bold = Typeface.Builder(context.assets, "fonts/EBGaramond.ttf")
        .setFontVariationSettings("'wght' 650").build() ?: Typeface.DEFAULT_BOLD
    private val small = (widthDp * .031f).coerceIn(11f, 18f)
    private val body = (widthDp * .035f).coerceIn(12f, 21f)
    private val heading = (widthDp * .053f).coerceIn(18f, 34f)
    private val period = action("").apply {
        contentDescription = t(R.string.j_period)
        setOnClickListener(choosePeriod)
    }
    private val sections = column()
    private val lines = mutableMapOf<String, Stats.BookLine>()

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(Color.WHITE)
        val header = row().apply {
            minimumHeight = pct(13.4)
            setPadding(gap, 0, pct(2.7), 0)
            addView(art(R.drawable.journal_book), LayoutParams(pct(5.6), pct(4.6)))
            addView(label(t(R.string.j_title), heading, bold).apply {
                setPadding(pct(2.0), 0, 0, 0)
            }, weight())
            addView(period)
            addView(action("•••").apply {
                contentDescription = t(R.string.j_options)
                letterSpacing = .09f
                setOnClickListener(options)
            })
        }
        addView(header)
        addView(sections)
    }

    fun loading() {
        period.isEnabled = false
        sections.removeAllViews()
        lines.clear()
        sections.addView(message(t(R.string.j_loading)))
    }

    fun show(st: Stats, data: BooxData.Snapshot) {
        period.text = resources.getString(R.string.journal_dropdown, st.year?.toString() ?: t(R.string.all_time))
        period.contentDescription = t(R.string.j_period_named, st.year?.toString() ?: t(R.string.all_time))
        period.isEnabled = true
        sections.removeAllViews()
        st.bookLines.associateByTo(lines) { it.book.key }
        if (data.problems.isNotEmpty()) sections.addView(message(data.problems.joinToString("\n")))
        if (!data.readingAvailable || (data.events.isEmpty() && data.highlights.isEmpty() && st.bookLines.isEmpty())) {
            sections.addView(message(if (data.problems.isNotEmpty())
                t(R.string.j_access)
            else t(R.string.j_empty)))
            sections.addView(art(R.drawable.breakwater), LayoutParams(MATCH_PARENT, pct(18.5)))
            return
        }
        headline(st)
        mostRead(st)
        activity(st)
        if (st.peakHour >= 0) habits(st)
        if (st.shares.isNotEmpty()) breakdown(st)
        if (st.awards.isNotEmpty()) awards(st)
        if (st.bookLines.isNotEmpty()) library(st)
        sections.addView(art(R.drawable.breakwater), LayoutParams(MATCH_PARENT, pct(18.5)))
    }

    private fun headline(st: Stats) {
        val minutes = (st.hours * 60).roundToInt()
        val time = if (minutes == 0 && st.hours > 0) numberWithUnit("<1", t(R.string.unit_m)) else
            numberWithUnit((minutes / 60).toString(), t(R.string.unit_h)).apply {
                append(" ")
                append(numberWithUnit("%02d".format(Locale.US, minutes % 60), t(R.string.unit_m)))
            }
        val hero = FrameLayout(context).apply {
            addView(art(R.drawable.coast), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(label(t(R.string.j_reading_time), body), offset(55.0, 5.6, WRAP_CONTENT))
            addView(label(time, widthDp * .15f, regular).apply {
                letterSpacing = -.04f
                gravity = Gravity.CENTER_VERTICAL
                fit(1, widthDp * .155f)
                contentDescription = duration(st.hours)
            }, offset(50.5, 10.5, pct(18.5)))
        }
        sections.addView(hero, LayoutParams(MATCH_PARENT, pct(47.0)))
        facts(listOf(
            st.booksRead.toString() to t(R.string.j_books),
            (st.highlights?.toString() ?: "—") to t(R.string.j_highlights),
            numberWithUnit(st.bestStreak.toString(), t(R.string.unit_d)) to t(R.string.j_best_streak)
        ), large = true)
    }

    private fun mostRead(st: Stats) {
        if (st.hours <= 0) return
        val group = section()
        val fraction = st.featured.sumOf { it.hours } / st.hours
        val caption = if (st.featured.isEmpty()) "" else t(R.string.j_share_of_time, (fraction * 100).roundToInt())
        group.addView(title(t(R.string.j_most_read), label(caption, body * 1.14f, italic)))
        if (st.featured.isEmpty()) {
            group.addView(art(R.drawable.award_boat), centered(pct(14.0), pct(14.0)))
            group.addView(label(t(R.string.j_no_leader), heading, regular).apply {
                gravity = Gravity.CENTER
                setPadding(0, pct(1.0), 0, pct(1.5))
            })
            // Say why, so the reader knows what would change it.
            val why = when {
                st.bookLines.isEmpty() -> t(R.string.j_no_leader_no_books)
                st.unassignedHours > 0 -> t(R.string.j_no_leader_unknown, duration(st.unassignedHours))
                else -> t(R.string.j_no_leader_tie)
            }
            group.addView(label(why, small).apply {
                gravity = Gravity.CENTER
                setPadding(pct(4.0), 0, pct(4.0), pct(4.5))
            })
            return
        }
        val covers = row().apply { setPadding(0, 0, 0, pct(4.0)) }
        val details = column()
        st.featured.forEachIndexed { i, line ->
            val tile = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(cover(i, line), LayoutParams(pct(21.0), pct(31.5)))
                addView(label(duration(line.hours), small).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, pct(1.8), 0, 0)
                })
                contentDescription = "${line.book.title}, ${line.book.author}, ${duration(line.hours)}"
                setOnClickListener { toggle(details, line, st) }
            }
            covers.addView(tile, weight())
        }
        group.addView(covers)
        group.addView(details)
    }

    /** The engravings are decorative bindings, with live title and author on top. */
    private fun cover(index: Int, line: Stats.BookLine) = FrameLayout(context).apply {
        val prints = intArrayOf(R.drawable.cover_waves, R.drawable.cover_pines, R.drawable.cover_sun)
        addView(art(prints[index]), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        foreground = GradientDrawable().apply { setStroke(dp(1), Color.BLACK) }
        val ink = if (index == 1) Color.BLACK else Color.WHITE
        val author = line.book.author
        val titleHeight = if (author.isBlank()) 9.4 else 6.8
        addView(label(line.book.title, heading, if (index == 2) italic else regular).apply {
            gravity = Gravity.CENTER
            setTextColor(ink)
            ellipsize = TextUtils.TruncateAt.END
            fit(2, widthDp * .051f)
        }, FrameLayout.LayoutParams(pct(19.0), pct(titleHeight), Gravity.CENTER_HORIZONTAL).apply {
            topMargin = pct(1.2)
        })
        if (author.isNotBlank()) {
            addView(label(author.uppercase(Locale.ROOT), small).apply {
                setTextColor(ink)
                gravity = Gravity.CENTER
                letterSpacing = .04f
                ellipsize = TextUtils.TruncateAt.END
                fit(1, maxOf(8f, widthDp * .021f))
            }, FrameLayout.LayoutParams(pct(18.8), pct(2.7), Gravity.CENTER_HORIZONTAL).apply {
                topMargin = pct(8.2)
            })
        }
    }

    private fun activity(st: Stats) {
        if (st.chartHours.isNotEmpty()) {
            val group = section()
            group.addView(plot(JournalChart.Kind.MONTH, t(R.string.j_activity), st.chartHours, st.chartLabels))
        }
        val known = st.finished + st.notFinished == st.booksRead
        val finished = if (known || st.finished > 0) st.finished.toString() else "—"
        val unfinished = if (known) st.notFinished.toString() else "—"
        val historical = st.year != null && st.year < Calendar.getInstance().get(Calendar.YEAR)
        facts(listOf(
            "%,d".format(st.pagesRead) to t(R.string.j_pages),
            "$finished / $unfinished" to t(R.string.j_finished_unfinished),
            if (historical) duration(st.hours / 12) to t(R.string.j_per_month)
            else numberWithUnit(st.currentStreak.toString(), t(R.string.unit_d)) to t(R.string.j_current_streak)
        ), wideMiddle = true)
    }

    private fun habits(st: Stats) {
        val night = st.peakHour >= 17 || st.peakHour < 5
        val hero = FrameLayout(context).apply {
            addView(art(if (night) R.drawable.sea_night else R.drawable.sea_day),
                FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(label(st.readerType, widthDp * .082f, regular).apply {
                fit(1, widthDp * .085f)
                gravity = Gravity.CENTER_VERTICAL
            }, offset(53.0, 3.4, pct(10.0)))
            addView(label(t(R.string.j_peak_hour, Stats.hourLabel(st.peakHour, st.words)), small),
                offset(53.0, 14.0, WRAP_CONTENT))
        }
        sections.addView(hero, LayoutParams(MATCH_PARENT, pct(28.0)).apply { topMargin = pct(3.2) })
        val charts = row().apply {
            setPadding(gap, pct(4.6), gap, pct(2.0))
            gravity = Gravity.TOP
            addView(plot(JournalChart.Kind.HOUR, t(R.string.j_by_hour), st.minutesByHour,
                (0..23).map { Stats.hourLabel(it, st.words) }), weight())
            addView(View(context), LayoutParams(pct(5.4), 1))
            addView(plot(JournalChart.Kind.WEEK, t(R.string.j_by_weekday), st.minutesByWeekday, st.words.weekdays), weight())
        }
        sections.addView(charts)
        facts(listOf(
            (if (st.usualSittingMin > 0) numberWithUnit(st.usualSittingMin.toString(), t(R.string.unit_m)) else t(R.string.dur_under_minute)) to t(R.string.j_usual_sitting),
            st.nightsPastMidnight.toString() to t(R.string.j_past_midnight),
            (st.latestNight ?: "—") to t(R.string.j_latest_night)
        ))
    }

    private fun plot(kind: JournalChart.Kind, name: String, values: DoubleArray, labels: List<String>) = column().apply {
        val month = kind == JournalChart.Kind.MONTH
        val readout = label("", small)
        if (month) addView(title(name, readout)) else {
            addView(label(name, heading * .91f, bold))
            addView(readout.apply { setPadding(0, pct(.7), 0, pct(1.7)) })
        }
        val chart = JournalChart(context, values, kind, labels) { index ->
            val time = duration(if (month) values[index] else values[index] / 60)
            readout.text = resources.getString(R.string.journal_chart_label, labels[index], time)
            "$name, ${readout.text}"
        }
        addView(chart, LayoutParams(MATCH_PARENT, pct(if (month) 25.0 else 18.2)))
    }

    private fun breakdown(st: Stats) {
        val group = section()
        val list = column()
        val canSwitch = st.genres.isNotEmpty() && st.authors.isNotEmpty()
        val chooser = if (canSwitch) action("") else label("", body)
        fun select(genres: Boolean) {
            val name = if (genres) t(R.string.j_genres) else t(R.string.j_authors)
            chooser.text = if (canSwitch) resources.getString(R.string.journal_dropdown, name) else name
            val shares = if (genres) st.genres else st.authors
            val total = shares.sumOf { it.hours }
            list.removeAllViews()
            list.addView(ShareBarView(context, shares.map { it.hours }.toDoubleArray()))
            var cumulative = 0.0
            var assigned = 0
            shares.forEachIndexed { i, part ->
                cumulative += part.hours
                val end = (cumulative * 100 / total).roundToInt()
                val line = row().apply {
                    minimumHeight = pct(6.3)
                    addView(SwatchView(context, i))
                    addView(label(part.label, body).apply {
                        setPadding(pct(2.4), 0, dp(4), 0)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    }, weight())
                    addView(label(duration(part.hours), small))
                    addView(label("${end - assigned}%", small, Typeface.DEFAULT_BOLD).apply {
                        gravity = Gravity.END
                        minWidth = pct(13.0)
                    })
                }
                assigned = end
                list.addView(line)
            }
            if (st.hours - total > .00001) {
                list.addView(label(t(if (genres) R.string.j_based_genres else R.string.j_based_authors, duration(total)), small))
            }
        }
        select(st.genres.isNotEmpty())
        if (canSwitch) chooser.setOnClickListener {
            PopupMenu(context, chooser, Gravity.END).apply {
                menu.add(0, 1, 0, t(R.string.j_genres)).setOnMenuItemClickListener { select(true); true }
                menu.add(0, 2, 1, t(R.string.j_authors)).setOnMenuItemClickListener { select(false); true }
                show()
            }
        }
        group.addView(title(t(R.string.j_what_you_read), chooser))
        list.setPadding(0, 0, 0, pct(4.0))
        group.addView(list)
    }

    private fun awards(st: Stats) {
        val group = section()
        val showMore = action(t(R.string.j_see_all, st.awards.size))
        group.addView(title(t(R.string.j_awards), showMore.takeIf { st.awards.size > 3 }))
        val top = st.awards.take(3)
        val compact = top.size == 3 && top.all { it.title.length < 14 }
        val first = if (compact) row().apply { gravity = Gravity.TOP } else column()
        val details = column()
        val more = column().apply { visibility = GONE }
        val moreDetails = column()
        st.awards.forEachIndexed { i, award ->
            val book = lines[award.bookKey] ?: return@forEachIndexed
            val icon = when (award.name) {
                "Most Highlights" -> R.drawable.award_quill
                "Most Read Lately" -> R.drawable.award_boat
                "Latest Night" -> R.drawable.award_moon
                "Fastest Read" -> R.drawable.award_bird
                "Slowest Read" -> R.drawable.award_glass
                else -> R.drawable.award_leaf
            }
            val tile = i < 3 && compact
            val panel = if (i < 3) details else moreDetails
            val item = if (tile) column().apply { gravity = Gravity.CENTER_HORIZONTAL } else row()
            val caption = column().apply {
                setPadding(if (tile) dp(2) else pct(3.2), 0, dp(2), 0)
                val align = if (tile) Gravity.CENTER else Gravity.START
                addView(label(st.words.awardName(award.name), small).apply { gravity = align })
                addView(label(award.title, if (tile) heading * .87f else heading, bold).apply {
                    gravity = align
                    setPadding(0, pct(.7), 0, pct(.7))
                })
                addView(label(award.detail, small).apply { gravity = align })
            }
            item.setPadding(0, pct(1.0), 0, pct(3.8))
            item.addView(art(icon), LayoutParams(pct(12.8), pct(12.8)).apply {
                if (tile) bottomMargin = pct(1.4)
            })
            if (tile) item.addView(caption) else {
                item.addView(caption, weight())
                item.addView(label("⌄", body))
            }
            item.setOnClickListener { toggle(panel, book, st) }
            if (tile) first.addView(item, weight()) else if (i < 3) first.addView(item) else more.addView(item)
        }
        group.addView(first)
        group.addView(details)
        group.addView(more)
        more.addView(moreDetails)
        showMore.setOnClickListener {
            val expand = more.visibility == GONE
            more.visibility = if (expand) VISIBLE else GONE
            showMore.text = if (expand) t(R.string.j_show_fewer) else t(R.string.j_see_all, st.awards.size)
        }
    }

    private fun library(st: Stats) {
        val group = section()
        val info = label(resources.getString(R.string.journal_expand_books, st.booksRead), body)
        val head = title(t(R.string.j_all_books), info)
        val shelf = column()
        group.addView(head)
        group.addView(shelf)
        // Keep a large NeoReader library cheap to open on an e-ink device.
        fun appendBatch(start: Int) {
            val end = minOf(start + 30, st.booksRead)
            for (index in start until end) {
                val line = st.bookLines[index]
                val details = column()
                val entry = row().apply {
                    minimumHeight = maxOf(dp(48), pct(14.6))
                    setPadding(0, dp(5), 0, dp(5))
                    addView(art(R.drawable.journal_book), LayoutParams(pct(5.6), pct(5.6)))
                    addView(column().apply {
                        setPadding(pct(3.0), 0, dp(6), 0)
                        addView(label(line.book.title, heading * .88f, bold).apply {
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        if (line.book.author.isNotBlank()) addView(label(line.book.author, small))
                    }, weight())
                    addView(column().apply {
                        gravity = Gravity.END
                        addView(label(duration(line.hours), body))
                        addView(label(if (line.finishedHere == true) t(R.string.j_finished)
                            else line.highlights?.let { t(R.string.j_hl_short, it) } ?: "—", small))
                    })
                    setOnClickListener { toggle(details, line, st) }
                }
                shelf.addView(rule())
                shelf.addView(entry)
                shelf.addView(details)
            }
            if (end < st.booksRead) shelf.addView(action(t(R.string.j_show_more)).apply {
                setOnClickListener {
                    shelf.removeView(it)
                    appendBatch(end)
                }
            })
        }
        head.setOnClickListener {
            if (shelf.childCount == 0) {
                appendBatch(0)
                info.text = resources.getString(R.string.journal_collapse_books, st.booksRead)
            } else {
                shelf.removeAllViews()
                info.text = resources.getString(R.string.journal_expand_books, st.booksRead)
            }
        }
    }

    private fun toggle(panel: LinearLayout, line: Stats.BookLine, st: Stats) {
        val closing = panel.tag == line.book.key
        panel.removeAllViews()
        panel.tag = if (closing) null else line.book.key
        if (closing) return
        val note = column().apply {
            setPadding(pct(3.2), dp(4), pct(1.0), pct(3.2))
            background = GradientDrawable().apply { setStroke(dp(1), Color.BLACK) }
            addView(title(line.book.title, action("×").apply {
                contentDescription = t(R.string.j_close_details)
                textSize = heading
                setOnClickListener { toggle(panel, line, st) }
            }))
            if (line.book.author.isNotBlank()) addView(label(line.book.author, body, italic))
            val marks = line.highlights?.let { st.words.highlights(it) } ?: t(R.string.j_highlights_unavailable)
            val status = when (line.finishedHere) {
                true -> t(R.string.j_finished)
                false -> t(R.string.j_unfinished)
                null -> null
            }
            addView(label(listOfNotNull(t(R.string.j_read_time, duration(line.hours)), marks, status).joinToString("  ·  "), small)
                .apply { setPadding(0, dp(5), 0, dp(5)) })
            if (line.quote != null) {
                addView(label("“${line.quote}”", heading * .86f, italic).apply {
                    maxLines = 8
                    ellipsize = TextUtils.TruncateAt.END
                })
            } else if (st.hours > 0) {
                addView(label(t(R.string.j_share_pct, line.hours / st.hours * 100), small))
            }
        }
        panel.addView(note, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = pct(3.6) })
    }

    private fun facts(items: List<Pair<CharSequence, String>>, large: Boolean = false, wideMiddle: Boolean = false) {
        val strip = row().apply {
            minimumHeight = pct(if (large) 19.6 else 18.0)
            setPadding(pct(2.6), dp(5), pct(2.6), dp(5))
        }
        items.forEachIndexed { i, (value, name) ->
            if (i > 0) strip.addView(rule(), LayoutParams(1, pct(9.6)))
            val cell = column().apply {
                setPadding(dp(2), 0, dp(2), 0)
                val size = widthDp * (if (large) .079f else .062f)
                addView(label(value, size, regular).apply {
                    gravity = Gravity.CENTER
                    fit(1, size)
                }, LayoutParams(MATCH_PARENT, pct(if (large) 10.0 else 8.2)))
                addView(label(name, small).apply { gravity = Gravity.CENTER })
            }
            strip.addView(cell, weight(if (wideMiddle && i == 1) 1.55f else 1f))
        }
        sections.addView(strip)
    }

    private fun label(value: CharSequence, size: Float, face: Typeface = Typeface.DEFAULT) = TextView(context).apply {
        text = value
        textSize = size
        typeface = face
        setTextColor(Color.BLACK)
        includeFontPadding = false
    }

    private fun TextView.fit(limit: Int, maxDp: Float) {
        maxLines = limit
        val upper = dp(maxDp.roundToInt()).coerceAtLeast(2)
        setAutoSizeTextTypeUniformWithConfiguration(minOf(dp(10), upper / 2), upper, 1, TypedValue.COMPLEX_UNIT_PX)
    }

    private fun action(value: String) = label(value, body).apply {
        minHeight = dp(48)
        minWidth = dp(44)
        gravity = Gravity.CENTER
        setPadding(dp(6), 0, dp(6), 0)
    }

    private fun message(value: String) = label(value, body).apply { setPadding(gap, dp(12), gap, dp(12)) }

    private fun title(name: String, extra: TextView? = null) = row().apply {
        minimumHeight = maxOf(dp(46), pct(12.9))
        addView(label(name, heading, bold), weight())
        if (extra != null) addView(extra)
    }

    private fun section() = column().apply {
        setPadding(gap, 0, gap, 0)
        addView(rule(), LayoutParams(MATCH_PARENT, dp(1)))
        sections.addView(this)
    }

    private fun rule() = View(context).apply {
        setBackgroundColor(Color.BLACK)
        layoutParams = LayoutParams(MATCH_PARENT, 1)
    }

    private fun art(id: Int) = ImageView(context).apply {
        setImageResource(id)
        scaleType = ImageView.ScaleType.FIT_XY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun offset(width: Double, top: Double, height: Int) = FrameLayout.LayoutParams(pct(width), height).apply {
        leftMargin = gap
        topMargin = pct(top)
    }
    private fun weight(value: Float = 1f) = LayoutParams(0, WRAP_CONTENT, value)
    private fun centered(w: Int, h: Int) = LayoutParams(w, h).apply { gravity = Gravity.CENTER_HORIZONTAL }
    private fun dp(value: Int) = (value * density).roundToInt()
    private fun pct(value: Double) = (widthDp * density * value / 100).roundToInt()

    private fun t(id: Int, vararg args: Any): String = resources.getString(id, *args)

    private fun numberWithUnit(value: String, unit: String) = SpannableStringBuilder(value).apply {
        val start = length
        append(unit)
        setSpan(RelativeSizeSpan(.52f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.ITALIC), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun duration(hours: Double): String {
        val mins = (hours * 60).roundToInt()
        return when {
            hours > 0 && mins == 0 -> t(R.string.dur_under_minute)
            mins < 60 -> t(R.string.dur_minutes, mins)
            else -> t(R.string.dur_hours_minutes, mins / 60, mins % 60)
        }
    }
}
