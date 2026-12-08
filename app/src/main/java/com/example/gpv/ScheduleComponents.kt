package com.example.gpv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun NextSwitchBanner(
    timeline: List<TimelineSlot>,
    nowMinutes: Int,
    palette: SchedulePalette,
    modifier: Modifier = Modifier,
) {
    val currentSlot = timeline.firstOrNull { slot ->
        (nowMinutes in slot.startMinutes until slot.endMinutes)
    } ?: return

    val remaining = (currentSlot.endMinutes - nowMinutes).coerceAtLeast(0)
    val durationText = formatDuration(remaining)
    val endTimeText = formatExtendedEndTime(currentSlot.endMinutes)
    val message = if (currentSlot.hasPower) {
        "Світло ще $durationText (до $endTimeText)"
    } else {
        "Без світла ще $durationText (до $endTimeText)"
    }

    val bgColor = if (currentSlot.hasPower) palette.powerOnBg else palette.powerOffBg
    val fgColor = if (currentSlot.hasPower) palette.powerOnText else palette.powerOffText

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        contentColor = fgColor,
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun HourGrid24(
    timeline: List<TimelineSlot>,
    nowMinutes: Int,
    palette: SchedulePalette,
    onHourClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentHour = if (nowMinutes in 0 until 1440) nowMinutes / 60 else -1

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(0..11, 12..23).forEach { hourRange ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (hour in hourRange) {
                    val hourStart = hour * 60
                    val midPoint = hourStart + 30
                    val hourEnd = hourStart + 60

                    val firstHalfOutage = isHalfOutage(timeline, hourStart, midPoint)
                    val secondHalfOutage = isHalfOutage(timeline, midPoint, hourEnd)
                    val firstHalfSwitching = isHalfSwitching(timeline, hourStart, midPoint)
                    val secondHalfSwitching = isHalfSwitching(timeline, midPoint, hourEnd)

                    val leftBg = when {
                        firstHalfOutage -> palette.powerOffBg
                        firstHalfSwitching -> palette.switchingBg
                        else -> palette.powerOnBg
                    }
                    val rightBg = when {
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
                    val isCurrentHour = hour == currentHour
                    val shape = RoundedCornerShape(6.dp)
                    val contentAlpha = if (isPastHour) 0.42f else 1f

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(shape)
                            .then(
                                if (isCurrentHour) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = palette.nowBorder,
                                        shape = shape
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable { onHourClick(hour) },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(contentAlpha)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(leftBg)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(rightBg)
                            )
                        }

                        Text(
                            text = String.format(Locale.US, "%02d", hour),
                            modifier = Modifier.alpha(contentAlpha),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isCurrentHour) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = textColor
                        )
                    }
                }
            }
        }
    }
}