package com.example.gpv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val SwatchOptions = listOf(
    // Спокойные (calm) светлые и тёмные
    0xFFE6F4EAL, 0xFF1E3A34L,
    0xFFF9ECECL, 0xFF3B2428L,
    0xFFFEF9E7L, 0xFF3F351DL,
    0xFF3B82F6L, 0xFF93C5FDL,
    // Классика и контраст
    0xFFDDF3E4L, 0xFFBBF7D0L, 0xFF1B4332L, 0xFF14532DL,
    0xFFFCE8E8L, 0xFFFECACAL, 0xFF5A1818L, 0xFF7F1D1DL,
    0xFFFEF3C7L, 0xFFFDE68AL, 0xFF4A3B12L, 0xFF713F12L,
    0xFF0026FFL, 0xFF1D4ED8L, 0xFF60A5FAL,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomColorsScreen(
    initialColors: CustomPaletteColors,
    isDarkTheme: Boolean,
    onSave: (CustomPaletteColors) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var draft by rememberSaveable(
        initialColors,
        stateSaver = listSaver(
            save = { (powerOnBg, powerOffBg, switchingBg, nowBorder) ->
                listOf(powerOnBg, powerOffBg, switchingBg, nowBorder)
            },
        ) { CustomPaletteColors(it[0], it[1], it[2], it[3]) },
    ) { mutableStateOf(initialColors) }

    val onTextColor = Color(
        pickContrastingTextColor(draft.powerOnBg.toInt(), darkTheme = isDarkTheme, calmStyle = true)
    )
    val offTextColor = Color(
        pickContrastingTextColor(draft.powerOffBg.toInt(), darkTheme = isDarkTheme, calmStyle = true)
    )
    val switchTextColor = Color(
        pickContrastingTextColor(draft.switchingBg.toInt(), darkTheme = isDarkTheme, calmStyle = true)
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Свої кольори") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    OutlinedButton(
                        onClick = { draft = defaultCalmCustomColors(isDarkTheme) },
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text("За замовчуванням")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Попередній перегляд (автоконтраст тексту)",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PreviewChip("Світло", Color(draft.powerOnBg), onTextColor, null, Modifier.weight(1f))
                        PreviewChip("Перемикання", Color(draft.switchingBg), switchTextColor, null, Modifier.weight(1f))
                        PreviewChip(
                            "Немає світла",
                            Color(draft.powerOffBg),
                            offTextColor,
                            Color(draft.nowBorder),
                            Modifier.weight(1f)
                        )
                    }
                }
            }

            ColorPickerSection(
                title = "Є світло",
                selected = draft.powerOnBg,
                onSelect = { draft = draft.copy(powerOnBg = it) }
            )
            ColorPickerSection(
                title = "Немає світла",
                selected = draft.powerOffBg,
                onSelect = { draft = draft.copy(powerOffBg = it) }
            )
            ColorPickerSection(
                title = "Перемикання (перші 30 хв)",
                selected = draft.switchingBg,
            ) { draft = draft.copy(switchingBg = it) }
            ColorPickerSection(
                title = "Рамка поточної години",
                selected = draft.nowBorder,
                onSelect = { draft = draft.copy(nowBorder = it) }
            )

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = { onSave(draft) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Зберегти та застосувати")
            }
        }
    }
}

@Composable
private fun PreviewChip(
    label: String,
    bg: Color,
    fg: Color,
    borderColor: Color?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .then(
                if (borderColor != null) Modifier.border(2.dp, borderColor, RoundedCornerShape(10.dp))
                else Modifier
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ColorPickerSection(
    title: String,
    selected: Long,
    onSelect: (Long) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(selected))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SwatchOptions.forEach { argb ->
                val isSelected = argb == selected
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape
                        )
                        .clickable { onSelect(argb) }
                )
            }
        }
    }
}