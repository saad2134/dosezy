/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.WeekendDays
import com.example.dosezy.ui.theme.dosezyStrongBorder
import java.time.LocalTime

/**
 * Card 2: Timings, Frequency & Dosages Card
 * Orchestrates FrequencyConfigSection, ScheduledTimesSection, and DosageInputSection.
 */
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun MedicineTimingsAndDosagesCard(
    selectedFrequency: FrequencyPattern,
    onFrequencyChange: (FrequencyPattern) -> Unit,
    intervalHoursText: String,
    onIntervalHoursChange: (String) -> Unit,
    intervalDaysText: String,
    onIntervalDaysChange: (String) -> Unit,
    intervalWeeksText: String,
    onIntervalWeeksChange: (String) -> Unit,
    selectedDaysOfWeek: List<Int>,
    onDaysOfWeekChange: (List<Int>) -> Unit,
    selectedDaysOfMonth: List<Int>,
    onDaysOfMonthChange: (List<Int>) -> Unit,
    scheduledTimesList: List<LocalTime>,
    onScheduledTimesChange: (List<LocalTime>) -> Unit,
    selectedDosePreset: String,
    onDosePresetChange: (String) -> Unit,
    hasDifferentDosages: Boolean,
    onHasDifferentDosagesChange: (Boolean) -> Unit,
    perTimeDosages: Map<String, String>,
    onPerTimeDosagesChange: (Map<String, String>) -> Unit,
    dosage: String,
    onDosageChange: (String) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    timeFormat: TimeFormat,
    defaultInitialTime: LocalTime,
    onOpenTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    isDosageError: Boolean = false,
    dosageErrorMessage: String? = null,
    invalidTimeSlotKeys: Set<String> = emptySet(),
    isFrequencyError: Boolean = false,
    frequencyErrorMessage: String? = null,
    isRollingInterval: Boolean = false,
    onRollingIntervalChange: (Boolean) -> Unit = {},
    cycleActiveDaysText: String = "21",
    onCycleActiveDaysChange: (String) -> Unit = {},
    cycleRestDaysText: String = "7",
    onCycleRestDaysChange: (String) -> Unit = {},
    asNeededIntervalHoursText: String = "",
    onAsNeededIntervalHoursChange: (String) -> Unit = {},
    asNeededNotifyEligible: Boolean = true,
    onAsNeededNotifyEligibleChange: (Boolean) -> Unit = {},
    showSingleDosageRow: Boolean = true,
    hasDayOfWeekDosages: Boolean = false,
    onHasDayOfWeekDosagesChange: (Boolean) -> Unit = {},
    perDayDosages: Map<String, String> = emptyMap(),
    onPerDayDosagesChange: (Map<String, String>) -> Unit = {},
    invalidDayKeys: Set<String> = emptySet(),
    phaseHeaderLabel: String? = null,
    stateKey: Any? = null,
    weekendScheduledTimesList: List<LocalTime> = emptyList(),
    onWeekendScheduledTimesChange: (List<LocalTime>) -> Unit = {},
    onOpenWeekendTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit = { _, _ -> },
    resolvedWeekendDaysOption: WeekendDays = WeekendDays.SAT_SUN
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.timings_and_dosages_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!phaseHeaderLabel.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = phaseHeaderLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 1. Frequency and interval configuration
            FrequencyConfigSection(
                selectedFrequency = selectedFrequency,
                onFrequencyChange = onFrequencyChange,
                intervalHoursText = intervalHoursText,
                onIntervalHoursChange = onIntervalHoursChange,
                intervalDaysText = intervalDaysText,
                onIntervalDaysChange = onIntervalDaysChange,
                intervalWeeksText = intervalWeeksText,
                onIntervalWeeksChange = onIntervalWeeksChange,
                selectedDaysOfWeek = selectedDaysOfWeek,
                onDaysOfWeekChange = onDaysOfWeekChange,
                selectedDaysOfMonth = selectedDaysOfMonth,
                onDaysOfMonthChange = onDaysOfMonthChange,
                isFrequencyError = isFrequencyError,
                isRollingInterval = isRollingInterval,
                onRollingIntervalChange = onRollingIntervalChange,
                cycleActiveDaysText = cycleActiveDaysText,
                onCycleActiveDaysChange = onCycleActiveDaysChange,
                cycleRestDaysText = cycleRestDaysText,
                onCycleRestDaysChange = onCycleRestDaysChange,
                asNeededIntervalHoursText = asNeededIntervalHoursText,
                onAsNeededIntervalHoursChange = onAsNeededIntervalHoursChange,
                asNeededNotifyEligible = asNeededNotifyEligible,
                onAsNeededNotifyEligibleChange = onAsNeededNotifyEligibleChange,
                stateKey = stateKey,
                scheduledTimesCount = scheduledTimesList.size
            )

            if (isFrequencyError && !frequencyErrorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = frequencyErrorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            // 2. Scheduled times and daily presets
            ScheduledTimesSection(
                selectedFrequency = selectedFrequency,
                scheduledTimesList = scheduledTimesList,
                onScheduledTimesChange = onScheduledTimesChange,
                selectedDosePreset = selectedDosePreset,
                onDosePresetChange = onDosePresetChange,
                perTimeDosages = perTimeDosages,
                onPerTimeDosagesChange = onPerTimeDosagesChange,
                timeFormat = timeFormat,
                defaultInitialTime = defaultInitialTime,
                onOpenTimePicker = onOpenTimePicker,
                weekendScheduledTimesList = weekendScheduledTimesList,
                onWeekendScheduledTimesChange = onWeekendScheduledTimesChange,
                onOpenWeekendTimePicker = onOpenWeekendTimePicker,
                resolvedWeekendDaysOption = resolvedWeekendDaysOption
            )

            // 3. Single dosage / per-time dosage configuration
            DosageInputSection(
                selectedFrequency = selectedFrequency,
                scheduledTimesList = scheduledTimesList,
                hasDifferentDosages = hasDifferentDosages,
                onHasDifferentDosagesChange = onHasDifferentDosagesChange,
                dosage = dosage,
                onDosageChange = onDosageChange,
                selectedDosageUnit = selectedDosageUnit,
                onDosageUnitChange = onDosageUnitChange,
                perTimeDosages = perTimeDosages,
                onPerTimeDosagesChange = onPerTimeDosagesChange,
                timeFormat = timeFormat,
                isDosageError = isDosageError,
                dosageErrorMessage = dosageErrorMessage,
                invalidTimeSlotKeys = invalidTimeSlotKeys,
                showSingleDosageRow = showSingleDosageRow,
                selectedDaysOfWeek = selectedDaysOfWeek,
                hasDayOfWeekDosages = hasDayOfWeekDosages,
                onHasDayOfWeekDosagesChange = onHasDayOfWeekDosagesChange,
                perDayDosages = perDayDosages,
                onPerDayDosagesChange = onPerDayDosagesChange,
                invalidDayKeys = invalidDayKeys,
                weekendScheduledTimesList = weekendScheduledTimesList
            )
        }
    }
}
