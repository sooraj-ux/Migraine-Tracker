package com.soorajux.migrainelog.reminder

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.soorajux.migrainelog.MainActivity
import com.soorajux.migrainelog.R
import com.soorajux.migrainelog.data.LogDatabase
import com.soorajux.migrainelog.data.Settings
import com.soorajux.migrainelog.logic.checkInDay
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** How long to wait from `now` until the next time the clock shows `minutes` after midnight. */
fun waitUntil(now: ZonedDateTime, minutes: Int): Duration {
    val today = now.toLocalDate().atStartOfDay(now.zone).withHour(minutes / 60).withMinute(minutes % 60)
    val next = if (today.isAfter(now)) today else today.plusDays(1)
    return Duration.between(now, next)
}

object Reminder {
    private const val NAME = "evening-reminder"

    /** Android may deliver this a few minutes late to save battery. That is fine here. */
    fun schedule(context: Context, minutes: Int, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        val wait = waitUntil(ZonedDateTime.now(), minutes)
        val job = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, job)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}

/** Runs once an evening: a quiet nudge if today has no check-in, then books the next evening. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = Settings(applicationContext)
        if (!settings.reminderOn) return Result.success()
        val day = checkInDay(System.currentTimeMillis(), ZoneId.systemDefault()).toString()
        if (LogDatabase.get(applicationContext).dao().countCheckIns(day) == 0) notifyQuietly()
        Reminder.schedule(applicationContext, settings.reminderMinutes, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private fun notifyQuietly() {
        val c = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("evening", "Evening reminder", NotificationManager.IMPORTANCE_LOW)) // no sound
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        // The text says nothing about health, because it can show on a locked screen.
        manager.notify(1, NotificationCompat.Builder(c, "evening").setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Evening check-in").setContentText("It takes less than a minute.")
            .setContentIntent(open).setAutoCancel(true).build())
    }
}
