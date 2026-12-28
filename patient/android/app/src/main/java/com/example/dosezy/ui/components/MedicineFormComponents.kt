/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.components

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.normalizeArabicDigits
import java.time.LocalDate
import java.time.LocalTime

val DosageUnit.displayName: String
    get() = when (this) {
        DosageUnit.MG -> "mg"
        DosageUnit.MCG -> "mcg"
        // Guard: Use capital 'L' for 'mL' per ISMP and SI standards to avoid clinical confusion with numeral 1
        DosageUnit.ML -> "mL"
        DosageUnit.DROP -> "drop"
        DosageUnit.TABLET -> "tablet"
        DosageUnit.CAPSULE -> "capsule"
        DosageUnit.MEQ -> "mEq"
        DosageUnit.PUFF -> "puff"
        DosageUnit.AMPULE -> "ampule"
        DosageUnit.SPRAY -> "spray"
        DosageUnit.SACHET -> "sachet"
        DosageUnit.SCOOP -> "scoop"
        DosageUnit.G -> "g"
        DosageUnit.IU -> "IU"
        DosageUnit.NONE -> ""
    }

/**
 * Parses hours-between-doses input (integers or decimals like "3.5", "0.5", or comma decimals)
 * into total minutes bounded to 5..1440 (up to 24 hours). Returns null if invalid or out of range (#187).
 */
fun parseIntervalHoursToMinutes(raw: String): Int? {
    val normalized = raw.normalizeArabicDigits().replace(',', '.').trim()
    if (normalized.isEmpty()) return null
    val hours = normalized.toDoubleOrNull() ?: return null
    if (!hours.isFinite() || hours <= 0.0 || hours > 24.0) return null
    val minutes = Math.round(hours * 60.0).toInt()
    return if (minutes in 5..1440) minutes else null
}

fun isMedicineFormValid(
    medicationName: String,
    isDosageValid: Boolean,
    selectedFrequency: FrequencyPattern,
    selectedDaysOfWeek: List<Int>,
    selectedDaysOfMonth: List<Int>,
    intervalWeeksText: String,
    isFiniteCourse: Boolean = false,
    durationDaysText: String = "",
    hasExistingEndDate: Boolean = false,
    intervalHoursText: String = "4",
    intervalDaysText: String = "2",
    cycleActiveDaysText: String = "21",
    cycleRestDaysText: String = "7"
): Boolean {
    // Guard: Reject explicit zero/non-positive durations even when hasExistingEndDate is true on edit
    val isFiniteValid = if (!isFiniteCourse) {
        true
    } else if (durationDaysText.isNotBlank()) {
        (durationDaysText.normalizeArabicDigits().toIntOrNull() ?: 0) > 0
    } else {
        hasExistingEndDate
    }
    val isFrequencyValid = when (selectedFrequency) {
        FrequencyPattern.DAILY, FrequencyPattern.AS_NEEDED -> true
        FrequencyPattern.EVERY_X_HOURS -> parseIntervalHoursToMinutes(intervalHoursText) != null
        FrequencyPattern.EVERY_X_DAYS -> (intervalDaysText.normalizeArabicDigits().toIntOrNull() ?: 0) >= 1
        FrequencyPattern.WEEKLY -> selectedDaysOfWeek.isNotEmpty()
        FrequencyPattern.MONTHLY -> selectedDaysOfMonth.isNotEmpty()
        FrequencyPattern.CUSTOM -> selectedDaysOfWeek.isNotEmpty() && (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 0) >= 1
        FrequencyPattern.CYCLICAL -> {
            val active = cycleActiveDaysText.normalizeArabicDigits().toIntOrNull()
            val rest = cycleRestDaysText.normalizeArabicDigits().toIntOrNull()
            active != null && active > 0 && rest != null && rest >= 0
        }
    }
    return isFiniteValid && medicationName.isNotBlank() && isDosageValid && isFrequencyValid
}

