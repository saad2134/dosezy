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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.normalizeArabicDigits
import com.example.dosezy.ui.components.EditMedSkeletonView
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
    var showTimePicker by remember { mutableStateOf(false) }
    var editingTimeIndex by remember { mutableStateOf<Int?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showPermanentDeleteConfirmDialog by remember { mutableStateOf(false) }
    var pendingScheduleUpdateMedicine by remember { mutableStateOf<Medicine?>(null) }
    var selectedDaysOfWeek by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }
    var selectedDaysOfMonth by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.IntListSaver) { mutableStateOf(listOf<Int>()) }

    // Multi-Dose Presets & Stock Inventory State
    var selectedDosePreset by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("1x") }
    var scheduledTimesList by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.LocalTimeListSaver) { mutableStateOf(listOf(LocalTime.of(8, 0))) }
    var hasDifferentDosages by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var perTimeDosages by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.StringMapSaver) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var currentStockText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var refillThresholdText by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    // Pill Visual, Notes, Course Duration & Interval
    var selectedPillShape by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.example.dosezy.utils.FormStateSavers.enumSaver(PillShape.ROUND)) { mutableStateOf(PillShape.ROUND) }
    var selectedPillColor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("#1193D4") }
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
                selectedFrequency = medicineToEdit.frequency.pattern
                medicineImagePath = medicineToEdit.imageUri
                selectedDaysOfWeek = medicineToEdit.frequency.selectedDaysOfWeek ?: listOf()
                selectedDaysOfMonth = medicineToEdit.frequency.selectedDaysOfMonth ?: listOf()
                currentStockText = medicineToEdit.currentStock?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                refillThresholdText = medicineToEdit.refillThreshold?.let { com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(it) } ?: ""
                selectedPillShape = medicineToEdit.pillShape
                selectedPillColor = medicineToEdit.pillColor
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
                intervalHoursText = medicineToEdit.frequency.intervalHours?.toString() ?: "4"
                intervalDaysText = medicineToEdit.frequency.intervalDays?.toString() ?: "2"
                intervalWeeksText = medicineToEdit.frequency.intervalWeeks?.toString() ?: "2"
                isRollingInterval = medicineToEdit.frequency.isRollingInterval
                cycleActiveDaysText = medicineToEdit.frequency.cycleActiveDays?.toString() ?: "21"
                cycleRestDaysText = medicineToEdit.frequency.cycleRestDays?.toString() ?: "7"
                asNeededIntervalHoursText = medicineToEdit.frequency.asNeededIntervalHours?.toString() ?: ""
                asNeededNotifyEligible = medicineToEdit.frequency.asNeededNotifyEligible
                hasDifferentDosages = medicineToEdit.customDosages != null && medicineToEdit.customDosages.isNotEmpty()
                perTimeDosages = medicineToEdit.customDosages?.entries?.associate { (k, v) ->
                    val normKey = k.normalizeArabicDigits()
                    val strVal = if (v % 1 == 0.0) v.toInt().toString() else v.toString()
                    normKey to strVal
                } ?: emptyMap()
                selectedDosePreset = when (scheduledTimesList.size) {
                    1 -> "1x"
                    2 -> "2x"
                    3 -> "3x"
                    4 -> "4x"
                    else -> "Custom"
                }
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
        scheduledTimesList = scheduledTimesList,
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
        intervalDaysText = intervalDaysText
    )
    val isFormValid = validation.isValid
    // Guard: Validate stages individually to prevent invalid stage skipping and auto-route on submit (#145)
    val isStep1Valid = validation.isNameValid && (dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true)
    val hasSlotErrors = hasDifferentDosages && scheduledTimesList.size > 1 && validation.invalidTimeSlotKeys.isNotEmpty()
    val isStep2Valid = validation.isFrequencyValid && validation.isFiniteDurationValid && !hasSlotErrors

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
            if (isDataLoaded && (medicineId == null || medicineToEdit != null)) {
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

                                    // Guard: Ignore hidden stale perTimeDosages when frequency is AS_NEEDED so PRN uses Step 1 dosage
                                    val baseDose = if (selectedFrequency != FrequencyPattern.AS_NEEDED && hasDifferentDosages && scheduledTimesList.size > 1) {
                                        val firstKey = scheduledTimesList.firstOrNull()?.let { String.format(java.util.Locale.US, "%02d:%02d", it.hour, it.minute) }
                                        val firstVal = (firstKey?.let { perTimeDosages[it] }) ?: (if (dosage.isNotBlank()) dosage else null)
                                        firstVal?.normalizeArabicDigits()?.toDoubleOrNull() ?: (dosage.normalizeArabicDigits().toDoubleOrNull() ?: 0.0)
                                    } else {
                                        dosage.normalizeArabicDigits().toDoubleOrNull() ?: 0.0
                                    }
                                    val finalCustomDosages: Map<String, Double>? = if (hasDifferentDosages && scheduledTimesList.size > 1) {
                                        val map = mutableMapOf<String, Double>()
                                        scheduledTimesList.forEach { t ->
                                            val key = String.format(java.util.Locale.US, "%02d:%02d", t.hour, t.minute)
                                            val entered = (perTimeDosages[key] ?: (if (dosage.isNotBlank()) dosage else null))?.normalizeArabicDigits()?.toDoubleOrNull() ?: baseDose
                                            map[key] = entered
                                        }
                                        if (map.isNotEmpty()) map else null
                                    } else null

                                    val targetUserId = medicineToEdit?.userId ?: currentUser?.userId?.takeIf { it.isNotBlank() } ?: return@Button

                                    // Guard: Reject 0-day and inverted endDate < startDate finite courses
                                    val durationDaysInt = durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 }
                                    val calcEndDate = if (isFiniteCourse) {
                                        if (durationDaysInt != null) {
                                            selectedStartDate.plusDays((durationDaysInt - 1).toLong())
                                        } else {
                                            medicineToEdit?.endDate?.takeIf { !selectedStartDate.isAfter(it) }
                                        }
                                    } else null

                                    val updatedMedicine = Medicine(
                                        medicineId = medicineToEdit?.medicineId ?: UUID.randomUUID().toString(),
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
                                        autoDeductOnTake = medicineToEdit?.autoDeductOnTake ?: true,
                                        notes = com.example.dosezy.utils.DosageFormatUtils.normalizeNoteCapitalization(doctorNotes),
                                        pillShape = selectedPillShape,
                                        pillColor = selectedPillColor,
                                        startDate = selectedStartDate,
                                        endDate = calcEndDate,
                                        durationDays = if (isFiniteCourse) (durationDaysInt ?: medicineToEdit?.durationDays?.takeIf { it > 0 }) else null,
                                        isArchived = medicineToEdit?.isArchived ?: false,
                                        customDosages = if (selectedFrequency == FrequencyPattern.AS_NEEDED) null else finalCustomDosages,
                                        reminderType = selectedReminderType
                                    )

                                    if (medicineToEdit != null) {
                                        val timingOrScheduleChanged = (
                                            medicineToEdit.scheduledTimes != updatedMedicine.scheduledTimes ||
                                            medicineToEdit.frequency != updatedMedicine.frequency ||
                                            medicineToEdit.timesPerDay != updatedMedicine.timesPerDay ||
                                            medicineToEdit.dosage != updatedMedicine.dosage ||
                                            medicineToEdit.dosageUnit != updatedMedicine.dosageUnit ||
                                            medicineToEdit.customDosages != updatedMedicine.customDosages ||
                                            medicineToEdit.startDate != updatedMedicine.startDate ||
                                            medicineToEdit.endDate != updatedMedicine.endDate ||
                                            medicineToEdit.durationDays != updatedMedicine.durationDays
                                        ) && updatedMedicine.frequency.pattern != FrequencyPattern.AS_NEEDED

                                        if (timingOrScheduleChanged) {
                                            pendingScheduleUpdateMedicine = updatedMedicine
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
                            OutlinedButton(
                                onClick = { navController.popBackStackSafe() },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(stringResource(R.string.btn_back))
                            }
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

                                    val isBaseDosageValid = dosage.normalizeArabicDigits().toDoubleOrNull()?.let { it > 0.0 } == true
                                    MedicineDosageCard(
                                        dosage = dosage,
                                        onDosageChange = { dosage = it },
                                        selectedDosageUnit = selectedDosageUnit,
                                        onDosageUnitChange = { selectedDosageUnit = it },
                                        // Guard: Only highlight Step 1 base dosage field from Step 1 base validation so Step 2 per-time errors never bleed into Step 1
                                        isDosageError = showValidationErrors && !isBaseDosageValid,
                                        dosageErrorMessage = stringResource(
                                            if (dosage.isBlank() && perTimeDosages.isEmpty()) R.string.form_error_dosage_required
                                            else R.string.form_error_dosage_invalid
                                        )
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
                                        defaultInitialTime = LocalTime.of(8, 0),
                                        onOpenTimePicker = { index, time ->
                                            editingTimeIndex = index
                                            selectedTime = time
                                            showTimePicker = true
                                        },
                                        isDosageError = showValidationErrors && !validation.isDosageValid,
                                        dosageErrorMessage = stringResource(
                                            if (dosage.isBlank() && perTimeDosages.isEmpty()) R.string.form_error_dosage_required
                                            else R.string.form_error_dosage_invalid
                                        ),
                                        invalidTimeSlotKeys = if (showValidationErrors) validation.invalidTimeSlotKeys else emptySet(),
                                        isFrequencyError = showValidationErrors && !validation.isFrequencyValid,
                                        frequencyErrorMessage = when (selectedFrequency) {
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
                                        },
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

                                    // Guard: Reject 0-day and inverted endDate < startDate finite courses
                                    val durationDaysInt = durationDaysText.normalizeArabicDigits().toIntOrNull()?.takeIf { it > 0 }
                                    val calcEndDate = if (isFiniteCourse) {
                                        if (durationDaysInt != null) {
                                            selectedStartDate.plusDays((durationDaysInt - 1).toLong())
                                        } else {
                                            medicineToEdit?.endDate?.takeIf { !selectedStartDate.isAfter(it) }
                                        }
                                    } else null

                                    MedicineCourseDurationCard(
                                        isFiniteCourse = isFiniteCourse,
                                        onIsFiniteCourseChange = { isFiniteCourse = it },
                                        selectedStartDate = selectedStartDate,
                                        onStartDateChange = { selectedStartDate = it },
                                        durationDaysText = durationDaysText,
                                        onDurationDaysChange = { durationDaysText = it },
                                        calculatedEndDate = calcEndDate,
                                        isDurationError = showValidationErrors && !validation.isFiniteDurationValid,
                                        durationErrorMessage = stringResource(R.string.form_error_course_duration)
                                    )
                                }
                                3 -> {
                                    // --- Step 3: Extras (Stock, Notes, Reminders, Deletion) ---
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

    // Discontinue / Delete Choice Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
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
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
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
                TextButton(onClick = { showPermanentDeleteConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (pendingScheduleUpdateMedicine != null) {
        val targetMedicine = pendingScheduleUpdateMedicine!!
        com.example.dosezy.ui.components.ScheduleEffectiveDateDialog(
            medicationName = targetMedicine.medicationName,
            onDismiss = { pendingScheduleUpdateMedicine = null },
            onConfirm = { effectiveDate ->
                if (isSubmitting) return@ScheduleEffectiveDateDialog
                isSubmitting = true
                val medToSave = targetMedicine
                pendingScheduleUpdateMedicine = null
                isSaved = true

                val oldImageToDelete = medicineToEdit?.imageUri?.takeIf { it.isNotBlank() && it != medicineImagePath }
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

