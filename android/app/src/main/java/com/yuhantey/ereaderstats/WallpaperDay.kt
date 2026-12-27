package com.yuhantey.ereaderstats

import java.time.Instant
import java.time.ZonedDateTime

/** The date printed on the PNG is a calendar day in the reader's time zone. */
internal object WallpaperDay {
    fun nextMidnight(now: ZonedDateTime): Long =
        now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()

    fun needsRefresh(enabled: Boolean, madeAt: Long, printedDate: String?, now: ZonedDateTime): Boolean {
        if (!enabled || madeAt <= 0L) return false
        // Versions before 0.6.1 only stored the save timestamp.
        val date = printedDate ?: Instant.ofEpochMilli(madeAt).atZone(now.zone).toLocalDate().toString()
        return date != now.toLocalDate().toString()
    }
}
