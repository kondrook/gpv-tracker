package com.example.gpv

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.time.LocalTime
import java.util.Locale

private data class WidgetThemeColors(
    val cardBg: Int,
    val primaryText: Int,
    val secondaryText: Int,
    val powerOnBg: Int,
    val powerOnText: Int,
    val powerOffBg: Int,
    val powerOffText: Int,
    val switchingBg: Int,
    val switchingText: Int,
    val mixedHalfText: Int,
    val nowBorder: Int
)

private fun isWidgetDarkTheme(context: Context, themeMode: String): Boolean {
    return when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMask == Configuration.UI_MODE_NIGHT_YES
        }
    }
}

private fun resolveWidgetColors(paletteId: String, dark: Boolean): WidgetThemeColors {
    val cardBg = if (dark) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt()
    val primaryText = if (dark) 0xFFF1F5F9.toInt() else 0xFF0F172A.toInt()
    val secondaryText = if (dark) 0xFF94A3B8.toInt() else 0xFF475569.toInt()

    return when (paletteId) {
        "contrast" -> if (dark) {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFF14532D.toInt(),
                powerOnText = 0xFFDCFCE7.toInt(),
                powerOffBg = 0xFF7F1D1D.toInt(),
                powerOffText = 0xFFFEE2E2.toInt(),
                switchingBg = 0xFF713F12.toInt(),
                switchingText = 0xFFFEF08A.toInt(),
                mixedHalfText = 0xFFF8FAFC.toInt(),
                nowBorder = 0xFF60A5FA.toInt()
            )
        } else {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFFBBF7D0.toInt(),
                powerOnText = 0xFF052E16.toInt(),
                powerOffBg = 0xFFFECACA.toInt(),
                powerOffText = 0xFF450A0A.toInt(),
                switchingBg = 0xFFFDE68A.toInt(),
                switchingText = 0xFF451A03.toInt(),
                mixedHalfText = 0xFF0F172A.toInt(),
                nowBorder = 0xFF1D4ED8.toInt()
            )
        }

        "calm" -> if (dark) {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFF1E3A34.toInt(),
                powerOnText = 0xFFD1FAE5.toInt(),
                powerOffBg = 0xFF3B2428.toInt(),
                powerOffText = 0xFFFCE7F3.toInt(),
                switchingBg = 0xFF3F351D.toInt(),
                switchingText = 0xFFFEF3C7.toInt(),
                mixedHalfText = 0xFFE2E8F0.toInt(),
                nowBorder = 0xFF93C5FD.toInt()
            )
        } else {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFFE6F4EA.toInt(),
                powerOnText = 0xFF1E4620.toInt(),
                powerOffBg = 0xFFF9ECEC.toInt(),
                powerOffText = 0xFF5C2B29.toInt(),
                switchingBg = 0xFFFEF9E7.toInt(),
                switchingText = 0xFF5C4719.toInt(),
                mixedHalfText = 0xFF1E293B.toInt(),
                nowBorder = 0xFF3B82F6.toInt()
            )
        }

        else -> if (dark) {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFF1B4332.toInt(),
                powerOnText = 0xFFD8F3DC.toInt(),
                powerOffBg = 0xFF5A1818.toInt(),
                powerOffText = 0xFFFFE5E5.toInt(),
                switchingBg = 0xFF4A3B12.toInt(),
                switchingText = 0xFFFEF08A.toInt(),
                mixedHalfText = 0xFFF1F5F9.toInt(),
                nowBorder = 0xFF60A5FA.toInt()
            )
        } else {
            WidgetThemeColors(
                cardBg = cardBg,
                primaryText = primaryText,
                secondaryText = secondaryText,
                powerOnBg = 0xFFDDF3E4.toInt(),
                powerOnText = 0xFF14532D.toInt(),
                powerOffBg = 0xFFFCE8E8.toInt(),
                powerOffText = 0xFF7F1D1D.toInt(),
                switchingBg = 0xFFFEF3C7.toInt(),
                switchingText = 0xFF78350F.toInt(),
                mixedHalfText = 0xFF1E293B.toInt(),
                nowBorder = 0xFF0026FF.toInt()
            )
        }
    }
}

class GpvWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            updateSingleWidget(context, appWidgetManager, widgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            val request = OneTimeWorkRequestBuilder<GpvSyncWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "gpv_manual_widget_refresh",
                ExistingWorkPolicy.REPLACE,
                request
            )
            updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.example.gpv.action.REFRESH_WIDGET"

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, GpvWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                ids.forEach { id -> updateSingleWidget(context, manager, id) }
            }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val prefs = context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
            val settings = loadAppSettings(prefs)
            val dark = isWidgetDarkTheme(context, settings.themeMode)
            val colors = resolveWidgetColors(settings.paletteId, dark)

            val views = RemoteViews(context.packageName, R.layout.widget_gpv)
            views.setInt(R.id.widget_root, "setBackgroundColor", colors.cardBg)
            views.setTextColor(R.id.widget_title, colors.primaryText)
            views.setTextColor(R.id.widget_status, colors.secondaryText)

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                appWidgetId,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            val refreshIntent = Intent(context, GpvWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                appWidgetId + 10000,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)

            val cacheFile = File(context.filesDir, "last_gpv.html")
            val days = if (cacheFile.exists()) parseHtml(cacheFile.readText()) else emptyList()
            val queue = settings.selectedQueue

            if (days.isEmpty() || queue.isNullOrBlank()) {
                views.setTextViewText(R.id.widget_title, "Графік")
                views.setTextViewText(
                    R.id.widget_status,
                    if (queue.isNullOrBlank()) "Оберіть чергу у додатку" else "Немає даних у кеші"
                )
                views.removeAllViews(R.id.widget_hours_container)
                manager.updateAppWidget(appWidgetId, views)
                return
            }

            val today = days.first()
            val intervals = today.queues[queue].orEmpty()
            val timeline = buildDayTimeline(intervals)
            val now = LocalTime.now()
            val nowMinutes = now.hour * 60 + now.minute
            val currentSlot = timeline.firstOrNull { slot ->
                nowMinutes in slot.startMinutes until slot.endMinutes
            }

            views.setTextViewText(R.id.widget_title, "Черга $queue • ${today.dateTitle}")

            if (currentSlot != null) {
                val remaining = (currentSlot.endMinutes - nowMinutes).coerceAtLeast(0)
                val endText = formatMinutes(currentSlot.endMinutes)
                val statusText = if (currentSlot.hasPower) {
                    "Світло ще ${formatDuration(remaining)} (до $endText)"
                } else {
                    "Без світла ще ${formatDuration(remaining)} (до $endText)"
                }
                views.setTextViewText(R.id.widget_status, statusText)
                views.setTextColor(
                    R.id.widget_status,
                    if (currentSlot.hasPower) colors.powerOnText else colors.powerOffText
                )
            } else {
                views.setTextViewText(
                    R.id.widget_status,
                    "Інтервали: ${intervals.joinToString(", ").ifEmpty { "без відключень" }}"
                )
                views.setTextColor(R.id.widget_status, colors.secondaryText)
            }

            views.removeAllViews(R.id.widget_hours_container)
            val gridBitmap = renderHourGridBitmap(
                context = context,
                timeline = timeline,
                nowMinutes = nowMinutes,
                colors = colors
            )
            val gridView = RemoteViews(context.packageName, R.layout.widget_hour_grid_image)
            gridView.setImageViewBitmap(R.id.widget_grid_bitmap, gridBitmap)
            views.addView(R.id.widget_hours_container, gridView)

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun renderHourGridBitmap(
            context: Context,
            timeline: List<TimelineSlot>,
            nowMinutes: Int,
            colors: WidgetThemeColors
        ): Bitmap {
            val widthPx = dpToPx(context, 320f).coerceAtLeast(240)
            val heightPx = dpToPx(context, 62f).coerceAtLeast(48)
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val gap = dpToPx(context, 3f).toFloat()
            val rowGap = dpToPx(context, 4f).toFloat()
            val rows = 2
            val cols = 12
            val cellWidth = (widthPx - gap * (cols - 1)) / cols
            val cellHeight = (heightPx - rowGap * (rows - 1)) / rows
            val radius = dpToPx(context, 5f).toFloat()

            val currentHour = if (nowMinutes in 0 until 1440) nowMinutes / 60 else -1

            val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dpToPx(context, 2f).toFloat()
                color = colors.nowBorder
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = spToPx(context, 10f)
            }

            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    val hour = row * cols + col
                    val left = col * (cellWidth + gap)
                    val top = row * (cellHeight + rowGap)
                    val right = left + cellWidth
                    val bottom = top + cellHeight

                    val hourStart = hour * 60
                    val midPoint = hourStart + 30
                    val hourEnd = hourStart + 60

                    val firstHalfOutage = isHalfOutage(timeline, hourStart, midPoint)
                    val secondHalfOutage = isHalfOutage(timeline, midPoint, hourEnd)
                    val firstHalfSwitching = isHalfSwitching(timeline, hourStart, midPoint)
                    val secondHalfSwitching = isHalfSwitching(timeline, midPoint, hourEnd)

                    val isPastHour = nowMinutes in 0 until 1440 && (hour + 1) * 60 <= nowMinutes
                    val alphaInt = if (isPastHour) 108 else 255

                    leftPaint.color = ColorUtils.setAlphaComponent(
                        when {
                            firstHalfOutage -> colors.powerOffBg
                            firstHalfSwitching -> colors.switchingBg
                            else -> colors.powerOnBg
                        },
                        alphaInt
                    )
                    rightPaint.color = ColorUtils.setAlphaComponent(
                        when {
                            secondHalfOutage -> colors.powerOffBg
                            secondHalfSwitching -> colors.switchingBg
                            else -> colors.powerOnBg
                        },
                        alphaInt
                    )

                    canvas.save()
                    val clipPath = Path().apply {
                        addRoundRect(RectF(left, top, right, bottom), radius, radius, Path.Direction.CW)
                    }
                    canvas.clipPath(clipPath)
                    canvas.drawRect(left, top, (left + right) / 2f, bottom, leftPaint)
                    canvas.drawRect((left + right) / 2f, top, right, bottom, rightPaint)
                    canvas.restore()

                    if (hour == currentHour) {
                        val inset = borderPaint.strokeWidth / 2f
                        canvas.drawRoundRect(
                            RectF(left + inset, top + inset, right - inset, bottom - inset),
                            radius,
                            radius,
                            borderPaint
                        )
                    }

                    textPaint.color = ColorUtils.setAlphaComponent(
                        when {
                            firstHalfOutage && secondHalfOutage -> colors.powerOffText
                            !firstHalfOutage && !secondHalfOutage && firstHalfSwitching && secondHalfSwitching -> colors.switchingText
                            !firstHalfOutage && !secondHalfOutage && !firstHalfSwitching && !secondHalfSwitching -> colors.powerOnText
                            else -> colors.mixedHalfText
                        },
                        alphaInt
                    )
                    textPaint.typeface = if (hour == currentHour) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

                    val textY = top + cellHeight / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                    canvas.drawText(
                        String.format(Locale.US, "%02d", hour),
                        (left + right) / 2f,
                        textY,
                        textPaint
                    )
                }
            }

            return bitmap
        }

        private fun dpToPx(context: Context, dp: Float): Int {
            return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp,
                context.resources.displayMetrics
            ).toInt()
        }

        private fun spToPx(context: Context, sp: Float): Float {
            return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                sp,
                context.resources.displayMetrics
            )
        }
    }
}