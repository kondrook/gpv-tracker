package com.example.gpv

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

const val GPV_SCHEDULE_URL = "https://www.poe.pl.ua/customs/dynamicgpv-info.php"

private val httpClient: OkHttpClient by lazy { OkHttpClient() }

data class DaySchedule(
    val dateTitle: String,
    val queues: Map<String, List<String>>,
)

data class TimelineSlot(
    val startMinutes: Int,
    val endMinutes: Int,
    val rangeText: String,
    val hasPower: Boolean,
)

data class ScheduleLoadResult(
    val days: List<DaySchedule>,
    val fromCache: Boolean,
    val errorText: String? = null
)

suspend fun loadScheduleDaysWithCache(
    url: String,
    cacheFile: File
): ScheduleLoadResult {
    return try {
        val html = withContext(Dispatchers.IO) { fetchHtml(url) }
        val parsed = withContext(Dispatchers.Default) { parseHtml(html) }
        if (parsed.isEmpty()) {
            val cachedParsed = withContext(Dispatchers.IO) { loadCachedDays(cacheFile) }
            if (cachedParsed.isNotEmpty()) {
                ScheduleLoadResult(days = cachedParsed, fromCache = true)
            } else {
                ScheduleLoadResult(
                    days = emptyList(),
                    fromCache = false,
                    errorText = "Не вдалося знайти графіки у відповіді сервера"
                )
            }
        } else {
            withContext(Dispatchers.IO) { cacheFile.writeText(html) }
            ScheduleLoadResult(days = filterCurrentAndFutureDays(parsed), fromCache = false)
        }
    } catch (e: Exception) {
        val cachedParsed = withContext(Dispatchers.IO) { loadCachedDays(cacheFile) }
        if (cachedParsed.isNotEmpty()) {
            ScheduleLoadResult(days = cachedParsed, fromCache = true)
        } else {
            ScheduleLoadResult(
                days = emptyList(),
                fromCache = false,
                errorText = e.message ?: "Помилка мережі"
            )
        }
    }
}

fun loadCachedDays(cacheFile: File): List<DaySchedule> {
    if (!cacheFile.exists()) return emptyList()
    val parsed = runCatching { parseHtml(cacheFile.readText()) }.getOrDefault(emptyList())
    return filterCurrentAndFutureDays(parsed)
}

fun filterCurrentAndFutureDays(
    days: List<DaySchedule>,
    today: LocalDate = LocalDate.now()
): List<DaySchedule> {
    return days.filter { day ->
        val date = parseScheduleDate(day.dateTitle, today)
        (date == null) || !date.isBefore(today)
    }
}

private val NUMERIC_DATE_REGEX = Regex("""(\d{1,2})\.(\d{1,2})\.(\d{4})""")
private val SHORT_DATE_REGEX = Regex("""(\d{1,2})\.(\d{1,2})(?!\.\d)""")
private val UK_MONTH_DATE_REGEX = Regex(
    """(\d{1,2})\s+(січня|лютого|березня|квітня|травня|червня|липня|серпня|вересня|жовтня|листопада|грудня)(?:\s+(\d{4}))?""",
    RegexOption.IGNORE_CASE
)

private val UK_MONTHS = mapOf(
    "січня" to 1,
    "лютого" to 2,
    "березня" to 3,
    "квітня" to 4,
    "травня" to 5,
    "червня" to 6,
    "липня" to 7,
    "серпня" to 8,
    "вересня" to 9,
    "жовтня" to 10,
    "листопада" to 11,
    "грудня" to 12
)

