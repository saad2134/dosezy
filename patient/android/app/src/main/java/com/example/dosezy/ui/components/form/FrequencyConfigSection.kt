/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import com.example.dosezy.ui.components.AppSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.example.dosezy.data.model.normalizeArabicDigits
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.data.model.normalizeArabicDigits

// Guard: Preserve explicit custom PRN interval entry state across empty Backspace edits so clearing a digit never collapses the input field
internal data class PrnIntervalChipState(
    val isNone: Boolean,
    val is4h: Boolean,
    val is6h: Boolean,
    val is8h: Boolean,
    val isCustomPrn: Boolean,
    val showHoursInput: Boolean
)

internal fun resolvePrnIntervalChipState(
    intervalHoursText: String,
    isCustomMode: Boolean
): PrnIntervalChipState {
    val parsed = intervalHoursText.normalizeArabicDigits().toIntOrNull()
    val isNone = !isCustomMode && (intervalHoursText.isBlank() || parsed == 0)
    val is4h = !isCustomMode && parsed == 4
    val is6h = !isCustomMode && parsed == 6
    val is8h = !isCustomMode && parsed == 8
    val isCustomPrn = isCustomMode || (!isNone && !is4h && !is6h && !is8h)
    return PrnIntervalChipState(
        isNone = isNone,
        is4h = is4h,
        is6h = is6h,
        is8h = is8h,
        isCustomPrn = isCustomPrn,
        showHoursInput = isCustomMode || !isNone
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrequencyConfigSection(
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
    modifier: Modifier = Modifier,
    isFrequencyError: Boolean = false,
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
    stateKey: Any? = null,
    scheduledTimesCount: Int = 1
) {
    var frequencyExpanded by remember { mutableStateOf(false) }

    // Guard: Intercept back navigation when frequency dropdown is expanded so back press closes menu instead of exiting medication form (#BUG-FORM-BACK-DROPDOWN)
    BackHandler(enabled = frequencyExpanded) {
        frequencyExpanded = false
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Frequency Dropdown
        Text(
            text = stringResource(R.string.form_frequency),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 6.dp)
        )

        ExposedDropdownMenuBox(
            expanded = frequencyExpanded,
            onExpandedChange = { frequencyExpanded = !frequencyExpanded }
        ) {
            OutlinedTextField(
                shape = RoundedCornerShape(16.dp),
                value = selectedFrequency.getLocalizedName(),
                onValueChange = {},
                readOnly = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .menuAnchor(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF1193D4),
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                ),
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = frequencyExpanded)
                }
            )

            ExposedDropdownMenu(
                expanded = frequencyExpanded,
                onDismissRequest = { frequencyExpanded = false },
                modifier = Modifier.background(MaterialTheme.colorScheme.surface)
            ) {
                FrequencyPattern.values().forEach { frequency ->
                    DropdownMenuItem(
                        text = { Text(frequency.getLocalizedName()) },
                        onClick = {
                            onFrequencyChange(frequency)
                            frequencyExpanded = false
                        },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                    )
                }
            }
        }

        // Specific frequency configurations
        if (selectedFrequency == FrequencyPattern.AS_NEEDED) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.freq_as_needed_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.freq_as_needed_interval_title),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 2.dp)
            )
            Text(
                text = stringResource(R.string.freq_as_needed_interval_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            // Guard: Interval preset chips with squircle corners (None, 4h, 6h, 8h, Custom) keyed by phase identity so switching multi-phase tabs never leaks PRN custom mode (#142, #132)
            val currentIntervalInt = asNeededIntervalHoursText.normalizeArabicDigits().toIntOrNull()
            var isCustomIntervalSelected by remember(selectedFrequency, stateKey) {
                mutableStateOf(
                    currentIntervalInt != null &&
                        currentIntervalInt > 0 &&
                        currentIntervalInt !in listOf(4, 6, 8)
                )
            }
            val prnState = resolvePrnIntervalChipState(asNeededIntervalHoursText, isCustomIntervalSelected)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple(stringResource(R.string.freq_as_needed_interval_none), prnState.isNone) {
                        isCustomIntervalSelected = false
                        onAsNeededIntervalHoursChange("")
                    },
                    Triple(stringResource(R.string.freq_as_needed_interval_4h), prnState.is4h) {
                        isCustomIntervalSelected = false
                        onAsNeededIntervalHoursChange("4")
                    },
                    Triple(stringResource(R.string.freq_as_needed_interval_6h), prnState.is6h) {
                        isCustomIntervalSelected = false
                        onAsNeededIntervalHoursChange("6")
                    },
                    Triple(stringResource(R.string.freq_as_needed_interval_8h), prnState.is8h) {
                        isCustomIntervalSelected = false
                        onAsNeededIntervalHoursChange("8")
                    },
                    Triple(stringResource(R.string.freq_cycle_preset_custom), prnState.isCustomPrn) {
                        isCustomIntervalSelected = true
                        if (asNeededIntervalHoursText.isBlank() || currentIntervalInt == 0) {
                            onAsNeededIntervalHoursChange("3")
                        }
                    }
                ).forEach { (label, isSelected, onClick) ->
                    Surface(
                        onClick = { onClick() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (prnState.showHoursInput) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = asNeededIntervalHoursText,
                    onValueChange = {
                        if (it.all { c -> c.isDigit() }) {
                            isCustomIntervalSelected = true
                            onAsNeededIntervalHoursChange(it)
                        }
                    },
                    label = { Text(stringResource(R.string.freq_as_needed_interval_hours_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onAsNeededNotifyEligibleChange(!asNeededNotifyEligible) }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.freq_as_needed_notify_eligible),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    AppSwitch(
                        checked = asNeededNotifyEligible,
                        onCheckedChange = onAsNeededNotifyEligibleChange,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (selectedFrequency == FrequencyPattern.CYCLICAL) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.freq_cyclical_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.cycle_presets_label),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            // Guard: Preset chips with squircle corners (21/7, 24/4, Custom) (#141)
            val cycleActiveInt = cycleActiveDaysText.normalizeArabicDigits().toIntOrNull()
            val cycleRestInt = cycleRestDaysText.normalizeArabicDigits().toIntOrNull()
            val is21_7 = cycleActiveInt == 21 && cycleRestInt == 7
            val is24_4 = cycleActiveInt == 24 && cycleRestInt == 4
            val isCustomCycle = !is21_7 && !is24_4

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(stringResource(R.string.freq_cycle_preset_21_7), is21_7) {
                        onCycleActiveDaysChange("21")
                        onCycleRestDaysChange("7")
                    },
                    Triple(stringResource(R.string.freq_cycle_preset_24_4), is24_4) {
                        onCycleActiveDaysChange("24")
                        onCycleRestDaysChange("4")
                    },
                    Triple(stringResource(R.string.freq_cycle_preset_custom), isCustomCycle) {
                        // User can directly edit the text fields below
                    }
                ).forEach { (label, isSelected, onClick) ->
                    Surface(
                        onClick = { onClick() },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            val isActiveDaysError = isFrequencyError &&
                (cycleActiveDaysText.normalizeArabicDigits().toIntOrNull()?.let { it <= 0 } ?: true)
            val isRestDaysError = isFrequencyError &&
                (cycleRestDaysText.normalizeArabicDigits().toIntOrNull()?.let { it < 0 } ?: true)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = cycleActiveDaysText,
                    onValueChange = { if (it.all { c -> c.isDigit() }) onCycleActiveDaysChange(it) },
                    label = { Text(stringResource(R.string.freq_cycle_active_days)) },
                    isError = isActiveDaysError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isActiveDaysError),
                        errorBorderColor = MaterialTheme.colorScheme.error
                    )
                )
                OutlinedTextField(
                    value = cycleRestDaysText,
                    onValueChange = { if (it.all { c -> c.isDigit() }) onCycleRestDaysChange(it) },
                    label = { Text(stringResource(R.string.freq_cycle_rest_days)) },
                    isError = isRestDaysError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 56.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isRestDaysError),
                        errorBorderColor = MaterialTheme.colorScheme.error
                    )
                )
            }
        }

        if (selectedFrequency == FrequencyPattern.EVERY_X_HOURS) {
            val parsedMins = com.example.dosezy.ui.components.parseIntervalHoursToMinutes(intervalHoursText)
            val isHoursError = isFrequencyError && parsedMins == null
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = intervalHoursText,
                onValueChange = { raw ->
                    // Guard: Normalize comma and Arabic decimal separator U+066B alongside Arabic-Indic digits
                    val normalized = raw.replace(',', '.').replace('\u066B', '.')
                    if (normalized.count { it == '.' } <= 1 && normalized.all { c -> c.isDigit() || c == '.' }) {
                        onIntervalHoursChange(normalized)
                    }
                },
                label = { Text(stringResource(R.string.interval_hours_label)) },
                isError = isHoursError,
                supportingText = {
                    val helperText = when {
                        parsedMins != null && parsedMins % 60 != 0 -> {
                            val h = parsedMins / 60
                            val m = parsedMins % 60
                            if (h > 0) stringResource(R.string.interval_hours_breakdown_hm, h, m, parsedMins)
                            else stringResource(R.string.interval_hours_breakdown_m, parsedMins)
                        }
                        else -> stringResource(R.string.interval_hours_decimal_hint)
                    }
                    Text(
                        text = helperText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isHoursError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF1193D4),
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isHoursError),
                    errorBorderColor = MaterialTheme.colorScheme.error
                )
            )
        }

        if (selectedFrequency == FrequencyPattern.EVERY_X_DAYS) {
            val isDaysIntervalError = isFrequencyError &&
                (intervalDaysText.normalizeArabicDigits().toIntOrNull()?.let { it <= 0 } ?: true)
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = intervalDaysText,
                onValueChange = { if (it.all { c -> c.isDigit() }) onIntervalDaysChange(it) },
                label = { Text(stringResource(R.string.interval_days_label)) },
                isError = isDaysIntervalError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF1193D4),
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isDaysIntervalError),
                    errorBorderColor = MaterialTheme.colorScheme.error
                )
            )
        }

        val daysOfWeekNames = listOf(
            stringResource(R.string.day_mon),
            stringResource(R.string.day_tue),
            stringResource(R.string.day_wed),
            stringResource(R.string.day_thu),
            stringResource(R.string.day_fri),
            stringResource(R.string.day_sat),
            stringResource(R.string.day_sun)
        )

        if (selectedFrequency == FrequencyPattern.CUSTOM) {
            Spacer(modifier = Modifier.height(14.dp))
            OutlinedTextField(
                value = intervalWeeksText,
                onValueChange = { if (it.all { c -> c.isDigit() }) onIntervalWeeksChange(it) },
                label = { Text(stringResource(R.string.custom_recurrence_interval_label)) },
                isError = isFrequencyError && (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 0) < 1,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF1193D4),
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(
                        isError = isFrequencyError && (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 0) < 1
                    ),
                    errorBorderColor = MaterialTheme.colorScheme.error
                )
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.form_select_days_week),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                daysOfWeekNames.forEachIndexed { index, name ->
                    val dayValue = index + 1
                    val isSelected = selectedDaysOfWeek.contains(dayValue)
                    Surface(
                        onClick = {
                            onDaysOfWeekChange(
                                if (isSelected) selectedDaysOfWeek - dayValue else selectedDaysOfWeek + dayValue
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = name,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        if (selectedFrequency == FrequencyPattern.WEEKLY) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.form_select_days_week),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                daysOfWeekNames.forEachIndexed { index, name ->
                    val dayValue = index + 1
                    val isSelected = selectedDaysOfWeek.contains(dayValue)
                    Surface(
                        onClick = {
                            onDaysOfWeekChange(
                                if (isSelected) selectedDaysOfWeek - dayValue else selectedDaysOfWeek + dayValue
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = name,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            // Guard: Clarify that medication will only be scheduled on highlighted days of the week (#134)
            Text(
                text = stringResource(R.string.freq_weekly_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (selectedFrequency == FrequencyPattern.MONTHLY) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.form_select_days_month),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            val rows = (1..31).chunked(7)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                rows.forEach { rowDays ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        rowDays.forEach { day ->
                            val isSelected = selectedDaysOfMonth.contains(day)
                            Surface(
                                onClick = {
                                    onDaysOfMonthChange(
                                        if (isSelected) selectedDaysOfMonth - day else selectedDaysOfMonth + day
                                    )
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = if (isSelected) null else dosezyStrongBorder(width = 1.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "$day",
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        if (rowDays.size < 7) {
                            repeat(7 - rowDays.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Rolling intake interval switch for interval-compatible regimens (#119)
        // Guard: Hide rolling switch for EVERY_X_DAYS when multiple daily slots are configured to prevent same-day dose loss
        if (selectedFrequency == FrequencyPattern.DAILY ||
            selectedFrequency == FrequencyPattern.EVERY_X_HOURS ||
            (selectedFrequency == FrequencyPattern.EVERY_X_DAYS && scheduledTimesCount <= 1)
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onRollingIntervalChange(!isRollingInterval) }
                    .padding(vertical = 4.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.freq_rolling_interval_title),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.freq_rolling_interval_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppSwitch(
                    checked = isRollingInterval,
                    onCheckedChange = onRollingIntervalChange,
                    checkedTrackColor = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
