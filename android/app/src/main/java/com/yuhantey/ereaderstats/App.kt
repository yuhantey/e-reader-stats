package com.yuhantey.ereaderstats

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.util.Date

/**
 * Test for "Put down at 11:42 pm": when the screen turns off, draw a fresh
 * Title Page picture with that time and write it over e-reader-stats.png. Only runs after it is switched on in Wallpapers,
 * and only while Boox keeps the app alive. The result is saved so the data check can show it.
 */
class App : Application() {

    private var receiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        if (isPutDownTestOn(this)) startPutDownTest()
        WallpaperJob.scheduleIfWanted(this)
        // While our process is alive, don't wait for a batched alarm if the
        // reader has just woken up or the calendar rolled over while reading.
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (Wallpapers.isDue(context)) WallpaperJob.scheduleIfWanted(context)
            }
        }, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_DATE_CHANGED) })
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
                        val saved = Wallpapers.refresh(context, snapshot, putDownAt = now)
                        prefs(context).edit()
                            .putLong("putDownLast", now.time)
                            .putBoolean("putDownSaved", saved)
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
