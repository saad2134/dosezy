/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Upcoming
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.data.model.normalizeArabicDigits
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalDateTime
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun ScheduleActionDialog(
    scheduleWithMedicine: ScheduleWithMedicine,
    currentUser: User?,
    timeFormat: TimeFormat = TimeFormat.SYSTEM,
    targetLocale: Locale = Locale.getDefault(),
    onTakeDose: () -> Unit,
    onTakeAdjustedDose: ((Double) -> Unit)? = null,
    onSkipDose: () -> Unit,
    onEditTime: (() -> Unit)? = null,
    onEditNote: () -> Unit,
    onUndoDose: () -> Unit,
    onDismiss: () -> Unit
) {
    val entry = scheduleWithMedicine.scheduleEntry
    val medicine = scheduleWithMedicine.medicine
    val baselineDosage = entry.dosage ?: medicine?.getDosageForDateTime(entry.scheduledDateTime) ?: medicine?.dosage
    var showDoseAdjuster by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId) { mutableStateOf(false) }
    var adjustedDoseText by androidx.compose.runtime.saveable.rememberSaveable(entry.entryId, baselineDosage) {
        mutableStateOf(baselineDosage?.let { DosageFormatUtils.formatStockQuantity(it) } ?: "")
    }
    val now = LocalDateTime.now()

    // Guard: Doses older than 48 hours are permanently locked to preserve medical record integrity before doctor visits (#109)
    val isLocked = entry.scheduledDateTime.isBefore(now.minusHours(48))

    val isTaken = entry.status == MedicationStatus.TAKEN_ON_TIME || entry.status == MedicationStatus.TAKEN_LATE
    val isSkipped = entry.status == MedicationStatus.SKIPPED
    val lateAfter = currentUser?.lateAfterMinutes ?: 180
    val missedAfter = currentUser?.missedAfterMinutes ?: 360
    val isPassed = now.isAfter(entry.scheduledDateTime)
    val isMissed = entry.status == MedicationStatus.MISSED || (!isTaken && !isSkipped && isPassed && TimeCalculationUtils.isMissed(
        entry.scheduledDateTime,
        now,
        missedAfter
    ))
    val isPartial = isTaken && (entry.doseNotes?.contains("[Partial Stock:") == true)
    // Guard: Only flag pending doses as late after lateAfter grace threshold elapses; prevents 1-minute-old pending doses from prematurely showing as Late (#BUG-SCHEDULE-LATE)
    val isLate = (entry.status == MedicationStatus.TAKEN_LATE && !isPartial) ||
            (!isTaken && !isSkipped && isPassed && !isMissed && TimeCalculationUtils.isLate(entry.scheduledDateTime, now, lateAfter, missedAfter))

    // Clear set of states: Taken, Late, Missed, Partial, Upcoming (plus Skipped) with distinct WCAG-AA accessible icon and colour
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val greenAccent = com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme)
    val (statusText, statusColor, statusIcon) = when {
        isPartial -> Triple(stringResource(R.string.status_partial), com.example.dosezy.ui.theme.DosezySemanticColors.cyanText(isDarkTheme), Icons.Default.PieChart)
        isTaken && !isLate -> Triple(stringResource(R.string.status_taken), greenAccent, Icons.Default.Done)
        isLate -> Triple(stringResource(R.string.status_late), com.example.dosezy.ui.theme.DosezySemanticColors.amberText(isDarkTheme), Icons.Default.HourglassTop)
        isMissed -> Triple(stringResource(R.string.status_missed), com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme), Icons.Default.Close)
        isSkipped -> Triple(stringResource(R.string.status_skipped), com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme), Icons.Default.FastForward)
        else -> Triple(stringResource(R.string.status_upcoming), com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme), Icons.Default.Upcoming)
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val formattedTime = TimeFormatUtils.formatTime(entry.scheduledDateTime, timeFormat, targetLocale, context)
    val formattedDate = entry.scheduledDateTime.toLocalDate().format(
        java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(targetLocale)
    )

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
                MedicineImage(
                    imageUri = medicine?.imageUri,
                    pillShape = medicine?.pillShape,
                    pillColor = medicine?.pillColor,
                    modifier = Modifier.size(52.dp)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    // Medication name on left, medicine note to its right with FlowRow wrapping
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = medicine?.medicationName ?: stringResource(R.string.form_med_name),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        if (!medicine?.notes.isNullOrBlank()) {
                            MedicationNoteChip(
                                note = medicine?.notes,
                                maxLines = 3,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                    val dosageStr = medicine?.getLocalizedDosageDisplay(
                        entry.scheduledDateTime.toLocalTime(),
                        entry.dosage,
                        dateTime = entry.scheduledDateTime
                    ) ?: ""
                    val dosageAndForm = DosageFormatUtils.formatDosageWithForm(
                        dosageDisplay = dosageStr,
                        formName = medicine?.medicationForm?.getLocalizedName()
                    )
                    if (dosageAndForm.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = dosageAndForm,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Date & Time on left, Status Badge on right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$formattedDate • $formattedTime",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Surface(
                        color = statusColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp),
                        border = dosezyStrongBorder(color = statusColor, width = 1.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = statusText,
                                color = statusColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Surface exact recorded intake timestamp inside dialog whenever taken (#188)
                val recordedTakenAt = entry.takenAt
                if (isTaken && recordedTakenAt != null) {
                    val formattedTakenAt = TimeFormatUtils.formatTakenAtDisplay(
                        scheduledDateTime = entry.scheduledDateTime,
                        takenAt = recordedTakenAt,
                        timeFormat = timeFormat,
                        locale = targetLocale,
                        context = context
                    )
                    Surface(
                        color = greenAccent.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        border = dosezyStrongBorder(color = greenAccent.copy(alpha = 0.35f), width = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = greenAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.dose_taken_at_format, formattedTakenAt),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Skip reason preview when dose was skipped with a clinical reason
                if (isSkipped && !entry.skipReason.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "⏭️ ${stringResource(R.string.status_skipped)}: ${entry.skipReason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Existing dose note preview cleanly formatted without raw debug brackets
                val displayNotes = DosageFormatUtils.formatDoseNoteForDisplay(entry.doseNotes)
                if (!displayNotes.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "💬 $displayNotes",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isPartial) Color(0xFF0284C7) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Guard: If locked (>48 hours), explain medical history preservation policy to the user (#109)
                if (isLocked) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = stringResource(R.string.schedule_dose_locked_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    // Action Buttons for Editable Entries (within 48 hours)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isTaken && !isSkipped) {
                            // Primary Take Dose Action (borderless in non-border mode, matching app primary buttons)
                            Button(
                                onClick = onTakeDose,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.schedule_action_take_dose),
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Secondary Adjust Dose & Take Action (allows one-off fractional/multi-unit adjustments #132)
                            if (onTakeAdjustedDose != null && medicine != null && baselineDosage != null && baselineDosage > 0.0 && medicine.dosageUnit != DosageUnit.NONE) {
                                if (!showDoseAdjuster) {
                                    Button(
                                        onClick = { showDoseAdjuster = true },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        border = dosezyStrongBorder(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.schedule_action_adjust_dose),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                } else {
                                    DoseAmountAdjusterPanel(
                                        doseText = adjustedDoseText,
                                        onDoseTextChange = { adjustedDoseText = it },
                                        scheduledDosage = baselineDosage,
                                        dosageUnit = medicine.dosageUnit
                                    )
                                    val parsedDose = adjustedDoseText.normalizeArabicDigits().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
                                    Button(
                                        enabled = parsedDose != null,
                                        onClick = { parsedDose?.let(onTakeAdjustedDose) },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.adjust_dose_confirm_button),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Secondary Skip Dose Action (borderless when Strong Borders is OFF, stroked when ON)
                            if (currentUser?.allowDoseSkipping == true) {
                                Button(
                                    onClick = onSkipDose,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    border = dosezyStrongBorder(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FastForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.schedule_action_skip_dose),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            // Optional Add/Edit Note Action (borderless when Strong Borders is OFF, stroked when ON)
                            if (currentUser?.allowDoseNotes == true) {
                                Button(
                                    onClick = onEditNote,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    border = dosezyStrongBorder(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.schedule_action_add_note),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        } else {
                            // Doses Already Taken or Skipped
                            if (isTaken && onEditTime != null) {
                                Button(
                                    onClick = onEditTime,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    border = dosezyStrongBorder(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.schedule_action_edit_time),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (currentUser?.allowDoseNotes == true) {
                                Button(
                                    onClick = onEditNote,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    border = dosezyStrongBorder(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.schedule_action_edit_note),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            // Undo action (borderless when Strong Borders is OFF, red stroke when ON)
                            if (currentUser?.allowDoseUndo == true) {
                                Button(
                                    onClick = onUndoDose,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Undo,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.schedule_action_undo_dose),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            DialogCancelButton(
                text = if (isLocked) stringResource(R.string.close) else stringResource(R.string.cancel),
                onClick = onDismiss
            )
        }
    )
}
