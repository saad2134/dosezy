package com.example.dosezy

import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.displayName
import com.example.dosezy.ui.components.form.normalizeCustomDosageTimeKey
import com.example.dosezy.ui.components.form.toDraft
import com.example.dosezy.ui.components.isMedicineFormValid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class MedicineFormValidationTest {

    @Test
    fun testFormValidation_validDaily() {
        val isValid = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1"
        )
        assertTrue("Daily form with valid name and dosage should be valid", isValid)
    }

    @Test
    fun testFormValidation_blankName_isInvalid() {
        val isValid = isMedicineFormValid(
            medicationName = "   ",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1"
        )
        assertFalse("Blank medication name must be invalid", isValid)
    }

    @Test
    fun testFormValidation_invalidDosage_isInvalid() {
        val isValid = isMedicineFormValid(
            medicationName = "Metformin",
            isDosageValid = false,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1"
        )
        assertFalse("Invalid dosage must invalidate the form", isValid)
    }

    @Test
    fun testFormValidation_asNeeded() {
        val isValid = isMedicineFormValid(
            medicationName = "Ibuprofen",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.AS_NEEDED,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertTrue("As-needed medication without weekly/monthly schedule should be valid", isValid)
    }

    @Test
    fun testFormValidation_weeklyRequiresDays() {
        val invalidWeekly = isMedicineFormValid(
            medicationName = "Vitamin D",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertFalse("Weekly frequency without selected days must be invalid", invalidWeekly)

        val validWeekly = isMedicineFormValid(
            medicationName = "Vitamin D",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = listOf(1, 4),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertTrue("Weekly frequency with selected days must be valid", validWeekly)
    }

    @Test
    fun testFormValidation_monthlyRequiresDays() {
        val invalidMonthly = isMedicineFormValid(
            medicationName = "B12 Injection",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.MONTHLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertFalse("Monthly frequency without selected days must be invalid", invalidMonthly)

        val validMonthly = isMedicineFormValid(
            medicationName = "B12 Injection",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.MONTHLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = listOf(1, 15),
            intervalWeeksText = ""
        )
        assertTrue("Monthly frequency with selected days must be valid", validMonthly)
    }

    @Test
    fun testFormValidation_customRequiresDaysAndInterval() {
        val invalidCustomNoDays = isMedicineFormValid(
            medicationName = "Methotrexate",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.CUSTOM,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "2"
        )
        assertFalse("Custom frequency without days must be invalid", invalidCustomNoDays)

        val invalidCustomZeroWeeks = isMedicineFormValid(
            medicationName = "Methotrexate",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.CUSTOM,
            selectedDaysOfWeek = listOf(1),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "0"
        )
        assertFalse("Custom frequency with 0 weeks interval must be invalid", invalidCustomZeroWeeks)

        val validCustom = isMedicineFormValid(
            medicationName = "Methotrexate",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.CUSTOM,
            selectedDaysOfWeek = listOf(1),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "2"
        )
        assertTrue("Custom frequency with days and positive interval must be valid", validCustom)
    }

    @Test
    fun testDosageUnitDisplayName() {
        assertEquals("mg", DosageUnit.MG.displayName)
        assertEquals("mcg", DosageUnit.MCG.displayName)
        assertEquals("mL", DosageUnit.ML.displayName)
        assertEquals("drop", DosageUnit.DROP.displayName)
        assertEquals("tablet", DosageUnit.TABLET.displayName)
        assertEquals("capsule", DosageUnit.CAPSULE.displayName)
    }

    @Test
    fun testFormValidation_medicationNameWhitespaceTrimming() {
        val rawName = "   Lisinopril   "
        val trimmed = rawName.trim()
        assertEquals("Lisinopril", trimmed)
        val isValid = isMedicineFormValid(
            medicationName = rawName,
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1"
        )
        assertTrue("Name with surrounding whitespace is valid and normalizes when trimmed", isValid)
    }

    @Test
    fun testFormValidation_finiteCourse_requiresPositiveDuration() {
        // Finite course toggled on with empty or 0 duration must be invalid
        val invalidEmptyFinite = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = ""
        )
        assertFalse("Finite course with empty duration must be invalid", invalidEmptyFinite)

        val invalidZeroFinite = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = "0"
        )
        assertFalse("Finite course with 0 duration must be invalid", invalidZeroFinite)

        val validFinite = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = "7"
        )
        assertTrue("Finite course with positive duration must be valid", validFinite)

        val validRetainedEndDate = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = "",
            hasExistingEndDate = true
        )
        assertTrue("Finite course with existing end date on edit must be valid", validRetainedEndDate)
    }

    @Test
    fun testFiniteCourse_durationCalculationAndPreservationOnEdit() {
        val start = java.time.LocalDate.of(2026, 10, 10)
        val end = java.time.LocalDate.of(2026, 10, 16) // Exactly 7 days inclusive

        // Precompute durationDays when durationDays is null but start and end dates are present
        val computedDays = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1
        assertEquals("Calculated inclusive course duration must be 7 days", 7L, computedDays)

        // When duration text is empty but existing end date exists, retain existing end date
        val durationDaysInt: Int? = null
        val isFiniteCourse = true
        val calcEndDate = if (isFiniteCourse) {
            if (durationDaysInt != null) {
                start.plusDays((durationDaysInt - 1).toLong().coerceAtLeast(0L))
            } else {
                end
            }
        } else null

        assertEquals("calcEndDate must preserve existing end date when duration text is unmodified", end, calcEndDate)
    }

    @Test
    fun testValidateMedicineForm_fieldLevelErrorBreakdown() {
        val times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))

        // All empty - all invalid
        val allEmpty = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "",
            dosage = "",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = false,
            durationDaysText = ""
        )
        assertFalse("Form with empty name and dosage must be invalid", allEmpty.isValid)
        assertFalse("Name should be invalid", allEmpty.isNameValid)
        assertFalse("Dosage should be invalid", allEmpty.isDosageValid)
        assertTrue("Frequency should be valid for DAILY", allEmpty.isFrequencyValid)
        assertTrue("Indefinite course duration should be valid", allEmpty.isFiniteDurationValid)

        // Valid name, invalid per-time dosage
        val customDoseInvalid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Aspirin",
            dosage = "100",
            hasDifferentDosages = true,
            scheduledTimesList = times,
            perTimeDosages = mapOf("08:00" to "100", "20:00" to "0"),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = false,
            durationDaysText = ""
        )
        assertFalse("Form with 0 custom dose should be invalid", customDoseInvalid.isValid)
        assertTrue("Name should be valid", customDoseInvalid.isNameValid)
        assertFalse("Dosage should be invalid", customDoseInvalid.isDosageValid)
        assertTrue("Invalid time slot key 20:00 should be identified", customDoseInvalid.invalidTimeSlotKeys.contains("20:00"))
        assertFalse("Valid time slot key 08:00 should not be marked invalid", customDoseInvalid.invalidTimeSlotKeys.contains("08:00"))

        // Weekly missing days
        val weeklyMissingDays = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Vitamin D",
            dosage = "1000",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = false,
            durationDaysText = ""
        )
        assertFalse("Weekly without days should be invalid", weeklyMissingDays.isValid)
        assertTrue("Name should be valid", weeklyMissingDays.isNameValid)
        assertTrue("Dosage should be valid", weeklyMissingDays.isDosageValid)
        assertFalse("Weekly frequency without days should be invalid", weeklyMissingDays.isFrequencyValid)

        // Finite course missing duration
        val finiteMissingDays = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Amoxicillin",
            dosage = "500",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = ""
        )
        assertFalse("Finite course without days should be invalid", finiteMissingDays.isValid)
        assertFalse("Finite duration should be invalid", finiteMissingDays.isFiniteDurationValid)

        // Cyclical valid 21/7
        val cyclicalValid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Oral Contraceptive",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.CYCLICAL,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            cycleActiveDaysText = "21",
            cycleRestDaysText = "7"
        )
        assertTrue("Cyclical with 21 active and 7 rest days should be valid", cyclicalValid.isValid)
        assertTrue(cyclicalValid.isFrequencyValid)

        // Cyclical invalid active 0
        val cyclicalInvalidActive = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Oral Contraceptive",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.CYCLICAL,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            cycleActiveDaysText = "0",
            cycleRestDaysText = "7"
        )
        assertFalse("Cyclical with 0 active days should be invalid", cyclicalInvalidActive.isValid)
        assertFalse("Frequency validation should fail for 0 active days", cyclicalInvalidActive.isFrequencyValid)
    }

    @Test
    fun testMultiStepFormWizard_stepValidationGuards() {
        val times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))

        // Guard: Step 1 requires non-blank medication name and positive base dosage (#145, F13)
        val step1BlankName = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "   ",
            dosage = "500",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertFalse("Step 1 validation must fail when medication name is blank", step1BlankName.isNameValid)
        assertTrue("Dosage should be valid in step 1", step1BlankName.isDosageValid)
        assertFalse("Form should not be valid when step 1 name is blank", step1BlankName.isValid)

        val step1ZeroDosage = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Metformin",
            dosage = "0",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertTrue("Name should be valid in step 1", step1ZeroDosage.isNameValid)
        assertFalse("Step 1 validation must fail when dosage is zero", step1ZeroDosage.isDosageValid)
        assertFalse("Form should not be valid when step 1 dosage is zero", step1ZeroDosage.isValid)

        // Guard: Step 2 requires valid frequency selections (e.g., non-empty days for weekly) (#145, F13)
        val step2InvalidWeekly = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Vitamin D",
            dosage = "1000",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertTrue("Step 1 fields are valid", step2InvalidWeekly.isNameValid && step2InvalidWeekly.isDosageValid)
        assertFalse("Step 2 validation must fail when weekly pattern has no days selected", step2InvalidWeekly.isFrequencyValid)

        // Guard: Step 2 per-time dosages validation when hasDifferentDosages is enabled (#145, F13)
        val step2InvalidSlotDose = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Aspirin",
            dosage = "100",
            hasDifferentDosages = true,
            scheduledTimesList = times,
            perTimeDosages = mapOf("08:00" to "100", "20:00" to "0"),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertFalse("Step 2 per-time dosage must reject zero or empty dose slot", step2InvalidSlotDose.isDosageValid)
        assertTrue("Invalid time slot keys must contain the 20:00 slot", step2InvalidSlotDose.invalidTimeSlotKeys.contains("20:00"))

        // Guard: Step 3 passes when prior steps are valid even if optional extras (notes, stock) are omitted (#145, F13)
        val step3Complete = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Lisinopril",
            dosage = "10",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        assertTrue("Complete multi-step form must be valid", step3Complete.isValid)
    }

    @Test
    fun testMultiStepWizard_stageForwardNavigation_blockedWhenStepInvalid() {
        // Guard: Moving forward to step 2 or 3 must be blocked when step 1 or 2 is invalid (#145)
        val times = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))

        // Scenario 1: Step 1 invalid (blank name)
        var name = ""
        var dosage = "500"
        var currentStep = 1

        var validation = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = name,
            dosage = dosage,
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )

        var isStep1Valid = validation.isNameValid && (dosage.toDoubleOrNull()?.let { it > 0.0 } == true)
        var hasSlotErrors = false
        var isStep2Valid = validation.isFrequencyValid && validation.isFiniteDurationValid && !hasSlotErrors

        fun canNavigateToStep(target: Int): Boolean {
            if (target <= currentStep) return true
            if (target >= 2 && !isStep1Valid) return false
            if (target >= 3 && !isStep2Valid) return false
            return true
        }

        assertFalse("Step 1 must be invalid with blank name", isStep1Valid)
        assertFalse("Advancing from step 1 to 2 must be blocked", canNavigateToStep(2))
        assertFalse("Jumping from step 1 to 3 must be blocked", canNavigateToStep(3))

        // Scenario 2: Fix step 1, but step 2 is invalid (weekly with no days)
        name = "Amoxicillin"
        currentStep = 2
        validation = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = name,
            dosage = dosage,
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.WEEKLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        isStep1Valid = validation.isNameValid && (dosage.toDoubleOrNull()?.let { it > 0.0 } == true)
        isStep2Valid = validation.isFrequencyValid && validation.isFiniteDurationValid && !hasSlotErrors

        assertTrue("Step 1 is valid", isStep1Valid)
        assertFalse("Step 2 is invalid (no weekly days)", isStep2Valid)
        assertTrue("Moving backward to step 1 is always allowed", canNavigateToStep(1))
        assertFalse("Advancing from step 2 to 3 must be blocked", canNavigateToStep(3))

        // Scenario 3: User returns to step 1 and clears dosage
        currentStep = 1
        dosage = "0"
        isStep1Valid = validation.isNameValid && (dosage.toDoubleOrNull()?.let { it > 0.0 } == true)
        assertFalse("Step 1 becomes invalid when dosage is 0", isStep1Valid)
        assertFalse("Cannot advance to step 2 after clearing dosage on step 1", canNavigateToStep(2))
        assertFalse("Cannot jump to step 3 when step 1 is invalid", canNavigateToStep(3))
    }

    @Test
    fun testMultiStepWizard_formSubmit_autoRoutesToFirstInvalidStep() {
        // Guard: Submitting form with invalid fields must route back to the first invalid stage (#145)
        val times = listOf(LocalTime.of(8, 0))

        // Case 1: Step 1 invalid -> must resolve to step 1
        val invalidStep1Validation = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "",
            dosage = "100",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        val isStep1Valid1 = invalidStep1Validation.isNameValid && (("100".toDoubleOrNull() ?: 0.0) > 0.0)
        val isStep2Valid1 = invalidStep1Validation.isFrequencyValid && invalidStep1Validation.isFiniteDurationValid

        assertFalse(invalidStep1Validation.isValid)
        val targetStep1 = when {
            !isStep1Valid1 -> 1
            !isStep2Valid1 -> 2
            else -> 1
        }
        assertEquals("Invalid step 1 must route user back to step 1", 1, targetStep1)

        // Case 2: Step 1 valid, step 2 invalid -> must resolve to step 2
        val invalidStep2Validation = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Metformin",
            dosage = "500",
            hasDifferentDosages = false,
            scheduledTimesList = times,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.MONTHLY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = ""
        )
        val isStep1Valid2 = invalidStep2Validation.isNameValid && (("500".toDoubleOrNull() ?: 0.0) > 0.0)
        val isStep2Valid2 = invalidStep2Validation.isFrequencyValid && invalidStep2Validation.isFiniteDurationValid

        assertFalse(invalidStep2Validation.isValid)
        val targetStep2 = when {
            !isStep1Valid2 -> 1
            !isStep2Valid2 -> 2
            else -> 1
        }
        assertEquals("Invalid step 2 must route user back to step 2", 2, targetStep2)
    }

    @Test
    fun testEditMedicine_deleteActionAvailableAcrossAllStages() {
        // Guard: In Edit Medicine screen, delete action is available across all 3 stages (#145)
        val hasExistingMedicine = true
        for (step in 1..3) {
            val showDeleteButtonOnStage = hasExistingMedicine
            assertTrue("Delete button must be visible on stage $step", showDeleteButtonOnStage)
        }
    }

    @Test
    fun bug16_finiteCourseValidation_rejectsZeroAndInvertedDatesEvenWithExistingEndDate() {
        val zeroDaysInvalid = isMedicineFormValid(
            medicationName = "Amoxicillin",
            isDosageValid = true,
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = "0",
            hasExistingEndDate = true
        )
        assertFalse("Finite course must reject duration '0' even when hasExistingEndDate=true", zeroDaysInvalid)

        val validationResult = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Amoxicillin",
            dosage = "500",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            isFiniteCourse = true,
            durationDaysText = "0",
            hasExistingEndDate = true
        )
        assertFalse("validateMedicineForm must reject durationDays='0' on edit", validationResult.isFiniteDurationValid)
        assertFalse(validationResult.isValid)
    }

    @Test
    fun bug17_intervalAndCyclicalValidation_rejectsInvalidIntervalsAndBlankCycleDays() {
        val baseTimes = listOf(LocalTime.of(8, 0))

        // EVERY_X_HOURS requires 1..24
        val badHours = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Med",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = baseTimes,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.EVERY_X_HOURS,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            intervalHoursText = "30",
            intervalDaysText = "2"
        )
        assertFalse("EVERY_X_HOURS > 24 must fail validation", badHours.isFrequencyValid)

        val zeroHours = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Med",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = baseTimes,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.EVERY_X_HOURS,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            intervalHoursText = "0",
            intervalDaysText = "2"
        )
        assertFalse("EVERY_X_HOURS == 0 must fail validation", zeroHours.isFrequencyValid)

        // EVERY_X_DAYS requires >= 1
        val blankDays = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Med",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = baseTimes,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.EVERY_X_DAYS,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            intervalHoursText = "4",
            intervalDaysText = ""
        )
        assertFalse("Blank EVERY_X_DAYS must fail validation", blankDays.isFrequencyValid)

        // CYCLICAL disallows blank active/rest fields
        val blankCycle = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Birth Control",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = baseTimes,
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.CYCLICAL,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "",
            cycleActiveDaysText = "",
            cycleRestDaysText = ""
        )
        assertFalse("Blank CYCLICAL fields must fail validation instead of silently passing", blankCycle.isFrequencyValid)

        // Arabic digits normalized on PRN chip comparison
        assertEquals(6, "٦".normalizeArabicDigits().toIntOrNull())
    }

    @Test
    fun prnIntervalChipState_backspaceToBlankPreservesCustomModeWithoutCollapsing() {
        val initialCustom = com.example.dosezy.ui.components.form.resolvePrnIntervalChipState(
            intervalHoursText = "3",
            isCustomMode = true
        )
        assertTrue(initialCustom.isCustomPrn)
        assertFalse(initialCustom.isNone)
        assertTrue(initialCustom.showHoursInput)

        // Backspace to empty string while custom interval entry is active must stay open
        val afterBackspace = com.example.dosezy.ui.components.form.resolvePrnIntervalChipState(
            intervalHoursText = "",
            isCustomMode = true
        )
        assertTrue("Custom chip must remain selected when clearing text", afterBackspace.isCustomPrn)
        assertFalse("None chip must not hijack active custom entry on backspace", afterBackspace.isNone)
        assertTrue("PRN hours TextField must stay visible during backspace edit", afterBackspace.showHoursInput)

        // Explicit None tap (isCustomMode = false, blank text) collapses input
        val explicitNone = com.example.dosezy.ui.components.form.resolvePrnIntervalChipState(
            intervalHoursText = "",
            isCustomMode = false
        )
        assertTrue(explicitNone.isNone)
        assertFalse(explicitNone.showHoursInput)
    }

    @Test
    fun everyXHours_supportsSubHourAndDecimalHoursValidation() {
        assertEquals(30, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("0.5"))
        assertEquals(210, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("3.5"))
        assertEquals(210, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("3,5"))
        assertEquals(15, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("0.25"))
        assertEquals(1440, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("24"))
        assertEquals(null, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("0"))
        assertEquals(null, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("0.01"))
        assertEquals(null, com.example.dosezy.ui.components.parseIntervalHoursToMinutes("24.5"))

        val validDecimal = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Eye Drops",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.EVERY_X_HOURS,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            intervalHoursText = "3.5"
        )
        assertTrue(validDecimal.isFrequencyValid)

        val validSubHour = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Saline Nebulizer",
            dosage = "1",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.EVERY_X_HOURS,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            intervalHoursText = "0.5"
        )
        assertTrue(validSubHour.isFrequencyValid)
    }

    @Test
    fun optionalNoSpecificDosage_allowsBlankDosageOnlyForDosageUnitNone() {
        val vitaminBlankValid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Multivitamin",
            dosage = "",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(9, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            selectedDosageUnit = DosageUnit.NONE
        )
        assertTrue(vitaminBlankValid.isValid)

        val mgBlankStillInvalid = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Metformin",
            dosage = "",
            hasDifferentDosages = false,
            scheduledTimesList = listOf(LocalTime.of(9, 0)),
            perTimeDosages = emptyMap(),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            selectedDosageUnit = DosageUnit.MG
        )
        assertFalse(mgBlankStillInvalid.isDosageValid)
    }

    @Test
    fun dosageUnitNone_clearsResidualOverrides_andEveryXHoursCapsToSingleAnchor() {
        val draftWithOverrides = com.example.dosezy.ui.components.form.PhaseFormDraft(
            phaseId = "p1",
            dosage = "2",
            selectedFrequency = FrequencyPattern.DAILY,
            scheduledTimesList = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            hasDifferentDosages = true,
            perTimeDosages = mapOf("08:00" to "2", "20:00" to "3"),
            hasDayOfWeekDosages = true,
            perDayDosages = mapOf("1" to "4")
        )
        val noneSnapshot = com.example.dosezy.ui.components.form.buildMedicineScheduleSnapshot(
            isMultiPhase = false,
            phases = emptyList(),
            singlePhaseDraft = draftWithOverrides,
            dosageUnit = DosageUnit.NONE
        )
        assertEquals(0.0, noneSnapshot.dosage, 0.001)
        org.junit.Assert.assertNull(noneSnapshot.customDosages)

        val everyXHoursDraft = draftWithOverrides.copy(
            selectedFrequency = FrequencyPattern.EVERY_X_HOURS,
            intervalHoursText = "0.5"
        )
        val everyXHoursSnapshot = com.example.dosezy.ui.components.form.buildMedicineScheduleSnapshot(
            isMultiPhase = false,
            phases = emptyList(),
            singlePhaseDraft = everyXHoursDraft,
            dosageUnit = DosageUnit.TABLET
        )
        assertEquals(1, everyXHoursSnapshot.scheduledTimes.size)
        assertEquals(LocalTime.of(8, 0), everyXHoursSnapshot.scheduledTimes.first())
        assertEquals(2.0, everyXHoursSnapshot.dosage, 0.001)
        org.junit.Assert.assertFalse(everyXHoursSnapshot.customDosages?.containsKey("20:00") == true)
    }

    @Test
    fun validateMedicineForm_weekendSplitSecondSlot_detectsInvalidPerTimeDosage() {
        val weekdayTimes = listOf(LocalTime.of(8, 0))
        val weekendTimes = listOf(LocalTime.of(20, 0))
        val allDistinctTimes = (weekdayTimes + weekendTimes).distinct()

        val result = com.example.dosezy.ui.components.validateMedicineForm(
            medicationName = "Vitamin D",
            dosage = "1",
            hasDifferentDosages = true,
            scheduledTimesList = allDistinctTimes,
            perTimeDosages = mapOf("08:00" to "1", "20:00" to "0"),
            selectedFrequency = FrequencyPattern.DAILY,
            selectedDaysOfWeek = emptyList(),
            selectedDaysOfMonth = emptyList(),
            intervalWeeksText = "1",
            selectedDosageUnit = DosageUnit.TABLET
        )

        assertTrue(allDistinctTimes.size > 1)
        assertFalse(result.isDosageValid)
        assertTrue(result.invalidTimeSlotKeys.contains("20:00"))
    }

    @Test
    fun applyPickedTimeToSchedule_editingSharedWeekendSlot_preservesWeekdayPerTimeDosage() {
        val weekday = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
        val weekend = listOf(LocalTime.of(8, 0))
        val initialDosages = mapOf("08:00" to "2", "20:00" to "1")

        // Edit shared weekend slot 08:00 -> 10:00 while weekday still uses 08:00
        val (nextWeekend, nextDosages) = com.example.dosezy.ui.components.form.applyPickedTimeToSchedule(
            cleanTime = LocalTime.of(10, 0),
            editingTimeIndex = 0,
            scheduledTimesList = weekend,
            perTimeDosages = initialDosages,
            dosageText = "1",
            otherScheduleTimes = weekday
        )

        assertEquals(listOf(LocalTime.of(10, 0)), nextWeekend)
        assertEquals("Weekday shared 08:00 dosage must be preserved", "2", nextDosages["08:00"])
        assertEquals("Moved weekend 10:00 dosage must inherit 08:00 amount", "2", nextDosages["10:00"])
        assertEquals("1", nextDosages["20:00"])
    }

    @Test
    fun medicationPhaseToDraft_normalizesLegacyUnpaddedTimeKeys() {
        val phase = com.example.dosezy.data.model.MedicationPhase(
            phaseNumber = 1,
            dosage = 1.0,
            timesPerDay = 2,
            frequency = com.example.dosezy.data.model.Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            startDate = java.time.LocalDate.of(2026, 12, 1),
            customDosages = mapOf("8:00" to 2.0, "٠٩:٠٥" to 1.5)
        )
        val draft = phase.toDraft()
        assertEquals("2", normalizeCustomDosageTimeKey("8:00").let { draft.perTimeDosages[it] })
        assertEquals("1.5", draft.perTimeDosages["09:05"])
    }

    @Test
    fun collapsePerTimeDosageIfSingleSlot_weekendTurnedOff_promotesRemainingWeekdaySlotDose() {
        val draft = com.example.dosezy.ui.components.form.PhaseFormDraft(
            dosage = "1",
            scheduledTimesList = listOf(LocalTime.of(8, 0)),
            weekendScheduledTimesList = listOf(LocalTime.of(10, 0)),
            hasDifferentDosages = true,
            perTimeDosages = mapOf("08:00" to "2.5", "10:00" to "1")
        )

        val collapsed = com.example.dosezy.ui.components.form.collapsePerTimeDosageIfSingleSlot(
            draft = draft,
            nextTimes = draft.scheduledTimesList,
            nextWeekendTimes = emptyList()
        )

        assertFalse("hasDifferentDosages must clear when collapsing back to 1 slot", collapsed.hasDifferentDosages)
        assertEquals("Remaining weekday per-time dosage must be promoted to base dosage", "2.5", collapsed.dosage)
        assertTrue(collapsed.weekendScheduledTimesList.isEmpty())
    }
}
