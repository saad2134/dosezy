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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationForm
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.components.GridTimePickerDialog
import com.example.dosezy.ui.components.MedicineDosageCard
import com.example.dosezy.ui.components.form.MedicineFormStepProgress
import com.example.dosezy.ui.components.form.MedicineStep2ScheduleSection
import com.example.dosezy.ui.components.form.PhaseFormDraft
import com.example.dosezy.ui.components.form.applyPickedTimeToSchedule
import com.example.dosezy.ui.components.form.buildMedicineScheduleSnapshot
import com.example.dosezy.ui.components.form.validateMultiPhaseForm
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
    val allSharedStocks by medicineViewModel.sharedStocks.collectAsState()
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
    var showTimePicker by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var editingTimeIndex by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    var isEditingWeekendTime by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedDaysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }
    var selectedDaysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }

    // Multi-Dose Presets & Stock Inventory State
    var selectedDosePreset by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("1x") }
    var scheduledTimesList by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver) { mutableStateOf(listOf(defaultInitialTime)) }
    var weekendScheduledTimesList by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver) { mutableStateOf(emptyList<LocalTime>()) }
    var hasDifferentDosages by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var perTimeDosages by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var hasDayOfWeekDosages by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var perDayDosages by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var isMultiPhase by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedPhaseIndex by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var phases by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = PhaseFormDraft.ListSaver) { mutableStateOf<List<PhaseFormDraft>>(emptyList()) }
    var currentStockText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var refillThresholdText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var isSharedStockEnabled by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedSharedStockId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var cachedCreatedSharedStock by remember { mutableStateOf<com.example.dosezy.data.model.SharedStock?>(null) }
    var showSharedStockRequiredError by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    val availableAllSharedStocks = remember(allSharedStocks, cachedCreatedSharedStock) {
        val extra = cachedCreatedSharedStock
        if (extra != null && allSharedStocks.none { it.sharedStockId == extra.sharedStockId }) {
            allSharedStocks + extra
        } else allSharedStocks
    }
    val matchingSharedStocks = remember(availableAllSharedStocks, medicationName) {
        val norm = com.example.dosezy.data.model.SharedStock.normalizeMedicationName(medicationName)
        if (norm.isBlank()) emptyList()
        else availableAllSharedStocks.filter { it.normalizedMedicationName == norm }
    }
    // Guard: Clear selectedSharedStockId if the user renames medicationName away from the selected pool (#161)
    androidx.compose.runtime.LaunchedEffect(matchingSharedStocks, availableAllSharedStocks) {
        val sel = selectedSharedStockId
        if (sel != null && availableAllSharedStocks.any { it.sharedStockId == sel } && matchingSharedStocks.none { it.sharedStockId == sel }) {
            selectedSharedStockId = null
        }
    }

    // Pill Visual, Notes, Course Duration & Interval
    var selectedPillShape by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(PillShape.ROUND)) { mutableStateOf(PillShape.ROUND) }
    var selectedPillColor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("#1193D4") }
    var selectedMedicationForm by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.nullableEnumSaver<MedicationForm>()) { mutableStateOf<MedicationForm?>(null) }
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
    // Guard: Only replace dosage values that autofill itself wrote, never values the user typed
    var lastAutofilledDosage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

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
        // Guard: Keep Phase 1 synchronized when Multi-Phase is already active so Step 1 strength selection is not discarded on save (#BUG-MULTIPHASE-STEP1-SYNC)
        if (isMultiPhase && phases.isNotEmpty()) {
            phases = phases.toMutableList().apply {
                this[0] = this[0].copy(dosage = if (selectedDosageUnit == DosageUnit.NONE) "" else dosage)
            }
        }
        // Guard: Prefill visual medicine type/shape and optional clinical form label (e.g. tablet, capsule, gelcap, inhaler) (#189)
        variant.suggestedPillShape()?.let { selectedPillShape = it }
        variant.suggestedMedicationForm()?.let { selectedMedicationForm = it }
        // Guard: Never auto-populate doctorNotes with strength/concentration details; Stage 1 surfaces concentration inline and only copies to notes on explicit user action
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
    val isSubmitting by medicineViewModel.isSaving.collectAsState()
    val saveOutcome by medicineViewModel.saveOutcome.collectAsState()

    // Guard: Intercept system back gestures to step backward through the form wizard before popping back stack (#145)
    BackHandler(enabled = currentStep > 1) {
        currentStep -= 1
    }

    var showValidationErrors by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Guard: Observe ViewModel save outcome in RESUMED lifecycle so configuration changes or background pauses never strand isSubmitting or create duplicates (#4)
    LaunchedEffect(saveOutcome) {
        when (saveOutcome) {
            is MedicineViewModel.SaveOutcome.Saved -> {
                val backStackEntry = navController.currentBackStackEntry
                if (backStackEntry != null) {
                    backStackEntry.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        if (saveOutcome is MedicineViewModel.SaveOutcome.Saved) {
                            navController.previousBackStackEntry?.savedStateHandle?.set(
                                "snackbar_message",
                                context.getString(R.string.medication_added_success)
                            )
                            medicineViewModel.consumeSaveOutcome()
                            navController.popBackStack()
                        }
                    }
                } else {
                    medicineViewModel.consumeSaveOutcome()
                    navController.popBackStack()
                }
            }
            is MedicineViewModel.SaveOutcome.Failed -> {
                isSaved = false
                medicineViewModel.consumeSaveOutcome()
                snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
            }
            null -> Unit
        }
    }

    val validation = validateMedicineForm(
        medicationName = medicationName,
        dosage = dosage,
        hasDifferentDosages = hasDifferentDosages,
        scheduledTimesList = (scheduledTimesList + weekendScheduledTimesList).distinct(),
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
        intervalDaysText = intervalDaysText,
        hasDayOfWeekDosages = hasDayOfWeekDosages,
        perDayDosages = perDayDosages,
        selectedDosageUnit = selectedDosageUnit
    )
    val singlePhaseDraft = PhaseFormDraft(
        isFiniteCourse = isFiniteCourse,
        startDate = selectedStartDate,
        durationDaysText = durationDaysText,
        selectedFrequency = selectedFrequency,
        intervalHoursText = intervalHoursText,
        intervalDaysText = intervalDaysText,
        intervalWeeksText = intervalWeeksText,
        selectedDaysOfWeek = selectedDaysOfWeek,
        selectedDaysOfMonth = selectedDaysOfMonth,
        isRollingInterval = isRollingInterval,
        cycleActiveDaysText = cycleActiveDaysText,
        cycleRestDaysText = cycleRestDaysText,
        asNeededIntervalHoursText = asNeededIntervalHoursText,
        asNeededNotifyEligible = asNeededNotifyEligible,
        selectedDosePreset = selectedDosePreset,
        scheduledTimesList = scheduledTimesList,
        weekendScheduledTimesList = weekendScheduledTimesList,
        hasDifferentDosages = hasDifferentDosages,
        perTimeDosages = perTimeDosages,
        hasDayOfWeekDosages = hasDayOfWeekDosages,
        perDayDosages = perDayDosages,
        dosage = dosage
    )
    val multiPhaseValidation = if (isMultiPhase) validateMultiPhaseForm(medicationName, phases, selectedDosageUnit = selectedDosageUnit) else null
    // Guard: Validate stages individually to prevent invalid stage skipping and auto-route on submit (#145, #132); allow blank dosage when DosageUnit.NONE is selected (#189)
    val isStep1Valid = validation.isNameValid && (selectedDosageUnit == DosageUnit.NONE || dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true)
    // Guard: Include distinct weekend times in slot count so 1 weekday + 1 custom weekend slot still enforces per-time validation (#BUG-WEEKEND-SLOT-VALIDATION)
    val allDistinctTimes = (scheduledTimesList + weekendScheduledTimesList).distinct()
    val hasSlotErrors = hasDifferentDosages && allDistinctTimes.size > 1 && validation.invalidTimeSlotKeys.isNotEmpty()
    val hasDayErrors = hasDayOfWeekDosages && validation.invalidDayKeys.isNotEmpty()
    val isStep2Valid = if (isMultiPhase) {
        multiPhaseValidation?.isAllValid == true
    } else {
        validation.isDosageValid && validation.isFrequencyValid && validation.isFiniteDurationValid && !hasSlotErrors && !hasDayErrors
    }
    val isFormValid = isStep1Valid && isStep2Valid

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
                if (isMultiPhase) {
                    multiPhaseValidation?.firstInvalidPhaseIndex?.let { selectedPhaseIndex = it }
                }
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

    val isBaseDosageValid = selectedDosageUnit == DosageUnit.NONE || dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true
    // Guard: Only highlight Step 1 base dosage field from Step 1 base validation so Step 2 per-time errors never bleed into Step 1
    val isDosageError = showValidationErrors && !isBaseDosageValid
    val dosageErrorMessage = when {
        !isDosageError -> null
        dosage.isBlank() && (!hasDifferentDosages || scheduledTimesList.size <= 1) -> stringResource(R.string.form_error_dosage_required)
        else -> stringResource(R.string.form_error_dosage_invalid)
    }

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
            com.example.dosezy.ui.components.MedicineWizardBottomBarContainer {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp
                ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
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

                                val snapshot = buildMedicineScheduleSnapshot(
                                    isMultiPhase = isMultiPhase,
                                    phases = phases,
                                    singlePhaseDraft = singlePhaseDraft,
                                    dosageUnit = selectedDosageUnit
                                )

                                val activeSharedStock = if (isSharedStockEnabled) {
                                    matchingSharedStocks.firstOrNull { it.sharedStockId == selectedSharedStockId }
                                } else null
                                // Guard: Require explicit SharedStock selection/creation when Link to Shared Stock is toggled ON so individual/stale values are not saved silently (#161)
                                if (isSharedStockEnabled && activeSharedStock == null) {
                                    showSharedStockRequiredError = true
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(context.getString(R.string.stock_shared_select_required))
                                    }
                                    return@Button
                                }

                                val newMedicine = Medicine(
                                    medicineId = UUID.randomUUID().toString(),
                                    userId = targetUserId,
                                    medicationName = medicationName.trim(),
                                    dosage = snapshot.dosage,
                                    dosageUnit = selectedDosageUnit,
                                    timesPerDay = snapshot.timesPerDay,
                                    frequency = snapshot.frequency,
                                    scheduledTimes = snapshot.scheduledTimes,
                                    imageUri = medicineImagePath,
                                    currentStock = if (activeSharedStock != null) activeSharedStock.currentStock else currentStockText.normalizeArabicDigits().toDoubleOrNull(),
                                    refillThreshold = if (activeSharedStock != null) activeSharedStock.refillThreshold else refillThresholdText.normalizeArabicDigits().toDoubleOrNull(),
                                    sharedStockId = activeSharedStock?.sharedStockId,
                                    autoDeductOnTake = true,
                                    notes = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(doctorNotes),
                                    pillShape = selectedPillShape,
                                    pillColor = selectedPillColor,
                                    startDate = snapshot.startDate,
                                    endDate = snapshot.endDate,
                                    durationDays = snapshot.durationDays,
                                    customDosages = snapshot.customDosages,
                                    reminderType = selectedReminderType,
                                    medicationForm = selectedMedicationForm,
                                    weekendScheduledTimes = snapshot.weekendScheduledTimes,
                                    phases = snapshot.phases
                                )
                                isSaved = true
                                medicineViewModel.addMedicine(newMedicine)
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
            }
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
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
                                    // A medicine sold in only one strength/form needs no choice; otherwise prefill shared form shape if all variants share one
                                    val singleVariant = product.variants.singleOrNull()
                                    if (singleVariant != null) {
                                        applyReferenceVariant(singleVariant)
                                    } else {
                                        product.variants.mapNotNull { it.suggestedPillShape() }.distinct().singleOrNull()?.let {
                                            selectedPillShape = it
                                        }
                                        product.variants.mapNotNull { it.suggestedMedicationForm() }.distinct().singleOrNull()?.let {
                                            selectedMedicationForm = it
                                        }
                                    }
                                }
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            MedicineDosageCard(
                                dosage = dosage,
                                onDosageChange = { newDose ->
                                    dosage = newDose
                                    // Guard: Sync Step 1 base dosage edits into Phase 1 when Multi-Phase is enabled so submit uses edited dose
                                    if (isMultiPhase && phases.isNotEmpty()) {
                                        phases = phases.toMutableList().apply {
                                            this[0] = this[0].copy(dosage = newDose)
                                        }
                                    }
                                },
                                selectedDosageUnit = selectedDosageUnit,
                                onDosageUnitChange = { selectedDosageUnit = it },
                                isDosageError = isDosageError,
                                dosageErrorMessage = dosageErrorMessage,
                                referenceStrengthOptions = selectedReferenceProduct?.variants.orEmpty(),
                                referenceOptionsIncludeForm = selectedReferenceProduct?.hasMultipleForms == true,
                                selectedReferenceVariant = selectedReferenceVariant,
                                onReferenceVariantSelected = applyReferenceVariant,
                                selectedMedicationForm = selectedMedicationForm,
                                onMedicationFormChange = { selectedMedicationForm = it },
                                isDetailInNotes = selectedReferenceVariant?.let { v ->
                                    val detail = v.supplementalNotesText(doseAutofilled = v.strengthDose() != null)
                                    detail.isNotBlank() && doctorNotes.contains(detail.trim())
                                } == true,
                                onCopyDetailToNotes = { detail ->
                                    doctorNotes = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes(
                                        currentNotes = doctorNotes,
                                        detail = detail,
                                        include = true
                                    )
                                },
                                onRemoveDetailFromNotes = { detail ->
                                    doctorNotes = com.example.dosezy.ui.components.form.toggleReferenceDetailInNotes(
                                        currentNotes = doctorNotes,
                                        detail = detail,
                                        include = false
                                    )
                                }
                            )
                        }
                        2 -> {
                            // --- Step 2: When are you taking it? ---
                            val applySingleDraft: (PhaseFormDraft) -> Unit = { d ->
                                // Guard: Promote collapsed single-slot per-time dosage back into Step 1 dosage when weekend times are turned OFF
                                if (!isMultiPhase && selectedDosageUnit != DosageUnit.NONE && d.dosage.isNotBlank() && d.dosage != singlePhaseDraft.dosage) {
                                    dosage = d.dosage
                                }
                                isFiniteCourse = d.isFiniteCourse
                                selectedStartDate = d.startDate
                                durationDaysText = d.durationDaysText
                                selectedFrequency = d.selectedFrequency
                                intervalHoursText = d.intervalHoursText
                                intervalDaysText = d.intervalDaysText
                                intervalWeeksText = d.intervalWeeksText
                                selectedDaysOfWeek = d.selectedDaysOfWeek
                                selectedDaysOfMonth = d.selectedDaysOfMonth
                                isRollingInterval = d.isRollingInterval
                                cycleActiveDaysText = d.cycleActiveDaysText
                                cycleRestDaysText = d.cycleRestDaysText
                                asNeededIntervalHoursText = d.asNeededIntervalHoursText
                                asNeededNotifyEligible = d.asNeededNotifyEligible
                                selectedDosePreset = d.selectedDosePreset
                                scheduledTimesList = d.scheduledTimesList
                                weekendScheduledTimesList = d.weekendScheduledTimesList
                                hasDifferentDosages = d.hasDifferentDosages
                                perTimeDosages = d.perTimeDosages
                                hasDayOfWeekDosages = d.hasDayOfWeekDosages
                                perDayDosages = d.perDayDosages
                            }
                            val userLocale = com.example.dosezy.utils.LocaleHelper.getLocale(currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM, context)
                            val resolvedWeekendOption = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDaysOption(currentUser?.weekendDays, userLocale)
                            MedicineStep2ScheduleSection(
                                isMultiPhase = isMultiPhase,
                                onIsMultiPhaseChange = { enabled ->
                                    if (enabled) {
                                        val seedDose = if (selectedDosageUnit == DosageUnit.NONE) "" else dosage.ifBlank { "1" }
                                        val syncedSingle = singlePhaseDraft.copy(dosage = seedDose)
                                        // Guard: Preserve any single-phase edits in Phase 1 when toggling Multi-Phase back ON
                                        phases = if (phases.isEmpty()) {
                                            listOf(syncedSingle)
                                        } else {
                                            com.example.dosezy.ui.components.form.normalizeMultiPhaseOngoingFlags(
                                                phases.toMutableList().apply { this[0] = syncedSingle.copy(phaseId = this[0].phaseId) }
                                            )
                                        }
                                        selectedPhaseIndex = 0
                                    } else {
                                        phases.firstOrNull()?.let { first ->
                                            applySingleDraft(first)
                                            if (selectedDosageUnit != DosageUnit.NONE && first.dosage.isNotBlank()) {
                                                dosage = first.dosage
                                            }
                                        }
                                    }
                                    isMultiPhase = enabled
                                },
                                phases = phases,
                                onPhasesChange = { updatedPhases ->
                                    phases = updatedPhases
                                    // Guard: Mirror Phase 1 dosage back into Step 1 state (including when cleared to blank) so Step 1 completion reflects edits (#BUG-MULTIPHASE-STEP1-SYNC)
                                    val phase1 = updatedPhases.firstOrNull()
                                    if (selectedDosageUnit != DosageUnit.NONE && phase1 != null && !phase1.hasDifferentDosages) {
                                        dosage = phase1.dosage
                                    }
                                },
                                selectedPhaseIndex = selectedPhaseIndex,
                                onSelectedPhaseIndexChange = { selectedPhaseIndex = it },
                                singlePhaseDraft = singlePhaseDraft,
                                onSinglePhaseDraftChange = applySingleDraft,
                                selectedDosageUnit = selectedDosageUnit,
                                onDosageUnitChange = { selectedDosageUnit = it },
                                timeFormat = com.example.dosezy.utils.TimeFormatUtils.resolve(currentUser?.timeFormat, context),
                                defaultInitialTime = defaultInitialTime,
                                onOpenTimePicker = { index, time ->
                                    isEditingWeekendTime = false
                                    editingTimeIndex = index
                                    selectedTime = time
                                    showTimePicker = true
                                },
                                singleValidation = validation,
                                multiPhaseValidation = multiPhaseValidation,
                                showValidationErrors = showValidationErrors,
                                scrollState = scrollState,
                                resolvedWeekendDaysOption = resolvedWeekendOption,
                                onOpenWeekendTimePicker = { index, time ->
                                    isEditingWeekendTime = true
                                    editingTimeIndex = index
                                    selectedTime = time
                                    showTimePicker = true
                                }
                            )
                        }
                        3 -> {
                            // --- Step 3: Extras (Stock, Notes, Reminders) ---
                            MedicineStockInventoryCard(
                                currentStockText = currentStockText,
                                onCurrentStockChange = { currentStockText = it },
                                refillThresholdText = refillThresholdText,
                                onRefillThresholdChange = { refillThresholdText = it },
                                medicationName = medicationName,
                                isSharedStockEnabled = isSharedStockEnabled,
                                onSharedStockToggle = { enabled ->
                                    if (!enabled && isSharedStockEnabled) {
                                        // Guard: Hydrate live SharedStock quantities back into text fields upon unlinking so values stay current
                                        matchingSharedStocks.firstOrNull { it.sharedStockId == selectedSharedStockId }?.let { linked ->
                                            currentStockText = linked.currentStock?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                                            refillThresholdText = linked.refillThreshold?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                                        }
                                        showSharedStockRequiredError = false
                                    } else if (enabled && selectedSharedStockId == null && matchingSharedStocks.size == 1) {
                                        selectedSharedStockId = matchingSharedStocks.first().sharedStockId
                                    }
                                    isSharedStockEnabled = enabled
                                },
                                availableSharedStocks = matchingSharedStocks,
                                selectedSharedStockId = selectedSharedStockId,
                                onSelectSharedStock = { stock ->
                                    selectedSharedStockId = stock.sharedStockId
                                    showSharedStockRequiredError = false
                                },
                                onCreateSharedStock = { stockName, initStock, initThreshold ->
                                    coroutineScope.launch {
                                        val created = medicineViewModel.createSharedStock(
                                            name = stockName,
                                            medicationName = medicationName.trim(),
                                            createdByUserId = currentUser?.userId,
                                            createdByName = currentUser?.fullName.orEmpty(),
                                            currentStock = initStock,
                                            refillThreshold = initThreshold
                                        )
                                        cachedCreatedSharedStock = created
                                        selectedSharedStockId = created.sharedStockId
                                        showSharedStockRequiredError = false
                                    }
                                },
                                showSharedStockRequiredError = showSharedStockRequiredError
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
                if (isMultiPhase && phases.isNotEmpty()) {
                    val idx = selectedPhaseIndex.coerceIn(0, phases.lastIndex)
                    val updatedPhase = com.example.dosezy.ui.components.form.applyPickedTimeToDraft(
                        draft = phases[idx],
                        cleanTime = cleanTime,
                        editingTimeIndex = editingTimeIndex,
                        isEditingWeekendTime = isEditingWeekendTime
                    )
                    phases = phases.toMutableList().apply { this[idx] = updatedPhase }
                    if (idx == 0 && selectedDosageUnit != DosageUnit.NONE && !updatedPhase.hasDifferentDosages && updatedPhase.dosage.isNotBlank()) {
                        dosage = updatedPhase.dosage
                    }
                } else {
                    val updatedDraft = com.example.dosezy.ui.components.form.applyPickedTimeToDraft(
                        draft = singlePhaseDraft,
                        cleanTime = cleanTime,
                        editingTimeIndex = editingTimeIndex,
                        isEditingWeekendTime = isEditingWeekendTime
                    )
                    scheduledTimesList = updatedDraft.scheduledTimesList
                    weekendScheduledTimesList = updatedDraft.weekendScheduledTimesList
                    selectedDosePreset = updatedDraft.selectedDosePreset
                    hasDifferentDosages = updatedDraft.hasDifferentDosages
                    perTimeDosages = updatedDraft.perTimeDosages
                    if (selectedDosageUnit != DosageUnit.NONE && updatedDraft.dosage.isNotBlank()) {
                        dosage = updatedDraft.dosage
                    }
                }
                editingTimeIndex = null
                isEditingWeekendTime = false
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false }
        )
    }
}