/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components.form

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.ui.components.MedicineFormValidationResult
import com.example.dosezy.ui.components.MedicineTimingsAndDosagesCard
import java.time.LocalTime

/**
 * Shared Step 2 ("When are you taking it?") orchestrator shared by AddMedScreen and EditMedScreen (#132).
 * Switches seamlessly between standard single-phase ordering (Timings -> Duration) and
 * multi-phase ordering (Phase Tabs + Overlap Banner -> Duration -> Timings & Dosages).
 */
@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun MedicineStep2ScheduleSection(
    isMultiPhase: Boolean,
    onIsMultiPhaseChange: (Boolean) -> Unit,
    phases: List<PhaseFormDraft>,
    onPhasesChange: (List<PhaseFormDraft>) -> Unit,
    selectedPhaseIndex: Int,
    onSelectedPhaseIndexChange: (Int) -> Unit,
    singlePhaseDraft: PhaseFormDraft,
    onSinglePhaseDraftChange: (PhaseFormDraft) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    timeFormat: TimeFormat,
    defaultInitialTime: LocalTime,
    onOpenTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit,
    singleValidation: MedicineFormValidationResult,
    multiPhaseValidation: MultiPhaseValidationResult?,
    showValidationErrors: Boolean,
    scrollState: ScrollState? = null
) {
    // Guard: When user toggles Multi-phase ON (previously positioned below timings), scroll smoothly up to the phase toggle & tab strip
    var wasMultiPhase by remember { mutableStateOf(isMultiPhase) }
    LaunchedEffect(isMultiPhase) {
        if (isMultiPhase && !wasMultiPhase) {
            scrollState?.animateScrollTo(0)
        }
        wasMultiPhase = isMultiPhase
    }

    val safePhaseIndex = if (phases.isNotEmpty()) selectedPhaseIndex.coerceIn(0, phases.lastIndex) else 0
    val activeDraft = if (isMultiPhase && phases.isNotEmpty()) phases[safePhaseIndex] else singlePhaseDraft
    // Guard: Only the final phase in a multi-phase regimen may be open-ended / ongoing; non-last phases must have a finite duration
    val canSelectOngoing = !isMultiPhase || phases.size <= 1 || safePhaseIndex == phases.lastIndex
    val activeValidation = if (isMultiPhase && multiPhaseValidation != null && safePhaseIndex in multiPhaseValidation.perPhaseValidations.indices) {
        multiPhaseValidation.perPhaseValidations[safePhaseIndex]
    } else {
        singleValidation
    }

    val updateActiveDraft: (PhaseFormDraft) -> Unit = { updated ->
        if (isMultiPhase && phases.isNotEmpty()) {
            val enforced = if (!canSelectOngoing && !updated.isFiniteCourse) {
                val fallbackDays = updated.durationDaysText.ifBlank { "7" }
                updated.copy(isFiniteCourse = true, durationDaysText = fallbackDays)
            } else {
                updated
            }
            val mutable = phases.toMutableList()
            mutable[safePhaseIndex] = enforced
            onPhasesChange(normalizeMultiPhaseOngoingFlags(mutable))
        } else {
            onSinglePhaseDraftChange(updated)
        }
    }

    val isDosageError = showValidationErrors && !activeValidation.isDosageValid
    val dosageErrorMessage = if (isDosageError) {
        stringResource(
            if (activeDraft.dosage.isBlank() && activeDraft.perTimeDosages.isEmpty()) R.string.form_error_dosage_required
            else R.string.form_error_dosage_invalid
        )
    } else null

    val isFrequencyError = showValidationErrors && !activeValidation.isFrequencyValid
    val frequencyErrorMessage = if (isFrequencyError) {
        when (activeDraft.selectedFrequency) {
            FrequencyPattern.EVERY_X_HOURS -> stringResource(R.string.form_error_interval_hours)
            FrequencyPattern.EVERY_X_DAYS -> stringResource(R.string.form_error_interval_days)
            FrequencyPattern.CUSTOM -> if (activeDraft.selectedDaysOfWeek.isEmpty()) {
                stringResource(R.string.form_error_select_days)
            } else {
                stringResource(R.string.form_error_interval_weeks)
            }
            FrequencyPattern.CYCLICAL -> stringResource(R.string.form_error_cycle_days)
            else -> stringResource(R.string.form_error_select_days)
        }
    } else null

    val durationError = showValidationErrors && !activeValidation.isFiniteDurationValid
    val overlapPair = if (isMultiPhase) multiPhaseValidation?.firstOverlapPair else null
    val overlapErrorMessage = overlapPair?.let { (i, j) ->
        stringResource(R.string.phase_overlap_error, i + 1, j + 1)
    }

    val renderDurationCard: @Composable () -> Unit = {
        MedicineCourseDurationCard(
            isFiniteCourse = if (canSelectOngoing) activeDraft.isFiniteCourse else true,
            onIsFiniteCourseChange = { wantFinite ->
                if (!canSelectOngoing && !wantFinite) return@MedicineCourseDurationCard
                updateActiveDraft(activeDraft.copy(isFiniteCourse = wantFinite))
            },
            selectedStartDate = activeDraft.startDate,
            onStartDateChange = { updateActiveDraft(activeDraft.copy(startDate = it)) },
            durationDaysText = activeDraft.durationDaysText,
            onDurationDaysChange = { updateActiveDraft(activeDraft.copy(durationDaysText = it)) },
            calculatedEndDate = activeDraft.resolvedEndDate(),
            isDurationError = durationError,
            durationErrorMessage = stringResource(R.string.form_error_course_duration),
            isMultiPhase = isMultiPhase,
            onIsMultiPhaseChange = onIsMultiPhaseChange,
            phaseLabel = if (isMultiPhase) stringResource(R.string.phase_tab_title, safePhaseIndex + 1) else null,
            canSelectOngoing = canSelectOngoing,
            showMultiPhaseToggle = !isMultiPhase
        )
    }

    val renderTimingsCard: @Composable () -> Unit = {
        MedicineTimingsAndDosagesCard(
            selectedFrequency = activeDraft.selectedFrequency,
            onFrequencyChange = { updateActiveDraft(activeDraft.copy(selectedFrequency = it)) },
            intervalHoursText = activeDraft.intervalHoursText,
            onIntervalHoursChange = { updateActiveDraft(activeDraft.copy(intervalHoursText = it)) },
            intervalDaysText = activeDraft.intervalDaysText,
            onIntervalDaysChange = { updateActiveDraft(activeDraft.copy(intervalDaysText = it)) },
            intervalWeeksText = activeDraft.intervalWeeksText,
            onIntervalWeeksChange = { updateActiveDraft(activeDraft.copy(intervalWeeksText = it)) },
            selectedDaysOfWeek = activeDraft.selectedDaysOfWeek,
            onDaysOfWeekChange = { updateActiveDraft(activeDraft.copy(selectedDaysOfWeek = it)) },
            selectedDaysOfMonth = activeDraft.selectedDaysOfMonth,
            onDaysOfMonthChange = { updateActiveDraft(activeDraft.copy(selectedDaysOfMonth = it)) },
            scheduledTimesList = activeDraft.scheduledTimesList,
            onScheduledTimesChange = { updateActiveDraft(activeDraft.copy(scheduledTimesList = it)) },
            selectedDosePreset = activeDraft.selectedDosePreset,
            onDosePresetChange = { updateActiveDraft(activeDraft.copy(selectedDosePreset = it)) },
            hasDifferentDosages = activeDraft.hasDifferentDosages,
            onHasDifferentDosagesChange = { updateActiveDraft(activeDraft.copy(hasDifferentDosages = it)) },
            perTimeDosages = activeDraft.perTimeDosages,
            onPerTimeDosagesChange = { updateActiveDraft(activeDraft.copy(perTimeDosages = it)) },
            dosage = activeDraft.dosage,
            onDosageChange = { updateActiveDraft(activeDraft.copy(dosage = it)) },
            selectedDosageUnit = selectedDosageUnit,
            onDosageUnitChange = onDosageUnitChange,
            timeFormat = timeFormat,
            defaultInitialTime = defaultInitialTime,
            onOpenTimePicker = onOpenTimePicker,
            isDosageError = isDosageError,
            dosageErrorMessage = dosageErrorMessage,
            invalidTimeSlotKeys = if (showValidationErrors) activeValidation.invalidTimeSlotKeys else emptySet(),
            isFrequencyError = isFrequencyError,
            frequencyErrorMessage = frequencyErrorMessage,
            isRollingInterval = activeDraft.isRollingInterval,
            onRollingIntervalChange = { updateActiveDraft(activeDraft.copy(isRollingInterval = it)) },
            cycleActiveDaysText = activeDraft.cycleActiveDaysText,
            onCycleActiveDaysChange = { updateActiveDraft(activeDraft.copy(cycleActiveDaysText = it)) },
            cycleRestDaysText = activeDraft.cycleRestDaysText,
            onCycleRestDaysChange = { updateActiveDraft(activeDraft.copy(cycleRestDaysText = it)) },
            asNeededIntervalHoursText = activeDraft.asNeededIntervalHoursText,
            onAsNeededIntervalHoursChange = { updateActiveDraft(activeDraft.copy(asNeededIntervalHoursText = it)) },
            asNeededNotifyEligible = activeDraft.asNeededNotifyEligible,
            onAsNeededNotifyEligibleChange = { updateActiveDraft(activeDraft.copy(asNeededNotifyEligible = it)) },
            showSingleDosageRow = isMultiPhase,
            hasDayOfWeekDosages = activeDraft.hasDayOfWeekDosages,
            onHasDayOfWeekDosagesChange = { updateActiveDraft(activeDraft.copy(hasDayOfWeekDosages = it)) },
            perDayDosages = activeDraft.perDayDosages,
            onPerDayDosagesChange = { updateActiveDraft(activeDraft.copy(perDayDosages = it)) },
            invalidDayKeys = if (showValidationErrors) activeValidation.invalidDayKeys else emptySet(),
            phaseHeaderLabel = if (isMultiPhase) stringResource(R.string.phase_tab_title, safePhaseIndex + 1) else null
        )
    }

    if (isMultiPhase) {
        // Multi-phase toggle lives cleanly above the phase tab group (#132)
        MultiPhaseRegimenToggleCard(
            isMultiPhase = isMultiPhase,
            onIsMultiPhaseChange = onIsMultiPhaseChange
        )
        Spacer(modifier = Modifier.height(12.dp))
        PhaseSelectorTabStrip(
            phases = phases,
            selectedPhaseIndex = safePhaseIndex,
            onSelectPhase = onSelectedPhaseIndexChange,
            onAddPhase = {
                val updatedList = appendChainedPhaseDraft(phases)
                onPhasesChange(updatedList)
                onSelectedPhaseIndexChange(updatedList.lastIndex)
            },
            onRemovePhase = { removeIdx ->
                if (phases.size > 1 && removeIdx in phases.indices) {
                    val updatedList = normalizeMultiPhaseOngoingFlags(
                        phases.toMutableList().apply { removeAt(removeIdx) }
                    )
                    onPhasesChange(updatedList)
                    if (safePhaseIndex >= updatedList.size) {
                        onSelectedPhaseIndexChange(updatedList.lastIndex)
                    } else if (removeIdx < safePhaseIndex) {
                        onSelectedPhaseIndexChange((safePhaseIndex - 1).coerceAtLeast(0))
                    }
                }
            },
            overlappingPhaseIndices = multiPhaseValidation?.overlappingPhaseIndices ?: emptySet(),
            invalidPhaseIndices = if (showValidationErrors) (multiPhaseValidation?.invalidPhaseIndices ?: emptySet()) else emptySet(),
            overlapErrorMessage = overlapErrorMessage
        )
        Spacer(modifier = Modifier.height(14.dp))
        renderDurationCard()
        Spacer(modifier = Modifier.height(16.dp))
        renderTimingsCard()
    } else {
        renderTimingsCard()
        Spacer(modifier = Modifier.height(16.dp))
        renderDurationCard()
    }
}