data class MedicineFormValidationResult(
    val isValid: Boolean,
    val isNameValid: Boolean,
    val isDosageValid: Boolean,
    val isFrequencyValid: Boolean,
    val isFiniteDurationValid: Boolean,
    val invalidTimeSlotKeys: Set<String> = emptySet(),
    val invalidDayKeys: Set<String> = emptySet()
)

fun validateMedicineForm(
    medicationName: String,
    dosage: String,
    hasDifferentDosages: Boolean,
    scheduledTimesList: List<LocalTime>,
    perTimeDosages: Map<String, String>,
    selectedFrequency: FrequencyPattern,
    selectedDaysOfWeek: List<Int>,
    selectedDaysOfMonth: List<Int>,
    intervalWeeksText: String,
    isFiniteCourse: Boolean = false,
    durationDaysText: String = "",
    hasExistingEndDate: Boolean = false,
    cycleActiveDaysText: String = "21",
    cycleRestDaysText: String = "7",
    intervalHoursText: String = "4",
    intervalDaysText: String = "2",
    hasDayOfWeekDosages: Boolean = false,
    perDayDosages: Map<String, String> = emptyMap(),
    selectedDosageUnit: DosageUnit = DosageUnit.MG
): MedicineFormValidationResult {
    val isNameValid = medicationName.isNotBlank()
    val isOptionalNoDosage = selectedDosageUnit == DosageUnit.NONE

    val invalidSlots = if (!isOptionalNoDosage && hasDifferentDosages && scheduledTimesList.size > 1 && selectedFrequency != FrequencyPattern.AS_NEEDED) {
        scheduledTimesList.mapNotNull { t ->
            val key = String.format(java.util.Locale.US, "%02d:%02d", t.hour, t.minute)
            val valueStr = perTimeDosages[key] ?: (if (dosage.isNotBlank()) dosage else null)
            val d = valueStr?.normalizeArabicDigits()?.toDoubleOrNull()
            if (d == null || d <= 0.0) key else null
        }.toSet()
    } else {
        emptySet()
    }

    val activeWeekdaysForValidation = if (
        (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) &&
        selectedDaysOfWeek.isNotEmpty()
    ) {
        selectedDaysOfWeek.distinct().sorted()
    } else {
        (1..7).toList()
    }

    val invalidDays = if (!isOptionalNoDosage && hasDayOfWeekDosages && selectedFrequency != FrequencyPattern.AS_NEEDED) {
        activeWeekdaysForValidation.mapNotNull { dayVal ->
            val key = dayVal.toString()
            val valueStr = perDayDosages[key] ?: (if (dosage.isNotBlank()) dosage else null)
            val d = valueStr?.normalizeArabicDigits()?.toDoubleOrNull()
            if (d == null || d <= 0.0) key else null
        }.toSet()
    } else {
        emptySet()
    }

    val isDosageValid = when {
        isOptionalNoDosage -> dosage.isBlank() || ((dosage.normalizeArabicDigits().toDoubleOrNull() ?: -1.0) >= 0.0)
        hasDifferentDosages && scheduledTimesList.size > 1 && selectedFrequency != FrequencyPattern.AS_NEEDED ->
            invalidSlots.isEmpty() && invalidDays.isEmpty()
        else -> {
            val d = dosage.normalizeArabicDigits().toDoubleOrNull()
            d != null && d > 0.0 && invalidDays.isEmpty()
        }
    }

    val isFrequencyValid = when (selectedFrequency) {
        FrequencyPattern.DAILY, FrequencyPattern.AS_NEEDED -> true
        FrequencyPattern.EVERY_X_HOURS -> parseIntervalHoursToMinutes(intervalHoursText) != null
        FrequencyPattern.EVERY_X_DAYS -> (intervalDaysText.normalizeArabicDigits().toIntOrNull() ?: 0) >= 1
        FrequencyPattern.WEEKLY -> selectedDaysOfWeek.isNotEmpty()
        FrequencyPattern.MONTHLY -> selectedDaysOfMonth.isNotEmpty()
        FrequencyPattern.CUSTOM -> selectedDaysOfWeek.isNotEmpty() && (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 0) >= 1
        FrequencyPattern.CYCLICAL -> {
            // Guard: Require explicit positive active days and non-negative rest days without silent blank defaults
            val active = cycleActiveDaysText.normalizeArabicDigits().toIntOrNull()
            val rest = cycleRestDaysText.normalizeArabicDigits().toIntOrNull()
            active != null && active > 0 && rest != null && rest >= 0
        }
    }

    // Guard: Reject explicit zero or non-positive duration text even when editing an existing finite course
    val isFiniteValid = if (!isFiniteCourse) {
        true
    } else if (durationDaysText.isNotBlank()) {
        (durationDaysText.normalizeArabicDigits().toIntOrNull() ?: 0) > 0
    } else {
        hasExistingEndDate
    }

    val isValid = isNameValid && isDosageValid && isFrequencyValid && isFiniteValid

    return MedicineFormValidationResult(
        isValid = isValid,
        isNameValid = isNameValid,
        isDosageValid = isDosageValid,
        isFrequencyValid = isFrequencyValid,
        isFiniteDurationValid = isFiniteValid,
        invalidTimeSlotKeys = invalidSlots,
        invalidDayKeys = invalidDays
    )
}

