/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.User
import com.example.dosezy.utils.TimeCalculationUtils

@Composable
fun HomeTimeSection(
    time: String,
    entries: List<ScheduleWithMedicine>,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    isCollapsible: Boolean = false,
    isCollapsed: Boolean = false,
    onToggleCollapse: (() -> Unit)? = null,
    onMarkAsTaken: (String) -> Unit,
    onMarkAsLate: (String) -> Unit,
    onUndo: (String) -> Unit = {},
    onSkip: (String) -> Unit = {},
    onEditNote: (String) -> Unit = {},
    onOpenActionDialog: (String) -> Unit = {},
    onMarkAllTaken: ((List<ScheduleWithMedicine>) -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        // Time Header: Collapsible squircle header when slot rollup is enabled (#138)
        Row(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .then(
                    if (isCollapsible) {
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onToggleCollapse?.invoke() }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    } else Modifier
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = time,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (isCollapsible) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = if (isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                    contentDescription = if (isCollapsed) stringResource(R.string.home_slot_expand) else stringResource(R.string.home_slot_collapse),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Calculate time difference only for pending/late entries (not taken ones)
        val pendingEntries = entries.filter {
            it.scheduleEntry.status == MedicationStatus.PENDING ||
                    it.scheduleEntry.status == MedicationStatus.MISSED
        }

        val firstPendingEntry = pendingEntries.firstOrNull()
        val timeDiff = firstPendingEntry?.let { entry ->
            TimeCalculationUtils.calculateTimeDifference(
                entry.scheduleEntry.scheduledDateTime,
                currentDateTime
            )
        }

        // Guard: Differentiate taken vs skipped slot states so skipping a dose does not falsely report "All medications taken"
        val allTaken = entries.all {
            it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
                    it.scheduleEntry.status == MedicationStatus.TAKEN_LATE
        }
        val allSkipped = entries.all {
            it.scheduleEntry.status == MedicationStatus.SKIPPED
        }
        val allCompleted = entries.all {
            it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
                    it.scheduleEntry.status == MedicationStatus.TAKEN_LATE ||
                    it.scheduleEntry.status == MedicationStatus.SKIPPED
        }

        val statusText = when {
            allTaken -> {
                stringResource(R.string.status_all_medications_taken)
            }
            allSkipped -> {
                stringResource(R.string.home_action_skipped)
            }
            allCompleted -> {
                // Guard: Differentiate fully taken slots from mixed completed slots with skipped doses to avoid misleading adherence status
                stringResource(R.string.status_slot_completed_with_skipped)
            }
            timeDiff != null -> {
                if (timeDiff.isLate) {
                    stringResource(R.string.time_diff_ago, timeDiff.hours, timeDiff.minutes)
                } else {
                    stringResource(R.string.to_be_taken_in, timeDiff.hours, timeDiff.minutes)
                }
            }
            else -> stringResource(R.string.status_scheduled_for_this_time)
        }

        // Always normal color below time header (not transparent, not red, not orange)
        val statusColor = MaterialTheme.colorScheme.onSurfaceVariant

        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            color = statusColor,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )

        // Guard: Collapse medication cards and bulk actions when slot rollup is enabled and toggled (#138)
        if (!isCollapsed) {
            // Guard: Show Take All button only when 2 or more pending/missed medications share the slot (#102)
            if (pendingEntries.size >= 2 && onMarkAllTaken != null) {
                Spacer(modifier = Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = { onMarkAllTaken(pendingEntries) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Icon(
                        imageVector = Icons.Default.DoneAll,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.take_all_count, pendingEntries.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Medication cards for this time
            entries.forEach { entry ->
                HomeMedicationCard(
                    scheduleWithMedicine = entry,
                    currentDateTime = currentDateTime,
                    currentUser = currentUser,
                    onMarkAsTaken = onMarkAsTaken,
                    onMarkAsLate = onMarkAsLate,
                    onUndo = onUndo,
                    onSkip = onSkip,
                    onEditNote = onEditNote,
                    onOpenActionDialog = onOpenActionDialog
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
