@file:Suppress("DEPRECATION")

package com.yuhantey.ereaderstats

import android.net.Uri
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboCursor
import org.robolectric.shadows.ShadowPopupMenu

/** Synthetic provider rows, never sample data in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w632dp-h840dp-xhdpi")
class StatsScreenTest {
    private val app = RuntimeEnvironment.getApplication()
    private val date = "1736211600000" // Jan 2025
    private val sentence = "A quiet afternoon offered time to read and write."
    private val logColumns = listOf("md5", "title", "author", "type", "eventTime", "durationTime")
    private val markColumns = listOf("md5", "quote", "createdAt")
    private val a = arrayOf<Any>("a", "Orchard", "A. Lin", "1", date, "7200000")
    private val b = arrayOf<Any>("b", "Harbour", "B. Lee", "1", date, "600000")

    private fun table(source: BooxData.Source, columns: List<String>, vararg rows: Array<Any>) {
        shadowOf(app.contentResolver).setCursor(Uri.parse(source.uri), RoboCursor().apply {
            setColumnNames(columns)
            setResults(rows)
        })
    }

    @Before fun library() {
        table(BooxData.Source.LIBRARY, listOf("title", "hashTag", "authors"))
        table(BooxData.Source.LOG, logColumns, a, b)
    }

    private fun View.descendants(): List<View> = if (this is ViewGroup)
        listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() }
    else listOf(this)

    private fun View.labels() = descendants().filterIsInstance<TextView>().map { it.text.toString() }

    private fun View.waitForJournal() {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if ("Reading your Boox…" !in labels()) return
            Thread.sleep(10)
        }
        fail("Journal never finished loading")
    }

    private fun screen(check: View.() -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val root = controller.get().window.decorView
            root.waitForJournal()
            check(root)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun coversListAndAwardsOpenOnlyTheirOwnExcerpts() {
        table(BooxData.Source.MARKS, markColumns, arrayOf("a", sentence, date))
        screen {
            assertTrue("Reading Journal" in labels())
            assertTrue("Most Highlights" in labels())
            assertFalse(labels().any { sentence in it })
            descendants().first { it.contentDescription?.startsWith("Orchard,") == true }.performClick()
            assertTrue("“$sentence”" in labels())
            descendants().first { it.contentDescription?.startsWith("Harbour,") == true }.performClick()
            assertFalse(labels().any { sentence in it })
            descendants().first { it.contentDescription == "Close book details" }.performClick()
            val all = descendants().filterIsInstance<TextView>().first { it.text == "All books" }
            val shelfSection = all.parent.parent as View
            (all.parent as View).performClick()
            assertTrue("B. Lee" in shelfSection.labels())
            (all.parent as View).performClick()
            assertFalse("B. Lee" in shelfSection.labels())
            val award = descendants().filterIsInstance<TextView>().first { it.text == "Most Highlights" }
            (award.parent.parent as View).performClick()
            assertTrue("“$sentence”" in labels())
        }
    }

    @Test fun periodChangeResetsBooksAndCharts() {
        table(BooxData.Source.LOG, logColumns, a, b, arrayOf("c", "Hills", "M. Liu", "1", "1710903600000", "900000"))
        table(BooxData.Source.MARKS, markColumns, arrayOf("a", sentence, date))
        screen {
            descendants().first { it.contentDescription?.startsWith("Reading period") == true }.performClick()
            val menu = ShadowPopupMenu.getLatestPopupMenu().menu
            val choice = (0 until menu.size()).map { menu.getItem(it) }.single { it.title == "2024" }
            assertTrue(menu.performIdentifierAction(choice.itemId, 0))
            waitForJournal()
            assertTrue("Hills" in labels())
            assertFalse(labels().any { it == "Orchard" || sentence in it })
            val months = descendants().filterIsInstance<JournalChart>().first()
            assertEquals(2, months.progress)
            assertTrue(months.width > 0)
            for (event in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val tap = MotionEvent.obtain(0, 10, event, months.width * 1.5f / 12, 10f, 0)
                months.dispatchTouchEvent(tap)
                tap.recycle()
            }
            assertEquals(1, months.progress)
            assertTrue("Feb · 0m" in labels())
        }
    }

    @Test fun noFalseAttribution() {
        table(BooxData.Source.MARKS, listOf("quote", "createdAt"), arrayOf(sentence, date))
        screen {
            descendants().first { it.contentDescription?.startsWith("Orchard,") == true }.performClick()
            assertFalse(labels().any { sentence in it || it == "Most Highlights" })
        }
    }

    @Test fun conflictingTitleNeverBecomesCoverOrAward() {
        table(BooxData.Source.LOG, logColumns, a, b, arrayOf("a", "Other", "A. Lin", "1", date, "30000"))
        table(BooxData.Source.MARKS, markColumns, arrayOf("a", sentence, date))
        screen {
            assertTrue("No confirmed leader" in labels())
            assertFalse(labels().any { it == "Orchard" || it == "Other" || sentence in it })
            assertFalse(descendants().any { it.contentDescription?.startsWith("Harbour,") == true })
        }
    }

    @Test fun unavailableHighlightsAreNotZero() {
        screen {
            val texts = labels()
            assertTrue(texts.any { it.contains("Couldn't read the highlights") })
            assertEquals("—", texts[texts.indexOf("Highlights") - 1])
            descendants().first { it.contentDescription?.startsWith("Orchard,") == true }.performClick()
            assertTrue(labels().any { "Highlights unavailable" in it })
        }
    }

    @Test fun switchingGroupingDoesNotMixAuthorAndGenreHours() {
        table(BooxData.Source.LIBRARY, listOf("title", "hashTag", "authors", "tags"),
            arrayOf("Orchard", "a", "A. Lin", "Fiction"))
        table(BooxData.Source.MARKS, markColumns)
        screen {
            val picker = descendants().filterIsInstance<TextView>().first { it.text.startsWith("Genres") }
            val section = picker.parent.parent as View
            assertTrue("Fiction" in section.labels() && "B. Lee" !in section.labels())
            picker.performClick()
            val menu = ShadowPopupMenu.getLatestPopupMenu().menu
            assertTrue(menu.performIdentifierAction(menu.getItem(1).itemId, 0))
            assertTrue("Fiction" !in section.labels() && "B. Lee" in section.labels())
        }
    }

    @Test fun emptyJournalKeepsWallpaperAndRefreshActions() {
        table(BooxData.Source.LOG, logColumns)
        table(BooxData.Source.MARKS, markColumns)
        screen {
            assertTrue(labels().any { it.contains("No reading yet") })
            descendants().first { it.contentDescription == "Reading journal options" }.performClick()
            val menu = ShadowPopupMenu.getLatestPopupMenu().menu
            val actions = (0 until menu.size()).map { menu.getItem(it).title }
            assertTrue("Refresh" in actions && "Wallpapers" in actions)
        }
    }
}
