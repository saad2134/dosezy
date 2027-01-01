/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.dosezy.MainActivity
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.getLocalizedDosageDisplay
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.utils.TimeCalculationUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Coordination manager for the ADHD intake countdown timer with re-alert safeguard.
 * When enabled, tapping Take initiates a countdown buffer instead of immediately writing intake to Room.
 * If unconfirmed when the timer expires, Dosezy re-alerts the user.
 */
object IntakeSafeguardManager {

    private const val TAG = "IntakeSafeguardManager"
    private const val PREFS_SAFEGUARD = "dosezy_intake_safeguard"
    const val INTAKE_NOTIFICATION_BASE_ID = 900000

    const val ACTION_INTAKE_CONFIRM = "com.example.dosezy.INTAKE_CONFIRM_ACTION"
    const val ACTION_INTAKE_EXTEND = "com.example.dosezy.INTAKE_EXTEND_ACTION"
    const val ACTION_INTAKE_CANCEL = "com.example.dosezy.INTAKE_CANCEL_ACTION"

    data class IntakeCountdownState(
        val entryId: String,
        val entryIds: List<String>,
        val medicineName: String,
        val medicineNames: List<String>,
        val scheduledTime: String,
        val startTimestamp: Long,
        val targetTimestamp: Long,
        val totalDurationSeconds: Int,
        val userId: String? = null,
        val notes: String? = null,
        val customTakenAt: String? = null
    )

    enum class CountdownEndReason {
        CONFIRMED,
        CANCELLED,
        EXPIRED,
        PREEMPTED
    }

    private val _activeCountdown = MutableStateFlow<IntakeCountdownState?>(null)
    val activeCountdown: StateFlow<IntakeCountdownState?> = _activeCountdown.asStateFlow()
    // Guard: Serialize concurrent confirmIntake invocations on Dispatchers.IO so only the first caller consumes active countdown (#27)
    private val confirmMutex = Mutex()

    // Guard: Record exact per-entry countdown termination cause so AlarmActivity never relies on clock heuristics to distinguish expiry from Cancel or preemption
    private val endReasonsByEntryId = java.util.concurrent.ConcurrentHashMap<String, CountdownEndReason>()

    fun getLastEndReason(entryIds: Collection<String>): CountdownEndReason? =
        entryIds.firstNotNullOfOrNull { endReasonsByEntryId[it] }

    // Guard: Track recently fired (entryId, targetTimestamp) expirations and in-flight IO callbacks so Application.onCreate + BroadcastReceiver never double-trigger or release WakeLocks prematurely
    private var lastExpiredSignature: String? = null
    private var lastExpiredElapsedAt: Long = 0L
    private val inFlightSignatures = mutableSetOf<String>()
    private val pendingCallbacksBySignature = mutableMapOf<String, MutableList<() -> Unit>>()

    /**
     * Returns entry IDs actively protected by a live or in-flight-expiring safeguard countdown
     * so background missed-dose sweepers do not mark them MISSED mid-countdown (#BUG-SAFEGUARD-AUTOMISS).
     */
    fun getProtectedEntryIds(context: Context): Set<String> {
        val state = _activeCountdown.value ?: restoreState(context) ?: return emptySet()
        return if (System.currentTimeMillis() < state.targetTimestamp + 5_000L) {
            (state.entryIds + state.entryId).filter { it.isNotBlank() }.toSet()
        } else {
            emptySet()
        }
    }

    /**
     * Populates [_activeCountdown] synchronously from SharedPreferences without touching SQLite
     * or AlarmManager IPC, so Application.onCreate() avoids Main-thread I/O blocking.
     */
    fun restoreInMemoryStateIfActive(context: Context) {
        val state = restoreState(context) ?: return
        if (System.currentTimeMillis() < state.targetTimestamp) {
            _activeCountdown.value = state
        }
    }

