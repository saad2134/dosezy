/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.domain.usecases

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.notifications.AlarmScheduler
import com.example.dosezy.utils.TimeCalculationUtils
import com.example.dosezy.widget.DosezyAppWidgetProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * Use case coordinating marking medicine cohorts or single doses as taken.
 * Encapsulates timing calculations, status evaluation (on-time vs late), alarm disarming,
 * inventory deduction, and app widget synchronization.
 */
@RequiresApi(Build.VERSION_CODES.O)
class TakeCohortUseCase @Inject constructor(
    private val database: DosezyDatabase,
    private val scheduleRepository: ScheduleRepository,
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "TakeCohortUseCase"
    }

    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    // Guard: Execute cohort operations in NonCancellable context so dismissing AlarmActivity or finishing UI callers does not abort subsequent medications in the cohort (#115)
    suspend operator fun invoke(
        entryIds: List<String>,
        customTakenAt: LocalDateTime = LocalDateTime.now(),
        notes: String? = null,
        user: User? = null
    ) = withContext(NonCancellable + ioDispatcher) {
        if (entryIds.isEmpty()) return@withContext
        val alarmScheduler = AlarmScheduler(context)
        val nowStr = customTakenAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

        // Guard: Cancel alarms upfront; defer notification cancellation to syncSlotNotificationAndAlarms so partial cohort takes update in place without dropping remaining siblings
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        entryIds.forEach { id ->
            alarmScheduler.cancelNagging(id)
            alarmScheduler.cancelSnooze(id)
            // Guard: Cancel active intake safeguard alarm for each entry to prevent orphaned re-alerts after taking dose (#104)
            alarmScheduler.cancelIntakeSafeguardAlarm(id)
        }

        // Guard: Reconcile active ADHD intake countdown notification if confirmed entries match active countdown to prevent dropping remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
        try {
            val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
            if (activeCountdown != null && (entryIds.contains(activeCountdown.entryId) || activeCountdown.entryIds.any { entryIds.contains(it) })) {
                com.example.dosezy.notifications.IntakeSafeguardManager.reconcileCountdown(context, entryIds)
            }
        } catch (_: Exception) {}

        entryIds.forEach { id ->
            val entry = database.scheduleDao().getScheduleEntryById(id)
            // Guard: Resolve user strictly from entry first to prevent multi-profile late threshold contamination (#BUG-MULTIUSER-COHORT)
            val entryUser = entry?.let { database.userDao().getUserByIdDirect(it.userId) } ?: user
            val lateAfter = entryUser?.lateAfterMinutes ?: 180
            val status = if (entry != null && TimeCalculationUtils.isTakenLate(entry.scheduledDateTime, customTakenAt, lateAfter)) {
                "TAKEN_LATE"
            } else {
                "TAKEN_ON_TIME"
            }
            Log.d(TAG, "Recording dose taken ($status) for entry: $id")
            // Guard: Pass context with syncSlotNotification = false so stock deduction triggers refill alert while intermediate slot synchronization is deferred
            scheduleRepository.recordDoseTaken(id, status, nowStr, context, notes, syncSlotNotification = false)
        }
        // Guard: Stop active alarm audio and AlarmActivity only if the foreground alarm owns one of these entry IDs
        com.example.dosezy.notifications.AlarmActivity.stopActiveAlarmIfMatches(entryIds)

        // Guard: Coordinate slot notification sync and widget updates across each distinct user and time slot (#BUG-MULTI-SLOT-COHORT, #BUG-MULTIUSER-COHORT)
        val entries = entryIds.mapNotNull { database.scheduleDao().getScheduleEntryById(it) }
        val distinctSlots = entries.distinctBy { Pair(it.userId, it.scheduledDateTime.withSecond(0).withNano(0)) }
        if (distinctSlots.isNotEmpty()) {
            distinctSlots.forEach { slotEntry ->
                scheduleRepository.syncSlotNotificationAndAlarms(slotEntry.entryId, slotEntry, context)
            }
        } else {
            val anchorEntry = entryIds.firstOrNull()?.let { database.scheduleDao().getScheduleEntryById(it) }
            if (anchorEntry != null) {
                // Guard: Fallback to anchor entry slot sync when distinctSlots is empty to disarm slot alarms and cancel notification shade entries (#BUG-COHORT-SLOT-FALLBACK)
                scheduleRepository.syncSlotNotificationAndAlarms(anchorEntry.entryId, anchorEntry, context)
            } else {
                try {
                    DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
                } catch (_: Exception) {}
            }
        }
        // Guard: Cancel only missing/unresolvable IDs AFTER slot sync so partial cohort takes never wipe sibling notifications prematurely (#BUG-PARTIAL-COHORT-NOTIF)
        val foundIds = entries.map { it.entryId }.toSet()
        entryIds.filterNot { it in foundIds }.forEach { missingId ->
            notificationManager?.cancel(missingId.hashCode())
        }
    }
}