internal fun parseScheduleDate(dateTitle: String, today: LocalDate): LocalDate? {
    NUMERIC_DATE_REGEX.find(dateTitle)?.let { m ->
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val year = m.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
    UK_MONTH_DATE_REGEX.find(dateTitle)?.let { m ->
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = UK_MONTHS[m.groupValues[2].lowercase(Locale.ROOT)] ?: return null
        val explicitYear = m.groupValues[3].toIntOrNull()
        val year = explicitYear ?: if ((today.monthValue == 12) && (month == 1)) today.year + 1 else today.year
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
    SHORT_DATE_REGEX.find(dateTitle)?.let { m ->
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = m.groupValues[2].toIntOrNull() ?: return null
        val year = if (today.monthValue == 12 && month == 1) today.year + 1 else today.year
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }
    return null
}

fun isHalfOutage(timeline: List<TimelineSlot>, startMin: Int, endMin: Int): Boolean {
    return timeline.any { slot ->
        (!slot.hasPower) && (maxOf(slot.startMinutes, startMin) < minOf(slot.endMinutes, endMin))
    }
}

fun isHalfSwitching(timeline: List<TimelineSlot>, startMin: Int, endMin: Int): Boolean {
    return timeline.indices.any { idx ->
        val slot = timeline[idx]
        if (!slot.hasPower || idx == 0 || timeline[idx - 1].hasPower) return@any false
        val switchStart = slot.startMinutes
        val switchEnd = minOf(slot.endMinutes, slot.startMinutes + 30)
        maxOf(switchStart, startMin) < minOf(switchEnd, endMin)
    }
}

fun formatDuration(totalMinutes: Int): String {
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours год $minutes хв"
        hours > 0 -> "$hours год"
        else -> "$minutes хв"
    }
}

fun mergeContinuousSlots(slots: List<TimelineSlot>): List<TimelineSlot> {
    if (slots.isEmpty()) return emptyList()
    val merged = mutableListOf<TimelineSlot>()
    for (slot in slots) {
        val last = merged.lastOrNull()
        if (last != null && last.hasPower == slot.hasPower && last.endMinutes == slot.startMinutes) {
            merged[merged.lastIndex] = TimelineSlot(
                startMinutes = last.startMinutes,
                endMinutes = slot.endMinutes,
                rangeText = "${formatMinutes(last.startMinutes)}–${formatMinutes(slot.endMinutes)}",
                hasPower = last.hasPower
            )
        } else {
            merged.add(slot)
        }
    }
    return merged
}

fun buildExtendedTimeline(
    todayOutages: List<String>,
    tomorrowOutages: List<String>?
): List<TimelineSlot> {
    val todaySlots = buildDayTimeline(todayOutages)
    if (tomorrowOutages == null) return todaySlots

    val tomorrowSlots = buildDayTimeline(tomorrowOutages).map { slot ->
        TimelineSlot(
            startMinutes = slot.startMinutes + 1440,
            endMinutes = slot.endMinutes + 1440,
            rangeText = slot.rangeText,
            hasPower = slot.hasPower
        )
    }

    return mergeContinuousSlots(todaySlots + tomorrowSlots)
}

fun formatExtendedEndTime(endMinutes: Int): String {
    return if (endMinutes > 1440) {
        "${formatMinutes(endMinutes - 1440)} завтра"
    } else {
        formatMinutes(endMinutes)
    }
}

fun buildDayTimeline(outageIntervals: List<String>): List<TimelineSlot> {
    data class MinuteRange(val start: Int, val end: Int)

    val parsedOutages = outageIntervals
        .asSequence()
        .mapNotNull { raw ->
            val parts = raw.split("-", "–", "—").map { it.trim() }
            if (parts.size != 2) return@mapNotNull null
            val startStr = parts[0]
            val endStr = parts[1]
            val start = parseTimeToMinutes(startStr) ?: return@mapNotNull null
            var end = parseTimeToMinutes(endStr) ?: return@mapNotNull null
            if (endStr == "24:00" || (end == 0 && start > 0)) end = 24 * 60
            if (end <= start) return@mapNotNull null
            MinuteRange(start.coerceIn(0, 1440), end.coerceIn(0, 1440))
        }
        .sortedBy { it.start }
        .toList()

    if (parsedOutages.isEmpty()) {
        return listOf(TimelineSlot(0, 1440, "00:00–24:00", hasPower = true))
    }

    val result = mutableListOf<TimelineSlot>()
    var cursor = 0

    for ((start, end) in parsedOutages) {
        if (start > cursor) {
            result.add(
                TimelineSlot(
                    startMinutes = cursor,
                    endMinutes = start,
                    rangeText = "${formatMinutes(cursor)}–${formatMinutes(start)}",
                    hasPower = true,
                )
            )
        }
        val effectiveStart = maxOf(cursor, start)
        val effectiveEnd = maxOf(effectiveStart, end)
        if (effectiveEnd > effectiveStart) {
            result.add(
                TimelineSlot(
                    startMinutes = effectiveStart,
                    endMinutes = effectiveEnd,
                    rangeText = "${formatMinutes(effectiveStart)}–${formatMinutes(effectiveEnd)}",
                    hasPower = false,
                )
            )
        }
        cursor = maxOf(cursor, effectiveEnd)
    }

    if (cursor < 1440) {
        result.add(
            TimelineSlot(
                startMinutes = cursor,
                endMinutes = 1440,
                rangeText = "${formatMinutes(cursor)}–24:00",
                hasPower = true
            )
        )
    }

    return mergeContinuousSlots(result)
}

fun parseTimeToMinutes(timeText: String): Int? {
    val parts = timeText.split(":")
    if (parts.size != 2) return null
    val hours = parts[0].toIntOrNull() ?: return null
    val minutes = parts[1].toIntOrNull() ?: return null
    if (hours !in 0..24 || minutes !in 0..59) return null
    if (hours == 24 && minutes > 0) return null
    return hours * 60 + minutes
}

fun formatMinutes(totalMinutes: Int): String {
    if (totalMinutes >= 1440) return "24:00"
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return String.format(Locale.US, "%02d:%02d", h, m)
}

fun fetchHtml(url: String = GPV_SCHEDULE_URL): String {
    val request = Request.Builder().url(url).build()
    return httpClient.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) error("HTTP ${resp.code}")
        resp.body.string()
    }
}

fun parseHtml(html: String): List<DaySchedule> {
    val doc = Jsoup.parse(html)
    return doc.select("div.gpvinfodetail").map { detailDiv ->
        val dateTitle = detailDiv.select("b").firstOrNull()?.text()?.trim().orEmpty()
        val queuesMap = linkedMapOf<String, List<String>>()

        detailDiv.select("ul.gpv-periods li").forEach { li ->
            val raw = li.text().trim()
            val parts = raw.split("—", "–", "-", limit = 2)
            if (parts.size == 2) {
                val queueName = parts[0].trim()
                val intervals = parts[1]
                    .split(",")
                    .asSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                queuesMap[queueName] = intervals
            }
        }

        DaySchedule(dateTitle = dateTitle, queues = queuesMap)
    }
}