    fun initialize(context: Context, forceExpiredExecution: Boolean = false) {
        val state = restoreState(context)
        if (state != null) {
            val now = System.currentTimeMillis()
            if (now >= state.targetTimestamp) {
                // Guard: Execute immediately on boot/package-replace/system reschedule even within 5s window since AlarmManager alarms may be cleared
                if (forceExpiredExecution || now - state.targetTimestamp >= 5_000L) {
                    // Guard: Align in-memory active state with persisted state before expiring so superseded-check uses authoritative disk targetTimestamp
                    _activeCountdown.value = state
                    // Guard: Pass persisted targetTimestamp so cold-start initialize() and Receiver broadcast share the same deduplication signature
                    handleCountdownExpired(
                        context = context,
                        entryId = state.entryId,
                        medicineName = state.medicineName,
                        entryIds = state.entryIds,
                        medicineNames = state.medicineNames,
                        scheduledTime = state.scheduledTime,
                        userId = state.userId,
                        targetTimestamp = state.targetTimestamp
                    )
                } else {
                    // Guard: Keep in-memory countdown populated during <5s AlarmManager delivery slack so HomeScreen countdown card stays visible (#BUG-SAFEGUARD-SLACK)
                    _activeCountdown.value = state
                }
            } else {
                _activeCountdown.value = state
                // Guard: Re-arm exact AlarmManager wakeup and restore shade notification on device boot/restart to prevent dropping safeguard alarm (#BUG-SAFEGUARD-BOOT-RESTORE)
                val scheduler = AlarmScheduler(context)
                scheduler.scheduleIntakeSafeguardAlarm(
                    entryId = state.entryId,
                    triggerTime = state.targetTimestamp,
                    medicineName = state.medicineName,
                    entryIds = ArrayList(state.entryIds),
                    medicineNames = ArrayList(state.medicineNames),
                    scheduledTime = state.scheduledTime,
                    userId = state.userId
                )
                showIntakeNotification(context, state)
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            }
        }
    }

    fun startCountdown(
        context: Context,
        entryId: String,
        entryIds: List<String>,
        medicineName: String,
        medicineNames: List<String>,
        scheduledTime: String,
        durationSeconds: Int,
        userId: String? = null,
        notes: String? = null,
        customTakenAt: String? = null
    ): IntakeCountdownState {
        val scheduler = AlarmScheduler(context)

        val allTargetIds = if (entryIds.isEmpty()) listOf(entryId) else entryIds.distinct()
        // Guard: Preserve 1:1 non-distinct medicineNames alignment with allTargetIds so reconcileCountdown() removes individual resolved drugs cleanly
        val alignedMedicineNames = when {
            medicineNames.size == allTargetIds.size -> medicineNames
            medicineNames.isEmpty() -> List(allTargetIds.size) { medicineName }
            else -> medicineNames
        }

        // Guard: Mark preempted entries before starting replacement countdown and clear stale reasons for newly buffered entries
        val priorState = _activeCountdown.value ?: restoreState(context)
        val targetSet = allTargetIds.toSet()
        val hasPreemptedSibling = priorState != null && (priorState.entryId != entryId || priorState.entryIds.any { it !in targetSet })
        if (hasPreemptedSibling && priorState != null) {
            priorState.entryIds.filterNot { it in targetSet }.forEach { preemptedId ->
                endReasonsByEntryId[preemptedId] = CountdownEndReason.PREEMPTED
            }
            if (priorState.entryId != entryId) {
                scheduler.cancelIntakeSafeguardAlarm(priorState.entryId)
                dismissIntakeNotification(context, priorState.entryId)
            }
        }
        allTargetIds.forEach { endReasonsByEntryId.remove(it) }

        // Guard: Cancel active nagging reminders and snooze alarms across all entries in the cohort so alarms do not ring over the user during the countdown buffer
        allTargetIds.forEach { id ->
            scheduler.cancelNagging(id)
            scheduler.cancelSnooze(id)
        }

        // Guard: Silence active alarm audio across cohort entries when starting countdown buffer
        AlarmAudioPlayer.stop()

        val now = System.currentTimeMillis()
        // Guard: Clamp countdown duration (10..3600 seconds) to prevent non-positive countdown buffer or immediate alarm re-alert (#BUG-SAFEGUARD-DURATION-BOUNDS)
        val safeDuration = durationSeconds.coerceIn(10, 3600)
        val target = now + (safeDuration * 1000L)
        val state = IntakeCountdownState(
            entryId = entryId,
            entryIds = allTargetIds,
            medicineName = medicineName,
            medicineNames = alignedMedicineNames,
            scheduledTime = scheduledTime,
            startTimestamp = now,
            targetTimestamp = target,
            totalDurationSeconds = safeDuration,
            userId = userId,
            notes = notes,
            customTakenAt = customTakenAt
        )

        saveState(context, state)
        _activeCountdown.value = state

        if (hasPreemptedSibling && priorState != null) {
            CoroutineScope(Dispatchers.IO).launch {
                restorePendingReminders(context, priorState, targetSet)
            }
        }

        // Guard: Schedule exact re-alert alarm via AlarmManager in case the user leaves the app or puts phone to sleep (#104)
        scheduler.scheduleIntakeSafeguardAlarm(
            entryId = entryId,
            triggerTime = target,
            medicineName = medicineName,
            entryIds = ArrayList(state.entryIds),
            medicineNames = ArrayList(state.medicineNames),
            scheduledTime = scheduledTime,
            userId = state.userId
        )

        showIntakeNotification(context, state)
        Log.d(TAG, "Started intake countdown for $medicineName ($durationSeconds s, target: $target)")
        return state
    }

