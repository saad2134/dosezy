/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain

import android.os.Build
import androidx.annotation.RequiresApi
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Pure domain engine responsible for computing recurring medication dose schedules,
 * interval timelines across midnight boundaries, and frequency evaluations.
 */
object ScheduleRecurrenceEngine {

    /**
     * pure domain engine responsible for computing recurring medication dose schedules,
     * interval timelines across midnight boundaries, and frequency evaluations.
     */
    /**
     * Calculates the duration in minutes for a single rolling intake interval based on medicine frequency pattern.
     * Returns null if the medicine is not configured for rolling intervals or has an incompatible pattern (#119).
     */
    fun getRollingIntervalMinutes(medicine: Medicine): Long? {
        if (!medicine.frequency.isRollingInterval) return null
        return when (medicine.frequency.pattern) {
            FrequencyPattern.DAILY -> {
                val times = medicine.timesPerDay.coerceAtLeast(1)
                1440L / times
            }
            FrequencyPattern.EVERY_X_HOURS -> medicine.frequency.effectiveIntervalMinutes().toLong()
            FrequencyPattern.EVERY_X_DAYS -> {
                // Guard: Restrict EVERY_X_DAYS rolling intervals to single-dose-per-day regimens so multi-slot days do not wipe remaining same-day doses (#5)
                if (medicine.timesPerDay > 1 || medicine.scheduledTimes.size > 1) return null
                val days = (medicine.frequency.intervalDays ?: 1).coerceAtLeast(1)
                days * 1440L
            }
            else -> null
        }
    }

