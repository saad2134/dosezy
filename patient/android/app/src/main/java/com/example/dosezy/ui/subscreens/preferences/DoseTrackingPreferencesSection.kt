/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.subscreens.preferences

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.example.dosezy.ui.components.AppSwitch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.data.model.User
import com.example.dosezy.ui.components.PreferenceItem
import com.example.dosezy.ui.theme.dosezyStrongBorder

fun LazyListScope.doseTrackingPreferencesSection(
    currentUser: User?,
    onAllowDoseSkippingChange: (Boolean) -> Unit,
    onAllowCustomDoseTimeChange: (Boolean) -> Unit,
    onAllowDoseAdjustmentChange: (Boolean) -> Unit,
    onAllowDoseUndoChange: (Boolean) -> Unit,
    onAllowDoseNotesChange: (Boolean) -> Unit,
    onPromptDoseNotesChange: (Boolean) -> Unit,
    onIntakeSafeguardChange: (Boolean) -> Unit,
    onIntakeDurationClick: () -> Unit,
    onLateAfterClick: () -> Unit,
    onMissedAfterClick: () -> Unit,
    searchQuery: String = "",
    showHeader: Boolean = true
) {
    val query = searchQuery.trim()

    item {
        val skipTitle = stringResource(R.string.pref_allow_skip_title)
        val skipDesc = stringResource(R.string.pref_allow_skip_desc)

        val customTimeTitle = stringResource(R.string.pref_manually_record_dose_time_title)
        val customTimeDesc = stringResource(R.string.pref_manually_record_dose_time_desc)

        val adjustDoseTitle = stringResource(R.string.pref_allow_dose_adjustment_title)
        val adjustDoseDesc = stringResource(R.string.pref_allow_dose_adjustment_desc)

        val undoTitle = stringResource(R.string.pref_allow_undo_title)
        val undoDesc = stringResource(R.string.pref_allow_undo_desc)

        val notesTitle = stringResource(R.string.pref_allow_dose_notes_title)
        val notesDesc = stringResource(R.string.pref_allow_dose_notes_desc)
        val promptNotesTitle = stringResource(R.string.pref_prompt_dose_notes_title)
        val promptNotesDesc = stringResource(R.string.pref_prompt_dose_notes_desc)

        val safeguardTitle = stringResource(R.string.pref_intake_safeguard_title)
        val safeguardDesc = stringResource(R.string.pref_intake_safeguard_desc)
        val durationTitle = stringResource(R.string.pref_intake_duration_title)

        val lateMins = currentUser?.lateAfterMinutes ?: 180
        val lateLabel = if (lateMins < 60 || lateMins % 60 != 0) {
            stringResource(R.string.minutes_format, lateMins)
        } else {
            val hours = lateMins / 60
            if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
        }
        val lateTitle = stringResource(R.string.pref_late_after)

        val missedMins = currentUser?.missedAfterMinutes ?: 360
        val missedLabel = if (missedMins < 60 || missedMins % 60 != 0) {
            stringResource(R.string.minutes_format, missedMins)
        } else {
            val hours = missedMins / 60
            if (hours == 1) stringResource(R.string.hour_format, hours) else stringResource(R.string.hours_format, hours)
        }
        val missedTitle = stringResource(R.string.pref_missed_after)

        val matchesSkip = query.isEmpty() || skipTitle.contains(query, ignoreCase = true) || skipDesc.contains(query, ignoreCase = true)
        val matchesCustomTime = query.isEmpty() || customTimeTitle.contains(query, ignoreCase = true) || customTimeDesc.contains(query, ignoreCase = true)
        val matchesAdjustDose = query.isEmpty() || adjustDoseTitle.contains(query, ignoreCase = true) || adjustDoseDesc.contains(query, ignoreCase = true)
        val matchesUndo = query.isEmpty() || undoTitle.contains(query, ignoreCase = true) || undoDesc.contains(query, ignoreCase = true)
        val matchesNotes = query.isEmpty() || notesTitle.contains(query, ignoreCase = true) || notesDesc.contains(query, ignoreCase = true) || promptNotesTitle.contains(query, ignoreCase = true) || promptNotesDesc.contains(query, ignoreCase = true)
        val matchesSafeguard = query.isEmpty() || safeguardTitle.contains(query, ignoreCase = true) || safeguardDesc.contains(query, ignoreCase = true) || durationTitle.contains(query, ignoreCase = true)
        val matchesLate = query.isEmpty() || lateTitle.contains(query, ignoreCase = true) || lateLabel.contains(query, ignoreCase = true)
        val matchesMissed = query.isEmpty() || missedTitle.contains(query, ignoreCase = true) || missedLabel.contains(query, ignoreCase = true)

        val hasAnyMatch = matchesSkip || matchesCustomTime || matchesAdjustDose || matchesUndo || matchesNotes || matchesSafeguard || matchesLate || matchesMissed

        if (hasAnyMatch) {
            Column {
                if (showHeader) {
                    Text(
                        text = stringResource(R.string.pref_section_dose_tracking),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp)
                    )
                }

                if (matchesSkip) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FastForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = skipTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = skipDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.allowDoseSkipping == true,
                                onCheckedChange = onAllowDoseSkippingChange
                            )
                        }
                    }
                }

                if (matchesCustomTime) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = customTimeTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = customTimeDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.allowCustomDoseTime == true,
                                onCheckedChange = onAllowCustomDoseTimeChange
                            )
                        }
                    }
                }

                if (matchesAdjustDose) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = adjustDoseTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = adjustDoseDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.allowDoseAdjustment == true,
                                onCheckedChange = onAllowDoseAdjustmentChange
                            )
                        }
                    }
                }

                if (matchesUndo) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Undo,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Column {
                                    Text(
                                        text = undoTitle,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = undoDesc,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            AppSwitch(
                                checked = currentUser?.allowDoseUndo == true,
                                onCheckedChange = onAllowDoseUndoChange
                            )
                        }
                    }
                }

                if (matchesNotes) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.EditNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Column {
                                        Text(
                                            text = notesTitle,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = notesDesc,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                AppSwitch(
                                    checked = currentUser?.allowDoseNotes == true,
                                    onCheckedChange = onAllowDoseNotesChange
                                )
                            }

                            if (currentUser?.allowDoseNotes == true) {
                                Divider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Column {
                                            Text(
                                                text = promptNotesTitle,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = promptNotesDesc,
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    AppSwitch(
                                        checked = currentUser.promptDoseNotes,
                                        onCheckedChange = onPromptDoseNotesChange
                                    )
                                }
                            }
                        }
                    }
                }

                if (matchesSafeguard) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 2.dp,
                        border = dosezyStrongBorder(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.HourglassTop,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Column {
                                        Text(
                                            text = safeguardTitle,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = safeguardDesc,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                AppSwitch(
                                    checked = currentUser?.intakeSafeguardEnabled == true,
                                    onCheckedChange = onIntakeSafeguardChange
                                )
                            }

                            if (currentUser?.intakeSafeguardEnabled == true) {
                                Divider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onIntakeDurationClick)
                                        .padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Text(
                                            text = durationTitle,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    val durationMinutes = (currentUser.intakeCountdownSeconds / 60).coerceAtLeast(1)
                                    Text(
                                        text = stringResource(R.string.pref_intake_duration_format, durationMinutes),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                if (matchesLate) {
                    PreferenceItem(
                        title = lateTitle,
                        currentValue = lateLabel,
                        iconName = "late_after",
                        onClick = onLateAfterClick
                    )
                }

                if (matchesMissed) {
                    PreferenceItem(
                        title = missedTitle,
                        currentValue = missedLabel,
                        iconName = "missed_after",
                        onClick = onMissedAfterClick
                    )
                }
            }
        }
    }
}
