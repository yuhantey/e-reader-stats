package com.yuhantey.ereaderstats

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Refreshes the sleep-screen picture about once a day, without opening the app.
 * Android decides the exact time; Boox may delay it if the app is frozen or battery-limited.
 */
class WallpaperJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            val ok = try {
                Wallpapers.refresh(this, BooxData.load(this))
            } catch (e: Exception) {
                false
            }
            App.prefs(this).edit().putLong("jobLast", System.currentTimeMillis()).putBoolean("jobLastOk", ok).apply()
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val ID = 4201

        /** Schedules the daily refresh once the person has made a wallpaper and left auto-update on. */
        fun scheduleIfWanted(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (!WallpapersActivity.shouldAutoUpdate(context)) {
                js.cancel(ID)
                return
            }
            if (js.getPendingJob(ID) != null) return
            js.schedule(
                JobInfo.Builder(ID, ComponentName(context, WallpaperJob::class.java))
                    .setPeriodic(24 * 60 * 60 * 1000L, 2 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}
