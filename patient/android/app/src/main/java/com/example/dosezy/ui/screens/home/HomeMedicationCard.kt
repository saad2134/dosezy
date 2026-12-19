/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.getLocalizedName
import com.example.dosezy.ui.components.EqualHeightTrailingRow
import com.example.dosezy.ui.components.MedicationNoteChip
import com.example.dosezy.ui.components.MedicationStockBadge
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.DosageFormatUtils
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.utils.TimeFormatUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeMedicationCard(
    scheduleWithMedicine: ScheduleWithMedicine,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    onMarkAsTaken: (String) -> Unit,
    onMarkAsLate: (String) -> Unit,
    onUndo: (String) -> Unit = {},
    onSkip: (String) -> Unit = {},
    onEditNote: (String) -> Unit = {},
    onOpenActionDialog: (String) -> Unit = {}
) {
    val entry = scheduleWithMedicine.scheduleEntry
    val medicine = scheduleWithMedicine.medicine
    val isTaken = entry.status == MedicationStatus.TAKEN_ON_TIME ||
            entry.status == MedicationStatus.TAKEN_LATE
    val isSkipped = entry.status == MedicationStatus.SKIPPED

    val lateAfter = currentUser?.lateAfterMinutes ?: 180
    val missedAfter = currentUser?.missedAfterMinutes ?: 360

    val isPassed = currentDateTime.isAfter(entry.scheduledDateTime)

    // Calculate isMissed dynamically if it passed the threshold, in addition to DB status
    val isMissed = entry.status == MedicationStatus.MISSED || (!isTaken && !isSkipped && isPassed && TimeCalculationUtils.isMissed(
        entry.scheduledDateTime,
        currentDateTime,
        missedAfter
    ))

    // Calculate if it's currently late (only for pending medications)
    val isLate = !isTaken && !isSkipped && !isMissed && isPassed && TimeCalculationUtils.isLate(
        entry.scheduledDateTime,
        currentDateTime,
        lateAfter,
        missedAfter
    )

    val orangeColor = Color(0xFFF97316)

    // Determine button properties
    val buttonText = when {
        isTaken -> stringResource(R.string.home_action_taken)
        isSkipped -> stringResource(R.string.home_action_skipped)
        isMissed -> stringResource(R.string.home_action_missed)
        isLate -> stringResource(R.string.home_action_mark_late)
        else -> stringResource(R.string.home_action_take)
    }

    val buttonColor = when {
        isTaken || isSkipped -> MaterialTheme.colorScheme.surfaceVariant
        isMissed -> MaterialTheme.colorScheme.error
        isLate -> orangeColor
        else -> MaterialTheme.colorScheme.primary
    }

    val textColor = when {
        isTaken || isSkipped -> MaterialTheme.colorScheme.onSurfaceVariant
        isMissed -> MaterialTheme.colorScheme.onError
        isLate -> Color.White
        else -> MaterialTheme.colorScheme.onPrimary
    }

    // Guard: Allow users to take missed doses directly regardless of allowDoseUndo setting, and allow tapping Taken/Skipped when either undo or dose notes is enabled (#105)
    val enabled = when {
        isTaken || isSkipped -> (currentUser?.allowDoseUndo == true) || (currentUser?.allowDoseNotes == true)
        isMissed -> true
        else -> true
    }

    val showSkipButton = currentUser?.allowDoseSkipping == true && !isTaken && !isSkipped
    val formattedDoseNote = com.example.dosezy.utils.DosageFormatUtils.formatDoseNoteForDisplay(entry.doseNotes)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
        border = dosezyStrongBorder()
    ) {
        EqualHeightTrailingRow(
            trailingWidth = 120.dp,
            trailingSpacing = 16.dp,
            minRowHeight = if (showSkipButton) 90.dp else 48.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            mainContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Medicine icon with pill visual support
                    MedicineImage(
                        imageUri = medicine?.imageUri,
                        pillShape = medicine?.pillShape,
                        pillColor = medicine?.pillColor,
                        modifier = Modifier.size(64.dp)
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    // Medication info
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // 1. Name & medicine note alongside with wrapping
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = medicine?.medicationName ?: stringResource(R.string.unknown_medicine),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                            if (!medicine?.notes.isNullOrBlank()) {
                                MedicationNoteChip(
                                    note = medicine?.notes,
                                    maxLines = 2,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                        }

                        // 2. Qty / Dosage + optional medication form (#189)
                        val dosageStr = medicine?.getLocalizedDosageDisplay(
                            entry.scheduledDateTime.toLocalTime(),
                            entry.dosage,
                            dateTime = entry.scheduledDateTime
                        )
                        val dosageAndForm = if (medicine == null) {
                            stringResource(R.string.unknown_dosage)
                        } else {
                            DosageFormatUtils.formatDosageWithForm(
                                dosageDisplay = dosageStr ?: "",
                                formName = medicine.medicationForm?.getLocalizedName()
                            )
                        }
                        if (dosageAndForm.isNotBlank()) {
                            Text(
                                text = dosageAndForm,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 2b. Surface recorded custom/actual intake time when distinct from scheduled slot (#188)
                        val recordedTakenAt = entry.takenAt
                        if (isTaken && recordedTakenAt != null && TimeFormatUtils.hasDistinctTakenAt(entry.scheduledDateTime, recordedTakenAt)) {
                            val context = LocalContext.current
                            val targetLocale = LocaleHelper.getLocale(currentUser?.language ?: Language.SYSTEM)
                            val formattedTakenAt = TimeFormatUtils.formatTakenAtDisplay(
                                scheduledDateTime = entry.scheduledDateTime,
                                takenAt = recordedTakenAt,
                                timeFormat = currentUser?.timeFormat ?: TimeFormat.SYSTEM,
                                locale = targetLocale,
                                context = context
                            )
                            Surface(
                                color = Color(0xFF10B981).copy(alpha = 0.12f),
                                shape = RoundedCornerShape(8.dp),
                                border = dosezyStrongBorder(color = Color(0xFF10B981).copy(alpha = 0.35f), width = 0.75.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.dose_taken_at_format, formattedTakenAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        // 3. Refill warning / stock badge
                        medicine?.currentStock?.let { stock ->
                            val doseAmount = medicine.getStockDeductionAmount(entry.scheduledDateTime.toLocalTime(), entry.dosage, dateTime = entry.scheduledDateTime)
                            MedicationStockBadge(
                                currentStock = stock,
                                doseAmount = doseAmount,
                                refillThreshold = medicine.refillThreshold,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            },
            trailingContent = {
                // Action button area: Take/Taken/Skipped takes full height (or 50-50 with Skip) and displays skip reason or dose note inside
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .width(120.dp)
                        .fillMaxHeight()
                ) {
                    Button(
                        onClick = {
                            when {
                                isTaken || isSkipped -> {
                                    val allowUndo = currentUser?.allowDoseUndo == true
                                    val allowNotes = currentUser?.allowDoseNotes == true
                                    when {
                                        allowUndo && allowNotes -> onOpenActionDialog(entry.entryId)
                                        allowNotes -> onEditNote(entry.entryId)
                                        allowUndo -> onUndo(entry.entryId)
                                    }
                                }
                                isMissed -> {
                                    // Guard: Route missed doses to onMarkAsTaken rather than onUndo to prevent infinite loop where dynamic check immediately re-marks missed (#105)
                                    onMarkAsTaken(entry.entryId)
                                }
                                isLate -> onMarkAsLate(entry.entryId)
                                else -> onMarkAsTaken(entry.entryId)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = buttonColor,
                            contentColor = textColor,
                            disabledContainerColor = buttonColor.copy(alpha = 0.5f),
                            disabledContentColor = textColor.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.onSurface),
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = buttonText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            if (isSkipped && !entry.skipReason.isNullOrBlank()) {
                                Text(
                                    text = "⏭️ ${entry.skipReason}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = textColor.copy(alpha = 0.9f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            if (!formattedDoseNote.isNullOrBlank()) {
                                Text(
                                    text = "💬 $formattedDoseNote",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = textColor.copy(alpha = 0.9f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }

                    // Guard: Allow clinically skipping missed doses as well as pending doses (#105); share 50-50 height with Take button
                    if (showSkipButton) {
                        Button(
                            onClick = { onSkip(entry.entryId) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            border = dosezyStrongBorder(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .heightIn(min = 42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.home_action_skip),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        )
    }
}