    /**
     * Resolves the effective single-phase [Medicine] slice covering [targetDate].
     * Returns [medicine] unchanged for single-phase regimens, or null when [targetDate] lies in a gap.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun resolvePhaseSliceForDate(medicine: Medicine, targetDate: LocalDate): Medicine? {
        if (medicine.phases.isNullOrEmpty()) return medicine
        val phase = medicine.resolvePhaseForDate(targetDate) ?: return null
        return medicine.copy(
            startDate = phase.startDate,
            endDate = phase.effectiveEndDate(),
            durationDays = phase.durationDays,
            frequency = phase.frequency,
            scheduledTimes = phase.scheduledTimes,
            weekendScheduledTimes = phase.weekendScheduledTimes,
            timesPerDay = phase.timesPerDay,
            dosage = phase.dosage,
            customDosages = phase.customDosages,
            phases = null
        )
    }

    /**
     * Projects future schedule entries anchored dynamically from a specific date-time
     * (such as takenAt + interval) using fixed rolling interval spacing (#119).
     *
     * @param medicine Target medicine entity.
     * @param anchorDateTime Starting date-time for the first projected future entry.
     * @param daysCount Number of days forward to project entries (default: 30 days).
     * @return List of generated [ScheduleEntry] items.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun generateRollingScheduleEntries(
        medicine: Medicine,
        anchorDateTime: LocalDateTime,
        daysCount: Int = 30
    ): List<ScheduleEntry> {
        val intervalMinutes = getRollingIntervalMinutes(medicine) ?: return emptyList()
        if (medicine.isArchived || medicine.frequency.pattern == FrequencyPattern.AS_NEEDED) return emptyList()

        val entries = mutableListOf<ScheduleEntry>()
        // Guard: Extend horizon to end-of-day (LocalTime.MAX) so finite courses ending on dayCount include evening doses
        val endDateTime = anchorDateTime.toLocalDate().plusDays(daysCount.toLong()).atTime(LocalTime.MAX)
        val effectiveEnd = if (medicine.endDate != null) {
            val medEnd = medicine.endDate.atTime(LocalTime.MAX)
            if (medEnd.isBefore(endDateTime)) medEnd else endDateTime
        } else {
            endDateTime
        }

        var cursor = anchorDateTime.withSecond(0).withNano(0)
        while (!cursor.isAfter(effectiveEnd)) {
            val itemDate = cursor.toLocalDate()
            val cleanTime = cursor.toLocalTime().withSecond(0).withNano(0)
            val scheduledDateTime = cursor.withSecond(0).withNano(0)
            val entryId = "${medicine.medicineId}_${itemDate}_${cleanTime}".replace(":", "_").replace("-", "_")

            entries.add(
                ScheduleEntry(
                    entryId = entryId,
                    userId = medicine.userId,
                    medicineId = medicine.medicineId,
                    scheduledDateTime = scheduledDateTime,
                    status = MedicationStatus.PENDING,
                    dosage = medicine.getDosageForDateTime(scheduledDateTime)
                )
            )
            cursor = cursor.plusMinutes(intervalMinutes)
        }
        return entries
    }

    /**
     * Generates schedule entries for a medicine across a given date range.
     *
     * @param medicine The target medicine entity.
     * @param startDateRange The start date for generating schedule entries.
     * @param days Number of days to generate entries for (default: 30 days).
     * @return List of computed [ScheduleEntry] objects.
     */
    @JvmOverloads
    @RequiresApi(Build.VERSION_CODES.O)
    fun generateScheduleEntries(
        medicine: Medicine,
        startDateRange: LocalDate,
        days: Int = 30,
        weekendDays: Set<DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): List<ScheduleEntry> {
        if (medicine.isArchived) return emptyList()

        // Guard: Multi-phase regimens delegate each active phase to the recurrence generator within non-overlapping bounds (#132)
        if (!medicine.phases.isNullOrEmpty()) {
            val minPhaseStart = medicine.phases.minOf { it.startDate }
            val rangeEnd = startDateRange.plusDays(days.toLong())
            val horizonEnd = if (minPhaseStart.isAfter(rangeEnd)) minPhaseStart.plusDays(days.toLong()) else rangeEnd
            val combined = mutableListOf<ScheduleEntry>()
            for (phase in medicine.phases) {
                if (phase.frequency.pattern == FrequencyPattern.AS_NEEDED) continue
                val phaseSlice = medicine.copy(
                    startDate = phase.startDate,
                    endDate = phase.effectiveEndDate(),
                    durationDays = phase.durationDays,
                    frequency = phase.frequency,
                    scheduledTimes = phase.scheduledTimes,
                    weekendScheduledTimes = phase.weekendScheduledTimes,
                    timesPerDay = phase.timesPerDay,
                    dosage = phase.dosage,
                    customDosages = phase.customDosages,
                    phases = null
                )
                val sliceStart = if (phase.startDate.isAfter(startDateRange)) phase.startDate else startDateRange
                val phaseEnd = phase.effectiveEndDate()
                val sliceEnd = if (phaseEnd != null && phaseEnd.isBefore(horizonEnd)) phaseEnd else horizonEnd
                if (!sliceStart.isAfter(sliceEnd)) {
                    val sliceDays = java.time.temporal.ChronoUnit.DAYS.between(sliceStart, sliceEnd).toInt().coerceAtLeast(0)
                    combined.addAll(generateScheduleEntries(phaseSlice, sliceStart, sliceDays, weekendDays))
                }
            }
            return combined.distinctBy { it.entryId }.sortedBy { it.scheduledDateTime }
        }

        // As-needed (PRN) and archived medications do not generate automated scheduled reminder slots
        if (medicine.frequency.pattern == FrequencyPattern.AS_NEEDED) {
            return emptyList()
        }

        val entries = mutableListOf<ScheduleEntry>()
        val effectiveStart = if (medicine.startDate != null && medicine.startDate.isAfter(startDateRange)) {
            medicine.startDate
        } else {
            startDateRange
        }
        val rangeEnd = startDateRange.plusDays(days.toLong())
        // Guard: Extend targetEnd from medicine.startDate when start date is beyond startDateRange to prevent 0-entry generation for distant future regimens (#BUG-RECURRENCE-FUTURE-START)
        val targetEnd = if (medicine.startDate != null && medicine.startDate.isAfter(rangeEnd)) {
            medicine.startDate.plusDays(days.toLong())
        } else {
            rangeEnd
        }
        val effectiveEnd = if (medicine.endDate != null && medicine.endDate.isBefore(targetEnd)) {
            medicine.endDate
        } else {
            targetEnd
        }

        if (effectiveStart.isAfter(effectiveEnd)) return emptyList()

        // Guard: Generate EVERY_X_HOURS along a continuous timeline across midnight boundaries rather than day-by-day truncation to prevent missing nocturnal doses and schedule drift
        if (medicine.frequency.pattern == FrequencyPattern.EVERY_X_HOURS) {
            // Guard: Step in minutes (5..1440) so sub-hour and fractional-hour intervals (e.g. 0.5h = 30m, 3.5h = 210m) schedule accurately (#187)
            val intervalMins = medicine.frequency.effectiveIntervalMinutes().toLong()
            val startTime = (medicine.scheduledTimes.firstOrNull() ?: LocalTime.of(8, 0)).withSecond(0).withNano(0)
            // Guard: Anchor to stable epoch if startDate is null to allow timeline to step across midnight boundaries and preserve nocturnal doses
            val baseDate = medicine.startDate ?: LocalDate.of(2020, 1, 1)
            val baseAnchor = LocalDateTime.of(baseDate, startTime)
            val now = LocalDateTime.now()

            var cursor = baseAnchor
            if (cursor.isBefore(effectiveStart.atStartOfDay())) {
                val minsDiff = java.time.Duration.between(cursor, effectiveStart.atStartOfDay()).toMinutes()
                val steps = (minsDiff / intervalMins).coerceAtLeast(0)
                cursor = cursor.plusMinutes(steps * intervalMins)
                while (cursor.isBefore(effectiveStart.atStartOfDay())) {
                    cursor = cursor.plusMinutes(intervalMins)
                }
            } else if (medicine.startDate == null && cursor.isAfter(effectiveStart.atStartOfDay())) {
                // Guard: Step cursor backward in interval multiples when baseAnchor is after effectiveStart to align timeline symmetrically
                val minsDiff = java.time.Duration.between(effectiveStart.atStartOfDay(), cursor).toMinutes()
                val steps = (minsDiff / intervalMins).coerceAtLeast(0)
                cursor = cursor.minusMinutes(steps * intervalMins)
                while (cursor.isAfter(effectiveStart.atStartOfDay())) {
                    cursor = cursor.minusMinutes(intervalMins)
                }
                while (cursor.isBefore(effectiveStart.atStartOfDay())) {
                    cursor = cursor.plusMinutes(intervalMins)
                }
            }

            val endDateTime = effectiveEnd.atTime(LocalTime.MAX)
            while (!cursor.isAfter(endDateTime)) {
                if (medicine.endDate != null && cursor.toLocalDate().isAfter(medicine.endDate)) break
                val itemDate = cursor.toLocalDate()
                val cleanTime = cursor.toLocalTime().withSecond(0).withNano(0)
                val scheduledDateTime = cursor.withSecond(0).withNano(0)

                // Guard: Skip past reminder times on current day to avoid immediate missed status
                if (!(itemDate.isEqual(now.toLocalDate()) && scheduledDateTime.isBefore(now.minusMinutes(15)))) {
                    val entryId = "${medicine.medicineId}_${itemDate}_${cleanTime}".replace(":", "_").replace("-", "_")
                    val entry = ScheduleEntry(
                        entryId = entryId,
                        userId = medicine.userId,
                        medicineId = medicine.medicineId,
                        scheduledDateTime = scheduledDateTime,
                        status = MedicationStatus.PENDING,
                        dosage = medicine.getDosageForDateTime(scheduledDateTime)
                    )
                    entries.add(entry)
                }
                cursor = cursor.plusMinutes(intervalMins)
            }
            return entries
        }

        var currentDate = effectiveStart
        while (currentDate.isBefore(effectiveEnd) || currentDate.isEqual(effectiveEnd)) {
            // Check if medicine should be taken on this day based on frequency
            if (shouldTakeOnDate(medicine, currentDate)) {
                val now = LocalDateTime.now()
                // Guard: Apply alternate weekend times on profile weekend days when configured (#191)
                val dateTimes = medicine.effectiveScheduledTimesForDate(currentDate, weekendDays)
                // Guard: Provide default reminder times matching timesPerDay if scheduledTimes list is empty to prevent generating 0 doses for active medicines; return empty if timesPerDay <= 0 (#BUG-RECURRENCE-ZERO-TIMES)
                val effectiveTimes = if (dateTimes.isNotEmpty()) {
                    dateTimes
                } else if (medicine.timesPerDay <= 0) {
                    emptyList()
                } else {
                    when (medicine.timesPerDay) {
                        1 -> listOf(LocalTime.of(8, 0))
                        2 -> listOf(LocalTime.of(8, 0), LocalTime.of(20, 0))
                        3 -> listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0))
                        4 -> listOf(LocalTime.of(8, 0), LocalTime.of(12, 0), LocalTime.of(16, 0), LocalTime.of(20, 0))
                        else -> {
                            // Guard: Evenly space reminder slots between 08:00 and 22:00 for >4x daily regimens when scheduledTimes is omitted (#BUG-RECURRENCE-5X-FALLBACK)
                            val count = medicine.timesPerDay.coerceIn(1, 12)
                            val intervalMinutes = (14 * 60) / (count - 1).coerceAtLeast(1)
                            (0 until count).map { i ->
                                LocalTime.of(8, 0).plusMinutes((i * intervalMinutes).toLong())
                            }
                        }
                    }
                }

                effectiveTimes.forEach { time ->
                    val cleanTime = time.withSecond(0).withNano(0)
                    val scheduledDateTime = LocalDateTime.of(currentDate, cleanTime)

                    // Guard: Skip past reminder times on current day to avoid immediate missed status
                    if (currentDate.isEqual(now.toLocalDate()) && scheduledDateTime.isBefore(now.minusMinutes(15))) {
                        return@forEach
                    }

                    val entryId = "${medicine.medicineId}_${currentDate}_${cleanTime}".replace(":", "_").replace("-", "_")
                    val entry = ScheduleEntry(
                        entryId = entryId,
                        userId = medicine.userId,
                        medicineId = medicine.medicineId,
                        scheduledDateTime = scheduledDateTime,
                        status = MedicationStatus.PENDING,
                        dosage = medicine.getDosageForDateTime(scheduledDateTime)
                    )
                    entries.add(entry)
                }
            }
            currentDate = currentDate.plusDays(1)
        }

        return entries
    }

    /**
     * Determines if the medicine should be taken on the given date based on its frequency pattern.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    fun shouldTakeOnDate(medicine: Medicine, date: LocalDate): Boolean {
        if (!medicine.phases.isNullOrEmpty()) {
            val activePhase = medicine.resolvePhaseForDate(date) ?: return false
            val phaseSlice = medicine.copy(
                startDate = activePhase.startDate,
                endDate = activePhase.effectiveEndDate(),
                frequency = activePhase.frequency,
                phases = null
            )
            return shouldTakeOnDate(phaseSlice, date)
        }
        // Verify within finite course bounds
        if (medicine.startDate != null && date.isBefore(medicine.startDate)) return false
        if (medicine.endDate != null && date.isAfter(medicine.endDate)) return false

        return when (medicine.frequency.pattern) {
            FrequencyPattern.DAILY -> true
            FrequencyPattern.AS_NEEDED -> false
            FrequencyPattern.CYCLICAL -> {
                // Guard: Take for cycleActiveDays, pause for cycleRestDays, starting from startDate (or 2020-01-01) (#141)
                val activeDays = (medicine.frequency.cycleActiveDays ?: 21).coerceAtLeast(1)
                val restDays = (medicine.frequency.cycleRestDays ?: 7).coerceAtLeast(0)
                val cycleLength = activeDays + restDays
                if (cycleLength <= 0) return true
                val baseDate = medicine.startDate ?: LocalDate.of(2020, 1, 1)
                val daysDiff = ChronoUnit.DAYS.between(baseDate, date)
                val dayInCycle = Math.floorMod(daysDiff, cycleLength.toLong())
                dayInCycle < activeDays
            }
            FrequencyPattern.EVERY_X_HOURS -> true
            FrequencyPattern.EVERY_X_DAYS -> {
                val interval = (medicine.frequency.intervalDays ?: 2).coerceAtLeast(1)
                val baseDate = medicine.startDate ?: LocalDate.of(2020, 1, 1)
                val daysDiff = ChronoUnit.DAYS.between(baseDate, date)
                // Guard: Use Math.floorMod so negative day differences symmetrically follow the interval pattern
                Math.floorMod(daysDiff, interval.toLong()) == 0L
            }
            FrequencyPattern.WEEKLY -> {
                val selectedDays = medicine.frequency.selectedDaysOfWeek
                if (!selectedDays.isNullOrEmpty()) {
                    // Use explicitly selected days (1=Mon ... 7=Sun, ISO standard)
                    date.dayOfWeek.value in selectedDays
                } else {
                    // Fallback: treat daysPerWeek as "first N days of the week"
                    val daysPerWeek = medicine.frequency.daysPerWeek ?: 7
                    date.dayOfWeek.value <= daysPerWeek
                }
            }
            FrequencyPattern.MONTHLY -> {
                val selectedDays = medicine.frequency.selectedDaysOfMonth
                if (!selectedDays.isNullOrEmpty()) {
                    // Use explicitly selected days of month
                    val maxDayInMonth = date.lengthOfMonth()
                    selectedDays.any { targetDay ->
                        val effectiveDay = targetDay.coerceAtMost(maxDayInMonth)
                        date.dayOfMonth == effectiveDay
                    }
                } else {
                    // Fallback: treat daysPerMonth as "first N days of the month"
                    val daysPerMonth = medicine.frequency.daysPerMonth ?: 30
                    date.dayOfMonth <= daysPerMonth
                }
            }
            FrequencyPattern.CUSTOM -> {
                val intervalWks = (medicine.frequency.intervalWeeks ?: 1).coerceAtLeast(1)
                val baseDate = medicine.startDate ?: LocalDate.of(2020, 1, 6) // Jan 6, 2020 was Monday
                val baseMonday = baseDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val dateMonday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val weeksDiff = ChronoUnit.WEEKS.between(baseMonday, dateMonday)
                // Guard: Use Math.floorMod so negative week offsets symmetrically follow the multi-week interval cycle
                val isIntervalWeek = Math.floorMod(weeksDiff, intervalWks.toLong()) == 0L

                val selectedDays = medicine.frequency.selectedDaysOfWeek
                val isDayMatch = if (!selectedDays.isNullOrEmpty()) {
                    date.dayOfWeek.value in selectedDays
                } else {
                    if (medicine.frequency.intervalWeeks != null && medicine.frequency.intervalWeeks > 1) {
                        date.dayOfWeek == baseDate.dayOfWeek
                    } else {
                        true
                    }
                }
                isIntervalWeek && isDayMatch
            }
        }
    }
}
