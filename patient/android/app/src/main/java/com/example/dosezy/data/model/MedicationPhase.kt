/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data.model

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

/**
 * Represents one chronological phase of a multi-phase medication regimen (#132),
 * such as step-up titration or steroid tapering schedules sharing a single unified inventory.
 */
@Immutable
data class MedicationPhase(
    val phaseId: String = UUID.randomUUID().toString(),
    val phaseNumber: Int = 1,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
    val durationDays: Int? = null,
    val frequency: Frequency = Frequency(FrequencyPattern.DAILY),
    val scheduledTimes: List<LocalTime> = listOf(LocalTime.of(8, 0)),
    val timesPerDay: Int = scheduledTimes.size,
    val dosage: Double = 1.0,
    val customDosages: Map<String, Double>? = null,
    // Guard: Optional alternate reminder times used on weekend days resolved from User.weekendDays (#191)
    val weekendScheduledTimes: List<LocalTime>? = null
) {

    fun effectiveEndDate(): LocalDate? {
        return endDate ?: durationDays?.takeIf { it > 0 }?.let { startDate.plusDays((it - 1).toLong()) }
    }

    fun coversDate(date: LocalDate): Boolean {
        val resolvedEnd = effectiveEndDate()
        return !date.isBefore(startDate) && (resolvedEnd == null || !date.isAfter(resolvedEnd))
    }

    fun hasDayOfWeekDosages(): Boolean {
        return customDosages?.keys?.any { it.startsWith(Medicine.DOW_KEY_PREFIX) } == true
    }

    fun getDosageForTime(time: LocalTime?): Double {
        return resolveTimeDosageFromCustomMap(dosage, customDosages, time)
    }

    fun getDosageForDateTime(dateTime: LocalDateTime?): Double {
        return resolveDateTimeDosageFromCustomMap(dosage, customDosages, dateTime)
    }

    fun effectiveScheduledTimesForDate(
        date: LocalDate,
        weekendDays: Set<java.time.DayOfWeek> = com.example.dosezy.utils.TimeFormatUtils.DEFAULT_WEEKEND_DAYS
    ): List<LocalTime> {
        return if (
            frequency.pattern != FrequencyPattern.AS_NEEDED &&
            frequency.pattern != FrequencyPattern.EVERY_X_HOURS &&
            date.dayOfWeek in weekendDays &&
            !weekendScheduledTimes.isNullOrEmpty()
        ) {
            weekendScheduledTimes
        } else {
            scheduledTimes
        }
    }
}

internal fun resolveTimeDosageFromCustomMap(
    baseDosage: Double,
    customDosages: Map<String, Double>?,
    time: LocalTime?
): Double {
    if (time == null || customDosages.isNullOrEmpty()) return baseDosage
    val key = String.format(java.util.Locale.US, "%02d:%02d", time.hour, time.minute)
    val directMatch = customDosages[key]
    if (directMatch != null) return directMatch

    // Guard: Support unpadded single-digit hours ("H:mm", e.g. "8:00") to prevent falling back to base dosage on legacy or imported keys
    val unpaddedKey = String.format(java.util.Locale.US, "%d:%02d", time.hour, time.minute)
    val unpaddedMatch = customDosages[unpaddedKey]
    if (unpaddedMatch != null) return unpaddedMatch

    // Backward-compatibility fallback if medicine was saved previously with localized Arabic-Indic numerals
    val normalizedMap = customDosages.entries.associate { (k, v) ->
        k.normalizeArabicDigits() to v
    }
    return normalizedMap[key] ?: normalizedMap[unpaddedKey] ?: baseDosage
}

internal fun resolveDateTimeDosageFromCustomMap(
    baseDosage: Double,
    customDosages: Map<String, Double>?,
    dateTime: LocalDateTime?
): Double {
    if (dateTime == null || customDosages.isNullOrEmpty()) return baseDosage
    val time = dateTime.toLocalTime()
    val dow = dateTime.dayOfWeek.value
    customDosages[Medicine.dayOfWeekTimeKey(dow, time)]?.let { return it }
    customDosages[Medicine.dayOfWeekKey(dow)]?.let { return it }
    return resolveTimeDosageFromCustomMap(baseDosage, customDosages, time)
}

/**
 * Checks whether two inclusive calendar date ranges (`startA`..`endA` and `startB`..`endB`) overlap.
 * A null endDate indicates an ongoing/open-ended phase.
 */
fun doPhaseDateRangesOverlap(
    startA: LocalDate,
    endA: LocalDate?,
    startB: LocalDate,
    endB: LocalDate?
): Boolean {
    val resolvedEndA = endA ?: LocalDate.MAX
    val resolvedEndB = endB ?: LocalDate.MAX
    return !startA.isAfter(resolvedEndB) && !startB.isAfter(resolvedEndA)
}

/**
 * Finds the first pair of overlapping phase indices (i < j), or null if all phases are disjoint.
 */
fun findFirstPhaseOverlapPair(phases: List<MedicationPhase>): Pair<Int, Int>? {
    for (i in phases.indices) {
        val endA = phases[i].effectiveEndDate()
        for (j in i + 1 until phases.size) {
            val endB = phases[j].effectiveEndDate()
            if (doPhaseDateRangesOverlap(phases[i].startDate, endA, phases[j].startDate, endB)) {
                return Pair(i, j)
            }
        }
    }
    return null
}

/**
 * Returns the set of all phase indices participating in at least one schedule overlap conflict.
 */
fun findOverlappingPhaseIndices(phases: List<MedicationPhase>): Set<Int> {
    val conflicting = mutableSetOf<Int>()
    for (i in phases.indices) {
        val endA = phases[i].effectiveEndDate()
        for (j in i + 1 until phases.size) {
            val endB = phases[j].effectiveEndDate()
            if (doPhaseDateRangesOverlap(phases[i].startDate, endA, phases[j].startDate, endB)) {
                conflicting.add(i)
                conflicting.add(j)
            }
        }
    }
    return conflicting
}
