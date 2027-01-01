/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import com.example.dosezy.ui.components.AppSwitch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosezy.R
import com.example.dosezy.ui.theme.dosezyFieldUnfocusedBorderColor
import com.example.dosezy.ui.theme.dosezyStrongBorder
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Card 3: Course Duration & Start Date Card
 */
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun MedicineCourseDurationCard(
    isFiniteCourse: Boolean,
    onIsFiniteCourseChange: (Boolean) -> Unit,
    selectedStartDate: LocalDate,
    onStartDateChange: (LocalDate) -> Unit,
    durationDaysText: String,
    onDurationDaysChange: (String) -> Unit,
    calculatedEndDate: LocalDate?,
    modifier: Modifier = Modifier,
    isDurationError: Boolean = false,
    durationErrorMessage: String? = null,
    isMultiPhase: Boolean = false,
    onIsMultiPhaseChange: (Boolean) -> Unit = {},
    phaseLabel: String? = null,
    canSelectOngoing: Boolean = true,
    showMultiPhaseToggle: Boolean = !isMultiPhase
) {
    val context = LocalContext.current
    val activeLocale = remember(context) {
        com.example.dosezy.utils.LocaleHelper.getLocale(
            com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context),
            context
        )
    }
    // Guard: Key date formatter on active in-app locale so language overrides format start/end dates accurately (#21)
    val dateFormatter = remember(activeLocale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(activeLocale)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.course_duration_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!phaseLabel.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = phaseLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Ongoing vs Finite chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = when {
                        !isFiniteCourse && canSelectOngoing -> MaterialTheme.colorScheme.primary
                        !canSelectOngoing -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    border = if (!isFiniteCourse && canSelectOngoing) null else dosezyStrongBorder(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .alpha(if (canSelectOngoing) 1f else 0.48f)
                        .clickable(enabled = canSelectOngoing) { onIsFiniteCourseChange(false) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.course_ongoing),
                            color = if (!isFiniteCourse && canSelectOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isFiniteCourse || !canSelectOngoing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (isFiniteCourse || !canSelectOngoing) null else dosezyStrongBorder(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onIsFiniteCourseChange(true) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.course_finite),
                            color = if (isFiniteCourse || !canSelectOngoing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            if (!canSelectOngoing) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.course_only_last_phase_ongoing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Start Date Picker Row
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        android.app.DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                onStartDateChange(LocalDate.of(y, m + 1, d))
                            },
                            selectedStartDate.year,
                            selectedStartDate.monthValue - 1,
                            selectedStartDate.dayOfMonth
                        ).show()
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.med_start_date_label),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.padding(2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Color(0xFF1193D4)
                        )
                        Text(
                            text = selectedStartDate.format(dateFormatter),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (showMultiPhaseToggle) {
                // Multi-Phase Regimen Toggle below Start Date when in single-phase mode (#132)
                Spacer(modifier = Modifier.height(10.dp))
                MultiPhaseRegimenToggleRow(
                    isMultiPhase = isMultiPhase,
                    onIsMultiPhaseChange = onIsMultiPhaseChange
                )
            }

            if (isFiniteCourse) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = durationDaysText,
                    onValueChange = { if (it.all { c -> c.isDigit() }) onDurationDaysChange(it) },
                    label = { Text(stringResource(R.string.course_duration_days_label)) },
                    placeholder = { Text(stringResource(R.string.course_duration_days_placeholder)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                    isError = isDurationError,
                    supportingText = if (isDurationError && !durationErrorMessage.isNullOrBlank()) {
                        { Text(text = durationErrorMessage, color = MaterialTheme.colorScheme.error) }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isDurationError) MaterialTheme.colorScheme.error else Color(0xFF1193D4),
                        unfocusedBorderColor = dosezyFieldUnfocusedBorderColor(isError = isDurationError),
                        errorBorderColor = MaterialTheme.colorScheme.error
                    )
                )

                if (calculatedEndDate != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.course_end_date_label, calculatedEndDate.format(dateFormatter)),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Multi-phase toggle row shared between Treatment Duration (when OFF) and the top phase header card (when ON).
 */
@Composable
fun MultiPhaseRegimenToggleRow(
    isMultiPhase: Boolean,
    onIsMultiPhaseChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onIsMultiPhaseChange(!isMultiPhase) }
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
                text = stringResource(R.string.course_multi_phase_toggle),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.course_multi_phase_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        AppSwitch(
            checked = isMultiPhase,
            onCheckedChange = onIsMultiPhaseChange,
            checkedTrackColor = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * Top card placing the Multi-phase regimen toggle cleanly above the phase tab bar when active (#132).
 */
@Composable
fun MultiPhaseRegimenToggleCard(
    isMultiPhase: Boolean,
    onIsMultiPhaseChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = dosezyStrongBorder()
    ) {
        MultiPhaseRegimenToggleRow(
            isMultiPhase = isMultiPhase,
            onIsMultiPhaseChange = onIsMultiPhaseChange,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
        )
    }
}

/**
 * Multi-tab bar for navigating, adding, removing, and inspecting overlapping regimen phases (#132).
 */
@Composable
fun PhaseSelectorTabStrip(
    phases: List<PhaseFormDraft>,
    selectedPhaseIndex: Int,
    onSelectPhase: (Int) -> Unit,
    onAddPhase: () -> Unit,
    onRemovePhase: (Int) -> Unit,
    overlappingPhaseIndices: Set<Int> = emptySet(),
    invalidPhaseIndices: Set<Int> = emptySet(),
    overlapErrorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            phases.forEachIndexed { index, _ ->
                val isSelected = index == selectedPhaseIndex
                val hasError = index in overlappingPhaseIndices || index in invalidPhaseIndices
                val containerColor = when {
                    hasError && isSelected -> MaterialTheme.colorScheme.errorContainer
                    hasError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    isSelected -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                }
                val contentColor = when {
                    hasError -> MaterialTheme.colorScheme.error
                    isSelected -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val border = when {
                    hasError -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
                    isSelected -> null
                    else -> dosezyStrongBorder(width = 1.dp)
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = containerColor,
                    border = border,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectPhase(index) }
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = 12.dp,
                            end = if (phases.size > 1) 4.dp else 12.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.phase_tab_title, index + 1),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = contentColor
                        )
                        if (phases.size > 1) {
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onRemovePhase(index) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.phase_remove_cd, index + 1),
                                    tint = contentColor.copy(alpha = 0.85f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (phases.size < 12) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    // Guard: Omit border in non-border mode (LocalStrongBorders == false) and show primary outline only in Strong Borders mode
                    border = dosezyStrongBorder(
                        color = MaterialTheme.colorScheme.primary,
                        width = 1.dp,
                        alpha = 0.55f
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onAddPhase)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.phase_add_button),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (!overlapErrorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                border = com.example.dosezy.ui.theme.dosezyStrongBorder(color = MaterialTheme.colorScheme.error, width = 1.dp, alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = overlapErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}
