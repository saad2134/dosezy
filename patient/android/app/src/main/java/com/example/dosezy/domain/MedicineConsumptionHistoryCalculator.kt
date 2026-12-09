/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.utils.TimeCalculationUtils
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.temporal.ChronoUnit

/**
 * Elapsed calendar span describing how long a medication has been or was consumed (#171).
 */
@Immutable
data class ConsumptionDurationSpan(
    val years: Int,
    val months: Int,
    val days: Int,
    val totalDays: Long
)

/**
 * Single logged or due dose event in a medication's consumption timeline (#171).
 */
@Immutable
data class MedicineDoseHistoryItem(
    val entryId: String,
    val scheduledDateTime: LocalDateTime,
    val takenAt: LocalDateTime?,
    val effectiveStatus: MedicationStatus,
    val isPrn: Boolean,
    val dosageAmount: Double,
    val doseNotes: String?,
    val skipReason: String?
)

/**
 * Aggregated consumption metrics and dose log for a single [Medicine] (#171).
 */
@Immutable
data class MedicineConsumptionSummary(
    val medicine: Medicine,
    val firstTakenDate: LocalDate?,
    val lastTakenDate: LocalDate?,
    val effectiveSinceDate: LocalDate?,
    val effectiveEndDate: LocalDate,
    val durationSpan: ConsumptionDurationSpan?,
    val takenCount: Int,
    val takenOnTimeCount: Int,
    val takenLateCount: Int,
    val missedCount: Int,
    val skippedCount: Int,
    val decidedScheduledCount: Int,
    val adherenceRate: Int?,
    val totalConsumedUnits: Double,
    val logEntries: List<MedicineDoseHistoryItem>
)

/**
 * Pure domain calculator for per-medicine consumption duration, intake counts,
 * adherence, and chronological dose history across active and discontinued medications (#171).
 */
@RequiresApi(Build.VERSION_CODES.O)
object MedicineConsumptionHistoryCalculator {

    /**
     * Computes exact elapsed calendar duration between [start] and [end], or null if [start] is in the future.
     */
    fun calculateDurationSpan(start: LocalDate, end: LocalDate): ConsumptionDurationSpan? {
        if (start.isAfter(end)) return null
        val period = Period.between(start, end)
        val totalDays = ChronoUnit.DAYS.between(start, end)
        return ConsumptionDurationSpan(
            years = period.years,
            months = period.months,
            days = period.days,
            totalDays = totalDays
        )
    }

    /**
     * Evaluates all [medicines] against [scheduleEntries] and returns summaries ordered
     * active-first, then by most recent intake/start date descending, then alphabetically.
     */
    fun calculateHistories(
        medicines: List<Medicine>,
        scheduleEntries: List<ScheduleEntry>,
        missedAfterMinutes: Int,
        today: LocalDate = LocalDate.now(),
        now: LocalDateTime = LocalDateTime.now()
    ): List<MedicineConsumptionSummary> {
        if (medicines.isEmpty()) return emptyList()

        val entriesByMedicine = scheduleEntries.groupBy { it.medicineId }

        return medicines
            .map { medicine ->
                buildSummaryForMedicine(
                    medicine = medicine,
                    rawEntries = entriesByMedicine[medicine.medicineId].orEmpty(),
                    missedAfterMinutes = missedAfterMinutes,
                    today = today,
                    now = now
                )
            }
            .sortedWith(
                compareBy<MedicineConsumptionSummary> { it.medicine.isArchived }
                    .thenByDescending { it.lastTakenDate ?: it.effectiveSinceDate ?: LocalDate.MIN }
                    .thenBy { it.medicine.medicationName.lowercase() }
            )
    }

