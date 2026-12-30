/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain.usecases

import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.domain.ScheduleRecurrenceEngine
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Use case coordinating schedule generation and auto-extension for medicines.
 * Delegates recurrence calculation to ScheduleRecurrenceEngine and persists generated entries.
 */
@RequiresApi(Build.VERSION_CODES.O)
class GenerateSchedulesUseCase @Inject constructor(
    private val database: DosezyDatabase
) {
    companion object {
        private const val TAG = "GenerateSchedulesUseCase"
    }

    suspend fun autoExtendSchedules(userId: String, context: android.content.Context? = null) {
        try {
            // Guard: Use getActiveMedicinesByUserDirect to avoid Flow InvalidationTracker observer overhead in autoExtendSchedules
            val user = database.userDao().getUserByIdDirect(userId)
            val userLocale = user?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, context) }
                ?: java.util.Locale.getDefault()
            val weekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(user?.weekendDays, userLocale)
            val medicines = database.medicineDao().getActiveMedicinesByUserDirect(userId)
            medicines.forEach { medicine ->
                // Guard: Skip expired finite medications whose endDate is in the past to prevent redundant SQLite queries and recalculations
                if (medicine.endDate != null && medicine.endDate.isBefore(LocalDate.now())) {
                    return@forEach
                }

                if (!medicine.isArchived) {
                    val scheduleEntries = database.scheduleDao().getScheduleEntriesByMedicine(medicine.medicineId)
                    val latestEntry = scheduleEntries.maxByOrNull { it.scheduledDateTime }

                    // Guard: Resolve effective trailing phase slice for multi-phase rolling extension so root phase settings never override trailing phases
                    val today = LocalDate.now()
                    val latestPhaseSlice = if (!medicine.phases.isNullOrEmpty()) {
                        val refDate = latestEntry?.scheduledDateTime?.toLocalDate() ?: today
                        ScheduleRecurrenceEngine.resolvePhaseSliceForDate(medicine, refDate)
                            ?: medicine.phases.lastOrNull()?.let { p ->
                                medicine.copy(
                                    startDate = p.startDate,
                                    endDate = p.effectiveEndDate(),
                                    durationDays = p.durationDays,
                                    frequency = p.frequency,
                                    scheduledTimes = p.scheduledTimes,
                                    weekendScheduledTimes = p.weekendScheduledTimes,
                                    timesPerDay = p.timesPerDay,
                                    dosage = p.dosage,
                                    customDosages = p.customDosages,
                                    phases = null
                                )
                            }
                    } else {
                        medicine
                    }
                    val activeEndDate = latestPhaseSlice?.endDate ?: medicine.endDate
                    val isTrailingRolling = latestPhaseSlice?.frequency?.isRollingInterval == true

                    // Guard: Skip if schedule reached finite endDate, unless rolling regimen still has remaining doses on endDate
                    val hasMoreRollingOnEndDate = isTrailingRolling && latestEntry != null && activeEndDate != null &&
                        (ScheduleRecurrenceEngine.getRollingIntervalMinutes(latestPhaseSlice!!)?.let { mins ->
                            mins > 0 && !latestEntry.scheduledDateTime.plusMinutes(mins).toLocalDate().isAfter(activeEndDate)
                        } == true)
                    if (medicine.endDate != null && latestEntry != null && !latestEntry.scheduledDateTime.toLocalDate().isBefore(medicine.endDate) && !hasMoreRollingOnEndDate) {
                        return@forEach
                    }

                    if (latestEntry == null || latestEntry.scheduledDateTime.isBefore(LocalDateTime.now().plusDays(15))) {
                        val latestDate = latestEntry?.scheduledDateTime?.toLocalDate()
                        // Guard: Anchor to latestDate rather than plusDays(1) and filter by latestEntry.scheduledDateTime to prevent dropping evening or nocturnal doses
                        val startGenerateFrom = if (latestDate == null || latestDate.isBefore(today)) today else latestDate
                        // Guard: For rolling interval regimens, extend active rolling phase slice or fallback to full schedule generator (#119)
                        val newEntries = if (isTrailingRolling && latestEntry != null && latestPhaseSlice != null) {
                            val intervalMinutes = ScheduleRecurrenceEngine.getRollingIntervalMinutes(latestPhaseSlice)
                            if (intervalMinutes != null && intervalMinutes > 0) {
                                // Guard: Advance rolling anchor to present window so stale historical latestEntry does not generate 30 days of past missed doses or skip future alarms
                                var anchor = latestEntry.scheduledDateTime.plusMinutes(intervalMinutes)
                                val nowCutoff = LocalDateTime.now().minusMinutes(15)
                                if (anchor.isBefore(nowCutoff)) {
                                    val diffMinutes = java.time.Duration.between(anchor, nowCutoff).toMinutes()
                                    val steps = (diffMinutes / intervalMinutes) + 1
                                    anchor = anchor.plusMinutes(steps * intervalMinutes)
                                }
                                val rollingChunk = ScheduleRecurrenceEngine.generateRollingScheduleEntries(
                                    medicine = latestPhaseSlice,
                                    anchorDateTime = anchor,
                                    daysCount = 30
                                )
                                // Guard: Append any subsequent multi-phase segments starting from maxOf(today, phaseEnd + 1) so >30-day washout gaps never stall Phase 2+ extension
                                if (!medicine.phases.isNullOrEmpty() && latestPhaseSlice.endDate != null) {
                                    val nextPhaseHorizonStart = maxOf(today, latestPhaseSlice.endDate.plusDays(1))
                                    (rollingChunk + ScheduleRecurrenceEngine.generateScheduleEntries(medicine, nextPhaseHorizonStart, 30, weekendDays))
                                        .distinctBy { it.entryId }
                                } else {
                                    rollingChunk
                                }
                            } else {
                                ScheduleRecurrenceEngine.generateScheduleEntries(medicine, startGenerateFrom, 30, weekendDays)
                            }
                        } else {
                            ScheduleRecurrenceEngine.generateScheduleEntries(medicine, startGenerateFrom, 30, weekendDays)
                        }.filter { latestEntry == null || it.scheduledDateTime.isAfter(latestEntry.scheduledDateTime) }
                        if (newEntries.isNotEmpty()) {
                            database.scheduleDao().insertScheduleEntries(newEntries)
                            Log.d(TAG, "Auto-extended schedule for medicine: ${medicine.medicationName} by 30 days starting from $startGenerateFrom")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error auto-extending schedules for user: $userId", e)
        }
    }

    suspend fun generateInitialSchedules(
        medicine: Medicine,
        daysCount: Int = 30,
        context: android.content.Context? = null
    ): List<ScheduleEntry> {
        val today = LocalDate.now()
        val user = database.userDao().getUserByIdDirect(medicine.userId)
        val userLocale = user?.let { com.example.dosezy.utils.LocaleHelper.getLocale(it.language, context) }
            ?: java.util.Locale.getDefault()
        val weekendDays = com.example.dosezy.utils.TimeFormatUtils.resolveWeekendDayOfWeeks(user?.weekendDays, userLocale)
        // Guard: Anchor initial schedule generation to today if startDate is backdated to prevent generating stale historical PENDING entries
        val start = if (medicine.startDate != null && medicine.startDate.isBefore(today)) today else (medicine.startDate ?: today)
        val entries = ScheduleRecurrenceEngine.generateScheduleEntries(medicine, start, daysCount, weekendDays)
        if (entries.isNotEmpty()) {
            database.scheduleDao().insertScheduleEntries(entries)
        }
        return entries
    }
}
