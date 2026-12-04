/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.User
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.ui.screens.MedicineImage
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.TimeCalculationUtils

@Composable
fun HomeMedicationCard(
    scheduleWithMedicine: ScheduleWithMedicine,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    onMarkAsTaken: (String) -> Unit,
    onMarkAsLate: (String) -> Unit,
    onUndo: (String) -> Unit = {},
    onSkip: (String) -> Unit = {},
    onEditNote: (String) -> Unit = {}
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

    // Guard: Allow users to take missed doses directly regardless of allowDoseUndo setting to prevent unclickable states (#105)
    val enabled = when {
        isTaken || isSkipped -> currentUser?.allowDoseUndo == true
        isMissed -> true
        else -> true
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
        border = dosezyStrongBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max)
                .padding(16.dp),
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
                // 1. Name
                Text(
                    text = medicine?.medicationName ?: stringResource(R.string.unknown_medicine),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // 2. Qty / Dosage
                Text(
                    text = medicine?.getLocalizedDosageDisplay(entry.scheduledDateTime.toLocalTime(), entry.dosage)
                        ?: stringResource(R.string.unknown_dosage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 3b. Skip reason if skipped
                if (isSkipped && !entry.skipReason.isNullOrBlank()) {
                    Text(
                        text = "⏭️ ${stringResource(R.string.home_action_skipped)}: ${entry.skipReason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }

                // 3c. Dose note if taken
                if (isTaken) {
                    val displayNotes = com.example.dosezy.utils.DosageFormatUtils.formatDoseNoteForDisplay(entry.doseNotes)
                    if (!displayNotes.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .then(
                                    if (currentUser?.allowDoseNotes == true) {
                                        Modifier.clickable { onEditNote(entry.entryId) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = "💬 " + stringResource(R.string.home_dose_note_label, displayNotes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2
                            )
                        }
                    } else if (currentUser?.allowDoseNotes == true) {
                        TextButton(
                            onClick = { onEditNote(entry.entryId) },
                            modifier = Modifier.height(24.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = "💬 " + stringResource(R.string.btn_add_note),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }

                // 4. Refill warning / stock badge
                medicine?.currentStock?.let { stock ->
                    val doseAmount = medicine.getStockDeductionAmount(entry.scheduledDateTime.toLocalTime(), entry.dosage)
                    val threshold = medicine.refillThreshold
                    // Guard: Trigger low-stock warning if stock is at or below refill threshold, lower than required dose, or depleted (#144)
                    val isLow = (threshold != null && stock <= threshold) || stock < doseAmount || stock <= 0.0
                    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val containerBg = if (isLow) {
                        if (isDark) Color(0xFF3F1313) else Color(0xFFFEE2E2)
                    } else {
                        if (isDark) Color(0xFF0F2D14) else Color(0xFFD1FAE5)
                    }
                    val contentColor = if (isLow) {
                        if (isDark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
                    } else {
                        if (isDark) Color(0xFFA7F3D0) else Color(0xFF065F46)
                    }
                    val badgeBorderColor = if (isLow) Color(0xFFEF4444) else Color(0xFF10B981)
                    Surface(
                        color = containerBg,
                        shape = RoundedCornerShape(8.dp),
                        border = dosezyStrongBorder(color = badgeBorderColor, width = 1.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        val stockFmt = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(stock)
                        Text(
                            text = if (isLow) {
                                stringResource(R.string.med_stock_refill_warning_badge, stockFmt)
                            } else {
                                stringResource(R.string.med_stock_badge, stockFmt)
                            },
                            color = contentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Action button area: doctor's note renders inside Take button, and Skip shares 50-50 vertical height with Take when visible
            val showSkipButton = currentUser?.allowDoseSkipping == true && !isTaken && !isSkipped
            val formattedMedNote = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(medicine?.notes)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .width(120.dp)
                    .then(if (showSkipButton) Modifier.fillMaxHeight() else Modifier)
            ) {
                Button(
                    onClick = {
                        when {
                            isTaken || isSkipped -> {
                                if (currentUser?.allowDoseUndo == true) {
                                    onUndo(entry.entryId)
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
                    modifier = if (showSkipButton) {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .heightIn(min = 42.dp)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                    }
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
                        if (!formattedMedNote.isNullOrBlank()) {
                            Text(
                                text = formattedMedNote,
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
    }
}