// Guard: Validate that target userId is present and non-blank to prevent SQLiteConstraintException foreign key crash
fun isMedicineFormReady(isFormValid: Boolean, userId: String?): Boolean {
    return isFormValid && !userId.isNullOrBlank()
}

// -------------------------------------------------------------------------------------------------
// Backward-compatible delegates to focused components in com.example.dosezy.ui.components.form
// -------------------------------------------------------------------------------------------------

@Composable
fun MedicineIdentificationCard(
    medicineImagePath: String?,
    selectedPillShape: PillShape,
    selectedPillColor: String,
    medicationName: String,
    onImageSelected: (String?) -> Unit,
    onVisualSelected: (PillShape, String) -> Unit,
    onMedicationNameChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isNameError: Boolean = false,
    nameErrorMessage: String? = null,
    onDraftImageCreated: ((String) -> Unit)? = null,
    referenceSuggestions: List<com.example.dosezy.data.reference.MedicineReferenceProduct> = emptyList(),
    onReferenceSuggestionSelected: ((com.example.dosezy.data.reference.MedicineReferenceProduct) -> Unit)? = null
) = com.example.dosezy.ui.components.form.MedicineIdentificationCard(
    medicineImagePath = medicineImagePath,
    selectedPillShape = selectedPillShape,
    selectedPillColor = selectedPillColor,
    medicationName = medicationName,
    onImageSelected = onImageSelected,
    onVisualSelected = onVisualSelected,
    onMedicationNameChange = onMedicationNameChange,
    modifier = modifier,
    isNameError = isNameError,
    nameErrorMessage = nameErrorMessage,
    onDraftImageCreated = onDraftImageCreated,
    referenceSuggestions = referenceSuggestions,
    onReferenceSuggestionSelected = onReferenceSuggestionSelected
)

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun MedicineTimingsAndDosagesCard(
    selectedFrequency: FrequencyPattern,
    onFrequencyChange: (FrequencyPattern) -> Unit,
    intervalHoursText: String,
    onIntervalHoursChange: (String) -> Unit,
    intervalDaysText: String,
    onIntervalDaysChange: (String) -> Unit,
    intervalWeeksText: String,
    onIntervalWeeksChange: (String) -> Unit,
    selectedDaysOfWeek: List<Int>,
    onDaysOfWeekChange: (List<Int>) -> Unit,
    selectedDaysOfMonth: List<Int>,
    onDaysOfMonthChange: (List<Int>) -> Unit,
    scheduledTimesList: List<LocalTime>,
    onScheduledTimesChange: (List<LocalTime>) -> Unit,
    selectedDosePreset: String,
    onDosePresetChange: (String) -> Unit,
    hasDifferentDosages: Boolean,
    onHasDifferentDosagesChange: (Boolean) -> Unit,
    perTimeDosages: Map<String, String>,
    onPerTimeDosagesChange: (Map<String, String>) -> Unit,
    dosage: String,
    onDosageChange: (String) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    timeFormat: TimeFormat,
    defaultInitialTime: LocalTime,
    onOpenTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    isDosageError: Boolean = false,
    dosageErrorMessage: String? = null,
    invalidTimeSlotKeys: Set<String> = emptySet(),
    isFrequencyError: Boolean = false,
    frequencyErrorMessage: String? = null,
    isRollingInterval: Boolean = false,
    onRollingIntervalChange: (Boolean) -> Unit = {},
    cycleActiveDaysText: String = "21",
    onCycleActiveDaysChange: (String) -> Unit = {},
    cycleRestDaysText: String = "7",
    onCycleRestDaysChange: (String) -> Unit = {},
    asNeededIntervalHoursText: String = "",
    onAsNeededIntervalHoursChange: (String) -> Unit = {},
    asNeededNotifyEligible: Boolean = true,
    onAsNeededNotifyEligibleChange: (Boolean) -> Unit = {},
    showSingleDosageRow: Boolean = true,
    hasDayOfWeekDosages: Boolean = false,
    onHasDayOfWeekDosagesChange: (Boolean) -> Unit = {},
    perDayDosages: Map<String, String> = emptyMap(),
    onPerDayDosagesChange: (Map<String, String>) -> Unit = {},
    invalidDayKeys: Set<String> = emptySet(),
    phaseHeaderLabel: String? = null,
    weekendScheduledTimesList: List<LocalTime> = emptyList(),
    onWeekendScheduledTimesChange: (List<LocalTime>) -> Unit = {},
    onOpenWeekendTimePicker: (timeIndex: Int?, initialTime: LocalTime) -> Unit = { _, _ -> },
    resolvedWeekendDaysOption: com.example.dosezy.data.model.WeekendDays = com.example.dosezy.data.model.WeekendDays.SAT_SUN
) = com.example.dosezy.ui.components.form.MedicineTimingsAndDosagesCard(
    selectedFrequency = selectedFrequency,
    onFrequencyChange = onFrequencyChange,
    intervalHoursText = intervalHoursText,
    onIntervalHoursChange = onIntervalHoursChange,
    intervalDaysText = intervalDaysText,
    onIntervalDaysChange = onIntervalDaysChange,
    intervalWeeksText = intervalWeeksText,
    onIntervalWeeksChange = onIntervalWeeksChange,
    selectedDaysOfWeek = selectedDaysOfWeek,
    onDaysOfWeekChange = onDaysOfWeekChange,
    selectedDaysOfMonth = selectedDaysOfMonth,
    onDaysOfMonthChange = onDaysOfMonthChange,
    scheduledTimesList = scheduledTimesList,
    onScheduledTimesChange = onScheduledTimesChange,
    selectedDosePreset = selectedDosePreset,
    onDosePresetChange = onDosePresetChange,
    hasDifferentDosages = hasDifferentDosages,
    onHasDifferentDosagesChange = onHasDifferentDosagesChange,
    perTimeDosages = perTimeDosages,
    onPerTimeDosagesChange = onPerTimeDosagesChange,
    dosage = dosage,
    onDosageChange = onDosageChange,
    selectedDosageUnit = selectedDosageUnit,
    onDosageUnitChange = onDosageUnitChange,
    timeFormat = timeFormat,
    defaultInitialTime = defaultInitialTime,
    onOpenTimePicker = onOpenTimePicker,
    modifier = modifier,
    isDosageError = isDosageError,
    dosageErrorMessage = dosageErrorMessage,
    invalidTimeSlotKeys = invalidTimeSlotKeys,
    isFrequencyError = isFrequencyError,
    frequencyErrorMessage = frequencyErrorMessage,
    isRollingInterval = isRollingInterval,
    onRollingIntervalChange = onRollingIntervalChange,
    cycleActiveDaysText = cycleActiveDaysText,
    onCycleActiveDaysChange = onCycleActiveDaysChange,
    cycleRestDaysText = cycleRestDaysText,
    onCycleRestDaysChange = onCycleRestDaysChange,
    asNeededIntervalHoursText = asNeededIntervalHoursText,
    onAsNeededIntervalHoursChange = onAsNeededIntervalHoursChange,
    asNeededNotifyEligible = asNeededNotifyEligible,
    onAsNeededNotifyEligibleChange = onAsNeededNotifyEligibleChange,
    showSingleDosageRow = showSingleDosageRow,
    hasDayOfWeekDosages = hasDayOfWeekDosages,
    onHasDayOfWeekDosagesChange = onHasDayOfWeekDosagesChange,
    perDayDosages = perDayDosages,
    onPerDayDosagesChange = onPerDayDosagesChange,
    invalidDayKeys = invalidDayKeys,
    phaseHeaderLabel = phaseHeaderLabel,
    weekendScheduledTimesList = weekendScheduledTimesList,
    onWeekendScheduledTimesChange = onWeekendScheduledTimesChange,
    onOpenWeekendTimePicker = onOpenWeekendTimePicker,
    resolvedWeekendDaysOption = resolvedWeekendDaysOption
)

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
) = com.example.dosezy.ui.components.form.MedicineCourseDurationCard(
    isFiniteCourse = isFiniteCourse,
    onIsFiniteCourseChange = onIsFiniteCourseChange,
    selectedStartDate = selectedStartDate,
    onStartDateChange = onStartDateChange,
    durationDaysText = durationDaysText,
    onDurationDaysChange = onDurationDaysChange,
    calculatedEndDate = calculatedEndDate,
    modifier = modifier,
    isDurationError = isDurationError,
    durationErrorMessage = durationErrorMessage,
    isMultiPhase = isMultiPhase,
    onIsMultiPhaseChange = onIsMultiPhaseChange,
    phaseLabel = phaseLabel,
    canSelectOngoing = canSelectOngoing,
    showMultiPhaseToggle = showMultiPhaseToggle
)

