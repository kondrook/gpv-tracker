package com.example.gpv

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object GpvScheduler {
    private const val UNIQUE_WORK_NAME = "gpv_background_sync"
    const val CHANNEL_ID = "gpv_outage_alerts"

    fun syncSchedule(context: Context, intervalMinutes: Int) {
        val workManager = WorkManager.getInstance(context)
        if (intervalMinutes <= 0) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<GpvSyncWorker>(
            intervalMinutes.toLong(),
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

class GpvSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
        val settings = loadAppSettings(prefs)
        val queue = settings.selectedQueue ?: return Result.success()

        val cacheFile = File(applicationContext.filesDir, "last_gpv.html")
        val previousHtml = if (cacheFile.exists()) cacheFile.readText() else null

        val freshHtml = try {
            withContext(Dispatchers.IO) { fetchHtml(GPV_SCHEDULE_URL) }
        } catch (_: Exception) {
            return Result.retry()
        }

        val parsed = withContext(Dispatchers.Default) { parseHtml(freshHtml) }
        if (parsed.isEmpty()) return Result.retry()

        withContext(Dispatchers.IO) {
            cacheFile.writeText(freshHtml)
        }
        GpvWidgetProvider.updateAllWidgets(applicationContext)

        val today = parsed.first()
        val newIntervals = today.queues[queue].orEmpty()
        val serializedIntervals = newIntervals.joinToString(",")

        // 1. Уведомление об изменении графика
        val previousSnapshot = prefs.getString("last_schedule_snapshot", null)
        val snapshotKey = "${today.dateTitle}|$queue|$serializedIntervals"
        if (
            previousHtml != null &&
            previousSnapshot != null &&
            previousSnapshot != snapshotKey &&
            settings.notifyScheduleChange
        ) {
            val text = if (newIntervals.isEmpty()) {
                "Для черги $queue (${today.dateTitle}) відключень не заплановано"
            } else {
                "Черга $queue (${today.dateTitle}): ${newIntervals.joinToString(", ")}"
            }
            sendNotification(
                notificationId = 1001,
                title = "Графік оновлено",
                body = text
            )
        }
        prefs.edit { putString("last_schedule_snapshot", snapshotKey) }

        // 2. Предупреждение за N минут до отключения
        if (settings.notifyBeforeOutage) {
            val now = LocalTime.now()
            val nowMinutes = now.hour * 60 + now.minute
            val timeline = withContext(Dispatchers.Default) { buildDayTimeline(newIntervals) }

            val upcomingOutage = timeline.firstOrNull { slot ->
                !slot.hasPower &&
                        slot.startMinutes > nowMinutes &&
                        (slot.startMinutes - nowMinutes) <= settings.notifyLeadMinutes
            }

            if (upcomingOutage != null) {
                val minutesLeft = upcomingOutage.startMinutes - nowMinutes
                val outageKey = "${today.dateTitle}|$queue|${upcomingOutage.rangeText}"
                val lastNotifiedKey = prefs.getString("last_notified_outage_key", null)

                if (lastNotifiedKey != outageKey) {
                    val startText = formatMinutes(upcomingOutage.startMinutes)
                    sendNotification(
                        notificationId = 1002,
                        title = "Скоро відключення — черга $queue",
                        body = "Без світла з $startText (через ${formatDuration(minutesLeft)}), інтервал ${upcomingOutage.rangeText}"
                    )
                    prefs.edit { putString("last_notified_outage_key", outageKey) }
                }
            }
        }

        return Result.success()
    }

    private fun sendNotification(notificationId: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        createNotificationChannelIfNeeded()

        val openAppIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(applicationContext, GpvScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(notificationId, notification)
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                GpvScheduler.CHANNEL_ID,
                "Сповіщення про графік",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Попередження про відключення та оновлення графіка"
            }
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }
}