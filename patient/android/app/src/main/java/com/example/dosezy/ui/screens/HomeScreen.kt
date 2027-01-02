/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.screens

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.dosezy.R
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.notifications.IntakeSafeguardManager
import com.example.dosezy.ui.components.DoseNoteDialog
import com.example.dosezy.ui.components.DosezySnackbarHost
import com.example.dosezy.ui.components.HomeSkeletonView
import com.example.dosezy.ui.components.IntakeSafeguardBanner
import com.example.dosezy.ui.components.RecordDoseTimeDialog
import com.example.dosezy.ui.components.ScheduleActionDialog
import com.example.dosezy.ui.components.SkipReasonDialog
import com.example.dosezy.ui.components.TopBar
import com.example.dosezy.ui.components.UndoConfirmationDialog
import com.example.dosezy.ui.components.navigateSafely
import com.example.dosezy.data.repository.HomeRollupPreferences
import com.example.dosezy.ui.screens.home.AllGoodBanner
import com.example.dosezy.ui.screens.home.HomeTimeSection
import com.example.dosezy.ui.screens.home.HomeTimelineSlotRow
import com.example.dosezy.ui.screens.home.NoMedicationsState
import com.example.dosezy.ui.screens.home.NoScheduledDosesToday
import com.example.dosezy.ui.screens.home.buildHomeScheduleSlotGroups
import com.example.dosezy.ui.screens.home.filterHomeVisibleScheduleEntries
import com.example.dosezy.ui.screens.home.homePrnSection
import com.example.dosezy.ui.screens.home.shouldShowAllGoodBanner
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.ui.viewmodels.MedicineViewModel
import com.example.dosezy.ui.viewmodels.ScheduleViewModel
import com.example.dosezy.ui.viewmodels.UserViewModel
import com.example.dosezy.utils.DateUtils
import com.example.dosezy.utils.LocaleHelper
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.utils.TimeFormatUtils
import com.example.dosezy.utils.ReviewPreferences
import com.example.dosezy.utils.ReviewPrompterImpl
import com.example.dosezy.utils.findActivity
import com.example.dosezy.utils.sharedMedicineViewModel
import com.example.dosezy.utils.sharedScheduleViewModel
import com.example.dosezy.utils.sharedUserViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDateTime

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun HomeScreen(
    navController: NavController,
    shouldRefresh: Boolean = false,
    targetEntryId: String? = null,
    targetTime: String? = null,
    targetUserId: String? = null,
    onTargetScrolled: (() -> Unit)? = null
) {
    val userViewModel: UserViewModel = sharedUserViewModel()
    val scheduleViewModel: ScheduleViewModel = sharedScheduleViewModel()
    val medicineViewModel: MedicineViewModel = sharedMedicineViewModel()

    val userMedicines by medicineViewModel.medicines.collectAsState()
    val isMedicinesLoading by medicineViewModel.isLoading.collectAsState()
    val currentUser by userViewModel.currentUser.collectAsState()
    val rawTodayEntries by scheduleViewModel.todayScheduleWithMedicine.collectAsState()
    val isTodayLoading by scheduleViewModel.isTodayLoading.collectAsState()
    val loadedTodayUserId by scheduleViewModel.loadedTodayUserId.collectAsState()
    // Guard: Treat mismatched ScheduleViewModel user ID as loading so switching profiles never flashes previous profile's doses or drops target scroll
    val isProfileSchedulePending = currentUser?.userId != null && loadedTodayUserId != currentUser?.userId
    val effectiveIsTodayLoading = isTodayLoading || isProfileSchedulePending

    val context = LocalContext.current
    val database = remember { DosezyDatabase.getInstance(context) }
    val activeIntake by IntakeSafeguardManager.activeCountdown.collectAsState()
    // Guard: Restrict safeguard countdown banner to the currently active profile to prevent cross-profile PHI exposure and accidental mutation
    val profileActiveIntake = remember(activeIntake, currentUser?.userId) {
        val uid = currentUser?.userId
        if (activeIntake != null && (activeIntake?.userId == null || uid == null || activeIntake?.userId == uid)) {
            activeIntake
        } else {
            null
        }
    }
    val currentLang = currentUser?.language ?: LocaleHelper.getSavedLanguage(context)
    val activeLocale = remember(currentLang, context) { LocaleHelper.getLocale(currentLang, context) }
    // State for real-time updates
    var currentTime by remember { mutableStateOf(LocalDateTime.now()) }
    // Guard: Include active/recently-taken previous-day carryover doses until missed threshold expires while excluding ad-hoc PRN entries (#175)
    val missedAfterMinutes = currentUser?.missedAfterMinutes ?: 360
    val todayEntries = remember(rawTodayEntries, isProfileSchedulePending, currentTime, missedAfterMinutes) {
        if (isProfileSchedulePending) emptyList()
        else filterHomeVisibleScheduleEntries(
            rawEntries = rawTodayEntries,
            today = currentTime.toLocalDate(),
            currentTime = currentTime,
            missedAfterMinutes = missedAfterMinutes
        )
    }
    // Guard: Key dayOfWeek on active date so TopBar updates immediately upon crossing midnight
    val dayOfWeek = remember(activeLocale, currentTime.toLocalDate()) {
        DateUtils.getCurrentDayOfWeekLegacy(activeLocale)
    }

    // Virtualized list state for smooth scrolling to alert target slot and session scroll retention (#137, #203)
    val listState = rememberLazyListState()

    // State for collapsible time slots ("Rollup", #138, #203): backed by ScheduleViewModel session map + SharedPreferences
    val activeUserIdKey = currentUser?.userId
    val todayDate = currentTime.toLocalDate()
    val sessionCollapsedByUser by scheduleViewModel.sessionCollapsedSlotsByUser.collectAsState()
    val collapsedSlots = if (activeUserIdKey != null) {
        sessionCollapsedByUser[activeUserIdKey].orEmpty()
    } else {
        emptySet()
    }
    val isRollupEnabled = currentUser?.slotRollupEnabled == true
    // Guard: Key dialog states and PRN section on active userId so profile switches never leak another patient's open dialog or log cross-profile PRN entries
    var isPrnExpanded by rememberSaveable(activeUserIdKey) { mutableStateOf(false) }
    var medToLogConfirmId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var skippingEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var manualRecordEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var prnTimeEditEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var undoConfirmTargetId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var transientUndoFallback by remember(activeUserIdKey) { mutableStateOf<ScheduleWithMedicine?>(null) }
    var notePromptEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var noteEditEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var actionDialogEntryId by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var markAllConfirmSlotTime by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var markAllConfirmEntryIds by rememberSaveable(
        activeUserIdKey,
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it })
    ) { mutableStateOf(emptyList()) }
    var markAllRecordTimeSlotTime by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var markAllRecordTimeEntryIds by rememberSaveable(
        activeUserIdKey,
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it })
    ) { mutableStateOf(emptyList()) }
    var markAllNotePromptSlotTime by rememberSaveable(activeUserIdKey) { mutableStateOf<String?>(null) }
    var markAllNotePromptEntryIds by rememberSaveable(
        activeUserIdKey,
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it })
    ) { mutableStateOf(emptyList()) }
    val snackbarHostState = remember { SnackbarHostState() }
    // Guard: Dismiss stale Undo snackbar when active profile switches (e.g. via notification tap) so another profile's Undo cannot appear (#BUG-CROSS-PROFILE-UNDO)
    LaunchedEffect(activeUserIdKey) {
        snackbarHostState.currentSnackbarData?.dismiss()
    }
    val coroutineScope = rememberCoroutineScope()
    val reviewPrompter = remember(context) { ReviewPrompterImpl(context) }
    var hasPromptedReviewSession by rememberSaveable { mutableStateOf(false) }

    // Guard: Immediately refresh time and midnight date transition on ON_RESUME instead of waiting up to 60s
    val lifecycleOwner = LocalLifecycleOwner.current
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

    // Auto-refresh every minute for real-time updates and run immediately on load
    LaunchedEffect(currentUser) {
        // Guard: Reconnect today's schedule and calendar date on midnight transition to avoid displaying yesterday's doses
        scheduleViewModel.checkMidnightDateTransition()
        currentUser?.let { user ->
            scheduleViewModel.autoMarkMissedMedications(
                user.userId,
                user.missedAfterMinutes
            )
        }
        while (true) {
            delay(60000) // Update every minute
            currentTime = LocalDateTime.now()

            // Guard: Reconnect today's schedule and calendar date on midnight transition to avoid displaying yesterday's doses
            scheduleViewModel.checkMidnightDateTransition()

            // Auto-mark as missed using ViewModel
            currentUser?.let { user ->
                scheduleViewModel.autoMarkMissedMedications(
                    user.userId,
                    user.missedAfterMinutes
                )
            }
        }
    }

    LaunchedEffect(shouldRefresh) {
        if (shouldRefresh) {
            scheduleViewModel.refreshAfterMedicineAdded()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    LaunchedEffect(navBackStackEntry) {
        val msg = navBackStackEntry?.savedStateHandle?.remove<String>("snackbar_message")
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Guard: Exclude ad-hoc PRN entries from "All Good!" completion state so logging PRN on non-scheduled days never falsely claims scheduled completion (#195)
    val showAllGoodBanner = remember(todayEntries) {
        shouldShowAllGoodBanner(todayEntries)
    }

    // Guard: Present in-app review prompt on celebratory moments (all doses taken or 7/14-day adherence streak) (#146)
    LaunchedEffect(showAllGoodBanner) {
        if (showAllGoodBanner && !hasPromptedReviewSession) {
            val activity = context.findActivity()
            if (activity != null && ReviewPreferences.isEligibleForPrompt(context)) {
                // Wait for celebratory banner animation to render and settle before prompting
                kotlinx.coroutines.delay(1200L)
                val streak = scheduleViewModel.getAdherenceStreak()
                val triggerReason = if (ReviewPreferences.shouldCelebrateStreak(context, streak)) {
                    val milestone = if (streak >= 14) 14 else 7
                    ReviewPreferences.recordStreakCelebrated(context, streak)
                    "streak_$milestone"
                } else {
                    "all_doses_taken"
                }
                hasPromptedReviewSession = true
                reviewPrompter.maybePromptReview(activity, triggerReason)
            }
        }
    }

    // Check if there are any medications
    val hasMedications = todayEntries.isNotEmpty()

    // Group entries by (calendar date, time) and order intra-slot medicines according to user's sorted roster (#120, #175)
    val timeFormat = TimeFormatUtils.resolve(currentUser?.timeFormat, context)
    val groupedEntries = remember(todayEntries, userMedicines, currentTime.toLocalDate(), timeFormat, activeLocale) {
        buildHomeScheduleSlotGroups(
            entries = todayEntries,
            userMedicines = userMedicines,
            today = currentTime.toLocalDate(),
            timeFormat = timeFormat,
            locale = activeLocale
        )
    }

    var scrollSyncedForUserId by remember { mutableStateOf<String?>(null) }

    // Guard: Reconcile rollup collapse state, deep-link targets, initial untaken-slot anchoring, and session scroll restoration once data finishes loading (#203)
    LaunchedEffect(
        targetEntryId,
        targetTime,
        targetUserId,
        activeUserIdKey,
        effectiveIsTodayLoading,
        isMedicinesLoading,
        userMedicines.isEmpty(),
        hasMedications,
        groupedEntries,
        showAllGoodBanner,
        todayDate
    ) {
        val uid = activeUserIdKey ?: return@LaunchedEffect
        val isHomeContentPending = effectiveIsTodayLoading || ((isMedicinesLoading && userMedicines.isEmpty()) && !hasMedications)
        if (isHomeContentPending) return@LaunchedEffect

        scheduleViewModel.syncHomeRollupSlots(
            userId = uid,
            groups = groupedEntries,
            today = todayDate
        )

        if (targetEntryId != null || targetTime != null) {
            if (targetUserId != null && uid != targetUserId) {
                return@LaunchedEffect
            }
            if (groupedEntries.isNotEmpty()) {
                val entryMatchIdx = if (targetEntryId != null) {
                    groupedEntries.indexOfFirst { group ->
                        group.entries.any { it.scheduleEntry.entryId == targetEntryId }
                    }
                } else -1
                val slotIndex = if (entryMatchIdx >= 0) {
                    entryMatchIdx
                } else if (targetTime != null) {
                    groupedEntries.indexOfFirst { group ->
                        group.timeLabel.equals(targetTime, ignoreCase = true) && !group.isCarryoverFromPreviousDay
                    }.takeIf { it >= 0 } ?: groupedEntries.indexOfFirst { group ->
                        group.timeLabel.equals(targetTime, ignoreCase = true)
                    }
                } else -1

                if (slotIndex >= 0) {
                    scheduleViewModel.expandHomeSlot(uid, groupedEntries[slotIndex].canonicalKey, todayDate)
                    if (listState.layoutInfo.totalItemsCount <= 0) {
                        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
                    }
                    val bannerOffset = if (showAllGoodBanner) 1 else 0
                    val maxIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                    val targetIndex = (bannerOffset + slotIndex).coerceIn(0, maxIdx)
                    listState.animateScrollToItem(targetIndex)
                    scheduleViewModel.markInitialHomeAnchorApplied(uid)
                    userViewModel.saveSessionScrollPosition("home", uid, targetIndex, 0)
                    scrollSyncedForUserId = uid
                    onTargetScrolled?.invoke()
                } else {
                    onTargetScrolled?.invoke()
                }
            } else {
                onTargetScrolled?.invoke()
            }
            return@LaunchedEffect
        }

        if (scrollSyncedForUserId == uid) return@LaunchedEffect

        if (listState.layoutInfo.totalItemsCount <= 0) {
            androidx.compose.runtime.snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        }
        val maxIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
        val savedScroll = userViewModel.getSessionScrollPosition("home", uid)
        if (savedScroll != null) {
            listState.scrollToItem(
                index = savedScroll.firstVisibleItemIndex.coerceIn(0, maxIdx),
                scrollOffset = savedScroll.firstVisibleItemScrollOffset.coerceAtLeast(0)
            )
            scheduleViewModel.markInitialHomeAnchorApplied(uid)
        } else if (!scheduleViewModel.hasAppliedInitialHomeAnchor(uid)) {
            scheduleViewModel.markInitialHomeAnchorApplied(uid)
            val firstUntakenIdx = HomeRollupPreferences.findFirstUntakenSlotIndex(groupedEntries)
            if (firstUntakenIdx > 0) {
                val bannerOffset = if (showAllGoodBanner) 1 else 0
                val targetIndex = (bannerOffset + firstUntakenIdx).coerceIn(0, maxIdx)
                listState.scrollToItem(targetIndex)
                userViewModel.saveSessionScrollPosition("home", uid, targetIndex, 0)
            }
        }
        scrollSyncedForUserId = uid
    }

    LaunchedEffect(listState, activeUserIdKey) {
        val uid = activeUserIdKey ?: return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.totalItemsCount
            )
        }.collect { (index, offset, totalItems) ->
            // Guard: Persist scroll only after entry restore/anchor settles and skeleton is not active (#203)
            if (scrollSyncedForUserId == uid && totalItems > 0 && !effectiveIsTodayLoading) {
                userViewModel.saveSessionScrollPosition("home", uid, index, offset)
            }
        }
    }

    val executeTakeDose: (String, LocalDateTime, String?, Double?) -> Unit = { entryId, resolvedDateTime, note, dosageOverride ->
        // Guard: Capture item snapshot before mutation in case Flow removes overdue carryover entries from todayEntries
        val capturedItem = todayEntries.find { it.scheduleEntry.entryId == entryId }
        val medName = capturedItem?.medicine?.medicationName ?: ""
        val lateAfter = currentUser?.lateAfterMinutes ?: 180
        val targetScheduleEntry = capturedItem?.scheduleEntry
        // Guard: Use isTakenLate so overdue doses past missedAfter are correctly recorded as TAKEN_LATE instead of reverting to on-time
        val isLate = if (targetScheduleEntry != null) {
            TimeCalculationUtils.isTakenLate(targetScheduleEntry.scheduledDateTime, resolvedDateTime, lateAfter)
        } else false

        val takenAt = resolvedDateTime.toString()
        if (isLate) {
            scheduleViewModel.markAsLate(entryId, takenAt, note, dosageOverride = dosageOverride)
        } else {
            scheduleViewModel.markAsTaken(entryId, takenAt, note, dosageOverride = dosageOverride)
        }

        val initiatedUserId = activeUserIdKey
        coroutineScope.launch {
            val message = if (medName.isNotBlank()) {
                context.getString(R.string.home_dose_recorded, medName)
            } else {
                context.getString(R.string.home_action_taken)
            }
            val allowUndo = currentUser?.allowDoseUndo == true
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (allowUndo) context.getString(R.string.btn_undo) else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && allowUndo && initiatedUserId == currentUser?.userId) {
                val resolved = todayEntries.find { it.scheduleEntry.entryId == entryId } ?: capturedItem
                transientUndoFallback = resolved
                undoConfirmTargetId = entryId
            }
        }
    }

    val startIntakeSafeguard: (String, ScheduleWithMedicine?, String?, LocalDateTime?) -> Unit = { entryId, target, note, customTakenAt ->
        // Guard: Start intake countdown timer with re-alert safeguard for ADHD support (#104, #BUG-SAFEGUARD-BYPASS)
        val medName = target?.medicine?.medicationName ?: context.getString(R.string.form_med_name)
        // Guard: Respect explicit TimeFormat.HOUR_12 rather than falling back to OS 24h setting when user is known
        val is24 = TimeFormatUtils.is24Hour(currentUser?.timeFormat, context)
        val timePattern = if (is24) "HH:mm" else "h:mm a"
        val scheduledTimeStr = target?.scheduleEntry?.scheduledDateTime?.format(
            java.time.format.DateTimeFormatter.ofPattern(timePattern, activeLocale)
        ) ?: ""
        val countdownSeconds = currentUser?.intakeCountdownSeconds ?: 120
        val safeguardUserId = currentUser?.userId
        val serializedCustomTakenAt = customTakenAt?.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        // Guard: Dispatch IntakeSafeguardManager off Main thread so AlarmScheduler and Room queries do not runBlocking on Main
        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            IntakeSafeguardManager.startCountdown(
                context = context.applicationContext,
                entryId = entryId,
                entryIds = listOf(entryId),
                medicineName = medName,
                medicineNames = listOf(medName),
                scheduledTime = scheduledTimeStr,
                durationSeconds = countdownSeconds,
                userId = safeguardUserId,
                notes = note,
                customTakenAt = serializedCustomTakenAt
            )
        }
    }

    val handleMarkAsTaken: (String) -> Unit = { entryId ->
        val target = todayEntries.find { it.scheduleEntry.entryId == entryId }
        if (currentUser?.allowCustomDoseTime == true) {
            if (target != null) {
                manualRecordEntryId = target.scheduleEntry.entryId
            } else if (currentUser?.intakeSafeguardEnabled == true) {
                startIntakeSafeguard(entryId, target, null, null)
            } else {
                executeTakeDose(entryId, LocalDateTime.now(), null, null)
            }
        } else if (currentUser?.allowDoseNotes == true && currentUser?.promptDoseNotes == true) {
            if (target != null) {
                notePromptEntryId = target.scheduleEntry.entryId
            } else if (currentUser?.intakeSafeguardEnabled == true) {
                startIntakeSafeguard(entryId, target, null, null)
            } else {
                executeTakeDose(entryId, LocalDateTime.now(), null, null)
            }
        } else if (currentUser?.intakeSafeguardEnabled == true) {
            startIntakeSafeguard(entryId, target, null, null)
        } else {
            executeTakeDose(entryId, LocalDateTime.now(), null, null)
        }
    }

    val handleMarkAsLate: (String) -> Unit = { entryId ->
        val target = todayEntries.find { it.scheduleEntry.entryId == entryId }
        if (currentUser?.allowCustomDoseTime == true) {
            if (target != null) {
                manualRecordEntryId = target.scheduleEntry.entryId
            } else if (currentUser?.intakeSafeguardEnabled == true) {
                startIntakeSafeguard(entryId, target, null, null)
            } else {
                executeTakeDose(entryId, LocalDateTime.now(), null, null)
            }
        } else if (currentUser?.allowDoseNotes == true && currentUser?.promptDoseNotes == true) {
            if (target != null) {
                notePromptEntryId = target.scheduleEntry.entryId
            } else if (currentUser?.intakeSafeguardEnabled == true) {
                startIntakeSafeguard(entryId, target, null, null)
            } else {
                executeTakeDose(entryId, LocalDateTime.now(), null, null)
            }
        } else if (currentUser?.intakeSafeguardEnabled == true) {
            startIntakeSafeguard(entryId, target, null, null)
        } else {
            executeTakeDose(entryId, LocalDateTime.now(), null, null)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { DosezySnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            TopBar(
                navController = navController,
                currentUser = currentUser,
                title = stringResource(R.string.home_todays_meds),
                subtitle = "($dayOfWeek)",
                actions = {
                    if (hasMedications) {
                        // Guard: Show Expand All / Collapse All button when slot rollup preference is enabled in either standard or timeline view (#138, #156, #203)
                        if (isRollupEnabled) {
                            val allCollapsed = groupedEntries.isNotEmpty() && groupedEntries.all { it.canonicalKey in collapsedSlots }
                            IconButton(
                                onClick = {
                                    activeUserIdKey?.let { uid ->
                                        scheduleViewModel.setHomeAllSlotsCollapsed(
                                            userId = uid,
                                            groups = groupedEntries,
                                            collapsed = !allCollapsed,
                                            today = todayDate
                                        )
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (allCollapsed) Icons.Default.UnfoldMore else Icons.Default.UnfoldLess,
                                    contentDescription = if (allCollapsed) stringResource(R.string.home_expand_all) else stringResource(R.string.home_collapse_all),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            )

            // Guard: Wait for both schedule and medicine repositories before settling empty state so profile switches never flash NoMedicationsState
            if ((effectiveIsTodayLoading || (isMedicinesLoading && userMedicines.isEmpty())) && !hasMedications) {
                HomeSkeletonView()
            } else {
                // Main content with virtualized scrolling
                // Guard: Virtualize home content with LazyColumn to eliminate massive initial layout measurement overhead on older devices
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    contentPadding = PaddingValues(16.dp)
                ) {
                    if (hasMedications) {
                        if (showAllGoodBanner) {
                            item(key = "all_good_banner") {
                                AllGoodBanner()
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        }
                        if (currentUser?.timelineModeEnabled == true) {
                            groupedEntries.forEachIndexed { index, group ->
                                item(key = "timeline_slot_${group.canonicalKey}") {
                                    HomeTimelineSlotRow(
                                        group = group,
                                        isLast = index == groupedEntries.lastIndex,
                                        currentDateTime = currentTime,
                                        currentUser = currentUser,
                                        isCollapsible = isRollupEnabled,
                                        isCollapsed = isRollupEnabled && group.canonicalKey in collapsedSlots,
                                        onToggleCollapse = { canonicalKey ->
                                            activeUserIdKey?.let { uid ->
                                                scheduleViewModel.toggleHomeSlotCollapse(uid, canonicalKey, todayDate)
                                            }
                                        },
                                        onMarkAsTaken = handleMarkAsTaken,
                                        onMarkAsLate = handleMarkAsLate,
                                        onUndo = { entryId ->
                                            val target = todayEntries.find { it.scheduleEntry.entryId == entryId }
                                            if (currentUser?.allowDoseUndo == true && target != null) {
                                                transientUndoFallback = target
                                                undoConfirmTargetId = entryId
                                            }
                                        },
                                        onEditNote = { entryId ->
                                            if (todayEntries.any { it.scheduleEntry.entryId == entryId }) {
                                                noteEditEntryId = entryId
                                            }
                                        },
                                        onOpenActionDialog = { entryId ->
                                            if (todayEntries.any { it.scheduleEntry.entryId == entryId }) {
                                                actionDialogEntryId = entryId
                                            }
                                        },
                                        onSkip = { entryId ->
                                            skippingEntryId = entryId
                                        },
                                        onMarkAllTaken = { slotEntries ->
                                            val timeSlot = slotEntries.firstOrNull()?.let {
                                                TimeFormatUtils.formatTime(it.scheduleEntry.scheduledDateTime, timeFormat, activeLocale)
                                            } ?: ""
                                            markAllConfirmSlotTime = timeSlot
                                            markAllConfirmEntryIds = slotEntries.map { it.scheduleEntry.entryId }
                                        }
                                    )
                                }
                            }
                        } else {
                            groupedEntries.forEach { group ->
                                val time = group.timeLabel
                                item(key = "time_section_${group.canonicalKey}") {
                                    HomeTimeSection(
                                        time = time,
                                        entries = group.entries,
                                        currentDateTime = currentTime,
                                        currentUser = currentUser,
                                        dayLabel = if (group.isCarryoverFromPreviousDay) {
                                            stringResource(R.string.home_yesterday_badge)
                                        } else null,
                                        isCollapsible = isRollupEnabled,
                                        isCollapsed = isRollupEnabled && group.canonicalKey in collapsedSlots,
                                        onToggleCollapse = {
                                            activeUserIdKey?.let { uid ->
                                                scheduleViewModel.toggleHomeSlotCollapse(uid, group.canonicalKey, todayDate)
                                            }
                                        },
                                        onMarkAsTaken = handleMarkAsTaken,
                                        onMarkAsLate = handleMarkAsLate,
                                        onUndo = { entryId ->
                                            val target = todayEntries.find { it.scheduleEntry.entryId == entryId }
                                            if (currentUser?.allowDoseUndo == true && target != null) {
                                                transientUndoFallback = target
                                                undoConfirmTargetId = entryId
                                            }
                                        },
                                        onEditNote = { entryId ->
                                            if (todayEntries.any { it.scheduleEntry.entryId == entryId }) {
                                                noteEditEntryId = entryId
                                            }
                                        },
                                        onOpenActionDialog = { entryId ->
                                            if (todayEntries.any { it.scheduleEntry.entryId == entryId }) {
                                                actionDialogEntryId = entryId
                                            }
                                        },
                                        onSkip = { entryId ->
                                            skippingEntryId = entryId
                                        },
                                        onMarkAllTaken = { slotEntries ->
                                            markAllConfirmSlotTime = time
                                            markAllConfirmEntryIds = slotEntries.map { it.scheduleEntry.entryId }
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }
                        }
                    } else if (userMedicines.isEmpty()) {
                        item(key = "no_meds_state") {
                            NoMedicationsState(onAddMedicineClick = { navController.navigateSafely("add_med") })
                        }
                    } else {
                        // User has medications, but none scheduled for today (e.g. PRN or non-today)
                        item(key = "no_scheduled_doses") {
                            NoScheduledDosesToday()
                        }
                    }

                    // --- As-Needed (PRN) Medications Section ---
                    // Guard: Evaluate active phase on today's date so Phase-2+ PRN courses appear once active and Phase-1 PRN hides afterward
                    val prnMedicines = userMedicines.filter { it.isAsNeededOnDate(currentTime.toLocalDate()) }
                    homePrnSection(
                        prnMedicines = prnMedicines,
                        isPrnExpanded = isPrnExpanded,
                        onToggleExpand = { isPrnExpanded = !isPrnExpanded },
                        onLogPrnDoseClick = { medToLogConfirmId = it.medicineId }
                    )
                }
            }

            // Guard: Render ADHD intake countdown safeguard banner at the bottom of HomeScreen above navigation (#104)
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
                            // Guard: Display cohort take all success toast when multiple medicines in cohort are confirmed via safeguard (#BUG-SAFEGUARD-COHORT-NAMES)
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
                        // Guard: Dispatch extendCountdown off Main thread so AlarmScheduler IPC and Room user queries never runBlocking on UI thread
                        val appCtx = context.applicationContext
                        coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            IntakeSafeguardManager.extendCountdown(appCtx, 60)
                        }
                    }
                },
                onCancel = {
                    if (profileActiveIntake != null) {
                        // Guard: Dispatch cancelCountdown off Main thread so AlarmManager/prefs/widget IPC never stalls UI (#BUG-SAFEGUARD-CANCEL-RESTORE)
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
    }

    val medToLogConfirm = remember(medToLogConfirmId, userMedicines) {
        medToLogConfirmId?.let { id -> userMedicines.find { it.medicineId == id } }
    }
    if (medToLogConfirm != null) {
        val med = medToLogConfirm
        val prnDraftEntry = remember(med.medicineId) {
            com.example.dosezy.data.model.ScheduleEntry(
                entryId = "PRN_LOG_${med.medicineId}",
                userId = med.userId,
                medicineId = med.medicineId,
                scheduledDateTime = currentTime,
                status = com.example.dosezy.data.model.MedicationStatus.PENDING
            )
        }
        val plannedDosage = med.getDosageForDateTime(currentTime)
        RecordDoseTimeDialog(
            entry = prnDraftEntry,
            medicineName = med.medicationName,
            timeFormat = timeFormat,
            allowDoseNotes = currentUser?.allowDoseNotes == true,
            allowDoseAdjustment = currentUser?.allowDoseAdjustment == true,
            scheduledDosage = plannedDosage,
            dosageUnit = med.dosageUnit,
            isPrnMode = true,
            onConfirmWithDosage = { resolvedDateTime, note, dosageOverride ->
                // Guard: Clear medToLogConfirmId upfront so same-frame double-taps cannot log duplicate PRN doses
                if (medToLogConfirmId == null) return@RecordDoseTimeDialog
                medToLogConfirmId = null
                val medName = med.medicationName
                scheduleViewModel.logAsNeededDose(med, resolvedDateTime, note, dosageOverride)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.prn_logged_success, medName),
                        duration = SnackbarDuration.Short
                    )
                }
            },
            onDismiss = { medToLogConfirmId = null }
        )
    }

    val prnTimeEditEntry = remember(prnTimeEditEntryId, todayEntries) {
        prnTimeEditEntryId?.let { id -> todayEntries.find { it.scheduleEntry.entryId == id } }
    }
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
            },
            onDismiss = { prnTimeEditEntryId = null }
        )
    }

    val actionDialogEntry = remember(actionDialogEntryId, todayEntries) {
        actionDialogEntryId?.let { id -> todayEntries.find { it.scheduleEntry.entryId == id } }
    }
    if (actionDialogEntry != null) {
        val targetSwm = actionDialogEntry
        ScheduleActionDialog(
            scheduleWithMedicine = targetSwm,
            currentUser = currentUser,
            timeFormat = timeFormat,
            targetLocale = activeLocale,
            onTakeDose = {
                actionDialogEntryId = null
                handleMarkAsTaken(targetSwm.scheduleEntry.entryId)
            },
            onTakeAdjustedDose = if (currentUser?.allowDoseAdjustment == true) {
                { adjustedDose ->
                    actionDialogEntryId = null
                    executeTakeDose(targetSwm.scheduleEntry.entryId, LocalDateTime.now(), null, adjustedDose)
                }
            } else null,
            onSkipDose = {
                actionDialogEntryId = null
                skippingEntryId = targetSwm.scheduleEntry.entryId
            },
            onEditTime = if (targetSwm.scheduleEntry.entryId.startsWith("PRN_")) {
                {
                    actionDialogEntryId = null
                    prnTimeEditEntryId = targetSwm.scheduleEntry.entryId
                }
            } else null,
            onEditNote = {
                actionDialogEntryId = null
                noteEditEntryId = targetSwm.scheduleEntry.entryId
            },
            onUndoDose = {
                actionDialogEntryId = null
                transientUndoFallback = targetSwm
                undoConfirmTargetId = targetSwm.scheduleEntry.entryId
            },
            onDismiss = {
                actionDialogEntryId = null
            }
        )
    }

    if (skippingEntryId != null) {
        SkipReasonDialog(
            onConfirm = { reason ->
                val targetId = skippingEntryId ?: return@SkipReasonDialog
                // Guard: Capture target before markAsSkipped removes previous-day SKIPPED carryover entries from todayEntries (#BUG-CARRYOVER-UNDO)
                val capturedTarget = todayEntries.find { it.scheduleEntry.entryId == targetId }
                val medName = capturedTarget?.medicine?.medicationName ?: ""
                scheduleViewModel.markAsSkipped(targetId, reason)
                skippingEntryId = null
                val allowUndo = currentUser?.allowDoseUndo == true
                val initiatedUserId = activeUserIdKey
                coroutineScope.launch {
                    val message = if (medName.isNotBlank()) {
                        context.getString(R.string.home_dose_skipped, medName)
                    } else {
                        context.getString(R.string.home_action_skipped)
                    }
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = if (allowUndo) context.getString(R.string.btn_undo) else null,
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed && allowUndo && initiatedUserId == currentUser?.userId) {
                        val resolved = todayEntries.find { it.scheduleEntry.entryId == targetId } ?: capturedTarget
                        transientUndoFallback = resolved
                        undoConfirmTargetId = targetId
                    }
                }
            },
            onDismiss = {
                skippingEntryId = null
            }
        )
    }

    val manualRecordEntry = remember(manualRecordEntryId, todayEntries) {
        manualRecordEntryId?.let { id -> todayEntries.find { it.scheduleEntry.entryId == id } }
    }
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
            onConfirmWithDosage = { resolvedDateTime, note, dosageOverride ->
                val targetId = target.scheduleEntry.entryId
                manualRecordEntryId = null
                // Guard: Execute directly when explicit dosageOverride is chosen so countdown safeguard does not discard adjusted dose (#132)
                val isRecent = !resolvedDateTime.isBefore(LocalDateTime.now().minusMinutes(5))
                if (currentUser?.intakeSafeguardEnabled == true && isRecent && dosageOverride == null) {
                    startIntakeSafeguard(targetId, target, note?.takeIf { it.isNotBlank() }, resolvedDateTime)
                } else {
                    executeTakeDose(targetId, resolvedDateTime, note, dosageOverride)
                }
            },
            onDismiss = { manualRecordEntryId = null }
        )
    }

    val undoConfirmTarget = remember(undoConfirmTargetId, todayEntries, transientUndoFallback) {
        undoConfirmTargetId?.let { id ->
            todayEntries.find { it.scheduleEntry.entryId == id }
                ?: transientUndoFallback?.takeIf { it.scheduleEntry.entryId == id }
        }
    }
    if (undoConfirmTarget != null) {
        val target = undoConfirmTarget
        val medName = target.medicine?.medicationName ?: ""
        val entryId = target.scheduleEntry.entryId
        UndoConfirmationDialog(
            medicationName = medName,
            onConfirm = {
                undoConfirmTargetId = null
                transientUndoFallback = null
                scheduleViewModel.undoDoseTaken(entryId)
                coroutineScope.launch {
                    val message = if (medName.isNotBlank()) {
                        context.getString(R.string.home_dose_reverted, medName)
                    } else {
                        context.getString(R.string.home_action_taken)
                    }
                    snackbarHostState.showSnackbar(
                        message = message,
                        duration = SnackbarDuration.Short
                    )
                }
            },
            onDismiss = {
                undoConfirmTargetId = null
                transientUndoFallback = null
            }
        )
    }

    val notePromptEntry = remember(notePromptEntryId, todayEntries) {
        notePromptEntryId?.let { id -> todayEntries.find { it.scheduleEntry.entryId == id } }
    }
    if (notePromptEntry != null) {
        val target = notePromptEntry
        val medName = target.medicine?.medicationName ?: ""
        val entryId = target.scheduleEntry.entryId
        DoseNoteDialog(
            medicationName = medName,
            isEditing = false,
            onConfirm = { note ->
                notePromptEntryId = null
                val trimmedNote = note.takeIf { it.isNotBlank() }
                // Guard: If ADHD safeguard is enabled, start countdown with entered note instead of bypassing safeguard (#BUG-SAFEGUARD-BYPASS)
                if (currentUser?.intakeSafeguardEnabled == true) {
                    startIntakeSafeguard(entryId, target, trimmedNote, null)
                } else {
                    executeTakeDose(entryId, LocalDateTime.now(), trimmedNote, null)
                }
            },
            onSkip = {
                notePromptEntryId = null
                // Guard: If ADHD safeguard is enabled, start countdown buffer upon skipping note prompt instead of bypassing safeguard (#BUG-SAFEGUARD-BYPASS)
                if (currentUser?.intakeSafeguardEnabled == true) {
                    startIntakeSafeguard(entryId, target, null, null)
                } else {
                    executeTakeDose(entryId, LocalDateTime.now(), null, null)
                }
            },
            onDismiss = {
                notePromptEntryId = null
            }
        )
    }

    val noteEditEntry = remember(noteEditEntryId, todayEntries) {
        noteEditEntryId?.let { id -> todayEntries.find { it.scheduleEntry.entryId == id } }
    }
    if (noteEditEntry != null) {
        val target = noteEditEntry
        val medName = target.medicine?.medicationName ?: ""
        val entryId = target.scheduleEntry.entryId
        DoseNoteDialog(
            medicationName = medName,
            initialNote = com.example.dosezy.utils.DosageFormatUtils.extractUserNote(target.scheduleEntry.doseNotes),
            isEditing = true,
            onConfirm = { newNote ->
                noteEditEntryId = null
                scheduleViewModel.updateDoseNotes(entryId, newNote.takeIf { it.isNotBlank() })
            },
            onDismiss = {
                noteEditEntryId = null
            }
        )
    }

    val markAllConfirmEntries = remember(markAllConfirmEntryIds, todayEntries) {
        if (markAllConfirmEntryIds.isEmpty()) emptyList()
        else {
            val idSet = markAllConfirmEntryIds.toSet()
            todayEntries.filter { it.scheduleEntry.entryId in idSet }
        }
    }
    if (markAllConfirmSlotTime != null && markAllConfirmEntries.isNotEmpty()) {
        val slotTime = markAllConfirmSlotTime!!
        val slotEntries = markAllConfirmEntries
        val medNamesSummary = slotEntries.joinToString(", ") { it.medicine?.medicationName ?: "" }
        AlertDialog(
            onDismissRequest = {
                markAllConfirmSlotTime = null
                markAllConfirmEntryIds = emptyList()
            },
            tonalElevation = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.dialog_take_all_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.dialog_take_all_message, slotEntries.size, slotTime),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = medNamesSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val entryIds = slotEntries.map { it.scheduleEntry.entryId }
                        val medNames = slotEntries.mapNotNull { it.medicine?.medicationName }
                        val count = slotEntries.size
                        markAllConfirmSlotTime = null
                        markAllConfirmEntryIds = emptyList()

                        val user = currentUser
                        if (user?.allowCustomDoseTime == true) {
                            // Guard: Route batch take through custom dose time dialog when user configured allowCustomDoseTime (#BUG-COHORT-CUSTOM-TIME)
                            markAllRecordTimeSlotTime = slotTime
                            markAllRecordTimeEntryIds = entryIds
                        } else if (user?.allowDoseNotes == true && user.promptDoseNotes) {
                            // Guard: Route batch take through dose note dialog when user configured promptDoseNotes (#BUG-COHORT-DOSE-NOTES)
                            markAllNotePromptSlotTime = slotTime
                            markAllNotePromptEntryIds = entryIds
                        } else if (user?.intakeSafeguardEnabled == true) {
                            val compositeMedName = if (medNames.size > 1) {
                                medNames.joinToString(", ")
                            } else {
                                medNames.firstOrNull() ?: "Medicine"
                            }
                            // Guard: Dispatch batch startCountdown off Main thread so AlarmManager/Room IPC never stalls UI (#BUG-SAFEGUARD-COHORT-NAMES)
                            val appCtx = context.applicationContext
                            val countdownSec = user.intakeCountdownSeconds
                            val targetUserId = user.userId
                            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                IntakeSafeguardManager.startCountdown(
                                    context = appCtx,
                                    entryId = entryIds.first(),
                                    entryIds = entryIds,
                                    medicineName = compositeMedName,
                                    medicineNames = medNames,
                                    scheduledTime = slotTime,
                                    durationSeconds = countdownSec,
                                    userId = targetUserId
                                )
                            }
                        } else {
                            val now = LocalDateTime.now()
                            val lateAfter = user?.lateAfterMinutes ?: 180
                            scheduleViewModel.markCohortAsTaken(entryIds, now.toString(), lateAfter)
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(
                                    message = context.getString(R.string.take_all_success_toast, count),
                                    duration = SnackbarDuration.Short
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(stringResource(R.string.take_all))
                }
            },
            dismissButton = {
                com.example.dosezy.ui.components.DialogCancelButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = {
                        markAllConfirmSlotTime = null
                        markAllConfirmEntryIds = emptyList()
                    }
                )
            }
        )
    }

    val markAllRecordTimeEntries = remember(markAllRecordTimeEntryIds, todayEntries) {
        if (markAllRecordTimeEntryIds.isEmpty()) emptyList()
        else {
            val idSet = markAllRecordTimeEntryIds.toSet()
            todayEntries.filter { it.scheduleEntry.entryId in idSet }
        }
    }
    if (markAllRecordTimeSlotTime != null && markAllRecordTimeEntries.isNotEmpty()) {
        val slotTime = markAllRecordTimeSlotTime!!
        val slotEntries = markAllRecordTimeEntries
        val entryIds = slotEntries.map { it.scheduleEntry.entryId }
        val medNames = slotEntries.mapNotNull { it.medicine?.medicationName }
        val compositeMedName = if (medNames.size > 1) medNames.joinToString(", ") else (medNames.firstOrNull() ?: "")
        val firstEntry = slotEntries.first().scheduleEntry
        val count = slotEntries.size

        RecordDoseTimeDialog(
            entry = firstEntry,
            medicineName = compositeMedName,
            timeFormat = timeFormat,
            allowDoseNotes = currentUser?.allowDoseNotes == true,
            onDismiss = {
                markAllRecordTimeSlotTime = null
                markAllRecordTimeEntryIds = emptyList()
            },
            onConfirm = { resolvedDateTime, note ->
                markAllRecordTimeSlotTime = null
                markAllRecordTimeEntryIds = emptyList()
                val trimmedNote = note?.takeIf { it.isNotBlank() }
                val isRecent = !resolvedDateTime.isBefore(LocalDateTime.now().minusMinutes(5))
                if (currentUser?.intakeSafeguardEnabled == true && isRecent) {
                    val appCtx = context.applicationContext
                    val countdownSec = currentUser?.intakeCountdownSeconds ?: 120
                    val targetUserId = currentUser?.userId
                    val serializedCustomTakenAt = resolvedDateTime.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        IntakeSafeguardManager.startCountdown(
                            context = appCtx,
                            entryId = entryIds.first(),
                            entryIds = entryIds,
                            medicineName = compositeMedName,
                            medicineNames = medNames,
                            scheduledTime = slotTime,
                            durationSeconds = countdownSec,
                            userId = targetUserId,
                            notes = trimmedNote,
                            customTakenAt = serializedCustomTakenAt
                        )
                    }
                } else {
                    val lateAfter = currentUser?.lateAfterMinutes ?: 180
                    scheduleViewModel.markCohortAsTaken(entryIds, resolvedDateTime.toString(), lateAfter, notes = trimmedNote)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.take_all_success_toast, count),
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            }
        )
    }

    val markAllNotePromptEntries = remember(markAllNotePromptEntryIds, todayEntries) {
        if (markAllNotePromptEntryIds.isEmpty()) emptyList()
        else {
            val idSet = markAllNotePromptEntryIds.toSet()
            todayEntries.filter { it.scheduleEntry.entryId in idSet }
        }
    }
    if (markAllNotePromptSlotTime != null && markAllNotePromptEntries.isNotEmpty()) {
        val slotTime = markAllNotePromptSlotTime!!
        val slotEntries = markAllNotePromptEntries
        val entryIds = slotEntries.map { it.scheduleEntry.entryId }
        val medNames = slotEntries.mapNotNull { it.medicine?.medicationName }
        val compositeMedName = if (medNames.size > 1) medNames.joinToString(", ") else (medNames.firstOrNull() ?: "")
        val count = slotEntries.size

        DoseNoteDialog(
            medicationName = compositeMedName,
            isEditing = false,
            onConfirm = { note ->
                markAllNotePromptSlotTime = null
                markAllNotePromptEntryIds = emptyList()
                val trimmedNote = note.takeIf { it.isNotBlank() }
                if (currentUser?.intakeSafeguardEnabled == true) {
                    val appCtx = context.applicationContext
                    val countdownSec = currentUser?.intakeCountdownSeconds ?: 120
                    val targetUserId = currentUser?.userId
                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        IntakeSafeguardManager.startCountdown(
                            context = appCtx,
                            entryId = entryIds.first(),
                            entryIds = entryIds,
                            medicineName = compositeMedName,
                            medicineNames = medNames,
                            scheduledTime = slotTime,
                            durationSeconds = countdownSec,
                            userId = targetUserId,
                            notes = trimmedNote
                        )
                    }
                } else {
                    val lateAfter = currentUser?.lateAfterMinutes ?: 180
                    scheduleViewModel.markCohortAsTaken(entryIds, LocalDateTime.now().toString(), lateAfter, notes = trimmedNote)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.take_all_success_toast, count),
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            },
            onSkip = {
                markAllNotePromptSlotTime = null
                markAllNotePromptEntryIds = emptyList()
                if (currentUser?.intakeSafeguardEnabled == true) {
                    val appCtx = context.applicationContext
                    val countdownSec = currentUser?.intakeCountdownSeconds ?: 120
                    val targetUserId = currentUser?.userId
                    coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        IntakeSafeguardManager.startCountdown(
                            context = appCtx,
                            entryId = entryIds.first(),
                            entryIds = entryIds,
                            medicineName = compositeMedName,
                            medicineNames = medNames,
                            scheduledTime = slotTime,
                            durationSeconds = countdownSec,
                            userId = targetUserId,
                            notes = null
                        )
                    }
                } else {
                    val lateAfter = currentUser?.lateAfterMinutes ?: 180
                    scheduleViewModel.markCohortAsTaken(entryIds, LocalDateTime.now().toString(), lateAfter, notes = null)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(
                            message = context.getString(R.string.take_all_success_toast, count),
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            },
            onDismiss = {
                markAllNotePromptSlotTime = null
                markAllNotePromptEntryIds = emptyList()
            }
        )
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Preview(showBackground = true)
@Composable
fun HomeScreenPreview() {
    DosezyTheme {
        HomeScreen(navController = rememberNavController())
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@Preview(showBackground = true, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
fun HomeScreenDarkPreview() {
    DosezyTheme {
        HomeScreen(navController = rememberNavController())
    }
}