package com.yuhantey.ereaderstats

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperDayTest {
    private val evening = ZonedDateTime.parse("2026-12-26T22:00:00+08:00[Asia/Singapore]")
    private val midnight = evening.plusHours(2)
    private val madeAt = evening.toInstant().toEpochMilli()

    @Test fun eveningSetupTargetsTheNextLocalMidnight() {
        assertEquals(midnight.toInstant().toEpochMilli(), WallpaperDay.nextMidnight(evening))
        assertEquals(midnight.plusDays(1).toInstant().toEpochMilli(), WallpaperDay.nextMidnight(midnight))
    }

    @Test fun onlyRefreshAfterTheDateChangesEvenWhenWakingSeveralDaysLate() {
        assertFalse(WallpaperDay.needsRefresh(true, madeAt, "2026-12-26", midnight.minusNanos(1)))
        assertTrue(WallpaperDay.needsRefresh(true, madeAt, "2026-12-26", midnight))
        assertTrue(WallpaperDay.needsRefresh(true, madeAt, "2026-12-26", midnight.plusDays(6)))
        assertFalse(WallpaperDay.needsRefresh(true, madeAt, "2026-12-27", midnight.plusHours(15)))
    }

    @Test fun upgradeUsesTheExistingSaveTime() {
        assertFalse(WallpaperDay.needsRefresh(true, madeAt, null, evening))
        assertTrue(WallpaperDay.needsRefresh(true, madeAt, null, midnight))
    }

    @Test fun noBackgroundWritesWhenOffOrRemoved() {
        assertFalse(WallpaperDay.needsRefresh(false, madeAt, "2026-12-26", midnight))
        assertFalse(WallpaperDay.needsRefresh(true, 0L, null, midnight))
    }

    @Test fun travellingBackAcrossMidnightUsesThePrintedDate() {
        val london = midnight.withZoneSameInstant(ZoneId.of("Europe/London"))
        assertTrue(WallpaperDay.needsRefresh(true, midnight.toInstant().toEpochMilli(), "2026-12-27", london))
    }

    @Test fun avoidRepeatingTheLastQuoteUnlessItIsTheOnlyOne() {
        val first = BooxData.Highlight("Here is a long enough highlight with a matching book.", "", 0, 0L, "book")
        val other = BooxData.Highlight("A second highlight.", "", 0, 0L, null)
        fun next(vararg quotes: BooxData.Highlight): String {
            val snapshot = BooxData.Snapshot(emptyMap(), emptyList(), quotes.toList(), 0, emptyList())
            return Wallpapers.pickQuotes(snapshot, 1, first.quote.hashCode()).single().text
        }
        assertEquals(other.quote, next(first, first, other))
        assertEquals(first.quote, next(first))
    }

    @Test fun nextDayAccountsForShortAndLongDays() {
        val spring = ZonedDateTime.parse("2026-03-08T00:00:00-05:00[America/New_York]")
        val fall = ZonedDateTime.parse("2026-11-01T00:00:00-04:00[America/New_York]")
        assertEquals(23 * 3_600_000L, WallpaperDay.nextMidnight(spring) - spring.toInstant().toEpochMilli())
        assertEquals(25 * 3_600_000L, WallpaperDay.nextMidnight(fall) - fall.toInstant().toEpochMilli())
    }

    @Test fun styleChangesAtLocalMidnightAndStaysTheSameAtEight() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
            fun style(time: ZonedDateTime) = Wallpapers.styleFor(Date.from(time.toInstant()))
            assertNotEquals(style(midnight.minusSeconds(1)), style(midnight))
            assertEquals(style(midnight), style(midnight.plusHours(8)))
            val newYear = midnight.plusDays(5)
            assertNotEquals(style(newYear.minusSeconds(1)), style(newYear))
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
