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
import com.example.dosezy.data.model.WeekendDays
import com.example.dosezy.ui.components.MedicineFormValidationResult
import com.example.dosezy.ui.components.MedicineTimingsAndDosagesCard
import java.time.LocalTime

private class Step2DraftStateHolder(
    var activeDraft: PhaseFormDraft,
    var phases: List<PhaseFormDraft>,
    var safePhaseIndex: Int,
    var isMultiPhase: Boolean
)

/**
 * Shared Step 2 ("When are you taking it?") orchestrator shared by AddMedScreen and EditMedScreen (#132).
 * Switches seamlessly between standard single-phase ordering (Timings -> Duration) and
 * multi-phase ordering (Multi-phase Toggle -> Phase Tabs + Overlap Banner -> Duration -> Timings & Dosages).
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
    scrollState: ScrollState? = null,
    resolvedWeekendDaysOption: WeekendDays = WeekendDays.SAT_SUN,
    onOpenWeekendTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit = { _, _ -> }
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

    val stateHolder = remember {
        Step2DraftStateHolder(activeDraft, phases, safePhaseIndex, isMultiPhase)
    }
    stateHolder.activeDraft = activeDraft
    stateHolder.phases = phases
    stateHolder.safePhaseIndex = safePhaseIndex
    stateHolder.isMultiPhase = isMultiPhase

    // Guard: Apply same-frame callbacks sequentially onto the latest draft so multi-property actions
    // (such as "24 / 4 (Extended)" cycle preset or "2x" dose preset) do not overwrite earlier fields with stale snapshots
    val transformActiveDraft: ((PhaseFormDraft) -> PhaseFormDraft) -> Unit = { transform ->
        val next = transform(stateHolder.activeDraft).let { updated ->
            val currentCanBeOngoing = !stateHolder.isMultiPhase || stateHolder.phases.size <= 1 || stateHolder.safePhaseIndex == stateHolder.phases.lastIndex
            if (stateHolder.isMultiPhase && !currentCanBeOngoing && !updated.isFiniteCourse) {
                val fallbackDays = updated.durationDaysText.ifBlank { "7" }
                updated.copy(isFiniteCourse = true, durationDaysText = fallbackDays)
            } else {
                updated
            }
        }
        stateHolder.activeDraft = next
        if (stateHolder.isMultiPhase && stateHolder.phases.isNotEmpty()) {
            val mutable = stateHolder.phases.toMutableList()
            val targetIdx = stateHolder.safePhaseIndex.coerceIn(0, mutable.lastIndex)
            mutable[targetIdx] = next
            val normalized = normalizeMultiPhaseOngoingFlags(mutable)
            stateHolder.phases = normalized
            onPhasesChange(normalized)
        } else {
            onSinglePhaseDraftChange(next)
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
                transformActiveDraft { it.copy(isFiniteCourse = wantFinite) }
            },
            selectedStartDate = activeDraft.startDate,
            onStartDateChange = { date -> transformActiveDraft { it.copy(startDate = date) } },
            durationDaysText = activeDraft.durationDaysText,
            onDurationDaysChange = { days -> transformActiveDraft { it.copy(durationDaysText = days) } },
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
            onFrequencyChange = { freq ->
                transformActiveDraft { draft ->
                    when {
                        freq == FrequencyPattern.EVERY_X_HOURS -> draft.copy(
                            selectedFrequency = freq,
                            scheduledTimesList = draft.scheduledTimesList.take(1),
                            hasDifferentDosages = false
                        )
                        freq == FrequencyPattern.EVERY_X_DAYS && draft.scheduledTimesList.size > 1 -> draft.copy(
                            selectedFrequency = freq,
                            isRollingInterval = false
                        )
                        else -> draft.copy(selectedFrequency = freq)
                    }
                }
            },
            intervalHoursText = activeDraft.intervalHoursText,
            onIntervalHoursChange = { hours -> transformActiveDraft { it.copy(intervalHoursText = hours) } },
            intervalDaysText = activeDraft.intervalDaysText,
            onIntervalDaysChange = { days -> transformActiveDraft { it.copy(intervalDaysText = days) } },
            intervalWeeksText = activeDraft.intervalWeeksText,
            onIntervalWeeksChange = { weeks -> transformActiveDraft { it.copy(intervalWeeksText = weeks) } },
            selectedDaysOfWeek = activeDraft.selectedDaysOfWeek,
            onDaysOfWeekChange = { dow -> transformActiveDraft { it.copy(selectedDaysOfWeek = dow) } },
            selectedDaysOfMonth = activeDraft.selectedDaysOfMonth,
            onDaysOfMonthChange = { dom -> transformActiveDraft { it.copy(selectedDaysOfMonth = dom) } },
            scheduledTimesList = activeDraft.scheduledTimesList,
            onScheduledTimesChange = { times ->
                transformActiveDraft { draft ->
                    val collapsed = collapsePerTimeDosageIfSingleSlot(
                        draft = draft,
                        nextTimes = times,
                        nextWeekendTimes = draft.weekendScheduledTimesList
                    )
                    if (collapsed.selectedFrequency == FrequencyPattern.EVERY_X_DAYS && collapsed.scheduledTimesList.size > 1) {
                        collapsed.copy(isRollingInterval = false)
                    } else {
                        collapsed
                    }
                }
            },
            selectedDosePreset = activeDraft.selectedDosePreset,
            onDosePresetChange = { preset -> transformActiveDraft { it.copy(selectedDosePreset = preset) } },
            hasDifferentDosages = activeDraft.hasDifferentDosages,
            onHasDifferentDosagesChange = { diff -> transformActiveDraft { it.copy(hasDifferentDosages = diff) } },
            perTimeDosages = activeDraft.perTimeDosages,
            onPerTimeDosagesChange = { map -> transformActiveDraft { it.copy(perTimeDosages = map) } },
            dosage = activeDraft.dosage,
            onDosageChange = { dose -> transformActiveDraft { it.copy(dosage = dose) } },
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
            onRollingIntervalChange = { rolling -> transformActiveDraft { it.copy(isRollingInterval = rolling) } },
            cycleActiveDaysText = activeDraft.cycleActiveDaysText,
            onCycleActiveDaysChange = { days -> transformActiveDraft { it.copy(cycleActiveDaysText = days) } },
            cycleRestDaysText = activeDraft.cycleRestDaysText,
            onCycleRestDaysChange = { days -> transformActiveDraft { it.copy(cycleRestDaysText = days) } },
            asNeededIntervalHoursText = activeDraft.asNeededIntervalHoursText,
            onAsNeededIntervalHoursChange = { hours -> transformActiveDraft { it.copy(asNeededIntervalHoursText = hours) } },
            asNeededNotifyEligible = activeDraft.asNeededNotifyEligible,
            onAsNeededNotifyEligibleChange = { notify -> transformActiveDraft { it.copy(asNeededNotifyEligible = notify) } },
            showSingleDosageRow = isMultiPhase,
            hasDayOfWeekDosages = activeDraft.hasDayOfWeekDosages,
            onHasDayOfWeekDosagesChange = { dowDosage -> transformActiveDraft { it.copy(hasDayOfWeekDosages = dowDosage) } },
            perDayDosages = activeDraft.perDayDosages,
            onPerDayDosagesChange = { map -> transformActiveDraft { it.copy(perDayDosages = map) } },
            invalidDayKeys = if (showValidationErrors) activeValidation.invalidDayKeys else emptySet(),
            phaseHeaderLabel = if (isMultiPhase) stringResource(R.string.phase_tab_title, safePhaseIndex + 1) else null,
            stateKey = if (isMultiPhase) activeDraft.phaseId else "single",
            weekendScheduledTimesList = activeDraft.weekendScheduledTimesList,
            onWeekendScheduledTimesChange = { wkTimes ->
                transformActiveDraft { draft ->
                    collapsePerTimeDosageIfSingleSlot(
                        draft = draft,
                        nextTimes = draft.scheduledTimesList,
                        nextWeekendTimes = wkTimes
                    )
                }
            },
            onOpenWeekendTimePicker = onOpenWeekendTimePicker,
            resolvedWeekendDaysOption = resolvedWeekendDaysOption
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

/**
 * Promotes the remaining slot's per-time dosage into base [PhaseFormDraft.dosage] and clears
 * [PhaseFormDraft.hasDifferentDosages] when scheduled + weekend distinct times collapse to 1 slot.
 */
