// MedicineRepository.kt
package com.example.dosezy.data.repository

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.room.withTransaction
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEffectiveDate
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.SharedStock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

import dagger.hilt.android.qualifiers.ApplicationContext

class MedicineRepository @Inject constructor(
    private val database: DosezyDatabase,
    private val scheduleRepository: ScheduleRepository,
    @ApplicationContext internal val context: Context
) {

    companion object {
        private const val TAG = "MedicineRepository"
    }

    // Active medicines only (returns Flow)
    fun getMedicinesByUser(userId: String): Flow<List<Medicine>> =
        database.medicineDao().getActiveMedicinesByUser(userId)

    // All medicines including archived (returns Flow)
    fun getAllMedicinesByUser(userId: String): Flow<List<Medicine>> =
        database.medicineDao().getMedicinesByUser(userId)

    // Archived / discontinued medicines (returns Flow)
    fun getArchivedMedicinesByUser(userId: String): Flow<List<Medicine>> =
        database.medicineDao().getArchivedMedicinesByUser(userId)

    // Guard: Use getActiveMedicinesByUserDirect to execute one-shot query without InvalidationTracker Flow observer overhead
    suspend fun getMedicinesByUserSync(userId: String): List<Medicine> =
        database.medicineDao().getActiveMedicinesByUserDirect(userId)

    // Get all medicines (active + archived) directly for cleanup / export
    suspend fun getMedicinesByUserDirect(userId: String): List<Medicine> =
        database.medicineDao().getMedicinesByUserDirect(userId)

    // Shared household medication stock queries and creation (#161)
    fun getAllSharedStocks(): Flow<List<SharedStock>> =
        database.sharedStockDao().getAllSharedStocks()

    fun getSharedStocksForMedication(medicationName: String): Flow<List<SharedStock>> =
        database.sharedStockDao().getSharedStocksForMedication(SharedStock.normalizeMedicationName(medicationName))

    suspend fun getSharedStockByIdDirect(sharedStockId: String): SharedStock? =
        database.sharedStockDao().getSharedStockByIdDirect(sharedStockId)

    suspend fun createSharedStock(
        name: String,
        medicationName: String,
        createdByUserId: String?,
        createdByName: String,
        currentStock: Double?,
        refillThreshold: Double?
    ): SharedStock {
        val roundedStock = currentStock?.takeIf { it.isFinite() && it >= 0.0 }?.let { kotlin.math.round(it * 100.0) / 100.0 }
        val roundedThreshold = refillThreshold?.takeIf { it.isFinite() && it >= 0.0 }?.let { kotlin.math.round(it * 100.0) / 100.0 }
        val stock = SharedStock(
            sharedStockId = java.util.UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Shared Stock" },
            medicationName = medicationName.trim(),
            normalizedMedicationName = SharedStock.normalizeMedicationName(medicationName),
            createdByUserId = createdByUserId,
            createdByName = createdByName.trim(),
            currentStock = roundedStock,
            refillThreshold = roundedThreshold
        )
        database.sharedStockDao().insertSharedStock(stock)
        return stock
    }

    // Guard: Hydrate medicine stock and refillThreshold from linked SharedStock inside transactions so cross-profile edits never overwrite live shared counts (#161)
    private suspend fun hydrateMedicineFromSharedStock(medicine: Medicine): Medicine {
        val sharedId = medicine.sharedStockId ?: return medicine
        val shared = database.sharedStockDao().getSharedStockByIdDirect(sharedId)
            ?: return medicine.copy(sharedStockId = null)
        return medicine.copy(
            currentStock = shared.currentStock,
            refillThreshold = shared.refillThreshold
        )
    }

    private suspend fun resolveUserWeekendDays(userId: String): Set<java.time.DayOfWeek> {
        val user = database.userDao().getUserByIdDirect(userId)
        val locale = user?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, this.context) }
            ?: java.util.Locale.getDefault()
        return com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(user?.weekendDays, locale)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Suppress("UNUSED_PARAMETER")
    suspend fun insertMedicine(medicine: Medicine, context: Context? = null) {
        Log.d(TAG, "Inserting medicine: ${medicine.medicationName} for user: ${medicine.userId}")
        val weekendDays = resolveUserWeekendDays(medicine.userId)

        // Guard: Atomically insert medicine and initial 30-day schedule entries in a single Room transaction
        database.withTransaction {
            val resolvedMedicine = hydrateMedicineFromSharedStock(medicine)
            database.medicineDao().insertMedicine(resolvedMedicine)
            val scheduleEntries = resolvedMedicine.generateScheduleEntries(LocalDate.now(), 30, weekendDays)
            database.scheduleDao().insertScheduleEntries(scheduleEntries)
            Log.d(TAG, "Generated and batch inserted ${scheduleEntries.size} schedule entries")
        }

        // SCHEDULE ALARMS IMMEDIATELY
        scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
        Log.d(TAG, "Immediately scheduled alarms for new medicine")

        // Update home screen widget
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}

        // Debug
        val allEntries = database.scheduleDao().getAllScheduleEntries(medicine.userId)
        Log.d(TAG, "Total schedule entries in DB: ${allEntries.size}")
        allEntries.take(5).forEach { entry ->
            Log.d(TAG, "Sample entry: ${entry.scheduledDateTime} - ${entry.medicineId}")
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun updateMedicine(
        medicine: Medicine,
        effectiveDate: ScheduleEffectiveDate = ScheduleEffectiveDate.TODAY
    ) {
        val oldMedicine = database.medicineDao().getMedicineByIdDirect(medicine.medicineId)
        val preResolved = hydrateMedicineFromSharedStock(medicine)

        // Guard: Dismiss stale per-medicine refill alert when stock rises above threshold, is cleared, auto-deduct is disabled, or medicine links to SharedStock
        val currentStock = preResolved.currentStock
        val threshold = preResolved.refillThreshold ?: 0.0
        val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (preResolved.sharedStockId != null || currentStock == null || !preResolved.autoDeductOnTake || currentStock > threshold) {
            nManager?.cancel((preResolved.medicineId + "_refill").hashCode())
        }
        if (currentStock != null && currentStock > threshold) {
            preResolved.sharedStockId?.let { sharedId ->
                nManager?.cancel((sharedId + "_shared_refill").hashCode())
            }
        }
        // Guard: Cancel orphaned shared refill alert if this medicine was unlinked from a SharedStock that now has no active linked medicines (#161)
        val previousSharedId = oldMedicine?.sharedStockId
        if (previousSharedId != null && previousSharedId != preResolved.sharedStockId) {
            val otherActiveExists = database.medicineDao().getMedicinesBySharedStockDirect(previousSharedId)
                .any { !it.isArchived && it.medicineId != preResolved.medicineId }
            if (!otherActiveExists) {
                nManager?.cancel((previousSharedId + "_shared_refill").hashCode())
            }
        }

        var persistedMedicine: Medicine? = null
        if (oldMedicine != null) {
            val weekendDays = resolveUserWeekendDays(medicine.userId)
            val scheduleChanged = oldMedicine.scheduledTimes != medicine.scheduledTimes ||
                    oldMedicine.weekendScheduledTimes != medicine.weekendScheduledTimes ||
                    oldMedicine.frequency != medicine.frequency ||
                    oldMedicine.timesPerDay != medicine.timesPerDay ||
                    oldMedicine.dosage != medicine.dosage ||
                    oldMedicine.customDosages != medicine.customDosages ||
                    oldMedicine.startDate != medicine.startDate ||
                    oldMedicine.endDate != medicine.endDate ||
                    oldMedicine.durationDays != medicine.durationDays ||
                    oldMedicine.phases != medicine.phases

            if (scheduleChanged) {
                val today = LocalDate.now()
                val now = LocalDateTime.now()
                val tomorrowStart = today.plusDays(1).atStartOfDay()
                val affectedDueSlots = if (effectiveDate == ScheduleEffectiveDate.TODAY) {
                    database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
                        .filter { !it.entryId.startsWith("PRN_") && it.scheduledDateTime.toLocalDate() == today && !it.scheduledDateTime.isAfter(now) }
                        .map { it.scheduledDateTime }
                } else {
                    emptyList()
                }

                val preserveRollingAnchor =
                    (medicine.frequency.isRollingInterval || medicine.phases?.any { it.frequency.isRollingInterval } == true) &&
                        (oldMedicine.frequency.isRollingInterval || oldMedicine.phases?.any { it.frequency.isRollingInterval } == true) &&
                        oldMedicine.scheduledTimes == medicine.scheduledTimes &&
                        oldMedicine.phases?.map { it.scheduledTimes } == medicine.phases?.map { it.scheduledTimes }

                // Guard: When applying schedule change from TOMORROW, scope alarm cancellation to >= tomorrowStart so today's snoozes/nagging/safeguards remain intact
                if (effectiveDate == ScheduleEffectiveDate.TOMORROW) {
                    scheduleRepository.cancelAlarmsForMedicine(medicine.medicineId, this.context, tomorrowStart)
                    // Guard: Wrap medicine metadata update and schedule regeneration atomically in withTransaction (#BUG-ATOMIC-MED-UPDATE)
                    database.withTransaction {
                        val hydratedMedicine = hydrateMedicineFromSharedStock(medicine)
                        database.medicineDao().updateMedicine(hydratedMedicine)
                        cleanupOrphanSharedStock(previousSharedId, hydratedMedicine.sharedStockId)
                        persistedMedicine = hydratedMedicine
                        val existingEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
                        val tomorrowEpochMillis = tomorrowStart.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                        database.scheduleDao().deleteUntakenScheduleEntriesFrom(medicine.medicineId, tomorrowEpochMillis)

                        // Guard: Preserve takenAt-anchored rolling schedule when editing non-anchor fields across tomorrow boundary (#BUG-ROLLING-EDIT-RESET)
                        val newEntries = generateUpdatedScheduleEntries(
                            medicine = hydratedMedicine,
                            windowStart = tomorrowStart,
                            fallbackStartDate = today.plusDays(1),
                            existingEntries = existingEntries,
                            preserveRollingAnchor = preserveRollingAnchor,
                            weekendDays = weekendDays
                        )
                        database.scheduleDao().insertScheduleEntries(newEntries)
                    }
                } else {
                    // Cancel existing alarms for this medicine BEFORE modifying or deleting schedule entries
                    scheduleRepository.cancelAlarmsForMedicine(medicine.medicineId, this.context)
                    // Guard: Wrap medicine metadata update and schedule regeneration atomically in withTransaction (#BUG-ATOMIC-MED-UPDATE)
                    database.withTransaction {
                        val hydratedMedicine = hydrateMedicineFromSharedStock(medicine)
                        database.medicineDao().updateMedicine(hydratedMedicine)
                        cleanupOrphanSharedStock(previousSharedId, hydratedMedicine.sharedStockId)
                        persistedMedicine = hydratedMedicine
                        regenerateTodaySchedulePreservingHistory(hydratedMedicine, preserveRollingAnchor = preserveRollingAnchor, weekendDays = weekendDays)
                    }
                }

                scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
                if (affectedDueSlots.isNotEmpty()) {
                    scheduleRepository.resyncDueCohortNotificationsForSlots(medicine.userId, affectedDueSlots, this.context)
                }
            } else {
                database.withTransaction {
                    val hydratedMedicine = hydrateMedicineFromSharedStock(medicine)
                    database.medicineDao().updateMedicine(hydratedMedicine)
                    cleanupOrphanSharedStock(previousSharedId, hydratedMedicine.sharedStockId)
                    persistedMedicine = hydratedMedicine
                }
                scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
            }
        } else {
            val weekendDays = resolveUserWeekendDays(medicine.userId)
            // Fallback if old medicine wasn't in DB: cancel existing alarms first
            scheduleRepository.cancelAlarmsForMedicine(medicine.medicineId, this.context)
            // Guard: Atomically update medicine metadata, delete untaken entries, and insert new entries (#BUG-ATOMIC-MED-UPDATE)
            database.withTransaction {
                val hydratedMedicine = hydrateMedicineFromSharedStock(medicine)
                database.medicineDao().updateMedicine(hydratedMedicine)
                cleanupOrphanSharedStock(previousSharedId, hydratedMedicine.sharedStockId)
                persistedMedicine = hydratedMedicine
                regenerateTodaySchedulePreservingHistory(hydratedMedicine, weekendDays = weekendDays)
            }
            scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
        }

        // Guard: Re-arm PRN next-eligible notification after cancelAlarmsForMedicine wiped it on TODAY/unarchive edits
        scheduleRepository.resyncPrnEligibleNotification(persistedMedicine ?: preResolved, this.context)

        // Update home screen widget
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
    }

    /**
     * Regenerates today's-onward schedule entries inside an active transaction while preserving
     * earlier-today MISSED records and overdue (< now - 15m) PENDING slots that remain active.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    private suspend fun regenerateTodaySchedulePreservingHistory(
        medicine: Medicine,
        preserveRollingAnchor: Boolean = false,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        // Guard: Keep earlier-today MISSED history and overdue (< cutoff) PENDING slots because generateScheduleEntries skips < now - 15m
        val cutoff = now.minusMinutes(15)
        val cutoffEpochMillis = cutoff.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val existingEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)

        database.scheduleDao().deleteUntakenScheduleEntriesFrom(medicine.medicineId, cutoffEpochMillis)

        val activePhaseToday = medicine.resolvePhaseForDate(today)
        val effectiveFreqToday = activePhaseToday?.frequency ?: medicine.frequency
        val effectiveTimesToday = medicine.effectiveScheduledTimesForDate(today, weekendDays)
        val shouldTakeToday = !medicine.isArchived &&
            effectiveFreqToday.pattern != com.example.dosezy.data.model.FrequencyPattern.AS_NEEDED &&
            com.example.dosezy.domain.ScheduleRecurrenceEngine.shouldTakeOnDate(medicine, today)
        val activeCleanTimes = effectiveTimesToday.map { it.withSecond(0).withNano(0) }.toSet()

        existingEntries
            .filter {
                it.status == MedicationStatus.PENDING &&
                    it.scheduledDateTime.toLocalDate() == today &&
                    it.scheduledDateTime.isBefore(cutoff)
            }
            .forEach { entry ->
                val slotTime = entry.scheduledDateTime.toLocalTime().withSecond(0).withNano(0)
                // Guard: Match non-rolling EVERY_X_HOURS slots along the continuous anchor interval grid so earlier-today non-anchor doses are not erroneously deleted
                val slotStillActive = shouldTakeToday && when {
                    effectiveFreqToday.isRollingInterval -> true
                    effectiveFreqToday.pattern == com.example.dosezy.data.model.FrequencyPattern.EVERY_X_HOURS -> {
                        val intervalMins = effectiveFreqToday.effectiveIntervalMinutes().toLong()
                        val explicitStartDate = activePhaseToday?.startDate ?: medicine.startDate
                        val anchorDate = explicitStartDate ?: java.time.LocalDate.of(2020, 1, 1)
                        val anchorTime = (effectiveTimesToday.firstOrNull() ?: java.time.LocalTime.of(8, 0)).withSecond(0).withNano(0)
                        val anchorDt = java.time.LocalDateTime.of(anchorDate, anchorTime)
                        val entryDt = entry.scheduledDateTime.withSecond(0).withNano(0)
                        val afterAnchor = explicitStartDate == null || !entryDt.isBefore(anchorDt)
                        intervalMins > 0L && afterAnchor &&
                            kotlin.math.abs(java.time.Duration.between(anchorDt, entryDt).toMinutes()) % intervalMins == 0L
                    }
                    effectiveTimesToday.isEmpty() -> true
                    else -> slotTime in activeCleanTimes
                }
                if (!slotStillActive) {
                    database.scheduleDao().deleteScheduleEntry(entry.entryId)
                } else {
                    val expectedDosage = medicine.getDosageForDateTime(entry.scheduledDateTime)
                    if (entry.dosage != expectedDosage) {
                        database.scheduleDao().updateScheduleEntry(entry.copy(dosage = expectedDosage))
                    }
                }
            }

        val newEntries = generateUpdatedScheduleEntries(
            medicine = medicine,
            windowStart = cutoff,
            fallbackStartDate = today,
            existingEntries = existingEntries,
            preserveRollingAnchor = preserveRollingAnchor,
            weekendDays = weekendDays
        )
        database.scheduleDao().insertScheduleEntries(newEntries)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun generateUpdatedScheduleEntries(
        medicine: Medicine,
        windowStart: LocalDateTime,
        fallbackStartDate: LocalDate,
        existingEntries: List<ScheduleEntry>,
        preserveRollingAnchor: Boolean,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): List<ScheduleEntry> {
        if (!medicine.phases.isNullOrEmpty()) {
            val rollingPhases = medicine.phases.filter { it.frequency.isRollingInterval }
            if (!preserveRollingAnchor || rollingPhases.isEmpty()) {
                return medicine.generateScheduleEntries(fallbackStartDate, 30, weekendDays)
            }
            val combined = mutableListOf<ScheduleEntry>()
            val baseEntries = medicine.generateScheduleEntries(fallbackStartDate, 30, weekendDays)
            for (phase in medicine.phases) {
                val phaseEnd = phase.effectiveEndDate()
                if (!phase.frequency.isRollingInterval) {
                    combined.addAll(baseEntries.filter { e ->
                        val d = e.scheduledDateTime.toLocalDate()
                        !d.isBefore(phase.startDate) && (phaseEnd == null || !d.isAfter(phaseEnd))
                    })
                    continue
                }
                val phaseSlice = com.example.dosezy.domain.ScheduleRecurrenceEngine.resolvePhaseSliceForDate(medicine, phase.startDate)
                    ?: continue
                val intervalMinutes = com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(phaseSlice)
                val latestInPhase = existingEntries
                    .filter { e ->
                        val d = (e.takenAt ?: e.scheduledDateTime).toLocalDate()
                        !e.entryId.startsWith("PRN_") &&
                            (e.status == MedicationStatus.TAKEN_ON_TIME || e.status == MedicationStatus.TAKEN_LATE) &&
                            !d.isBefore(phase.startDate) && (phaseEnd == null || !d.isAfter(phaseEnd))
                    }
                    .maxByOrNull { it.takenAt ?: it.scheduledDateTime }
                if (latestInPhase != null && intervalMinutes != null && intervalMinutes > 0) {
                    var anchor = (latestInPhase.takenAt ?: latestInPhase.scheduledDateTime)
                        .plusMinutes(intervalMinutes)
                        .withSecond(0)
                        .withNano(0)
                    val startBoundary = phase.startDate.atStartOfDay()
                    val effectiveWindowStart = if (startBoundary.isAfter(windowStart)) startBoundary else windowStart
                    if (anchor.isBefore(effectiveWindowStart)) {
                        val diffMinutes = java.time.Duration.between(anchor, effectiveWindowStart).toMinutes()
                        val steps = (diffMinutes + intervalMinutes - 1) / intervalMinutes
                        anchor = anchor.plusMinutes(steps * intervalMinutes)
                    }
                    combined.addAll(
                        com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
                            medicine = phaseSlice,
                            anchorDateTime = anchor,
                            daysCount = 30
                        )
                    )
                } else {
                    combined.addAll(baseEntries.filter { e ->
                        val d = e.scheduledDateTime.toLocalDate()
                        !d.isBefore(phase.startDate) && (phaseEnd == null || !d.isAfter(phaseEnd))
                    })
                }
            }
            return combined.distinctBy { it.entryId }.sortedBy { it.scheduledDateTime }
        }
        if (preserveRollingAnchor) {
            // Guard: Re-project rolling doses from latest taken dose timestamp instead of resetting to static scheduledTimes when cadence anchor did not change (#BUG-ROLLING-EDIT-RESET)
            val latestTaken = existingEntries
                .filter {
                    !it.entryId.startsWith("PRN_") &&
                        (it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE)
                }
                .maxByOrNull { it.takenAt ?: it.scheduledDateTime }
            val intervalMinutes = com.example.dosezy.domain.ScheduleRecurrenceEngine.getRollingIntervalMinutes(medicine)
            if (latestTaken != null && intervalMinutes != null && intervalMinutes > 0) {
                var anchor = (latestTaken.takenAt ?: latestTaken.scheduledDateTime)
                    .plusMinutes(intervalMinutes)
                    .withSecond(0)
                    .withNano(0)
                val startBoundary = medicine.startDate?.atStartOfDay()
                val effectiveWindowStart = if (startBoundary != null && startBoundary.isAfter(windowStart)) startBoundary else windowStart
                if (anchor.isBefore(effectiveWindowStart)) {
                    val diffMinutes = java.time.Duration.between(anchor, effectiveWindowStart).toMinutes()
                    val steps = (diffMinutes + intervalMinutes - 1) / intervalMinutes
                    anchor = anchor.plusMinutes(steps * intervalMinutes)
                }
                return com.example.dosezy.domain.ScheduleRecurrenceEngine.generateRollingScheduleEntries(
                    medicine = medicine,
                    anchorDateTime = anchor,
                    daysCount = 30
                )
            }
        }
        return medicine.generateScheduleEntries(fallbackStartDate, 30, weekendDays)
    }

    /**
     * Regenerates upcoming pending schedules for active medications using alternate weekend times
     * when the profile's weekend definition changes in Preferences > General (#191).
     */
    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun regenerateSchedulesForWeekendChange(userId: String) {
        val weekendDays = resolveUserWeekendDays(userId)
        val medicines = database.medicineDao().getActiveMedicinesByUserDirect(userId)
            .filter { !it.isArchived && it.hasWeekendScheduledTimes() }
        if (medicines.isEmpty()) return

        for (med in medicines) {
            scheduleRepository.cancelAlarmsForMedicine(med.medicineId, this.context)
            // Guard: Preserve takenAt-anchored rolling schedule slots when weekend/language change triggers regeneration
            val isRolling = med.frequency.isRollingInterval || med.phases?.any { it.frequency.isRollingInterval } == true
            database.withTransaction {
                regenerateTodaySchedulePreservingHistory(med, preserveRollingAnchor = isRolling, weekendDays = weekendDays)
            }
        }
        scheduleRepository.rescheduleAllAlarms(userId, this.context)
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
    }

    /**
     * Atomically replenishes medicine inventory from fresh database state inside a Room transaction
     * and rounds to 2 decimals to prevent stale-UI-snapshot overwrites and IEEE 754 float drift.
     */
    suspend fun refillMedicineStock(medicineId: String, addedQuantity: Double): Double? {
        if (addedQuantity <= 0.0 || !addedQuantity.isFinite()) return null
        var updatedMedicine: Medicine? = null
        database.withTransaction {
            val fresh = database.medicineDao().getMedicineByIdDirect(medicineId) ?: return@withTransaction
            val sharedId = fresh.sharedStockId
            val shared = if (sharedId != null) database.sharedStockDao().getSharedStockByIdDirect(sharedId) else null
            if (shared != null) {
                // Guard: Refill SharedStock and sync every linked profile medicine atomically in one transaction (#161)
                val newStock = kotlin.math.round(((shared.currentStock ?: fresh.currentStock ?: 0.0) + addedQuantity) * 100.0) / 100.0
                database.sharedStockDao().updateSharedStock(shared.copy(currentStock = newStock))
                database.medicineDao().syncLinkedSharedStockValues(shared.sharedStockId, newStock, shared.refillThreshold)
                updatedMedicine = fresh.copy(currentStock = newStock, refillThreshold = shared.refillThreshold)
            } else {
                val newStock = kotlin.math.round(((fresh.currentStock ?: 0.0) + addedQuantity) * 100.0) / 100.0
                val nextMed = fresh.copy(currentStock = newStock)
                database.medicineDao().updateMedicine(nextMed)
                updatedMedicine = nextMed
            }
        }
        val persisted = updatedMedicine ?: return null
        val threshold = persisted.refillThreshold ?: 0.0
        if ((persisted.currentStock ?: 0.0) > threshold) {
            try {
                val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                nManager?.cancel((medicineId + "_refill").hashCode())
                persisted.sharedStockId?.let { sharedId ->
                    nManager?.cancel((sharedId + "_shared_refill").hashCode())
                }
            } catch (_: Exception) {}
        }
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
        return persisted.currentStock
    }


    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun archiveMedicine(medicine: Medicine) {
        // Capture due today slot times before cancelling/deleting so surviving cohort notifications can be restored
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val affectedDueSlots = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
            .filter { !it.entryId.startsWith("PRN_") && it.scheduledDateTime.toLocalDate() == today && !it.scheduledDateTime.isAfter(now) }
            .map { it.scheduledDateTime }

        // 1. Cancel future alarms for this medicine
        scheduleRepository.cancelAlarmsForMedicine(medicine.medicineId, this.context)
        // Guard: Dismiss active refill warning notification from shade when medicine is archived
        val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        nManager?.cancel((medicine.medicineId + "_refill").hashCode())
        // Guard: Atomically delete future pending entries and update archived status in a single Room transaction
        val nowMillis = java.time.LocalDateTime.now().atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        var dismissSharedRefillId: String? = null
        database.withTransaction {
            database.scheduleDao().deleteFuturePendingScheduleEntries(medicine.medicineId, nowMillis)
            database.medicineDao().setArchivedStatus(medicine.medicineId, true)
            medicine.sharedStockId?.let { sharedId ->
                if (database.medicineDao().getMedicinesBySharedStockDirect(sharedId).none { !it.isArchived }) {
                    dismissSharedRefillId = sharedId
                }
            }
        }
        dismissSharedRefillId?.let { sharedId ->
            nManager?.cancel((sharedId + "_shared_refill").hashCode())
        }
        // 4. Reschedule remaining active alarms and restore surviving due cohort shade notifications
        scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
        scheduleRepository.resyncDueCohortNotificationsForSlots(medicine.userId, affectedDueSlots, this.context)
        // 5. Update home widget
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun unarchiveMedicine(medicine: Medicine) {
        val today = LocalDate.now()
        // Guard: If unarchiving a finite course with an expired endDate, shift root and multi-phase dates forward from today
        val isExpiredFiniteCourse = medicine.endDate != null && medicine.endDate.isBefore(today)
        val activeMedicine = if (isExpiredFiniteCourse) {
            val shiftedPhases = medicine.phases?.takeIf { it.isNotEmpty() }?.let { phaseList ->
                val baseStart = medicine.startDate ?: phaseList.minOf { it.startDate }
                val shiftDays = java.time.temporal.ChronoUnit.DAYS.between(baseStart, today)
                phaseList.map { phase ->
                    phase.copy(
                        startDate = phase.startDate.plusDays(shiftDays),
                        endDate = phase.endDate?.plusDays(shiftDays)
                    )
                }
            }
            val duration = medicine.durationDays?.toLong()?.coerceAtLeast(1L)
                ?: if (medicine.startDate != null) (java.time.temporal.ChronoUnit.DAYS.between(medicine.startDate, medicine.endDate) + 1L).coerceAtLeast(1L)
                else 30L
            medicine.copy(
                isArchived = false,
                startDate = today,
                endDate = today.plusDays((duration - 1L).coerceAtLeast(0L)),
                durationDays = duration.toInt(),
                phases = shiftedPhases ?: medicine.phases
            )
        } else {
            medicine.copy(isArchived = false)
        }

        // 2. Atomically hydrate SharedStock, update medicine, and insert regenerated schedule entries in a Room transaction (#15)
        val weekendDays = resolveUserWeekendDays(medicine.userId)
        val savedActiveMedicine = database.withTransaction {
            val hydratedActive = hydrateMedicineFromSharedStock(activeMedicine)
            val newEntries = hydratedActive.generateScheduleEntries(today, 30, weekendDays)
            if (isExpiredFiniteCourse || hydratedActive.sharedStockId != activeMedicine.sharedStockId || hydratedActive.currentStock != activeMedicine.currentStock || hydratedActive.refillThreshold != activeMedicine.refillThreshold) {
                database.medicineDao().updateMedicine(hydratedActive)
            } else {
                database.medicineDao().setArchivedStatus(medicine.medicineId, false)
            }
            database.scheduleDao().insertScheduleEntries(newEntries)
            hydratedActive
        }
        // 3. Reschedule all alarms for user so grouped slots and PRN eligibility timers are safely reconstructed
        scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
        scheduleRepository.resyncPrnEligibleNotification(savedActiveMedicine, this.context)
        // 4. Update home widget
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun deleteMedicinePermanently(medicine: Medicine) {
        // Capture due today slot times before deleting so surviving cohort notifications can be restored
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val affectedDueSlots = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
            .filter { !it.entryId.startsWith("PRN_") && it.scheduledDateTime.toLocalDate() == today && !it.scheduledDateTime.isAfter(now) }
            .map { it.scheduledDateTime }

        // Cancel alarms first
        scheduleRepository.cancelAlarmsForMedicine(medicine.medicineId, this.context)
        // Guard: Dismiss active refill warning notification from shade when medicine is permanently deleted
        val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        nManager?.cancel((medicine.medicineId + "_refill").hashCode())
        // Guard: Atomically delete schedule entries, medicine entity, and orphaned SharedStock row when last linked medicine is removed (#161)
        var dismissSharedRefillId: String? = null
        database.withTransaction {
            database.scheduleDao().deleteScheduleEntriesByMedicine(medicine.medicineId)
            database.medicineDao().deleteMedicine(medicine)
            medicine.sharedStockId?.let { sharedId ->
                val remaining = database.medicineDao().getMedicinesBySharedStockDirect(sharedId)
                if (remaining.isEmpty()) {
                    database.sharedStockDao().deleteSharedStockById(sharedId)
                    dismissSharedRefillId = sharedId
                } else if (remaining.none { !it.isArchived }) {
                    dismissSharedRefillId = sharedId
                }
            }
        }
        dismissSharedRefillId?.let { sharedId ->
            nManager?.cancel((sharedId + "_shared_refill").hashCode())
        }

        // Guard: Prune deleted medicine ID from custom order sequence to prevent orphaned preference leaks in storage (#BUG-MED-REPO-DELETE-ORDER)
        try {
            MedicineOrderPreferences.removeMedicine(this.context, medicine.userId, medicine.medicineId)
        } catch (_: Exception) {}

        // Guard: Delete internal storage medicine photo and verify canonicalPath to prevent storage leaks and path traversal
        medicine.imageUri?.let { uriStr ->
            try {
                val cleanPath = uriStr.removePrefix("file://")
                val file = java.io.File(cleanPath)
                val filesDir = this.context.filesDir
                if (file.exists() && (file.parentFile?.canonicalPath == filesDir.canonicalPath || file.canonicalPath.startsWith(filesDir.canonicalPath + java.io.File.separator))) {
                    file.delete()
                }
            } catch (_: Exception) {}
        }

        // Reschedule remaining active alarms and restore surviving due cohort shade notifications
        scheduleRepository.rescheduleAllAlarms(medicine.userId, this.context)
        scheduleRepository.resyncDueCohortNotificationsForSlots(medicine.userId, affectedDueSlots, this.context)

        // Update home screen widget
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgets(this.context)
        } catch (_: Exception) {}
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun deleteMedicine(medicine: Medicine) {
        deleteMedicinePermanently(medicine)
    }

    // Guard: Delete orphaned SharedStock rows left when unlinking a medicine in updateMedicine (#161)
    private suspend fun cleanupOrphanSharedStock(previousSharedId: String?, nextSharedId: String?) {
        if (previousSharedId != null && previousSharedId != nextSharedId) {
            if (database.medicineDao().getMedicinesBySharedStockDirect(previousSharedId).isEmpty()) {
                database.sharedStockDao().deleteSharedStockById(previousSharedId)
            }
        }
    }

    /**
     * Cleans up unreferenced SharedStock rows and shade notifications after a user profile deletion.
     */
    suspend fun cleanupSharedStocksAfterDeletion(sharedStockIds: Collection<String>) {
        if (sharedStockIds.isEmpty()) return
        val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        val sharedIdsToDismiss = mutableListOf<String>()
        database.withTransaction {
            sharedStockIds.distinct().forEach { sharedId ->
                val remaining = database.medicineDao().getMedicinesBySharedStockDirect(sharedId)
                if (remaining.isEmpty()) {
                    database.sharedStockDao().deleteSharedStockById(sharedId)
                    sharedIdsToDismiss.add(sharedId)
                } else if (remaining.none { !it.isArchived }) {
                    sharedIdsToDismiss.add(sharedId)
                }
            }
        }
        sharedIdsToDismiss.forEach { sharedId ->
            try {
                nManager?.cancel((sharedId + "_shared_refill").hashCode())
            } catch (_: Exception) {}
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun deleteMedicine(medicineId: String) {
        val med = database.medicineDao().getMedicineByIdDirect(medicineId)
        if (med != null) {
            deleteMedicinePermanently(med)
        } else {
            // Guard: Retrieve userId from orphaned entries before deletion to reschedule sibling alarms for shared time slots
            val orphanedEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicineId)
            val affectedUserId = orphanedEntries.firstOrNull()?.userId
            val nManager = this.context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            nManager?.cancel((medicineId + "_refill").hashCode())
            scheduleRepository.cancelAlarmsForMedicine(medicineId, this.context)
            database.scheduleDao().deleteScheduleEntriesByMedicine(medicineId)
            if (affectedUserId != null) {
                try {
                    MedicineOrderPreferences.removeMedicine(this.context, affectedUserId, medicineId)
                } catch (_: Exception) {}
                scheduleRepository.rescheduleAllAlarms(affectedUserId, this.context)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun addMedicineWithAlarms(medicine: Medicine, context: Context) {
        // Insert the medicine
        insertMedicine(medicine)

        // Schedule alarms for this medicine
        scheduleRepository.scheduleAlarmsForMedicine(medicine.medicineId, context)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun updateMedicineWithAlarms(
        medicine: Medicine,
        @Suppress("UNUSED_PARAMETER") context: Context,
        effectiveDate: ScheduleEffectiveDate = ScheduleEffectiveDate.TODAY
    ) {
        // Guard: Delegate solely to updateMedicine so today's alarms/snoozes/safeguards are not wiped after TOMORROW updates
        updateMedicine(medicine, effectiveDate)
    }

    @RequiresApi(Build.VERSION_CODES.O)
    suspend fun deleteMedicineWithAlarms(medicineId: String, context: Context) {
        val med = database.medicineDao().getMedicineByIdDirect(medicineId)
        if (med != null) {
            // Guard: Delegate to deleteMedicinePermanently to ensure alarms are rescheduled for remaining sibling medications
            deleteMedicinePermanently(med)
        } else {
            // Guard: Retrieve userId from orphaned entries to reschedule sibling alarms for shared time slots before deleting
            val orphanedEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicineId)
            val affectedUserId = orphanedEntries.firstOrNull()?.userId
            scheduleRepository.cancelAlarmsForMedicine(medicineId, context)
            database.scheduleDao().deleteScheduleEntriesByMedicine(medicineId)
            if (affectedUserId != null) {
                try {
                    MedicineOrderPreferences.removeMedicine(context, affectedUserId, medicineId)
                } catch (_: Exception) {}
                scheduleRepository.rescheduleAllAlarms(affectedUserId, context)
            }
        }
    }
}