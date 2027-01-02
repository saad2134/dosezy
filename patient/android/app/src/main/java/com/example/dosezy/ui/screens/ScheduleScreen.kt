package com.example.dosezy.ui.screens

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.notifications.IntakeSafeguardManager
import com.example.dosezy.ui.components.DoseNoteDialog
import com.example.dosezy.ui.components.DosezySnackbarHost
import com.example.dosezy.ui.components.IntakeSafeguardBanner
import com.example.dosezy.ui.components.RecordDoseTimeDialog
import com.example.dosezy.ui.components.ScheduleActionDialog
import com.example.dosezy.ui.components.ScheduleCalendar
import com.example.dosezy.ui.components.ScheduleListItem
import com.example.dosezy.ui.components.ScheduleSkeletonList
import com.example.dosezy.ui.components.SkipReasonDialog
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.UndoConfirmationDialog
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.ui.theme.dosezyStrongBorder
import com.example.dosezy.ui.viewmodels.ScheduleViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.utils.TimeFormatUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun ScheduleScreen(navController: NavController) {
    val userViewModel: UserViewModel = com.example.dosezy.utils.sharedUserViewModel()
    val scheduleViewModel: ScheduleViewModel = com.example.dosezy.utils.sharedScheduleViewModel()

    val currentUser by userViewModel.currentUser.collectAsState()
    val selectedDate by scheduleViewModel.selectedDate.collectAsState()
    val scheduleWithMedicine by scheduleViewModel.scheduleWithMedicine.collectAsState()
    val loadedScheduleUserId by scheduleViewModel.loadedScheduleUserId.collectAsState()
    val isRefreshing by scheduleViewModel.isRefreshing.collectAsState()
    val isProfileSchedulePending = currentUser?.userId != null && loadedScheduleUserId != currentUser?.userId

    val context = LocalContext.current
    val database = remember { DosezyDatabase.getInstance(context) }
    val activeIntake by IntakeSafeguardManager.activeCountdown.collectAsState()
    // Guard: Restrict safeguard countdown banner to the currently active profile to prevent cross-profile PHI exposure
    val profileActiveIntake = remember(activeIntake, currentUser?.userId) {
        val uid = currentUser?.userId
        if (activeIntake != null && (activeIntake?.userId == null || uid == null || activeIntake?.userId == uid)) {
            activeIntake
        } else {
            null
        }
    }
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    // Guard: Derive locale from currentUser?.language with Context so Android 13+ LocaleManager is queried and date headers update dynamically
    val currentLocale = remember(currentUser?.language, context) {
        com.example.dosezy.utils.LocaleHelper.getLocale(currentUser?.language ?: com.example.dosezy.data.model.Language.SYSTEM, context)
    }

    // Guard: Persist transient dialog target IDs across recreation while keying by active userId so profile switches stay isolated
    val activeUserIdKey = currentUser?.userId
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val isScheduleContentReady = activeUserIdKey != null &&
        !isProfileSchedulePending &&
        !(isRefreshing && scheduleWithMedicine.isEmpty())
    com.example.dosezy.ui.components.BindSessionLazyListScrollState(
        screenKey = "schedule",
        userId = activeUserIdKey,
        isContentReady = isScheduleContentReady,
        listState = listState,
        userViewModel = userViewModel
    )
    var actionDialogEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var manualRecordEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var prnTimeEditEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var skippingEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var notePromptEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var noteEditEntryId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var undoConfirmTargetId by androidx.compose.runtime.saveable.rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }

    // Get user's resolved time format preference (honors TimeFormat.SYSTEM via OS 24h setting)
    val timeFormat = TimeFormatUtils.resolve(currentUser?.timeFormat, context)
    val considerLateAfter = currentUser?.lateAfterMinutes ?: 180
    val considerMissedAfter = currentUser?.missedAfterMinutes ?: 360

    // Guard: Past schedule entries default to scheduled time for retrospective logging while today and future entries use LocalDateTime.now() so overdue doses trigger TAKEN_LATE detection (#BUG-SCHEDULE-LATE-STATUS)
    fun resolveDefaultDoseTime(swm: ScheduleWithMedicine): LocalDateTime {
        val isPastDate = swm.scheduleEntry.scheduledDateTime.toLocalDate().isBefore(LocalDate.now())
        return if (isPastDate) swm.scheduleEntry.scheduledDateTime else LocalDateTime.now()
    }

    // Guard: Helper function to execute dose taking on the schedule screen with ADHD IntakeSafeguard routing and retrospective audit tagging (#109, #132, #BUG-SCHEDULE-SAFEGUARD)
    fun executeTakeScheduleDose(
        swm: ScheduleWithMedicine,
        takenDateTime: LocalDateTime,
        userNote: String?,
        dosageOverride: Double? = null,
        customTakenAt: LocalDateTime? = null
    ) {
        val entryId = swm.scheduleEntry.entryId
        val medName = swm.medicine?.medicationName ?: ""
        val isPast = swm.scheduleEntry.scheduledDateTime.toLocalDate().isBefore(LocalDate.now())
        // Guard: Match HomeScreen 5-minute recency threshold so backdated same-day custom intake logs skip the live safeguard countdown
        val isRecent = !takenDateTime.isBefore(LocalDateTime.now().minusMinutes(5))

        if (!isPast && isRecent && currentUser?.intakeSafeguardEnabled == true && dosageOverride == null) {
            val is24 = TimeFormatUtils.is24Hour(timeFormat, context)
            val timePattern = if (is24) "HH:mm" else "h:mm a"
            val scheduledTimeStr = swm.scheduleEntry.scheduledDateTime.format(
                DateTimeFormatter.ofPattern(timePattern, currentLocale)
            )
            val countdownSeconds = currentUser?.intakeCountdownSeconds ?: 120
            val safeguardUserId = currentUser?.userId
            val displayMedName = medName.ifBlank { context.getString(R.string.form_med_name) }
            val serializedCustomTakenAt = customTakenAt?.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                IntakeSafeguardManager.startCountdown(
                    context = context.applicationContext,
                    entryId = entryId,
                    entryIds = listOf(entryId),
                    medicineName = displayMedName,
                    medicineNames = listOf(displayMedName),
                    scheduledTime = scheduledTimeStr,
                    durationSeconds = countdownSeconds,
                    userId = safeguardUserId,
                    notes = userNote,
                    customTakenAt = serializedCustomTakenAt
                )
            }
            return
        }

        // Guard: Attach canonical [Logged retrospectively] audit tag so UI strippers, note editors, and undo work uniformly in every locale (#109, #BUG-RETRO-TAG-LOCALE)
        val effectiveNote = if (isPast) {
            val tag = com.example.dosezy.utils.DosageFormatUtils.CANONICAL_RETROSPECTIVE_TAG
            if (!userNote.isNullOrBlank()) "$userNote | $tag" else tag
        } else {
            userNote
        }

        scheduleViewModel.markAsTaken(entryId, takenDateTime.toString(), effectiveNote, dosageOverride = dosageOverride)

        coroutineScope.launch {
            val message = if (medName.isNotBlank()) {
                context.getString(R.string.schedule_dose_marked_taken, medName)
            } else {
                context.getString(R.string.home_action_taken)
            }
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    var currentTime by remember { mutableStateOf(LocalDateTime.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    // Guard: Update currentTime and check midnight rollover immediately on ON_RESUME so Late/Today status refreshes right away
    DisposableEffect(lifecycleOwner, currentUser) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                currentTime = LocalDateTime.now()
                scheduleViewModel.checkMidnightDateTransition()
                currentUser?.let { user ->
                    scheduleViewModel.autoMarkMissedMedications(user.userId, user.missedAfterMinutes)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-refresh every minute for real-time updates and check midnight date transition
    LaunchedEffect(currentUser) {
        // Guard: Check midnight date transition on launch and user change to avoid displaying yesterday's doses
        currentTime = LocalDateTime.now()
        scheduleViewModel.checkMidnightDateTransition()
        currentUser?.let { user ->
            scheduleViewModel.autoMarkMissedMedications(
                user.userId,
                user.missedAfterMinutes
            )
        }
        while (true) {
            delay(60000)
            currentTime = LocalDateTime.now()
            // Guard: Reconnect schedule and calendar date on midnight transition to avoid displaying yesterday's doses
            scheduleViewModel.checkMidnightDateTransition()
            currentUser?.let { user ->
                scheduleViewModel.autoMarkMissedMedications(
                    user.userId,
                    user.missedAfterMinutes
                )
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                TopBar(
                    navController = navController,
                    currentUser = currentUser,
                    title = stringResource(R.string.schedule_title),
                    showBackButton = false,
                    actions = {}
                )

                // Guard: Virtualize Schedule list with LazyColumn to prevent O(N) simultaneous layout measurements on older devices
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)
                ) {
                    // Calendar Section wrapped in Card-styled Surface
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            shadowElevation = 2.dp,
                            border = dosezyStrongBorder()
                        ) {
                            val rawScheduleEntries by scheduleViewModel.scheduleEntries.collectAsState()

                            ScheduleCalendar(
                                selectedDate = selectedDate,
                                scheduleEntries = if (isProfileSchedulePending) emptyList() else rawScheduleEntries,
                                onDateSelected = { date ->
                                    scheduleViewModel.setSelectedDate(date)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Date Header
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = com.example.dosezy.utils.TimeFormatUtils.formatStandardDate(
                                    selectedDate,
                                    currentLocale,
                                    includeYear = true
                                ),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            val today = currentTime.toLocalDate()
                            if (selectedDate != today) {
                                // Guard: Squircle jump-to-today control supporting both bordered and borderless accessibility modes
                                androidx.compose.material3.Surface(
                                    onClick = { scheduleViewModel.setSelectedDate(today) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    border = com.example.dosezy.ui.theme.dosezyStrongBorder(
                                        color = MaterialTheme.colorScheme.primary,
                                        width = 1.dp,
                                        alpha = 0.45f
                                    )
                                ) {
                                    Text(
                                        text = stringResource(R.string.btn_jump_to_today),
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Schedule Items
                    if (isProfileSchedulePending || (isRefreshing && scheduleWithMedicine.isEmpty())) {
                        item {
                            ScheduleSkeletonList(count = 3)
                        }
                    } else if (scheduleWithMedicine.isNotEmpty()) {
                        items(
                            items = scheduleWithMedicine,
                            key = { it.scheduleEntry.entryId }
                        ) { swm ->
                            // Guard: ScheduleListItem renders time on left beside clickable medicine card (#109)
                            ScheduleListItem(
                                scheduleWithMedicine = swm,
                                timeFormat = timeFormat,
                                targetLocale = currentLocale,
                                lateAfter = considerLateAfter,
                                missedAfter = considerMissedAfter,
                                now = currentTime,
                                onClick = {
                                    actionDialogEntryId = swm.scheduleEntry.entryId
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    } else {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.schedule_no_meds_date),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                IntakeSafeguardBanner(
                    state = profileActiveIntake,
                    onConfirm = {
                        val snapshot = profileActiveIntake ?: return@IntakeSafeguardBanner
                        val appCtx = context.applicationContext
                        coroutineScope.launch {
                            val medName = snapshot.medicineName
                            val entryCount = snapshot.entryIds.size.coerceAtLeast(1)
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                IntakeSafeguardManager.confirmIntake(appCtx, database)
                            }
                            if (entryCount > 1) {
                                snackbarHostState.showSnackbar(
                                    message = context.getString(R.string.take_all_success_toast, entryCount),
                                    duration = SnackbarDuration.Short
                                )
                            } else if (medName.isNotBlank()) {
                                snackbarHostState.showSnackbar(
                                    message = context.getString(R.string.home_intake_confirmed, medName),
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                    },
                    onExtend = {
                        if (profileActiveIntake != null) {
                            val appCtx = context.applicationContext
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                IntakeSafeguardManager.extendCountdown(appCtx, 60)
                            }
                        }
                    },
                    onCancel = {
                        if (profileActiveIntake != null) {
                            val appCtx = context.applicationContext
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                IntakeSafeguardManager.cancelCountdown(appCtx, restoreReminderIfPending = true)
                            }
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(
                                    message = context.getString(R.string.home_intake_cancelled),
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                    }
                )
            }

            // Snackbar host for dose management confirmations
            DosezySnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    // Modal dialog to manage dose and retrospectively update missed items (#109)
    val actionDialogEntry = actionDialogEntryId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (actionDialogEntry != null) {
        val targetSwm = actionDialogEntry
        ScheduleActionDialog(
            scheduleWithMedicine = targetSwm,
            currentUser = currentUser,
            timeFormat = timeFormat,
            targetLocale = currentLocale,
            onTakeDose = {
                val swm = targetSwm
                actionDialogEntryId = null
                if (currentUser?.allowCustomDoseTime == true) {
                    manualRecordEntryId = swm.scheduleEntry.entryId
                } else if (currentUser?.promptDoseNotes == true && currentUser?.allowDoseNotes == true) {
                    notePromptEntryId = swm.scheduleEntry.entryId
                } else {
                    executeTakeScheduleDose(swm, resolveDefaultDoseTime(swm), null)
                }
            },
            onTakeAdjustedDose = if (currentUser?.allowDoseAdjustment == true) {
                { adjustedDose ->
                    val swm = targetSwm
                    actionDialogEntryId = null
                    executeTakeScheduleDose(swm, resolveDefaultDoseTime(swm), null, dosageOverride = adjustedDose)
                }
            } else null,
            onSkipDose = {
                val swm = targetSwm
                actionDialogEntryId = null
                skippingEntryId = swm.scheduleEntry.entryId
            },
            onEditTime = if (targetSwm.scheduleEntry.entryId.startsWith("PRN_")) {
                {
                    val swm = targetSwm
                    actionDialogEntryId = null
                    prnTimeEditEntryId = swm.scheduleEntry.entryId
                }
            } else null,
            onEditNote = {
                val swm = targetSwm
                actionDialogEntryId = null
                noteEditEntryId = swm.scheduleEntry.entryId
            },
            onUndoDose = {
                val swm = targetSwm
                actionDialogEntryId = null
                undoConfirmTargetId = swm.scheduleEntry.entryId
            },
            onDismiss = {
                actionDialogEntryId = null
            }
        )
    }

    // Edit Intake Time Dialog for already-logged PRN entries (#199)
    val prnTimeEditEntry = prnTimeEditEntryId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (prnTimeEditEntry != null) {
        val target = prnTimeEditEntry
        val medName = target.medicine?.medicationName ?: ""
        RecordDoseTimeDialog(
            entry = target.scheduleEntry,
            medicineName = medName,
            timeFormat = timeFormat,
            isPrnMode = true,
            isEditingTimestamp = true,
            initialCustomDateTime = target.scheduleEntry.takenAt ?: target.scheduleEntry.scheduledDateTime,
            onDismiss = { prnTimeEditEntryId = null },
            onConfirmWithDosage = { resolvedDateTime, _, _ ->
                prnTimeEditEntryId = null
                scheduleViewModel.updatePrnDoseDateTime(target.scheduleEntry.entryId, resolvedDateTime)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = if (medName.isNotBlank()) {
                            context.getString(R.string.prn_time_updated_success, medName)
                        } else {
                            context.getString(R.string.home_action_taken)
                        },
                        duration = SnackbarDuration.Short
                    )
                }
            }
        )
    }

    // Record Dose Time Dialog for manual timestamp and notes (#109, #132)
    val manualRecordEntry = manualRecordEntryId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (manualRecordEntry != null) {
        val target = manualRecordEntry
        val scheduledBaseline = target.scheduleEntry.dosage ?: target.medicine?.getDosageForDateTime(target.scheduleEntry.scheduledDateTime)
        RecordDoseTimeDialog(
            entry = target.scheduleEntry,
            medicineName = target.medicine?.medicationName ?: "",
            timeFormat = timeFormat,
            allowDoseNotes = currentUser?.allowDoseNotes == true,
            allowDoseAdjustment = currentUser?.allowDoseAdjustment == true,
            scheduledDosage = scheduledBaseline,
            dosageUnit = target.medicine?.dosageUnit,
            onDismiss = { manualRecordEntryId = null },
            onConfirmWithDosage = { resolvedDateTime, note, dosageOverride ->
                manualRecordEntryId = null
                executeTakeScheduleDose(target, resolvedDateTime, note, dosageOverride = dosageOverride, customTakenAt = resolvedDateTime)
            }
        )
    }

    // Skip Reason Dialog for marking past or current doses skipped
    if (skippingEntryId != null) {
        val targetId = skippingEntryId!!
        val targetSwm = scheduleWithMedicine.find { it.scheduleEntry.entryId == targetId }
        SkipReasonDialog(
            onConfirm = { reason ->
                skippingEntryId = null
                scheduleViewModel.markAsSkipped(targetId, reason)
                val medName = targetSwm?.medicine?.medicationName ?: ""
                coroutineScope.launch {
                    val message = if (medName.isNotBlank()) {
                        context.getString(R.string.schedule_dose_marked_skipped, medName)
                    } else {
                        context.getString(R.string.home_action_skipped)
                    }
                    snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
                }
            },
            onDismiss = {
                skippingEntryId = null
            }
        )
    }

    // Dose Note Dialog for prompt on take
    val notePromptEntry = notePromptEntryId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (notePromptEntry != null) {
        val target = notePromptEntry
        DoseNoteDialog(
            medicationName = target.medicine?.medicationName ?: "",
            isEditing = false,
            onConfirm = { note ->
                notePromptEntryId = null
                executeTakeScheduleDose(target, resolveDefaultDoseTime(target), note.takeIf { it.isNotBlank() })
            },
            onSkip = {
                notePromptEntryId = null
                executeTakeScheduleDose(target, resolveDefaultDoseTime(target), null)
            },
            onDismiss = {
                notePromptEntryId = null
            }
        )
    }

    // Dose Note Dialog for editing existing note
    val noteEditEntry = noteEditEntryId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (noteEditEntry != null) {
        val target = noteEditEntry
        DoseNoteDialog(
            medicationName = target.medicine?.medicationName ?: "",
            initialNote = com.example.dosezy.utils.DosageFormatUtils.extractUserNote(target.scheduleEntry.doseNotes),
            isEditing = true,
            onConfirm = { note ->
                val entryId = target.scheduleEntry.entryId
                noteEditEntryId = null
                scheduleViewModel.updateDoseNotes(entryId, note.takeIf { it.isNotBlank() })
            },
            onDismiss = {
                noteEditEntryId = null
            }
        )
    }

    // Undo Confirmation Dialog for reverting doses
    val undoConfirmTarget = undoConfirmTargetId?.let { id -> scheduleWithMedicine.find { it.scheduleEntry.entryId == id } }
    if (undoConfirmTarget != null) {
        val target = undoConfirmTarget
        val medName = target.medicine?.medicationName ?: ""
        val entryId = target.scheduleEntry.entryId
        UndoConfirmationDialog(
            medicationName = medName,
            onConfirm = {
                undoConfirmTargetId = null
                scheduleViewModel.undoDoseTaken(entryId)
                coroutineScope.launch {
                    val message = if (medName.isNotBlank()) {
                        context.getString(R.string.schedule_dose_reverted, medName)
                    } else {
                        context.getString(R.string.home_action_taken)
                    }
                    snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
                }
            },
            onDismiss = {
                undoConfirmTargetId = null
            }
        )
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Preview
@Composable
fun ScheduleScreenPreview() {
    DosezyTheme {
        ScheduleScreen(navController = androidx.navigation.compose.rememberNavController())
    }
}