@Composable
fun MedicineStockInventoryCard(
    currentStockText: String,
    onCurrentStockChange: (String) -> Unit,
    refillThresholdText: String,
    onRefillThresholdChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    medicationName: String = "",
    isSharedStockEnabled: Boolean = false,
    onSharedStockToggle: ((Boolean) -> Unit)? = null,
    availableSharedStocks: List<com.example.dosezy.data.model.SharedStock> = emptyList(),
    selectedSharedStockId: String? = null,
    onSelectSharedStock: ((com.example.dosezy.data.model.SharedStock) -> Unit)? = null,
    onCreateSharedStock: ((name: String, currentStock: Double?, refillThreshold: Double?) -> Unit)? = null,
    showSharedStockRequiredError: Boolean = false
) = com.example.dosezy.ui.components.form.MedicineStockInventoryCard(
    currentStockText = currentStockText,
    onCurrentStockChange = onCurrentStockChange,
    refillThresholdText = refillThresholdText,
    onRefillThresholdChange = onRefillThresholdChange,
    modifier = modifier,
    medicationName = medicationName,
    isSharedStockEnabled = isSharedStockEnabled,
    onSharedStockToggle = onSharedStockToggle,
    availableSharedStocks = availableSharedStocks,
    selectedSharedStockId = selectedSharedStockId,
    onSelectSharedStock = onSelectSharedStock,
    onCreateSharedStock = onCreateSharedStock,
    showSharedStockRequiredError = showSharedStockRequiredError
)

