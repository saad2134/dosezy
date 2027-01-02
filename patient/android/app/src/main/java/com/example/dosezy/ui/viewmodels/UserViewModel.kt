package com.example.dosezy.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import com.example.dosezy.notifications.MedicineNotificationManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import android.content.Context
import com.example.dosezy.data.preferences.UserPreferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

@HiltViewModel
class UserViewModel @Inject constructor(
    private val userRepository: UserRepository,
    private val medicineRepository: MedicineRepository,
    private val scheduleRepository: ScheduleRepository,
    private val medicineNotificationManager: MedicineNotificationManager,
    @ApplicationContext private val appContext: Context? = null,
    private val userPreferencesDataStore: UserPreferencesDataStore? = null
) : ViewModel() {

    // Context resolution: uses injected ApplicationContext with fallback for testing
    private val context: Context
        get() = appContext ?: medicineRepository.context

    private val preferencesStore: UserPreferencesDataStore by lazy {
        userPreferencesDataStore ?: UserPreferencesDataStore(context)
    }

    val preferencesDataStore: UserPreferencesDataStore
        get() = preferencesStore

    private suspend fun syncAppTheme(themeName: String) {
        try {
            preferencesStore.setTheme(themeName)
        } catch (_: Exception) {
            // Guard: Fallback to SharedPreferences if DataStore is uninitialized or in mock context
            try {
                val prefs = context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                prefs.edit().putString("theme", themeName).apply()
            } catch (_: Exception) {}
        }
    }

    // debouncing to prevent rapid updates
    private val _users = MutableStateFlow<List<User>>(emptyList())
    val users: StateFlow<List<User>> = _users.asStateFlow()

    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // Guard: Suppress automatic onboarding redirect in MainActivity while NewUserScreen multi-profile restore is still running
    private val _isOnboardingRestoreInProgress = MutableStateFlow(false)
    val isOnboardingRestoreInProgress: StateFlow<Boolean> = _isOnboardingRestoreInProgress.asStateFlow()

    fun setOnboardingRestoreInProgress(inProgress: Boolean) {
        _isOnboardingRestoreInProgress.value = inProgress
    }

    sealed interface ExportOutcome {
        data class Success(val filePath: String, val shareDirectly: Boolean) : ExportOutcome
        data class Error(val message: String) : ExportOutcome
    }

    private val _isExportingData = MutableStateFlow(false)
    val isExportingData: StateFlow<Boolean> = _isExportingData.asStateFlow()

    private val _exportOutcome = MutableStateFlow<ExportOutcome?>(null)
    val exportOutcome: StateFlow<ExportOutcome?> = _exportOutcome.asStateFlow()

    // Guard: Execute user data export inside ViewModel scope on Dispatchers.IO so rotation or tab switches never cancel file generation (#9)
    fun startUserDataExport(
        exportAll: Boolean,
        format: com.example.dosezy.ui.components.ExportFormat,
        shareDirectly: Boolean
    ) {
        if (_isExportingData.value) return
        val targetUid = if (exportAll) null else _currentUser.value?.userId
        _isExportingData.value = true
        _exportOutcome.value = null
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    createDataExporter(context).exportUserData(targetUid, format)
                }
                _exportOutcome.value = ExportOutcome.Success(file.absolutePath, shareDirectly)
            } catch (e: Exception) {
                _exportOutcome.value = ExportOutcome.Error(e.message ?: "Export failed")
            } finally {
                _isExportingData.value = false
            }
        }
    }

    fun consumeExportOutcome() {
        _exportOutcome.value = null
    }

    // Guard: Serialize profile switches, insertions, updates, and deletions so concurrent coroutines never interleave DB/prefs/alarm state
    private val profileMutationMutex = Mutex()
    // Guard: Prevent loadAllUsers() Room emissions from overwriting _currentUser or clearing _isLoading while an explicit switchToProfile is in flight
    private val activeProfileSwitches = java.util.concurrent.atomic.AtomicInteger(0)
    // Guard: Monotonic epoch incremented on profile mutations so stale in-flight Room emissions re-read fresh SQLite state instead of reverting _currentUser
    private val profileSwitchEpoch = java.util.concurrent.atomic.AtomicLong(0L)

    init {
        loadAllUsers()
    }

    private fun loadAllUsers() {
        viewModelScope.launch {
            _isLoading.value = true
            var handledEpoch = 0L
            try {
                userRepository.getAllUsers()
                    .distinctUntilChanged()
                    .collect { userList ->
                        val resolved = profileMutationMutex.withLock {
                            if (activeProfileSwitches.get() > 0) {
                                null
                            } else {
                                // Guard: Refresh from SQLite if a profile switch/mutation ran so a stale queued Room query never reverts _currentUser
                                val latestEpoch = profileSwitchEpoch.get()
                                val authoritativeList = if (handledEpoch != latestEpoch) {
                                    handledEpoch = latestEpoch
                                    withContext(Dispatchers.IO) { userRepository.getAllUsersList() }
                                } else {
                                    userList
                                }
                                _users.value = authoritativeList

                                var current = authoritativeList.firstOrNull { it.isCurrentUser }
                                // Guard: Serialize fallback auto-promotion under profileMutationMutex with atomic setCurrentUser so concurrent onboarding/switching never leaves two active profiles
                                if (current == null && authoritativeList.isNotEmpty()) {
                                    val freshList = withContext(Dispatchers.IO) { userRepository.getAllUsersList() }
                                    val freshActive = freshList.firstOrNull { it.isCurrentUser }
                                    current = if (freshActive != null) {
                                        freshActive
                                    } else {
                                        val candidate = freshList.firstOrNull()
                                        if (candidate != null) {
                                            withContext(Dispatchers.IO) { userRepository.setCurrentUser(candidate.userId) }
                                            candidate.copy(isCurrentUser = true)
                                        } else null
                                    }
                                }
                                _currentUser.value = current
                                Pair(authoritativeList.isEmpty(), current)
                            }
                        }

                        if (resolved == null) return@collect
                        val (isEmptyUsers, current) = resolved
                        if (current != null) {
                            try {
                                // Guard: Persist lock screen privacy and icon style off the Main thread to prevent ANR/StrictMode fsync jank (#BUG-MAIN-COMMIT, #184)
                                withContext(Dispatchers.IO) {
                                    syncActiveProfileSystemPrefs(current)
                                }
                            } catch (_: Exception) {}
                            try {
                                syncAppTheme(current.theme.name.lowercase())
                                com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, current.userId, current.theme.name.lowercase(), isCurrentProfile = true)
                                com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, current.userId, current.thickerCalendarDayHighlight, isCurrentProfile = true)
                            } catch (_: Exception) {}
                        } else if (isEmptyUsers) {
                            try {
                                withContext(Dispatchers.IO) {
                                    syncActiveProfileSystemPrefs(null)
                                }
                            } catch (_: Exception) {}
                        }

                        if (activeProfileSwitches.get() == 0) {
                            _isLoading.value = false
                        }
                    }
            } catch (e: Exception) {
                if (activeProfileSwitches.get() == 0) {
                    _isLoading.value = false
                }

                // Log error
                android.util.Log.e("UserViewModel", "Error loading users", e)
            }
        }
    }

    fun setCurrentUser(user: User) {
        switchToProfile(targetUserId = user.userId, fallbackUser = user, onUserNotFound = null)
    }

    @JvmOverloads
    fun setCurrentUserById(userId: String, onUserNotFound: (() -> Unit)? = null) {
        switchToProfile(targetUserId = userId, fallbackUser = null, onUserNotFound = onUserNotFound)
    }

    private fun switchToProfile(
        targetUserId: String,
        fallbackUser: User?,
        onUserNotFound: (() -> Unit)?
    ) {
        activeProfileSwitches.incrementAndGet()
        profileSwitchEpoch.incrementAndGet()
        _isLoading.value = true
        viewModelScope.launch {
            var switchedUser: User? = null
            var userMissing = false
            // Guard: Lookup, switch SQLite active flag, and update _currentUser under one profileMutationMutex lock to eliminate out-of-order profile switch races
            profileMutationMutex.withLock {
                _isLoading.value = true
                try {
                    val freshUser = withContext(Dispatchers.IO) {
                        userRepository.getUserByIdSync(targetUserId) ?: fallbackUser
                    }
                    if (freshUser == null) {
                        userMissing = true
                        // Guard: Hydrate existing active user if targetUserId was deleted before switching so UI is never stranded on null
                        val fallbackActive = withContext(Dispatchers.IO) {
                            userRepository.getAllUsersList().let { list ->
                                list.firstOrNull { it.isCurrentUser } ?: list.firstOrNull()
                            }
                        }
                        fallbackActive?.let { _currentUser.value = it }
                    } else {
                        val updatedUser = withContext(Dispatchers.IO) {
                            userRepository.setCurrentUser(freshUser.userId)
                            freshUser.copy(isCurrentUser = true).also { next ->
                                // Guard: Persist lock screen privacy & notification icon style synchronously to app_prefs on profile switch (#BUG-LOCKSCREEN-PROFILE-SWITCH, #184)
                                syncActiveProfileSystemPrefs(next)
                            }
                        }
                        _currentUser.value = updatedUser
                        switchedUser = updatedUser
                    }
                } catch (e: Exception) {
                    android.util.Log.e("UserViewModel", "Error setting current user", e)
                } finally {
                    if (activeProfileSwitches.decrementAndGet() == 0) {
                        _isLoading.value = false
                    }
                    Unit
                }
            }
            if (userMissing) {
                onUserNotFound?.invoke()
            }
            switchedUser?.let { updatedUser ->
                // Guard: Core library desugaring supports API 24+; schedule alarms across all supported OS versions
                medicineNotificationManager.scheduleAlarmsForUser(updatedUser.userId)
                try {
                    syncAppTheme(updatedUser.theme.name.lowercase())
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, updatedUser.userId, updatedUser.theme.name.lowercase(), isCurrentProfile = true)
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, updatedUser.userId, updatedUser.thickerCalendarDayHighlight, isCurrentProfile = true)
                } catch (_: Exception) {}
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            }
        }
    }

    @JvmOverloads
    fun addUser(
        user: User,
        onComplete: (() -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null
    ) {
        viewModelScope.launch {
            var currentInsertedUser: User? = null
            profileMutationMutex.withLock {
                _isLoading.value = true
                try {
                    val resultPair = withContext(Dispatchers.IO) {
                        val allUsers = userRepository.getAllUsersList()
                        val shouldBeCurrent = user.isCurrentUser || allUsers.isEmpty() || allUsers.none { it.isCurrentUser }

                        val userToInsert = user.copy(isCurrentUser = shouldBeCurrent)
                        userRepository.insertUser(userToInsert)

                        if (shouldBeCurrent) {
                            // Guard: Atomically ensure only the newly added profile is current without intermediate 0-active states
                            userRepository.setCurrentUser(userToInsert.userId)
                            syncActiveProfileSystemPrefs(userToInsert)
                        }
                        userToInsert to shouldBeCurrent
                    }
                    if (resultPair.second) {
                        _currentUser.value = resultPair.first
                        currentInsertedUser = resultPair.first
                    }
                    profileSwitchEpoch.incrementAndGet()
                    _isLoading.value = false
                    onComplete?.invoke()
                } catch (e: Exception) {
                    _isLoading.value = false
                    android.util.Log.e("UserViewModel", "Error adding user", e)
                    onError?.invoke(e)
                }
            }
            currentInsertedUser?.let { userToInsert ->
                // Guard: Core library desugaring supports API 24+; schedule alarms for new profile across all supported OS versions
                medicineNotificationManager.scheduleAlarmsForUser(userToInsert.userId)
                try {
                    syncAppTheme(userToInsert.theme.name.lowercase())
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, userToInsert.userId, userToInsert.theme.name.lowercase(), isCurrentProfile = true)
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, userToInsert.userId, userToInsert.thickerCalendarDayHighlight, isCurrentProfile = true)
                } catch (_: Exception) {}
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            }
        }
    }

    fun updateUser(
        user: User,
        onComplete: (() -> Unit)? = null,
        onError: ((Throwable) -> Unit)? = null
    ) {
        // Guard: Capture previous currentUser snapshot to revert optimistic UI state if Room write fails
        val previousCurrent = if (user.isCurrentUser && _currentUser.value?.userId == user.userId) {
            _currentUser.value
        } else null
        // Guard: Update _currentUser optimistically on Main before IO write so rapid back-to-back updates/recreates see updated state
        if (previousCurrent != null) {
            _currentUser.value = user
        }
        viewModelScope.launch {
            try {
                var weekendConfigChanged = false
                val effectiveUser = profileMutationMutex.withLock {
                    val resolved = withContext(Dispatchers.IO) {
                        // Guard: Preserve latest persisted isCurrentUser under mutex so concurrent profile switches cannot be reverted by a stale UI snapshot
                        val latest = userRepository.getUserByIdSync(user.userId)
                        weekendConfigChanged = latest != null && (latest.weekendDays != user.weekendDays || latest.language != user.language)
                        val mergedUser = if (latest != null) user.copy(isCurrentUser = latest.isCurrentUser) else user
                        userRepository.updateUser(mergedUser)
                        if (mergedUser.isCurrentUser) {
                            syncActiveProfileSystemPrefs(mergedUser)
                        }
                        mergedUser
                    }
                    if (resolved.isCurrentUser) {
                        _currentUser.value = resolved
                    }
                    // Guard: Bump profileSwitchEpoch so delayed pre-update Room getAllUsers emissions re-read SQLite instead of reverting _currentUser (#2)
                    profileSwitchEpoch.incrementAndGet()
                    onComplete?.invoke()
                    resolved
                }
                if (weekendConfigChanged) {
                    withContext(Dispatchers.IO) {
                        medicineRepository.regenerateSchedulesForWeekendChange(effectiveUser.userId)
                    }
                }
                // Guard: Run alarm rescheduling, DataStore theme sync, and widget refresh outside mutex lock
                medicineNotificationManager.scheduleAlarmsForUser(effectiveUser.userId)
                if (effectiveUser.isCurrentUser) {
                    try {
                        syncAppTheme(effectiveUser.theme.name.lowercase())
                    } catch (_: Exception) {}
                }
                try {
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, effectiveUser.userId, effectiveUser.theme.name.lowercase(), isCurrentProfile = effectiveUser.isCurrentUser)
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, effectiveUser.userId, effectiveUser.thickerCalendarDayHighlight, isCurrentProfile = effectiveUser.isCurrentUser)
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            } catch (e: Exception) {
                if (previousCurrent != null && _currentUser.value?.userId == user.userId) {
                    _currentUser.value = previousCurrent
                }
                android.util.Log.e("UserViewModel", "Error updating user profile", e)
                onError?.invoke(e)
            }
        }
    }

    // Guard: Functional transform update prevents rapid preference toggles from overwriting prior mutations using stale Compose snapshots
    fun updateCurrentUser(onComplete: (() -> Unit)? = null, transform: (User) -> User) {
        val snapshot = _currentUser.value ?: return
        val optimistic = transform(snapshot)
        _currentUser.value = optimistic
        viewModelScope.launch {
            try {
                var weekendConfigChanged = false
                val updated = profileMutationMutex.withLock {
                    val resolved = withContext(Dispatchers.IO) {
                        val latest = userRepository.getUserByIdSync(snapshot.userId) ?: snapshot
                        val transformed = transform(latest)
                        weekendConfigChanged = latest.weekendDays != transformed.weekendDays || latest.language != transformed.language
                        userRepository.updateUser(transformed)
                        if (transformed.isCurrentUser) {
                            syncActiveProfileSystemPrefs(transformed)
                        }
                        transformed
                    }
                    if (resolved.isCurrentUser) {
                        _currentUser.value = resolved
                    }
                    // Guard: Bump profileSwitchEpoch so delayed pre-update Room getAllUsers emissions re-read SQLite instead of reverting _currentUser (#2)
                    profileSwitchEpoch.incrementAndGet()
                    onComplete?.invoke()
                    resolved
                }
                if (weekendConfigChanged) {
                    withContext(Dispatchers.IO) {
                        medicineRepository.regenerateSchedulesForWeekendChange(updated.userId)
                    }
                }
                medicineNotificationManager.scheduleAlarmsForUser(updated.userId)
                if (updated.isCurrentUser) {
                    try {
                        syncAppTheme(updated.theme.name.lowercase())
                    } catch (_: Exception) {}
                }
                try {
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, updated.userId, updated.theme.name.lowercase(), isCurrentProfile = updated.isCurrentUser)
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, updated.userId, updated.thickerCalendarDayHighlight, isCurrentProfile = updated.isCurrentUser)
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            } catch (e: Exception) {
                // Guard: Revert optimistic state only if active profile did not switch concurrently to another user
                if (_currentUser.value?.userId == snapshot.userId) {
                    _currentUser.value = snapshot
                }
                android.util.Log.e("UserViewModel", "Error updating current user profile", e)
            }
        }
    }

    fun deleteUser(user: User, onNextUserSelected: ((User?) -> Unit)? = null) {
        viewModelScope.launch {
            var promotedForSideEffects: User? = null
            var noUsersLeft = false
            profileMutationMutex.withLock {
                _isLoading.value = true
                try {
                    val resultTriple = withContext(Dispatchers.IO) {
                        // Guard: Cancel alarms across all supported versions (API 24+) to prevent orphaned alarms ringing after user deletion
                        medicineNotificationManager.cancelAllAlarmsForUser(user.userId)

                        // Guard: Dismiss active ADHD intake countdown notification only if active countdown belongs to deleted user to prevent cancelling other profiles' active safeguards (#BUG-SAFEGUARD-MULTIUSER)
                        try {
                            val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
                                ?: com.example.dosezy.notifications.IntakeSafeguardManager.getPersistedState(context)
                            if (activeCountdown != null) {
                                val entry = scheduleRepository.getScheduleEntryById(activeCountdown.entryId)
                                if (activeCountdown.userId == user.userId || entry?.userId == user.userId) {
                                    com.example.dosezy.notifications.IntakeSafeguardManager.cancelCountdown(context)
                                }
                            }
                        } catch (_: Exception) {}

                        // Delete user's profile picture from internal storage if it exists
                        user.profilePicPath?.let { path ->
                            try {
                                val cleanPath = path.removePrefix("file://")
                                val file = java.io.File(cleanPath)
                                val filesDir = context.filesDir
                                if (file.exists() && (file.parentFile?.canonicalPath == filesDir.canonicalPath || file.canonicalPath.startsWith(filesDir.canonicalPath + java.io.File.separator))) {
                                    file.delete()
                                }
                            } catch (_: Exception) {}
                        }

                        // Guard: Unlink custom alarm sound from internal storage upon profile deletion to prevent disk leakage
                        com.example.dosezy.utils.SoundUtils.deleteCustomAudio(context, user.customAlarmSoundPath)

                        // Clean up associated medicine images and collect SharedStock candidates before database cascade deletion
                        val sharedStockCandidates = try {
                            val meds = medicineRepository.getMedicinesByUserDirect(user.userId)
                            val filesDir = context.filesDir
                            meds.forEach { med ->
                                med.imageUri?.let { uriStr ->
                                    val cleanPath = uriStr.removePrefix("file://")
                                    val file = java.io.File(cleanPath)
                                    if (file.exists() && (file.parentFile?.canonicalPath == filesDir.canonicalPath || file.canonicalPath.startsWith(filesDir.canonicalPath + java.io.File.separator))) {
                                        file.delete()
                                    }
                                }
                            }
                            meds.mapNotNull { it.sharedStockId }.distinct()
                        } catch (_: Exception) { emptyList() }

                        // Guard: Scrub orphaned emergency contacts, emergency preferences, and widget profile preferences for the deleted profile to prevent SharedPreferences leakage
                        try {
                            val emPrefs = context.getSharedPreferences("emergency_contacts", android.content.Context.MODE_PRIVATE)
                            emPrefs.edit().remove("contacts_json_${user.userId}").apply()
                        } catch (_: Exception) {}

                        try {
                            val emergencyPrefs = context.getSharedPreferences("emergency_prefs", android.content.Context.MODE_PRIVATE)
                            emergencyPrefs.edit().remove("selected_country_code_${user.userId}").apply()
                        } catch (_: Exception) {}

                        try {
                            // Guard: Scrub orphaned widget preferences and unbind widgets from deleted user to prevent SharedPreferences leakage and stale widget bindings
                            com.example.dosezy.widget.DosezyWidgetPrefs.deleteWidgetPreferencesForUser(context, user.userId)
                        } catch (_: Exception) {}

                        try {
                            // Guard: Scrub orphaned medicine sorting and custom order preferences for the deleted profile to prevent SharedPreferences leakage
                            com.example.dosezy.data.repository.MedicineOrderPreferences.clearPreferencesForUser(context, user.userId)
                        } catch (_: Exception) {}

                        try {
                            // Guard: Scrub orphaned Home collapsed time-slot preferences and session scroll state for the deleted profile (#203)
                            com.example.dosezy.data.repository.HomeRollupPreferences.clearPreferencesForUser(context, user.userId)
                            sessionScrollStore.clearForUser(user.userId)
                        } catch (_: Exception) {}

                        // Determine next profile upfront so delete + promotion happen atomically inside one SQLite transaction
                        val remainingUsers = userRepository.getAllUsersList().filter { it.userId != user.userId }
                        val promoteCandidate = if (user.isCurrentUser && remainingUsers.isNotEmpty()) {
                            remainingUsers.first().copy(isCurrentUser = true)
                        } else null
                        // Guard: Atomic delete + active profile promotion prevents Room from emitting a 0-active-user list mid-deletion
                        userRepository.deleteUserAndPromoteNext(user, promoteCandidate?.userId)
                        // Guard: Remove now-unreferenced SharedStock rows and clear inactive shared refill shade notifications after CASCADE deletion (#161)
                        try {
                            medicineRepository.cleanupSharedStocksAfterDeletion(sharedStockCandidates)
                        } catch (_: Exception) {}

                        if (promoteCandidate != null) {
                            // Guard: Synchronize lockscreen privacy and notification icon style to app_prefs for promoted active profile (#BUG-USER-DELETE-LOCKSCREEN-SYNC, #184)
                            syncActiveProfileSystemPrefs(promoteCandidate)
                        } else if (remainingUsers.isEmpty()) {
                            // Guard: Reset ACTIVE_PROFILE widget theme, lockscreen privacy, and notification icon style synchronously inside IO
                            try {
                                com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(
                                    context,
                                    com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID,
                                    "system",
                                    isCurrentProfile = true
                                )
                                com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(
                                    context,
                                    com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID,
                                    false,
                                    isCurrentProfile = true
                                )
                                syncActiveProfileSystemPrefs(null)
                            } catch (_: Exception) {}
                        }

                        Triple(promoteCandidate, remainingUsers.isEmpty(), remainingUsers)
                    }

                    val (promoteCandidate, isEmpty, _) = resultTriple
                    profileSwitchEpoch.incrementAndGet()
                    noUsersLeft = isEmpty
                    if (promoteCandidate != null) {
                        promotedForSideEffects = promoteCandidate
                        _currentUser.value = promoteCandidate
                        onNextUserSelected?.invoke(promoteCandidate)
                    } else if (isEmpty) {
                        _currentUser.value = null
                        onNextUserSelected?.invoke(null)
                    } else {
                        // Guard: When deleting a secondary profile, notify completion with the unchanged active current profile
                        onNextUserSelected?.invoke(_currentUser.value)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("UserViewModel", "Error deleting user", e)
                } finally {
                    _isLoading.value = false
                }
            }

            if (promotedForSideEffects != null) {
                val nextUser = promotedForSideEffects!!
                try {
                    syncAppTheme(nextUser.theme.name.lowercase())
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(context, nextUser.userId, nextUser.theme.name.lowercase(), isCurrentProfile = true)
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(context, nextUser.userId, nextUser.thickerCalendarDayHighlight, isCurrentProfile = true)
                } catch (_: Exception) {}
                // Guard: Core library desugaring supports API 24+; schedule alarms for next active profile across all OS versions
                medicineNotificationManager.scheduleAlarmsForUser(nextUser.userId)
            } else if (noUsersLeft) {
                try {
                    syncAppTheme("system")
                    // Guard: Reset ACTIVE_PROFILE widget theme to system so home screen widgets do not retain deleted profile's dark/light theme
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileTheme(
                        context,
                        com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID,
                        "system",
                        isCurrentProfile = true
                    )
                    com.example.dosezy.widget.DosezyWidgetPrefs.saveWidgetProfileStrongBorders(
                        context,
                        com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID,
                        false,
                        isCurrentProfile = true
                    )
                } catch (_: Exception) {}
            }
            try {
                com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
            } catch (_: Exception) {}
        }
    }

    private fun syncActiveProfileSystemPrefs(user: User?) {
        try {
            val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val lockscreenDetails = user?.lockscreenDetailsEnabled ?: true
            val iconStyleName = (user?.notificationIconStyle ?: com.example.dosezy.data.model.NotificationIconStyle.DEFAULT).name
            val strongBordersEnabled = user?.thickerCalendarDayHighlight ?: false
            val needsUpdate =
                !prefs.contains("lockscreen_details_enabled") ||
                prefs.getBoolean("lockscreen_details_enabled", true) != lockscreenDetails ||
                !prefs.contains("strong_borders_enabled") ||
                prefs.getBoolean("strong_borders_enabled", false) != strongBordersEnabled ||
                prefs.getString(com.example.dosezy.notifications.MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE, null) != iconStyleName
            if (needsUpdate) {
                prefs.edit()
                    .putBoolean("lockscreen_details_enabled", lockscreenDetails)
                    .putBoolean("strong_borders_enabled", strongBordersEnabled)
                    .putString(com.example.dosezy.notifications.MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE, iconStyleName)
                    .commit()
            }
        } catch (_: Exception) {}
    }

    private val sessionScrollStore = com.example.dosezy.data.repository.SessionScrollStore()

    fun saveSessionScrollPosition(screenKey: String, userId: String, index: Int, offset: Int) {
        sessionScrollStore.save(screenKey, userId, index, offset)
    }

    fun getSessionScrollPosition(screenKey: String, userId: String): com.example.dosezy.data.repository.SessionScrollPosition? {
        return sessionScrollStore.get(screenKey, userId)
    }

    fun createDataExporter(context: android.content.Context): com.example.dosezy.data.export.DataExporter {
        return com.example.dosezy.data.export.DataExporter(
            context = context,
            userRepository = userRepository,
            medicineRepository = medicineRepository,
            scheduleRepository = scheduleRepository
        )
    }
}