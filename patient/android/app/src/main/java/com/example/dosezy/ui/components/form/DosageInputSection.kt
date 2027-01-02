/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.example.dosezy.ui.components.AppSwitch
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.example.dosezy.data.model.normalizeArabicDigits
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalTime
import java.util.Locale

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DosageInputSection(
    selectedFrequency: FrequencyPattern,
    scheduledTimesList: List<LocalTime>,
    hasDifferentDosages: Boolean,
    onHasDifferentDosagesChange: (Boolean) -> Unit,
    dosage: String,
    onDosageChange: (String) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    perTimeDosages: Map<String, String>,
    onPerTimeDosagesChange: (Map<String, String>) -> Unit,
    timeFormat: TimeFormat,
    modifier: Modifier = Modifier,
    isDosageError: Boolean = false,
    dosageErrorMessage: String? = null,
    invalidTimeSlotKeys: Set<String> = emptySet(),
    showSingleDosageRow: Boolean = true,
    selectedDaysOfWeek: List<Int> = emptyList(),
    hasDayOfWeekDosages: Boolean = false,
    onHasDayOfWeekDosagesChange: (Boolean) -> Unit = {},
    perDayDosages: Map<String, String> = emptyMap(),
    onPerDayDosagesChange: (Map<String, String>) -> Unit = {},
    invalidDayKeys: Set<String> = emptySet(),
    weekendScheduledTimesList: List<LocalTime> = emptyList()
) {
    var dosageUnitExpanded by remember { mutableStateOf(false) }

    // Guard: Intercept back navigation when dosage unit dropdown is expanded so back press closes menu instead of exiting medication form (#BUG-FORM-BACK-DROPDOWN)
    BackHandler(enabled = dosageUnitExpanded) {
        dosageUnitExpanded = false
    }

    val allDistinctTimesList = remember(scheduledTimesList, weekendScheduledTimesList) {
        (scheduledTimesList + weekendScheduledTimesList).distinct().sorted()
    }
    val showDifferentDosagesOption = allDistinctTimesList.size > 1 &&
        selectedFrequency != FrequencyPattern.AS_NEEDED &&
        selectedFrequency != FrequencyPattern.EVERY_X_HOURS
    val showDayOfWeekDosagesOption = selectedFrequency != FrequencyPattern.AS_NEEDED

    // Guard: Skip per-dose amount fields when user explicitly selected "No specific dosage" (DosageUnit.NONE) (#189)
    if (selectedDosageUnit == DosageUnit.NONE) {
        return
    }

    if (!showSingleDosageRow && !showDifferentDosagesOption && !showDayOfWeekDosagesOption) {
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(18.dp))

        // Guard: Toggle switch for different dosage per time, placed ABOVE single dose with enlarged typography
        if (showDifferentDosagesOption) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onHasDifferentDosagesChange(!hasDifferentDosages) }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.med_different_dosages_toggle),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                AppSwitch(
                    checked = hasDifferentDosages,
                    onCheckedChange = { onHasDifferentDosagesChange(it) },
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        // Guard: Match container heights (56.dp) between Time surface and dose text field to prevent baseline layout misalignment; hide single dose when different dosages is enabled to prevent confusing duplicate inputs
        if (hasDifferentDosages && showDifferentDosagesOption) {
            ExposedDropdownMenuBox(
                expanded = dosageUnitExpanded,
                onExpandedChange = { dosageUnitExpanded = !dosageUnitExpanded },
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    shape = RoundedCornerShape(16.dp),
                    value = selectedDosageUnit.getLocalizedName(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.form_dosage_unit)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .menuAnchor(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                    ),
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = dosageUnitExpanded)
                    }
                )

                ExposedDropdownMenu(
                    expanded = dosageUnitExpanded,
                    onDismissRequest = { dosageUnitExpanded = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                ) {
                    DosageUnit.values().filter { it != DosageUnit.NONE }.forEach { unit ->
                        DropdownMenuItem(
                            text = { Text(unit.getLocalizedName()) },
                            onClick = {
                                onDosageUnitChange(unit)
                                dosageUnitExpanded = false
                            },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Per-time doses list with aligned, equal-height (56.dp) time and dose containers
            val context = androidx.compose.ui.platform.LocalContext.current
            allDistinctTimesList.forEach { time ->
                val key = String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
                val timeStr = TimeFormatUtils.formatLocalTime(time, timeFormat, context = context)
                val currentVal = perTimeDosages[key] ?: (if (dosage.isNotBlank()) dosage else "")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        border = dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .width(105.dp)
                            .height(56.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = timeStr,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    val slotError = isDosageError && (key in invalidTimeSlotKeys || (currentVal.normalizeArabicDigits().toDoubleOrNull() ?: 0.0) <= 0.0)
                    val slotErrorMsg = if (slotError) {
                        stringResource(if (currentVal.isBlank()) R.string.form_error_dosage_required else R.string.form_error_dosage_invalid)
                    } else null
                    OutlinedTextField(
                        value = currentVal,
                        onValueChange = { newVal ->
                            val updated = perTimeDosages.toMutableMap()
                            updated[key] = newVal
                            onPerTimeDosagesChange(updated)
                        },
                        suffix = {
                            Text(
                                text = selectedDosageUnit.getLocalizedName(isPlural = (currentVal.normalizeArabicDigits().toDoubleOrNull() ?: 1.0) > 1.0),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        placeholder = { Text(if (dosage.isNotBlank()) dosage else "0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp),
                        singleLine = true,
                        isError = slotError,
                        supportingText = if (slotErrorMsg != null) {
                            { Text(text = slotErrorMsg, color = MaterialTheme.colorScheme.error) }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (slotError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = slotError),
                            errorBorderColor = MaterialTheme.colorScheme.error
                        )
                    )
                }
            }
        } else if (showSingleDosageRow) {
            // Single dose and unit row when different dosages is disabled
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    shape = RoundedCornerShape(16.dp),
                    value = dosage,
                    onValueChange = onDosageChange,
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 56.dp),
                    label = { Text(stringResource(R.string.form_dosage)) },
                    placeholder = { Text(stringResource(R.string.form_dosage_placeholder)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = isDosageError,
                    supportingText = if (isDosageError && !dosageErrorMessage.isNullOrBlank()) {
                        { Text(text = dosageErrorMessage, color = MaterialTheme.colorScheme.error) }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isDosageError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isDosageError),
                        errorBorderColor = MaterialTheme.colorScheme.error
                    ),
                    singleLine = true
                )

                ExposedDropdownMenuBox(
                    expanded = dosageUnitExpanded,
                    onExpandedChange = { dosageUnitExpanded = !dosageUnitExpanded },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        shape = RoundedCornerShape(16.dp),
                        value = selectedDosageUnit.getLocalizedName(),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.form_dosage_unit)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .menuAnchor(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFF1193D4),
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        ),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = dosageUnitExpanded)
                        }
                    )

                    ExposedDropdownMenu(
                        expanded = dosageUnitExpanded,
                        onDismissRequest = { dosageUnitExpanded = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    ) {
                        DosageUnit.values().filter { it != DosageUnit.NONE }.forEach { unit ->
                            DropdownMenuItem(
                                text = { Text(unit.getLocalizedName()) },
                                onClick = {
                                    onDosageUnitChange(unit)
                                    dosageUnitExpanded = false
                                },
                                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                            )
                        }
                    }
                }
            }

            // Quick fractional dose chips for discrete units (tablets, capsules, sachets, and scoops)
            if (selectedDosageUnit == DosageUnit.TABLET || selectedDosageUnit == DosageUnit.CAPSULE ||
                selectedDosageUnit == DosageUnit.SACHET || selectedDosageUnit == DosageUnit.SCOOP) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickDoses = listOf("0.5" to "½", "1" to "1", "1.5" to "1½", "2" to "2")
                    quickDoses.forEach { (value, label) ->
                        val isSelected = dosage.trim() == value
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onDosageChange(value) }
                        ) {
                            Row(
                                // Guard: Avoid fillMaxSize inside defaultMinSize(minHeight = ...) so quick-dose chips never expand in bounded parents
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp
                                    ),
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Guard: Day-of-week variable dosing toggle (e.g. Mon-Sat 1pc, Sun 0.5pc) available on all scheduled frequencies (#132)
        if (showDayOfWeekDosagesOption) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        val next = !hasDayOfWeekDosages
                        if (next && perDayDosages.isEmpty() && dosage.isNotBlank()) {
                            onPerDayDosagesChange((1..7).associate { it.toString() to dosage })
                        }
                        onHasDayOfWeekDosagesChange(next)
                    }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.med_day_of_week_dosages_toggle),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                )
                AppSwitch(
                    checked = hasDayOfWeekDosages,
                    onCheckedChange = { enabled ->
                        if (enabled && perDayDosages.isEmpty() && dosage.isNotBlank()) {
                            onPerDayDosagesChange((1..7).associate { it.toString() to dosage })
                        }
                        onHasDayOfWeekDosagesChange(enabled)
                    },
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            }

            if (hasDayOfWeekDosages) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (hasDifferentDosages && showDifferentDosagesOption) {
                        stringResource(R.string.med_day_of_week_dosages_override_note)
                    } else {
                        stringResource(R.string.med_day_of_week_dosages_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                val activeLocale = androidx.core.os.ConfigurationCompat.getLocales(
                    androidx.compose.ui.platform.LocalConfiguration.current
                )[0] ?: Locale.getDefault()

                val daysToShow = if (
                    (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) &&
                    selectedDaysOfWeek.isNotEmpty()
                ) {
                    selectedDaysOfWeek.distinct().sorted()
                } else {
                    (1..7).toList()
                }

                daysToShow.forEach { dayVal ->
                    val key = dayVal.toString()
                    val dayLabel = java.time.DayOfWeek.of(dayVal).getDisplayName(
                        java.time.format.TextStyle.SHORT,
                        activeLocale
                    )
                    val currentVal = perDayDosages[key] ?: (if (dosage.isNotBlank()) dosage else "")
                    val dayError = isDosageError && (key in invalidDayKeys || (currentVal.normalizeArabicDigits().toDoubleOrNull() ?: 0.0) <= 0.0)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .width(84.dp)
                                .height(56.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = dayLabel,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        val dayErrorMsg = if (dayError) {
                            stringResource(if (currentVal.isBlank()) R.string.form_error_dosage_required else R.string.form_error_dosage_invalid)
                        } else null
                        OutlinedTextField(
                            value = currentVal,
                            onValueChange = { newVal ->
                                val updated = perDayDosages.toMutableMap()
                                updated[key] = newVal
                                onPerDayDosagesChange(updated)
                            },
                            suffix = {
                                Text(
                                    text = selectedDosageUnit.getLocalizedName(isPlural = (currentVal.normalizeArabicDigits().toDoubleOrNull() ?: 1.0) > 1.0),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            placeholder = { Text(if (dosage.isNotBlank()) dosage else "0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 56.dp),
                            singleLine = true,
                            isError = dayError,
                            supportingText = if (dayErrorMsg != null) {
                                { Text(text = dayErrorMsg, color = MaterialTheme.colorScheme.error) }
                            } else null,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = if (dayError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                                unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = dayError),
                                errorBorderColor = MaterialTheme.colorScheme.error
                            )
                        )
                    }
                }
            }
        }
    }
}