@Composable
fun MedicineNotesCard(
    doctorNotes: String,
    onDoctorNotesChange: (String) -> Unit,
    modifier: Modifier = Modifier
) = com.example.dosezy.ui.components.form.MedicineNotesCard(
    doctorNotes = doctorNotes,
    onDoctorNotesChange = onDoctorNotesChange,
    modifier = modifier
)

@Composable
fun MedicineReminderStyleCard(
    selectedReminderType: com.example.dosezy.data.model.ReminderType?,
    onReminderTypeChange: (com.example.dosezy.data.model.ReminderType?) -> Unit,
    profileDefaultType: com.example.dosezy.data.model.ReminderType = com.example.dosezy.data.model.ReminderType.ALARM,
    modifier: Modifier = Modifier
) = com.example.dosezy.ui.components.form.MedicineReminderStyleCard(
    selectedReminderType = selectedReminderType,
    onReminderTypeChange = onReminderTypeChange,
    profileDefaultType = profileDefaultType,
    modifier = modifier
)

@Composable
fun MedicineDosageCard(
    dosage: String,
    onDosageChange: (String) -> Unit,
    selectedDosageUnit: DosageUnit,
    onDosageUnitChange: (DosageUnit) -> Unit,
    modifier: Modifier = Modifier,
    isDosageError: Boolean = false,
    dosageErrorMessage: String? = null,
    referenceStrengthOptions: List<com.example.dosezy.data.reference.MedicineReferenceVariant> = emptyList(),
    referenceOptionsIncludeForm: Boolean = false,
    selectedReferenceVariant: com.example.dosezy.data.reference.MedicineReferenceVariant? = null,
    onReferenceVariantSelected: ((com.example.dosezy.data.reference.MedicineReferenceVariant) -> Unit)? = null,
    selectedMedicationForm: com.example.dosezy.data.model.MedicationForm? = null,
    onMedicationFormChange: ((com.example.dosezy.data.model.MedicationForm?) -> Unit)? = null,
    isDetailInNotes: Boolean = false,
    onCopyDetailToNotes: ((String) -> Unit)? = null,
    onRemoveDetailFromNotes: ((String) -> Unit)? = null
) = com.example.dosezy.ui.components.form.MedicineDosageCard(
    dosage = dosage,
    onDosageChange = onDosageChange,
    selectedDosageUnit = selectedDosageUnit,
    onDosageUnitChange = onDosageUnitChange,
    modifier = modifier,
    isDosageError = isDosageError,
    dosageErrorMessage = dosageErrorMessage,
    referenceStrengthOptions = referenceStrengthOptions,
    referenceOptionsIncludeForm = referenceOptionsIncludeForm,
    selectedReferenceVariant = selectedReferenceVariant,
    onReferenceVariantSelected = onReferenceVariantSelected,
    selectedMedicationForm = selectedMedicationForm,
    onMedicationFormChange = onMedicationFormChange,
    isDetailInNotes = isDetailInNotes,
    onCopyDetailToNotes = onCopyDetailToNotes,
    onRemoveDetailFromNotes = onRemoveDetailFromNotes
)

