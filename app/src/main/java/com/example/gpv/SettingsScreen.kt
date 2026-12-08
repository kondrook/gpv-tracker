package com.example.gpv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    availableQueues: List<String>,
    settings: AppSettings,
    onSettingsChanged: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE) }
    var showCustomColors by rememberSaveable { mutableStateOf(value = false) }

    val isSystemDark = isSystemInDarkTheme()
    val isDarkEffective = when (settings.themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemDark
    }

    if (showCustomColors) {
        CustomColorsScreen(
            initialColors = settings.customColors,
            isDarkTheme = isDarkEffective,
            onSave = { newCustom ->
                val updated = settings.copy(
                    paletteId = "custom",
                    customColors = newCustom,
                )
                saveAppSettings(context, updated)
                onSettingsChanged(updated)
                GpvWidgetProvider.updateAllWidgets(context)
                showCustomColors = false
            },
        ) { showCustomColors = false }
        return
    }

    var pendingToggleAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingToggleAction?.invoke()
        }
        pendingToggleAction = null
    }

    fun requestNotificationPermissionIfNeeded(onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val status = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            )
            if (status == PackageManager.PERMISSION_GRANTED) {
                onGranted()
            } else {
                pendingToggleAction = onGranted
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            onGranted()
        }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Налаштування",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 1. Очередь
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Моя черга",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Використовується для головного екрана, сповіщень та віджета",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (availableQueues.isEmpty()) {
                    Text(
                        text = "Список черг з'явиться після завантаження графіка",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableQueues.forEach { queue ->
                            FilterChip(
                                selected = queue == settings.selectedQueue,
                                onClick = {
                                    prefs.edit { putString(PrefsKeys.SELECTED_QUEUE, queue) }
                                    val updated = settings.copy(selectedQueue = queue)
                                    onSettingsChanged(updated)
                                    GpvWidgetProvider.updateAllWidgets(context)
                                    GpvSyncWorker.updateOngoingNotificationStatus(
                                        context,
                                        updated,
                                        loadCachedDays(File(context.filesDir, "last_gpv.html"))
                                    )
                                },
                                label = { Text(queue) }
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            // 2. Тема и цветовая гамма графика
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Тема та кольори",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Режим оформлення та кольорова гама інтервалів",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val themeOptions = listOf(
                    "system" to "Авто",
                    "light" to "Світла",
                    "dark" to "Темна"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    themeOptions.forEach { option ->
                        val mode = option.first
                        val label = option.second
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = {
                                prefs.edit { putString(PrefsKeys.THEME_MODE, mode) }
                                val updated = if (!hasSavedCustomColors(prefs)) {
                                    val nextDark = when (mode) {
                                        "dark" -> true
                                        "light" -> false
                                        else -> isSystemDark
                                    }
                                    settings.copy(
                                        themeMode = mode,
                                        customColors = defaultCalmCustomColors(nextDark)
                                    )
                                } else {
                                    settings.copy(themeMode = mode)
                                }
                                onSettingsChanged(updated)
                                GpvWidgetProvider.updateAllWidgets(context)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                val palettes = listOf(
                    "calm" to "Спокійна",
                    "classic" to "Класична",
                    "contrast" to "Контрастна",
                    "custom" to "Свої кольори"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    palettes.forEach { (id, label) ->
                        FilterChip(
                            selected = settings.paletteId == id,
                            onClick = {
                                prefs.edit { putString(PrefsKeys.PALETTE_ID, id) }
                                onSettingsChanged(settings.copy(paletteId = id))
                                GpvWidgetProvider.updateAllWidgets(context)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showCustomColors = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Налаштувати свої кольори...")
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Фон віджета на робочому столі",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                val widgetBgOptions = listOf(
                    "semi" to "Напівпрозорий (80%)",
                    "dark" to "Темний",
                    "transparent" to "Легкий (25%)",
                    "light" to "Світлий"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    widgetBgOptions.forEach { (style, label) ->
                        FilterChip(
                            selected = settings.widgetBgStyle == style,
                            onClick = {
                                prefs.edit { putString(PrefsKeys.WIDGET_BG_STYLE, style) }
                                onSettingsChanged(settings.copy(widgetBgStyle = style))
                                GpvWidgetProvider.updateAllWidgets(context)
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            HorizontalDivider()

            // 3. Период фонового обновления
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Фонове оновлення",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Як часто оновлювати кеш і віджет у фоні",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val intervals = listOf(
                    0 to "Вимкнено",
                    30 to "30 хв",
                    60 to "1 год",
                    120 to "2 год"
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    intervals.forEach { (minutes, label) ->
                        FilterChip(
                            selected = settings.syncIntervalMinutes == minutes,
                            onClick = {
                                prefs.edit { putInt(PrefsKeys.SYNC_INTERVAL_MINUTES, minutes) }
                                onSettingsChanged(settings.copy(syncIntervalMinutes = minutes))
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }

            HorizontalDivider()

            // 4. Уведомления
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Сповіщення",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = "Попереджати про відключення",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Надсилати сповіщення перед початком знеструмлення",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.notifyBeforeOutage,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                prefs.edit { putBoolean(PrefsKeys.NOTIFY_BEFORE_OUTAGE, false) }
                                onSettingsChanged(settings.copy(notifyBeforeOutage = false))
                            } else {
                                requestNotificationPermissionIfNeeded {
                                    prefs.edit { putBoolean(PrefsKeys.NOTIFY_BEFORE_OUTAGE, true) }
                                    onSettingsChanged(settings.copy(notifyBeforeOutage = true))
                                }
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = "Попереджати про включення",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Надсилати сповіщення перед відновленням світла",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.notifyBeforePowerOn,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                prefs.edit { putBoolean(PrefsKeys.NOTIFY_BEFORE_POWER_ON, false) }
                                onSettingsChanged(settings.copy(notifyBeforePowerOn = false))
                            } else {
                                requestNotificationPermissionIfNeeded {
                                    prefs.edit { putBoolean(PrefsKeys.NOTIFY_BEFORE_POWER_ON, true) }
                                    onSettingsChanged(settings.copy(notifyBeforePowerOn = true))
                                }
                            }
                        }
                    )
                }

                if (settings.notifyBeforeOutage || settings.notifyBeforePowerOn) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "За скільки хвилин попереджати",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        val leadOptions = listOf(15, 30, 45, 60)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            leadOptions.forEach { mins ->
                                FilterChip(
                                    selected = settings.notifyLeadMinutes == mins,
                                    onClick = {
                                        prefs.edit { putInt(PrefsKeys.NOTIFY_LEAD_MINUTES, mins) }
                                        onSettingsChanged(settings.copy(notifyLeadMinutes = mins))
                                    },
                                    label = { Text("$mins хв") }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = "Сповіщати про зміну графіка",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Якщо інтервали для вашої черги оновилися на сайті",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.notifyScheduleChange,
                        onCheckedChange = { enable ->
                            if (!enable) {
                                prefs.edit { putBoolean(PrefsKeys.NOTIFY_SCHEDULE_CHANGE, false) }
                                onSettingsChanged(settings.copy(notifyScheduleChange = false))
                            } else {
                                requestNotificationPermissionIfNeeded {
                                    prefs.edit { putBoolean(PrefsKeys.NOTIFY_SCHEDULE_CHANGE, true) }
                                    onSettingsChanged(settings.copy(notifyScheduleChange = true))
                                }
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = "Липке сповіщення",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Постійний статус світла та час до зміни у шторці",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.notifyOngoing,
                        onCheckedChange = { enable ->
                            val cachedDays = loadCachedDays(File(context.filesDir, "last_gpv.html"))
                            if (!enable) {
                                prefs.edit { putBoolean(PrefsKeys.NOTIFY_ONGOING, false) }
                                val updated = settings.copy(notifyOngoing = false)
                                onSettingsChanged(updated)
                                GpvSyncWorker.updateOngoingNotificationStatus(context, updated, cachedDays)
                            } else {
                                requestNotificationPermissionIfNeeded {
                                    prefs.edit { putBoolean(PrefsKeys.NOTIFY_ONGOING, true) }
                                    val updated = settings.copy(notifyOngoing = true)
                                    onSettingsChanged(updated)
                                    GpvSyncWorker.updateOngoingNotificationStatus(context, updated, cachedDays)
                                }
                            }
                        }
                    )
                }
            }

            HorizontalDivider()

            // 5. Про програму
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Про програму",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Графік Полтаваобленерго (ГПВ)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Версія ${getCurrentVersionName(context)} (${getCurrentVersionCode(context)})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Моніторинг та зручне відображення графіків почасових відключень світла у Полтавській області.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}