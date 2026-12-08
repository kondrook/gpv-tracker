package com.example.gpv

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils

object PrefsKeys {
    const val PREFS_NAME = "gpv_prefs"
    const val SELECTED_QUEUE = "selected_queue"
    const val SYNC_INTERVAL_MINUTES = "sync_interval_minutes"
    const val NOTIFY_BEFORE_OUTAGE = "notify_before_outage"
    const val NOTIFY_BEFORE_POWER_ON = "notify_before_power_on"
    const val NOTIFY_LEAD_MINUTES = "notify_lead_minutes"
    const val NOTIFY_SCHEDULE_CHANGE = "notify_schedule_change"
    const val NOTIFY_ONGOING = "notify_ongoing"
    const val LAST_NOTIFIED_OUTAGE_KEY = "last_notified_outage_key"
    const val LAST_NOTIFIED_POWER_ON_KEY = "last_notified_power_on_key"
    const val THEME_MODE = "theme_mode"         // "system" | "light" | "dark"
    const val PALETTE_ID = "palette_id"         // "calm" | "classic" | "contrast" | "custom"
    const val WIDGET_BG_STYLE = "widget_bg_style"   // "semi" | "dark" | "transparent" | "light"
    const val CUSTOM_POWER_ON = "custom_power_on"
    const val CUSTOM_POWER_OFF = "custom_power_off"
    const val CUSTOM_SWITCHING = "custom_switching"
    const val CUSTOM_NOW_BORDER = "custom_now_border"
}

data class CustomPaletteColors(
    val powerOnBg: Long,
    val powerOffBg: Long,
    val switchingBg: Long,
    val nowBorder: Long,
)

data class AppSettings(
    val selectedQueue: String? = null,
    val syncIntervalMinutes: Int = 60,
    val notifyBeforeOutage: Boolean = false,
    val notifyBeforePowerOn: Boolean = false,
    val notifyLeadMinutes: Int = 30,
    val notifyScheduleChange: Boolean = false,
    val notifyOngoing: Boolean = false,
    val themeMode: String = "system",
    val paletteId: String = "calm",
    val widgetBgStyle: String = "semi",
    val customColors: CustomPaletteColors = defaultCalmCustomColors(dark = false),
)

fun defaultCalmCustomColors(dark: Boolean): CustomPaletteColors {
    return if (dark) {
        CustomPaletteColors(
            powerOnBg = 0xFF1E3A34L,
            powerOffBg = 0xFF3B2428L,
            switchingBg = 0xFF3F351DL,
            nowBorder = 0xFF93C5FDL
        )
    } else {
        CustomPaletteColors(
            powerOnBg = 0xFFE6F4EAL,
            powerOffBg = 0xFFF9ECECL,
            switchingBg = 0xFFFEF9E7L,
            nowBorder = 0xFF3B82F6L
        )
    }
}

fun hasSavedCustomColors(prefs: SharedPreferences): Boolean {
    return prefs.contains(PrefsKeys.CUSTOM_POWER_ON)
}

fun loadAppSettings(prefs: SharedPreferences, defaultDark: Boolean = false): AppSettings {
    val themeMode = prefs.getString(PrefsKeys.THEME_MODE, "system") ?: "system"
    val effectiveDark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> defaultDark
    }
    val (powerOnBg, powerOffBg, switchingBg, nowBorder) = defaultCalmCustomColors(effectiveDark)
    val custom = CustomPaletteColors(
        powerOnBg = prefs.getLong(PrefsKeys.CUSTOM_POWER_ON, powerOnBg),
        powerOffBg = prefs.getLong(PrefsKeys.CUSTOM_POWER_OFF, powerOffBg),
        switchingBg = prefs.getLong(PrefsKeys.CUSTOM_SWITCHING, switchingBg),
        nowBorder = prefs.getLong(PrefsKeys.CUSTOM_NOW_BORDER, nowBorder),
    )

    return AppSettings(
        selectedQueue = prefs.getString(PrefsKeys.SELECTED_QUEUE, null),
        syncIntervalMinutes = prefs.getInt(PrefsKeys.SYNC_INTERVAL_MINUTES, 60),
        notifyBeforeOutage = prefs.getBoolean(PrefsKeys.NOTIFY_BEFORE_OUTAGE, false),
        notifyBeforePowerOn = prefs.getBoolean(PrefsKeys.NOTIFY_BEFORE_POWER_ON, false),
        notifyLeadMinutes = prefs.getInt(PrefsKeys.NOTIFY_LEAD_MINUTES, 30),
        notifyScheduleChange = prefs.getBoolean(PrefsKeys.NOTIFY_SCHEDULE_CHANGE, false),
        notifyOngoing = prefs.getBoolean(PrefsKeys.NOTIFY_ONGOING, false),
        themeMode = themeMode,
        paletteId = prefs.getString(PrefsKeys.PALETTE_ID, "calm") ?: "calm",
        widgetBgStyle = prefs.getString(PrefsKeys.WIDGET_BG_STYLE, "semi") ?: "semi",
        customColors = custom
    )
}

fun saveAppSettings(context: Context, settings: AppSettings) {
    val prefs = context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit {
        putString(PrefsKeys.SELECTED_QUEUE, settings.selectedQueue)
        putInt(PrefsKeys.SYNC_INTERVAL_MINUTES, settings.syncIntervalMinutes)
        putBoolean(PrefsKeys.NOTIFY_BEFORE_OUTAGE, settings.notifyBeforeOutage)
        putBoolean(PrefsKeys.NOTIFY_BEFORE_POWER_ON, settings.notifyBeforePowerOn)
        putInt(PrefsKeys.NOTIFY_LEAD_MINUTES, settings.notifyLeadMinutes)
        putBoolean(PrefsKeys.NOTIFY_SCHEDULE_CHANGE, settings.notifyScheduleChange)
        putBoolean(PrefsKeys.NOTIFY_ONGOING, settings.notifyOngoing)
        putString(PrefsKeys.THEME_MODE, settings.themeMode)
        putString(PrefsKeys.PALETTE_ID, settings.paletteId)
        putString(PrefsKeys.WIDGET_BG_STYLE, settings.widgetBgStyle)
        putLong(PrefsKeys.CUSTOM_POWER_ON, settings.customColors.powerOnBg)
        putLong(PrefsKeys.CUSTOM_POWER_OFF, settings.customColors.powerOffBg)
        putLong(PrefsKeys.CUSTOM_SWITCHING, settings.customColors.switchingBg)
        putLong(PrefsKeys.CUSTOM_NOW_BORDER, settings.customColors.nowBorder)
    }
}

fun pickContrastingTextColor(
    backgroundArgb: Int,
    darkTheme: Boolean,
    calmStyle: Boolean = true
): Int {
    val luminance = ColorUtils.calculateLuminance(backgroundArgb)
    val lightText = if (calmStyle) 0xFFE2E8F0.toInt() else 0xFFF8FAFC.toInt()
    val darkText = if (calmStyle) 0xFF1E293B.toInt() else 0xFF0F172A.toInt()
    val threshold = if (darkTheme) 0.32 else 0.38
    return if (luminance > threshold) darkText else lightText
}

fun pickMixedHalfTextColor(
    darkTheme: Boolean,
    calmStyle: Boolean = true
): Int {
    return if (darkTheme) {
        if (calmStyle) 0xFFE2E8F0.toInt() else 0xFFF1F5F9.toInt()
    } else {
        if (calmStyle) 0xFF1E293B.toInt() else 0xFF0F172A.toInt()
    }
}

fun Long.toComposeColor(): Color = Color(this)