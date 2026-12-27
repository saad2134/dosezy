// NotificationActionReceiver.kt
package com.example.dosezy.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.repository.ScheduleRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

class NotificationActionReceiver : BroadcastReceiver() {

    internal lateinit var database: DosezyDatabase

    companion object {
        private const val TAG = "NotificationActionReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        database = DosezyDatabase.getInstance(context)
        val action = intent?.action

        // Guard: Silence looping alarm audio, vibration, and WakeLock only when no AlarmActivity is active or swiped notification matches active alarm cohort
        if (action == MedicineAlarmReceiver.ACTION_DISMISS_ALARM) {
            val dismissedId = intent.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID)
            val dismissedIds = (intent.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS)
                ?: dismissedId?.let { arrayListOf(it) }
                ?: arrayListOf()).filter { it.isNotEmpty() }.distinct()
            if (!AlarmActivity.hasActiveAlarm() || dismissedIds.isEmpty() || AlarmActivity.stopActiveAlarmIfMatches(dismissedIds)) {
                AlarmAudioPlayer.stop()
                if (dismissedIds.isEmpty()) {
                    AlarmActivity.stopActiveAlarm()
                }
            }
            return
        }

        // Guard: Handle ADHD intake countdown safeguard notification interactions (#104)
        when (action) {
            IntakeSafeguardManager.ACTION_INTAKE_CONFIRM -> {
                runAsyncWithWakeLock(context, "Dosezy:NotifActionConfirmWakeLock") {
                    IntakeSafeguardManager.confirmIntake(context, database)
                    try {
                        com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
                    } catch (_: Exception) {}
                }
                return
            }
            IntakeSafeguardManager.ACTION_INTAKE_EXTEND -> {
                // Guard: Run extendCountdown under goAsync() and WakeLock on Dispatchers.IO to avoid main-thread Room/AlarmManager ANRs
                runAsyncWithWakeLock(context, "Dosezy:NotifActionExtendWakeLock") {
                    IntakeSafeguardManager.extendCountdown(context, 60)
                }
                return
            }
            IntakeSafeguardManager.ACTION_INTAKE_CANCEL -> {
                // Guard: Hold PARTIAL_WAKE_LOCK across goAsync() until reminder notification is restored (#BUG-SAFEGUARD-CANCEL-RESTORE)
                val pendingResult = try { goAsync() } catch (_: Exception) { null }
                val wakeLock = acquireTimedWakeLock(context, "Dosezy:NotifActionCancelWakeLock")
                IntakeSafeguardManager.cancelCountdown(context, restoreReminderIfPending = true) {
                    releaseWakeLock(wakeLock)
                    pendingResult?.finish()
                }
                return
            }
        }

        val entryId = intent?.getStringExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID)
        val entryIds = intent?.getStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS)
        val allIds = (entryIds ?: if (entryId != null) listOf(entryId) else emptyList()).filter { it.isNotEmpty() }.distinct()

        if (allIds.isNotEmpty()) {
            runAsyncWithWakeLock(context, "Dosezy:NotifActionWakeLock") {
                handleAction(context, action, allIds, entryId ?: allIds.first(), intent)
            }
        }
    }

    private fun acquireTimedWakeLock(context: Context, tag: String, timeoutMs: Long = 15_000L): PowerManager.WakeLock? {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)?.apply {
                acquire(timeoutMs)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseWakeLock(wakeLock: PowerManager.WakeLock?) {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock.release()
            }
        } catch (_: Exception) {}
    }

    private inline fun runAsyncWithWakeLock(
        context: Context,
        tag: String,
        crossinline block: suspend () -> Unit
    ) {
        // Guard: Hold PARTIAL_WAKE_LOCK around goAsync() Room/alarm IO so lock-screen notification taps finish before CPU Doze suspension
        val pendingResult = try { goAsync() } catch (_: Exception) { null }
        val wakeLock = acquireTimedWakeLock(context, tag)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                block()
            } catch (e: Exception) {
                Log.e(TAG, "Error handling notification action", e)
            } finally {
                releaseWakeLock(wakeLock)
                pendingResult?.finish()
            }
        }
    }

    internal suspend fun handleAction(
        context: Context,
        action: String?,
        allIds: List<String>,
        primaryEntryId: String,
        intent: Intent? = null
    ) {
        val scheduleRepository = ScheduleRepository(database)

        // Guard: Reconcile all pending sibling schedule entries in the same time slot to ensure 4+ medication cohorts are fully loaded (#115)
        val targetIds = allIds.toMutableList()
        val firstEntry = database.scheduleDao().getScheduleEntryById(primaryEntryId)
        if (firstEntry != null) {
            val slotMillis = firstEntry.scheduledDateTime.withSecond(0).withNano(0)
                .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val slotEntries = database.scheduleDao().getScheduleForDateRangeDirect(
                firstEntry.userId,
                slotMillis,
                slotMillis + 59999L
            ).filter { it.status == com.example.dosezy.data.model.MedicationStatus.PENDING && !it.entryId.startsWith("PRN_") }
            val existingSet = targetIds.toSet()
            for (sibling in slotEntries) {
                if (sibling.entryId !in existingSet) {
                    // Guard: Skip earlier-today pending entries for archived medicines so notification actions never take/deduct archived meds
                    val med = database.medicineDao().getMedicineByIdDirect(sibling.medicineId)
                    if (med != null && !med.isArchived) {
                        targetIds.add(sibling.entryId)
                    }
                }
            }
        }
        // Guard: Filter targetIds strictly to primaryEntry profile and actionable non-archived PENDING/MISSED entries (#BUG-RECEIVER-PROFILE-ISOLATION)
        val targetUserId = firstEntry?.userId
        val resolvedEntries = targetIds.distinct().mapNotNull { database.scheduleDao().getScheduleEntryById(it) }
        val finalAllIds = if (resolvedEntries.isNotEmpty()) {
            resolvedEntries
                .filter { targetUserId == null || it.userId == targetUserId }
                .filter { entry ->
                    val isPendingOrMissed = entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                        entry.status == com.example.dosezy.data.model.MedicationStatus.MISSED
                    if (!isPendingOrMissed) return@filter false
                    val med = database.medicineDao().getMedicineByIdDirect(entry.medicineId)
                    med != null && !med.isArchived
                }
                .map { it.entryId }
        } else {
            targetIds.distinct()
        }

        // Cancel notification for both Taken and Snooze actions (and dismiss stale notifications when no actionable entries remain)
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        notificationManager.cancel(primaryEntryId.hashCode())
        targetIds.forEach { id ->
            notificationManager.cancel(id.hashCode())
        }

        if (resolvedEntries.isNotEmpty() && finalAllIds.isEmpty()) {
            // Guard: Dismiss foreground alarm only if it owns this entry cohort so unrelated profile/slot alarms remain ringing
            AlarmActivity.stopActiveAlarmIfMatches(targetIds)
            return
        }

        // Guard: Stop active alarm sound and Activity only when the acted entry IDs match the ringing cohort
        AlarmActivity.stopActiveAlarmIfMatches(finalAllIds.ifEmpty { targetIds })

        val alarmScheduler = AlarmScheduler(context)
        finalAllIds.forEach { id ->
            alarmScheduler.cancelNagging(id)
            if (action == "TAKEN_ACTION") {
                // Guard: Cancel snooze alarm so taking medication prevents delayed phantom snooze triggers
                alarmScheduler.cancelSnooze(id)
            }
            if (action == "SNOOZE_ACTION") {
                // Guard: Cancel active intake safeguard alarm for each entry to prevent orphaned re-alerts after snoozing (#104)
                alarmScheduler.cancelIntakeSafeguardAlarm(id)
            }
        }

        when (action) {
            "TAKEN_ACTION" -> {
                val user = firstEntry?.let { database.userDao().getUserByIdDirect(it.userId) }

                // Guard: Only start intake countdown safeguard if not responding to an expired safeguard re-alert to prevent infinite notification loops (#104)
                val isIntakeReAlert = intent?.getBooleanExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_REALERT, false) ?: false
                if (user?.intakeSafeguardEnabled == true && !isIntakeReAlert) {
                    val medicineNames = finalAllIds.mapNotNull { id ->
                        val entry = database.scheduleDao().getScheduleEntryById(id)
                        val med = entry?.let { database.medicineDao().getMedicineByIdDirect(it.medicineId) }
                        med?.medicationName
                    }
                    val distinctNames = medicineNames.distinct()
                    val compositeMedName = if (distinctNames.size > 1) {
                        distinctNames.joinToString(", ")
                    } else {
                        distinctNames.firstOrNull() ?: "Medicine"
                    }
                    // Guard: Respect TimeFormat.SYSTEM and explicit 12h/24h choices consistently via TimeFormatUtils (#BUG-NOTIFICATION-HOUR12)
                    val is24 = com.example.dosezy.utils.TimeFormatUtils.is24Hour(user.timeFormat, context)
                    val timePattern = if (is24) "HH:mm" else "h:mm a"
                    // Guard: Derive locale from user's explicit profile language to ensure safeguard notification time matches profile locale (#BUG-NOTIF-LOCALE)
                    val targetLang = user.language
                    val locale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLang, context)
                    val scheduledTimeStr = intent?.getStringExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME)
                        ?.takeIf { it.isNotBlank() }
                        ?: firstEntry.scheduledDateTime.let { it.format(java.time.format.DateTimeFormatter.ofPattern(timePattern, locale)) }
                        ?: ""
                    val effectivePrimaryId = finalAllIds.firstOrNull() ?: primaryEntryId
                    IntakeSafeguardManager.startCountdown(
                        context = context,
                        entryId = effectivePrimaryId,
                        entryIds = finalAllIds,
                        medicineName = compositeMedName,
                        medicineNames = medicineNames,
                        scheduledTime = scheduledTimeStr,
                        durationSeconds = user.intakeCountdownSeconds,
                        userId = firstEntry.userId
                    )
                    Log.d(TAG, "Started intake countdown safeguard for ${finalAllIds.size} medicines ($compositeMedName)")
                    return
                }

                val now = LocalDateTime.now()
                val takenAt = now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                val notifAlarmScheduler = AlarmScheduler(context)
                finalAllIds.forEach { id ->
                    val entry = database.scheduleDao().getScheduleEntryById(id)
                    // Guard: Resolve user per entry to prevent defaulting to primary profile lateAfter threshold (#BUG-RECEIVER-ENTRY-USER)
                    val entryUser = entry?.let { database.userDao().getUserByIdDirect(it.userId) } ?: user
                    val lateAfter = entryUser?.lateAfterMinutes ?: 180
                    // Guard: Use isTakenLate so doses taken past missedAfter are recorded as TAKEN_LATE rather than TAKEN_ON_TIME
                    val status = if (entry != null && com.example.dosezy.utils.TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, now, lateAfter)) {
                        "TAKEN_LATE"
                    } else {
                        "TAKEN_ON_TIME"
                    }
                    Log.d(TAG, "Marking medicine as taken ($status) for entry: $id")
                    notifAlarmScheduler.cancelNagging(id)
                    notifAlarmScheduler.cancelSnooze(id)
                    notifAlarmScheduler.cancelIntakeSafeguardAlarm(id)
                    // Guard: Pass context with syncSlotNotification = false so stock deduction triggers refill alert while intermediate slot synchronization is deferred
                    scheduleRepository.recordDoseTaken(id, status, takenAt, context, notes = null, syncSlotNotification = false)
                }

                // Guard: Coordinate slot notification sync and disarm alarms across each distinct profile and time slot in finalAllIds to prevent leaking alarms or shade entries (#BUG-RECEIVER-MULTI-SLOT)
                val entries = finalAllIds.mapNotNull { database.scheduleDao().getScheduleEntryById(it) }
                val distinctSlots = entries.distinctBy { Pair(it.userId, it.scheduledDateTime.withSecond(0).withNano(0)) }
                if (distinctSlots.isNotEmpty()) {
                    distinctSlots.forEach { slotEntry ->
                        scheduleRepository.syncSlotNotificationAndAlarms(slotEntry.entryId, slotEntry, context)
                    }
                } else {
                    val updatedFirstEntry = database.scheduleDao().getScheduleEntryById(primaryEntryId) ?: firstEntry
                    if (updatedFirstEntry != null) {
                        scheduleRepository.syncSlotNotificationAndAlarms(primaryEntryId, updatedFirstEntry, context)
                    } else {
                        try {
                            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
                        } catch (_: Exception) {}
                    }
                }
                Log.d(TAG, "Marked ${finalAllIds.size} medicines as taken and processed")
            }
            "SNOOZE_ACTION" -> {
                Log.d(TAG, "Snoozing medicine reminder for ${finalAllIds.size} entries")
                // Guard: Reconcile active ADHD intake countdown notification if snoozed entries match active countdown to prevent dropping remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
                try {
                    val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
                    if (activeCountdown != null && (finalAllIds.contains(activeCountdown.entryId) || activeCountdown.entryIds.any { finalAllIds.contains(it) })) {
                        com.example.dosezy.notifications.IntakeSafeguardManager.reconcileCountdown(context, finalAllIds)
                    }
                } catch (_: Exception) {}

                val user = firstEntry?.let { database.userDao().getUserByIdDirect(it.userId) }
                // Guard: Read explicit dynamic snooze duration from intent if passed, else fallback to user preference (#103)
                val intentSnoozeMinutes = intent?.getIntExtra(MedicineAlarmReceiver.EXTRA_SNOOZE_MINUTES, -1) ?: -1

                val medicineNames = finalAllIds.mapNotNull { id ->
                    val entry = database.scheduleDao().getScheduleEntryById(id)
                    val med = entry?.let { database.medicineDao().getMedicineByIdDirect(it.medicineId) }
                    med?.medicationName
                }

                // Guard: Delegate to SnoozeCohortUseCase to partition multi-profile cohorts and enforce per-profile snooze preferences and routing (#BUG-NOTIF-SNOOZE-COHORT)
                val fallbackMed = firstEntry?.let { database.medicineDao().getMedicineByIdDirect(it.medicineId)?.medicationName } ?: "Medicine"
                val snoozeCohortUseCase = com.example.dosezy.domain.usecases.SnoozeCohortUseCase(database, context)
                snoozeCohortUseCase(
                    entryIds = finalAllIds,
                    explicitSnoozeMinutes = if (intentSnoozeMinutes > 0) intentSnoozeMinutes else null,
                    fallbackMedicineName = fallbackMed,
                    medicineNames = medicineNames,
                    user = user
                )
            }
            else -> {
                Log.w(TAG, "Unknown action received: $action for entry: $primaryEntryId")
            }
        }
    }
}