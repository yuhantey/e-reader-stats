package com.yuhantey.ereaderstats

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.util.Date

/**
 * Test for "Put down at 11:42 pm": when the screen turns off, draw a fresh
 * Title Page picture with that time, save it as highlight-1.png and try it as
 * the lock-screen wallpaper. Only runs after it is switched on in the data check,
 * and only while Boox keeps the app alive. The result is saved so the data check can show it.
 */
class App : Application() {

    private var receiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        if (isPutDownTestOn(this)) startPutDownTest()
    }

    fun startPutDownTest() {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_SCREEN_OFF) return
                val pending = goAsync()
                Thread {
                    try {
                        val now = Date()
                        val snapshot = BooxData.load(context)
                        val quote = Wallpapers.pickQuotes(snapshot, 1).firstOrNull()
                        var saved = 0
                        var lock = false
                        if (quote != null) {
                            val bmp = Wallpapers.render(context, quote, Wallpapers.Style.TITLE_PAGE, now, putDownAt = now)
                            saved = Wallpapers.saveToPictures(context, listOf(bmp), startIndex = 1)
                            lock = Wallpapers.setAsLockScreen(context, bmp)
                        }
                        prefs(context).edit()
                            .putLong("putDownLast", now.time)
                            .putBoolean("putDownSaved", saved > 0)
                            .putBoolean("putDownLock", lock)
                            .apply()
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
        }
        registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF))
        receiver = r
    }

    fun stopPutDownTest() {
        receiver?.let { unregisterReceiver(it) }
        receiver = null
    }

    companion object {
        fun prefs(context: Context) = context.getSharedPreferences("e-reader-stats", Context.MODE_PRIVATE)
        fun isPutDownTestOn(context: Context) = prefs(context).getBoolean("putDownTest", false)
    }
}
