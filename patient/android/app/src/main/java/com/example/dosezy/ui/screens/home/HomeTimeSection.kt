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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/**
 * Grouped slot model for HomeScreen preserving distinct calendar dates across midnight carryover (#175).
 */
@Immutable
data class HomeScheduleSlotGroup(
    val slotKey: String,
    val date: LocalDate,
    val timeLabel: String,
    val isCarryoverFromPreviousDay: Boolean,
    val entries: List<ScheduleWithMedicine>,
    val canonicalKey: String = slotKey
)

/**
 * Filters raw yesterday through today schedule entries for HomeScreen (#175, #195):
 * - Retains all same-day entries on [today], including logged PRN doses so they appear as taken (#195).
 * - Excludes previous-day ad-hoc PRN entries so prior-day PRN logs do not carry over.
 * - Retains previous-day scheduled entries while status is PENDING, TAKEN_ON_TIME, or TAKEN_LATE
 *   and [currentTime] has not yet crossed the [missedAfterMinutes] missed threshold.
 */
fun filterHomeVisibleScheduleEntries(
    rawEntries: List<ScheduleWithMedicine>,
    today: LocalDate,
    currentTime: LocalDateTime,
    missedAfterMinutes: Int
): List<ScheduleWithMedicine> {
    return rawEntries.filter { swm ->
        val entry = swm.scheduleEntry
        val entryDate = entry.scheduledDateTime.toLocalDate()
        when {
            entryDate == today -> {
                // Guard: Hide untaken PENDING/MISSED same-day entries of archived medicines so discontinued meds cannot be taken or block "All Good!"
                !(swm.medicine?.isArchived == true &&
                    (entry.status == MedicationStatus.PENDING || entry.status == MedicationStatus.MISSED))
            }
            entryDate.isBefore(today) -> {
                if (entry.entryId.startsWith("PRN_")) return@filter false
                if (swm.medicine?.isArchived == true) return@filter false
                val carryStatusAllowed = entry.status == MedicationStatus.PENDING ||
                    entry.status == MedicationStatus.TAKEN_ON_TIME ||
                    entry.status == MedicationStatus.TAKEN_LATE
                carryStatusAllowed && !TimeCalculationUtils.isMissed(
                    entry.scheduledDateTime,
                    currentTime,
                    missedAfterMinutes
                )
            }
            else -> false
        }
    }
}

/**
 * Returns true when all scheduled (non-PRN) medications for Home are completed (taken or skipped)
 * and at least one scheduled dose was taken. Excludes ad-hoc PRN entries so logging PRN on a day
 * with no scheduled doses never triggers a false "All Good!" completion banner (#195).
 */
fun shouldShowAllGoodBanner(entries: List<ScheduleWithMedicine>): Boolean {
    val scheduledEntries = entries.filter { !it.scheduleEntry.entryId.startsWith("PRN_") }
    if (scheduledEntries.isEmpty()) return false
    val allCompleted = scheduledEntries.all {
        it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
            it.scheduleEntry.status == MedicationStatus.TAKEN_LATE ||
            it.scheduleEntry.status == MedicationStatus.SKIPPED
    }
    val hasTaken = scheduledEntries.any {
        it.scheduleEntry.status == MedicationStatus.TAKEN_ON_TIME ||
            it.scheduleEntry.status == MedicationStatus.TAKEN_LATE
    }
    return allCompleted && hasTaken
}

/**
 * Groups visible Home entries by (calendar date, formatted time) so previous-day carryover slots
 * never merge into today's same-clock time slot (#175).
 */
fun buildHomeScheduleSlotGroups(
    entries: List<ScheduleWithMedicine>,
    userMedicines: List<Medicine>,
    today: LocalDate,
    timeFormat: TimeFormat,
    locale: Locale
): List<HomeScheduleSlotGroup> {
    val medOrderMap = userMedicines.mapIndexed { index, med -> med.medicineId to index }.toMap()
    return entries
        .groupBy { swm ->
            val date = swm.scheduleEntry.scheduledDateTime.toLocalDate()
            val formattedTime = TimeFormatUtils.formatTime(swm.scheduleEntry.scheduledDateTime, timeFormat, locale)
            date to formattedTime
        }
        .map { (dateAndTime, slotEntries) ->
            val (date, formattedTime) = dateAndTime
            val sortedSlotEntries = slotEntries.sortedWith(
                compareBy(
                    { medOrderMap[it.scheduleEntry.medicineId] ?: Int.MAX_VALUE },
                    { it.medicine?.medicationName?.lowercase() ?: "" }
                )
            )
            val firstScheduled = sortedSlotEntries.firstOrNull()?.scheduleEntry?.scheduledDateTime
            val canonicalSlotKey = if (firstScheduled != null) {
                com.example.dosezy.data.repository.HomeRollupPreferences.formatCanonicalSlotKey(
                    date,
                    firstScheduled.toLocalTime()
                )
            } else {
                "${date}|$formattedTime"
            }
            HomeScheduleSlotGroup(
                slotKey = "${date}|$formattedTime",
                date = date,
                timeLabel = formattedTime,
                isCarryoverFromPreviousDay = date.isBefore(today),
                entries = sortedSlotEntries,
                canonicalKey = canonicalSlotKey
            )
        }
        .sortedBy { it.entries.firstOrNull()?.scheduleEntry?.scheduledDateTime }
}

@Composable
fun HomeTimeSection(
    time: String,
    entries: List<ScheduleWithMedicine>,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    dayLabel: String? = null,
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
        if (dayLabel != null) {
            Surface(
                shape = RoundedCornerShape(8.dp), // Guard: Strict squircle geometry (Rule 12)
                color = MaterialTheme.colorScheme.secondaryContainer,
                border = dosezyStrongBorder(width = 1.dp),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 4.dp)
            ) {
                Text(
                    text = dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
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
                    border = com.example.dosezy.ui.theme.dosezyStrongBorder(
                        color = MaterialTheme.colorScheme.primary
                    ),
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
