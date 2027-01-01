/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.AlarmSound
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.notifications.AlarmAudioPlayer
import com.example.dosezy.notifications.AlarmScheduler
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.domain.usecases.TakeCohortUseCase
import com.example.dosezy.domain.usecases.SnoozeCohortUseCase
import com.example.dosezy.domain.usecases.SkipCohortUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class AlarmUiState(
    val isLoaded: Boolean = false,
    val medicinesList: List<Pair<ScheduleEntry, Medicine>> = emptyList(),
    val user: User? = null
)

@HiltViewModel
class AlarmViewModel @Inject constructor(
    private val database: DosezyDatabase,
    private val scheduleRepository: ScheduleRepository,
    @ApplicationContext private val context: Context,
    private val takeCohortUseCase: TakeCohortUseCase,
    private val snoozeCohortUseCase: SnoozeCohortUseCase,
    private val skipCohortUseCase: SkipCohortUseCase
) : ViewModel() {

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    constructor(
        database: DosezyDatabase,
        scheduleRepository: ScheduleRepository,
        context: Context,
        ioDispatcher: CoroutineDispatcher
    ) : this(
        database = database,
        scheduleRepository = scheduleRepository,
        context = context,
        takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context),
        snoozeCohortUseCase = SnoozeCohortUseCase(database, context),
        skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
    ) {
        this.ioDispatcher = ioDispatcher
        takeCohortUseCase.ioDispatcher = ioDispatcher
        skipCohortUseCase.ioDispatcher = ioDispatcher
    }

    constructor(
        database: DosezyDatabase,
        scheduleRepository: ScheduleRepository,
        context: Context
    ) : this(
        database = database,
        scheduleRepository = scheduleRepository,
        context = context,
        takeCohortUseCase = TakeCohortUseCase(database, scheduleRepository, context),
        snoozeCohortUseCase = SnoozeCohortUseCase(database, context),
        skipCohortUseCase = SkipCohortUseCase(scheduleRepository, context)
    )

    private val _uiState = MutableStateFlow(AlarmUiState())
    val uiState: StateFlow<AlarmUiState> = _uiState.asStateFlow()

    private var loadCohortJob: Job? = null
    private var playbackJob: Job? = null

    fun cancelPendingPlayback() {
        playbackJob?.cancel()
        playbackJob = null
    }

    // Guard: Synchronously reset user/loading state and cancel prior load/playback jobs on cross-profile onNewIntent to prevent PHI race
    fun resetForIncomingUser() {
        loadCohortJob?.cancel()
        loadCohortJob = null
        cancelPendingPlayback()
        _uiState.value = AlarmUiState(isLoaded = false, medicinesList = emptyList(), user = null)
    }

    fun loadCohort(entryIds: List<String>) {
        loadCohortJob?.cancel()
        loadCohortJob = viewModelScope.launch(ioDispatcher) {
            val list = mutableListOf<Pair<ScheduleEntry, Medicine>>()
            var targetUser: User? = null
            val foundIds = mutableSetOf<String>()
            var fallbackFirstEntry: ScheduleEntry? = null
            for (id in entryIds) {
                val entry = database.scheduleDao().getScheduleEntryById(id)
                if (fallbackFirstEntry == null && entry != null) {
                    fallbackFirstEntry = entry
                }
                // Guard: Accept both PENDING and MISSED non-archived entries so archived medicines never re-appear in alarm popup
                if (entry != null && (entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING || entry.status == com.example.dosezy.data.model.MedicationStatus.MISSED)) {
                    val med = database.medicineDao().getMedicineByIdDirect(entry.medicineId)
                    if (med != null && !med.isArchived) {
                        list.add(Pair(entry, med))
                        foundIds.add(entry.entryId)
                        if (targetUser == null) {
                            targetUser = database.userDao().getUserByIdDirect(entry.userId)
                        }
                    }
                }
            }
            // Guard: Resolve profile owner from fallbackFirstEntry before falling back to active currentUser (#BUG-ALARM-ISOLATE)
            if (targetUser == null && fallbackFirstEntry != null) {
                targetUser = database.userDao().getUserByIdDirect(fallbackFirstEntry.userId)
            }
            // Guard: Filter cohort list strictly to targetUser to isolate UI cards and prevent multi-profile cross-contamination (#BUG-MULTIUSER-ALARM-MERGE)
            val primaryUser = targetUser
            val filteredList = if (primaryUser != null) {
                list.filter { it.first.userId == primaryUser.userId }.toMutableList()
            } else {
                list
            }

            // Guard: Reconcile all pending/missed sibling schedule entries in the same time slot to ensure 4+ medication cohorts are fully loaded (#115)
            val firstEntry = filteredList.firstOrNull()?.first ?: fallbackFirstEntry
            if (firstEntry != null) {
                val slotMillis = firstEntry.scheduledDateTime.withSecond(0).withNano(0)
                    .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                val slotEntries = database.scheduleDao().getScheduleForDateRangeDirect(
                    firstEntry.userId,
                    slotMillis,
                    slotMillis + 59999L
                ).filter {
                    (it.status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                        it.status == com.example.dosezy.data.model.MedicationStatus.MISSED) &&
                    !it.entryId.startsWith("PRN_")
                }
                for (sibling in slotEntries) {
                    if (sibling.entryId !in foundIds && sibling.userId == firstEntry.userId) {
                        val med = database.medicineDao().getMedicineByIdDirect(sibling.medicineId)
                        // Guard: Exclude archived sibling medicines from alarm cohort reconciliation (#BUG-ARCHIVED-COHORT)
                        if (med != null && !med.isArchived) {
                            filteredList.add(Pair(sibling, med))
                            foundIds.add(sibling.entryId)
                        }
                    }
                }
            }
            if (targetUser == null) {
                val users = database.userDao().getAllUsersDirect()
                targetUser = users.find { it.isCurrentUser } ?: users.firstOrNull()
            }
            if (!isActive) return@launch
            _uiState.value = AlarmUiState(
                isLoaded = true,
                medicinesList = filteredList,
                user = primaryUser ?: targetUser
            )
        }
    }

    fun startPlaybackIfNeeded(entryId: String) {
        if (AlarmAudioPlayer.isPlaying()) return
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch(ioDispatcher) {
            var targetSound: AlarmSound = AlarmSound.SYSTEM_DEFAULT
            var customSoundPath: String? = null
            var autoSilenceSeconds: Int? = null
            try {
                if (entryId.isNotEmpty()) {
                    val entry = database.scheduleDao().getScheduleEntryById(entryId)
                    if (entry != null) {
                        val u = database.userDao().getUserByIdDirect(entry.userId)
                        if (u != null) {
                            targetSound = u.alarmSound
                            customSoundPath = u.customAlarmSoundPath
                            autoSilenceSeconds = u.alarmDurationSeconds
                        }
                    }
                }
                if (autoSilenceSeconds == null) {
                    val users = database.userDao().getAllUsersDirect()
                    val currentUser = users.find { it.isCurrentUser } ?: users.firstOrNull()
                    if (currentUser != null) {
                        if (targetSound == AlarmSound.SYSTEM_DEFAULT && customSoundPath == null) {
                            targetSound = currentUser.alarmSound
                            customSoundPath = currentUser.customAlarmSoundPath
                        }
                        autoSilenceSeconds = currentUser.alarmDurationSeconds
                    }
                }
            } catch (_: Exception) {}

            // Guard: Do not start playback if stopAlarm() or a newer profile cancelled this pending lookup
            if (!isActive) return@launch
            AlarmAudioPlayer.play(
                context = context,
                sound = targetSound,
                customPath = customSoundPath,
                autoSilenceSeconds = autoSilenceSeconds ?: 0
            )
        }
    }

    // Guard: Resolve loaded user from Room before routing Take action so premature taps before loadCohort finishes cannot bypass IntakeSafeguardManager
    // Guard: onComplete receives true when an ADHD intake countdown was started (alarm screen should switch to countdown view) and false when intake was recorded directly
    fun confirmTakeWithSafeguardOrComplete(
        entryIds: List<String>,
        fallbackMedName: String,
        scheduledTime: String,
        onComplete: (countdownStarted: Boolean) -> Unit
    ) {
        viewModelScope.launch(ioDispatcher) {
            val state = _uiState.value
            val resolvedUser = state.user ?: run {
                val firstEntry = entryIds.firstNotNullOfOrNull { database.scheduleDao().getScheduleEntryById(it) }
                if (firstEntry != null) {
                    database.userDao().getUserByIdDirect(firstEntry.userId)
                } else {
                    val users = database.userDao().getAllUsersDirect()
                    users.find { it.isCurrentUser } ?: users.firstOrNull()
                }
            }
            val targetUserId = resolvedUser?.userId
            val userEntryIds = if (targetUserId != null) {
                entryIds.filter { id -> database.scheduleDao().getScheduleEntryById(id)?.userId == targetUserId }
            } else entryIds
            val allTargetIds = (userEntryIds + state.medicinesList.map { it.first.entryId })
                .filter { it.isNotEmpty() }.distinct()

            // Guard: Swiping Take on a safeguard re-alert restarts the countdown instead of recording intake, so intake is only ever recorded by explicit confirmation
            val countdownStarted = resolvedUser != null && resolvedUser.intakeSafeguardEnabled
            if (resolvedUser != null && resolvedUser.intakeSafeguardEnabled) {
                val distinctMedNames = state.medicinesList.map { it.second.medicationName }.ifEmpty {
                    allTargetIds.mapNotNull { id ->
                        val e = database.scheduleDao().getScheduleEntryById(id)
                        e?.let { database.medicineDao().getMedicineByIdDirect(it.medicineId)?.medicationName }
                    }.ifEmpty { listOf(fallbackMedName) }
                }.distinct()
                val compositeMedName = if (distinctMedNames.size > 1) distinctMedNames.joinToString(", ") else (distinctMedNames.firstOrNull() ?: fallbackMedName)
                com.example.dosezy.notifications.IntakeSafeguardManager.startCountdown(
                    context = context.applicationContext,
                    entryId = allTargetIds.firstOrNull() ?: "",
                    entryIds = allTargetIds,
                    medicineName = compositeMedName,
                    medicineNames = distinctMedNames,
                    scheduledTime = scheduledTime,
                    durationSeconds = resolvedUser.intakeCountdownSeconds,
                    userId = resolvedUser.userId
                )
            } else {
                withContext(NonCancellable) {
                    takeCohortUseCase(allTargetIds, user = resolvedUser)
                }
            }
            withContext(Dispatchers.Main) {
                onComplete(countdownStarted)
            }
        }
    }

    // Guard: Confirm the active ADHD intake countdown from the alarm countdown screen inside NonCancellable so finishing the activity cannot abort Room persistence
    fun confirmCountdownIntake(onComplete: (confirmed: Boolean) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val confirmed = withContext(NonCancellable) {
                try {
                    com.example.dosezy.notifications.IntakeSafeguardManager.confirmIntake(context.applicationContext, database, ioDispatcher)
                } catch (_: Exception) {
                    false
                }
            }
            withContext(Dispatchers.Main) {
                onComplete(confirmed)
            }
        }
    }

    // Guard: Extend countdown off the main thread since shade notification refresh performs a bounded Room lookup
    fun extendCountdown(additionalSeconds: Int = 60) {
        viewModelScope.launch(ioDispatcher) {
            com.example.dosezy.notifications.IntakeSafeguardManager.extendCountdown(context.applicationContext, additionalSeconds)
        }
    }

    // Guard: Resolve whether any cohort entry is still PENDING/MISSED after a countdown ends outside the alarm screen (confirmed from shade/Home, or expired)
    fun checkCohortStillPending(entryIds: List<String>, onResult: (stillPending: Boolean) -> Unit) {
        viewModelScope.launch(ioDispatcher) {
            val stillPending = try {
                entryIds.filter { it.isNotEmpty() }.distinct().any { id ->
                    val status = database.scheduleDao().getScheduleEntryById(id)?.status
                    status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                        status == com.example.dosezy.data.model.MedicationStatus.MISSED
                }
            } catch (_: Exception) {
                false
            }
            withContext(Dispatchers.Main) {
                onResult(stillPending)
            }
        }
    }

    fun takeCohort(
        entryIds: List<String>,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch(ioDispatcher) {
            val medicinesList = _uiState.value.medicinesList
            val user = _uiState.value.user
            val targetUserId = user?.userId
            val userEntryIds = if (targetUserId != null) {
                entryIds.filter { id -> database.scheduleDao().getScheduleEntryById(id)?.userId == targetUserId }
            } else entryIds
            // Guard: Merge explicit entryIds and loaded UI state list strictly for active user (#115, #BUG-ALARM-ISOLATE)
            val allIds = (userEntryIds + medicinesList.map { it.first.entryId }).filter { it.isNotEmpty() }.distinct()
            withContext(NonCancellable) {
                takeCohortUseCase(allIds, user = user)
            }
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }

    fun snoozeCohort(
        entryIds: List<String>,
        snoozeMinutes: Int,
        initialMedicineName: String,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch(ioDispatcher) {
            val medicinesList = _uiState.value.medicinesList
            val user = _uiState.value.user
            val targetUserId = user?.userId
            val userEntryIds = if (targetUserId != null) {
                entryIds.filter { id -> database.scheduleDao().getScheduleEntryById(id)?.userId == targetUserId }
            } else entryIds
            // Guard: Scope snooze cohort strictly to active user (#BUG-ALARM-ISOLATE)
            val allIds = (userEntryIds + medicinesList.map { it.first.entryId }).filter { it.isNotEmpty() }.distinct()
            val names = if (medicinesList.isNotEmpty()) {
                medicinesList.map { it.second.medicationName }
            } else {
                listOf(initialMedicineName)
            }
            withContext(NonCancellable) {
                snoozeCohortUseCase(
                    entryIds = allIds,
                    explicitSnoozeMinutes = snoozeMinutes,
                    fallbackMedicineName = initialMedicineName,
                    medicineNames = names,
                    user = user
                )
            }
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }

    fun skipCohort(
        entryIds: List<String>,
        reason: String,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch(ioDispatcher) {
            val medicinesList = _uiState.value.medicinesList
            val user = _uiState.value.user
            val targetUserId = user?.userId
            val userEntryIds = if (targetUserId != null) {
                entryIds.filter { id -> database.scheduleDao().getScheduleEntryById(id)?.userId == targetUserId }
            } else entryIds
            // Guard: Scope skip cohort strictly to active user (#BUG-ALARM-ISOLATE)
            val allIds = (userEntryIds + medicinesList.map { it.first.entryId }).filter { it.isNotEmpty() }.distinct()
            withContext(NonCancellable) {
                skipCohortUseCase(allIds, reason)
            }
            withContext(Dispatchers.Main) {
                onComplete()
            }
        }
    }
}
