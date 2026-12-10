package com.example.dosezy.ui.subscreens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.components.GridTimePickerDialog
import com.example.dosezy.ui.components.MedicineCourseDurationCard
import com.example.dosezy.ui.components.MedicineDosageCard
import com.example.dosezy.ui.components.form.MedicineFormStepProgress
import com.example.dosezy.ui.components.MedicineIdentificationCard
import com.example.dosezy.ui.components.MedicineNotesCard
import com.example.dosezy.ui.components.MedicineReminderStyleCard
import com.example.dosezy.ui.components.MedicineStockInventoryCard
import com.example.dosezy.ui.components.MedicineTimingsAndDosagesCard
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.popBackStackSafe
import com.example.dosezy.ui.components.validateMedicineForm
import com.example.dosezy.ui.viewmodels.MedicineViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMedScreen(
    navController: NavController,
    // Guard: Scope MedicineViewModel to hosting Activity so popBackStack() never cancels addMedicine() mid-transaction (#BUG-ADDMED-SCOPE)
    medicineViewModel: MedicineViewModel = com.example.dosezy.utils.sharedMedicineViewModel(),
    userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
) {
    val currentUser by userViewModel.currentUser.collectAsState()
    val context = LocalContext.current

    val defaultInitialTime = remember {
        val now = LocalTime.now()
        LocalTime.of(now.hour, 0).plusHours(1)
    }

    // Guard: Persist all multi-step wizard fields across Activity recreation / camera process death (#BUG-FORM-STATE-LOSS)
    var selectedTime by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeSaver) { mutableStateOf(defaultInitialTime) }
    var medicationName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var dosage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var selectedDosageUnit by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(DosageUnit.MG)) { mutableStateOf(DosageUnit.MG) }
    var selectedFrequency by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(FrequencyPattern.DAILY)) { mutableStateOf(FrequencyPattern.DAILY) }
    var medicineImagePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val createdDraftImages = androidx.compose.runtime.saveable.rememberSaveable(saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver) { androidx.compose.runtime.mutableStateListOf<String>() }
    var isSaved by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // Guard: Skip cleanup across Activity configuration changes so saved photo drafts survive recreation (#BUG-FORM-STATE-LOSS)
            if (com.example.dosezy.utils.findActivityOrNull(context)?.isChangingConfigurations == true) return@onDispose
            val keepPath = if (isSaved) medicineImagePath else null
            createdDraftImages.forEach { draft ->
                if (draft != keepPath) {
                    com.example.dosezy.ui.components.deleteOldImage(context, draft)
                }
            }
        }
    }
    var showTimePicker by remember { mutableStateOf(false) }
    var editingTimeIndex by remember { mutableStateOf<Int?>(null) }
    var selectedDaysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }
    var selectedDaysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }

    // Multi-Dose Presets & Stock Inventory State
    var selectedDosePreset by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("1x") }
    var scheduledTimesList by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver) { mutableStateOf(listOf(defaultInitialTime)) }
    var hasDifferentDosages by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var perTimeDosages by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var currentStockText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var refillThresholdText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    // Pill Visual, Notes, Course Duration & Interval
    var selectedPillShape by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(PillShape.ROUND)) { mutableStateOf(PillShape.ROUND) }
    var selectedPillColor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("#1193D4") }
    var doctorNotes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    // Offline medicine search & autofill (bundled US reference list; nothing leaves the device)
    var referenceSuggestions by remember { mutableStateOf<List<com.example.dosezy.data.reference.MedicineReferenceProduct>>(emptyList()) }
    // Medicine picked from search; its strengths/forms are offered in the dosage card
    var selectedReferenceProduct by remember { mutableStateOf<com.example.dosezy.data.reference.MedicineReferenceProduct?>(null) }
    var selectedReferenceVariant by remember { mutableStateOf<com.example.dosezy.data.reference.MedicineReferenceVariant?>(null) }
    // Guard: Persist product name and variant key across configuration changes so Available strengths stay visible on rotation
    var selectedReferenceProductName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var selectedReferenceVariantKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // Guard: Hide suggestions right after autofill until the user edits the name again
    var lastAutofilledName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // Guard: Only replace dosage/notes values that autofill itself wrote, never values the user typed
    var lastAutofilledDosage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var lastAutofilledNotes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(selectedReferenceProductName) {
        val savedName = selectedReferenceProductName
        if (savedName != null && selectedReferenceProduct == null) {
            val restoredProduct = com.example.dosezy.data.reference.MedicineReferenceRepository
                .search(context, savedName, limit = 16)
                .firstOrNull { it.name.equals(savedName, ignoreCase = true) }
            if (restoredProduct != null && medicationName == lastAutofilledName) {
                selectedReferenceProduct = restoredProduct
                val savedKey = selectedReferenceVariantKey
                selectedReferenceVariant = savedKey?.let { key ->
                    restoredProduct.variants.firstOrNull { "${it.strength}|${it.dosageForm}|${it.combinationIngredients}" == key }
                }
            }
        }
    }

    val applyReferenceVariant: (com.example.dosezy.data.reference.MedicineReferenceVariant) -> Unit = { variant ->
        selectedReferenceVariant = variant
        selectedReferenceVariantKey = "${variant.strength}|${variant.dosageForm}|${variant.combinationIngredients}"
        val dose = variant.strengthDose()
        if (dose != null) {
            // User-chosen strength ("10 mg") becomes the dose amount and unit
            dosage = dose.first
            selectedDosageUnit = dose.second
            lastAutofilledDosage = dose.first
        } else {
            // Concentrations and combinations: pick the unit only; the amount must come from the prescription
            if (lastAutofilledDosage != null && dosage == lastAutofilledDosage) dosage = ""
            lastAutofilledDosage = null
            variant.suggestedDosageUnit()?.let { selectedDosageUnit = it }
        }
        if (doctorNotes.isBlank() || doctorNotes == lastAutofilledNotes) {
            val notes = variant.notesText(selectedReferenceProduct?.genericName.orEmpty())
            doctorNotes = notes
            lastAutofilledNotes = notes
        }
    }

    androidx.compose.runtime.LaunchedEffect(medicationName) {
        if (medicationName == lastAutofilledName) {
            referenceSuggestions = emptyList()
            return@LaunchedEffect
        }
        // Name edited away from the picked medicine: its strength options no longer apply
        selectedReferenceProduct = null
        selectedReferenceVariant = null
        selectedReferenceProductName = null
        selectedReferenceVariantKey = null
        // Debounce keystrokes; LaunchedEffect cancels this block when the name changes again
        kotlinx.coroutines.delay(200L)
        val results = com.example.dosezy.data.reference.MedicineReferenceRepository.search(context, medicationName)
        // Guard: Re-check after suspend so picking a suggestion that already matched typed text stays closed
        if (medicationName != lastAutofilledName) {
            referenceSuggestions = results
        }
    }
    var isFiniteCourse by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedStartDate by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalDateSaver) { mutableStateOf(LocalDate.now()) }
    var durationDaysText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var intervalHoursText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("4") }
    var intervalDaysText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("2") }
    var intervalWeeksText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("2") }
    var isRollingInterval by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var cycleActiveDaysText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("21") }
    var cycleRestDaysText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("7") }
    var asNeededIntervalHoursText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var asNeededNotifyEligible by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var selectedReminderType by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<ReminderType>()) { mutableStateOf<ReminderType?>(null) }

    // Multi-Step Form Wizard State (#145, F13)
    var currentStep by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(1) }
    var maxStepUnlocked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(1) }
    var isSubmitting by remember { mutableStateOf(false) }

    // Guard: Intercept system back gestures to step backward through the form wizard before popping back stack (#145)
    BackHandler(enabled = currentStep > 1) {
        currentStep -= 1
    }

    var showValidationErrors by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    val validation = validateMedicineForm(
        medicationName = medicationName,
        dosage = dosage,
        hasDifferentDosages = hasDifferentDosages,
        scheduledTimesList = scheduledTimesList,
        perTimeDosages = perTimeDosages,
        selectedFrequency = selectedFrequency,
        selectedDaysOfWeek = selectedDaysOfWeek,
        selectedDaysOfMonth = selectedDaysOfMonth,
        intervalWeeksText = intervalWeeksText,
        isFiniteCourse = isFiniteCourse,
        durationDaysText = durationDaysText,
        cycleActiveDaysText = cycleActiveDaysText,
        cycleRestDaysText = cycleRestDaysText,
        intervalHoursText = intervalHoursText,
        intervalDaysText = intervalDaysText
    )
    val isFormValid = validation.isValid
    // Guard: Validate stages individually to prevent invalid stage skipping and auto-route on submit (#145)
    val isStep1Valid = validation.isNameValid && (dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true)
    val hasSlotErrors = hasDifferentDosages && scheduledTimesList.size > 1 && validation.invalidTimeSlotKeys.isNotEmpty()
    val isStep2Valid = validation.isFrequencyValid && validation.isFiniteDurationValid && !hasSlotErrors

    // Guard: Max step unlocked is dynamically constrained by stage validity (#145)
    val effectiveMaxStepUnlocked = when {
        !isStep1Valid -> 1
        !isStep2Valid -> minOf(maxStepUnlocked, 2)
        else -> maxStepUnlocked
    }

    val canNavigateToStep: (Int) -> Boolean = { targetStep ->
        if (targetStep <= currentStep) {
            true
        } else {
            if (targetStep >= 2 && !isStep1Valid) {
                showValidationErrors = true
                currentStep = 1
                coroutineScope.launch {
                    scrollState.scrollTo(0)
                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                }
                false
            } else if (targetStep >= 3 && !isStep2Valid) {
                showValidationErrors = true
                currentStep = 2
                coroutineScope.launch {
                    scrollState.scrollTo(0)
                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                }
                false
            } else {
                true
            }
        }
    }
    val isNameError = showValidationErrors && !validation.isNameValid
    val nameErrorMessage = if (isNameError) stringResource(R.string.form_error_med_name_required) else null

    val isBaseDosageValid = dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true
    // Guard: Only highlight Step 1 base dosage field from Step 1 base validation so Step 2 per-time errors never bleed into Step 1
    val isDosageError = showValidationErrors && !isBaseDosageValid
    val dosageErrorMessage = when {
        !isDosageError -> null
        dosage.isBlank() && (!hasDifferentDosages || scheduledTimesList.size <= 1) -> stringResource(R.string.form_error_dosage_required)
        else -> stringResource(R.string.form_error_dosage_invalid)
    }

    val isFrequencyError = showValidationErrors && !validation.isFrequencyValid
    val frequencyErrorMessage = if (isFrequencyError) {
        when (selectedFrequency) {
            FrequencyPattern.EVERY_X_HOURS -> stringResource(R.string.form_error_interval_hours)
            FrequencyPattern.EVERY_X_DAYS -> stringResource(R.string.form_error_interval_days)
            // Guard: Distinguish empty days vs invalid week interval (< 1) in CUSTOM mode so user receives actionable guidance
            FrequencyPattern.CUSTOM -> if (selectedDaysOfWeek.isEmpty()) {
                stringResource(R.string.form_error_select_days)
            } else {
                stringResource(R.string.form_error_interval_weeks)
            }
            FrequencyPattern.CYCLICAL -> stringResource(R.string.form_error_cycle_days)
            else -> stringResource(R.string.form_error_select_days)
        }
    } else null

    val isDurationError = showValidationErrors && !validation.isFiniteDurationValid
    val durationErrorMessage = if (isDurationError) stringResource(R.string.form_error_course_duration) else null

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { com.example.dosezy.ui.components.DosezySnackbarHost(snackbarHostState) },
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = stringResource(R.string.form_add_medicine),
                showBackButton = true,
                showNotificationStatus = false,
                onBackClick = {
                    if (currentStep > 1) {
                        currentStep -= 1
                    } else {
                        // Guard: Ignore rapid double-taps after navigation leaves RESUMED so wizard back button cannot pop Home
                        navController.popBackStackSafe()
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    // Guard: Use union of navigationBars and ime so the bar sits flush on keyboard without stacking navBar height
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentStep > 1) {
                        OutlinedButton(
                            onClick = {
                                currentStep -= 1
                                coroutineScope.launch { scrollState.scrollTo(0) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = dosezyStrongBorder(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Text(
                                stringResource(R.string.btn_back),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (currentStep < 3) {
                        Button(
                            onClick = {
                                if (canNavigateToStep(currentStep + 1)) {
                                    currentStep += 1
                                    maxStepUnlocked = maxOf(maxStepUnlocked, currentStep)
                                    coroutineScope.launch { scrollState.scrollTo(0) }
                                }
                            },
                            modifier = Modifier
                                .weight(if (currentStep > 1) 1.5f else 1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(
                                stringResource(R.string.btn_next),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                if (isSubmitting) return@Button
                                if (!isFormValid) {
                                    showValidationErrors = true
                                    // Guard: Automatically route user back to the first invalid stage on submit (#145)
                                    val firstInvalidStep = when {
                                        !isStep1Valid -> 1
                                        !isStep2Valid -> 2
                                        else -> 1
                                    }
                                    currentStep = firstInvalidStep
                                    coroutineScope.launch {
                                        scrollState.scrollTo(0)
                                        snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                    }
                                    return@Button
                                }
                                val targetUserId = currentUser?.userId?.takeIf { it.isNotBlank() } ?: return@Button
                                isSubmitting = true

                                // Guard: Ignore hidden stale perTimeDosages when frequency is AS_NEEDED so PRN uses Step 1 dosage
                                val baseDose = if (selectedFrequency != FrequencyPattern.AS_NEEDED && hasDifferentDosages && scheduledTimesList.size > 1) {
                                    val firstKey = scheduledTimesList.firstOrNull()?.let { String.format(java.util.Locale.US, "%02d:%02d", it.hour, it.minute) }
                                    (firstKey?.let { perTimeDosages[it] })?.normalizeArabicDigits()?.toDoubleOrNull() ?: (dosage.normalizeArabicDigits().toDoubleOrNull() ?: 0.0)
                                } else {
                                    dosage.normalizeArabicDigits().toDoubleOrNull() ?: 0.0
                                }
                                val finalCustomDosages: Map<String, Double>? = if (hasDifferentDosages && scheduledTimesList.size > 1) {
                                    val map = mutableMapOf<String, Double>()
                                    scheduledTimesList.forEach { t ->
                                        val key = String.format(java.util.Locale.US, "%02d:%02d", t.hour, t.minute)
                                        val entered = perTimeDosages[key]?.normalizeArabicDigits()?.toDoubleOrNull()
                                            ?: (if (dosage.isNotBlank()) dosage.normalizeArabicDigits().toDoubleOrNull() else null)
                                            ?: baseDose
                                        map[key] = entered
                                    }
                                    if (map.isNotEmpty()) map else null
                                } else null

                                val durationDaysInt = durationDaysText.normalizeArabicDigits().toIntOrNull()
                                val calcEndDate = if (isFiniteCourse && durationDaysInt != null && durationDaysInt > 0) {
                                    selectedStartDate.plusDays((durationDaysInt - 1).toLong().coerceAtLeast(0L))
                                } else null

                                val newMedicine = Medicine(
                                    medicineId = UUID.randomUUID().toString(),
                                    userId = targetUserId,
                                    medicationName = medicationName.trim(),
                                    dosage = baseDose,
                                    dosageUnit = selectedDosageUnit,
                                    timesPerDay = if (selectedFrequency == FrequencyPattern.AS_NEEDED) 0 else scheduledTimesList.size,
                                    frequency = com.example.dosezy.data.model.Frequency(
                                        pattern = selectedFrequency,
                                        daysPerWeek = if (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) selectedDaysOfWeek.size else null,
                                        daysPerMonth = if (selectedFrequency == FrequencyPattern.MONTHLY) selectedDaysOfMonth.size else null,
                                        selectedDaysOfWeek = if (selectedFrequency == FrequencyPattern.WEEKLY || selectedFrequency == FrequencyPattern.CUSTOM) selectedDaysOfWeek else null,
                                        selectedDaysOfMonth = if (selectedFrequency == FrequencyPattern.MONTHLY) selectedDaysOfMonth else null,
                                        intervalHours = if (selectedFrequency == FrequencyPattern.EVERY_X_HOURS) intervalHoursText.normalizeArabicDigits().toIntOrNull() else null,
                                        intervalDays = if (selectedFrequency == FrequencyPattern.EVERY_X_DAYS) intervalDaysText.normalizeArabicDigits().toIntOrNull() else null,
                                        intervalWeeks = if (selectedFrequency == FrequencyPattern.CUSTOM) (intervalWeeksText.normalizeArabicDigits().toIntOrNull() ?: 1).coerceAtLeast(1) else null,
                                        isRollingInterval = isRollingInterval && (selectedFrequency == FrequencyPattern.DAILY || selectedFrequency == FrequencyPattern.EVERY_X_HOURS || selectedFrequency == FrequencyPattern.EVERY_X_DAYS),
                                        cycleActiveDays = if (selectedFrequency == FrequencyPattern.CYCLICAL) (cycleActiveDaysText.normalizeArabicDigits().toIntOrNull() ?: 21).coerceAtLeast(1) else null,
                                        cycleRestDays = if (selectedFrequency == FrequencyPattern.CYCLICAL) (cycleRestDaysText.normalizeArabicDigits().toIntOrNull() ?: 7).coerceAtLeast(0) else null,
                                        asNeededIntervalHours = if (selectedFrequency == FrequencyPattern.AS_NEEDED) asNeededIntervalHoursText.normalizeArabicDigits().toIntOrNull() else null,
                                        asNeededNotifyEligible = if (selectedFrequency == FrequencyPattern.AS_NEEDED) asNeededNotifyEligible else true
                                    ),
                                    scheduledTimes = if (selectedFrequency == FrequencyPattern.AS_NEEDED) emptyList() else scheduledTimesList,
                                    imageUri = medicineImagePath,
                                    currentStock = currentStockText.normalizeArabicDigits().toDoubleOrNull(),
                                    refillThreshold = refillThresholdText.normalizeArabicDigits().toDoubleOrNull(),
                                    autoDeductOnTake = true,
                                    notes = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(doctorNotes),
                                    pillShape = selectedPillShape,
                                    pillColor = selectedPillColor,
                                    startDate = selectedStartDate,
                                    endDate = calcEndDate,
                                    durationDays = if (isFiniteCourse && durationDaysInt != null && durationDaysInt > 0) durationDaysInt else null,
                                    customDosages = if (selectedFrequency == FrequencyPattern.AS_NEEDED) null else finalCustomDosages,
                                    reminderType = selectedReminderType
                                )
                                isSaved = true
                                // Guard: Await persistence completion and check RESUMED lifecycle before popping to prevent duplicate submits or cancelled writes (#BUG-ADDMED-SCOPE)
                                medicineViewModel.addMedicine(
                                    newMedicine,
                                    onError = {
                                        isSubmitting = false
                                        isSaved = false
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                        }
                                    },
                                    onComplete = {
                                        navController.previousBackStackEntry?.savedStateHandle?.set("snackbar_message", context.getString(R.string.medication_added_success))
                                        if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
                                            navController.popBackStack()
                                        }
                                    }
                                )
                            },
                            enabled = !isSubmitting && !currentUser?.userId.isNullOrBlank(),
                            modifier = Modifier
                                .weight(if (currentStep > 1) 1.5f else 1f)
                                .height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.6f)
                            )
                        ) {
                            Text(
                                stringResource(R.string.form_add_medicine),
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            )
                        }
                    }
                }
            }
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Pinned Step Progress Header
                MedicineFormStepProgress(
                    currentStep = currentStep,
                    onStepClick = { step ->
                        if (canNavigateToStep(step)) {
                            currentStep = step
                            coroutineScope.launch { scrollState.scrollTo(0) }
                        }
                    },
                    maxStepUnlocked = effectiveMaxStepUnlocked,
                    isStepValid = { step ->
                        when (step) {
                            1 -> isStep1Valid
                            2 -> isStep2Valid
                            else -> true
                        }
                    }
                )

                // Guard: Do not add .imePadding() here. Scaffold bottomBar already consumes keyboard insets in paddingValues; duplicate imePadding squashes viewport and ejects input fields off-screen.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {
                            focusManager.clearFocus()
                        }
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    when (currentStep) {
                        1 -> {
                            // --- Step 1: What are you taking? ---
                            MedicineIdentificationCard(
                                medicineImagePath = medicineImagePath,
                                selectedPillShape = selectedPillShape,
                                selectedPillColor = selectedPillColor,
                                medicationName = medicationName,
                                onImageSelected = { path ->
                                    // Guard: Delete prior uncommitted drafts when picking a replacement or clearing image across wizard steps
                                    createdDraftImages.filter { it != path }.forEach { draft ->
                                        com.example.dosezy.ui.components.deleteOldImage(context, draft)
                                    }
                                    createdDraftImages.removeAll { it != path }
                                    medicineImagePath = path
                                },
                                onVisualSelected = { shape, color ->
                                    selectedPillShape = shape
                                    selectedPillColor = color
                                },
                                onMedicationNameChange = { medicationName = it },
                                isNameError = isNameError,
                                nameErrorMessage = nameErrorMessage,
                                onDraftImageCreated = { draftPath -> createdDraftImages.add(draftPath) },
                                referenceSuggestions = referenceSuggestions,
                                onReferenceSuggestionSelected = { product ->
                                    // Name only; strength/form is chosen from the options shown in the dosage card
                                    lastAutofilledName = product.name
                                    medicationName = product.name
                                    referenceSuggestions = emptyList()
                                    selectedReferenceProduct = product
                                    selectedReferenceProductName = product.name
                                    selectedReferenceVariant = null
                                    selectedReferenceVariantKey = null
                                    // A medicine sold in only one strength/form needs no choice
                                    product.variants.singleOrNull()?.let { applyReferenceVariant(it) }
                                }
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            MedicineDosageCard(
                                dosage = dosage,
                                onDosageChange = { dosage = it },
                                selectedDosageUnit = selectedDosageUnit,
                                onDosageUnitChange = { selectedDosageUnit = it },
                                isDosageError = isDosageError,
                                dosageErrorMessage = dosageErrorMessage,
                                referenceStrengthOptions = selectedReferenceProduct?.variants.orEmpty(),
                                referenceOptionsIncludeForm = selectedReferenceProduct?.hasMultipleForms == true,
                                selectedReferenceVariant = selectedReferenceVariant,
                                onReferenceVariantSelected = applyReferenceVariant
                            )
                        }
                        2 -> {
                            // --- Step 2: When are you taking it? ---
                            MedicineTimingsAndDosagesCard(
                                selectedFrequency = selectedFrequency,
                                onFrequencyChange = { selectedFrequency = it },
                                intervalHoursText = intervalHoursText,
                                onIntervalHoursChange = { intervalHoursText = it },
                                intervalDaysText = intervalDaysText,
                                onIntervalDaysChange = { intervalDaysText = it },
                                intervalWeeksText = intervalWeeksText,
                                onIntervalWeeksChange = { intervalWeeksText = it },
                                selectedDaysOfWeek = selectedDaysOfWeek,
                                onDaysOfWeekChange = { selectedDaysOfWeek = it },
                                selectedDaysOfMonth = selectedDaysOfMonth,
                                onDaysOfMonthChange = { selectedDaysOfMonth = it },
                                scheduledTimesList = scheduledTimesList,
                                onScheduledTimesChange = { scheduledTimesList = it },
                                selectedDosePreset = selectedDosePreset,
                                onDosePresetChange = { selectedDosePreset = it },
                                hasDifferentDosages = hasDifferentDosages,
                                onHasDifferentDosagesChange = { hasDifferentDosages = it },
                                perTimeDosages = perTimeDosages,
                                onPerTimeDosagesChange = { perTimeDosages = it },
                                dosage = dosage,
                                onDosageChange = { dosage = it },
                                selectedDosageUnit = selectedDosageUnit,
                                onDosageUnitChange = { selectedDosageUnit = it },
                                timeFormat = com.example.dosezy.utils.TimeFormatUtils.resolve(currentUser?.timeFormat, context),
                                defaultInitialTime = defaultInitialTime,
                                onOpenTimePicker = { index, time ->
                                    editingTimeIndex = index
                                    selectedTime = time
                                    showTimePicker = true
                                },
                                isDosageError = isDosageError,
                                dosageErrorMessage = dosageErrorMessage,
                                invalidTimeSlotKeys = validation.invalidTimeSlotKeys,
                                isFrequencyError = isFrequencyError,
                                frequencyErrorMessage = frequencyErrorMessage,
                                isRollingInterval = isRollingInterval,
                                onRollingIntervalChange = { isRollingInterval = it },
                                cycleActiveDaysText = cycleActiveDaysText,
                                onCycleActiveDaysChange = { cycleActiveDaysText = it },
                                cycleRestDaysText = cycleRestDaysText,
                                onCycleRestDaysChange = { cycleRestDaysText = it },
                                asNeededIntervalHoursText = asNeededIntervalHoursText,
                                onAsNeededIntervalHoursChange = { asNeededIntervalHoursText = it },
                                asNeededNotifyEligible = asNeededNotifyEligible,
                                onAsNeededNotifyEligibleChange = { asNeededNotifyEligible = it },
                                showSingleDosageRow = false
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            val durationDaysInt = durationDaysText.normalizeArabicDigits().toIntOrNull()
                            // Guard: Calculate finite course end date only when duration is positive to avoid creating invalid zero-day or negative courses
                            val calcEndDate = if (isFiniteCourse && durationDaysInt != null && durationDaysInt > 0) {
                                selectedStartDate.plusDays((durationDaysInt - 1).toLong().coerceAtLeast(0L))
                            } else null

                            MedicineCourseDurationCard(
                                isFiniteCourse = isFiniteCourse,
                                onIsFiniteCourseChange = { isFiniteCourse = it },
                                selectedStartDate = selectedStartDate,
                                onStartDateChange = { selectedStartDate = it },
                                durationDaysText = durationDaysText,
                                onDurationDaysChange = { durationDaysText = it },
                                calculatedEndDate = calcEndDate,
                                isDurationError = isDurationError,
                                durationErrorMessage = durationErrorMessage
                            )
                        }
                        3 -> {
                            // --- Step 3: Extras (Stock, Notes, Reminders) ---
                            MedicineStockInventoryCard(
                                currentStockText = currentStockText,
                                onCurrentStockChange = { currentStockText = it },
                                refillThresholdText = refillThresholdText,
                                onRefillThresholdChange = { refillThresholdText = it }
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            MedicineNotesCard(
                                doctorNotes = doctorNotes,
                                onDoctorNotesChange = { doctorNotes = it }
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            MedicineReminderStyleCard(
                                selectedReminderType = selectedReminderType,
                                onReminderTypeChange = { selectedReminderType = it },
                                profileDefaultType = currentUser?.reminderType ?: ReminderType.ALARM
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    )

    // Time Picker Dialog
    if (showTimePicker) {
        GridTimePickerDialog(
            initialTime = selectedTime,
            timeFormat = com.example.dosezy.utils.TimeFormatUtils.resolve(currentUser?.timeFormat, context),
            onTimeSelected = { time ->
                val cleanTime = time.withSecond(0).withNano(0)
                selectedTime = cleanTime
                if (editingTimeIndex != null && editingTimeIndex!! in scheduledTimesList.indices) {
                    val oldTime = scheduledTimesList[editingTimeIndex!!]
                    val oldKey = String.format(java.util.Locale.US, "%02d:%02d", oldTime.hour, oldTime.minute)
                    val newKey = String.format(java.util.Locale.US, "%02d:%02d", cleanTime.hour, cleanTime.minute)
                    if (oldKey != newKey) {
                        val existingVal = perTimeDosages[oldKey] ?: (if (dosage.isNotBlank()) dosage else "")
                        val updated = perTimeDosages.toMutableMap()
                        updated.remove(oldKey)
                        if (existingVal.isNotBlank()) {
                            updated[newKey] = existingVal
                        }
                        perTimeDosages = updated
                    }
                    val mutable = scheduledTimesList.toMutableList()
                    mutable[editingTimeIndex!!] = cleanTime
                    scheduledTimesList = mutable.sorted().distinct()
                } else if (!scheduledTimesList.contains(cleanTime)) {
                    val newKey = String.format(java.util.Locale.US, "%02d:%02d", cleanTime.hour, cleanTime.minute)
                    if (!perTimeDosages.containsKey(newKey) && dosage.isNotBlank()) {
                        perTimeDosages = perTimeDosages + (newKey to dosage)
                    }
                    scheduledTimesList = (scheduledTimesList + cleanTime).sorted()
                }
                selectedDosePreset = "Custom"
                editingTimeIndex = null
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false }
        )
    }
}