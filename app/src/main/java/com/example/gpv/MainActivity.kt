package com.example.gpv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            GpvAppRoot()
        }
    }
}

@Composable
private fun GpvAppRoot() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE) }
    val systemDark = isSystemInDarkTheme()
    var appSettings by remember { mutableStateOf(loadAppSettings(prefs, defaultDark = systemDark)) }

    LaunchedEffect(appSettings.syncIntervalMinutes) {
        GpvScheduler.syncSchedule(context, appSettings.syncIntervalMinutes)
    }

    val isDark = when (appSettings.themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val colorScheme = if (isDark) darkColorScheme() else lightColorScheme()
    val palette = remember(appSettings.paletteId, appSettings.customColors, isDark) {
        resolveSchedulePalette(
            paletteId = appSettings.paletteId,
            darkTheme = isDark,
            customColors = appSettings.customColors,
        )
    }

    MaterialTheme(colorScheme = colorScheme) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            GpvQueueScreen(
                url = GPV_SCHEDULE_URL,
                appSettings = appSettings,
                onSettingsChanged = { updated ->
                    appSettings = updated
                },
                palette = palette
            )
        }
    }
}

@Composable
fun GpvQueueScreen(
    url: String,
    appSettings: AppSettings,
    onSettingsChanged: (AppSettings) -> Unit,
    palette: SchedulePalette,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PrefsKeys.PREFS_NAME, Context.MODE_PRIVATE) }
    val cacheFile = remember { File(context.filesDir, "last_gpv.html") }

    var days by remember { mutableStateOf<List<DaySchedule>>(emptyList()) }
    var selectedDayIndex by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(value = false) }
    var isLoading by remember { mutableStateOf(value = true) }
    var fromCache by remember { mutableStateOf(value = false) }
    var errorText by remember { mutableStateOf<String?>(value = null) }

    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(value = null) }
    var activeDownloadId by remember { mutableStateOf<Long?>(value = null) }
    var activeDownloadFile by remember { mutableStateOf<File?>(value = null) }
    var downloadErrorText by remember { mutableStateOf<String?>(value = null) }

    LaunchedEffect(Unit) {
        val currentCode = getCurrentVersionCode(context)
        availableRelease = checkGitHubRelease(currentVersionCode = currentCode)
    }

    ApkDownloadListener(
        downloadId = activeDownloadId,
        targetFile = activeDownloadFile,
    ) { success, message ->
        activeDownloadId = null
        activeDownloadFile = null
        if (success) {
            downloadErrorText = null
            availableRelease = null
        } else {
            downloadErrorText = message
        }
    }

    availableRelease?.let { release ->
        UpdateAvailableDialog(
            release = release,
            currentVersionName = getCurrentVersionName(context),
            isDownloading = activeDownloadId != null,
            errorText = downloadErrorText,
            onUpdateClick = {
                enqueueApkDownload(context, release)
                    .onSuccess { pair ->
                        downloadErrorText = null
                        activeDownloadId = pair.first
                        activeDownloadFile = pair.second
                    }
                    .onFailure { err ->
                        downloadErrorText = err.message ?: "Не вдалося запустити завантаження"
                    }
            },
            onDismiss = {
                downloadErrorText = null
                availableRelease = null
            }
        )
    }

    fun applyLoadResult(result: ScheduleLoadResult) {
        days = result.days
        fromCache = result.fromCache
        errorText = result.errorText
        var effectiveSettings = appSettings
        if (result.days.isNotEmpty()) {
            selectedDayIndex = selectedDayIndex.coerceIn(0, result.days.lastIndex)
            val availableQueues = result.days.first().queues.keys
            val currentSaved = appSettings.selectedQueue
            if ((currentSaved != null) && (currentSaved !in availableQueues)) {
                prefs.edit { remove(PrefsKeys.SELECTED_QUEUE) }
                effectiveSettings = appSettings.copy(selectedQueue = null)
                onSettingsChanged(effectiveSettings)
            }
        } else {
            selectedDayIndex = 0
        }
        GpvWidgetProvider.updateAllWidgets(context)
        GpvSyncWorker.updateOngoingNotificationStatus(context, effectiveSettings, result.days)
    }

    fun loadData() {
        scope.launch {
            isLoading = true
            errorText = null
            val result = loadScheduleDaysWithCache(url = url, cacheFile = cacheFile)
            applyLoadResult(result)
            isLoading = false
        }
    }

    LaunchedEffect(url) { loadData() }

    val currentDay = days.getOrElse(selectedDayIndex) { days.firstOrNull() }
    val allQueues = remember(days) {
        days.firstOrNull()?.queues?.keys?.toList().orEmpty()
    }

    if (showSettings) {
        SettingsScreen(
            availableQueues = allQueues,
            settings = appSettings,
            onSettingsChanged = onSettingsChanged,
        ) { showSettings = false }
        return
    }

    val activeQueue = appSettings.selectedQueue
    val effectiveQueue = activeQueue ?: allQueues.firstOrNull().orEmpty()
    var nowMinutes by remember {
        val now = LocalTime.now()
        mutableIntStateOf(now.hour * 60 + now.minute)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = LocalTime.now()
                nowMinutes = now.hour * 60 + now.minute
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30.seconds)
            val now = LocalTime.now()
            nowMinutes = now.hour * 60 + now.minute
        }
    }

    if (!isLoading && allQueues.isNotEmpty() && activeQueue == null) {
        QueueSelectionDialog(
            queues = allQueues,
            onSelectQueue = { queue ->
                prefs.edit { putString(PrefsKeys.SELECTED_QUEUE, queue) }
                onSettingsChanged(appSettings.copy(selectedQueue = queue))
            }
        )
    }

    val swipeThresholdPx = with(LocalDensity.current) { 80.dp.toPx() }
    var dragAccumX by remember { mutableFloatStateOf(0f) }
    var dragAccumY by remember { mutableFloatStateOf(0f) }

    val daySwipeModifier = if (days.size >= 2) {
        Modifier.pointerInput(days.size, selectedDayIndex) {
            detectHorizontalDragGestures(
                onDragStart = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onHorizontalDrag = { change, dragAmount ->
                    dragAccumX += dragAmount
                    dragAccumY += abs(change.position.y - change.previousPosition.y)
                },
                onDragEnd = {
                    val isHorizontalIntent = abs(dragAccumX) > swipeThresholdPx &&
                            abs(dragAccumX) > dragAccumY * 1.25f
                    if (isHorizontalIntent) {
                        if (dragAccumX < 0f && selectedDayIndex < days.lastIndex) {
                            selectedDayIndex += 1
                        } else if (dragAccumX > 0f && selectedDayIndex > 0) {
                            selectedDayIndex -= 1
                        }
                    }
                    dragAccumX = 0f
                    dragAccumY = 0f
                },
                onDragCancel = {
                    dragAccumX = 0f
                    dragAccumY = 0f
                }
            )
        }
    } else {
        Modifier
    }

    val headerTitle = when {
        currentDay != null && effectiveQueue.isNotBlank() ->
            "${currentDay.dateTitle} | $effectiveQueue"
        currentDay != null -> currentDay.dateTitle
        effectiveQueue.isNotBlank() -> "черга $effectiveQueue"
        else -> "ГПВ"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        TopScheduleBar(
            titleText = headerTitle,
            isLoading = isLoading,
            onRefresh = { loadData() },
            onOpenSettings = { showSettings = true }
        )

        if (fromCache) {
            Text(
                text = "Немає зв'язку — показано збережений графік",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (days.size >= 2) {
            DaySelectorRow(
                days = days,
                selectedDayIndex = selectedDayIndex,
                onSelectDay = { selectedDayIndex = it }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .then(daySwipeModifier)
        ) {
            when {
                isLoading && days.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                errorText != null && days.isEmpty() -> {
                    Text(text = "Помилка: $errorText", color = MaterialTheme.colorScheme.error)
                }
                currentDay != null -> {
                    val outageIntervals = currentDay.queues[effectiveQueue].orEmpty()
                    val timeline = remember(outageIntervals) { buildDayTimeline(outageIntervals) }
                    val tomorrowIntervals = if (selectedDayIndex == 0) {
                        days.getOrNull(1)?.queues?.get(effectiveQueue)
                    } else {
                        null
                    }
                    val bannerTimeline = remember(outageIntervals, tomorrowIntervals, selectedDayIndex) {
                        if (selectedDayIndex == 0) {
                            buildExtendedTimeline(outageIntervals, tomorrowIntervals)
                        } else {
                            timeline
                        }
                    }
                    val listState = rememberLazyListState()

                    LaunchedEffect(timeline, selectedDayIndex, effectiveQueue) {
                        if ((selectedDayIndex == 0) && timeline.isNotEmpty()) {
                            val activeIndex = timeline.indexOfFirst { (startMinutes, endMinutes) ->
                                nowMinutes in startMinutes until endMinutes
                            }
                            if (activeIndex >= 0) {
                                listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
                            }
                        } else if (selectedDayIndex != 0 && timeline.isNotEmpty()) {
                            listState.scrollToItem(0)
                        }
                    }

                    if (selectedDayIndex == 0) {
                        NextSwitchBanner(
                            timeline = bannerTimeline,
                            nowMinutes = nowMinutes,
                            palette = palette
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    HourGrid24(
                        timeline = timeline,
                        nowMinutes = if (selectedDayIndex == 0) nowMinutes else -1,
                        palette = palette,
                        onHourClick = { hour ->
                            val targetMinutes = hour * 60 + 15
                            val targetIndex = timeline.indexOfFirst { slot ->
                                targetMinutes in slot.startMinutes until slot.endMinutes
                            }
                            if (targetIndex >= 0) {
                                scope.launch {
                                    listState.animateScrollToItem((targetIndex - 1).coerceAtLeast(0))
                                }
                            }
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    PullToRefreshBox(
                        isRefreshing = isLoading,
                        onRefresh = { loadData() },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(timeline) { _, slot ->
                                val isNow = selectedDayIndex == 0 &&
                                        nowMinutes in slot.startMinutes until slot.endMinutes
                                val isPastSlot = selectedDayIndex == 0 && slot.endMinutes <= nowMinutes
                                val cardAlpha = if (isPastSlot) 0.45f else 1f
                                val bgColor = if (slot.hasPower) palette.powerOnBg else palette.powerOffBg
                                val fgColor = if (slot.hasPower) palette.powerOnText else palette.powerOffText
                                val statusLabel = if (slot.hasPower) "Світло" else "Без світла"

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .alpha(cardAlpha),
                                    border = if (isNow) BorderStroke(4.dp, palette.nowBorder) else null,
                                    colors = CardDefaults.cardColors(
                                        containerColor = bgColor,
                                        contentColor = fgColor
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = slot.rangeText,
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (isNow) {
                                                Text(
                                                    text = "Зараз",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopScheduleBar(
    titleText: String,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = titleText,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onRefresh, enabled = !isLoading) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Поновити"
                )
            }

            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Налаштування"
                )
            }
        }
    }
}

@Composable
private fun DaySelectorRow(
    days: List<DaySchedule>,
    selectedDayIndex: Int,
    onSelectDay: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        days.forEachIndexed { index, (dateTitle) ->
            val label = when (index) {
                0 -> "Сьогодні"
                1 -> "Завтра"
                else -> dateTitle
            }
            FilterChip(
                selected = index == selectedDayIndex,
                onClick = { onSelectDay(index) },
                label = { Text(label, maxLines = 1) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QueueSelectionDialog(
    queues: List<String>,
    onSelectQueue: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        title = {
            Text(
                text = "Виберіть чергу",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                Text(
                    text = "Щоб не переплутати графік, оберіть вашу чергу:",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(queues) { queue ->
                        TextButton(
                            onClick = { onSelectQueue(queue) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Черга $queue",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {}
    )
}