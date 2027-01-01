/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.FormStateSavers
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * Dosezy 12-First Grid Time Picker Dialog
 *
 * Designed specifically for high accessibility and tremor safety:
 * - 48dp+ tap targets arranged in a familiar 4x3 grid
 * - 12-first layout (12 at the top, followed by 1..11)
 * - Explicit AM / PM segmented filter chips
 * - Quick-select minute chips (00, 15, 30, 45) plus fine slider adjustment
 * - Fully styled for Material 3 light/dark mode
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GridTimePickerDialog(
    initialTime: LocalTime,
    timeFormat: TimeFormat = TimeFormat.SYSTEM,
    onTimeSelected: (LocalTime) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resolvedTimeFormat = TimeFormatUtils.resolve(timeFormat, context)

    // Guard: Key rememberSaveable on initialTime so updated picker defaults reset stale state while surviving device rotation
    var selectedTimeState by rememberSaveable(initialTime, stateSaver = FormStateSavers.LocalTimeSaver) {
        mutableStateOf(initialTime)
    }

    val is12Hour = resolvedTimeFormat == TimeFormat.HOUR_12
    val isAm = selectedTimeState.hour < 12
    val hour12Display = run {
        val h = selectedTimeState.hour % 12
        if (h == 0) 12 else h
    }

    val activeLocale = remember(context) {
        LocaleHelper.getCurrentLocale(context)
    }
    val amPmLabels = remember(activeLocale) {
        java.text.DateFormatSymbols.getInstance(activeLocale).amPmStrings
    }
    // Guard: Android ICU returns lowercase "am"/"pm" on locales like en-IN and en-GB; uppercase for crisp AM/PM button labels
    val amLabel = amPmLabels.getOrElse(0) { "AM" }.uppercase(activeLocale)
    val pmLabel = amPmLabels.getOrElse(1) { "PM" }.uppercase(activeLocale)
    val displayString = TimeFormatUtils.formatLocalTime(selectedTimeState, resolvedTimeFormat, activeLocale, context).uppercase(activeLocale)

    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.form_time), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = displayString,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                if (is12Hour) {
                    // Large, high-visibility squircle AM / PM toggle buttons supporting both borderless and Strong Borders modes
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                if (!isAm) {
                                    selectedTimeState = selectedTimeState.minusHours(12)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isAm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (isAm) null else dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = amLabel,
                                    color = if (isAm) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                if (isAm) {
                                    selectedTimeState = selectedTimeState.plusHours(12)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (!isAm) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (!isAm) null else dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = pmLabel,
                                    color = if (!isAm) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }

                    Text(
                        stringResource(R.string.time_picker_hour_12_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    // 12-hour grid with 12 FIRST: 12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11
                    val hours12 = listOf(12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)
                    val rows12 = hours12.chunked(4)

                    rows12.forEach { rowHours ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowHours.forEach { h12 ->
                                val isSelected = hour12Display == h12
                                Surface(
                                    onClick = {
                                        val hour24 = if (isAm) {
                                            if (h12 == 12) 0 else h12
                                        } else {
                                            if (h12 == 12) 12 else h12 + 12
                                        }
                                        selectedTimeState = selectedTimeState.withHour(hour24)
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = h12.toString(),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        stringResource(R.string.time_picker_hour_24_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    // Guard: Use 4 columns x 6 rows so every 24h hour cell meets >=48dp touch target dimensions (#6)
                    val hours24 = (0..23).toList().chunked(4)
                    hours24.forEach { rowHours ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowHours.forEach { h24 ->
                                val isSelected = selectedTimeState.hour == h24
                                Surface(
                                    onClick = {
                                        selectedTimeState = selectedTimeState.withHour(h24)
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = String.format(activeLocale, "%02d", h24),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    stringResource(R.string.time_picker_minute_label, selectedTimeState.minute),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                // Quick Minute Squircle Buttons supporting borderless mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0, 15, 30, 45).forEach { min ->
                        val isSelected = selectedTimeState.minute == min
                        Surface(
                            onClick = { selectedTimeState = selectedTimeState.withMinute(min) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                // Guard: Zero-pad minute notation (:00 instead of :0) using activeLocale under LTR direction so RTL does not flip colon position
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = String.format(activeLocale, ":%02d", min),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // Guard: Material3 1.3+ SliderDefaults.Track draws a trailing stop-indicator dot at the end of the track unless drawStopIndicator is cleared
                Slider(
                    value = selectedTimeState.minute.toFloat(),
                    onValueChange = { newMinute ->
                        selectedTimeState = selectedTimeState.withMinute(newMinute.roundToInt().coerceIn(0, 59))
                    },
                    valueRange = 0f..59f,
                    track = { sliderState ->
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            drawStopIndicator = {}
                        )
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onTimeSelected(selectedTimeState) },
                shape = RoundedCornerShape(12.dp),
                border = dosezyStrongBorder(
                    color = MaterialTheme.colorScheme.onPrimary,
                    width = 1.dp,
                    alpha = 0.25f
                ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(stringResource(R.string.ok), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            DialogCancelButton(onClick = onDismiss)
        }
    )
}
