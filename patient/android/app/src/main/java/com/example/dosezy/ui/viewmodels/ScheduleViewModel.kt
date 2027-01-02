package com.example.dosezy.ui.viewmodels

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.utils.TimeCalculationUtils
import android.content.Context
import com.example.dosezy.domain.usecases.TakeCohortUseCase
import com.example.dosezy.domain.usecases.SkipCohortUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

@RequiresApi(Build.VERSION_CODES.O)
@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val scheduleRepository: ScheduleRepository,
    private val userRepository: UserRepository,
    @ApplicationContext private val context: Context,
    private val takeCohortUseCase: TakeCohortUseCase? = null,
    private val skipCohortUseCase: SkipCohortUseCase? = null
) : ViewModel() {

    companion object {
        private const val TAG = "ScheduleViewModel"
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private val _selectedDate = MutableStateFlow(LocalDate.now())
    @RequiresApi(Build.VERSION_CODES.O)
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    private val _scheduleEntries = MutableStateFlow<List<ScheduleEntry>>(emptyList())
    val scheduleEntries: StateFlow<List<ScheduleEntry>> = _scheduleEntries.asStateFlow()

    private val _scheduleWithMedicine = MutableStateFlow<List<ScheduleWithMedicine>>(emptyList())
    val scheduleWithMedicine: StateFlow<List<ScheduleWithMedicine>> = _scheduleWithMedicine.asStateFlow()

    private val _todayScheduleWithMedicine = MutableStateFlow<List<ScheduleWithMedicine>>(emptyList())
    val todayScheduleWithMedicine: StateFlow<List<ScheduleWithMedicine>> = _todayScheduleWithMedicine.asStateFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)
    private val _isRefreshing = MutableStateFlow(true)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _isTodayLoading = MutableStateFlow(true)
    val isTodayLoading: StateFlow<Boolean> = _isTodayLoading.asStateFlow()

    // Guard: Track the userId backing loadedTodayUserId and loadedScheduleUserId so profile switches never flash previous-profile doses (#10)
    private val _loadedTodayUserId = MutableStateFlow<String?>(null)
    val loadedTodayUserId: StateFlow<String?> = _loadedTodayUserId.asStateFlow()

    private val _loadedScheduleUserId = MutableStateFlow<String?>(null)
    val loadedScheduleUserId: StateFlow<String?> = _loadedScheduleUserId.asStateFlow()

    internal var ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO

    private var scheduleJob: kotlinx.coroutines.Job? = null
    private var rawScheduleJob: kotlinx.coroutines.Job? = null
    private var todayJob: kotlinx.coroutines.Job? = null
    // Guard: Deduplicate Room observers by userId and guard against in-flight double-tap submissions
    private var lastLoadedUserId: String? = null
    private val inFlightEntryIds = mutableSetOf<String>()

    init {
        loadCurrentUserAndSchedule()
    }

    private var currentObservedTodayDate: LocalDate? = null

    @RequiresApi(Build.VERSION_CODES.O)
    internal fun observeTodaySchedule(userId: String) {
        todayJob?.cancel()
        _isTodayLoading.value = true
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        currentObservedTodayDate = today
        todayJob = viewModelScope.launch {
            try {
                // Guard: Observe yesterday alongside today so active/recently-taken previous-day doses stay on Home until missed threshold expires (#175)
                scheduleRepository.getScheduleWithMedicineForDateRange(userId, yesterday, today).collect { entries ->
                    _todayScheduleWithMedicine.value = entries
                    _loadedTodayUserId.value = userId
                    _isTodayLoading.value = false
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error observing today schedule", e)
                _loadedTodayUserId.value = userId
                _isTodayLoading.value = false
            }
        }
    }

    // Guard: Reconnect today's schedule subscription when passing midnight so HomeScreen displays today's doses instead of remaining stuck on yesterday's query
    @RequiresApi(Build.VERSION_CODES.O)
    fun checkMidnightDateTransition() {
        val today = LocalDate.now()
        if (currentObservedTodayDate != null && currentObservedTodayDate != today) {
            val previousObserved = currentObservedTodayDate
            _currentUserId.value?.let { userId ->
                observeTodaySchedule(userId)
                if (_selectedDate.value == previousObserved) {
                    _selectedDate.value = today
                    loadScheduleForDate(userId, today)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun loadCurrentUserAndSchedule() {
        viewModelScope.launch {
            try {
                userRepository.getAllUsers().collect { users ->
                val currentUser = users.find { it.isCurrentUser }
                val newUserId = currentUser?.userId
                _currentUserId.value = newUserId

                if (newUserId != null) {
                    // Guard: Avoid restarting all Room flows on non-ID user preference edits, and clear stale previous-profile lists before subscribing to a switched profile
                    if (newUserId != lastLoadedUserId) {
                        val isSwitchFromExisting = lastLoadedUserId != null
                        lastLoadedUserId = newUserId
                        if (isSwitchFromExisting) {
                            todayJob?.cancel()
                            scheduleJob?.cancel()
                            rawScheduleJob?.cancel()
                            _loadedTodayUserId.value = null
                            _loadedScheduleUserId.value = null
                            _todayScheduleWithMedicine.value = emptyList()
                            _scheduleWithMedicine.value = emptyList()
                            _scheduleEntries.value = emptyList()
                            currentCalendarUserId = null
                        }
                        launch(kotlinx.coroutines.Dispatchers.IO) {
                            scheduleRepository.reconcileLegacyScheduleEntries(newUserId, context)
                        }
                        observeTodaySchedule(newUserId)
                        loadScheduleForDate(newUserId, _selectedDate.value)
                    }
                } else {
                    // Guard: Cancel observation jobs and flush cached StateFlow lists when no active user exists to prevent stale schedule data retention across profile lifecycles
                    lastLoadedUserId = null
                    todayJob?.cancel()
                    scheduleJob?.cancel()
                    rawScheduleJob?.cancel()
                    _loadedTodayUserId.value = null
                    _loadedScheduleUserId.value = null
                    _todayScheduleWithMedicine.value = emptyList()
                    _scheduleWithMedicine.value = emptyList()
                    _scheduleEntries.value = emptyList()
                    currentCalendarUserId = null
                    _isTodayLoading.value = false
                    _isRefreshing.value = false
                }
            }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error observing user schedule", e)
            }
        }
    }

    private var currentCalendarUserId: String? = null

    fun setSelectedDate(date: LocalDate) {
        if (_selectedDate.value == date && !_isRefreshing.value) return
        _selectedDate.value = date
        _scheduleWithMedicine.value = emptyList()
        _isRefreshing.value = true
        _currentUserId.value?.let { userId ->
            loadScheduleForDate(userId, date)
        }
    }

    fun loadScheduleForDate(userId: String, date: LocalDate) {
        scheduleJob?.cancel()
        _isRefreshing.value = true

        // Load month-wide indicators once per user or on updates, not on every date click
        if (currentCalendarUserId != userId || _scheduleEntries.value.isEmpty()) {
            currentCalendarUserId = userId
            rawScheduleJob?.cancel()
            rawScheduleJob = viewModelScope.launch {
                try {
                    scheduleRepository.getScheduleForUser(userId).collect { entries ->
                        Log.d(TAG, "Successfully loaded ${entries.size} user schedule entries for month-wide indicators")
                        _scheduleEntries.value = entries
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error loading user schedule", e)
                }
            }
        }

        scheduleJob = viewModelScope.launch {
            try {
                Log.d(TAG, "Loading schedule for user: $userId, date: $date")
                scheduleRepository.getScheduleWithMedicineForDate(userId, date).collect { scheduleWithMedicine ->
                    Log.d(TAG, "Successfully loaded ${scheduleWithMedicine.size} schedule entries with medicine")
                    _scheduleWithMedicine.value = scheduleWithMedicine
                    _loadedScheduleUserId.value = userId
                    _isRefreshing.value = false
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error loading schedule with medicine", e)
                _loadedScheduleUserId.value = userId
                _isRefreshing.value = false
            }
        }
    }

    fun refreshAfterMedicineAdded() {
        currentCalendarUserId = null
        _currentUserId.value?.let { userId ->
            observeTodaySchedule(userId)
            loadScheduleForDate(userId, _selectedDate.value)
        }
    }

    fun markAsTaken(entryId: String, takenAt: String, notes: String? = null, dosageOverride: Double? = null) {
        if (!inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                // Guard: Run SQLite pre-lookup and mutation off Main thread to avoid main-thread stalls (#6)
                kotlinx.coroutines.withContext(ioDispatcher) {
                    val entry = scheduleRepository.getScheduleEntryById(entryId)
                    val userId = entry?.userId ?: _currentUserId.value
                    val user = userId?.let { userRepository.getUserByIdSync(it) } ?: userRepository.getAllUsersList().find { it.isCurrentUser }
                    val lateAfter = user?.lateAfterMinutes ?: 180
                    val parsedTakenAt = try { LocalDateTime.parse(takenAt) } catch (_: Exception) { LocalDateTime.now() }
                    // Guard: Evaluate isTakenLate so overdue doses past considerLateAfter threshold record TAKEN_LATE (#BUG-VM-LATE-STATUS)
                    val status = if (entry != null && TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, parsedTakenAt, lateAfter)) {
                        "TAKEN_LATE"
                    } else {
                        "TAKEN_ON_TIME"
                    }
                    val validOverride = dosageOverride?.takeIf { it.isFinite() && it > 0.0 }
                    if (validOverride != null) {
                        scheduleRepository.recordDoseTakenWithOverride(entryId, status, takenAt, context, notes, dosageOverride = validOverride)
                    } else {
                        scheduleRepository.recordDoseTaken(entryId, status, takenAt, context, notes)
                    }
                }
                currentCalendarUserId = null
                // Refresh the schedule after updating status
                _currentUserId.value?.let { activeUserId ->
                    loadScheduleForDate(activeUserId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error marking dose as taken", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    fun markAsLate(entryId: String, takenAt: String, notes: String? = null, dosageOverride: Double? = null) {
        if (!inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                val validOverride = dosageOverride?.takeIf { it.isFinite() && it > 0.0 }
                if (validOverride != null) {
                    scheduleRepository.recordDoseTakenWithOverride(entryId, "TAKEN_LATE", takenAt, context, notes, dosageOverride = validOverride)
                } else {
                    scheduleRepository.recordDoseTaken(entryId, "TAKEN_LATE", takenAt, context, notes)
                }
                currentCalendarUserId = null
                // Refresh the schedule after updating status
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error marking dose as late", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    fun markCohortAsTaken(
        entryIds: List<String>,
        takenAt: String,
        lateAfter: Int = 180,
        notes: String? = null
    ) {
        val pendingIds = entryIds.filter { inFlightEntryIds.add(it) }
        if (pendingIds.isEmpty()) return
        viewModelScope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (takeCohortUseCase != null) {
                        val now = try { LocalDateTime.parse(takenAt) } catch (_: Exception) { LocalDateTime.now() }
                        // Guard: Pass notes to takeCohortUseCase to persist clinical dose notes for cohort intakes (#BUG-COHORT-DOSE-NOTES)
                        takeCohortUseCase.invoke(pendingIds, now, notes = notes)
                    } else {
                        val now = try { LocalDateTime.parse(takenAt) } catch (_: Exception) { LocalDateTime.now() }
                        pendingIds.forEach { entryId ->
                            val entry = scheduleRepository.getScheduleEntryById(entryId)
                            val status = if (entry != null && TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, now, lateAfter)) {
                                "TAKEN_LATE"
                            } else {
                                "TAKEN_ON_TIME"
                            }
                            // Guard: Record each cohort dose taken with notes and defer slot notification sync to avoid intermediate notification churn (#102, #BUG-COHORT-DOSE-NOTES, #BUG-COHORT-VM-CHURN)
                            scheduleRepository.recordDoseTaken(entryId, status, takenAt, context, notes, syncSlotNotification = false)
                        }
                        // Guard: Reconcile slot notifications and alarms once per distinct time slot after all cohort entries are recorded (#BUG-COHORT-VM-CHURN)
                        val entries = pendingIds.mapNotNull { scheduleRepository.getScheduleEntryById(it) }
                        val distinctSlots = entries.distinctBy { Pair(it.userId, it.scheduledDateTime.withSecond(0).withNano(0)) }
                        if (distinctSlots.isNotEmpty()) {
                            distinctSlots.forEach { slotEntry ->
                                scheduleRepository.syncSlotNotificationAndAlarms(slotEntry.entryId, slotEntry, context)
                            }
                        }
                    }
                }
                currentCalendarUserId = null
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error marking cohort as taken", e)
            } finally {
                inFlightEntryIds.removeAll(pendingIds.toSet())
            }
        }
    }

    fun updateDoseNotes(entryId: String, notes: String?) {
        viewModelScope.launch {
            try {
                scheduleRepository.updateDoseNotes(entryId, notes)
                currentCalendarUserId = null
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error updating dose notes", e)
            }
        }
    }

    fun undoDoseTaken(entryId: String) {
        if (!inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                scheduleRepository.undoDoseTaken(entryId, context)
                currentCalendarUserId = null
                // Refresh the schedule after reverting status
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error undoing dose taken", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    fun markAsMissed(entryId: String) {
        if (!inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                // Guard: Use recordDoseMissed to dismiss notification, disarm snooze/nagging alarms, and update app widgets
                scheduleRepository.recordDoseMissed(entryId, context)
                currentCalendarUserId = null
                // Refresh the schedule after updating status
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error marking dose as missed", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun markAsSkipped(entryId: String, reason: String) {
        if (!inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                if (skipCohortUseCase != null) {
                    skipCohortUseCase.invoke(listOf(entryId), reason)
                } else {
                    scheduleRepository.recordDoseSkipped(entryId, reason, context)
                }
                currentCalendarUserId = null
                // Refresh the schedule after updating status
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error marking dose as skipped", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun autoMarkMissedMedications(userId: String, missedAfterMinutes: Int) {
        // Guard: Re-evaluate today's schedule subscription if crossing midnight before checking missed status
        checkMidnightDateTransition()
        viewModelScope.launch {
            val currentTime = LocalDateTime.now()
            val cutoffTime = currentTime.minusMinutes(TimeCalculationUtils.normalizeMinutes(missedAfterMinutes))
            try {
                // Query only pending entries off Main thread (#6)
                val overdueEntries = kotlinx.coroutines.withContext(ioDispatcher) {
                    scheduleRepository.getPendingEntriesBefore(userId, cutoffTime)
                }
                // Guard: Never auto-mark entries actively held in an ADHD intake safeguard countdown as MISSED (#BUG-SAFEGUARD-AUTOMISS)
                val safeguardProtectedIds = kotlinx.coroutines.withContext(ioDispatcher) {
                    com.example.dosezy.notifications.IntakeSafeguardManager.getProtectedEntryIds(context)
                }

                var hasUpdated = false
                overdueEntries.forEach { entry ->
                    if (entry.entryId in safeguardProtectedIds) return@forEach
                    // Guard: Skip entries currently being mutated by Take/Late/Skip/Undo to prevent overwriting in-flight transitions
                    if (!inFlightEntryIds.add(entry.entryId)) return@forEach
                    try {
                        val isMissed = TimeCalculationUtils.isMissed(
                            entry.scheduledDateTime,
                            currentTime,
                            missedAfterMinutes
                        )
                        if (isMissed) {
                            // Guard: Use recordDoseMissed to clear notification shade and disarm Doze wakeups via AlarmManager
                            scheduleRepository.recordDoseMissed(entry.entryId, context)
                            hasUpdated = true
                        }
                    } finally {
                        inFlightEntryIds.remove(entry.entryId)
                    }
                }

                // Refresh the current view only if any entry was marked missed
                if (hasUpdated) {
                    // Guard: Refresh schedule if active user matches or if current user ID is pending initial load
                    if (_currentUserId.value == null || _currentUserId.value == userId) {
                        loadScheduleForDate(userId, _selectedDate.value)
                    }
                    try {
                        com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                    } catch (_: Exception) {}
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error auto-marking missed medications", e)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun logAsNeededDose(
        medicine: com.example.dosezy.data.model.Medicine,
        takenAt: LocalDateTime = LocalDateTime.now(),
        notes: String? = null,
        dosageOverride: Double? = null
    ) {
        // Guard: Deduplicate rapid double-taps on PRN confirmation using medicine-scoped in-flight lock
        val prnKey = "PRN_${medicine.medicineId}"
        if (!inFlightEntryIds.add(prnKey)) return
        viewModelScope.launch {
            try {
                // Guard: Clamp retrospective PRN intake to current time so accidental clock skew never records a future PRN dose (#199)
                val now = LocalDateTime.now()
                val effectiveTime = if (takenAt.isAfter(now)) now else takenAt
                // Guard: Invalidate cached calendar user ID so month-wide calendar indicators re-query and reflect logged PRN doses
                currentCalendarUserId = null
                _currentUserId.value?.let { userId ->
                    // Guard: Reject cross-profile PRN logging if medicine belongs to a different user after profile switch
                    if (medicine.userId.isNotBlank() && medicine.userId != userId) return@launch
                    val cleanNote = notes?.trim()?.takeIf { it.isNotBlank() }
                    val validOverride = dosageOverride?.takeIf { it.isFinite() && it > 0.0 }
                    if (cleanNote == null && validOverride == null) {
                        scheduleRepository.logAsNeededDose(medicine, userId, effectiveTime, context)
                    } else {
                        scheduleRepository.logAsNeededDose(
                            medicine = medicine,
                            userId = userId,
                            dateTime = effectiveTime,
                            context = context,
                            notes = cleanNote,
                            dosageOverride = validOverride
                        )
                    }
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error logging as-needed dose", e)
            } finally {
                inFlightEntryIds.remove(prnKey)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun updatePrnDoseDateTime(entryId: String, newDateTime: LocalDateTime) {
        if (!entryId.startsWith("PRN_") || !inFlightEntryIds.add(entryId)) return
        viewModelScope.launch {
            try {
                val now = LocalDateTime.now()
                val effectiveTime = if (newDateTime.isAfter(now)) now else newDateTime
                currentCalendarUserId = null
                scheduleRepository.updatePrnDoseDateTime(entryId, effectiveTime, context)
                _currentUserId.value?.let { userId ->
                    loadScheduleForDate(userId, _selectedDate.value)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error updating PRN intake time", e)
            } finally {
                inFlightEntryIds.remove(entryId)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun getAdherenceStreak(): Int {
        val userId = _currentUserId.value ?: return 0
        return scheduleRepository.calculateAdherenceStreak(userId)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun getFormattedDate(locale: java.util.Locale = java.util.Locale.getDefault()): String {
        return selectedDate.value.format(
            java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(locale)
        )
    }

    // --- Home Slot Rollup & Session Scroll Retention (#203) ---
    private val _sessionCollapsedSlotsByUser = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val sessionCollapsedSlotsByUser: StateFlow<Map<String, Set<String>>> = _sessionCollapsedSlotsByUser.asStateFlow()

    private val sessionRestoredRollupUsers = mutableSetOf<String>()
    private val sessionUntakenCountsByUser = mutableMapOf<String, Map<String, Int>>()
    private val sessionInitialHomeAnchorDoneUsers = mutableSetOf<String>()

    @RequiresApi(Build.VERSION_CODES.O)
    fun syncHomeRollupSlots(
        userId: String,
        groups: List<com.example.dosezy.ui.screens.home.HomeScheduleSlotGroup>,
        today: LocalDate
    ) {
        val currentMap = _sessionCollapsedSlotsByUser.value
        val nextSet = if (userId !in sessionRestoredRollupUsers) {
            // Guard: On first settled Home load per session/profile, restore persisted collapses and force untaken groups open (#203)
            val persisted = com.example.dosezy.data.repository.HomeRollupPreferences.getCollapsedSlots(context, userId, today)
            val resolved = com.example.dosezy.data.repository.HomeRollupPreferences.resolveInitialCollapsedSlotsOnRestore(persisted, groups)
            sessionRestoredRollupUsers.add(userId)
            com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(context, userId, resolved, today)
            resolved
        } else {
            // Guard: Auto-expand collapsed groups when new untaken doses enter them via add/edit/undo while preserving manual collapses (#203)
            val existing = currentMap[userId].orEmpty()
            val prevCounts = sessionUntakenCountsByUser[userId].orEmpty()
            val reconciled = com.example.dosezy.data.repository.HomeRollupPreferences.reconcileCollapsedSlotsOnDoseMutation(
                currentCollapsed = existing,
                previousUntakenCounts = prevCounts,
                groups = groups
            )
            if (reconciled != existing) {
                com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(context, userId, reconciled, today)
            }
            reconciled
        }
        sessionUntakenCountsByUser[userId] = com.example.dosezy.data.repository.HomeRollupPreferences.countUntakenDosesBySlot(groups)
        if (currentMap[userId] != nextSet) {
            _sessionCollapsedSlotsByUser.value = currentMap + (userId to nextSet)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun toggleHomeSlotCollapse(userId: String, canonicalSlotKey: String, today: LocalDate) {
        val currentSet = _sessionCollapsedSlotsByUser.value[userId].orEmpty()
        val updated = if (canonicalSlotKey in currentSet) {
            currentSet - canonicalSlotKey
        } else {
            currentSet + canonicalSlotKey
        }
        _sessionCollapsedSlotsByUser.value = _sessionCollapsedSlotsByUser.value + (userId to updated)
        com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(context, userId, updated, today)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun setHomeAllSlotsCollapsed(
        userId: String,
        groups: List<com.example.dosezy.ui.screens.home.HomeScheduleSlotGroup>,
        collapsed: Boolean,
        today: LocalDate
    ) {
        val updated = if (collapsed) groups.map { it.canonicalKey }.toSet() else emptySet()
        _sessionCollapsedSlotsByUser.value = _sessionCollapsedSlotsByUser.value + (userId to updated)
        com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(context, userId, updated, today)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun expandHomeSlot(userId: String, canonicalSlotKey: String, today: LocalDate) {
        val currentSet = _sessionCollapsedSlotsByUser.value[userId].orEmpty()
        if (canonicalSlotKey in currentSet) {
            val updated = currentSet - canonicalSlotKey
            _sessionCollapsedSlotsByUser.value = _sessionCollapsedSlotsByUser.value + (userId to updated)
            com.example.dosezy.data.repository.HomeRollupPreferences.setCollapsedSlots(context, userId, updated, today)
        }
    }

    fun hasAppliedInitialHomeAnchor(userId: String): Boolean = userId in sessionInitialHomeAnchorDoneUsers

    fun markInitialHomeAnchorApplied(userId: String) {
        sessionInitialHomeAnchorDoneUsers.add(userId)
    }
}