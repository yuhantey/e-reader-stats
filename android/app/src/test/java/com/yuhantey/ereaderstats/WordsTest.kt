package com.yuhantey.ereaderstats

import org.junit.Assert.assertEquals
import org.junit.Test

/** The wording rules behind every translation: English default and a Chinese-style layout. */
class WordsTest {
    private val hant = Words(
        months = (1..12).map { "${it}月" },
        am = "上午", pm = "下午", periodFirst = true,
        lastDaysFmt = "最近 %2\$d 天裡讀了 %1\$d 天",
        dayFmt = "%d 天", daysFmt = "%d 天", weeksFmt = "%d 週", monthsFmt = "%d 個月",
        monthYearFmt = "%2\$d年%1\$s",
        awardNames = mapOf("Latest Night" to "最晚的一夜")
    )

    @Test fun englishMatchesTheOriginalWording() {
        val en = Words.EN
        assertEquals("9:41 pm", en.clock(21, 41))
        assertEquals("12 am", en.hour(0))
        assertEquals("12 pm", en.hour(12))
        assertEquals("1 day", en.span(1))
        assertEquals("3 weeks", en.span(21))
        assertEquals("3 of the last 7 days", en.lastDays(3, 7))
        assertEquals("Dec 2025", en.monthYear("Dec", 2025))
        assertEquals("Latest Night", en.awardName("Latest Night"))
    }

    @Test fun chinesePutsTheDayPeriodFirstAndTheYearBeforeTheMonth() {
        assertEquals("下午 9:41", hant.clock(21, 41))
        assertEquals("上午 12", hant.hour(0))
        assertEquals("最近 7 天裡讀了 3 天", hant.lastDays(3, 7))
        assertEquals("2 個月", hant.span(65))
        assertEquals("2025年12月", hant.monthYear("12月", 2025))
        assertEquals("最晚的一夜", hant.awardName("Latest Night"))
        assertEquals("Fastest Read", hant.awardName("Fastest Read"))
    }
}
