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
import com.example.dosezy.notifications.AlarmScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Use case coordinating snoozing medicine cohorts or single doses.
 * Encapsulates canceling active alarms, resolving explicit vs preferred snooze durations,
 * and scheduling grouped or individual snooze reminders.
 */
@RequiresApi(Build.VERSION_CODES.O)
class SnoozeCohortUseCase @Inject constructor(
    private val database: DosezyDatabase,
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "SnoozeCohortUseCase"
    }

    // Guard: Execute cohort operations in NonCancellable context so dismissing AlarmActivity or finishing UI callers does not abort subsequent medications in the cohort (#115)
    suspend operator fun invoke(
        entryIds: List<String>,
        explicitSnoozeMinutes: Int? = null,
        fallbackMedicineName: String = "Medicine",
        medicineNames: List<String>? = null,
        user: User? = null
    ) = withContext(NonCancellable) {
        if (entryIds.isEmpty()) return@withContext
        val alarmScheduler = AlarmScheduler(context)

        // Cancel snooze, nagging reminders, and active safeguard alarms upfront to prevent orphaned duplicate PendingIntents after undo/transfer
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        entryIds.forEach { id ->
            alarmScheduler.cancelSnooze(id)
            alarmScheduler.cancelNagging(id)
            // Guard: Cancel active intake safeguard alarm for each entry to prevent orphaned re-alerts during snooze interval (#104)
            alarmScheduler.cancelIntakeSafeguardAlarm(id)
            notificationManager?.cancel(id.hashCode())
        }

        // Guard: Reconcile active ADHD intake countdown notification if snoozed entries match active countdown to prevent dropping remaining pending medications (#BUG-SAFEGUARD-PARTIAL-COHORT)
        try {
            val activeCountdown = com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value
            if (activeCountdown != null && (entryIds.contains(activeCountdown.entryId) || activeCountdown.entryIds.any { entryIds.contains(it) })) {
                com.example.dosezy.notifications.IntakeSafeguardManager.reconcileCountdown(context, entryIds)
            }
        } catch (_: Exception) {}

        // Guard: Allow snoozing both PENDING and overdue MISSED active doses (partitioned by profile) so user snoozes after missedAfterMinutes are not dropped (#BUG-SNOOZE-MISSED-DROP)
        val rawEntries = entryIds.mapNotNull { database.scheduleDao().getScheduleEntryById(it) }
        val pendingEntries = if (rawEntries.isNotEmpty()) {
            rawEntries.filter { entry ->
                val isActionable = entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                    entry.status == com.example.dosezy.data.model.MedicationStatus.MISSED
                if (!isActionable) return@filter false
                val med = database.medicineDao().getMedicineByIdDirect(entry.medicineId)
                med != null && !med.isArchived
            }
        } else {
            emptyList()
        }

        if (rawEntries.isNotEmpty() && pendingEntries.isEmpty()) {
            Log.d(TAG, "All snooze target entries are already resolved or archived; skipping snooze")
            return@withContext
        }

        val entriesByUser = pendingEntries.groupBy { it.userId }

        if (entriesByUser.isNotEmpty()) {
            entriesByUser.forEach { (userId, userEntries) ->
                val entryUser = database.userDao().getUserByIdDirect(userId) ?: user
                val snoozeMins = if (explicitSnoozeMinutes != null && explicitSnoozeMinutes > 0) {
                    explicitSnoozeMinutes
                } else {
                    entryUser?.snoozeDuration ?: 10
                }
                val userEntryIds = userEntries.map { it.entryId }
                val userMedNames = userEntries.mapNotNull { e ->
                    database.medicineDao().getMedicineByIdDirect(e.medicineId)?.medicationName
                }.ifEmpty { listOf(fallbackMedicineName) }

                alarmScheduler.scheduleGroupedSnooze(
                    entryIds = userEntryIds,
                    minutes = snoozeMins,
                    medicineNames = userMedNames,
                    timeFormat = entryUser?.timeFormat,
                    userId = userId
                )
            }
        } else {
            val resolvedUser = user
            val finalSnoozeMinutes = if (explicitSnoozeMinutes != null && explicitSnoozeMinutes > 0) {
                explicitSnoozeMinutes
            } else {
                resolvedUser?.snoozeDuration ?: 10
            }
            val names = if (!medicineNames.isNullOrEmpty()) {
                medicineNames
            } else {
                listOf(fallbackMedicineName)
            }
            alarmScheduler.scheduleGroupedSnooze(
                entryIds = entryIds,
                minutes = finalSnoozeMinutes,
                medicineNames = names,
                timeFormat = resolvedUser?.timeFormat,
                userId = resolvedUser?.userId
            )
        }
        // Guard: Refresh app widgets synchronously within suspending call so goAsync() receivers flush updates before process sleep
        try {
            com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
        } catch (_: Exception) {}
        Log.d(TAG, "Scheduled snooze for ${entryIds.size} medicines (explicit: $explicitSnoozeMinutes)")
    }
}