    private fun buildSummaryForMedicine(
        medicine: Medicine,
        rawEntries: List<ScheduleEntry>,
        missedAfterMinutes: Int,
        today: LocalDate,
        now: LocalDateTime
    ): MedicineConsumptionSummary {
        fun isEntryMissed(entry: ScheduleEntry): Boolean =
            entry.status == MedicationStatus.MISSED ||
                (entry.status == MedicationStatus.PENDING &&
                    now.isAfter(entry.scheduledDateTime) &&
                    TimeCalculationUtils.isMissed(entry.scheduledDateTime, now, missedAfterMinutes))

        fun resolveEffectiveStatus(entry: ScheduleEntry): MedicationStatus =
            if (entry.status == MedicationStatus.PENDING && isEntryMissed(entry)) {
                MedicationStatus.MISSED
            } else {
                entry.status
            }

        // Guard: Include PRN entries alongside past/decided scheduled doses, excluding future scheduled reminders (#171)
        val relevantEntries = rawEntries.filter { entry ->
            val isPrn = entry.entryId.startsWith("PRN_")
            isPrn ||
                entry.status != MedicationStatus.PENDING ||
                !entry.scheduledDateTime.isAfter(now)
        }

        val takenEntries = relevantEntries.filter {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE
        }
        val takenOnTimeCount = takenEntries.count { it.status == MedicationStatus.TAKEN_ON_TIME }
        val takenLateCount = takenEntries.count { it.status == MedicationStatus.TAKEN_LATE }
        val takenCount = takenEntries.size

        // Guard: Anchor consumption start on actual logged intake before falling back to medicine.startDate (#171)
        val takenDates = takenEntries.map { (it.takenAt ?: it.scheduledDateTime).toLocalDate() }
        val firstTakenDate = takenDates.minOrNull()
        val lastTakenDate = takenDates.maxOrNull()
        val effectiveSinceDate = firstTakenDate ?: medicine.startDate

        // Guard: Cap consumption duration for discontinued or completed courses so elapsed time stops when stopped (#171)
        val effectiveEndDate = when {
            medicine.isArchived -> {
                val endCandidate = listOfNotNull(
                    lastTakenDate,
                    medicine.endDate?.takeIf { !it.isAfter(today) }
                ).maxOrNull() ?: medicine.startDate ?: today
                if (endCandidate.isAfter(today)) today else endCandidate
            }
            medicine.endDate != null && medicine.endDate.isBefore(today) -> {
                val endCandidate = lastTakenDate?.let { maxOf(it, medicine.endDate) } ?: medicine.endDate
                if (endCandidate.isAfter(today)) today else endCandidate
            }
            else -> today
        }

        // Guard: Compute duration whenever actual doses exist OR startDate is known on non-future courses
        val durationSpan = effectiveSinceDate
            ?.takeIf { takenCount > 0 || !it.isAfter(effectiveEndDate) }
            ?.let { calculateDurationSpan(it, effectiveEndDate) }

        val scheduledEntries = relevantEntries.filter { !it.entryId.startsWith("PRN_") }
        val scheduledTaken = scheduledEntries.count {
            it.status == MedicationStatus.TAKEN_ON_TIME || it.status == MedicationStatus.TAKEN_LATE
        }
        val missedCount = scheduledEntries.count { isEntryMissed(it) }
        val skippedCount = scheduledEntries.count { it.status == MedicationStatus.SKIPPED }
        val overduePendingCount = scheduledEntries.count {
            it.status == MedicationStatus.PENDING &&
                it.scheduledDateTime.isBefore(now) &&
                !isEntryMissed(it)
        }
        val decidedScheduledCount = scheduledTaken + missedCount + overduePendingCount
        val adherenceRate = if (decidedScheduledCount > 0) {
            ((scheduledTaken.toDouble() / decidedScheduledCount.toDouble()) * 100.0).toInt()
        } else {
            null
        }

        val totalConsumedUnits = takenEntries.sumOf { entry ->
            entry.dosage ?: medicine.getDosageForTime(entry.scheduledDateTime.toLocalTime())
        }

        val logEntries = relevantEntries
            .map { entry ->
                val effectiveStatus = resolveEffectiveStatus(entry)
                val doseAmt = entry.dosage ?: medicine.getDosageForTime(entry.scheduledDateTime.toLocalTime())
                MedicineDoseHistoryItem(
                    entryId = entry.entryId,
                    scheduledDateTime = entry.scheduledDateTime,
                    takenAt = entry.takenAt,
                    effectiveStatus = effectiveStatus,
                    isPrn = entry.entryId.startsWith("PRN_"),
                    dosageAmount = doseAmt,
                    doseNotes = entry.doseNotes,
                    skipReason = entry.skipReason
                )
            }
            .sortedByDescending { it.takenAt ?: it.scheduledDateTime }

        return MedicineConsumptionSummary(
            medicine = medicine,
            firstTakenDate = firstTakenDate,
            lastTakenDate = lastTakenDate,
            effectiveSinceDate = effectiveSinceDate,
            effectiveEndDate = effectiveEndDate,
            durationSpan = durationSpan,
            takenCount = takenCount,
            takenOnTimeCount = takenOnTimeCount,
            takenLateCount = takenLateCount,
            missedCount = missedCount,
            skippedCount = skippedCount,
            decidedScheduledCount = decidedScheduledCount,
            adherenceRate = adherenceRate,
            totalConsumedUnits = totalConsumedUnits,
            logEntries = logEntries
        )
    }
}
