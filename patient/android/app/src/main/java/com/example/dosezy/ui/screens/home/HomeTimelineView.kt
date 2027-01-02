/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.data.model.User
import com.example.dosezy.utils.TimeCalculationUtils

// Guard: Timeline UI mode displaying today's medication schedule with clean vertical progress line and nodes
@Composable
fun HomeTimelineView(
    slotGroups: List<HomeScheduleSlotGroup>,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    isCollapsible: Boolean = false,
    collapsedSlots: Set<String> = emptySet(),
    onToggleCollapse: ((String) -> Unit)? = null,
    onMarkAsTaken: (String) -> Unit,
    onMarkAsLate: (String) -> Unit,
    onUndo: (String) -> Unit = {},
    onSkip: (String) -> Unit = {},
    onEditNote: (String) -> Unit = {},
    onOpenActionDialog: (String) -> Unit = {},
    onMarkAllTaken: ((List<ScheduleWithMedicine>) -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        slotGroups.forEachIndexed { index, group ->
            HomeTimelineSlotRow(
                group = group,
                isLast = index == slotGroups.lastIndex,
                currentDateTime = currentDateTime,
                currentUser = currentUser,
                isCollapsible = isCollapsible,
                isCollapsed = isCollapsible && (group.canonicalKey in collapsedSlots || group.slotKey in collapsedSlots),
                onToggleCollapse = onToggleCollapse,
                onMarkAsTaken = onMarkAsTaken,
                onMarkAsLate = onMarkAsLate,
                onUndo = onUndo,
                onSkip = onSkip,
                onEditNote = onEditNote,
                onOpenActionDialog = onOpenActionDialog,
                onMarkAllTaken = onMarkAllTaken
            )
        }
    }
}

/**
 * Single timeline slot item rendered inside a virtualized LazyColumn or Column so individual
 * time groups can be scrolled into view cleanly (#203).
 */
