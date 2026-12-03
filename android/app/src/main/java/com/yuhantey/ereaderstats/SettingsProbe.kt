package com.yuhantey.ereaderstats

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * Before/after check to find where Boox saves the chosen sleep-screen picture.
 * Takes a copy of every system setting this app is allowed to read, then lists what changed.
 * It only reads; it never changes a setting.
 */
object SettingsProbe {

    private val TABLES = listOf("system", "global", "secure")
    private const val KEY = "settingsSnapshot"
    private val HINT = Regex("screen|saver|sleep|standby|lock|wallpaper|shutdown|power|onyx", RegexOption.IGNORE_CASE)

    /** Reads every readable setting as "table/name" -> value. */
    fun readAll(context: Context): Map<String, String> {
        val out = sortedMapOf<String, String>()
        for (t in TABLES) {
            try {
                context.contentResolver.query(Uri.parse("content://settings/$t"), arrayOf("name", "value"), null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(0) ?: continue
                        out["$t/$name"] = c.getString(1) ?: ""
                    }
                }
            } catch (e: Exception) {
                out["$t/(not readable)"] = e.javaClass.simpleName
            }
        }
        return out
    }

    fun takeBefore(context: Context): Int {
        val all = readAll(context)
        App.prefs(context).edit().putString(KEY, JSONObject(all as Map<*, *>).toString()).apply()
        return all.size
    }

    fun hasBefore(context: Context) = App.prefs(context).contains(KEY)

    /** What changed since the "before" copy, plus settings whose names look related. */
    fun compare(context: Context): String {
        val saved = App.prefs(context).getString(KEY, null) ?: return "Take a \"before\" copy first.\n"
        val beforeJson = JSONObject(saved)
        val before = HashMap<String, String>()
        beforeJson.keys().forEach { before[it] = beforeJson.optString(it) }
        val now = readAll(context)

        val changed = now.filter { (k, v) -> before.containsKey(k) && before[k] != v }
        val added = now.filterKeys { !before.containsKey(it) }
        val removed = before.keys.filter { !now.containsKey(it) }

        return buildString {
            append("Settings read: ${now.size}\n\n")
            if (changed.isEmpty() && added.isEmpty() && removed.isEmpty()) append("Nothing changed.\n")
            changed.forEach { (k, v) -> append("CHANGED  $k\n  before: ${short(before[k])}\n  now:    ${short(v)}\n") }
            added.forEach { (k, v) -> append("NEW      $k = ${short(v)}\n") }
            removed.forEach { append("GONE     $it\n") }
            append("\nRelated names right now:\n")
            val related = now.filterKeys { HINT.containsMatchIn(it) }
            if (related.isEmpty()) append("  none\n")
            related.forEach { (k, v) -> append("  $k = ${short(v)}\n") }
        }
    }

    private fun short(v: String?): String {
        val s = v ?: "(empty)"
        return if (s.length > 160) s.take(160) + "…" else s
    }
}
