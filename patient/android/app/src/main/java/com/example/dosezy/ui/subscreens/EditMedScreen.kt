package com.example.dosezy.ui.subscreens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationForm
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.EditMedSkeletonView
import com.example.dosezy.ui.components.GridTimePickerDialog
import com.example.dosezy.ui.components.MedicineDosageCard
import com.example.dosezy.ui.components.form.MedicineFormStepProgress
import com.example.dosezy.ui.components.form.MedicineStep2ScheduleSection
import com.example.dosezy.ui.components.form.PhaseFormDraft
import com.example.dosezy.ui.components.form.applyPickedTimeToSchedule
import com.example.dosezy.ui.components.form.buildMedicineScheduleSnapshot
import com.example.dosezy.ui.components.form.toDraft
import com.example.dosezy.ui.components.form.validateMultiPhaseForm
import com.example.dosezy.ui.components.MedicineIdentificationCard
import com.example.dosezy.ui.components.MedicineNotesCard
import com.example.dosezy.ui.components.MedicineReminderStyleCard
import com.example.dosezy.ui.components.MedicineStockInventoryCard
import com.example.dosezy.ui.components.MedicineTimingsAndDosagesCard
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.popBackStackSafe
import com.example.dosezy.ui.components.validateMedicineForm
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.viewmodels.MedicineViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditMedScreen(
    navController: NavController,
    medicineId: String? = null,
    medicineViewModel: MedicineViewModel = com.example.dosezy.utils.sharedMedicineViewModel(),
    userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
) {
    val currentUser by userViewModel.currentUser.collectAsState()
    val context = LocalContext.current
    val medicines by medicineViewModel.medicines.collectAsState()
    val archivedMedicines by medicineViewModel.archivedMedicines.collectAsState()
    val allSharedStocks by medicineViewModel.sharedStocks.collectAsState()
    val isMedListLoading by medicineViewModel.isLoading.collectAsState()

    // Find the medicine to edit across both active and archived lists
    val medicineToEdit = remember(medicines, archivedMedicines, medicineId) {
        (medicines + archivedMedicines).find { it.medicineId == medicineId }
    }

    // Form state - pre-filled with existing medicine data
    // Guard: Persist all edited form fields across Activity recreation / camera process death so hydratedMedicineId skip never leaves blank fields (#BUG-FORM-STATE-LOSS)
    var medicationName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var dosage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var selectedDosageUnit by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(DosageUnit.MG)) { mutableStateOf(DosageUnit.MG) }
    var selectedTime by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeSaver) { mutableStateOf(LocalTime.of(8, 0)) }
    var selectedFrequency by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(FrequencyPattern.DAILY)) { mutableStateOf(FrequencyPattern.DAILY) }
    var medicineImagePath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val createdDraftImages = androidx.compose.runtime.saveable.rememberSaveable(saver = com.example.dosezy.utils.FormStateSavers.StringSnapshotListSaver) { androidx.compose.runtime.mutableStateListOf<String>() }
    var isSaved by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    androidx.compose.runtime.DisposableEffect(medicineToEdit?.medicineId) {
        onDispose {
            // Guard: Skip cleanup across Activity configuration changes so saved photo drafts survive recreation (#BUG-FORM-STATE-LOSS)
            if (com.example.dosezy.utils.findActivityOrNull(context)?.isChangingConfigurations == true) return@onDispose
            val keepPath = if (isSaved) medicineImagePath else medicineToEdit?.imageUri
            createdDraftImages.forEach { draft ->
                if (draft != keepPath && draft != medicineToEdit?.imageUri) {
                    com.example.dosezy.ui.components.deleteOldImage(context, draft)
                }
            }
        }
    }
    var showTimePicker by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var editingTimeIndex by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    var isEditingWeekendTime by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showPermanentDeleteConfirmDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // Guard: Persist ScheduleEffectiveDateDialog trigger across Activity recreation / rotation via rememberSaveable (#BUG-EDITMED-DIALOG-SAVEABLE)
    var showScheduleEffectiveDateDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedDaysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }
    var selectedDaysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }

    // Multi-Dose Presets & Stock Inventory State
    var selectedDosePreset by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("1x") }
    var scheduledTimesList by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver) { mutableStateOf(listOf(LocalTime.of(8, 0))) }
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
    var isFiniteCourse by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var selectedStartDate by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalDateSaver) { mutableStateOf(medicineToEdit?.startDate ?: LocalDate.now()) }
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

    var isDataLoaded by remember { mutableStateOf(false) }
    var hydratedMedicineId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    // Guard: Hydrate fields only once per medicineId so background stock/Room updates do not overwrite unsaved edits; settle loaded state if medicine is missing after DB load
    LaunchedEffect(medicineToEdit, isMedListLoading, medicineId) {
        if (medicineToEdit != null) {
            if (hydratedMedicineId != medicineToEdit.medicineId) {
                medicationName = medicineToEdit.medicationName
                dosage = if (medicineToEdit.dosage > 0) {
                    if (medicineToEdit.dosage % 1.0 == 0.0) medicineToEdit.dosage.toLong().toString() else medicineToEdit.dosage.toString()
                } else ""
                selectedDosageUnit = medicineToEdit.dosageUnit
                selectedTime = medicineToEdit.scheduledTimes.firstOrNull() ?: LocalTime.of(8, 0)
                scheduledTimesList = if (medicineToEdit.scheduledTimes.isNotEmpty()) medicineToEdit.scheduledTimes else listOf(selectedTime)
                weekendScheduledTimesList = medicineToEdit.weekendScheduledTimes.orEmpty()
                selectedFrequency = medicineToEdit.frequency.pattern
                medicineImagePath = medicineToEdit.imageUri
                selectedDaysOfWeek = medicineToEdit.frequency.selectedDaysOfWeek ?: listOf()
                selectedDaysOfMonth = medicineToEdit.frequency.selectedDaysOfMonth ?: listOf()
                currentStockText = medicineToEdit.currentStock?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                refillThresholdText = medicineToEdit.refillThreshold?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                isSharedStockEnabled = medicineToEdit.sharedStockId != null
                selectedSharedStockId = medicineToEdit.sharedStockId
                selectedPillShape = medicineToEdit.pillShape
                selectedPillColor = medicineToEdit.pillColor
                selectedMedicationForm = medicineToEdit.medicationForm
                doctorNotes = medicineToEdit.notes ?: ""
                selectedReminderType = medicineToEdit.reminderType
                isFiniteCourse = (medicineToEdit.endDate != null || medicineToEdit.durationDays != null)
                selectedStartDate = medicineToEdit.startDate ?: LocalDate.now()
                // Guard: Precompute durationDays from existing startDate and endDate if durationDays is null to prevent wiping finite course duration on edit
                val computedDays = medicineToEdit.durationDays ?: if (medicineToEdit.startDate != null && medicineToEdit.endDate != null) {
                    val days = java.time.temporal.ChronoUnit.DAYS.between(medicineToEdit.startDate, medicineToEdit.endDate) + 1
                    if (days > 0) days.toInt() else null
                } else null
                durationDaysText = computedDays?.toString() ?: ""
                intervalHoursText = if (medicineToEdit.frequency.pattern == FrequencyPattern.EVERY_X_HOURS && (medicineToEdit.frequency.intervalMinutes != null || medicineToEdit.frequency.intervalHours != null)) {
                    medicineToEdit.frequency.formatIntervalHoursDisplay()
                } else {
                    medicineToEdit.frequency.intervalHours?.toString() ?: "4"
                }
                intervalDaysText = medicineToEdit.frequency.intervalDays?.toString() ?: "2"
                intervalWeeksText = medicineToEdit.frequency.intervalWeeks?.toString() ?: "2"
                isRollingInterval = medicineToEdit.frequency.isRollingInterval
                cycleActiveDaysText = medicineToEdit.frequency.cycleActiveDays?.toString() ?: "21"
                cycleRestDaysText = medicineToEdit.frequency.cycleRestDays?.toString() ?: "7"
                asNeededIntervalHoursText = medicineToEdit.frequency.asNeededIntervalHours?.toString() ?: ""
                asNeededNotifyEligible = medicineToEdit.frequency.asNeededNotifyEligible
                val allCustom = medicineToEdit.customDosages.orEmpty()
                val dowCustom = allCustom.filterKeys { it.startsWith(Medicine.DOW_KEY_PREFIX) }
                val timeCustom = allCustom.filterKeys { !it.startsWith(Medicine.DOW_KEY_PREFIX) }
                hasDifferentDosages = timeCustom.isNotEmpty()
                perTimeDosages = timeCustom.entries.associate { (k, v) ->
                    val normKey = com.example.dosezy.ui.components.form.normalizeCustomDosageTimeKey(k)
                    val strVal = if (v % 1 == 0.0) v.toInt().toString() else v.toString()
                    normKey to strVal
                }
                hasDayOfWeekDosages = dowCustom.isNotEmpty()
                perDayDosages = dowCustom.entries.mapNotNull { (k, v) ->
                    val dayKey = k.removePrefix(Medicine.DOW_KEY_PREFIX).trim()
                    if (dayKey.toIntOrNull() in 1..7) {
                        val strVal = if (v % 1 == 0.0) v.toInt().toString() else v.toString()
                        dayKey to strVal
                    } else null
                }.toMap()
                selectedDosePreset = when (scheduledTimesList.size) {
                    1 -> "1x"
                    2 -> "2x"
                    3 -> "3x"
                    4 -> "4x"
                    else -> "Custom"
                }
                val loadedPhases = medicineToEdit.phases.orEmpty()
                isMultiPhase = loadedPhases.isNotEmpty()
                phases = com.example.dosezy.ui.components.form.normalizeMultiPhaseOngoingFlags(
                    loadedPhases.map { it.toDraft() }
                )
                selectedPhaseIndex = 0
                hydratedMedicineId = medicineToEdit.medicineId
                kotlinx.coroutines.delay(120)
            }
            isDataLoaded = true
        } else if (!isMedListLoading || medicineId == null) {
            isDataLoaded = true
        }
    }

    // Multi-Step Form Wizard State (#145, F13)
    var currentStep by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(1) }
    var maxStepUnlocked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(3) }
    var isSubmitting by remember { mutableStateOf(false) }

    // Guard: Intercept system back gestures to step backward through the form wizard before popping back stack (#145)
    BackHandler(enabled = currentStep > 1) {
        currentStep -= 1
    }

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    var showValidationErrors by remember { mutableStateOf(false) }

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
        // Guard: Require non-empty durationDaysText when startDate/durationDays already exist so clearing duration field shows validation error
        hasExistingEndDate = medicineToEdit?.let { it.endDate != null && it.startDate == null && !selectedStartDate.isAfter(it.endDate) } == true,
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
        existingEndDate = medicineToEdit?.endDate,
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

    // Guard: Max step unlocked is strictly bounded by stage validity to prevent jumping across invalid stages (#145)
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

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { com.example.dosezy.ui.components.DosezySnackbarHost(snackbarHostState) },
        topBar = {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = stringResource(R.string.form_edit_medicine),
                showBackButton = true,
                showNotificationStatus = false,
                onBackClick = {
                    if (currentStep > 1) {
                        currentStep -= 1
                    } else {
                        // Guard: Prevent rapid double-tap on back arrow from popping underlying Home destination
                        navController.popBackStackSafe()
                    }
                },
                actions = {}
            )
        },
        bottomBar = {
            com.example.dosezy.ui.components.MedicineWizardBottomBarContainer(
                visible = isDataLoaded && (medicineId == null || medicineToEdit != null)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Guard: Dedicated Delete button in bottom navigation bar like (Del) (Back) (Next) (#145 follow-up)
                        if (medicineToEdit != null) {
                            Surface(
                                onClick = { showDeleteDialog = true },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(16.dp), // Squircle per Rule 12
                                color = Color(0xFFDC2626).copy(alpha = 0.12f),
                                border = dosezyStrongBorder(color = Color(0xFFDC2626))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.form_delete_medicine),
                                        tint = Color(0xFFDC2626),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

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

                                    val targetUserId = medicineToEdit?.userId ?: currentUser?.userId?.takeIf { it.isNotBlank() } ?: return@Button
                                    val snapshot = buildMedicineScheduleSnapshot(
                                        isMultiPhase = isMultiPhase,
                                        phases = phases,
                                        singlePhaseDraft = singlePhaseDraft,
                                        dosageUnit = selectedDosageUnit
                                    )

                                    val activeSharedStock = if (isSharedStockEnabled) {
                                        matchingSharedStocks.firstOrNull { it.sharedStockId == selectedSharedStockId }
                                    } else null
                                    // Guard: Require explicit SharedStock selection/creation when Link to Shared Stock is toggled ON (#161)
                                    if (isSharedStockEnabled && activeSharedStock == null) {
                                        showSharedStockRequiredError = true
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(context.getString(R.string.stock_shared_select_required))
                                        }
                                        return@Button
                                    }

                                    val updatedMedicine = Medicine(
                                        medicineId = medicineToEdit?.medicineId ?: UUID.randomUUID().toString(),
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
                                        autoDeductOnTake = medicineToEdit?.autoDeductOnTake ?: true,
                                        notes = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(doctorNotes),
                                        pillShape = selectedPillShape,
                                        pillColor = selectedPillColor,
                                        startDate = snapshot.startDate,
                                        endDate = snapshot.endDate,
                                        durationDays = if (!isMultiPhase) {
                                            snapshot.durationDays ?: if (isFiniteCourse) medicineToEdit?.durationDays?.takeIf { it > 0 } else null
                                        } else {
                                            snapshot.durationDays
                                        },
                                        isArchived = medicineToEdit?.isArchived ?: false,
                                        customDosages = snapshot.customDosages,
                                        reminderType = selectedReminderType,
                                        medicationForm = selectedMedicationForm,
                                        weekendScheduledTimes = snapshot.weekendScheduledTimes,
                                        phases = snapshot.phases
                                    )

                                    if (medicineToEdit != null) {
                                        val timingOrScheduleChanged = (
                                            medicineToEdit.scheduledTimes != updatedMedicine.scheduledTimes ||
                                            medicineToEdit.weekendScheduledTimes != updatedMedicine.weekendScheduledTimes ||
                                            medicineToEdit.frequency != updatedMedicine.frequency ||
                                            medicineToEdit.timesPerDay != updatedMedicine.timesPerDay ||
                                            medicineToEdit.dosage != updatedMedicine.dosage ||
                                            medicineToEdit.dosageUnit != updatedMedicine.dosageUnit ||
                                            medicineToEdit.customDosages != updatedMedicine.customDosages ||
                                            medicineToEdit.startDate != updatedMedicine.startDate ||
                                            medicineToEdit.endDate != updatedMedicine.endDate ||
                                            medicineToEdit.durationDays != updatedMedicine.durationDays ||
                                            medicineToEdit.phases != updatedMedicine.phases
                                        ) && (updatedMedicine.frequency.pattern != FrequencyPattern.AS_NEEDED || !updatedMedicine.phases.isNullOrEmpty())

                                        if (timingOrScheduleChanged) {
                                            showScheduleEffectiveDateDialog = true
                                            return@Button
                                        }

                                        isSubmitting = true
                                        isSaved = true
                                        val oldImageToDelete = medicineToEdit.imageUri?.takeIf { it.isNotBlank() && it != medicineImagePath }
                                        // Guard: Delete old image and pop back stack only after async DB update succeeds
                                        medicineViewModel.updateMedicine(
                                            updatedMedicine,
                                            com.example.dosezy.data.model.ScheduleEffectiveDate.TODAY,
                                            onError = {
                                                isSubmitting = false
                                                isSaved = false
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                                }
                                            },
                                            onComplete = {
                                                if (oldImageToDelete != null) {
                                                    com.example.dosezy.ui.components.deleteOldImage(context, oldImageToDelete)
                                                }
                                                navController.previousBackStackEntry?.savedStateHandle?.set(
                                                    "snackbar_message",
                                                    context.getString(R.string.medication_updated_success)
                                                )
                                                if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
                                                    navController.popBackStack()
                                                }
                                            }
                                        )
                                    } else {
                                        isSubmitting = true
                                        isSaved = true
                                        medicineViewModel.addMedicine(
                                            updatedMedicine,
                                            onError = {
                                                isSubmitting = false
                                                isSaved = false
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                                                }
                                            },
                                            onComplete = {
                                                navController.previousBackStackEntry?.savedStateHandle?.set(
                                                    "snackbar_message",
                                                    context.getString(R.string.medication_added_success)
                                                )
                                                if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
                                                    navController.popBackStack()
                                                }
                                            }
                                        )
                                    }
                                },
                                enabled = !isSubmitting && (medicineToEdit != null || !currentUser?.userId.isNullOrBlank()),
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
                                    stringResource(R.string.form_save_changes),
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
            Crossfade(
                targetState = isDataLoaded,
                animationSpec = tween(durationMillis = 250),
                label = "edit_med_load_crossfade",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background)
            ) { loaded ->
                if (!loaded) {
                    EditMedSkeletonView()
                } else if (medicineId != null && medicineToEdit == null) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.edit_med_not_found),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            com.example.dosezy.ui.components.DialogCancelButton(
                                text = stringResource(R.string.btn_back),
                                onClick = { navController.popBackStackSafe() }
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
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
                                            createdDraftImages.filter { it != path && it != medicineToEdit?.imageUri }.forEach { draft ->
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
                                        isNameError = showValidationErrors && !validation.isNameValid,
                                        nameErrorMessage = stringResource(R.string.form_error_med_name_required),
                                        onDraftImageCreated = { draftPath -> createdDraftImages.add(draftPath) }
                                    )

                                    Spacer(modifier = Modifier.height(16.dp))

                                    val isBaseDosageValid = selectedDosageUnit == DosageUnit.NONE || dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true
                                    MedicineDosageCard(
                                        dosage = dosage,
                                        onDosageChange = { newDose ->
                                            dosage = newDose
                                            // Guard: Keep Phase 1 synchronized with Step 1 dosage edits on Multi-Phase medicines so Save does not discard Step 1 edits
                                            if (isMultiPhase && phases.isNotEmpty()) {
                                                phases = phases.toMutableList().apply {
                                                    this[0] = this[0].copy(dosage = newDose)
                                                }
                                            }
                                        },
                                        selectedDosageUnit = selectedDosageUnit,
                                        onDosageUnitChange = { selectedDosageUnit = it },
                                        // Guard: Only highlight Step 1 base dosage field from Step 1 base validation so Step 2 per-time errors never bleed into Step 1
                                        isDosageError = showValidationErrors && !isBaseDosageValid,
                                        dosageErrorMessage = stringResource(
                                            if (dosage.isBlank() && perTimeDosages.isEmpty()) R.string.form_error_dosage_required
                                            else R.string.form_error_dosage_invalid
                                        ),
                                        selectedMedicationForm = selectedMedicationForm,
                                        onMedicationFormChange = { selectedMedicationForm = it }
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
                                    val userLocale = com.example.dosezy.utils.LocaleHelper.getLocale(currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM)
                                    val resolvedWeekendOption = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDaysOption(currentUser?.weekendDays, userLocale)
                                    MedicineStep2ScheduleSection(
                                        isMultiPhase = isMultiPhase,
                                        onIsMultiPhaseChange = { enabled ->
                                            if (enabled) {
                                                val seedDose = if (selectedDosageUnit == DosageUnit.NONE) "" else dosage.ifBlank { "1" }
                                                val syncedSingle = singlePhaseDraft.copy(dosage = seedDose)
                                                // Guard: Preserve single-phase edits in Phase 1 when toggling Multi-Phase back ON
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
                                            // Guard: Mirror Phase 1 dosage back to Step 1 base dosage state (including when cleared to blank) so Step 1 stays in sync (#BUG-MULTIPHASE-STEP1-SYNC)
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
                                        defaultInitialTime = LocalTime.of(8, 0),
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
                                    // --- Step 3: Extras (Stock, Notes, Reminders, Deletion) ---
                                    MedicineStockInventoryCard(
                                        currentStockText = currentStockText,
                                        onCurrentStockChange = { currentStockText = it },
                                        refillThresholdText = refillThresholdText,
                                        onRefillThresholdChange = { refillThresholdText = it },
                                        medicationName = medicationName,
                                        isSharedStockEnabled = isSharedStockEnabled,
                                        onSharedStockToggle = { enabled ->
                                            if (!enabled && isSharedStockEnabled) {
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
                    val targetPhase = phases[idx]
                    val targetList = if (isEditingWeekendTime) targetPhase.weekendScheduledTimesList else targetPhase.scheduledTimesList
                    val otherList = if (isEditingWeekendTime) targetPhase.scheduledTimesList else targetPhase.weekendScheduledTimesList
                    val (nextTimes, nextDosages) = applyPickedTimeToSchedule(
                        cleanTime = cleanTime,
                        editingTimeIndex = editingTimeIndex,
                        scheduledTimesList = targetList,
                        perTimeDosages = targetPhase.perTimeDosages,
                        dosageText = targetPhase.dosage,
                        otherScheduleTimes = otherList
                    )
                    val mutable = phases.toMutableList()
                    mutable[idx] = if (isEditingWeekendTime) {
                        targetPhase.copy(weekendScheduledTimesList = nextTimes, perTimeDosages = nextDosages)
                    } else {
                        targetPhase.copy(
                            scheduledTimesList = nextTimes,
                            perTimeDosages = nextDosages,
                            selectedDosePreset = "Custom"
                        )
                    }
                    phases = mutable
                } else {
                    val targetList = if (isEditingWeekendTime) weekendScheduledTimesList else scheduledTimesList
                    val otherList = if (isEditingWeekendTime) scheduledTimesList else weekendScheduledTimesList
                    val (nextTimes, nextDosages) = applyPickedTimeToSchedule(
                        cleanTime = cleanTime,
                        editingTimeIndex = editingTimeIndex,
                        scheduledTimesList = targetList,
                        perTimeDosages = perTimeDosages,
                        dosageText = dosage,
                        otherScheduleTimes = otherList
                    )
                    if (isEditingWeekendTime) {
                        weekendScheduledTimesList = nextTimes
                    } else {
                        scheduledTimesList = nextTimes
                        selectedDosePreset = "Custom"
                    }
                    perTimeDosages = nextDosages
                }
                editingTimeIndex = null
                isEditingWeekendTime = false
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false }
        )
    }

    // Discontinue / Delete Choice Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.dialog_med_action_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_med_action_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Option 1: Discontinue / Archive (Recommended)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                        border = dosezyStrongBorder(color = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                medicineToEdit?.let { med ->
                                    medicineViewModel.archiveMedicine(med)
                                    showDeleteDialog = false
                                    navController.previousBackStackEntry?.savedStateHandle?.set(
                                        "snackbar_message",
                                        context.getString(R.string.medication_archived_success)
                                    )
                                    navController.popBackStackSafe()
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.btn_discontinue_keep_history),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.discontinue_med_explanation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Option 2: Delete Permanently
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFDC2626).copy(alpha = 0.08f),
                        border = dosezyStrongBorder(color = Color(0xFFDC2626)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showDeleteDialog = false
                                showPermanentDeleteConfirmDialog = true
                            }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.btn_delete_permanently),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFDC2626)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.delete_permanently_explanation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    onClick = { showDeleteDialog = false }
                )
            }
        )
    }

    // Permanent Delete 5-second Safety Confirmation Dialog
    if (showPermanentDeleteConfirmDialog && medicineToEdit != null) {
        val med = medicineToEdit
        var deleteCountdown by remember(med) { mutableStateOf(5) }
        LaunchedEffect(med) {
            deleteCountdown = 5
            while (deleteCountdown > 0) {
                kotlinx.coroutines.delay(1000L)
                deleteCountdown--
            }
        }
        AlertDialog(
            onDismissRequest = { showPermanentDeleteConfirmDialog = false },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.dialog_delete_permanent_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(stringResource(R.string.dialog_delete_permanent_msg, med.medicationName))
            },
            confirmButton = {
                Button(
                    onClick = {
                        medicineViewModel.deleteMedicinePermanently(med)
                        showPermanentDeleteConfirmDialog = false
                        navController.previousBackStackEntry?.savedStateHandle?.set(
                            "snackbar_message",
                            context.getString(R.string.medication_deleted_success)
                        )
                        navController.popBackStackSafe()
                    },
                    enabled = deleteCountdown == 0,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0xFFDC2626).copy(alpha = 0.4f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    )
                ) {
                    Text(
                        if (deleteCountdown > 0) {
                            "${stringResource(R.string.btn_delete_permanently)} (${deleteCountdown}s)"
                        } else {
                            stringResource(R.string.btn_delete_permanently)
                        }
                    )
                }
            },
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    onClick = { showPermanentDeleteConfirmDialog = false }
                )
            }
        )
    }

    if (showScheduleEffectiveDateDialog && medicineToEdit != null) {
        val snapshot = buildMedicineScheduleSnapshot(
            isMultiPhase = isMultiPhase,
            phases = phases,
            singlePhaseDraft = singlePhaseDraft,
            dosageUnit = selectedDosageUnit
        )
        val activeSharedStock = if (isSharedStockEnabled) {
            matchingSharedStocks.firstOrNull { it.sharedStockId == selectedSharedStockId }
        } else null
        val rebuiltUpdatedMedicine = Medicine(
            medicineId = medicineToEdit.medicineId,
            userId = medicineToEdit.userId,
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
            autoDeductOnTake = medicineToEdit.autoDeductOnTake,
            notes = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(doctorNotes),
            pillShape = selectedPillShape,
            pillColor = selectedPillColor,
            startDate = snapshot.startDate,
            endDate = snapshot.endDate,
            durationDays = if (!isMultiPhase) {
                snapshot.durationDays ?: if (isFiniteCourse) medicineToEdit.durationDays?.takeIf { it > 0 } else null
            } else {
                snapshot.durationDays
            },
            isArchived = medicineToEdit.isArchived,
            customDosages = snapshot.customDosages,
            reminderType = selectedReminderType,
            medicationForm = selectedMedicationForm,
            weekendScheduledTimes = snapshot.weekendScheduledTimes,
            phases = snapshot.phases
        )
        com.example.dosezy.ui.components.ScheduleEffectiveDateDialog(
            medicationName = rebuiltUpdatedMedicine.medicationName,
            onDismiss = { showScheduleEffectiveDateDialog = false },
            onConfirm = { effectiveDate ->
                if (isSubmitting) return@ScheduleEffectiveDateDialog
                isSubmitting = true
                val medToSave = rebuiltUpdatedMedicine
                showScheduleEffectiveDateDialog = false
                isSaved = true

                val oldImageToDelete = medicineToEdit.imageUri?.takeIf { it.isNotBlank() && it != medicineImagePath }
                // Guard: Delete old image and pop back stack only after async DB update succeeds
                medicineViewModel.updateMedicine(
                    medToSave,
                    effectiveDate,
                    onError = {
                        isSubmitting = false
                        isSaved = false
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.form_error_fix_fields))
                        }
                    },
                    onComplete = {
                        if (oldImageToDelete != null) {
                            com.example.dosezy.ui.components.deleteOldImage(context, oldImageToDelete)
                        }
                        navController.previousBackStackEntry?.savedStateHandle?.set(
                            "snackbar_message",
                            context.getString(R.string.medication_updated_success)
                        )
                        if (navController.currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true) {
                            navController.popBackStack()
                        }
                    }
                )
            }
        )
    }
}

