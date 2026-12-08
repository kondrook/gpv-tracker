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
import android.graphics.RectF
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import java.io.File
import java.time.LocalTime
import java.util.Locale

class GpvWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, GpvWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                for (id in ids) {
                    updateAppWidget(context, manager, id)
                }
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_gpv)
            val prefs = context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
            val systemDark = (context.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

            val settings = loadAppSettings(prefs, defaultDark = systemDark)
            val isDark = when (settings.themeMode) {
                "dark" -> true
                "light" -> false
                else -> systemDark
            }
            val palette = resolveSchedulePalette(
                paletteId = settings.paletteId,
                darkTheme = isDark,
                customColors = settings.customColors
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

            val selectedQueue = settings.selectedQueue
            val cacheFile = File(context.filesDir, "last_gpv.html")

            val (containerBg, titleColor, statusColor) = when (settings.widgetBgStyle) {
                "dark" -> intArrayOf(0xFF1E293B.toInt(), 0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt())
                "transparent" -> intArrayOf(0x40000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFE2E8F0.toInt())
                "light" -> intArrayOf(0xFFF8FAFC.toInt(), 0xFF0F172A.toInt(), 0xFF334155.toInt())
                else -> intArrayOf(0xCC1E293B.toInt(), 0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt()) // "semi"
            }.let { colors -> Triple(colors[0], colors[1], colors[2]) }

            views.setInt(R.id.widget_root, "setBackgroundColor", containerBg)
            views.setTextColor(R.id.widget_title, titleColor)
            views.setTextColor(R.id.widget_status, statusColor)

            if (selectedQueue.isNullOrBlank()) {
                views.setTextViewText(R.id.widget_title, "ГПВ • Чергу не обрано")
                views.setTextViewText(R.id.widget_status, "Відкрийте додаток та оберіть чергу")
                views.setImageViewBitmap(
                    R.id.widget_grid_image,
                    render24HourGridBitmap(emptyList(), -1, palette)
                )
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            val days = loadCachedDays(cacheFile)
            val today = days.firstOrNull()

            if (today == null) {
                views.setTextViewText(R.id.widget_title, "Черга $selectedQueue")
                views.setTextViewText(R.id.widget_status, "Немає збереженого графіка")
                views.setImageViewBitmap(
                    R.id.widget_grid_image,
                    render24HourGridBitmap(emptyList(), -1, palette)
                )
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            val todayOutages = today.queues[selectedQueue].orEmpty()
            val tomorrowOutages = days.getOrNull(1)?.queues?.get(selectedQueue)

            val dayTimeline = buildDayTimeline(todayOutages)
            val extendedTimeline = buildExtendedTimeline(todayOutages, tomorrowOutages)

            val now = LocalTime.now()
            val nowMinutes = (now.hour * 60) + now.minute
            val currentSlot = extendedTimeline.firstOrNull { (startMinutes, endMinutes) ->
                (nowMinutes in startMinutes until endMinutes)
            }

            views.setTextViewText(
                R.id.widget_title,
                "Черга $selectedQueue • ${today.dateTitle}"
            )

            val statusText = if (currentSlot != null) {
                val remaining = (currentSlot.endMinutes - nowMinutes).coerceAtLeast(0)
                val durationText = formatDuration(remaining)
                val endTimeText = formatExtendedEndTime(currentSlot.endMinutes)
                if (currentSlot.hasPower) {
                    "Світло ще $durationText (до $endTimeText)"
                } else {
                    "Без світла ще $durationText (до $endTimeText)"
                }
            } else {
                "Графік оновлено"
            }

            views.setTextViewText(R.id.widget_status, statusText)
            views.setImageViewBitmap(
                R.id.widget_grid_image,
                render24HourGridBitmap(dayTimeline, nowMinutes, palette)
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun render24HourGridBitmap(
            timeline: List<TimelineSlot>,
            nowMinutes: Int,
            palette: SchedulePalette
        ): Bitmap {
            val width = 720
            val height = 148
            val bitmap = createBitmap(width, height)
            val canvas = Canvas(bitmap)

            val cols = 12
            val rows = 2
            val gap = 6f
            val cellWidth = (width - gap * (cols - 1)) / cols
            val cellHeight = (height - gap * (rows - 1)) / rows
            val radius = 10f

            val currentHour = if (nowMinutes in 0 until 1440) nowMinutes / 60 else -1

            val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4f
                color = palette.nowBorder.toArgb()
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.CENTER
                textSize = 24f
                isFakeBoldText = true
            }

            for (hour in 0 until 24) {
                val row = hour / cols
                val col = hour % cols

                val left = col * (cellWidth + gap)
                val top = row * (cellHeight + gap)
                val right = left + cellWidth
                val bottom = top + cellHeight
                val midX = (left + right) / 2f

                val hourStart = hour * 60
                val midPoint = hourStart + 30
                val hourEnd = hourStart + 60

                val firstHalfOutage = isHalfOutage(timeline, hourStart, midPoint)
                val secondHalfOutage = isHalfOutage(timeline, midPoint, hourEnd)
                val firstHalfSwitching = isHalfSwitching(timeline, hourStart, midPoint)
                val secondHalfSwitching = isHalfSwitching(timeline, midPoint, hourEnd)

                val leftColor = when {
                    firstHalfOutage -> palette.powerOffBg
                    firstHalfSwitching -> palette.switchingBg
                    else -> palette.powerOnBg
                }
                val rightColor = when {
                    secondHalfOutage -> palette.powerOffBg
                    secondHalfSwitching -> palette.switchingBg
                    else -> palette.powerOnBg
                }

                val textColor = when {
                    firstHalfOutage && secondHalfOutage -> palette.powerOffText
                    !firstHalfOutage && !secondHalfOutage && firstHalfSwitching && secondHalfSwitching -> palette.switchingText
                    !firstHalfOutage && !secondHalfOutage && !firstHalfSwitching && !secondHalfSwitching -> palette.powerOnText
                    else -> palette.mixedHalfText
                }

                val isPastHour = nowMinutes >= 0 && (hour + 1) * 60 <= nowMinutes
                val alphaInt = if (isPastHour) (0.42f * 255).toInt() else 255

                val cellRect = RectF(left, top, right, bottom)
                val clipPath = android.graphics.Path().apply {
                    addRoundRect(cellRect, radius, radius, android.graphics.Path.Direction.CW)
                }
                canvas.withSave {
                    clipPath(clipPath)

                    cellPaint.color = leftColor.toArgb()
                    cellPaint.alpha = alphaInt
                    drawRect(left, top, midX, bottom, cellPaint)

                    cellPaint.color = rightColor.toArgb()
                    cellPaint.alpha = alphaInt
                    drawRect(midX, top, right, bottom, cellPaint)
                }

                if (hour == currentHour) {
                    val inset = 2f
                    canvas.drawRoundRect(
                        RectF(left + inset, top + inset, right - inset, bottom - inset),
                        radius,
                        radius,
                        borderPaint
                    )
                }

                textPaint.color = textColor.toArgb()
                textPaint.alpha = alphaInt
                val textY = top + cellHeight / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(String.format(Locale.US, "%02d", hour), midX, textY, textPaint)
            }

            return bitmap
        }
    }
}