@Composable
fun MedicineFormStepProgress(
    currentStep: Int,
    onStepClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxStepUnlocked: Int = currentStep,
    isStepValid: ((Int) -> Boolean)? = null
) = com.example.dosezy.ui.components.form.MedicineFormStepProgress(
    currentStep = currentStep,
    onStepClick = onStepClick,
    modifier = modifier,
    maxStepUnlocked = maxStepUnlocked,
    isStepValid = isStepValid
)

/**
 * Returns true when the software keyboard (IME) occupies bottom screen space so wizard bottom
 * navigation buttons can hide and reclaim vertical space during text entry.
 */
internal fun shouldHideWizardBottomBarForIme(imeBottomPx: Int): Boolean = imeBottomPx > 0

/**
 * Shared Scaffold bottomBar host for Add/Edit Medicine wizards: preserves system nav and keyboard
 * window insets in [Scaffold]'s bottomBar while collapsing the navigation button strip whenever the keyboard is open.
 */
@Composable
fun MedicineWizardBottomBarContainer(
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val isKeyboardOpen = shouldHideWizardBottomBarForIme(WindowInsets.ime.getBottom(density))
    // Guard: Keep bottom inset spacing active when IME hides buttons and match 3-button nav bar background to bottomBar surface in Light & Dark themes (#BUG-NAVBAR-BG-MATCH)
    Column(modifier = Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = visible && !isKeyboardOpen,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            content()
        }
        if (isKeyboardOpen) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsBottomHeight(WindowInsets.ime)
            )
        } else if (visible) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsBottomHeight(WindowInsets.navigationBars)
                    .background(MaterialTheme.colorScheme.surface)
            )
        } else {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsBottomHeight(WindowInsets.navigationBars)
            )
        }
    }
}


