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
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object GpvScheduler {
    fun syncSchedule(context: Context, intervalMinutes: Int) {
        GpvSyncWorker.syncSchedule(context, intervalMinutes)
    }
}

class GpvSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
        val systemDark = (context.resources.configuration.uiMode and
                android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val settings = loadAppSettings(prefs, defaultDark = systemDark)

        val cacheFile = File(context.filesDir, "last_gpv.html")
        val previousTodayOutages = if (cacheFile.exists()) {
            val prevQueue = settings.selectedQueue
            if (!prevQueue.isNullOrBlank()) {
                parseHtml(cacheFile.readText()).firstOrNull()?.queues?.get(prevQueue).orEmpty()
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val loadResult = loadScheduleDaysWithCache(url = GPV_SCHEDULE_URL, cacheFile = cacheFile)
        val days = loadResult.days
        val selectedQueue = settings.selectedQueue

        if (days.isNotEmpty() && !selectedQueue.isNullOrBlank()) {
            val todayOutages = days.firstOrNull()?.queues?.get(selectedQueue).orEmpty()
            val tomorrowOutages = days.getOrNull(1)?.queues?.get(selectedQueue)

            if (
                settings.notifyScheduleChange &&
                !loadResult.fromCache &&
                previousTodayOutages.isNotEmpty() &&
                previousTodayOutages != todayOutages
            ) {
                showNotification(
                    context = context,
                    notificationId = NOTIFICATION_ID_SCHEDULE_CHANGED,
                    title = "Графік оновлено • Черга $selectedQueue",
                    text = if (todayOutages.isEmpty()) {
                        "Відключень для вашої черги на сьогодні не зазначено"
                    } else {
                        "Нові інтервали відключень: ${todayOutages.joinToString(", ")}"
                    }
                )
            }

            if (settings.notifyBeforeOutage || settings.notifyBeforePowerOn) {
                val extendedTimeline = buildExtendedTimeline(todayOutages, tomorrowOutages)
                val now = LocalTime.now()
                val nowMinutes = now.hour * 60 + now.minute
                val leadMinutes = settings.notifyLeadMinutes.coerceAtLeast(1)

                if (settings.notifyBeforeOutage) {
                    val upcomingOutage = extendedTimeline.firstOrNull { slot ->
                        !slot.hasPower &&
                                slot.startMinutes > nowMinutes &&
                                (slot.startMinutes - nowMinutes) <= leadMinutes
                    }

                    if (upcomingOutage != null) {
                        val minutesUntilOutage = upcomingOutage.startMinutes - nowMinutes
                        val startLabel = formatExtendedEndTime(upcomingOutage.startMinutes)
                        val endLabel = formatExtendedEndTime(upcomingOutage.endMinutes)
                        val lastNotifiedKey = prefs.getString(PrefsKeys.LAST_NOTIFIED_OUTAGE_KEY, null)
                        val currentKey = "${days.first().dateTitle}|$selectedQueue|${upcomingOutage.startMinutes}-${upcomingOutage.endMinutes}"

                        if (lastNotifiedKey != currentKey) {
                            prefs.edit { putString(PrefsKeys.LAST_NOTIFIED_OUTAGE_KEY, currentKey) }
                            showNotification(
                                context = context,
                                notificationId = NOTIFICATION_ID_UPCOMING_OUTAGE,
                                title = "Скоро відключення • Черга $selectedQueue",
                                text = "Через ${formatDuration(minutesUntilOutage)} ($startLabel–$endLabel)"
                            )
                        }
                    }
                }

                if (settings.notifyBeforePowerOn) {
                    val upcomingPowerOn = extendedTimeline.firstOrNull { slot ->
                        slot.hasPower &&
                                slot.startMinutes > nowMinutes &&
                                (slot.startMinutes - nowMinutes) <= leadMinutes
                    }

                    if (upcomingPowerOn != null) {
                        val minutesUntilPowerOn = upcomingPowerOn.startMinutes - nowMinutes
                        val startLabel = formatExtendedEndTime(upcomingPowerOn.startMinutes)
                        val endLabel = formatExtendedEndTime(upcomingPowerOn.endMinutes)
                        val lastNotifiedKey = prefs.getString(PrefsKeys.LAST_NOTIFIED_POWER_ON_KEY, null)
                        val currentKey = "${days.first().dateTitle}|$selectedQueue|on|${upcomingPowerOn.startMinutes}-${upcomingPowerOn.endMinutes}"

                        if (lastNotifiedKey != currentKey) {
                            prefs.edit { putString(PrefsKeys.LAST_NOTIFIED_POWER_ON_KEY, currentKey) }
                            showNotification(
                                context = context,
                                notificationId = NOTIFICATION_ID_UPCOMING_POWER_ON,
                                title = "Скоро ввімкнуть світло • Черга $selectedQueue",
                                text = "Через ${formatDuration(minutesUntilPowerOn)} (з $startLabel до $endLabel)"
                            )
                        }
                    }
                }
            }
        }

        updateOngoingNotificationStatus(context, settings, days)
        GpvWidgetProvider.updateAllWidgets(context)
        return Result.success()
    }

    private fun showNotification(
        context: Context,
        notificationId: Int,
        title: String,
        text: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureNotificationChannel(context)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    companion object {
        const val CHANNEL_ID = "gpv_alerts_channel"
        const val UNIQUE_WORK_NAME = "gpv_background_sync_work"
        private const val NOTIFICATION_ID_UPCOMING_OUTAGE = 1001
        private const val NOTIFICATION_ID_SCHEDULE_CHANGED = 1002
        private const val NOTIFICATION_ID_UPCOMING_POWER_ON = 1003
        const val NOTIFICATION_ID_ONGOING = 1004

        fun updateOngoingNotificationStatus(context: Context, settings: AppSettings, days: List<DaySchedule>) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ONGOING)
                    return
                }
            }

            if (!settings.notifyOngoing) {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ONGOING)
                return
            }

            val queue = settings.selectedQueue ?: days.firstOrNull()?.queues?.keys?.firstOrNull()
            if (queue.isNullOrBlank() || days.isEmpty()) {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_ONGOING)
                return
            }

            val currentDay = days.first()
            val outageIntervals = currentDay.queues[queue].orEmpty()
            val timeline = buildDayTimeline(outageIntervals)
            val nowMinutes = LocalTime.now().hour * 60 + LocalTime.now().minute

            val currentSlot = timeline.firstOrNull { nowMinutes in it.startMinutes until it.endMinutes }
            val nextSlot = timeline.firstOrNull { it.startMinutes > nowMinutes && it.hasPower != (currentSlot?.hasPower ?: true) }

            val statusText = if (currentSlot?.hasPower == true) "Світло є 💡" else "Без світла 🔌"
            val title = "Черга $queue • $statusText"

            val detailsText = buildString {
                if (currentSlot != null) {
                    append("Зараз (${currentSlot.rangeText}): ")
                    append(if (currentSlot.hasPower) "Світло" else "Без світла")
                }
                if (nextSlot != null) {
                    val minutesLeft = nextSlot.startMinutes - nowMinutes
                    val action = if (nextSlot.hasPower) "Ввімкнення" else "Вимкнення"
                    val startLabel = formatExtendedEndTime(nextSlot.startMinutes)
                    append(" | $action о $startLabel (через ${formatDuration(minutesLeft)})")
                }
            }

            ensureNotificationChannel(context)

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(detailsText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detailsText))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_ONGOING, notification)
        }

        fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Сповіщення ГПВ",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Нагадування про відключення світла та оновлення графіка"
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun syncSchedule(context: Context, intervalMinutes: Int) {
            val workManager = WorkManager.getInstance(context)
            if (intervalMinutes <= 0) {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }

            val repeatInterval = intervalMinutes.coerceAtLeast(15).toLong()
            val request = PeriodicWorkRequestBuilder<GpvSyncWorker>(
                repeatInterval,
                TimeUnit.MINUTES
            ).build()

            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}