internal fun applyPickedTimeToDraft(
    draft: PhaseFormDraft,
    cleanTime: LocalTime,
    editingTimeIndex: Int?,
    isEditingWeekendTime: Boolean
): PhaseFormDraft {
    val targetList = if (isEditingWeekendTime) draft.weekendScheduledTimesList else draft.scheduledTimesList
    val otherList = if (isEditingWeekendTime) draft.scheduledTimesList else draft.weekendScheduledTimesList
    val (nextTimes, nextDosages) = applyPickedTimeToSchedule(
        cleanTime = cleanTime,
        editingTimeIndex = editingTimeIndex,
        scheduledTimesList = targetList,
        perTimeDosages = draft.perTimeDosages,
        dosageText = draft.dosage,
        otherScheduleTimes = otherList
    )
    val baseNext = if (isEditingWeekendTime) {
        draft.copy(weekendScheduledTimesList = nextTimes, perTimeDosages = nextDosages)
    } else {
        draft.copy(
            scheduledTimesList = nextTimes,
            perTimeDosages = nextDosages,
            selectedDosePreset = "Custom"
        )
    }
    // Guard: Collapse hasDifferentDosages and promote surviving slot dosage when merging slots shrinks distinct count to 1
    // Guard: Clear rolling interval if EVERY_X_DAYS now has multiple daily slots
    val collapsed = collapsePerTimeDosageIfSingleSlot(
        draft = baseNext,
        nextTimes = baseNext.scheduledTimesList,
        nextWeekendTimes = baseNext.weekendScheduledTimesList
    )
    return if (collapsed.selectedFrequency == FrequencyPattern.EVERY_X_DAYS && collapsed.scheduledTimesList.size > 1) {
        collapsed.copy(isRollingInterval = false)
    } else {
        collapsed
    }
}

internal fun collapsePerTimeDosageIfSingleSlot(
    draft: PhaseFormDraft,
    nextTimes: List<LocalTime>,
    nextWeekendTimes: List<LocalTime>
): PhaseFormDraft {
    val mergedDistinct = (nextTimes + nextWeekendTimes).distinct()
    if (!draft.hasDifferentDosages || mergedDistinct.size > 1) {
        return draft.copy(
            scheduledTimesList = nextTimes,
            weekendScheduledTimesList = nextWeekendTimes
        )
    }
    val remaining = mergedDistinct.firstOrNull()
    val key = remaining?.let { String.format(java.util.Locale.US, "%02d:%02d", it.hour, it.minute) }
    val promotedDose = key?.let { k ->
        draft.perTimeDosages[k] ?: draft.perTimeDosages.entries.firstOrNull { (ek, _) ->
            normalizeCustomDosageTimeKey(ek) == k
        }?.value
    }?.takeIf { it.isNotBlank() } ?: draft.dosage
    return draft.copy(
        scheduledTimesList = nextTimes,
        weekendScheduledTimesList = nextWeekendTimes,
        dosage = promotedDose,
        hasDifferentDosages = false
    )
}