    fun extendCountdown(context: Context, additionalSeconds: Int = 60): IntakeCountdownState? {
        val current = _activeCountdown.value ?: restoreState(context) ?: return null
        // Guard: Anchor extension from max(current target, now) so Doze-delayed expired countdowns still extend forward into the future
        val newTarget = maxOf(current.targetTimestamp, System.currentTimeMillis()) + (additionalSeconds * 1000L)
        val newDuration = current.totalDurationSeconds + additionalSeconds
        val updated = current.copy(
            targetTimestamp = newTarget,
            totalDurationSeconds = newDuration
        )

        saveState(context, updated)
        _activeCountdown.value = updated

        // Guard: Reschedule exact re-alert alarm with extended target timestamp
        val scheduler = AlarmScheduler(context)
        scheduler.cancelIntakeSafeguardAlarm(current.entryId)
        scheduler.scheduleIntakeSafeguardAlarm(
            entryId = current.entryId,
            triggerTime = newTarget,
            medicineName = current.medicineName,
            entryIds = ArrayList(current.entryIds),
            medicineNames = ArrayList(current.medicineNames),
            scheduledTime = current.scheduledTime,
            userId = current.userId
        )

        showIntakeNotification(context, updated)
        Log.d(TAG, "Extended intake countdown by $additionalSeconds s (new target: $newTarget)")
        return updated
    }