@Composable
fun HomeTimelineSlotRow(
    group: HomeScheduleSlotGroup,
    isLast: Boolean,
    currentDateTime: java.time.LocalDateTime,
    currentUser: User?,
    isCollapsible: Boolean = false,
    isCollapsed: Boolean = false,
    onToggleCollapse: ((String) -> Unit)? = null,
    onMarkAsTaken: (String) -> Unit,
    onMarkAsLate: (String) -> Unit,
    onUndo: (String) -> Unit = {},
    onSkip: (String) -> Unit = {},
    onEditNote: (String) -> Unit = {},
    onOpenActionDialog: (String) -> Unit = {},
    onMarkAllTaken: ((List<ScheduleWithMedicine>) -> Unit)? = null
) {
    val lateAfter = currentUser?.lateAfterMinutes ?: 180
    val missedAfter = currentUser?.missedAfterMinutes ?: 360
    val time = group.timeLabel
    val entries = group.entries

    // Guard: Differentiate taken vs skipped slot states so skipping a dose does not falsely report "All medications taken" with green checkmarks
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

            val hasMissed = entries.any { entryWithMed ->
                val entry = entryWithMed.scheduleEntry
                val isTakenOrSkipped = entry.status == MedicationStatus.TAKEN_ON_TIME ||
                        entry.status == MedicationStatus.TAKEN_LATE ||
                        entry.status == MedicationStatus.SKIPPED
                entry.status == MedicationStatus.MISSED || (!isTakenOrSkipped && currentDateTime.isAfter(entry.scheduledDateTime) && TimeCalculationUtils.isMissed(entry.scheduledDateTime, currentDateTime, missedAfter))
            }

            val hasLate = !hasMissed && !allCompleted && entries.any { entryWithMed ->
                val entry = entryWithMed.scheduleEntry
                val isTakenOrSkipped = entry.status == MedicationStatus.TAKEN_ON_TIME ||
                        entry.status == MedicationStatus.TAKEN_LATE ||
                        entry.status == MedicationStatus.SKIPPED
                !isTakenOrSkipped && currentDateTime.isAfter(entry.scheduledDateTime) && TimeCalculationUtils.isLate(entry.scheduledDateTime, currentDateTime, lateAfter, missedAfter)
            }

            val (nodeColor, nodeIcon) = when {
                allTaken -> Color(0xFF10B981) to Icons.Default.Check
                allSkipped -> Color(0xFF64748B) to Icons.Default.RemoveCircleOutline
                // Guard: Render neutral slate styling for mixed completed slots with skipped doses instead of false adherence green
                allCompleted -> Color(0xFF475569) to Icons.Default.Check
                hasMissed -> Color(0xFFDC2626) to Icons.Default.PriorityHigh
                hasLate -> Color(0xFFC2410C) to Icons.Default.HourglassTop
                else -> Color(0xFF0369A1) to Icons.Default.Schedule
            }
            val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val badgeTextColor = when {
                allTaken -> com.example.dosezy.ui.theme.DosezySemanticColors.greenText(isDarkTheme)
                allSkipped || allCompleted -> com.example.dosezy.ui.theme.DosezySemanticColors.slateText(isDarkTheme)
                hasMissed -> com.example.dosezy.ui.theme.DosezySemanticColors.redText(isDarkTheme)
                hasLate -> com.example.dosezy.ui.theme.DosezySemanticColors.amberText(isDarkTheme)
                else -> com.example.dosezy.ui.theme.DosezySemanticColors.cyanText(isDarkTheme)
            }

            // Calculate relative time or status text for badge
            val pendingEntries = entries.filter {
                it.scheduleEntry.status == MedicationStatus.PENDING ||
                        it.scheduleEntry.status == MedicationStatus.MISSED
            }
            val firstPending = pendingEntries.firstOrNull()
            val timeDiff = firstPending?.let {
                TimeCalculationUtils.calculateTimeDifference(it.scheduleEntry.scheduledDateTime, currentDateTime)
            }

            val badgeText = when {
                allTaken -> stringResource(R.string.status_all_medications_taken)
                allSkipped -> stringResource(R.string.home_action_skipped)
                // Guard: Differentiate fully taken slots from mixed completed slots with skipped doses to avoid misleading adherence status
                allCompleted -> stringResource(R.string.status_slot_completed_with_skipped)
                timeDiff != null -> {
                    if (timeDiff.isLate) {
                        stringResource(R.string.time_diff_ago, timeDiff.hours, timeDiff.minutes)
                    } else {
                        stringResource(R.string.to_be_taken_in, timeDiff.hours, timeDiff.minutes)
                    }
                }
                else -> stringResource(R.string.status_scheduled_for_this_time)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
            ) {
                // Left Timeline track & node
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(38.dp)
                ) {
                    // Squircle timeline node frame
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(nodeColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = nodeIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (!isLast) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .weight(1f)
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Right Content: Time header + badge + cards
                val bottomPadding = if (isLast) 8.dp else (if (isCollapsed) 16.dp else 24.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = bottomPadding)
                ) {
                    // Time Header Row: FlowRow avoids crushing badge on narrow viewports / large font scales (#11)
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isCollapsible) {
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onToggleCollapse?.invoke(group.canonicalKey) }
                                        .padding(vertical = 2.dp)
                                } else Modifier
                            )
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = time,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 20.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (group.isCarryoverFromPreviousDay) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    border = dosezyStrongBorder(width = 1.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.home_yesterday_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (isCollapsible) {
                                Icon(
                                    imageVector = if (isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                    contentDescription = if (isCollapsed) stringResource(R.string.home_slot_expand) else stringResource(R.string.home_slot_collapse),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        // Guard: Squircle badge frame for relative time and status note with accessible contrast (#11, #158, Rule 12)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeTextColor.copy(alpha = 0.14f),
                            border = dosezyStrongBorder(color = badgeTextColor, width = 1.dp),
                            modifier = Modifier.align(Alignment.CenterVertically)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeTextColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Guard: Hide medication cards and bulk actions when timeline slot is collapsed (#156)
                    if (!isCollapsed) {
                        // Guard: Show Take All button only when 2 or more pending/missed medications share the slot (#102)
                        if (pendingEntries.size >= 2 && onMarkAllTaken != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                FilledTonalButton(
                                    onClick = { onMarkAllTaken(pendingEntries) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DoneAll,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.take_all_count, pendingEntries.size),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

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
}
