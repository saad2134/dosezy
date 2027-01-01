/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.dosezy.MainActivity
import com.example.dosezy.R
import com.example.dosezy.data.model.Theme
import com.example.dosezy.notifications.components.AlarmScreenContent
import com.example.dosezy.notifications.components.IntakeCountdownAlarmContent
import com.example.dosezy.ui.theme.DosezyTheme
import com.example.dosezy.ui.viewmodels.AlarmViewModel
import com.example.dosezy.utils.LocaleHelper
import dagger.hilt.android.AndroidEntryPoint
import java.lang.ref.WeakReference

@AndroidEntryPoint
class AlarmActivity : ComponentActivity() {

    companion object {
        private var activeInstance: WeakReference<AlarmActivity>? = null
        // Guard: Tracks entry IDs whose alarm audio was started (including heads-up mode before AlarmActivity attaches) so unrelated slot actions never silence active alarms
        @Volatile
        internal var activeAudioEntryIds: Set<String> = emptySet()

        // Guard: Prioritize recipient user's persisted profile theme over app_prefs so multi-profile alarms honor profile dark/light mode
        internal fun resolveAlarmDarkTheme(
            userTheme: Theme?,
            spTheme: String?,
            systemIsDark: Boolean
        ): Boolean {
            val effectiveTheme = userTheme ?: when (spTheme) {
                "dark" -> Theme.DARK
                "light" -> Theme.LIGHT
                else -> Theme.SYSTEM
            }
            return when (effectiveTheme) {
                Theme.DARK -> true
                Theme.LIGHT -> false
                Theme.SYSTEM -> systemIsDark
            }
        }

        fun hasActiveAlarm(): Boolean {
            val activity = activeInstance?.get() ?: return false
            return !activity.isFinishing && !activity.isDestroyed
        }

        fun stopActiveAlarmIfMatches(dismissedEntryIds: Collection<String>): Boolean {
            if (dismissedEntryIds.isEmpty()) return false
            val activity = activeInstance?.get()
            // Guard: Ignore finishing or destroyed AlarmActivity so stale UI instances never shadow heads-up audio dismissal
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                val activeIds = activity.activeEntryIdsState.value
                if (activeIds.isEmpty() || activeIds.any { it in dismissedEntryIds }) {
                    stopActiveAlarm()
                    return true
                }
                // Guard: Stop heads-up fallback audio when a dismissed/handled alert differs from an unrelated open AlarmActivity
                if (activeAudioEntryIds.any { it in dismissedEntryIds }) {
                    AlarmAudioPlayer.stop()
                    activeAudioEntryIds = emptySet()
                    return true
                }
                return false
            }
            // Guard: Stop audio when no activeEntryIds were tracked (headless/legacy callers) OR when dismissedEntryIds matches activeAudioEntryIds
            if (activeAudioEntryIds.isEmpty() || activeAudioEntryIds.any { it in dismissedEntryIds }) {
                AlarmAudioPlayer.stop()
                activeAudioEntryIds = emptySet()
                return true
            }
            return false
        }

        fun stopActiveAlarm() {
            try {
                AlarmAudioPlayer.stop()
                activeAudioEntryIds = emptySet()
                activeInstance?.get()?.let { activity ->
                    activity.runOnUiThread {
                        activity.stopAlarm()
                        activity.finish()
                    }
                }
            } catch (_: Exception) {}
            activeInstance = null
        }