    suspend fun confirmIntake(
        context: Context,
        database: DosezyDatabase,
        ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
    ): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + ioDispatcher) {
        confirmMutex.withLock {
            val current = _activeCountdown.value ?: restoreState(context) ?: return@withLock false

            // Guard: Cancel the exact safeguard re-alert alarm and clear notification on confirmed intake inside NonCancellable so tab navigation cannot abort Room persistence
            current.entryIds.forEach { endReasonsByEntryId[it] = CountdownEndReason.CONFIRMED }
            endReasonsByEntryId[current.entryId] = CountdownEndReason.CONFIRMED
            val scheduler = AlarmScheduler(context)
            scheduler.cancelIntakeSafeguardAlarm(current.entryId)
            dismissIntakeNotification(context, current.entryId)
            clearState(context)
            _activeCountdown.value = null

            val scheduleRepository = ScheduleRepository(database).apply {
                this.ioDispatcher = ioDispatcher
            }
            val recordedTime = current.customTakenAt?.let {
                runCatching { LocalDateTime.parse(it, DateTimeFormatter.ISO_LOCAL_DATE_TIME) }.getOrNull()
            } ?: LocalDateTime.now()
            val takenAt = recordedTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

            current.entryIds.forEach { id ->
                val entry = database.scheduleDao().getScheduleEntryById(id)
                val user = entry?.let { database.userDao().getUserByIdDirect(it.userId) }
                val lateAfter = user?.lateAfterMinutes ?: 180
                val status = if (entry != null && TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, recordedTime, lateAfter)) {
                    "TAKEN_LATE"
                } else {
                    "TAKEN_ON_TIME"
                }
                Log.d(TAG, "Recording confirmed dose intake ($status) for entry: $id")
                // Guard: Pass context with syncSlotNotification = false so stock deduction triggers refill notification while intermediate slot synchronization is deferred (#BUG-01)
                scheduleRepository.recordDoseTaken(id, status, takenAt, context, current.notes, syncSlotNotification = false)
                scheduler.cancelNagging(id)
                scheduler.cancelSnooze(id)
            }

            // Guard: Reconcile slot notifications and disarm alarms for every distinct profile and slot across entryIds to prevent leaking non-primary slot notifications and alarms (#BUG-SAFEGUARD-MULTI-SLOT)
            try {
                val entries = current.entryIds.mapNotNull { database.scheduleDao().getScheduleEntryById(it) }
                val distinctSlots = entries.distinctBy { Pair(it.userId, it.scheduledDateTime.withSecond(0).withNano(0)) }
                if (distinctSlots.isNotEmpty()) {
                    distinctSlots.forEach { slotEntry ->
                        scheduleRepository.syncSlotNotificationAndAlarms(slotEntry.entryId, slotEntry, context)
                    }
                } else {
                    val anchorEntry = database.scheduleDao().getScheduleEntryById(current.entryId)
                    if (anchorEntry != null) {
                        scheduleRepository.syncSlotNotificationAndAlarms(current.entryId, anchorEntry, context)
                    } else {
                        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        current.entryIds.forEach { id -> nManager?.cancel(id.hashCode()) }
                        nManager?.cancel(current.entryId.hashCode())
                        com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error finalizing cohort notifications and widget update: ${e.message}", e)
            }

            true
        }
    }

    // Guard: Provide restoreReminderIfPending option so user-initiated countdown cancellations restore pending reminder notifications and re-arm nagging alarms (#BUG-SAFEGUARD-CANCEL-RESTORE)
    fun cancelCountdown(
        context: Context,
        restoreReminderIfPending: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val current = _activeCountdown.value ?: restoreState(context)
        if (current != null) {
            current.entryIds.forEach { endReasonsByEntryId[it] = CountdownEndReason.CANCELLED }
            endReasonsByEntryId[current.entryId] = CountdownEndReason.CANCELLED
            val scheduler = AlarmScheduler(context)
            scheduler.cancelIntakeSafeguardAlarm(current.entryId)
            dismissIntakeNotification(context, current.entryId)
        }
        clearState(context)
        _activeCountdown.value = null
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
        } catch (_: Exception) {}
        Log.d(TAG, "Cancelled intake countdown")

        // Guard: Re-post reminder notifications and re-arm nagging alarms for remaining pending medicines when countdown is cancelled by user (#BUG-SAFEGUARD-CANCEL-RESTORE)
        if (restoreReminderIfPending && current != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    restorePendingReminders(context, current)
                } finally {
                    onComplete?.invoke()
                }
            }
        } else {
            onComplete?.invoke()
        }
    }

    internal suspend fun restorePendingReminders(
        context: Context,
        current: IntakeCountdownState,
        excludedEntryIds: Set<String> = emptySet()
    ) {
        try {
            val activeCountdownIds = _activeCountdown.value?.entryIds?.toSet().orEmpty()
            val allExcluded = excludedEntryIds + activeCountdownIds
            val db = DosezyDatabase.getInstance(context)
            val candidateEntries = current.entryIds.filterNot { it in allExcluded }.mapNotNull { id ->
                db.scheduleDao().getScheduleEntryById(id)
            }.filter { it.status == MedicationStatus.PENDING }

            if (candidateEntries.isNotEmpty()) {
                val primary = candidateEntries.first()
                // Guard: Reconcile sibling pending entries in the same slot excluding currently buffered countdown entries so same-slot preemption never re-arms nagging over the new buffer
                val slotMillis = primary.scheduledDateTime.withSecond(0).withNano(0)
                    .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                val slotPending = db.scheduleDao().getScheduleForDateRangeDirect(
                    primary.userId,
                    slotMillis,
                    slotMillis + 59999L
                ).filter { !it.entryId.startsWith("PRN_") && it.status == MedicationStatus.PENDING && it.entryId !in allExcluded }
                val pendingEntries = (candidateEntries + slotPending).distinctBy { it.entryId }

                // Guard: Exclude archived medicines FIRST so an archived primary entry never blocks active sibling reminders or notifications (#BUG-ARCHIVED-COHORT)
                val activeEntries = pendingEntries.filter { e ->
                    val m = db.medicineDao().getMedicineByIdDirect(e.medicineId)
                    m != null && !m.isArchived
                }
                if (activeEntries.isEmpty()) {
                    return
                }
                val activePrimary = activeEntries.first()
                val user = db.userDao().getUserByIdDirect(activePrimary.userId)
                val now = java.time.LocalDateTime.now()
                // Guard: Never post premature shade reminder or nagging alarms when cancelling safeguard for a future dose scheduled later today
                if (activePrimary.scheduledDateTime.isAfter(now)) {
                    return
                }
                val targetLanguage = user?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, targetLanguage)
                val activeMedDetails = activeEntries.mapNotNull { e ->
                    val m = db.medicineDao().getMedicineByIdDirect(e.medicineId) ?: return@mapNotNull null
                    // Guard: Format restored notification dosage with target profile localizedContext and full scheduledDateTime
                    val dose = m.getLocalizedDosageDisplay(
                        context = localizedContext,
                        time = e.scheduledDateTime.toLocalTime(),
                        dosageOverride = e.dosage,
                        dateTime = e.scheduledDateTime
                    )
                    Pair(m.medicationName, dose)
                }
                // Guard: Keep 1:1 non-distinct name alignment with activeEntryIds so cancelSnooze/cancelNagging never loses names on duplicate meds
                val activeMedicineNames = ArrayList(activeMedDetails.map { it.first })
                val distinctNames = activeMedicineNames.distinct()
                val effectiveName = if (distinctNames.isNotEmpty()) {
                    distinctNames.joinToString(", ")
                } else {
                    current.medicineName
                }
                val activeEntryIds = ArrayList(activeEntries.map { it.entryId })
                val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                val isAlarmMode = activeEntries.any { e ->
                    val m = db.medicineDao().getMedicineByIdDirect(e.medicineId)
                    val effectiveType = m?.reminderType ?: defaultReminderType
                    effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                }

                MedicineAlarmReceiver.updateCohortNotification(
                    context = context,
                    entryId = activePrimary.entryId,
                    entryIds = activeEntryIds,
                    medicineName = effectiveName,
                    medicineNames = activeMedicineNames,
                    medicineDetails = activeMedDetails,
                    scheduledTime = current.scheduledTime,
                    snoozeMinutes = user?.snoozeDuration ?: 10,
                    userId = activePrimary.userId,
                    userLanguage = user?.language,
                    isAlarmMode = isAlarmMode
                )

                // Guard: Re-arm nagging reminder only if cancelled dose has not exceeded missed threshold and is past due (#BUG-SAFEGUARD-CANCEL-OVERDUE)
                val isMissed = user != null && com.example.dosezy.utils.TimeCalculationUtils.isMissed(
                    activePrimary.scheduledDateTime,
                    now,
                    user.missedAfterMinutes
                )
                if (user != null && user.naggingRemindersEnabled && !isMissed && activePrimary.scheduledDateTime.isBefore(now)) {
                    val scheduler = AlarmScheduler(context)
                    scheduler.scheduleNaggingReminder(
                        entryId = activePrimary.entryId,
                        minutes = user.naggingIntervalMinutes,
                        medicineName = effectiveName,
                        naggingCount = 1,
                        entryIds = activeEntryIds,
                        medicineNames = activeMedicineNames,
                        scheduledTime = current.scheduledTime,
                        userId = activePrimary.userId
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error restoring reminder notification for cancelled intake safeguard", e)
        }
    }

    // Guard: Reconcile active intake countdown when individual cohort members are resolved to prevent cancelling countdown for remaining pending medicines (#BUG-SAFEGUARD-PARTIAL-COHORT)
    fun reconcileCountdown(context: Context, resolvedEntryIds: List<String>) {
        val current = _activeCountdown.value ?: restoreState(context) ?: return
        if (resolvedEntryIds.none { current.entryIds.contains(it) || it == current.entryId }) {
            return
        }
        val remainingIds = current.entryIds.filterNot { resolvedEntryIds.contains(it) }
        if (remainingIds.isEmpty()) {
            cancelCountdown(context)
            return
        }

        val remainingMedNames = if (current.medicineNames.size == current.entryIds.size) {
            current.entryIds.indices
                .filter { !resolvedEntryIds.contains(current.entryIds[it]) }
                .map { current.medicineNames[it] }
        } else {
            current.medicineNames
        }.ifEmpty { listOf(current.medicineName) }
        val newPrimary = remainingIds.first()
        val newMedName = remainingMedNames.distinct().joinToString(", ")

        // Guard: Resolve user ID for new primary entry to preserve profile isolation when cohort entries cross user profiles (#BUG-SAFEGUARD-PROFILE-RECONCILE)
        val resolvedUserId = try {
            kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                kotlinx.coroutines.withTimeoutOrNull(500L) {
                    val db = DosezyDatabase.getInstance(context)
                    db.scheduleDao().getScheduleEntryById(newPrimary)?.userId
                }
            }
        } catch (_: Exception) { null } ?: current.userId

        val updatedState = current.copy(
            entryId = newPrimary,
            entryIds = remainingIds,
            medicineName = newMedName,
            medicineNames = remainingMedNames,
            userId = resolvedUserId
        )
        saveState(context, updatedState)
        _activeCountdown.value = updatedState

        try {
            val scheduler = AlarmScheduler(context)
            if (current.entryId != newPrimary) {
                scheduler.cancelIntakeSafeguardAlarm(current.entryId)
                dismissIntakeNotification(context, current.entryId)
            }
            // Guard: Always update AlarmManager PendingIntent extras even when primary ID is unchanged so snoozed siblings are not re-alerted
            scheduler.scheduleIntakeSafeguardAlarm(
                entryId = newPrimary,
                triggerTime = current.targetTimestamp,
                medicineName = newMedName,
                entryIds = ArrayList(remainingIds),
                medicineNames = ArrayList(remainingMedNames),
                scheduledTime = current.scheduledTime,
                userId = resolvedUserId
            )
            showIntakeNotification(context, updatedState)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating safeguard alarm or notification during reconcile: ${e.message}", e)
        }

        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
        } catch (_: Exception) {}
        Log.d(TAG, "Reconciled intake countdown: removed $resolvedEntryIds, remaining: $remainingIds (newPrimary=$newPrimary)")
    }

    fun handleCountdownExpired(
        context: Context,
        entryId: String,
        medicineName: String,
        entryIds: List<String>?,
        medicineNames: List<String>?,
        scheduledTime: String?,
        userId: String? = null,
        targetTimestamp: Long = 0L,
        onComplete: (() -> Unit)? = null
    ) {
        // Guard: Include targetTimestamp in deduplication signature so consecutive 10s safeguard restarts never collide within the 10s window
        val signature = "$entryId|${scheduledTime ?: ""}|${userId ?: ""}|$targetTimestamp"
        val nowMs = System.currentTimeMillis()
        var shouldInvokeOnCompleteNow = false
        synchronized(this) {
            if (lastExpiredSignature == signature && nowMs - lastExpiredElapsedAt < 10_000L) {
                if (signature in inFlightSignatures) {
                    if (onComplete != null) {
                        pendingCallbacksBySignature.getOrPut(signature) { mutableListOf() }.add(onComplete)
                    }
                } else {
                    shouldInvokeOnCompleteNow = true
                }
                return@synchronized
            }
            lastExpiredSignature = signature
            lastExpiredElapsedAt = nowMs
            inFlightSignatures.add(signature)
            if (onComplete != null) {
                pendingCallbacksBySignature.getOrPut(signature) { mutableListOf() }.add(onComplete)
            }
        }
        if (shouldInvokeOnCompleteNow) {
            onComplete?.invoke()
            return
        }

        // Guard: Verify countdown ownership and explicit AlarmManager targetTimestamp BEFORE dismissing shared notification ID so extended/restarted timers are never wiped by an earlier in-flight broadcast
        val currentActive = _activeCountdown.value ?: restoreState(context)
        val isDifferentCohort = currentActive != null && currentActive.entryId != entryId && !currentActive.entryIds.contains(entryId)
        val isExtendedOrSuperseded = currentActive != null &&
            targetTimestamp > 0L &&
            targetTimestamp < currentActive.targetTimestamp - 1_000L
        if (isDifferentCohort || isExtendedOrSuperseded) {
            val callbacksToNotify = synchronized(this) {
                inFlightSignatures.remove(signature)
                pendingCallbacksBySignature.remove(signature).orEmpty()
            }
            callbacksToNotify.forEach { try { it.invoke() } catch (_: Exception) {} }
            return
        }

        // Guard: Record EXPIRED before clearing _activeCountdown so observers read the deterministic termination reason synchronously
        (currentActive?.entryIds ?: entryIds ?: listOf(entryId)).forEach {
            endReasonsByEntryId[it] = CountdownEndReason.EXPIRED
        }
        endReasonsByEntryId[entryId] = CountdownEndReason.EXPIRED
        dismissIntakeNotification(context, entryId)
        if (currentActive != null) {
            clearState(context)
            _activeCountdown.value = null
        }

        val workWakeLock = try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Dosezy:IntakeSafeguardWorkWakeLock")?.apply {
                acquire(30 * 1000L)
            }
        } catch (_: Exception) { null }

        // Trigger the re-alert via MedicineAlarmReceiver
        CoroutineScope(Dispatchers.IO).launch {
            if (currentActive != null) {
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
                } catch (_: Exception) {}
            }
            try {
                val db = DosezyDatabase.getInstance(context)
                val allTargetIds = if (!entryIds.isNullOrEmpty()) entryIds else listOf(entryId)
                // Guard: Distinguish DB lookup failure from deleted/taken/skipped entries so expired safeguard never re-alerts resolved or deleted doses (#BUG-SAFEGUARD-PHANTOM)
                var dbLookupFailed = false
                val fetchedEntries = try {
                    allTargetIds.mapNotNull { db.scheduleDao().getScheduleEntryById(it) }
                } catch (_: Exception) {
                    dbLookupFailed = true
                    emptyList()
                }
                val validPendingEntries = fetchedEntries
                    .filter { it.status == com.example.dosezy.data.model.MedicationStatus.PENDING || it.status == com.example.dosezy.data.model.MedicationStatus.MISSED }

                // Guard: Partition unconfirmed entries by profile so each patient receives isolated re-alert with their own settings (#BUG-SAFEGUARD-MULTIUSER)
                if (validPendingEntries.isNotEmpty()) {
                    val entriesByUser = validPendingEntries.groupBy { it.userId }
                    entriesByUser.forEach { (entryUserId, userEntries) ->
                        val activeEntries = userEntries.filter { e ->
                            val m = db.medicineDao().getMedicineByIdDirect(e.medicineId)
                            m != null && !m.isArchived
                        }
                        if (activeEntries.isEmpty()) return@forEach
                        val activePrimary = activeEntries.first()
                        val activeEntryIds = ArrayList(activeEntries.map { it.entryId })
                        // Guard: Keep 1:1 per-entry name list aligned with activeEntryIds while deduplicating summary string
                        val activeNames = ArrayList(activeEntries.mapNotNull { e ->
                            db.medicineDao().getMedicineByIdDirect(e.medicineId)?.medicationName
                        }.ifEmpty { if (!medicineNames.isNullOrEmpty()) medicineNames else listOf(medicineName) })
                        val distinctNames = activeNames.distinct()
                        val effectiveName = if (distinctNames.isNotEmpty()) distinctNames.joinToString(", ") else medicineName
                        Log.d(TAG, "Safeguard timer expired for unconfirmed entries: $activeEntryIds (user: $entryUserId); re-alerting user")
                        val user = db.userDao().getUserByIdDirect(entryUserId)
                        val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                        // Guard: Respect per-medicine reminderType overrides across cohort so critical medications trigger full alarms on safeguard expiry (#111)
                        val isAlarmMode = activeEntries.any { e ->
                            val m = db.medicineDao().getMedicineByIdDirect(e.medicineId)
                            val effectiveType = m?.reminderType ?: defaultReminderType
                            effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                        }
                        MedicineAlarmReceiver.triggerReAlert(
                            context = context,
                            entryId = activePrimary.entryId,
                            medicineName = effectiveName,
                            entryIds = activeEntryIds,
                            medicineNames = activeNames,
                            scheduledTime = scheduledTime,
                            user = user,
                            isAlarmModeOverride = isAlarmMode
                        )
                    }
                } else if (dbLookupFailed && !userId.isNullOrBlank()) {
                    // Guard: Fall back only when DB lookup failed AND user profile still exists
                    val user = db.userDao().getUserByIdDirect(userId)
                    if (user != null) {
                        MedicineAlarmReceiver.triggerReAlert(
                            context = context,
                            entryId = entryId,
                            medicineName = medicineName,
                            entryIds = if (!entryIds.isNullOrEmpty()) ArrayList(entryIds) else arrayListOf(entryId),
                            medicineNames = if (!medicineNames.isNullOrEmpty()) ArrayList(medicineNames) else arrayListOf(medicineName),
                            scheduledTime = scheduledTime,
                            user = user
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling expired intake safeguard", e)
            } finally {
                // Guard: Release work WakeLock and invoke all queued onComplete callbacks (including any deduplicated receiver calls that arrived mid-flight)
                try {
                    workWakeLock?.let { if (it.isHeld) it.release() }
                } catch (_: Exception) {}
                val callbacksToNotify = synchronized(this@IntakeSafeguardManager) {
                    inFlightSignatures.remove(signature)
                    pendingCallbacksBySignature.remove(signature).orEmpty()
                }
                callbacksToNotify.forEach { cb ->
                    try { cb.invoke() } catch (_: Exception) {}
                }
            }
        }
    }

    fun showIntakeNotification(context: Context, state: IntakeCountdownState) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        MedicineAlarmReceiver.createNotificationChannels(context)

        // Guard: Route notification click directly to Home screen with target entry ID and scheduled time (#137)
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "home")
            putExtra("target_entry_id", state.entryId)
            putExtra("target_time", state.scheduledTime)
            // Guard: Attach target user ID so clicking intake safeguard notification switches to correct profile
            state.userId?.let { putExtra("switch_to_user_id", it) }
        }
        // Guard: Use suffixed string hashes instead of linear +4001..+4004 offsets to prevent requestCode collisions across 1-minute-apart entries
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            "${state.entryId}_safeguard_content".hashCode(),
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val confirmIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_INTAKE_CONFIRM
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, state.entryId)
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, ArrayList(state.entryIds))
        }
        val confirmPendingIntent = PendingIntent.getBroadcast(
            context,
            "${state.entryId}_safeguard_confirm".hashCode(),
            confirmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val extendIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_INTAKE_EXTEND
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, state.entryId)
        }
        val extendPendingIntent = PendingIntent.getBroadcast(
            context,
            "${state.entryId}_safeguard_extend".hashCode(),
            extendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_INTAKE_CANCEL
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, state.entryId)
        }
        val cancelPendingIntent = PendingIntent.getBroadcast(
            context,
            "${state.entryId}_safeguard_cancel".hashCode(),
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Guard: Resolve profile or app language context and lockscreen privacy settings so countdown shade matches target profile (#BUG-INTAKE-LOCALE)
        val targetUser = state.userId?.let { uid ->
            try {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(500L) {
                        DosezyDatabase.getInstance(context).userDao().getUserByIdDirect(uid)
                    }
                }
            } catch (_: Exception) { null }
        }
        val targetLanguage = targetUser?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, targetLanguage)

        val prefs = context.getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        // Guard: Check target user profile lockscreenDetailsEnabled; fallback to global preference if profile not resolved to prevent medicine leak on locked screens (#BUG-LOCKSCREEN-MULTIUSER)
        val allowLockscreenDetails = targetUser?.lockscreenDetailsEnabled
            ?: prefs.getBoolean("lockscreen_details_enabled", true)

        val iconStyle = MedicineAlarmReceiver.resolveNotificationIconStyle(context, targetUser)

        // Guard: Use setUsesChronometer and setChronometerCountDown so Android natively counts down in shade without continuous waking
        val builder = NotificationCompat.Builder(localizedContext, MedicineAlarmReceiver.CHANNEL_ID)
            .apply {
                MedicineAlarmReceiver.applyNotificationIcons(this, context, iconStyle)
            }
            .setContentTitle(localizedContext.getString(R.string.notif_intake_in_progress_title))
            .setContentText(localizedContext.getString(R.string.notif_intake_in_progress_desc, state.medicineName))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)

        // Guard: Mask sensitive medication name in progress countdown on locked screen unless user permitted details (#HIPAA, #GDPR)
        if (allowLockscreenDetails) {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            val publicSafeguard = NotificationCompat.Builder(localizedContext, MedicineAlarmReceiver.CHANNEL_ID)
                .apply {
                    MedicineAlarmReceiver.applyNotificationIcons(this, context, iconStyle)
                }
                .setContentTitle(localizedContext.getString(R.string.app_name))
                .setContentText(localizedContext.getString(R.string.notif_intake_in_progress_title))
                .build()
            builder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicSafeguard)
        }
            .setContentIntent(contentPendingIntent)
            .setWhen(state.targetTimestamp)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .addAction(
                android.R.drawable.ic_menu_agenda,
                localizedContext.getString(R.string.notif_intake_action_confirm),
                confirmPendingIntent
            )
            .addAction(
                android.R.drawable.ic_input_add,
                localizedContext.getString(R.string.notif_intake_action_extend),
                extendPendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                localizedContext.getString(R.string.notif_intake_action_cancel),
                cancelPendingIntent
            )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setChronometerCountDown(true)
        }

        notificationManager.notify(INTAKE_NOTIFICATION_BASE_ID, builder.build())
    }

    fun dismissIntakeNotification(context: Context, @Suppress("UNUSED_PARAMETER") entryId: String = "") {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            notificationManager.cancel(INTAKE_NOTIFICATION_BASE_ID)
        } catch (_: Exception) {}
    }

    private fun saveState(context: Context, state: IntakeCountdownState) {
        val prefs = context.getSharedPreferences(PREFS_SAFEGUARD, Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString("entry_id", state.entryId)
            .putString("entry_ids", state.entryIds.joinToString(","))
            .putString("med_name", state.medicineName)
            .putString("med_names", state.medicineNames.joinToString("|||"))
            .putString("scheduled_time", state.scheduledTime)
            .putLong("start_time", state.startTimestamp)
            .putLong("target_time", state.targetTimestamp)
            .putInt("duration_sec", state.totalDurationSeconds)
            .putString("user_id", state.userId)
        if (state.notes != null) {
            editor.putString("notes", state.notes)
        } else {
            editor.remove("notes")
        }
        if (state.customTakenAt != null) {
            editor.putString("custom_taken_at", state.customTakenAt)
        } else {
            editor.remove("custom_taken_at")
        }
        editor.apply()
    }

    // Guard: Expose persisted countdown state so lifecycle callers can check and clear background countdowns even if in-memory StateFlow was lost
    fun getPersistedState(context: Context): IntakeCountdownState? = restoreState(context)

    private fun restoreState(context: Context): IntakeCountdownState? {
        val prefs = context.getSharedPreferences(PREFS_SAFEGUARD, Context.MODE_PRIVATE)
        val entryId = prefs.getString("entry_id", null) ?: return null
        val entryIdsStr = prefs.getString("entry_ids", "") ?: ""
        val medName = prefs.getString("med_name", "") ?: ""
        val medNamesStr = prefs.getString("med_names", "") ?: ""
        val scheduledTime = prefs.getString("scheduled_time", "") ?: ""
        val startTime = prefs.getLong("start_time", 0L)
        val targetTime = prefs.getLong("target_time", 0L)
        val durationSec = prefs.getInt("duration_sec", 120)
        val userId = prefs.getString("user_id", null)
        val notes = prefs.getString("notes", null)
        val customTakenAt = prefs.getString("custom_taken_at", null)

        val entryIds = entryIdsStr.split(",").filter { it.isNotBlank() }
        val medNames = medNamesStr.split("|||").filter { it.isNotBlank() }

        return IntakeCountdownState(
            entryId = entryId,
            entryIds = if (entryIds.isEmpty()) listOf(entryId) else entryIds,
            medicineName = medName,
            medicineNames = if (medNames.isEmpty()) listOf(medName) else medNames,
            scheduledTime = scheduledTime,
            startTimestamp = startTime,
            targetTimestamp = targetTime,
            totalDurationSeconds = durationSec,
            userId = userId,
            notes = notes,
            customTakenAt = customTakenAt
        )
    }

    private fun clearState(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_SAFEGUARD, Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
    }
}
