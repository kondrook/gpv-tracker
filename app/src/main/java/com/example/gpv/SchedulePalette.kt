package com.example.gpv

import androidx.compose.ui.graphics.Color

data class SchedulePalette(
    val powerOnBg: Color,
    val powerOnText: Color,
    val powerOffBg: Color,
    val powerOffText: Color,
    val switchingBg: Color,
    val switchingText: Color,
    val nowBorder: Color,
    val mixedHalfText: Color,
)

fun resolveSchedulePalette(
    paletteId: String,
    darkTheme: Boolean,
    customColors: CustomPaletteColors? = null,
): SchedulePalette {
    if (paletteId == "custom") {
        val (powerOnBg, powerOffBg, switchingBg, nowBorder) = customColors ?: defaultCalmCustomColors(darkTheme)
        val onBgInt = powerOnBg.toInt()
        val offBgInt = powerOffBg.toInt()
        val swBgInt = switchingBg.toInt()

        return SchedulePalette(
            powerOnBg = powerOnBg.toComposeColor(),
            powerOnText = Color(
                pickContrastingTextColor(onBgInt, darkTheme = darkTheme, calmStyle = true)
            ),
            powerOffBg = powerOffBg.toComposeColor(),
            powerOffText = Color(
                pickContrastingTextColor(offBgInt, darkTheme = darkTheme, calmStyle = true)
            ),
            switchingBg = switchingBg.toComposeColor(),
            switchingText = Color(
                pickContrastingTextColor(swBgInt, darkTheme = darkTheme, calmStyle = true)
            ),
            nowBorder = nowBorder.toComposeColor(),
            mixedHalfText = Color(pickMixedHalfTextColor(darkTheme = darkTheme, calmStyle = true))
        )
    }

    return when (paletteId) {
        "contrast" -> if (darkTheme) {
            SchedulePalette(
                powerOnBg = Color(0xFF14532D),
                powerOnText = Color(0xFFDCFCE7),
                powerOffBg = Color(0xFF7F1D1D),
                powerOffText = Color(0xFFFEE2E2),
                switchingBg = Color(0xFF713F12),
                switchingText = Color(0xFFFEF08A),
                nowBorder = Color(0xFF60A5FA),
                mixedHalfText = Color(0xFFF8FAFC)
            )
        } else {
            SchedulePalette(
                powerOnBg = Color(0xFFBBF7D0),
                powerOnText = Color(0xFF052E16),
                powerOffBg = Color(0xFFFECACA),
                powerOffText = Color(0xFF450A0A),
                switchingBg = Color(0xFFFDE68A),
                switchingText = Color(0xFF451A03),
                nowBorder = Color(0xFF1D4ED8),
                mixedHalfText = Color(0xFF0F172A)
            )
        }

        "calm" -> if (darkTheme) {
            SchedulePalette(
                powerOnBg = Color(0xFF1E3A34),
                powerOnText = Color(0xFFD1FAE5),
                powerOffBg = Color(0xFF3B2428),
                powerOffText = Color(0xFFFCE7F3),
                switchingBg = Color(0xFF3F351D),
                switchingText = Color(0xFFFEF3C7),
                nowBorder = Color(0xFF93C5FD),
                mixedHalfText = Color(0xFFE2E8F0)
            )
        } else {
            SchedulePalette(
                powerOnBg = Color(0xFFE6F4EA),
                powerOnText = Color(0xFF1E4620),
                powerOffBg = Color(0xFFF9ECEC),
                powerOffText = Color(0xFF5C2B29),
                switchingBg = Color(0xFFFEF9E7),
                switchingText = Color(0xFF5C4719),
                nowBorder = Color(0xFF3B82F6),
                mixedHalfText = Color(0xFF1E293B)
            )
        }

        else -> if (darkTheme) {
            SchedulePalette(
                powerOnBg = Color(0xFF1B4332),
                powerOnText = Color(0xFFD8F3DC),
                powerOffBg = Color(0xFF5A1818),
                powerOffText = Color(0xFFFFE5E5),
                switchingBg = Color(0xFF4A3B12),
                switchingText = Color(0xFFFEF08A),
                nowBorder = Color(0xFF60A5FA),
                mixedHalfText = Color(0xFFF1F5F9)
            )
        } else {
            SchedulePalette(
                powerOnBg = Color(0xFFDDF3E4),
                powerOnText = Color(0xFF14532D),
                powerOffBg = Color(0xFFFCE8E8),
                powerOffText = Color(0xFF7F1D1D),
                switchingBg = Color(0xFFFEF3C7),
                switchingText = Color(0xFF78350F),
                nowBorder = Color(0xFF0026FF),
                mixedHalfText = Color(0xFF1E293B)
            )
        }
    }
}