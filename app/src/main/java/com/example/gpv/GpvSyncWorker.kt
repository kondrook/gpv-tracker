package com.example.gpv

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
        val systemDark = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val settings = loadAppSettings(prefs, defaultDark = systemDark)

        val cacheFile = File(context.filesDir, "last_gpv.html")
        val previousDays = loadCachedDays(cacheFile)

        val (days, fromCache) = loadScheduleDaysWithCache(url = GPV_SCHEDULE_URL, cacheFile = cacheFile)
        val selectedQueue = settings.selectedQueue
        val today = days.firstOrNull()

        if ((today != null) && !selectedQueue.isNullOrBlank()) {
            val todayOutages = today.queues[selectedQueue].orEmpty()
            val tomorrowOutages = days.getOrNull(1)?.queues?.get(selectedQueue)
            val previousSameDay = previousDays.firstOrNull { it.dateTitle == today.dateTitle }

            if (
                settings.notifyScheduleChange &&
                !fromCache &&
                previousSameDay != null
            ) {
                val previousTodayOutages = previousSameDay.queues[selectedQueue].orEmpty()
                if (previousTodayOutages != todayOutages) {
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
        text: String,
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
        const val ONGOING_CHANNEL_ID = "gpv_ongoing_channel"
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

            val queues = days.first().queues
            val todayOutages = queues[queue].orEmpty()
            val tomorrowOutages = days.getOrNull(1)?.queues?.get(queue)

            val dayTimeline = buildDayTimeline(todayOutages)
            val extendedTimeline = buildExtendedTimeline(todayOutages, tomorrowOutages)
            val now = LocalTime.now()
            val nowMinutes = (now.hour * 60) + now.minute

            val dayCurrentSlot = dayTimeline.firstOrNull { nowMinutes in it.startMinutes until it.endMinutes }
            val extendedCurrentSlot = extendedTimeline.firstOrNull { nowMinutes in it.startMinutes until it.endMinutes }
            val hasPowerNow = extendedCurrentSlot?.hasPower ?: dayCurrentSlot?.hasPower ?: true
            val nextSlot = extendedTimeline.firstOrNull { it.startMinutes > nowMinutes && it.hasPower != hasPowerNow }

            val statusText = if (hasPowerNow) "Світло є" else "Світла нема"
            val title = "Черга $queue • $statusText"

            val detailsText = buildString {
                if (dayCurrentSlot != null) {
                    append("Зараз (${dayCurrentSlot.rangeText}): ")
                    append(if (dayCurrentSlot.hasPower) "Світло" else "Без світла")
                }
                if (nextSlot != null) {
                    val minutesLeft = nextSlot.startMinutes - nowMinutes
                    val action = if (nextSlot.hasPower) "Ввімкнення" else "Вимкнення"
                    val startLabel = formatExtendedEndTime(nextSlot.startMinutes)
                    append(" | $action о $startLabel (через ${formatDuration(minutesLeft)})")
                }
            }

            val isSystemDark = (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val collapsedColor = if (hasPowerNow) {
                if (isSystemDark) 0xFF4ADE80.toInt() else 0xFF15803D.toInt()
            } else {
                if (isSystemDark) 0xFFF87171.toInt() else 0xFFDC2626.toInt()
            }

            val collapsedRawText = if (nextSlot != null) {
                val minutesLeft = nextSlot.startMinutes - nowMinutes
                val eventLabel = if (nextSlot.hasPower) "До ввімкнення" else "До вимкнення"
                val startLabel = formatExtendedEndTime(nextSlot.startMinutes)
                "$eventLabel: ${formatDuration(minutesLeft)} (о $startLabel)"
            } else {
                if (hasPowerNow) "Відключень не заплановано" else "Без світла до кінця доби"
            }
            val collapsedText = SpannableString(collapsedRawText).apply {
                setSpan(
                    ForegroundColorSpan(collapsedColor),
                    0,
                    length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }

            ensureOngoingNotificationChannel(context)

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, ONGOING_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(title)
                .setContentText(collapsedText)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText(detailsText)
                )
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()

            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_ONGOING, notification)
        }

        fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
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

        private fun ensureOngoingNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(ONGOING_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    ONGOING_CHANNEL_ID,
                    "Поточний статус світла",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Постійне сповіщення з відліком часу до наступної зміни"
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