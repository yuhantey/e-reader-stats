package com.yuhantey.ereaderstats

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * The app's language: follows the Boox by default, or a choice the reader made in the menu.
 * Applied to every screen and to the wallpaper, so dates and labels match.
 */
object Lang {
    enum class Choice(val tag: String?) {
        SYSTEM(null), ENGLISH("en"), TRADITIONAL("zh-Hant-TW"), SIMPLIFIED("zh-Hans-CN")
    }

    private const val KEY = "language"
    private var system: Locale? = null

    fun choice(context: Context): Choice =
        runCatching { Choice.valueOf(App.prefs(context).getString(KEY, null) ?: "SYSTEM") }.getOrDefault(Choice.SYSTEM)

    fun set(context: Context, choice: Choice) = App.prefs(context).edit().putString(KEY, choice.name).apply()

    /** A context in the chosen language. With System, the Boox's own language. */
    fun wrap(base: Context): Context {
        if (system == null) system = Locale.getDefault()
        val tag = choice(base).tag
        val locale = if (tag == null) system!! else Locale.forLanguageTag(tag)
        // Dates and times formatted with Locale.getDefault() follow the same choice.
        Locale.setDefault(locale)
        if (tag == null) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    /** Names shown in the language menu, each in its own language. */
    fun label(context: Context, choice: Choice): String = when (choice) {
        Choice.SYSTEM -> context.getString(R.string.language_system)
        Choice.ENGLISH -> "English"
        Choice.TRADITIONAL -> "繁體中文"
        Choice.SIMPLIFIED -> "简体中文"
    }

    /** The words Stats uses, in the current language. */
    fun words(context: Context): Words {
        val r = context.resources
        fun s(id: Int) = r.getString(id)
        return Words(
            months = r.getStringArray(R.array.months_short).toList(),
            weekdays = r.getStringArray(R.array.weekdays_short).toList(),
            readerTypes = r.getStringArray(R.array.reader_types).toList(),
            other = s(R.string.other),
            am = s(R.string.am),
            pm = s(R.string.pm),
            periodFirst = r.getBoolean(R.bool.period_first),
            highlightsFmt = s(R.string.fmt_highlights),
            lastDaysFmt = s(R.string.fmt_last_days),
            finishedInFmt = s(R.string.fmt_finished_in),
            readOverFmt = s(R.string.fmt_read_over),
            readUntilFmt = s(R.string.fmt_read_until),
            chapterFmt = s(R.string.fmt_chapter),
            dayFmt = s(R.string.fmt_day),
            daysFmt = s(R.string.fmt_days),
            weeksFmt = s(R.string.fmt_weeks),
            monthsFmt = s(R.string.fmt_months),
            monthYearFmt = s(R.string.fmt_month_year),
            awardNames = mapOf(
                "Most Highlights" to s(R.string.award_most_highlights),
                "Most Read Lately" to s(R.string.award_most_read_lately),
                "Latest Night" to s(R.string.award_latest_night),
                "Fastest Read" to s(R.string.award_fastest),
                "Slowest Read" to s(R.string.award_slowest),
                "Most Highlighted Chapter" to s(R.string.award_chapter)
            )
        )
    }
}
