package com.example.dosezy.ui.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.text.input.KeyboardType
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.utils.DosageFormatUtils
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalDateTime
import java.time.LocalTime

enum class DoseTimeSelectionMode {
    JUST_NOW,
    SCHEDULED_TIME,
    CUSTOM_TIME
}

@OptIn(ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun RecordDoseTimeDialog(
    entry: ScheduleEntry,
    medicineName: String,
    timeFormat: TimeFormat = TimeFormat.SYSTEM,
    allowDoseNotes: Boolean = false,
    allowDoseAdjustment: Boolean = false,
    scheduledDosage: Double? = null,
    dosageUnit: DosageUnit? = null,
    isPrnMode: Boolean = false,
    isEditingTimestamp: Boolean = false,
    initialCustomDateTime: LocalDateTime? = null,
    onConfirmWithDosage: ((LocalDateTime, String?, Double?) -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (LocalDateTime, String?) -> Unit = { _, _ -> }
) {
    val now = androidx.compose.runtime.saveable.rememberSaveable(entry.entryId) { LocalDateTime.now().toString() }.let {
        runCatching { LocalDateTime.parse(it) }.getOrDefault(LocalDateTime.now())
    }
    val scheduledTime = entry.scheduledDateTime
    // Guard: Past scheduled entries default to scheduled time; PRN logging/editing always allows Just Now and Custom Date/Time (#109, #199)
    val isPastEntry = remember(entry.entryId, isPrnMode) { !isPrnMode && scheduledTime.toLocalDate().isBefore(java.time.LocalDate.now()) }
    val today = remember(entry.entryId) { java.time.LocalDate.now() }
    val yesterday = remember(today) { today.minusDays(1) }

    var selectedMode by androidx.compose.runtime.saveable.rememberSaveable(
        entry.entryId,
        stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(DoseTimeSelectionMode.JUST_NOW)
    ) {
        mutableStateOf(
            when {
                isEditingTimestamp || initialCustomDateTime != null -> DoseTimeSelectionMode.CUSTOM_TIME
                isPastEntry -> DoseTimeSelectionMode.SCHEDULED_TIME
                else -> DoseTimeSelectionMode.JUST_NOW
            }
        )
    }
    var doseNote by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId) { mutableStateOf("") }
    var isAdjustingDose by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId) { mutableStateOf(false) }
    var adjustedDoseText by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId, scheduledDosage) {
        mutableStateOf(scheduledDosage?.let { DosageFormatUtils.formatStockQuantity(it) } ?: "")
    }

    var customDate by androidx.compose.runtime.saveable.rememberSaveable(
        entry.entryId,
        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalDateSaver
    ) {
        mutableStateOf(initialCustomDateTime?.toLocalDate() ?: if (isPrnMode) today else scheduledTime.toLocalDate())
    }

    var customTime by androidx.compose.runtime.saveable.rememberSaveable(
        entry.entryId,
        stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeSaver
    ) {
        mutableStateOf(
            initialCustomDateTime?.toLocalTime()
                ?: if (isPrnMode) now.toLocalTime()
                else if (scheduledTime.isBefore(now)) scheduledTime.toLocalTime() else now.toLocalTime()
        )
    }

    var showGridTimePicker by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId) { mutableStateOf(false) }

    fun showTimePicker() {
        showGridTimePicker = true
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val resolvedTimeFormat = TimeFormatUtils.resolve(timeFormat, context)
    val activeLocale = androidx.core.os.ConfigurationCompat.getLocales(
        androidx.compose.ui.platform.LocalConfiguration.current
    )[0] ?: java.util.Locale.getDefault()
    val formattedNow = TimeFormatUtils.formatTime(now, resolvedTimeFormat, activeLocale, context)
    val formattedScheduled = TimeFormatUtils.formatTime(scheduledTime, resolvedTimeFormat, activeLocale, context)
    val formattedCustom = TimeFormatUtils.formatLocalTime(customTime, resolvedTimeFormat, activeLocale, context)
    val customDateLabel = when (customDate) {
        today -> stringResource(R.string.btn_jump_to_today)
        yesterday -> stringResource(R.string.home_yesterday_badge)
        else -> TimeFormatUtils.formatStandardDate(customDate, activeLocale, includeYear = customDate.year != today.year)
    }
    val customOptionTitle = if (isPrnMode) {
        stringResource(R.string.record_dose_time_custom_datetime, customDateLabel, formattedCustom)
    } else {
        stringResource(R.string.record_dose_time_custom, formattedCustom)
    }
    val isFuturePrnSelection = isPrnMode &&
        selectedMode == DoseTimeSelectionMode.CUSTOM_TIME &&
        com.example.dosezy.utils.FormStateSavers.isFuturePrnDateTime(customDate.atTime(customTime))

    AlertDialog(
        onDismissRequest = onDismiss,
        tonalElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Header icon (Squircle frame)
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(
                            if (isEditingTimestamp) R.string.record_dose_edit_time_title else R.string.record_dose_time_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.record_dose_time_subtitle, medicineName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Option 1: Just Now (valid for today's scheduled doses and PRN intake/edits)
                if (!isPastEntry) {
                    DoseTimeOptionCard(
                        title = stringResource(R.string.record_dose_time_just_now, formattedNow),
                        isSelected = selectedMode == DoseTimeSelectionMode.JUST_NOW,
                        onClick = { selectedMode = DoseTimeSelectionMode.JUST_NOW }
                    )
                }

                // Option 2: Scheduled Time (omitted for ad-hoc PRN doses)
                if (!isPrnMode) {
                    DoseTimeOptionCard(
                        title = stringResource(R.string.record_dose_time_scheduled, formattedScheduled),
                        isSelected = selectedMode == DoseTimeSelectionMode.SCHEDULED_TIME,
                        onClick = { selectedMode = DoseTimeSelectionMode.SCHEDULED_TIME }
                    )
                }

                // Option 3: Custom Time (with Date selection for PRN backdating #199)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    },
                    border = if (com.example.dosezy.ui.theme.LocalStrongBorders.current) {
                        if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) {
                            androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            dosezyStrongBorder(width = 1.dp)
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedMode = DoseTimeSelectionMode.CUSTOM_TIME }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                RadioButton(
                                    selected = selectedMode == DoseTimeSelectionMode.CUSTOM_TIME,
                                    onClick = { selectedMode = DoseTimeSelectionMode.CUSTOM_TIME }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = customOptionTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selectedMode == DoseTimeSelectionMode.CUSTOM_TIME) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            TextButton(
                                onClick = { showTimePicker() },
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.record_dose_time_select),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (isPrnMode) {
                            val isOtherDate = customDate != today && customDate != yesterday
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PrnDatePresetChip(
                                    label = stringResource(R.string.btn_jump_to_today),
                                    isSelected = selectedMode == DoseTimeSelectionMode.CUSTOM_TIME && customDate == today,
                                    onClick = {
                                        customDate = today
                                        selectedMode = DoseTimeSelectionMode.CUSTOM_TIME
                                    }
                                )
                                PrnDatePresetChip(
                                    label = stringResource(R.string.home_yesterday_badge),
                                    isSelected = selectedMode == DoseTimeSelectionMode.CUSTOM_TIME && customDate == yesterday,
                                    onClick = {
                                        customDate = yesterday
                                        selectedMode = DoseTimeSelectionMode.CUSTOM_TIME
                                    }
                                )
                                PrnDatePresetChip(
                                    label = stringResource(R.string.record_dose_date_pick),
                                    icon = Icons.Default.CalendarMonth,
                                    isSelected = selectedMode == DoseTimeSelectionMode.CUSTOM_TIME && isOtherDate,
                                    onClick = {
                                        val picker = android.app.DatePickerDialog(
                                            context,
                                            { _, y, m, d ->
                                                customDate = java.time.LocalDate.of(y, m + 1, d)
                                                selectedMode = DoseTimeSelectionMode.CUSTOM_TIME
                                            },
                                            customDate.year,
                                            customDate.monthValue - 1,
                                            customDate.dayOfMonth
                                        )
                                        // Guard: Prevent picking future dates for retrospective PRN logging (#199)
                                        picker.datePicker.maxDate = System.currentTimeMillis()
                                        picker.show()
                                    }
                                )
                            }
                        }
                    }
                }

                if (isFuturePrnSelection) {
                    Text(
                        text = stringResource(R.string.record_dose_time_future_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                if (!isEditingTimestamp && allowDoseAdjustment && scheduledDosage != null && scheduledDosage > 0.0 && dosageUnit != null && dosageUnit != DosageUnit.NONE) {
                    Spacer(modifier = Modifier.height(6.dp))
                    if (!isAdjustingDose) {
                        val plannedFormatted = DosageFormatUtils.formatLocalizedDosageDisplay(scheduledDosage, dosageUnit)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                            border = dosezyStrongBorder(width = 1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isAdjustingDose = true }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.adjust_dose_planned_row, plannedFormatted),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                TextButton(onClick = { isAdjustingDose = true }) {
                                    Text(
                                        text = stringResource(R.string.adjust_dose_button_short),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    } else {
                        DoseAmountAdjusterPanel(
                            doseText = adjustedDoseText,
                            onDoseTextChange = { adjustedDoseText = it },
                            scheduledDosage = scheduledDosage,
                            dosageUnit = dosageUnit
                        )
                    }
                }

                if (!isEditingTimestamp && allowDoseNotes) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = doseNote,
                        onValueChange = { if (it.length <= 250) doseNote = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.dialog_dose_note_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = dosezyFieldUnfocusedBorderColor()
                        )
                    )
                }
            }
        },
        confirmButton = {
            val parsedAdjusted = if (!isEditingTimestamp && isAdjustingDose && scheduledDosage != null) {
                adjustedDoseText.normalizeArabicDigits().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            } else {
                scheduledDosage
            }
            val canConfirmDose = (!isAdjustingDose || isEditingTimestamp || parsedAdjusted != null) && !isFuturePrnSelection
            Button(
                enabled = canConfirmDose,
                onClick = {
                    val resolvedDateTime = when (selectedMode) {
                        DoseTimeSelectionMode.JUST_NOW -> LocalDateTime.now()
                        DoseTimeSelectionMode.SCHEDULED_TIME -> entry.scheduledDateTime
                        DoseTimeSelectionMode.CUSTOM_TIME -> {
                            if (isPrnMode) {
                                customDate.atTime(customTime)
                            } else {
                                // Guard: Pass live LocalDateTime.now() on confirm so dialogs opened right before midnight resolve post-midnight rollover accurately
                                com.example.dosezy.utils.FormStateSavers.resolveCustomDoseDateTime(
                                    scheduledDateTime = entry.scheduledDateTime,
                                    customTime = customTime,
                                    now = LocalDateTime.now()
                                )
                            }
                        }
                    }
                    val trimmedNote = if (isEditingTimestamp) null else doseNote.trim().takeIf { it.isNotBlank() }
                    val doseOverride = if (
                        !isEditingTimestamp &&
                        isAdjustingDose &&
                        scheduledDosage != null &&
                        parsedAdjusted != null &&
                        kotlin.math.abs(parsedAdjusted - scheduledDosage) > 0.0001
                    ) {
                        parsedAdjusted
                    } else {
                        null
                    }
                    if (onConfirmWithDosage != null) {
                        onConfirmWithDosage(resolvedDateTime, trimmedNote, doseOverride)
                    } else {
                        onConfirm(resolvedDateTime, trimmedNote)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(
                    text = stringResource(
                        if (isEditingTimestamp) R.string.record_dose_edit_time_confirm else R.string.record_dose_time_confirm
                    ),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            DialogCancelButton(onClick = onDismiss)
        }
    )

    if (showGridTimePicker) {
        GridTimePickerDialog(
            initialTime = customTime,
            timeFormat = timeFormat,
            onTimeSelected = { newTime ->
                customTime = newTime
                selectedMode = DoseTimeSelectionMode.CUSTOM_TIME
                showGridTimePicker = false
            },
            onDismiss = { showGridTimePicker = false }
        )
    }
}

@Composable
private fun PrnDatePresetChip(
    label: String,
    isSelected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = if (com.example.dosezy.ui.theme.LocalStrongBorders.current) {
            if (isSelected) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            } else {
                dosezyStrongBorder(width = 1.dp)
            }
        } else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DoseTimeOptionCard(
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        },
        border = if (com.example.dosezy.ui.theme.LocalStrongBorders.current) {
            if (isSelected) {
                androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            } else {
                dosezyStrongBorder(width = 1.dp)
            }
        } else null,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Reusable ad-hoc dose quantity editor shared across intake confirmation dialogs (#132).
 */
@Composable
fun DoseAmountAdjusterPanel(
    doseText: String,
    onDoseTextChange: (String) -> Unit,
    scheduledDosage: Double,
    dosageUnit: DosageUnit,
    modifier: Modifier = Modifier
) {
    val parsedValue = doseText.normalizeArabicDigits().toDoubleOrNull()
    val isInvalid = parsedValue == null || !parsedValue.isFinite() || parsedValue <= 0.0
    val plannedFormatted = DosageFormatUtils.formatLocalizedDosageDisplay(scheduledDosage, dosageUnit)

    val isDiscreteCountable = dosageUnit == DosageUnit.TABLET ||
        dosageUnit == DosageUnit.CAPSULE ||
        dosageUnit == DosageUnit.SACHET ||
        dosageUnit == DosageUnit.SCOOP

    val presets: List<Pair<String, String>> = if (isDiscreteCountable) {
        listOf("0.5" to "½", "1" to "1", "1.5" to "1½", "2" to "2")
    } else {
        listOf(0.5 to "½×", 1.0 to "1×", 1.5 to "1.5×", 2.0 to "2×").map { (mult, label) ->
            DosageFormatUtils.formatStockQuantity(scheduledDosage * mult) to label
        }.distinctBy { it.first }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder(width = 1.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.adjust_dose_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                ) {
                    Text(
                        text = stringResource(R.string.adjust_dose_planned_badge, plannedFormatted),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedTextField(
                value = doseText,
                onValueChange = onDoseTextChange,
                singleLine = true,
                isError = isInvalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                suffix = {
                    Text(
                        text = dosageUnit.getLocalizedName(isPlural = (parsedValue ?: 1.0) > 1.0),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                placeholder = { Text(DosageFormatUtils.formatStockQuantity(scheduledDosage)) },
                supportingText = if (isInvalid) {
                    { Text(text = stringResource(R.string.form_error_dosage_invalid), color = MaterialTheme.colorScheme.error) }
                } else null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = if (isInvalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isInvalid),
                    errorBorderColor = MaterialTheme.colorScheme.error
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { (presetVal, label) ->
                    val presetNum = presetVal.normalizeArabicDigits().toDoubleOrNull()
                    val isSelected = parsedValue != null && presetNum != null && kotlin.math.abs(parsedValue - presetNum) < 0.001
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
                        border = if (com.example.dosezy.ui.theme.LocalStrongBorders.current) {
                            if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else dosezyStrongBorder(width = 1.dp)
                        } else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onDoseTextChange(presetVal) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
