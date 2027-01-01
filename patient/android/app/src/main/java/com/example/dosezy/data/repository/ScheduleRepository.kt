// ScheduleRepository.kt
package com.example.dosezy.data.repository

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.room.withTransaction
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.ScheduleWithMedicine
import com.example.dosezy.notifications.AlarmScheduler
import com.example.dosezy.notifications.MedicineAlarmReceiver
import com.example.dosezy.utils.TimeCalculationUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

class ScheduleRepository(private val database: DosezyDatabase) {
    internal var ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO

    companion object {
        private const val TAG = "ScheduleRepository"
        // Guard: Cap active scheduled dose slots below Android's 500-alarm per-UID hard limit (AlarmManagerService.MAX_ALARMS_PER_UID)
        internal const val MAX_SCHEDULED_DOSE_SLOTS_PER_UID = 300
        // Guard: Serialize concurrent rescheduleAllAlarms runs (e.g. Application.onCreate + BOOT_COMPLETED receiver) so one run cannot cancel alarms armed by the other
        private val rescheduleMutex = Mutex()

        // Guard: Round floating-point stock quantities to avoid IEEE 754 drift (e.g. 0.4 - 0.1 == 0.30000000000000004) breaking threshold or zero checks
        internal fun roundStock(value: Double): Double {
            val coerced = value.coerceAtLeast(0.0)
            val rounded = kotlin.math.round(coerced * 100.0) / 100.0
            return if (rounded < 0.0001) 0.0 else rounded
        }
        val ENTRY_ID_DATETIME_REGEX = Regex("""_(\d{4})_(\d{2})_(\d{2})_(\d{2})_(\d{2})(?:_(\d{2}))?$""")

        @RequiresApi(Build.VERSION_CODES.O)
        fun parseDateTimeFromEntryId(entryId: String): LocalDateTime? {
            if (entryId.startsWith("PRN_")) return null
            val match = ENTRY_ID_DATETIME_REGEX.find(entryId) ?: return null
            return try {
                val year = match.groupValues[1].toInt()
                val month = match.groupValues[2].toInt()
                val day = match.groupValues[3].toInt()
                val hour = match.groupValues[4].toInt()
                val minute = match.groupValues[5].toInt()
                val second = if (match.groupValues.size > 6 && match.groupValues[6].isNotBlank()) {
                    match.groupValues[6].toInt()
                } else 0
                LocalDateTime.of(year, month, day, hour, minute, second)
            } catch (_: Exception) {
                null
            }
        }

        @RequiresApi(Build.VERSION_CODES.O)
        fun findClosestScheduledTime(entryDateTime: LocalDateTime, scheduledTimes: List<java.time.LocalTime>): LocalDateTime? {
            if (scheduledTimes.isEmpty()) return null
            val entryTime = entryDateTime.toLocalTime()
            if (entryTime in scheduledTimes) return entryDateTime

            var bestCandidate: LocalDateTime? = null
            var minDiffMinutes = Long.MAX_VALUE

            for (slot in scheduledTimes) {
                for (dayOffset in listOf(0L, 1L, -1L)) {
                    val candidate = LocalDateTime.of(entryDateTime.toLocalDate().plusDays(dayOffset), slot)
                    val diff = kotlin.math.abs(java.time.Duration.between(entryDateTime, candidate).toMinutes())
                    if (diff < minDiffMinutes) {
                        minDiffMinutes = diff
                        bestCandidate = candidate
                    }
                }
            }
            return if (minDiffMinutes <= 14 * 60) bestCandidate else null
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun getScheduleForDate(userId: String, date: LocalDate): Flow<List<ScheduleEntry>> {
        val startOfDay = date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val endOfDay = date.atTime(java.time.LocalTime.MAX).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        return database.scheduleDao().getScheduleForDateRange(userId, startOfDay, endOfDay)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun getScheduleWithMedicineForDateRange(
        userId: String,
        startDate: LocalDate,
        endDate: LocalDate
    ): Flow<List<ScheduleWithMedicine>> {
        val startOfRange = startDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val endOfRange = endDate.atTime(java.time.LocalTime.MAX).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        return database.scheduleDao().getScheduleWithMedicineForDateRange(userId, startOfRange, endOfRange)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun getScheduleWithMedicineForDate(userId: String, date: LocalDate): Flow<List<ScheduleWithMedicine>> =
        getScheduleWithMedicineForDateRange(userId, date, date)


    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun autoExtendSchedules(
        userId: String,
        context: Context? = null,
        triggerAlarmReschedule: Boolean = true
    ) {
        try {
            reconcileLegacyScheduleEntries(userId, context, triggerAlarmReschedule)
            com.example.dosezy.domain.usecases.GenerateSchedulesUseCase(database).autoExtendSchedules(userId, context)
        } catch (e: Exception) {
            Log.e(TAG, "Error auto-extending schedules for user: $userId", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun scheduleAlarmsForMedicine(medicineId: String, context: Context) {
        val medicine = database.medicineDao().getMedicineByIdDirect(medicineId)
        if (medicine != null) {
            rescheduleAllAlarms(medicine.userId, context)
            Log.d(TAG, "Rescheduled slot alarms for medicine: ${medicine.medicationName}")
        } else {
            Log.w(TAG, "Medicine not found for ID: $medicineId - cannot schedule alarms")
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun cancelAlarmsForMedicine(medicineId: String, context: Context) {
        cancelAlarmsForMedicine(medicineId, context, null)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun cancelAlarmsForMedicine(medicineId: String, context: Context, fromTimestamp: LocalDateTime?) {
        val alarmScheduler = AlarmScheduler(context)
        val scheduleEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicineId)
        val now = LocalDateTime.now()
        val activeWindowStart = now.minusHours(24)
        val activeWindowEnd = now.plusDays(8)
        // Guard: Only cancel alarms within the active window (and >= fromTimestamp when TOMORROW is chosen) to preserve today's snoozes/safeguards
        val entriesToCancel = scheduleEntries.filter { entry ->
            entry.scheduledDateTime.isAfter(activeWindowStart) &&
            entry.scheduledDateTime.isBefore(activeWindowEnd) &&
            (fromTimestamp == null || !entry.scheduledDateTime.isBefore(fromTimestamp))
        }
        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        entriesToCancel.forEach { entry ->
            // Guard: Pass entry directly to cancelAlarm; avoid calling cancelSlotAlarm unconditionally afterward or re-armed sibling alarms will be immediately wiped
            alarmScheduler.cancelAlarm(entry)
            alarmScheduler.cancelSnooze(entry.entryId)
            alarmScheduler.cancelNagging(entry.entryId)
            // Guard: Cancel any active intake safeguard alarms for this entry to prevent orphaned re-alerts
            alarmScheduler.cancelIntakeSafeguardAlarm(entry.entryId)
            // Guard: Dismiss active reminder notifications from shade when cancelling medicine alarms
            nManager?.cancel(entry.entryId.hashCode())
        }
        if (fromTimestamp == null) {
            // Guard: Dismiss any active refill alert notification for deleted/archived medicine
            nManager?.cancel((medicineId + "_refill").hashCode())
            database.medicineDao().getMedicineByIdDirect(medicineId)?.sharedStockId?.let { sharedId ->
                if (database.medicineDao().getMedicinesBySharedStockDirect(sharedId).none { !it.isArchived && it.medicineId != medicineId }) {
                    nManager?.cancel((sharedId + "_shared_refill").hashCode())
                }
            }
            // Guard: Cancel PRN next dose eligible alarm and dismiss shade notification for deleted/archived medicine (#142)
            alarmScheduler.cancelPrnEligibleNotification(medicineId)
            nManager?.cancel((medicineId + "_prn_eligible").hashCode())
        }
        // Guard: Reconcile active ADHD intake countdown notification if cancelled entries reference active countdown (#BUG-SAFEGUARD-PARTIAL-COHORT)
        try {
            val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
            if (activeCountdown != null && (entriesToCancel.any { it.entryId == activeCountdown.entryId } || activeCountdown.entryIds.any { id -> entriesToCancel.any { it.entryId == id } })) {
                val matchingIds = entriesToCancel.map { it.entryId }.filter { activeCountdown.entryIds.contains(it) || it == activeCountdown.entryId }
                com.example.dosezy.notifications.IntakeSafeguardManager.reconcileCountdown(context, matchingIds)
            }
        } catch (_: Exception) {}
        Log.d(TAG, "Cancelled active alarms for medicine ID: $medicineId (${entriesToCancel.size} active entries, fromTimestamp=$fromTimestamp)")
    }

    // Guard: Re-sync active today cohort notifications when a sibling medication is archived, updated, or deleted so surviving active pending doses keep their shade notification
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun resyncDueCohortNotificationsForSlots(
        userId: String,
        affectedSlotTimes: List<LocalDateTime>,
        context: Context
    ) {
        if (affectedSlotTimes.isEmpty()) return
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val user = database.userDao().getUserByIdDirect(userId) ?: return
        // Guard: Exclude archived medicines so archiving a med with a due-today entry never re-posts its notification
        val activeMedIds = database.medicineDao().getActiveMedicinesByUserDirect(userId).map { it.medicineId }.toSet()
        affectedSlotTimes
            .map { it.withSecond(0).withNano(0) }
            .distinct()
            .filter { slotTime -> slotTime.toLocalDate() == today && !slotTime.isAfter(now) }
            .forEach { slotTime ->
                val isMissed = TimeCalculationUtils.isMissed(slotTime, now, user.missedAfterMinutes)
                if (!isMissed) {
                    val slotMillis = slotTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                    val remaining = database.scheduleDao()
                        .getScheduleForDateRangeDirect(userId, slotMillis, slotMillis + 59999L)
                        .filter { !it.entryId.startsWith("PRN_") && it.status == MedicationStatus.PENDING && it.medicineId in activeMedIds }
                    val survivor = remaining.firstOrNull()
                    if (survivor != null) {
                        syncSlotNotificationAndAlarms(survivor.entryId, survivor, context)
                    }
                }
            }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun rescheduleAllAlarms(
        userId: String,
        context: Context,
        maxSlotBudget: Int = MAX_SCHEDULED_DOSE_SLOTS_PER_UID
    ) {
        // Guard: Enforce the shared global 300-slot UID budget across all local profiles when multiple profiles exist (#BUG-SINGLE-USER-UID-CAP)
        val allUsers = try {
            database.userDao().getAllUsersDirect()
        } catch (_: Exception) {
            emptyList()
        }
        if (allUsers.size > 1 && maxSlotBudget == MAX_SCHEDULED_DOSE_SLOTS_PER_UID) {
            com.example.dosezy.notifications.MedicineAlarmReceiver.rescheduleAllUsersDoseSlotsWithBudget(
                context = context,
                userRepository = UserRepository(database),
                scheduleRepository = this
            )
            return
        }
        rescheduleAllAlarmsCountingSlots(userId, context, maxSlotBudget)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    internal suspend fun rescheduleAllAlarmsCountingSlots(
        userId: String,
        context: Context,
        maxSlotBudget: Int = MAX_SCHEDULED_DOSE_SLOTS_PER_UID
    ): Int = rescheduleMutex.withLock {
        val alarmScheduler = AlarmScheduler(context)

        try {
            // First check and extend schedules (guard: suppress nested alarm reschedule while holding rescheduleMutex to prevent coroutine deadlock)
            autoExtendSchedules(userId, context, triggerAlarmReschedule = false)

            val now = LocalDateTime.now()
            val limitTime = now.plusDays(7)
            val activeWindowStart = now.minusHours(24)
            val activeWindowEnd = limitTime.plusDays(1)
            val startMillis = activeWindowStart.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val endMillis = activeWindowEnd.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

            // Guard: Query only entries within [now-24h, now+8d] rather than full history to avoid OOM/ANR inside goAsync windows
            val activeEntries = database.scheduleDao().getScheduleForDateRangeDirect(userId, startMillis, endMillis)

            // Guard: Only cancel slot alarms within active window; preserve active snoozes and nagging reminders so rebuilding alarms does not wipe out active snooze timers
            activeEntries.forEach { entry ->
                // Guard: Pass rearmSiblings = false to cancelAlarm to eliminate redundant sequential blocking DB lookups during full alarm rebuilds (#BUG-CANCEL-REARM-BYPASS)
                alarmScheduler.cancelAlarm(entry, rearmSiblings = false)
                alarmScheduler.cancelSlotAlarm(entry.userId, entry.scheduledDateTime)
            }

            // Schedule grouped alarms for strictly future pending entries within the 7-day window
            val pendingEntries = activeEntries.filter {
                it.status == MedicationStatus.PENDING &&
                it.scheduledDateTime.isAfter(now) &&
                it.scheduledDateTime.isBefore(limitTime)
            }
            val scheduledResult = scheduleSlotAlarmsForEntries(userId, pendingEntries, alarmScheduler, maxSlotBudget)

            Log.d(TAG, "Rescheduled ${scheduledResult.first} entries across ${scheduledResult.second} slots for user: $userId (budget=$maxSlotBudget)")
            return@withLock scheduledResult.second
        } catch (e: IllegalStateException) {
            // Guard: Never crash save or boot rescheduling if OS alarm quota is temporarily saturated
            Log.e(TAG, "AlarmManager limit reached while rescheduling for user: $userId", e)
            return@withLock 0
        } catch (e: SecurityException) {
            Log.e(TAG, "Exact alarm permission denied while rescheduling for user: $userId", e)
            return@withLock 0
        } catch (e: Exception) {
            Log.e(TAG, "Error rescheduling alarms for user: $userId", e)
            throw e
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun scheduleSlotAlarmsForEntries(
        userId: String,
        pendingEntries: List<ScheduleEntry>,
        alarmScheduler: AlarmScheduler,
        maxSlotBudget: Int = MAX_SCHEDULED_DOSE_SLOTS_PER_UID
    ): Pair<Int, Int> {
        if (pendingEntries.isEmpty() || maxSlotBudget <= 0) return Pair(0, 0)
        val user = database.userDao().getUserByIdDirect(userId)
        val userTimeFormat = user?.timeFormat
        val userLanguage = user?.language
        val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
        // Guard: Preload ONLY non-archived active medicines once per user so restored/archived meds never arm alarms
        val medicinesById = database.medicineDao().getActiveMedicinesByUserDirect(userId).associateBy { it.medicineId }

        var scheduledEntryCount = 0
        var scheduledSlotCount = 0
        // Guard: Sort distinct minute-aligned slots chronologically and enforce maxSlotBudget so 5-15m sub-hour schedules never hit Android's 500-alarm per-UID crash limit
        val sortedSlots = pendingEntries
            .groupBy { it.scheduledDateTime.withSecond(0).withNano(0) }
            .entries
            .sortedBy { it.key }
        for ((slotDateTime, entriesInSlot) in sortedSlots) {
            if (scheduledSlotCount >= maxSlotBudget) break
            val entriesWithMeds = entriesInSlot.mapNotNull { entry ->
                medicinesById[entry.medicineId]?.let { Pair(entry, it) }
            }
            if (entriesWithMeds.isNotEmpty()) {
                val entriesList = entriesWithMeds.map { it.first }
                val namesList = entriesWithMeds.map { it.second.medicationName }
                val isAlarmMode = entriesWithMeds.any { (_, med) ->
                    (med.reminderType ?: defaultReminderType) == com.example.dosezy.data.model.ReminderType.ALARM
                }
                try {
                    // Guard: Pass preloaded userLanguage and isAlarmMode to avoid blocking DB queries during BroadcastReceiver goAsync()
                    alarmScheduler.scheduleGroupedMedicineAlarm(
                        scheduledDateTime = slotDateTime,
                        entries = entriesList,
                        medicineNames = namesList,
                        timeFormat = userTimeFormat,
                        userLanguage = userLanguage,
                        isAlarmOverride = isAlarmMode
                    )
                    scheduledEntryCount += entriesWithMeds.size
                    scheduledSlotCount += 1
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Alarm quota cap hit at slot $slotDateTime for user $userId", e)
                    break
                } catch (e: SecurityException) {
                    Log.w(TAG, "Alarm permission exception at slot $slotDateTime for user $userId", e)
                }
            }
        }
        return Pair(scheduledEntryCount, scheduledSlotCount)
    }

    // method to schedule alarms for a specific date range
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun scheduleAlarmsForDateRange(userId: String, startDate: LocalDate, endDate: LocalDate, context: Context) {
        val alarmScheduler = AlarmScheduler(context)

        try {
            val startMillis = startDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val endMillis = endDate.atTime(java.time.LocalTime.MAX).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val entries = database.scheduleDao().getScheduleForDateRange(userId, startMillis, endMillis).first()

            val pendingEntries = entries.filter {
                it.status == MedicationStatus.PENDING &&
                it.scheduledDateTime.isAfter(LocalDateTime.now())
            }
            val scheduledCount = scheduleSlotAlarmsForEntries(userId, pendingEntries, alarmScheduler)

            Log.d(TAG, "Scheduled $scheduledCount alarms for date range $startDate to $endDate")
        } catch (e: Exception) {
            Log.e(TAG, "Error scheduling alarms for date range", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun getScheduleForDateRange(userId: String, startDate: LocalDate, endDate: LocalDate): Flow<List<ScheduleEntry>> {
        val startMillis = startDate.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val endMillis = endDate.atTime(java.time.LocalTime.MAX).atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        return database.scheduleDao().getScheduleForDateRange(userId, startMillis, endMillis)
    }

    // method to get all schedules for a user as Flow
    fun getScheduleForUser(userId: String): Flow<List<ScheduleEntry>> =
        database.scheduleDao().getScheduleForUser(userId)

    // Guard: Use getAllScheduleEntries to execute one-shot query directly without InvalidationTracker Flow observer overhead
    suspend fun getSchedulesByUserSync(userId: String): List<ScheduleEntry> =
        database.scheduleDao().getAllScheduleEntries(userId)

    suspend fun insertScheduleEntry(entry: ScheduleEntry) =
        database.scheduleDao().insertScheduleEntry(entry)

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun updateMedicationStatus(entryId: String, status: String, takenAt: LocalDateTime?) {
        val takenAtMillis = takenAt?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        database.scheduleDao().updateMedicationStatus(entryId, status, takenAtMillis)
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarm()
    }

    suspend fun updateMedicationStatus(entryId: String, status: String, takenAtMillis: Long?) {
        database.scheduleDao().updateMedicationStatus(entryId, status, takenAtMillis)
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarm()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun getScheduleEntryById(entryId: String): ScheduleEntry? {
        return database.scheduleDao().getScheduleEntryById(entryId)
    }

    suspend fun updateMedicationStatus(entryId: String, status: String, takenAtStr: String?) {
        val takenAt = takenAtStr?.let {
            try { LocalDateTime.parse(it) } catch (_: Exception) { LocalDateTime.now() }
        }
        val takenAtMillis = takenAt?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        database.scheduleDao().updateMedicationStatus(entryId, status, takenAtMillis)
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarm()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseTaken(
        entryId: String,
        status: String = "TAKEN_ON_TIME",
        takenAt: LocalDateTime = LocalDateTime.now(),
        context: Context? = null,
        notes: String? = null,
        syncSlotNotification: Boolean = true
    ) {
        recordDoseTakenInternal(entryId, status, takenAt, context, notes, syncSlotNotification, dosageOverride = null)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseTakenWithOverride(
        entryId: String,
        status: String = "TAKEN_ON_TIME",
        takenAt: LocalDateTime = LocalDateTime.now(),
        context: Context? = null,
        notes: String? = null,
        syncSlotNotification: Boolean = true,
        dosageOverride: Double? = null
    ) {
        recordDoseTakenInternal(entryId, status, takenAt, context, notes, syncSlotNotification, dosageOverride)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun recordDoseTakenInternal(
        entryId: String,
        status: String = "TAKEN_ON_TIME",
        takenAt: LocalDateTime = LocalDateTime.now(),
        context: Context? = null,
        notes: String? = null,
        syncSlotNotification: Boolean = true,
        dosageOverride: Double? = null
    ) = withContext(ioDispatcher) {
        var previousEntry: ScheduleEntry? = null
        var alreadyTaken = false
        var refillAlertMed: Pair<com.example.dosezy.data.model.Medicine, Double>? = null
        var needsRollingReschedule = false
        val removedRollingEntries = mutableListOf<ScheduleEntry>()
        val validOverride = dosageOverride?.takeIf { it.isFinite() && it > 0.0 }

        // Guard: Execute status update, stock deduction, and rolling interval re-anchoring atomically to prevent concurrent double-deduction or partial writes
        database.withTransaction {
            previousEntry = database.scheduleDao().getScheduleEntryById(entryId)
            alreadyTaken = previousEntry?.status == MedicationStatus.TAKEN_ON_TIME || previousEntry?.status == MedicationStatus.TAKEN_LATE
            var step1MergedNotes: String? = null

            // 1. Update schedule entry status in database with UTC epoch millis
            val takenAtMillis = takenAt.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            if (notes != null) {
                // Guard: Preserve prior clinical user notes when an incoming audit tag (e.g. [Logged retrospectively]) contains no new user body text (#25)
                val incomingUserText = com.example.dosezy.utils.DosageFormatUtils.extractUserNote(notes)
                val effectiveIncoming = if (!alreadyTaken && incomingUserText.isBlank()) {
                    val preservedUserText = com.example.dosezy.utils.DosageFormatUtils.extractUserNote(previousEntry?.doseNotes)
                        .takeIf { it.isNotBlank() }
                    listOfNotNull(preservedUserText, notes.takeIf { it.isNotBlank() })
                        .joinToString(" | ")
                        .ifBlank { null }
                } else {
                    notes
                }
                val mergedNotes = mergeAuditTags(previousEntry?.doseNotes, effectiveIncoming, allowIncomingRetrospectiveTag = true)
                step1MergedNotes = mergedNotes
                database.scheduleDao().updateMedicationStatusWithNotes(entryId, status, takenAtMillis, mergedNotes)
            } else {
                database.scheduleDao().updateMedicationStatus(entryId, status, takenAtMillis)
            }
            if (!alreadyTaken && validOverride != null) {
                database.scheduleDao().updateScheduleEntryDosage(entryId, validOverride)
            }

            // 2. Stock Auto-Decrement Logic (only if not already taken)
            val prev = previousEntry
            if (!alreadyTaken && prev != null) {
                val medicine = database.medicineDao().getMedicineByIdDirect(prev.medicineId)
                if (medicine != null && medicine.autoDeductOnTake) {
                    val sharedId = medicine.sharedStockId
                    val sharedStock = if (sharedId != null) database.sharedStockDao().getSharedStockByIdDirect(sharedId) else null
                    val availableStock = if (sharedStock != null) sharedStock.currentStock else medicine.currentStock
                    val effectiveThreshold = if (sharedStock != null) sharedStock.refillThreshold else medicine.refillThreshold

                    if (availableStock != null) {
                        // Guard: Prefer ad-hoc dosageOverride or entry.dosage to prevent inventory drift (#123, #132)
                        val effectiveDose = validOverride ?: prev.dosage ?: medicine.getDosageForDateTime(prev.scheduledDateTime)
                        val deductAmount = medicine.getStockDeductionAmount(prev.scheduledDateTime.toLocalTime(), effectiveDose)
                        val actualDeducted = minOf(deductAmount, availableStock)
                        // Guard: Round stock result to prevent IEEE 754 precision drift breaking threshold/zero checks
                        val newStock = roundStock(availableStock - deductAmount)

                        if (sharedStock != null) {
                            // Guard: Deduct from SharedStock and fan out live stock to all linked profiles atomically (#161)
                            database.sharedStockDao().updateSharedStock(sharedStock.copy(currentStock = newStock))
                            database.medicineDao().syncLinkedSharedStockValues(sharedStock.sharedStockId, newStock, sharedStock.refillThreshold)
                        } else {
                            val updatedMedicine = medicine.copy(currentStock = newStock)
                            database.medicineDao().updateMedicine(updatedMedicine)
                        }
                        Log.d(TAG, "Decremented stock for ${medicine.medicationName}: $availableStock -> $newStock (deducted $actualDeducted of $deductAmount)")

                        // Guard: Preserve Step 1 merged clinical notes and retrospective audit tags when appending partial stock tag (#2)
                        if (actualDeducted < deductAmount) {
                            val dFmt = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(actualDeducted)
                            val totalFmt = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(deductAmount)
                            val partialTag = "[Partial Stock: Took $dFmt of $totalFmt]"
                            val baseWithAudit = step1MergedNotes ?: prev.doseNotes
                            val cleanUserNote = com.example.dosezy.utils.DosageFormatUtils.extractUserNote(baseWithAudit)
                                .takeIf { it.isNotBlank() }
                            val retrospectiveTag = com.example.dosezy.utils.DosageFormatUtils.findRetrospectiveTag(baseWithAudit)
                            val mergedNotes = listOfNotNull(cleanUserNote, partialTag, retrospectiveTag)
                                .joinToString(" | ")
                                .ifBlank { null }
                            database.scheduleDao().updateDoseNotes(entryId, mergedNotes)
                        }

                        // Guard: Check availableStock >= threshold and availableStock > newStock to catch boundary crossings when initial stock equals threshold
                        val shouldNotifyRefill = effectiveThreshold != null && ((availableStock >= effectiveThreshold && newStock <= effectiveThreshold && availableStock > newStock) || (availableStock > 0.0 && newStock == 0.0))
                        if (shouldNotifyRefill) {
                            refillAlertMed = Pair(medicine.copy(currentStock = newStock, refillThreshold = effectiveThreshold), newStock)
                        }
                    }
                }
            }

            // 3. Dynamic Rolling Interval Schedule Re-anchoring (#119)
            if (prev != null) {
                val medicine = database.medicineDao().getMedicineByIdDirect(prev.medicineId)
                // Guard: Resolve owning MedicationPhase slice so Phase 1 rolling re-anchoring stays within Phase 1 and Phase 2+ rolling works independently
                val phaseSlice = medicine?.let {
                    com.example.dosezy.domain.ScheduleRecurrenceEngine.resolvePhaseSliceForDate(it, prev.scheduledDateTime.toLocalDate())
                        ?: com.example.dosezy.domain.ScheduleRecurrenceEngine.resolvePhaseSliceForDate(it, takenAt.toLocalDate())
                }
                if (medicine != null && phaseSlice != null && phaseSlice.frequency.isRollingInterval) {
                    val intervalMinutes = com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(phaseSlice)
                    if (intervalMinutes != null && intervalMinutes > 0) {
                        // Guard: Do not overwrite the future chain if a newer taken dose in the same phase already anchored a later rolling schedule
                        val hasNewerTakenDose = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId).any { other ->
                            val otherDt = other.takenAt ?: other.scheduledDateTime
                            other.entryId != entryId &&
                                (other.status == MedicationStatus.TAKEN_ON_TIME || other.status == MedicationStatus.TAKEN_LATE) &&
                                otherDt.isAfter(takenAt) &&
                                isInRollingPhaseBounds(otherDt, medicine, phaseSlice)
                        }
                        if (!hasNewerTakenDose) {
                            val phaseEndDate = phaseSlice.endDate
                            val nextDoseTime = takenAt.plusMinutes(intervalMinutes).withSecond(0).withNano(0)
                            val cutoffDt = minOf(takenAt, prev.scheduledDateTime)
                            val cutoffMillis = cutoffDt
                                .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                            val phaseEndMillis = phaseEndDate?.atTime(java.time.LocalTime.MAX)
                                ?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()

                            // Guard: Snapshot deleted PENDING entries before DB deletion so superseded rolling AlarmManager slot alarms are explicitly cancelled afterward (#BUG-ORPHAN-ROLLING-ALARM)
                            database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId).forEach { candidate ->
                                val candidateMillis = candidate.scheduledDateTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                                val inDeletedWindow = candidate.status == MedicationStatus.PENDING &&
                                    candidateMillis >= cutoffMillis &&
                                    (phaseEndMillis == null || candidateMillis <= phaseEndMillis)
                                if (inDeletedWindow) {
                                    removedRollingEntries.add(candidate)
                                }
                            }

                            if (phaseEndMillis != null) {
                                database.scheduleDao().deletePendingScheduleEntriesInRange(medicine.medicineId, cutoffMillis, phaseEndMillis)
                            } else {
                                database.scheduleDao().deleteFuturePendingScheduleEntries(medicine.medicineId, cutoffMillis)
                            }

                            val reanchoredEntries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
                                medicine = phaseSlice,
                                anchorDateTime = nextDoseTime,
                                daysCount = 30
                            )
                            if (reanchoredEntries.isNotEmpty()) {
                                database.scheduleDao().insertScheduleEntries(reanchoredEntries)
                            }
                            needsRollingReschedule = true
                        }
                    }
                }
            }
        }

        // Stop active alarm sound / popup outside transaction
        // Guard: Only dismiss AlarmActivity if the foreground alarm owns this entry (and skip during batch cohort syncSlotNotification == false) (#115)
        if (syncSlotNotification) {
            com.example.dosezy.notifications.AlarmActivity.stopActiveAlarmIfMatches(listOf(entryId))
        }

        // Trigger refill warning notification outside transaction
        val prevForNotif = previousEntry
        val refillPair = refillAlertMed
        if (context != null && prevForNotif != null && refillPair != null) {
            try {
                val (medicine, newStock) = refillPair
                // Guard: Ensure notification channels are registered before posting refill alerts to prevent Android 8.0+ (API 26+) from dropping notifications
                com.example.dosezy.notifications.MedicineAlarmReceiver.createNotificationChannels(context)
                // Guard: Resolve notification strings and icon style using target profile to respect per-profile theme & language (#BUG-REFILL-LOCALE, #184)
                val targetUser = database.userDao().getUserByIdDirect(prevForNotif.userId)
                val userLang = targetUser?.language
                    ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, userLang)
                val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager

                val contentIntent = android.app.PendingIntent.getActivity(
                    context,
                    (prevForNotif.medicineId + "_refill_click").hashCode(),
                    Intent(context, com.example.dosezy.MainActivity::class.java).apply {
                        // Guard: Use SINGLE_TOP with CLEAR_TOP so tapping refill notification delivers extras to onNewIntent without destroying active MainActivity instance (#BUG-REFILL-SINGLE-TOP)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        // Guard: Pass target user ID and route to medicines screen so tapping refill alert switches profile and navigates to medication list
                        putExtra("switch_to_user_id", prevForNotif.userId)
                        putExtra("fragment", "medicines")
                    },
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )

                // Guard: Use monochrome vector small icon and user-selected shade large icon across Android API 24-36 (#BUG-REFILL-NOTIF-BUILDER, #184)
                val iconStyle = com.example.dosezy.notifications.MedicineAlarmReceiver.resolveNotificationIconStyle(context, targetUser)

                val formattedStock = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(newStock)
                val builder = androidx.core.app.NotificationCompat.Builder(localizedContext, com.example.dosezy.notifications.MedicineAlarmReceiver.REFILL_CHANNEL_ID)
                    .apply {
                        com.example.dosezy.notifications.MedicineAlarmReceiver.applyNotificationIcons(this, context, iconStyle)
                    }
                    .setContentTitle(localizedContext.getString(com.example.dosezy.R.string.notif_refill_alert_title, medicine.medicationName))
                    .setContentText(localizedContext.getString(com.example.dosezy.R.string.notif_refill_alert_text, formattedStock))
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .apply {
                        // Guard: Android 7.0/7.1 (API 24-25) lacks NotificationChannel; set DEFAULT_ALL so refill warnings ring/vibrate
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                            setDefaults(androidx.core.app.NotificationCompat.DEFAULT_ALL)
                        }
                    }
                val refillNotifTag = medicine.sharedStockId?.let { "${it}_shared_refill" } ?: "${prevForNotif.medicineId}_refill"
                nManager.notify(refillNotifTag.hashCode(), builder.build())
            } catch (ex: Exception) {
                Log.e(TAG, "Error posting refill notification in recordDoseTaken", ex)
            }
        }

        // Guard: Reschedule alarms whenever rolling interval re-anchoring generates new upcoming doses, regardless of syncSlotNotification, to prevent losing next rolling alarm (#119, #BUG-ROLLING-ALARM-BATCH)
        if (context != null && prevForNotif != null && needsRollingReschedule) {
            try {
                if (removedRollingEntries.isNotEmpty()) {
                    val alarmScheduler = AlarmScheduler(context)
                    removedRollingEntries.forEach { removed ->
                        alarmScheduler.cancelAlarm(removed, rearmSiblings = false)
                        alarmScheduler.cancelSlotAlarm(removed.userId, removed.scheduledDateTime)
                    }
                }
                rescheduleAllAlarms(prevForNotif.userId, context)
            } catch (ex: Exception) {
                Log.e(TAG, "Error rescheduling rolling interval alarms in recordDoseTaken", ex)
            }
        }

        // 5. Synchronize active slot notifications, cancel armed alarms, and update widgets
        // Guard: Pass post-update status snapshot (never stale PENDING) so recordDoseTaken is not treated as an undo (#BUG-STALE-SLOT-SYNC)
        if (context != null && syncSlotNotification) {
            val resolvedStatus = runCatching { MedicationStatus.valueOf(status) }.getOrDefault(MedicationStatus.TAKEN_ON_TIME)
            syncSlotNotificationAndAlarms(entryId, prevForNotif?.copy(status = resolvedStatus), context)
        }

        // 6. Track user dose intake count for smart in-app review prompting (#146)
        if (context != null && !alreadyTaken && (status == MedicationStatus.TAKEN_ON_TIME.name || status == MedicationStatus.TAKEN_LATE.name || status == "TAKEN_ON_TIME" || status == "TAKEN_LATE")) {
            // Guard: Record successfully logged dose to satisfy minimum engagement thresholds for review prompts
            com.example.dosezy.utils.ReviewPreferences.incrementCompletedDoses(context)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseTaken(
        entryId: String,
        status: String,
        takenAtStr: String,
        context: Context? = null,
        notes: String? = null,
        syncSlotNotification: Boolean = true
    ) {
        val takenAt = try { LocalDateTime.parse(takenAtStr) } catch (_: Exception) { LocalDateTime.now() }
        recordDoseTakenInternal(entryId, status, takenAt, context, notes, syncSlotNotification, dosageOverride = null)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseTakenWithOverride(
        entryId: String,
        status: String,
        takenAtStr: String,
        context: Context? = null,
        notes: String? = null,
        syncSlotNotification: Boolean = true,
        dosageOverride: Double? = null
    ) {
        val takenAt = try { LocalDateTime.parse(takenAtStr) } catch (_: Exception) { LocalDateTime.now() }
        recordDoseTakenInternal(entryId, status, takenAt, context, notes, syncSlotNotification, dosageOverride)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseSkipped(
        entryId: String,
        skipReason: String,
        context: Context? = null
    ) = withContext(ioDispatcher) {
        // 1. Update schedule entry status in database
        val entry = database.scheduleDao().getScheduleEntryById(entryId)
        database.scheduleDao().updateMedicationStatusWithReason(entryId, "SKIPPED", null, skipReason)

        // 2. Stop active alarm sound / popup only if it belongs to this entry
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarmIfMatches(listOf(entryId))

        // 3. Synchronize active slot notifications, cancel armed alarms, and update widgets
        // Guard: Forward SKIPPED status so syncSlotNotificationAndAlarms does not re-post dismissed notifications or reset nagging (#BUG-STALE-SLOT-SYNC)
        if (context != null) {
            syncSlotNotificationAndAlarms(entryId, entry?.copy(status = MedicationStatus.SKIPPED), context)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun recordDoseMissed(
        entryId: String,
        context: Context? = null
    ) = withContext(ioDispatcher) {
        // Guard: Transition strictly from PENDING so concurrent autoMarkMissed never overwrites a just-taken or skipped dose
        val entry = database.scheduleDao().getScheduleEntryById(entryId)
        val rowsUpdated = database.scheduleDao().markScheduleEntryMissedIfPending(entryId)
        if (rowsUpdated == 0) {
            return@withContext
        }

        // 2. Stop active alarm sound / popup only if it belongs to this entry
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarmIfMatches(listOf(entryId))

        // 3. Synchronize active slot notifications, cancel armed alarms, and update widgets
        // Guard: Forward MISSED status so syncSlotNotificationAndAlarms reflects post-update state (#BUG-STALE-SLOT-SYNC)
        if (context != null) {
            syncSlotNotificationAndAlarms(entryId, entry?.copy(status = MedicationStatus.MISSED), context)
        }
    }

    // Guard: Synchronize slot notification when taking/skipping/missing a dose to prevent dropping cohort reminders or leaving stale shade entries
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun syncSlotNotificationAndAlarms(
        entryId: String,
        entry: ScheduleEntry?,
        context: Context
    ) = withContext(ioDispatcher) {
        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager

        // Guard: Resolve primary cohort ID before cancelling snooze/nagging alarms to prevent wiping membership mapping before notification dismissal (#BUG-SLOT-NULL-ENTRY)
        val prefs = try {
            context.getSharedPreferences(
                AlarmScheduler.PREFS_COORDINATION,
                Context.MODE_PRIVATE
            )
        } catch (_: Exception) { null }
        val primaryNagging = prefs?.getString("nagging_member_$entryId", null)
        val primarySnooze = prefs?.getString("snooze_member_$entryId", null)
        val primaryId = primaryNagging ?: primarySnooze

        // Cancel armed snooze, nagging, and intake safeguard alarms so taking in-app prevents phantom alarms from ringing later
        try {
            val alarmScheduler = AlarmScheduler(context)
            alarmScheduler.cancelSnooze(entryId)
            alarmScheduler.cancelNagging(entryId)
            // Guard: Cancel intake safeguard re-alert alarm for this entry to prevent sounding alarm after dose was taken (#104)
            alarmScheduler.cancelIntakeSafeguardAlarm(entryId)
        } catch (_: Exception) {}

        // Guard: Reconcile active ADHD intake countdown notification if confirmed entry matches active countdown to prevent dropping remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
        try {
            val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
            if (activeCountdown != null && (activeCountdown.entryId == entryId || activeCountdown.entryIds.contains(entryId))) {
                com.example.dosezy.notifications.IntakeSafeguardManager.reconcileCountdown(context, listOf(entryId))
            }
        } catch (_: Exception) {}

        if (nManager != null) {
            try {
                if (entry != null) {
                    val slotMillis = entry.scheduledDateTime.withSecond(0).withNano(0)
                        .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                    val slotEntries = database.scheduleDao().getScheduleForDateRangeDirect(entry.userId, slotMillis, slotMillis + 59999L)
                    // Guard: Load active medicines map so entries belonging to archived medicines never keep notifications or nagging alarms alive
                    val activeMedsById = database.medicineDao().getActiveMedicinesByUserDirect(entry.userId).associateBy { it.medicineId }
                    // Guard: Include entry in remainingPending if its status is PENDING (e.g. on undo) so cohort notification is restored (#BUG-03)
                    val remainingPending = slotEntries.filter {
                        !it.entryId.startsWith("PRN_") &&
                        it.status == MedicationStatus.PENDING &&
                        it.medicineId in activeMedsById &&
                        (entry.status == MedicationStatus.PENDING || it.entryId != entryId)
                    }

                    if (remainingPending.isEmpty()) {
                        // Guard: Cancel exact slot alarm and entry alarms from AlarmManager when all slot doses are resolved to remove lockscreen alarm icon and prevent phantom CPU wakeups
                        // Guard: Disarm snooze, nagging, and intake safeguard alarms for all sibling slot entries to prevent phantom Doze wakeups (#BUG-SIBLING-CLEANUP)
                        try {
                            val alarmScheduler = AlarmScheduler(context)
                            alarmScheduler.cancelSlotAlarm(entry.userId, entry.scheduledDateTime)
                            slotEntries.forEach { slotEntry ->
                                alarmScheduler.cancelAlarm(slotEntry, rearmSiblings = false)
                                alarmScheduler.cancelSnooze(slotEntry.entryId)
                                alarmScheduler.cancelNagging(slotEntry.entryId)
                                alarmScheduler.cancelIntakeSafeguardAlarm(slotEntry.entryId)
                            }
                        } catch (_: Exception) {}

                        // All medications in this slot are handled: cancel notification for entry, primary, and all slot items
                        nManager.cancel(entryId.hashCode())
                        if (primaryId != null) nManager.cancel(primaryId.hashCode())
                        slotEntries.forEach { nManager.cancel(it.entryId.hashCode()) }
                    } else {
                        // Other medications remain pending in this slot; update active notification to remove taken medication
                        // Guard: Check active notifications and require !isAfter(now) so undoing an early-taken future dose today never pops a premature reminder notification
                        val nowTime = LocalDateTime.now()
                        val isScheduledToday = entry.scheduledDateTime.toLocalDate() == java.time.LocalDate.now()
                        val isDueOrPast = !entry.scheduledDateTime.isAfter(nowTime)
                        val user = database.userDao().getUserByIdDirect(entry.userId)
                        val isMissed = user != null && TimeCalculationUtils.isMissed(
                            entry.scheduledDateTime,
                            nowTime,
                            user.missedAfterMinutes
                        )
                        val hasActiveNotification = (entry.status == MedicationStatus.PENDING && isScheduledToday && isDueOrPast && !isMissed) || try {
                            val active = nManager.activeNotifications
                            active.any { notif ->
                                slotEntries.any { it.entryId.hashCode() == notif.id } || (primaryId != null && notif.id == primaryId.hashCode())
                            }
                        } catch (_: Exception) { false }

                        // Guard: Cancel prior notifications and any lingering cohort nagging/snooze PendingIntents across remaining siblings only on undo so partial resolution preserves nagging for remaining siblings
                        nManager.cancel(entryId.hashCode())
                        if (primaryId != null) {
                            nManager.cancel(primaryId.hashCode())
                        }
                        slotEntries.forEach { nManager.cancel(it.entryId.hashCode()) }
                        if (entry.status == MedicationStatus.PENDING) {
                            try {
                                val alarmScheduler = AlarmScheduler(context)
                                remainingPending.forEach { pendingSibling ->
                                    if (pendingSibling.entryId != entryId) {
                                        alarmScheduler.cancelNagging(pendingSibling.entryId)
                                    }
                                }
                            } catch (_: Exception) {}
                        }

                        if (hasActiveNotification) {
                            val newPrimary = remainingPending.first()
                            // Guard: Resolve profile language before building cohort details so unit names localize accurately (#BUG-NOTIF-LOCALE)
                            val targetLanguage = user?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                            val currentLocale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLanguage, context)
                            val localizedCtx = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, targetLanguage)
                            val medDetails = remainingPending.mapNotNull { e ->
                                val m = database.medicineDao().getMedicineByIdDirect(e.medicineId) ?: return@mapNotNull null
                                // Guard: Pass e.dosage override or date-aware dose and format with localizedCtx (#BUG-NOTIF-CUSTOM-DOSE)
                                val resolvedDose = e.dosage ?: m.getDosageForDateTime(e.scheduledDateTime)
                                val dose = com.example.dosezy.utils.DosageFormatUtils.formatLocalizedDosageDisplay(
                                    localizedCtx,
                                    resolvedDose,
                                    m.dosageUnit
                                )
                                Pair(m.medicationName, dose)
                            }
                            val activeMedNames = ArrayList(remainingPending.mapNotNull { e ->
                                database.medicineDao().getMedicineByIdDirect(e.medicineId)?.medicationName
                            }.distinct())
                            val effectiveMedName = if (activeMedNames.isNotEmpty()) activeMedNames.joinToString(", ") else "Medicine"
                            val activeEntryIds = ArrayList(remainingPending.map { it.entryId })

                            val formattedScheduledTime = if (user != null) {
                                try {
                                    com.example.dosezy.utils.TimeFormatUtils.formatTime(newPrimary.scheduledDateTime, user.timeFormat, currentLocale, context)
                                } catch (_: Exception) { null }
                            } else null

                            // Guard: Check if any remaining medication requires full alarm behavior to prevent re-arming notification-only reminders as alarms (#BUG-NOTIF-ALARM-MODE)
                            val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                            val isAlarmMode = remainingPending.any { e ->
                                val m = database.medicineDao().getMedicineByIdDirect(e.medicineId)
                                val effectiveType = m?.reminderType ?: defaultReminderType
                                effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                            }

                            MedicineAlarmReceiver.updateCohortNotification(
                                context = context,
                                entryId = newPrimary.entryId,
                                entryIds = activeEntryIds,
                                medicineName = effectiveMedName,
                                medicineNames = activeMedNames,
                                medicineDetails = medDetails,
                                scheduledTime = formattedScheduledTime,
                                snoozeMinutes = user?.snoozeDuration ?: 10,
                                userId = entry.userId,
                                userLanguage = user?.language,
                                isAlarmMode = isAlarmMode
                            )

                            // Guard: Re-arm nagging reminder only if undone dose belongs to today's schedule, has not exceeded missed threshold, and nagging reminders are enabled to prevent phantom alarms for historical past-date or overdue doses (#BUG-03, #BUG-UNDO-PAST-DATE, #BUG-UNDO-MISSED)
                            if (entry.status == MedicationStatus.PENDING && isScheduledToday && user != null && user.naggingRemindersEnabled && !isMissed && entry.scheduledDateTime.isBefore(LocalDateTime.now())) {
                                try {
                                    val alarmScheduler = AlarmScheduler(context)
                                    alarmScheduler.scheduleNaggingReminder(
                                        entryId = newPrimary.entryId,
                                        minutes = user.naggingIntervalMinutes,
                                        medicineName = effectiveMedName,
                                        naggingCount = 1,
                                        entryIds = activeEntryIds,
                                        medicineNames = activeMedNames,
                                        scheduledTime = formattedScheduledTime,
                                        userId = newPrimary.userId
                                    )
                                } catch (ex: Exception) {
                                    Log.e(TAG, "Error scheduling nagging reminder on undoDoseTaken", ex)
                                }
                            }
                        }
                    }
                } else {
                    // Guard: When entry is null (deleted or invalid), disarm alarms and cancel notification (#BUG-SLOT-NULL-ENTRY)
                    try {
                        val alarmScheduler = AlarmScheduler(context)
                        alarmScheduler.cancelAlarm(entryId)
                        alarmScheduler.cancelSnooze(entryId)
                        alarmScheduler.cancelNagging(entryId)
                        alarmScheduler.cancelIntakeSafeguardAlarm(entryId)
                        if (primaryId != null) {
                            alarmScheduler.cancelAlarm(primaryId)
                            alarmScheduler.cancelSnooze(primaryId)
                            alarmScheduler.cancelNagging(primaryId)
                            alarmScheduler.cancelIntakeSafeguardAlarm(primaryId)
                        }
                    } catch (_: Exception) {}
                    nManager.cancel(entryId.hashCode())
                    if (primaryId != null) nManager.cancel(primaryId.hashCode())
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Error synchronizing slot notification in ScheduleRepository", ex)
                try { nManager.cancel(entryId.hashCode()) } catch (_: Exception) {}
                if (primaryId != null) try { nManager.cancel(primaryId.hashCode()) } catch (_: Exception) {}
            }
        }

        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
        } catch (_: Exception) {}
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun undoDoseTaken(entryId: String, context: Context? = null) = withContext(ioDispatcher) {
        var previousEntry: ScheduleEntry? = null
        var wasTaken = false
        var cancelRefillMedicineId: String? = null
        var isRollingMed = false
        var medicineSnapshotAfterUndo: com.example.dosezy.data.model.Medicine? = null
        val removedRollingEntries = mutableListOf<ScheduleEntry>()

        // Guard: Wrap undo status reversion, stock restoration, and rolling re-anchoring inside an atomic Room transaction to prevent concurrent corruption
        database.withTransaction {
            previousEntry = database.scheduleDao().getScheduleEntryById(entryId)
            val prev = previousEntry
            wasTaken = prev?.status == MedicationStatus.TAKEN_ON_TIME || prev?.status == MedicationStatus.TAKEN_LATE
            val medicineForUndo = if (prev != null) database.medicineDao().getMedicineByIdDirect(prev.medicineId) else null
            medicineSnapshotAfterUndo = medicineForUndo

            // 1. Revert status to PENDING or delete if it was an as-needed (PRN) dose
            if (entryId.startsWith("PRN_")) {
                database.scheduleDao().deleteScheduleEntry(entryId)
            } else {
                // Guard: Strip automated partial stock and retrospective audit tags (canonical and legacy localized) while preserving user clinical notes (#BUG-04, #109, #123)
                val cleanedNotes = prev?.doseNotes
                    ?.replace(Regex("\\[Partial Stock: Took [0-9.]* of [0-9.]*\\]"), "")
                    ?.let { com.example.dosezy.utils.DosageFormatUtils.stripRetrospectiveTags(it) }
                    ?.trim(' ', '|', '-')
                    ?.ifBlank { null }
                val baselineDosage = if (prev != null) {
                    medicineForUndo?.getDosageForDateTime(prev.scheduledDateTime) ?: prev.dosage
                } else null
                database.scheduleDao().resetScheduleEntryToPendingWithNotesAndDosage(entryId, cleanedNotes, baselineDosage)
            }

            // 2. Revert stock auto-decrement only if previously taken
            if (wasTaken && prev != null) {
                val medicine = medicineForUndo
                if (medicine != null && medicine.autoDeductOnTake) {
                    val sharedId = medicine.sharedStockId
                    val sharedStock = if (sharedId != null) database.sharedStockDao().getSharedStockByIdDirect(sharedId) else null
                    val currentPoolStock = if (sharedStock != null) sharedStock.currentStock else medicine.currentStock
                    val effectiveThreshold = if (sharedStock != null) sharedStock.refillThreshold else medicine.refillThreshold

                    if (currentPoolStock != null) {
                        // Guard: Check for partial stock tag in doseNotes to restore only the quantity actually consumed and prevent artificial inventory inflation (#123)
                        val partialMatch = prev.doseNotes?.let { Regex("\\[Partial Stock: Took ([0-9]+(?:\\.[0-9]+)?) of ([0-9]+(?:\\.[0-9]+)?)\\]").find(it) }
                        val actualConsumed = partialMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                        // Guard: Pass dateTime = prev.scheduledDateTime so entries with null dosage restore exact DOW_ or multi-phase quantity matching deduction
                        val addAmount = actualConsumed ?: medicine.getStockDeductionAmount(
                            prev.scheduledDateTime.toLocalTime(),
                            prev.dosage,
                            dateTime = prev.scheduledDateTime
                        )
                        // Guard: Round restored stock to avoid IEEE 754 precision overshoot across refillThreshold boundary
                        val restoredStock = roundStock(currentPoolStock + addAmount)
                        if (sharedStock != null) {
                            database.sharedStockDao().updateSharedStock(sharedStock.copy(currentStock = restoredStock))
                            database.medicineDao().syncLinkedSharedStockValues(sharedStock.sharedStockId, restoredStock, sharedStock.refillThreshold)
                        } else {
                            val updatedMedicine = medicine.copy(currentStock = restoredStock)
                            database.medicineDao().updateMedicine(updatedMedicine)
                        }
                        Log.d(TAG, "Restored stock for ${medicine.medicationName}: $currentPoolStock -> $restoredStock on undo (restored $addAmount)")

                        if (restoredStock > (effectiveThreshold ?: 0.0)) {
                            cancelRefillMedicineId = sharedStock?.let { "${it.sharedStockId}_shared_refill" } ?: "${prev.medicineId}_refill"
                        }
                    }
                }
            }

            // 3. Rolling Interval Undo Re-anchoring (#119)
            if (wasTaken && prev != null) {
                val medicine = database.medicineDao().getMedicineByIdDirect(prev.medicineId)
                val phaseSlice = medicine?.let {
                    com.example.dosezy.domain.ScheduleRecurrenceEngine.resolvePhaseSliceForDate(it, prev.scheduledDateTime.toLocalDate())
                }
                if (medicine != null && phaseSlice != null && phaseSlice.frequency.isRollingInterval) {
                    isRollingMed = true
                    val intervalMinutes = com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(phaseSlice)
                    if (intervalMinutes != null && intervalMinutes > 0) {
                        val phaseEndDate = phaseSlice.endDate
                        // Guard: Enforce both phase start and end bounds so Phase 1 intakes never hijack Phase 2+ rolling undo anchors (#3)
                        val latestRemainingTaken = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
                            .filter {
                                val otherDt = it.takenAt ?: it.scheduledDateTime
                                it.entryId != entryId &&
                                    (it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE) &&
                                    isInRollingPhaseBounds(otherDt, medicine, phaseSlice)
                            }
                            .maxByOrNull { it.takenAt ?: it.scheduledDateTime }
                        val latestTakenTime = latestRemainingTaken?.let { it.takenAt ?: it.scheduledDateTime }
                        val prevEffectiveTime = prev.takenAt ?: prev.scheduledDateTime
                        // Guard: Compare against prevEffectiveTime (takenAt ?: scheduledDateTime) so undoing the latest late intake falls back to latestTakenTime (#14)
                        if (latestTakenTime == null || !latestTakenTime.isAfter(prevEffectiveTime)) {
                            val baseTime = prev.scheduledDateTime
                            val anchorSourceTime = if (latestTakenTime != null && latestTakenTime.plusMinutes(intervalMinutes).isAfter(baseTime)) {
                                latestTakenTime
                            } else {
                                baseTime
                            }
                            val entryMillis = baseTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                            val phaseEndMillis = phaseEndDate?.atTime(java.time.LocalTime.MAX)
                                ?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
                            val takenAtTime = prev.takenAt
                            val takenMillis = takenAtTime?.atZone(java.time.ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
                            val preRangeEnd = minOf(entryMillis - 1L, phaseEndMillis ?: Long.MAX_VALUE)

                            // Guard: Snapshot superseded PENDING entries before DB deletion so old rolling AlarmManager slot alarms are explicitly cancelled afterward (#BUG-ORPHAN-ROLLING-ALARM)
                            database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId).forEach { candidate ->
                                if (candidate.status != MedicationStatus.PENDING) return@forEach
                                val candidateMillis = candidate.scheduledDateTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                                val inEarlyRange = takenMillis != null && takenAtTime.isBefore(baseTime) &&
                                    candidateMillis >= takenMillis && candidateMillis <= preRangeEnd
                                val inFutureRange = candidateMillis >= entryMillis + 1000L &&
                                    (phaseEndMillis == null || candidateMillis <= phaseEndMillis)
                                if (inEarlyRange || inFutureRange) {
                                    removedRollingEntries.add(candidate)
                                }
                            }

                            if (takenMillis != null && takenAtTime.isBefore(baseTime)) {
                                if (takenMillis <= preRangeEnd) {
                                    database.scheduleDao().deletePendingScheduleEntriesInRange(medicine.medicineId, takenMillis, preRangeEnd)
                                }
                            }
                            if (phaseEndMillis != null) {
                                database.scheduleDao().deletePendingScheduleEntriesInRange(medicine.medicineId, entryMillis + 1000L, phaseEndMillis)
                            } else {
                                database.scheduleDao().deleteFuturePendingScheduleEntries(medicine.medicineId, entryMillis + 1000L)
                            }
                            val restoredEntries = com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
                                medicine = phaseSlice,
                                anchorDateTime = anchorSourceTime.plusMinutes(intervalMinutes),
                                daysCount = 30
                            )
                            if (restoredEntries.isNotEmpty()) {
                                database.scheduleDao().insertScheduleEntries(restoredEntries)
                            }
                        }
                    }
                }
            }
        }

        // Guard: Dismiss active refill alert notification from shade when undo restores inventory above refill threshold
        val cancelRefillKey = cancelRefillMedicineId
        if (context != null && cancelRefillKey != null) {
            try {
                val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                val cancelKey = if (cancelRefillKey.endsWith("_refill")) cancelRefillKey else "${cancelRefillKey}_refill"
                nManager?.cancel(cancelKey.hashCode())
            } catch (_: Exception) {}
        }

        val prevSnapshot = previousEntry
        // 4. Update app widgets and alarms
        if (context != null && prevSnapshot != null) {
            // Guard: Recalculate PRN next-eligible alert against surviving doses when undoing a PRN dose, or cancel if none remain (#142, #199)
            if (entryId.startsWith("PRN_")) {
                try {
                    val medForPrn = medicineSnapshotAfterUndo
                    if (medForPrn != null) {
                        resyncPrnEligibleNotification(medForPrn, context)
                    } else {
                        val alarmScheduler = AlarmScheduler(context)
                        alarmScheduler.cancelPrnEligibleNotification(prevSnapshot.medicineId)
                        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                        nManager?.cancel((prevSnapshot.medicineId + "_prn_eligible").hashCode())
                    }
                } catch (_: Exception) {}
            }

            // Guard: Ad-hoc PRN doses do not have scheduled alarms or slot notifications; skip alarm/notification resync to prevent phantom alerts (#BUG-PRN-UNDO-ALARM)
            if (!entryId.startsWith("PRN_")) {
                val now = LocalDateTime.now()
                val isScheduledToday = prevSnapshot.scheduledDateTime.toLocalDate() == java.time.LocalDate.now()
                if (prevSnapshot.scheduledDateTime.isAfter(now) || isRollingMed) {
                    // Guard: Cancel superseded rolling slot alarms explicitly before rescheduling, then restore future AlarmManager reminders
                    try {
                        if (removedRollingEntries.isNotEmpty()) {
                            val alarmScheduler = AlarmScheduler(context)
                            removedRollingEntries.forEach { removed ->
                                alarmScheduler.cancelAlarm(removed, rearmSiblings = false)
                                alarmScheduler.cancelSlotAlarm(removed.userId, removed.scheduledDateTime)
                            }
                        }
                        rescheduleAllAlarms(prevSnapshot.userId, context)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error rescheduling alarms on undoDoseTaken", e)
                    }
                }
                if (isScheduledToday) {
                    // Guard: Re-post shade notification and re-arm reminder only for current or due undone dose on today's schedule (#BUG-03, #BUG-UNDO-PAST-DATE)
                    try {
                        syncSlotNotificationAndAlarms(entryId, prevSnapshot.copy(status = MedicationStatus.PENDING), context)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error resyncing slot notification on undoDoseTaken", e)
                    }
                } else if (!isRollingMed) {
                    // Guard: For historical past-date doses, disarm any lingering notifications or alarms without posting new ones (#BUG-UNDO-PAST-DATE)
                    try {
                        val alarmScheduler = AlarmScheduler(context)
                        alarmScheduler.cancelAlarm(prevSnapshot)
                        alarmScheduler.cancelNagging(prevSnapshot.entryId)
                        alarmScheduler.cancelSnooze(prevSnapshot.entryId)
                        alarmScheduler.cancelIntakeSafeguardAlarm(prevSnapshot.entryId)
                        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                        nManager?.cancel(prevSnapshot.entryId.hashCode())
                    } catch (_: Exception) {}
                }
            }
            try {
                com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
            } catch (_: Exception) {}
        }

        // 5. Decrement user dose intake count for review prompting if previously taken (#146)
        if (context != null && wasTaken) {
            // Guard: Revert recorded intake count on undo to maintain accurate review eligibility metrics
            com.example.dosezy.utils.ReviewPreferences.decrementCompletedDoses(context)
        }
    }

    private fun isInRollingPhaseBounds(
        entryDateTime: LocalDateTime,
        medicine: com.example.dosezy.data.model.Medicine,
        phaseSlice: com.example.dosezy.data.model.Medicine
    ): Boolean {
        val phaseStartDate = if (!medicine.phases.isNullOrEmpty()) phaseSlice.startDate else medicine.startDate
        val phaseEndDate = phaseSlice.endDate
        val entryDate = entryDateTime.toLocalDate()
        return (phaseStartDate == null || !entryDate.isBefore(phaseStartDate)) &&
            (phaseEndDate == null || !entryDate.isAfter(phaseEndDate))
    }

    private fun mergeAuditTags(
        existingNotes: String?,
        newUserNotes: String?,
        allowIncomingRetrospectiveTag: Boolean = false
    ): String? {
        val partialRegex = Regex("\\[Partial Stock: Took [0-9.]* of [0-9.]*\\]")
        val partialTag = existingNotes?.let { partialRegex.find(it)?.value }
        val retrospectiveTag = com.example.dosezy.utils.DosageFormatUtils.findRetrospectiveTag(existingNotes)
            ?: if (allowIncomingRetrospectiveTag) com.example.dosezy.utils.DosageFormatUtils.findRetrospectiveTag(newUserNotes) else null
        val cleanUserNote = newUserNotes
            ?.let { com.example.dosezy.utils.DosageFormatUtils.stripRetrospectiveTags(it) }
            ?.replace(partialRegex, "")
            ?.trim(' ', '|', '-')
            ?.takeIf { it.isNotBlank() }
        return (listOfNotNull(cleanUserNote) + listOfNotNull(partialTag, retrospectiveTag))
            .joinToString(" | ")
            .ifBlank { null }
    }

    suspend fun updateDoseNotes(entryId: String, notes: String?) {
        // Guard: Preserve existing partial stock and retrospective audit tags when editing clinical notes to keep undo stock reversal and audit history intact (#123, #BUG-RETRO-TAG-LOCALE)
        val existingEntry = database.scheduleDao().getScheduleEntryById(entryId)
        val finalNotes = mergeAuditTags(existingEntry?.doseNotes, notes)
        database.scheduleDao().updateDoseNotes(entryId, finalNotes)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun logAsNeededDose(
        medicine: com.example.dosezy.data.model.Medicine,
        userId: String,
        dateTime: LocalDateTime = LocalDateTime.now(),
        context: Context? = null
    ) = logAsNeededDose(
        medicine = medicine,
        userId = userId,
        dateTime = dateTime,
        context = context,
        notes = null,
        dosageOverride = null
    )

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun logAsNeededDose(
        medicine: com.example.dosezy.data.model.Medicine,
        userId: String,
        dateTime: LocalDateTime = LocalDateTime.now(),
        context: Context? = null,
        notes: String?,
        dosageOverride: Double?
    ) {
        // Guard: Append random UUID suffix to prevent primary key collision and silent record overwrite on rapid PRN logging
        val entryId = "PRN_${medicine.medicineId}_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}"
        // Guard: Honor ad-hoc dosage override or use date-aware getDosageForDateTime so DOW_ and phase dosages apply to PRN logs (#132, #199)
        val validOverride = dosageOverride?.takeIf { it.isFinite() && it > 0.0 }
        val resolvedDosage = validOverride ?: medicine.getDosageForDateTime(dateTime)
        val entry = ScheduleEntry(
            entryId = entryId,
            userId = userId,
            medicineId = medicine.medicineId,
            scheduledDateTime = dateTime,
            takenAt = dateTime,
            status = MedicationStatus.TAKEN_ON_TIME,
            dosage = resolvedDosage
        )
        // Guard: Execute entry insertion, stock deduction, and dose notes in an atomic Room transaction to prevent state desynchronization
        val (freshMedicine, newStock) = database.withTransaction {
            database.scheduleDao().insertScheduleEntry(entry)

            // Guard: Query fresh entity from Room within transaction to prevent stale UI stock overwrites and symmetry drift with undoDoseTaken
            val fresh = database.medicineDao().getMedicineByIdDirect(medicine.medicineId) ?: medicine
            val sharedId = fresh.sharedStockId
            val sharedStock = if (sharedId != null) database.sharedStockDao().getSharedStockByIdDirect(sharedId) else null
            val preStock = if (sharedStock != null) sharedStock.currentStock else fresh.currentStock
            val preThreshold = if (sharedStock != null) sharedStock.refillThreshold else fresh.refillThreshold
            var computedStock: Double? = null
            var partialTag: String? = null
            if (preStock != null && fresh.autoDeductOnTake) {
                val deductAmount = fresh.getStockDeductionAmount(dateTime.toLocalTime(), dosageOverride = resolvedDosage, dateTime = dateTime)
                val actualDeducted = minOf(deductAmount, preStock)
                // Guard: Round PRN stock result to prevent IEEE 754 precision drift breaking threshold/zero checks
                val calculatedNewStock = roundStock(preStock - deductAmount)
                if (sharedStock != null) {
                    database.sharedStockDao().updateSharedStock(sharedStock.copy(currentStock = calculatedNewStock))
                    database.medicineDao().syncLinkedSharedStockValues(sharedStock.sharedStockId, calculatedNewStock, sharedStock.refillThreshold)
                } else {
                    val updatedMedicine = fresh.copy(currentStock = calculatedNewStock)
                    database.medicineDao().updateMedicine(updatedMedicine)
                }
                computedStock = calculatedNewStock

                // Guard: Record partial stock tag on as-needed dose when stock is exhausted to preserve inventory audit trail (#123)
                if (actualDeducted < deductAmount) {
                    val dFmt = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(actualDeducted)
                    val totalFmt = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(deductAmount)
                    partialTag = "[Partial Stock: Took $dFmt of $totalFmt]"
                }
            }
            val combinedNotes = mergeAuditTags(partialTag, notes, allowIncomingRetrospectiveTag = true)
            if (combinedNotes != null) {
                database.scheduleDao().updateDoseNotes(entryId, combinedNotes)
            }
            Pair(fresh.copy(currentStock = preStock, refillThreshold = preThreshold), computedStock)
        }

        if (newStock != null) {
            val threshold = freshMedicine.refillThreshold
            // Guard: Check freshMedicine.currentStock >= threshold and currentStock > newStock to catch boundary crossings when initial stock equals threshold
            val shouldNotifyRefill = threshold != null && ((freshMedicine.currentStock != null && freshMedicine.currentStock >= threshold && newStock <= threshold && freshMedicine.currentStock > newStock) || (freshMedicine.currentStock != null && freshMedicine.currentStock > 0.0 && newStock == 0.0))
            if (context != null && shouldNotifyRefill) {
                // Guard: Ensure notification channels are registered before posting refill alerts to prevent Android 8.0+ (API 26+) from dropping notifications
                com.example.dosezy.notifications.MedicineAlarmReceiver.createNotificationChannels(context)
                // Guard: Resolve notification strings and icon style using target profile (#BUG-REFILL-LOCALE, #184)
                val targetUser = database.userDao().getUserByIdDirect(freshMedicine.userId)
                val userLang = targetUser?.language
                    ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, userLang)
                val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                val contentIntent = android.app.PendingIntent.getActivity(
                    context,
                    (freshMedicine.medicineId + "_refill_click").hashCode(),
                    Intent(context, com.example.dosezy.MainActivity::class.java).apply {
                        // Guard: Use SINGLE_TOP with CLEAR_TOP so tapping refill notification delivers extras to onNewIntent without destroying active MainActivity instance (#BUG-REFILL-SINGLE-TOP)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        // Guard: Pass target user ID and route to medicines screen so tapping refill alert switches profile and navigates to medication list
                        putExtra("switch_to_user_id", freshMedicine.userId)
                        putExtra("fragment", "medicines")
                    },
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                // Guard: Use monochrome vector small icon and user-selected shade large icon across Android API 24-36 (#BUG-REFILL-NOTIF-BUILDER, #184)
                val iconStyle = com.example.dosezy.notifications.MedicineAlarmReceiver.resolveNotificationIconStyle(context, targetUser)

                val formattedStock = com.example.dosezy.utils.DosageFormatUtils.formatStockQuantity(newStock)
                val builder = androidx.core.app.NotificationCompat.Builder(localizedContext, com.example.dosezy.notifications.MedicineAlarmReceiver.REFILL_CHANNEL_ID)
                    .apply {
                        com.example.dosezy.notifications.MedicineAlarmReceiver.applyNotificationIcons(this, context, iconStyle)
                    }
                    .setContentTitle(localizedContext.getString(com.example.dosezy.R.string.notif_refill_alert_title, freshMedicine.medicationName))
                    .setContentText(localizedContext.getString(com.example.dosezy.R.string.notif_refill_alert_text, formattedStock))
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .apply {
                        // Guard: Android 7.0/7.1 (API 24-25) lacks NotificationChannel; set DEFAULT_ALL so refill warnings ring/vibrate
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                            setDefaults(androidx.core.app.NotificationCompat.DEFAULT_ALL)
                        }
                    }
                val refillNotifTag = freshMedicine.sharedStockId?.let { "${it}_shared_refill" } ?: "${freshMedicine.medicineId}_refill"
                nManager.notify(refillNotifTag.hashCode(), builder.build())
            }
        }

        // Guard: Resolve PRN eligible alert against latest recorded PRN intake so backdated logs never overwrite a newer dose's active timer (#142, #199)
        resyncPrnEligibleNotification(freshMedicine, context)

        if (context != null) {
            try {
                com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
            } catch (_: Exception) {}
            // Guard: Record successfully logged PRN dose to satisfy minimum engagement thresholds for review prompts (#146)
            com.example.dosezy.utils.ReviewPreferences.incrementCompletedDoses(context)
        }
    }

    /**
     * Updates the intake timestamp of an already-logged PRN dose so users can adjust or backdate
     * as-needed entries after logging (#199).
     */
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun updatePrnDoseDateTime(
        entryId: String,
        newDateTime: LocalDateTime,
        context: Context? = null
    ): Boolean {
        if (!entryId.startsWith("PRN_")) return false
        val targetMillis = newDateTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val medicine = database.withTransaction {
            val existing = database.scheduleDao().getScheduleEntryById(entryId) ?: return@withTransaction null
            database.scheduleDao().updatePrnDoseTimestamp(entryId, targetMillis, targetMillis)
            database.medicineDao().getMedicineByIdDirect(existing.medicineId)
        } ?: return false

        resyncPrnEligibleNotification(medicine, context)
        if (context != null) {
            try {
                com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
            } catch (_: Exception) {}
        }
        return true
    }

    // Guard: Derive PRN next-dose eligibility alarm solely from the latest PRN intake so retrospective logs and timestamp edits stay accurate (#199)
    @RequiresApi(Build.VERSION_CODES.O)
    internal suspend fun resyncPrnEligibleNotification(
        medicine: com.example.dosezy.data.model.Medicine,
        context: Context?
    ) {
        if (context == null) return
        val alarmScheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        alarmScheduler.cancelPrnEligibleNotification(medicine.medicineId)
        try {
            val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            nManager?.cancel((medicine.medicineId + "_prn_eligible").hashCode())
        } catch (_: Exception) {}

        if (medicine.isArchived) return

        val latestPrnTime = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
            .filter { it.entryId.startsWith("PRN_") }
            .mapNotNull { it.takenAt ?: it.scheduledDateTime }
            .maxOrNull() ?: return

        val activeFreq = medicine.effectiveFrequency(latestPrnTime.toLocalDate())
        if (activeFreq.pattern == com.example.dosezy.data.model.FrequencyPattern.AS_NEEDED) {
            val intervalHours = activeFreq.asNeededIntervalHours
            if (intervalHours != null && intervalHours > 0 && activeFreq.asNeededNotifyEligible) {
                // Guard: Add elapsed physical hours along ZonedDateTime timeline so Spring Forward / Fall Back DST transitions never shift PRN eligibility by 1h (#16)
                val zone = java.time.ZoneId.systemDefault()
                val triggerZoned = latestPrnTime.atZone(zone).plusHours(intervalHours.toLong())
                val triggerEpochMillis = triggerZoned.toInstant().toEpochMilli()
                // Guard: Skip PRN eligibility alarms after finite AS_NEEDED course endDate or outside active AS_NEEDED phase
                if (medicine.isAsNeededOnDate(triggerZoned.toLocalDate()) &&
                    triggerEpochMillis > System.currentTimeMillis()
                ) {
                    alarmScheduler.schedulePrnEligibleNotification(
                        medicineId = medicine.medicineId,
                        medicineName = medicine.medicationName,
                        triggerEpochMillis = triggerEpochMillis,
                        intervalHours = intervalHours,
                        userId = medicine.userId
                    )
                }
            }
        }
    }

    /**
     * Calculates the consecutive streak of days where scheduled medications were 100% completed (#146).
     */
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun calculateAdherenceStreak(userId: String): Int {
        val allEntries = database.scheduleDao().getAllScheduleEntries(userId)
            .filter { !it.entryId.startsWith("PRN_") }
        if (allEntries.isEmpty()) return 0

        val groupedByDate = allEntries.groupBy { it.scheduledDateTime.toLocalDate() }
        val today = LocalDate.now()
        // Guard: Step over distinct scheduled dates <= today so rest/off-days in WEEKLY, EVERY_X_DAYS, and CYCLICAL regimens do not reset active streaks
        val scheduledDates = groupedByDate.keys.filter { !it.isAfter(today) }.sortedDescending()
        if (scheduledDates.isEmpty()) return 0

        var streak = 0
        for (checkDate in scheduledDates) {
            val dayEntries = groupedByDate[checkDate].orEmpty()
            if (dayEntries.isEmpty()) continue

            val dayCompleted = dayEntries.all {
                it.status == MedicationStatus.TAKEN_ON_TIME ||
                it.status == MedicationStatus.TAKEN_LATE ||
                it.status == MedicationStatus.SKIPPED
            } && dayEntries.any {
                it.status == MedicationStatus.TAKEN_ON_TIME ||
                it.status == MedicationStatus.TAKEN_LATE
            }

            if (checkDate == today && !dayCompleted) {
                // Pending doses remaining later today do not break prior days' streak, whereas an explicit MISSED today does
                if (dayEntries.any { it.status == MedicationStatus.MISSED }) break
                continue
            }

            if (dayCompleted) {
                streak++
            } else {
                break
            }
        }
        return streak
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun getPendingEntriesBefore(userId: String, cutoffTime: LocalDateTime): List<ScheduleEntry> {
        val cutoffMillis = cutoffTime.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        return database.scheduleDao().getPendingEntriesBefore(userId, cutoffMillis)
    }

    /**
     * Automatically detects and corrects schedule entries that were serialized using legacy
     * pre-v2.5.2 ZoneId.systemDefault() epoch converters.
     * Uses entryId timestamp encoding and Medicine.scheduledTimes as untainted sources of truth.
     *
     * @return Number of schedule entries that were corrected.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun reconcileLegacyScheduleEntries(
        userId: String,
        context: Context? = null,
        triggerAlarmReschedule: Boolean = true
    ): Int {
        var correctedCount = 0
        try {
            val allEntries = database.scheduleDao().getAllScheduleEntries(userId)
            if (allEntries.isEmpty()) return 0

            val user = database.userDao().getUserByIdDirect(userId)
            val userLocale = user?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, context) }
                ?: java.util.Locale.getDefault()
            val weekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(user?.weekendDays, userLocale)

            val medicines = database.medicineDao().getMedicinesByUserDirect(userId)
            val medMap = medicines.associateBy { it.medicineId }

            for (entry in allEntries) {
                if (entry.entryId.startsWith("PRN_")) continue

                // 1. Try parsing intended LocalDateTime directly from entryId
                var intendedDateTime = parseDateTimeFromEntryId(entry.entryId)

                // 2. Fallback: match against parent Medicine.scheduledTimes (skip rolling interval and EVERY_X_HOURS meds whose valid slots fall outside the single anchor start time)
                if (intendedDateTime == null) {
                    val med = medMap[entry.medicineId]
                    val entryDate = entry.scheduledDateTime.toLocalDate()
                    val effectiveFreq = med?.effectiveFrequency(entryDate)
                    val dayTimes = med?.effectiveScheduledTimesForDate(entryDate, weekendDays).orEmpty()
                    if (med != null &&
                        effectiveFreq != null &&
                        !effectiveFreq.isRollingInterval &&
                        effectiveFreq.pattern != com.example.dosezy.data.model.FrequencyPattern.EVERY_X_HOURS &&
                        dayTimes.isNotEmpty()
                    ) {
                        intendedDateTime = findClosestScheduledTime(entry.scheduledDateTime, dayTimes)
                    }
                }

                // 3. If intendedDateTime differs from scheduledDateTime, recalibrate and update
                if (intendedDateTime != null && intendedDateTime != entry.scheduledDateTime) {
                    val duration = java.time.Duration.between(entry.scheduledDateTime, intendedDateTime)
                    val correctedTakenAt = entry.takenAt?.plus(duration)

                    val correctedEntry = entry.copy(
                        scheduledDateTime = intendedDateTime,
                        takenAt = correctedTakenAt
                    )
                    database.scheduleDao().updateScheduleEntry(correctedEntry)
                    correctedCount++
                    Log.d(TAG, "Reconciled legacy entry ${entry.entryId}: ${entry.scheduledDateTime} -> $intendedDateTime")
                }
            }

            // Guard: Skip nested rescheduleAllAlarms when already inside rescheduleMutex (autoExtendSchedules) to prevent non-reentrant mutex deadlock
            if (correctedCount > 0 && context != null && triggerAlarmReschedule) {
                rescheduleAllAlarms(userId, context)
                try {
                    com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(context)
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reconciling legacy schedule entries for user: $userId", e)
        }
        return correctedCount
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun reconcileAllProfiles(context: Context? = null): Int {
        var total = 0
        try {
            val users = database.userDao().getAllUsersDirect()
            users.forEach { user ->
                total += reconcileLegacyScheduleEntries(user.userId, context)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reconciling all profiles", e)
        }
        return total
    }
}