        internal fun resolveIncomingTargetIds(
            currentEntryIds: List<String>,
            currentUserId: String?,
            currentScheduledTime: String,
            incomingIds: List<String>,
            incomingUserId: String?,
            incomingScheduledTime: String
        ): Pair<List<String>, Boolean> {
            // Guard: Merge cohorts only for matching time slots/entries so an intake re-alert for one slot never merges an unrelated active slot (#7)
            val isSameUser = currentUserId == null || incomingUserId == null || currentUserId == incomingUserId
            val sameTimeSlotOrEntry = (incomingScheduledTime.isNotEmpty() && incomingScheduledTime == currentScheduledTime) ||
                incomingIds.any { it in currentEntryIds }
            val targetIds = if (isSameUser && (sameTimeSlotOrEntry || currentEntryIds.isEmpty())) {
                (currentEntryIds + incomingIds).distinct()
            } else {
                incomingIds
            }
            return Pair(targetIds, !isSameUser)
        }
    }

    private val alarmViewModel: AlarmViewModel by viewModels()

    private val activeEntryIdsState = mutableStateOf<List<String>>(emptyList())
    private val activeMedicineNameState = mutableStateOf("Medication")
    private val activeScheduledTimeState = mutableStateOf("")
    private val activeSnoozeMinutesState = mutableStateOf(10)
    private val activeUserIdState = mutableStateOf<String?>(null)
    // Guard: Keep re-alert flag in Compose state so onNewIntent updates the warning badge even when entry IDs are identical
    private val isIntakeReAlertState = mutableStateOf(false)

    // ADHD intake countdown view: shown in place of the alarm after swiping Take while the Intake Countdown Safeguard is enabled
    private val isCountdownModeState = mutableStateOf(false)
    // Guard: Entry IDs this alarm started a countdown for, so a countdown started elsewhere for other medicines is never mistaken for ours
    private val countdownEntryIdsState = mutableStateOf<List<String>>(emptyList())
    // Guard: Suppress the external-end watcher while this screen is itself confirming intake
    private val countdownResolvingLocallyState = mutableStateOf(false)
    // Incremented on every switch into countdown view so countdown action locks reset
    private val countdownSessionState = mutableStateOf(0)

    private fun enterCountdownMode(entryIds: List<String>) {
        countdownEntryIdsState.value = entryIds
        countdownResolvingLocallyState.value = false
        countdownSessionState.value += 1
        isCountdownModeState.value = true
        // Guard: Release the alarm screen's single-submit lock so swiping Take on a later re-alert works again
        unlockResetCounterState.value += 1
    }

    private fun exitCountdownMode() {
        isCountdownModeState.value = false
        countdownResolvingLocallyState.value = false
        countdownEntryIdsState.value = emptyList()
    }

    // Guard: Countdown ended without this screen confirming it (expired, confirmed/cancelled from shade or Home, or replaced by another countdown)
    private fun handleCountdownEndedExternally() {
        val ids = countdownEntryIdsState.value
        val endReason = IntakeSafeguardManager.getLastEndReason(ids)
        alarmViewModel.checkCohortStillPending(ids) { stillPending ->
            // A re-alert intent may already have switched this screen back to the alarm view
            if (!isCountdownModeState.value || isFinishing || isDestroyed) return@checkCohortStillPending
            if (endReason == IntakeSafeguardManager.CountdownEndReason.EXPIRED && stillPending) {
                // Guard: Only reopen re-alert UI when the countdown actually expired unconfirmed; Cancelled/Confirmed/Preempted closes cleanly
                exitCountdownMode()
                isIntakeReAlertState.value = true
                activeEntryIdsState.value = ids
                resetLegacyUnlockState()
                alarmViewModel.loadCohort(ids)
            } else {
                stopAlarm()
                finish()
            }
        }
    }

    // Guard: Back from the countdown returns to Dosezy's Home screen for the right profile; the countdown keeps running with its shade notification
    private fun openHomeAndFinish() {
        val state = IntakeSafeguardManager.activeCountdown.value
        val targetEntryId = state?.entryId ?: countdownEntryIdsState.value.firstOrNull()
        val targetTime = state?.scheduledTime ?: activeScheduledTimeState.value
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "home")
            if (!targetEntryId.isNullOrEmpty()) {
                putExtra("target_entry_id", targetEntryId)
                putExtra("target_time", targetTime)
            }
            (state?.userId ?: activeUserIdState.value)?.let { putExtra("switch_to_user_id", it) }
        }
        try {
            startActivity(mainIntent)
        } catch (_: Exception) {}
        stopAlarm()
        finish()
    }

    // Guard: Tracks active alarm cohort session so stale action callbacks from prior cohorts cannot dismiss/silence an incoming onNewIntent alarm (#BUG-ALARM-SESSION-RACE)
    private val alarmSessionCounterState = mutableStateOf(0)

    private val isKeyguardLockedState = mutableStateOf(false)
    // Guard: Incremented whenever keyguard unlock is cancelled/errored so SlideToConfirmButton unlocks and springs back (#BUG-SLIDE-UNLOCK-CANCEL)
    private val unlockResetCounterState = mutableStateOf(0)
    // Guard: Defer API 24-25 unlock actions until OS keyguard is actually dismissed, expiring stale deferred actions on timeout or screen-off (#BUG-KEYGUARD-API24, #19)
    private var pendingUnlockAction: (() -> Unit)? = null
    private var awaitingLegacyUnlock: Boolean = false
    private var legacyUnlockFocusLost: Boolean = false
    private var legacyUnlockRequestedAtMs: Long = 0L
    private var legacyScreenOffReceiver: android.content.BroadcastReceiver? = null
    // Guard: Monotonic generation invalidates in-flight API 26+ KeyguardDismissCallback instances across onNewIntent or prompt cancellations
    private val unlockRequestGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    internal fun resetLegacyUnlockState() {
        // Guard: Clear deferred API 24-25 unlock callback and invalidate API 26+ KeyguardDismissCallback from prior alarm before checkKeyguardState() runs (#BUG-NEWINTENT-LEGACY-UNLOCK)
        unlockRequestGeneration.incrementAndGet()
        pendingUnlockAction = null
        awaitingLegacyUnlock = false
        legacyUnlockFocusLost = false
        legacyUnlockRequestedAtMs = 0L
        unlockResetCounterState.value += 1
    }

    private fun checkKeyguardState() {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val locked = keyguardManager?.isKeyguardLocked == true
        isKeyguardLockedState.value = locked
        if (!locked) {
            val expired = Build.VERSION.SDK_INT < Build.VERSION_CODES.O &&
                awaitingLegacyUnlock &&
                legacyUnlockRequestedAtMs > 0L &&
                (System.currentTimeMillis() - legacyUnlockRequestedAtMs > 30_000L)
            if (expired) {
                cancelLegacyUnlockPrompt()
                return
            }
            awaitingLegacyUnlock = false
            legacyUnlockFocusLost = false
            legacyUnlockRequestedAtMs = 0L
            pendingUnlockAction?.let { action ->
                pendingUnlockAction = null
                action.invoke()
            }
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && awaitingLegacyUnlock && legacyUnlockFocusLost) {
            // Guard: API 24-25 unlock prompt was cancelled while still locked; clear deferred action and restore lockscreen flags
            cancelLegacyUnlockPrompt()
        }
    }

    private fun cancelLegacyUnlockPrompt() {
        resetLegacyUnlockState()
        setupWindowFlags()
    }

    fun requestDeviceUnlock(onSuccess: (() -> Unit)? = null) {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val expectedGeneration = unlockRequestGeneration.incrementAndGet()
            keyguardManager?.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    super.onDismissSucceeded()
                    if (unlockRequestGeneration.get() != expectedGeneration) return
                    isKeyguardLockedState.value = false
                    onSuccess?.invoke()
                }

                override fun onDismissCancelled() {
                    super.onDismissCancelled()
                    if (unlockRequestGeneration.get() != expectedGeneration) return
                    unlockResetCounterState.value += 1
                    checkKeyguardState()
                }

                override fun onDismissError() {
                    super.onDismissError()
                    if (unlockRequestGeneration.get() != expectedGeneration) return
                    unlockResetCounterState.value += 1
                    checkKeyguardState()
                }
            }) ?: run {
                if (unlockRequestGeneration.get() == expectedGeneration) {
                    isKeyguardLockedState.value = false
                    onSuccess?.invoke()
                }
            }
        } else {
            // Guard: On Android 7.0/7.1 (API 24-25), only invoke callback immediately if keyguard is unlocked; otherwise defer until onResume/onWindowFocusChanged verifies unlock
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
            if (keyguardManager?.isKeyguardLocked == true) {
                pendingUnlockAction = onSuccess
                awaitingLegacyUnlock = true
                legacyUnlockFocusLost = false
                legacyUnlockRequestedAtMs = System.currentTimeMillis()
                @Suppress("DEPRECATION")
                window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            } else {
                isKeyguardLockedState.value = false
                onSuccess?.invoke()
            }
        }
    }

    override fun applyOverrideConfiguration(overrideConfiguration: Configuration?) {
        if (overrideConfiguration != null) {
            val savedLanguage = LocaleHelper.getSavedLanguage(this)
            // Guard: Skip overriding configuration for Language.SYSTEM so Android 13+ system configuration passes through untouched
            if (savedLanguage != com.example.dosezy.data.model.Language.SYSTEM) {
                val targetLocale = LocaleHelper.getLocale(savedLanguage, this)
                overrideConfiguration.setLocale(targetLocale)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    overrideConfiguration.setLocales(LocaleList(targetLocale))
                }
                overrideConfiguration.setLayoutDirection(targetLocale)
            }
        }
        super.applyOverrideConfiguration(overrideConfiguration)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Guard: Reset stale API 24-25 pending unlock state before checkKeyguardState() evaluates lock status (#BUG-NEWINTENT-LEGACY-UNLOCK)
        resetLegacyUnlockState()
        checkKeyguardState()
        setupWindowFlags()

        val newId = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID) ?: ""
        val newIds = intent.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS) ?: if (newId.isNotEmpty()) arrayListOf(newId) else arrayListOf()
        val newUserId = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_USER_ID)
        val newMedName = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME) ?: "Medication"
        val newSchedTime = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME) ?: ""
        val newSnoozeMinutes = intent.getIntExtra(MedicineAlarmReceiver.EXTRA_SNOOZE_MINUTES, activeSnoozeMinutesState.value)

        // Guard: Isolate cohorts by user profile AND slot timing so an incoming alarm or re-alert for a different time slot never merges unrelated slot entries (#7)
        val incomingIds = (newIds + listOf(newId)).filter { it.isNotEmpty() }.distinct()
        val currentUserId = activeUserIdState.value ?: alarmViewModel.uiState.value.user?.userId
        val isIntakeReAlert = intent.getBooleanExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, false)
        val (targetIds, switchedProfile) = resolveIncomingTargetIds(
            currentEntryIds = activeEntryIdsState.value,
            currentUserId = currentUserId,
            currentScheduledTime = activeScheduledTimeState.value,
            incomingIds = incomingIds,
            incomingUserId = newUserId,
            incomingScheduledTime = newSchedTime
        )
        if (switchedProfile) {
            // Guard: Immediately clear prior user state when cross-profile alarm arrives so PHI lockscreen mask stays active until new profile loads
            alarmViewModel.resetForIncomingUser()
        }

        activeEntryIdsState.value = targetIds
        activeMedicineNameState.value = newMedName
        activeScheduledTimeState.value = newSchedTime
        activeSnoozeMinutesState.value = newSnoozeMinutes
        isIntakeReAlertState.value = isIntakeReAlert
        // Guard: Any new alarm (including a safeguard re-alert) replaces the countdown view with the alarm view
        alarmSessionCounterState.value += 1
        exitCountdownMode()
        if (newUserId != null) {
            activeUserIdState.value = newUserId
        }

        // Guard: Resume playback for incoming alarm if audio was silenced by volume rocker while activity remained open
        alarmViewModel.startPlaybackIfNeeded(newId)
        alarmViewModel.loadCohort(targetIds)
    }

    override fun onResume() {
        super.onResume()
        checkKeyguardState()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && awaitingLegacyUnlock) {
            legacyUnlockFocusLost = true
        }
        if (hasFocus) {
            checkKeyguardState()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Guard: Preserve active ADHD countdown mode across Activity recreation so alarm sound does not restart
        outState.putBoolean("countdown_mode", isCountdownModeState.value)
        outState.putStringArrayList("countdown_entry_ids", ArrayList(countdownEntryIdsState.value))
    }

    override fun onStop() {
        super.onStop()
        // Note: Do not cancel pending API 24-25 unlock prompts in onStop(), since clearing FLAG_SHOW_WHEN_LOCKED places the activity behind the keyguard while the user unlocks
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Guard: Do not programmatically lock portrait orientation so tablets, foldables, and desktop displays resize cleanly (#120)
        activeInstance = WeakReference(this)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && legacyScreenOffReceiver == null) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_OFF && awaitingLegacyUnlock) {
                        cancelLegacyUnlockPrompt()
                    }
                }
            }
            legacyScreenOffReceiver = receiver
            try {
                registerReceiver(receiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF))
            } catch (_: Exception) {
                legacyScreenOffReceiver = null
            }
        }

        checkKeyguardState()
        // Turn screen on and setup window flags
        setupWindowFlags()

        val entryId = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID) ?: ""
        val entryIds = intent.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS) ?: if (entryId.isNotEmpty()) arrayListOf(entryId) else arrayListOf()
        val initialUserId = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_USER_ID)
        val initialMedicineName = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME) ?: "Medication"
        val initialScheduledTime = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME) ?: ""
        // Guard: Retrieve passed snooze duration so initial UI frame defaults to user's setting before Room async load completes (#113)
        val initialSnoozeMinutes = intent.getIntExtra(MedicineAlarmReceiver.EXTRA_SNOOZE_MINUTES, 10)

        val distinctIds = entryIds.filter { it.isNotEmpty() }.distinct()
        activeEntryIdsState.value = distinctIds
        activeMedicineNameState.value = initialMedicineName
        activeScheduledTimeState.value = initialScheduledTime
        activeSnoozeMinutesState.value = initialSnoozeMinutes
        activeUserIdState.value = initialUserId
        isIntakeReAlertState.value = intent.getBooleanExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, false)

        val activeSafeguard = IntakeSafeguardManager.activeCountdown.value ?: IntakeSafeguardManager.getPersistedState(this)
        val savedCountdownIds = savedInstanceState?.getStringArrayList("countdown_entry_ids").orEmpty()
        val restoredCountdownIds = if (savedCountdownIds.isNotEmpty()) savedCountdownIds else distinctIds
        val restoreCountdown = savedInstanceState?.getBoolean("countdown_mode", false) == true &&
            activeSafeguard != null &&
            restoredCountdownIds.any { it == activeSafeguard.entryId || activeSafeguard.entryIds.contains(it) }
        if (restoreCountdown) {
            countdownEntryIdsState.value = restoredCountdownIds
            isCountdownModeState.value = true
        }

        // Start playback and load medication cohort via ViewModel (skip playback when restoring active countdown)
        if (!restoreCountdown) {
            alarmViewModel.startPlaybackIfNeeded(entryId)
        }
        alarmViewModel.loadCohort(distinctIds)

        setContent {
            val context = LocalContext.current
            val prefs = remember { context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }
            val spTheme = prefs.getString("theme", "system") ?: "system"

            val uiState by alarmViewModel.uiState.collectAsState()
            val user = uiState.user

            val isKeyguardLocked by isKeyguardLockedState
            val lockscreenDetailsAllowed = user?.lockscreenDetailsEnabled
                ?: intent.getBooleanExtra("allow_lockscreen_details", prefs.getBoolean("lockscreen_details_enabled", true))
            val isDetailsMasked = !lockscreenDetailsAllowed && isKeyguardLocked
            val unlockResetCounter by unlockResetCounterState

            val systemIsDark = isSystemInDarkTheme()
            val isDark = resolveAlarmDarkTheme(
                userTheme = user?.theme,
                spTheme = spTheme,
                systemIsDark = systemIsDark
            )

            val currentLang = user?.language ?: LocaleHelper.getSavedLanguage(context)
            val currentLocale = LocaleHelper.getLocale(currentLang, context)
            val isRtl = currentLocale.language == "ar"
            val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

            val localizedContext = remember(currentLang) {
                LocaleHelper.updateContextLocale(context, currentLang)
            }
            // Guard: Key on LocalConfiguration.current so orientation/resize changes propagate screenWidthDp to DosezyTheme (#BUG-CONFIG-FREEZE)
            val baseConfig = LocalConfiguration.current
            val localizedConfig = remember(currentLang, baseConfig) {
                val config = Configuration(baseConfig)
                config.setLocale(currentLocale)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    config.setLocales(LocaleList(currentLocale))
                }
                config.setLayoutDirection(currentLocale)
                config
            }

            val currentEntryIds by activeEntryIdsState
            val currentMedName by activeMedicineNameState
            val currentSchedTime by activeScheduledTimeState
            val currentSnoozeMinutes by activeSnoozeMinutesState
            val currentIsIntakeReAlert by isIntakeReAlertState

            val clearCohortNotificationsForIds: (List<String>) -> Unit = { targetIds ->
                targetIds.filter { it.isNotEmpty() }.distinct().forEach { id ->
                    try {
                        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        notificationManager.cancel(id.hashCode())
                    } catch (_: Exception) {}
                }
            }

            val dismissAction: (Int, List<String>) -> Unit = { capturedSession, capturedIds ->
                clearCohortNotificationsForIds(capturedIds)
                // Guard: Only silence audio and finish if a newer alarm did not replace this session via onNewIntent during async IO
                if (alarmSessionCounterState.value == capturedSession) {
                    stopAlarm()
                    finish()
                }
            }

            val submitLock = remember(currentEntryIds, unlockResetCounter) { java.util.concurrent.atomic.AtomicBoolean(false) }
            val unlockPendingLock = remember(currentEntryIds, unlockResetCounter) { java.util.concurrent.atomic.AtomicBoolean(false) }
            var isActionSubmitting by remember(currentEntryIds, unlockResetCounter) { mutableStateOf(false) }

            val executeTakeAction: () -> Unit = {
                // Guard: Enforce single terminal action submission per alarm cohort so double-taps/Back cannot race (#BUG-ALARM-DOUBLE-SUBMIT)
                if (submitLock.compareAndSet(false, true)) {
                    isActionSubmitting = true
                    // Guard: Silence alarm audio immediately upon take confirmation and resolve IntakeSafeguard via ViewModel so rapid taps before loadCohort cannot bypass ADHD safeguard (#BUG-ALARM-SCREAMING-LOCKSCREEN)
                    stopAlarm()
                    val capturedSession = alarmSessionCounterState.value
                    val allTargetIds = uiState.medicinesList.map { it.first.entryId }.ifEmpty { currentEntryIds }.filter { it.isNotEmpty() }.distinct()
                    alarmViewModel.confirmTakeWithSafeguardOrComplete(
                        entryIds = allTargetIds,
                        fallbackMedName = currentMedName,
                        scheduledTime = currentSchedTime
                    ) { countdownStarted ->
                        if (countdownStarted && alarmSessionCounterState.value == capturedSession) {
                            // Guard: Keep the alarm window (over lockscreen/other apps) open and switch it to the countdown view
                            clearCohortNotificationsForIds(allTargetIds)
                            enterCountdownMode(allTargetIds)
                        } else if (countdownStarted) {
                            clearCohortNotificationsForIds(allTargetIds)
                        } else {
                            dismissAction(capturedSession, allTargetIds)
                        }
                    }
                }
            }

            val handleTakeAction: () -> Unit = {
                if (!submitLock.get()) {
                    if (isDetailsMasked) {
                        // Guard: Silence alarm audio immediately when user initiates take on locked screen, then prompt for biometric/PIN unlock and execute intake on success (#BUG-ALARM-SCREAMING-LOCKSCREEN)
                        if (unlockPendingLock.compareAndSet(false, true)) {
                            stopAlarm()
                            requestDeviceUnlock(onSuccess = {
                                unlockPendingLock.set(false)
                                executeTakeAction()
                            })
                        }
                    } else {
                        executeTakeAction()
                    }
                }
            }

            val isCountdownMode by isCountdownModeState
            val countdownEntryIds by countdownEntryIdsState
            val countdownResolvingLocally by countdownResolvingLocallyState
            val countdownSession by countdownSessionState
            val activeCountdown by IntakeSafeguardManager.activeCountdown.collectAsState()
            // Guard: Only treat the global countdown as ours when it covers one of the entries this alarm started it for
            val ownedCountdown = activeCountdown?.takeIf { cd ->
                cd.entryIds.any { it in countdownEntryIds } || cd.entryId in countdownEntryIds
            }
            val countdownLock = remember(countdownSession) { java.util.concurrent.atomic.AtomicBoolean(false) }
            val backLock = remember(countdownSession) { java.util.concurrent.atomic.AtomicBoolean(false) }
            var isCountdownBusy by remember(countdownSession) { mutableStateOf(false) }

            LaunchedEffect(isCountdownMode, ownedCountdown?.targetTimestamp, countdownResolvingLocally) {
                if (!isCountdownMode || countdownResolvingLocally) return@LaunchedEffect
                if (ownedCountdown == null) {
                    handleCountdownEndedExternally()
                }
            }

            CompositionLocalProvider(
                LocalLayoutDirection provides layoutDirection,
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig
            ) {
                DosezyTheme(
                    darkTheme = isDark,
                    strongBorders = user?.thickerCalendarDayHighlight == true
                ) {
                    if (isCountdownMode) {
                        IntakeCountdownAlarmContent(
                            state = ownedCountdown,
                            isDetailsMasked = isDetailsMasked,
                            actionsEnabled = !isCountdownBusy,
                            onExtend = {
                                if (!isCountdownBusy) {
                                    alarmViewModel.extendCountdown(60)
                                }
                            },
                            onConfirm = {
                                val runConfirm: () -> Unit = {
                                    if (countdownLock.compareAndSet(false, true)) {
                                        isCountdownBusy = true
                                        countdownResolvingLocallyState.value = true
                                        val medName = ownedCountdown?.medicineName.orEmpty()
                                        alarmViewModel.confirmCountdownIntake { confirmed ->
                                            if (confirmed) {
                                                if (!isDetailsMasked && medName.isNotBlank()) {
                                                    try {
                                                        Toast.makeText(
                                                            context,
                                                            localizedContext.getString(R.string.home_intake_confirmed, medName),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    } catch (_: Exception) {}
                                                }
                                                stopAlarm()
                                                finish()
                                            } else {
                                                // Countdown already ended (e.g. expired at the same moment); let the watcher decide what to show
                                                countdownLock.set(false)
                                                isCountdownBusy = false
                                                countdownResolvingLocallyState.value = false
                                            }
                                        }
                                    }
                                }
                                // Guard: Require device unlock before recording intake from a locked screen when lockscreen details are hidden, same as swiping Take
                                if (isDetailsMasked) requestDeviceUnlock { runConfirm() } else runConfirm()
                            },
                            onBack = {
                                if (!isCountdownBusy && backLock.compareAndSet(false, true)) {
                                    if (isKeyguardLocked) {
                                        requestDeviceUnlock {
                                            openHomeAndFinish()
                                        }
                                        // Release lock if keyguard dismissal was cancelled/deferred so user can retry Back
                                        backLock.set(false)
                                    } else {
                                        openHomeAndFinish()
                                    }
                                }
                            }
                        )
                    } else {
                        AlarmScreenContent(
                            initialMedicineName = currentMedName,
                            initialScheduledTime = currentSchedTime,
                            initialSnoozeMinutes = currentSnoozeMinutes,
                            medicinesList = uiState.medicinesList,
                            user = user,
                            isLoaded = uiState.isLoaded,
                            isDarkTheme = isDark,
                            isDetailsMasked = isDetailsMasked,
                            isIntakeReAlert = currentIsIntakeReAlert,
                            slideResetTrigger = unlockResetCounter + alarmSessionCounterState.value,
                            actionsEnabled = !isActionSubmitting,
                            onUnlockRequest = { callback -> requestDeviceUnlock(callback) },
                            onTakeAction = handleTakeAction,
                            // Guard: Support dynamic snooze duration chosen directly on alarm screen (#103)
                            onSnoozeAction = { minutes ->
                                if (submitLock.compareAndSet(false, true)) {
                                    isActionSubmitting = true
                                    // Guard: Stop alarm audio immediately on snooze to prevent sound continuing during IO write
                                    stopAlarm()
                                    try {
                                        // Guard: Use localizedContext so snooze confirmation toast renders in the active alarm recipient's language (#BUG-ALARM-SNOOZE-TOAST-LOCALE)
                                        Toast.makeText(
                                            context,
                                            localizedContext.getString(R.string.alarm_snoozed_toast, minutes),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } catch (_: Exception) {}
                                    // Guard: Scope snooze cohort strictly to active user's medicines list to prevent multi-profile contamination (#BUG-ALARM-ISOLATE)
                                    val capturedSession = alarmSessionCounterState.value
                                    val allTargetIds = uiState.medicinesList.map { it.first.entryId }.ifEmpty { currentEntryIds }.filter { it.isNotEmpty() }.distinct()
                                    alarmViewModel.snoozeCohort(allTargetIds, minutes, currentMedName) {
                                        dismissAction(capturedSession, allTargetIds)
                                    }
                                }
                            },
                            onSkipAction = { reason ->
                                if (submitLock.compareAndSet(false, true)) {
                                    isActionSubmitting = true
                                    // Guard: Stop alarm audio immediately on skip to prevent sound continuing during IO write
                                    stopAlarm()
                                    // Guard: Scope skip cohort strictly to active user's medicines list to prevent multi-profile contamination (#BUG-ALARM-ISOLATE)
                                    val capturedSession = alarmSessionCounterState.value
                                    val allTargetIds = uiState.medicinesList.map { it.first.entryId }.ifEmpty { currentEntryIds }.filter { it.isNotEmpty() }.distinct()
                                    alarmViewModel.skipCohort(allTargetIds, reason) {
                                        dismissAction(capturedSession, allTargetIds)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    private fun setupWindowFlags() {
        // Guard: Display activity over lockscreen and turn display on without dismissing keyguard prematurely (#BUG-ALARM-SCREAMING-LOCKSCREEN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.apply {
            addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
            )
            // Guard: Never add FLAG_DISMISS_KEYGUARD in window setup; keyguard must stay secured until user explicitly authenticates (#BUG-ALARM-SCREAMING-LOCKSCREEN)
            clearFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        }
    }

    fun stopAlarm() {
        runCatching { alarmViewModel.cancelPendingPlayback() }
        AlarmAudioPlayer.stop()
        // Guard: Clear tracked cohort entry IDs when AlarmActivity halts playback so subsequent heads-up notifications are not blocked from stopping audio
        activeAudioEntryIds = emptySet()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    // Silence alarm audio immediately when physical volume keys are pressed
                    stopAlarm()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        super.onDestroy()
        legacyScreenOffReceiver?.let { receiver ->
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
            legacyScreenOffReceiver = null
        }
        // Guard: Only silence playback when this dying instance is still the active owner and not undergoing config-change recreation
        val isActiveOwner = activeInstance?.get() == this
        if (isActiveOwner) {
            if (!isChangingConfigurations) {
                stopAlarm()
            }
            activeInstance = null
        }
    }
}
