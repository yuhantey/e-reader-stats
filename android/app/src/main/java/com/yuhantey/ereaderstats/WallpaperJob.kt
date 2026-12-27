package com.yuhantey.ereaderstats

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.time.ZonedDateTime

/** Rebuild the local midnight alarm after a reboot, app update, or clock change. */
class WallpaperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WallpaperJob.scheduleIfWanted(context)
    }
}

/** An alarm checks the calendar. Only reading highlights and saving the PNG need a job. */
class WallpaperJob : JobService() {
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!Wallpapers.isDue(this)) return false
        worker = Thread {
            val ok = try {
                Wallpapers.refreshIfDue(this)
            } catch (e: Exception) {
                false
            }
            if (Thread.currentThread().isInterrupted) return@Thread
            App.prefs(this).edit().putLong("jobLast", System.currentTimeMillis()).putBoolean("jobLastOk", ok).apply()
            jobFinished(params, !ok && Wallpapers.isDue(this))
        }.also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        return Wallpapers.isDue(this)
    }

    companion object {
        private const val ID = 4201

        fun scheduleIfWanted(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val check = PendingIntent.getBroadcast(
                context, ID, Intent(context, WallpaperReceiver::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            if (!Wallpapers.autoEnabled(context)) {
                alarms.cancel(check)
                js.cancel(ID)
                return
            }

            // RTC is deliberately non-waking. A sleeping reader can catch up when
            // it wakes. Recalculate each day instead of adding 24 hours.
            val now = ZonedDateTime.now()
            alarms.set(AlarmManager.RTC, WallpaperDay.nextMidnight(now), check)

            val pending = js.getPendingJob(ID)
            // Replace the persisted 24-hour job left by 0.6.0 on upgrade.
            if (pending?.isPeriodic == true) js.cancel(ID)
            else if (pending != null) return

            if (Wallpapers.isDue(context, now)) {
                js.schedule(
                    JobInfo.Builder(ID, ComponentName(context, WallpaperJob::class.java))
                        .setOverrideDeadline(60_000L)
                        .setBackoffCriteria(30 * 60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                        .build()
                )
            }
        }
    }
}
