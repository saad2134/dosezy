// AlarmScheduler.kt
package com.example.dosezy.notifications

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.dosezy.MainActivity
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.TimeFormat
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

class AlarmScheduler(private val context: Context) {

    companion object {
        private const val TAG = "AlarmScheduler"
        const val PREFS_COORDINATION = "dosezy_alarm_coordination"
    }

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    // Guard: Route alarm clock click to home daily checklist with target slot extras to prevent opening wrong tab (#137)
    internal fun createAlarmClockShowIntent(
        requestCode: Int,
        targetUserId: String? = null,
        targetEntryId: String? = null,
        targetTime: String? = null
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            targetUserId?.let { putExtra("switch_to_user_id", it) }
            putExtra("fragment", "home")
            targetEntryId?.let { putExtra("target_entry_id", it) }
            targetTime?.let { putExtra("target_time", it) }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun resolveUserId(entryId: String): String? {
        return try {
            val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                withTimeoutOrNull(300L) {
                    db.scheduleDao().getScheduleEntryById(entryId)?.userId
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveUserLanguage(userId: String?): com.example.dosezy.data.model.Language {
        if (userId == null) return com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        return try {
            val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                withTimeoutOrNull(300L) {
                    db.userDao().getUserByIdDirect(userId)?.language
                }
            } ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        } catch (_: Exception) {
            com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        }
    }

    // Guard: Resolve whether scheduled cohort requires alarm clock mode or notification mode (#111)
    private fun resolveIsAlarm(entries: List<ScheduleEntry>): Boolean {
        if (entries.isEmpty()) return true
        return try {
            val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                withTimeoutOrNull(300L) {
                    val primaryUserId = entries.first().userId
                    val user = db.userDao().getUserByIdDirect(primaryUserId)
                    val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                    entries.any { entry ->
                        val med = db.medicineDao().getMedicineByIdDirect(entry.medicineId)
                        val effectiveType = med?.reminderType ?: defaultReminderType
                        effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                    }
                }
            } ?: true
        } catch (_: Exception) {
            true
        }
    }

    private fun resolveIsAlarmForEntryIds(entryIds: List<String>, userId: String?): Boolean {
        if (entryIds.isEmpty()) return true
        return try {
            val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
            runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                withTimeoutOrNull(300L) {
                    val user = if (userId != null) db.userDao().getUserByIdDirect(userId) else null
                    val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                    entryIds.any { entryId ->
                        val entry = db.scheduleDao().getScheduleEntryById(entryId)
                        val med = if (entry != null) db.medicineDao().getMedicineByIdDirect(entry.medicineId) else null
                        val effectiveType = med?.reminderType ?: defaultReminderType
                        effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                    }
                }
            } ?: true
        } catch (_: Exception) {
            true
        }
    }

    @SuppressLint("ScheduleExactAlarm")
    fun scheduleMedicineAlarm(entry: ScheduleEntry, medicineName: String, timeFormat: TimeFormat? = null) {
        scheduleGroupedMedicineAlarm(
            scheduledDateTime = entry.scheduledDateTime,
            entries = listOf(entry),
            medicineNames = listOf(medicineName),
            timeFormat = timeFormat
        )
    }

    @SuppressLint("ScheduleExactAlarm")
    fun scheduleGroupedMedicineAlarm(
        scheduledDateTime: LocalDateTime,
        entries: List<ScheduleEntry>,
        medicineNames: List<String>,
        timeFormat: TimeFormat? = null,
        userLanguage: com.example.dosezy.data.model.Language? = null,
        isAlarmOverride: Boolean? = null
    ) {
        if (entries.isEmpty() || medicineNames.isEmpty()) return

        val entryIds = ArrayList(entries.map { it.entryId })
        val medNames = ArrayList(medicineNames)
        val cleanDateTime = scheduledDateTime.withSecond(0).withNano(0)

        // Guard: Format scheduled time respecting 24h vs 12h vs OS System user preference and active profile locale instead of hardcoded 12h pattern
        val is24 = com.example.dosezy.utils.TimeFormatUtils.is24Hour(timeFormat, context)
        val pattern = if (is24) "HH:mm" else "h:mm a"
        val primaryUserId = entries.firstOrNull()?.userId
        // Guard: Use preloaded userLanguage when available to eliminate blocking DB queries inside BroadcastReceiver goAsync windows
        val targetLang = userLanguage ?: resolveUserLanguage(primaryUserId)
        val locale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLang, context)
        val timeFormatted = cleanDateTime.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale))
        val slotKey = "${entries.first().userId}_${cleanDateTime}"

        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entryIds.first())
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, entryIds)
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, medNames.joinToString(", "))
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, medNames)
            putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, timeFormatted)
            // Guard: Propagate EXTRA_USER_ID in grouped alarms so receiver fallback resolves target profile rather than active profile
            if (!primaryUserId.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, primaryUserId)
            }
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerTime = cleanDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        if (triggerTime <= now) {
            Log.d(TAG, "Skipping past alarm trigger for $cleanDateTime (triggerTime=$triggerTime, now=$now)")
            return
        }

        // Guard: Use preloaded isAlarmOverride when provided to eliminate blocking DB lookups during batch rescheduling
        val isAlarm = isAlarmOverride ?: resolveIsAlarm(entries)

        // Guard: Defend AlarmManager scheduling against SecurityException (revoked exact alarm permission) or 500-alarm IllegalStateException UID limit (#9)
        try {
            if (isAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canScheduleExact()) {
                val primaryEntry = entries.firstOrNull()
                val showIntent = createAlarmClockShowIntent(
                    requestCode = slotKey.hashCode() + 500,
                    targetUserId = primaryEntry?.userId,
                    targetEntryId = primaryEntry?.entryId,
                    targetTime = cleanDateTime.toLocalTime().toString()
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerTime, showIntent),
                    pendingIntent
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canScheduleExact()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
            Log.d(TAG, "Scheduled grouped alarm for ${medNames.size} medicines at $scheduledDateTime (slotKey=$slotKey)")
        } catch (secEx: SecurityException) {
            Log.w(TAG, "Exact alarm permission revoked for slotKey=$slotKey; falling back to inexact wakeup", secEx)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.set(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            } catch (fallbackEx: Exception) {
                Log.e(TAG, "Fallback inexact alarm scheduling failed for slotKey=$slotKey", fallbackEx)
            }
        } catch (e: IllegalStateException) {
            Log.e(TAG, "AlarmManager per-UID alarm cap reached for slotKey=$slotKey", e)
        }
    }

    /**
     * Clears persisted snooze coordination metadata once a snooze alarm has actually been delivered
     * so dismissed or ignored snoozes never resurrect on midnight date change or reboot (#1).
     */
    fun clearDeliveredSnoozeGroup(entryIds: List<String>) {
        if (entryIds.isEmpty()) return
        try {
            val prefs = context.getSharedPreferences(PREFS_COORDINATION, Context.MODE_PRIVATE)
            val primaryIds = mutableSetOf<String>()
            entryIds.forEach { id ->
                prefs.getString("snooze_member_$id", null)?.let { primaryIds.add(it) }
                if (prefs.contains("snooze_group_ids_$id")) {
                    primaryIds.add(id)
                }
            }
            if (primaryIds.isEmpty()) return
            val editor = prefs.edit()
            primaryIds.forEach { primaryId ->
                val rawGroupIds = (prefs.getString("snooze_group_ids_$primaryId", "") ?: "")
                    .split(",")
                    .filter { it.isNotBlank() }
                (rawGroupIds + entryIds + primaryId).distinct().forEach { id ->
                    editor.remove("snooze_member_$id")
                }
                editor.remove("snooze_group_ids_$primaryId")
                    .remove("snooze_group_names_$primaryId")
                    .remove("snooze_group_trigger_$primaryId")
                    .remove("snooze_group_user_$primaryId")
            }
            editor.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error clearing delivered snooze group coordination", e)
        }
    }

    @SuppressLint("ScheduleExactAlarm")
    fun scheduleSnooze(entryId: String, minutes: Int, medicineName: String, timeFormat: TimeFormat? = null, userId: String? = null) {
        scheduleGroupedSnooze(listOf(entryId), minutes, listOf(medicineName), timeFormat = timeFormat, userId = userId)
    }

    @SuppressLint("ScheduleExactAlarm")
    fun scheduleGroupedSnooze(
        entryIds: List<String>,
        minutes: Int,
        medicineNames: List<String>,
        explicitTriggerTime: Long? = null,
        timeFormat: TimeFormat? = null,
        userId: String? = null
    ) {
        if (entryIds.isEmpty()) return
        val primaryId = entryIds.first()
        val medNameSummary = if (medicineNames.isNotEmpty()) medicineNames.distinct().joinToString(", ") else "Medicine"

        // Guard: Support explicitTriggerTime so transferred group alarms preserve exact original target timestamp
        val triggerTime = explicitTriggerTime ?: (System.currentTimeMillis() + (minutes * 60 * 1000))
        // Guard: Format snooze time respecting 24h vs 12h vs OS System user preference and active profile locale instead of hardcoded 12h pattern
        val is24 = com.example.dosezy.utils.TimeFormatUtils.is24Hour(timeFormat, context)
        val pattern = if (is24) "HH:mm" else "h:mm a"
        // Guard: Resolve profile language when userId or entryId is available so snooze time formatting matches profile locale (#BUG-SNOOZE-TIME-LOCALE)
        val targetUserId = userId ?: resolveUserId(primaryId)
        val targetLang = resolveUserLanguage(targetUserId)
        val locale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLang, context)
        val snoozeTimeFormatted = java.text.SimpleDateFormat(pattern, locale).format(java.util.Date(triggerTime))

        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, primaryId)
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, ArrayList(entryIds))
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, medNameSummary)
            putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, ArrayList(medicineNames))
            // Guard: Pass formatted snooze time to avoid blank time extra and double reminder title in AlarmActivity
            putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, snoozeTimeFormatted)
            putExtra(MedicineAlarmReceiver.EXTRA_IS_SNOOZE_ALARM, true)
            // Guard: Propagate EXTRA_USER_ID in grouped snooze alarms for profile attribution during receiver fallback
            if (!targetUserId.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, targetUserId)
            }
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            primaryId.hashCode() + 1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Guard: Persist grouped snooze mapping in preferences to prevent dropping cohort alarms when primary entry is marked taken
        try {
            val prefs = context.getSharedPreferences(PREFS_COORDINATION, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            editor.putString("snooze_group_ids_$primaryId", entryIds.joinToString(","))
            editor.putString("snooze_group_names_$primaryId", medicineNames.joinToString("|||"))
            editor.putLong("snooze_group_trigger_$primaryId", triggerTime)
            // Guard: Persist target user ID so transfer or partial snooze cancellation maintains profile attribution
            if (!targetUserId.isNullOrBlank()) {
                editor.putString("snooze_group_user_$primaryId", targetUserId)
            }
            entryIds.forEach { id ->
                editor.putString("snooze_member_$id", primaryId)
            }
            editor.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error saving snooze group coordination", e)
        }

        val isAlarm = resolveIsAlarmForEntryIds(entryIds, targetUserId)

        // Guard: Defend AlarmManager scheduling against SecurityException or 500-alarm IllegalStateException UID limit
        try {
            if (isAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canScheduleExact()) {
                val showIntent = createAlarmClockShowIntent(
                    requestCode = primaryId.hashCode() + 1500,
                    targetUserId = targetUserId,
                    targetEntryId = primaryId
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerTime, showIntent),
                    pendingIntent
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canScheduleExact()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTime,
                        pendingIntent
                    )
                }
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
            Log.d(TAG, "Scheduled grouped snooze for ${entryIds.size} entries in $minutes minutes (primaryId=$primaryId)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule grouped snooze alarm", e)
        }
    }

    fun cancelAlarm(
        entryId: String,
        userId: String? = null,
        scheduledDateTime: LocalDateTime? = null,
        rearmSiblings: Boolean = true
    ) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java)
        // Guard: Use FLAG_NO_CREATE so cancelling a legacy entry alarm never allocates a throwaway PendingIntent
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        Log.d(TAG, "Cancelled alarm for entry: $entryId")

        // Guard: Bypass sequential blocking DB queries when bulk rescheduling cancels all entries before batch recreation (#BUG-CANCEL-REARM-BYPASS)
        if (!rearmSiblings) return

        var resolvedUserId = userId
        var resolvedDateTime = scheduledDateTime

        // Guard: Fast-path parse dateTime from entryId to avoid blocking database queries whenever possible
        if (resolvedDateTime == null) {
            resolvedDateTime = com.example.dosezy.data.repository.ScheduleRepository.parseDateTimeFromEntryId(entryId)
        }

        // Guard: Resolve userId and scheduledDateTime from database on Dispatchers.IO only if omitted (#6)
        if (resolvedUserId == null || resolvedDateTime == null) {
            try {
                val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
                val entry = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(500L) {
                        db.scheduleDao().getScheduleEntryById(entryId)
                    }
                }
                if (entry != null) {
                    if (resolvedUserId == null) resolvedUserId = entry.userId
                    if (resolvedDateTime == null) resolvedDateTime = entry.scheduledDateTime
                }
            } catch (_: Exception) {}
        }

        // Guard: When entry row was already deleted before cancelAlarm(entryId) ran, scan user profiles so grouped slot AlarmClock does not stay orphaned (#18)
        val candidateUserIds: List<String> = when {
            resolvedUserId != null -> listOf(resolvedUserId)
            resolvedDateTime != null -> try {
                val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(500L) {
                        db.userDao().getAllUsersDirect().map { it.userId }
                    }
                }.orEmpty()
            } catch (_: Exception) { emptyList() }
            else -> emptyList()
        }

        if (candidateUserIds.isNotEmpty() && resolvedDateTime != null) {
            val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
            val cleanDt = resolvedDateTime.withSecond(0).withNano(0)
            val slotMillis = cleanDt.atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            candidateUserIds.forEach { targetUserId ->
                var rearmedSibling = false
                // Guard: Re-arm slot alarm if sibling pending medications share time slot; unconditionally cancelling drops sibling alarms (#BUG-SLOT-CANCEL-SIBLING)
                try {
                    val remaining = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                        kotlinx.coroutines.withTimeoutOrNull(500L) {
                            db.scheduleDao().getScheduleForDateRangeDirect(targetUserId, slotMillis, slotMillis + 59999L)
                        }
                    // Guard: Exclude PRN_ entries and archived sibling medicines when re-arming a slot alarm (#BUG-CANCEL-REARM-ARCHIVED)
                    }?.filter { it.entryId != entryId && it.status == com.example.dosezy.data.model.MedicationStatus.PENDING && !it.entryId.startsWith("PRN_") } ?: emptyList()

                    if (remaining.isNotEmpty()) {
                        val siblingInfo = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                            kotlinx.coroutines.withTimeoutOrNull(500L) {
                                val activeEntries = mutableListOf<ScheduleEntry>()
                                val activeNames = mutableListOf<String>()
                                remaining.forEach { rem ->
                                    val m = db.medicineDao().getMedicineByIdDirect(rem.medicineId)
                                    if (m != null && !m.isArchived) {
                                        activeEntries.add(rem)
                                        activeNames.add(m.medicationName)
                                    }
                                }
                                val user = db.userDao().getUserByIdDirect(targetUserId)
                                Triple(activeEntries, activeNames, user)
                            }
                        }
                        // Guard: Core library desugaring supports java.time on API 24+; never gate sibling re-arming on API 26+
                        if (siblingInfo != null && siblingInfo.first.isNotEmpty()) {
                            scheduleGroupedMedicineAlarm(
                                scheduledDateTime = cleanDt,
                                entries = siblingInfo.first,
                                medicineNames = siblingInfo.second,
                                timeFormat = siblingInfo.third?.timeFormat,
                                userLanguage = siblingInfo.third?.language
                            )
                            rearmedSibling = true
                        }
                    }
                } catch (_: Exception) {}

                if (!rearmedSibling) {
                    cancelSlotAlarm(targetUserId, resolvedDateTime)
                }
            }
        }
    }

    fun cancelAlarm(entry: ScheduleEntry, rearmSiblings: Boolean = true) {
        cancelAlarm(entry.entryId, entry.userId, entry.scheduledDateTime, rearmSiblings)
    }

    fun cancelSlotAlarm(userId: String, scheduledDateTime: LocalDateTime) {
        val slotKey = "${userId}_${scheduledDateTime.withSecond(0).withNano(0)}"
        val intent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        val showIntent = PendingIntent.getActivity(
            context,
            slotKey.hashCode() + 500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent.cancel()

        Log.d(TAG, "Cancelled grouped slot alarm: $slotKey")
    }

    fun cancelSnooze(entryId: String) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Guard: Cancel and release both pendingIntent and showIntent tokens to prevent system PendingIntent token leaks
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        val showIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode() + 1500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent.cancel()

        // Guard: Coordinate grouped snooze so taking the primary dose transfers remaining untaken doses rather than dropping them
        try {
            val prefs = context.getSharedPreferences(PREFS_COORDINATION, Context.MODE_PRIVATE)
            val primaryId = prefs.getString("snooze_member_$entryId", null)
            if (primaryId != null) {
                val idsStr = prefs.getString("snooze_group_ids_$primaryId", "") ?: ""
                val namesStr = prefs.getString("snooze_group_names_$primaryId", "") ?: ""
                val triggerTime = prefs.getLong("snooze_group_trigger_$primaryId", 0L)

                val currentIds = idsStr.split(",").filter { it.isNotBlank() }.toMutableList()
                val currentNames = namesStr.split("|||").filter { it.isNotBlank() }.toMutableList()

                val idx = currentIds.indexOf(entryId)
                if (idx >= 0) {
                    currentIds.removeAt(idx)
                    // Guard: Only remove paired name when names are aligned 1:1 with IDs so distinct legacy lists never lose remaining names
                    if (idx < currentNames.size && currentNames.size >= currentIds.size + 1) {
                        currentNames.removeAt(idx)
                    }
                }
                // Guard: Atomic batch editor transaction for snooze coordination cleanup to prevent race conditions during concurrent reads
                val editor = prefs.edit()
                editor.remove("snooze_member_$entryId")

                if (currentIds.isEmpty()) {
                    editor.remove("snooze_group_ids_$primaryId")
                        .remove("snooze_group_names_$primaryId")
                        .remove("snooze_group_trigger_$primaryId")
                        .remove("snooze_group_user_$primaryId")
                    editor.apply()
                    if (primaryId != entryId) {
                        val pIntent = PendingIntent.getBroadcast(
                            context,
                            primaryId.hashCode() + 1000,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        alarmManager.cancel(pIntent)
                        pIntent.cancel()
                        val sIntent = PendingIntent.getActivity(
                            context,
                            primaryId.hashCode() + 1500,
                            Intent(context, MainActivity::class.java),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        sIntent.cancel()
                    }
                } else {
                    // Guard: Resolve user profile's explicit timeFormat and language to prevent format and locale flipping during snooze group transfers (#BUG-SNOOZE-CANCEL-LOCALE)
                    val targetUser = try {
                        val db = com.example.dosezy.data.DosezyDatabase.getInstance(context)
                        val entry = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                            kotlinx.coroutines.withTimeoutOrNull(500L) { db.scheduleDao().getScheduleEntryById(primaryId) }
                        }
                        val uId = entry?.userId ?: resolveUserId(primaryId)
                        uId?.let { uid -> kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.withTimeoutOrNull(300L) { db.userDao().getUserByIdDirect(uid) } } }
                    } catch (_: Exception) { null }
                    val userTimeFormat = targetUser?.timeFormat
                    val targetUserId = targetUser?.userId ?: resolveUserId(primaryId)

                    if (entryId == primaryId) {
                        val newPrimary = currentIds.first()
                        val savedUserId = prefs.getString("snooze_group_user_$primaryId", null) ?: targetUserId
                        editor.remove("snooze_group_ids_$primaryId")
                        editor.remove("snooze_group_names_$primaryId")
                        editor.remove("snooze_group_trigger_$primaryId")
                        editor.remove("snooze_group_user_$primaryId")
                        currentIds.forEach { id ->
                            editor.putString("snooze_member_$id", newPrimary)
                        }
                        editor.putString("snooze_group_ids_$newPrimary", currentIds.joinToString(","))
                        editor.putString("snooze_group_names_$newPrimary", currentNames.joinToString("|||"))
                        editor.putLong("snooze_group_trigger_$newPrimary", triggerTime)
                        // Guard: Transfer user ID to new primary snooze entry so fallback handling attributes to the correct profile
                        if (!savedUserId.isNullOrBlank()) {
                            editor.putString("snooze_group_user_$newPrimary", savedUserId)
                        }
                        editor.apply()

                        if (triggerTime > System.currentTimeMillis()) {
                            val remMins = ((triggerTime - System.currentTimeMillis()) / (60 * 1000)).toInt().coerceAtLeast(1)
                            scheduleGroupedSnooze(currentIds, remMins, currentNames, triggerTime, timeFormat = userTimeFormat, userId = savedUserId)
                        }
                    } else {
                        if (triggerTime > System.currentTimeMillis()) {
                            val savedUserId = prefs.getString("snooze_group_user_$primaryId", null) ?: targetUserId
                            editor.putString("snooze_group_ids_$primaryId", currentIds.joinToString(","))
                                .putString("snooze_group_names_$primaryId", currentNames.joinToString("|||"))
                            editor.apply()

                            val medNameSummary = if (currentNames.isNotEmpty()) currentNames.distinct().joinToString(", ") else "Medicine"
                            // Guard: Format snooze time respecting 24h vs 12h vs OS System user preference and active locale instead of hardcoded 12h pattern
                            val is24 = com.example.dosezy.utils.TimeFormatUtils.is24Hour(userTimeFormat, context)
                            val pattern = if (is24) "HH:mm" else "h:mm a"
                            // Guard: Format snooze time with target profile language rather than global app language to prevent locale flipping on partial snooze cancellation (#BUG-SNOOZE-CANCEL-LOCALE)
                            val targetLang = targetUser?.language ?: resolveUserLanguage(savedUserId)
                            val locale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLang, context)
                            val snoozeTimeFormatted = java.text.SimpleDateFormat(pattern, locale).format(java.util.Date(triggerTime))
                            val updateIntent = Intent(context, MedicineAlarmReceiver::class.java).apply {
                                putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, primaryId)
                                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, ArrayList(currentIds))
                                putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, medNameSummary)
                                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, ArrayList(currentNames))
                                putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, snoozeTimeFormatted)
                                putExtra(MedicineAlarmReceiver.EXTRA_IS_SNOOZE_ALARM, true)
                                // Guard: Propagate user ID in partial snooze cancellation so receiver fallback preserves profile attribution
                                if (!savedUserId.isNullOrBlank()) {
                                    putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, savedUserId)
                                }
                            }
                            PendingIntent.getBroadcast(
                                context,
                                primaryId.hashCode() + 1000,
                                updateIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                        } else {
                            // Guard: Scrub expired snooze group metadata without creating a dangling PendingIntent token
                            editor.remove("snooze_group_ids_$primaryId")
                                .remove("snooze_group_names_$primaryId")
                                .remove("snooze_group_trigger_$primaryId")
                                .remove("snooze_group_user_$primaryId")
                            currentIds.forEach { editor.remove("snooze_member_$it") }
                            editor.apply()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error coordinating snooze cancellation", e)
        }

        Log.d(TAG, "Cancelled snooze for entry: $entryId")
    }

    // Guard: Cancel raw AlarmManager snooze PendingIntents without running SharedPreferences group transfer (used by boot/timezone reconciliation)
    fun cancelRawSnoozeAlarm(entryId: String) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 1000,
            Intent(context, MedicineAlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        pendingIntent?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
        val showIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode() + 1500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent?.cancel()
    }

    @SuppressLint("ScheduleExactAlarm")
    fun scheduleNaggingReminder(
        entryId: String,
        minutes: Int,
        medicineName: String,
        naggingCount: Int,
        entryIds: ArrayList<String>? = null,
        medicineNames: ArrayList<String>? = null,
        scheduledTime: String? = null,
        explicitTriggerTime: Long? = null,
        userId: String? = null
    ) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entryId)
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, medicineName)
            putExtra(MedicineAlarmReceiver.EXTRA_NAGGING_COUNT, naggingCount)
            if (!entryIds.isNullOrEmpty()) {
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, entryIds)
            }
            if (!medicineNames.isNullOrEmpty()) {
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, medicineNames)
            }
            if (!scheduledTime.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, scheduledTime)
            }
            // Guard: Include user ID in nagging reminder intent to preserve user profile attribution and prevent cross-profile audio desync (#BUG-NAGGING-USER-ID)
            if (!userId.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, userId)
            }
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 2000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Guard: Support explicitTriggerTime so transferred nagging alarms preserve exact target timestamp
        val triggerTime = explicitTriggerTime ?: (System.currentTimeMillis() + (minutes * 60 * 1000))

        // Guard: Persist grouped nagging mapping in preferences to prevent dropping cohort alarms when primary entry is marked taken
        if (!entryIds.isNullOrEmpty()) {
            try {
                val prefs = context.getSharedPreferences(PREFS_COORDINATION, Context.MODE_PRIVATE)
                val editor = prefs.edit()
                editor.putString("nagging_group_ids_$entryId", entryIds.joinToString(","))
                editor.putString("nagging_group_names_$entryId", (medicineNames ?: arrayListOf()).joinToString("|||"))
                editor.putLong("nagging_group_trigger_$entryId", triggerTime)
                editor.putInt("nagging_group_count_$entryId", naggingCount)
                editor.putString("nagging_group_sched_$entryId", scheduledTime ?: "")
                // Guard: Save user ID in nagging group coordination to retain profile ownership on reminder transfer (#BUG-NAGGING-USER-ID)
                val targetUserId = userId ?: resolveUserId(entryId)
                if (!targetUserId.isNullOrBlank()) {
                    editor.putString("nagging_group_user_$entryId", targetUserId)
                }
                entryIds.forEach { id ->
                    editor.putString("nagging_member_$id", entryId)
                }
                editor.apply()
            } catch (e: Exception) {
                Log.e(TAG, "Error saving nagging group coordination", e)
            }
        }

        val targetUserId = userId ?: resolveUserId(entryId)
        val isAlarm = resolveIsAlarmForEntryIds(entryIds ?: arrayListOf(entryId), targetUserId)

        // Guard: Defend AlarmManager scheduling against SecurityException or 500-alarm IllegalStateException UID limit
        try {
            if (isAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canScheduleExact()) {
                val showIntent = createAlarmClockShowIntent(
                    requestCode = entryId.hashCode() + 2500,
                    targetUserId = targetUserId,
                    targetEntryId = entryId,
                    targetTime = scheduledTime
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerTime, showIntent),
                    pendingIntent
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canScheduleExact()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
            Log.d(TAG, "Scheduled nagging reminder #$naggingCount for entry: $entryId in $minutes minutes")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule nagging reminder", e)
        }
    }

    fun cancelNagging(entryId: String) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 2000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Guard: Cancel and release both pendingIntent and showIntent tokens to prevent system token leaks
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        val showIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode() + 2500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent.cancel()

        // Guard: Coordinate grouped nagging so taking primary dose transfers nagging to remaining entries instead of dropping them
        try {
            val prefs = context.getSharedPreferences(PREFS_COORDINATION, Context.MODE_PRIVATE)
            val primaryId = prefs.getString("nagging_member_$entryId", null)
            if (primaryId != null) {
                val idsStr = prefs.getString("nagging_group_ids_$primaryId", "") ?: ""
                val namesStr = prefs.getString("nagging_group_names_$primaryId", "") ?: ""
                val triggerTime = prefs.getLong("nagging_group_trigger_$primaryId", 0L)
                val count = prefs.getInt("nagging_group_count_$primaryId", 1)
                val schedTime = prefs.getString("nagging_group_sched_$primaryId", "") ?: ""

                val currentIds = idsStr.split(",").filter { it.isNotBlank() }.toMutableList()
                val currentNames = namesStr.split("|||").filter { it.isNotBlank() }.toMutableList()

                val idx = currentIds.indexOf(entryId)
                if (idx >= 0) {
                    currentIds.removeAt(idx)
                    // Guard: Only remove paired name when names are aligned 1:1 with IDs so distinct legacy lists never lose remaining names
                    if (idx < currentNames.size && currentNames.size >= currentIds.size + 1) {
                        currentNames.removeAt(idx)
                    }
                }
                // Guard: Atomic batch editor transaction for nagging coordination cleanup to prevent race conditions during concurrent reads
                val editor = prefs.edit()
                editor.remove("nagging_member_$entryId")

                if (currentIds.isEmpty()) {
                    editor.remove("nagging_group_ids_$primaryId")
                        .remove("nagging_group_names_$primaryId")
                        .remove("nagging_group_trigger_$primaryId")
                        .remove("nagging_group_count_$primaryId")
                        .remove("nagging_group_sched_$primaryId")
                        .remove("nagging_group_user_$primaryId")
                    editor.apply()
                    if (primaryId != entryId) {
                        val pIntent = PendingIntent.getBroadcast(
                            context,
                            primaryId.hashCode() + 2000,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        alarmManager.cancel(pIntent)
                        pIntent.cancel()
                        val sIntent = PendingIntent.getActivity(
                            context,
                            primaryId.hashCode() + 2500,
                            Intent(context, MainActivity::class.java),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        sIntent.cancel()
                    }
                } else {
                    if (entryId == primaryId) {
                        val newPrimary = currentIds.first()
                        // Guard: Retrieve saved user ID for transferred nagging reminder to retain profile attribution (#BUG-NAGGING-USER-ID)
                        val savedUserId = prefs.getString("nagging_group_user_$primaryId", null) ?: resolveUserId(newPrimary)

                        editor.remove("nagging_group_ids_$primaryId")
                        editor.remove("nagging_group_names_$primaryId")
                        editor.remove("nagging_group_trigger_$primaryId")
                        editor.remove("nagging_group_count_$primaryId")
                        editor.remove("nagging_group_sched_$primaryId")
                        editor.remove("nagging_group_user_$primaryId")
                        currentIds.forEach { id ->
                            editor.putString("nagging_member_$id", newPrimary)
                        }
                        editor.putString("nagging_group_ids_$newPrimary", currentIds.joinToString(","))
                        editor.putString("nagging_group_names_$newPrimary", currentNames.joinToString("|||"))
                        editor.putLong("nagging_group_trigger_$newPrimary", triggerTime)
                        editor.putInt("nagging_group_count_$newPrimary", count)
                        editor.putString("nagging_group_sched_$newPrimary", schedTime)
                        if (!savedUserId.isNullOrBlank()) {
                            editor.putString("nagging_group_user_$newPrimary", savedUserId)
                        }
                        editor.apply()

                        if (triggerTime > System.currentTimeMillis()) {
                            val remMins = ((triggerTime - System.currentTimeMillis()) / (60 * 1000)).toInt().coerceAtLeast(1)
                            val summaryName = if (currentNames.isNotEmpty()) currentNames.distinct().joinToString(", ") else "Medicine"
                            scheduleNaggingReminder(
                                entryId = newPrimary,
                                minutes = remMins,
                                medicineName = summaryName,
                                naggingCount = count,
                                entryIds = ArrayList(currentIds),
                                medicineNames = ArrayList(currentNames),
                                scheduledTime = schedTime,
                                explicitTriggerTime = triggerTime,
                                userId = savedUserId
                            )
                        }
                    } else {
                        if (triggerTime > System.currentTimeMillis()) {
                            editor.putString("nagging_group_ids_$primaryId", currentIds.joinToString(","))
                                .putString("nagging_group_names_$primaryId", currentNames.joinToString("|||"))
                            editor.apply()

                            val summaryName = if (currentNames.isNotEmpty()) currentNames.distinct().joinToString(", ") else "Medicine"
                            val savedUserId = prefs.getString("nagging_group_user_$primaryId", null)
                            val updateIntent = Intent(context, MedicineAlarmReceiver::class.java).apply {
                                putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, primaryId)
                                putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, summaryName)
                                putExtra(MedicineAlarmReceiver.EXTRA_NAGGING_COUNT, count)
                                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, ArrayList(currentIds))
                                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, ArrayList(currentNames))
                                if (schedTime.isNotBlank()) {
                                    putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, schedTime)
                                }
                                // Guard: Attach user ID to nagging coordinator update intent to preserve profile attribution (#BUG-NAGGING-USER-ID)
                                if (!savedUserId.isNullOrBlank()) {
                                    putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, savedUserId)
                                }
                            }
                            PendingIntent.getBroadcast(
                                context,
                                primaryId.hashCode() + 2000,
                                updateIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                        } else {
                            // Guard: Scrub expired nagging group metadata without allocating a dangling PendingIntent token
                            editor.remove("nagging_group_ids_$primaryId")
                                .remove("nagging_group_names_$primaryId")
                                .remove("nagging_group_trigger_$primaryId")
                                .remove("nagging_group_count_$primaryId")
                                .remove("nagging_group_sched_$primaryId")
                                .remove("nagging_group_user_$primaryId")
                            currentIds.forEach { editor.remove("nagging_member_$it") }
                            editor.apply()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error coordinating nagging cancellation", e)
        }

        Log.d(TAG, "Cancelled nagging reminder for entry: $entryId")
    }

    // Guard: Cancel raw AlarmManager nagging PendingIntents without running SharedPreferences group transfer (used by boot/timezone reconciliation)
    fun cancelRawNaggingAlarm(entryId: String) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 2000,
            Intent(context, MedicineAlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        pendingIntent?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
        val showIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode() + 2500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent?.cancel()
    }

    // Guard: Schedule exact re-alert alarm for ADHD intake safeguard expiration (#104)
    @SuppressLint("ScheduleExactAlarm")
    fun scheduleIntakeSafeguardAlarm(
        entryId: String,
        triggerTime: Long,
        medicineName: String,
        entryIds: ArrayList<String>? = null,
        medicineNames: ArrayList<String>? = null,
        scheduledTime: String? = null,
        userId: String? = null
    ) {
        val targetUserId = userId ?: resolveUserId(entryId)
        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED
            putExtra(MedicineAlarmReceiver.EXTRA_ENTRY_ID, entryId)
            putExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAME, medicineName)
            putExtra(MedicineAlarmReceiver.EXTRA_IS_INTAKE_SAFEGUARD, true)
            putExtra(MedicineAlarmReceiver.EXTRA_TARGET_TIMESTAMP, triggerTime)
            if (!entryIds.isNullOrEmpty()) {
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_ENTRY_IDS, entryIds)
            }
            if (!medicineNames.isNullOrEmpty()) {
                putStringArrayListExtra(MedicineAlarmReceiver.EXTRA_MEDICINE_NAMES, medicineNames)
            }
            if (!scheduledTime.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_SCHEDULED_TIME, scheduledTime)
            }
            // Guard: Include user ID in safeguard re-alert intent to preserve user profile attribution (#BUG-SAFEGUARD-USER-ID)
            if (!targetUserId.isNullOrBlank()) {
                putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, targetUserId)
            }
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 3000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isAlarm = resolveIsAlarmForEntryIds(entryIds ?: arrayListOf(entryId), targetUserId)

        // Guard: Defend AlarmManager scheduling against SecurityException or 500-alarm IllegalStateException UID limit
        try {
            if (isAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canScheduleExact()) {
                val showIntent = createAlarmClockShowIntent(
                    requestCode = entryId.hashCode() + 3500,
                    targetUserId = targetUserId,
                    targetEntryId = entryId,
                    targetTime = scheduledTime
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerTime, showIntent),
                    pendingIntent
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canScheduleExact()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
                }
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
            Log.d(TAG, "Scheduled intake safeguard re-alert for entry: $entryId at $triggerTime")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule intake safeguard re-alert", e)
        }
    }

    // Guard: Cancel intake safeguard re-alert alarm and release PendingIntent tokens (#104)
    fun cancelIntakeSafeguardAlarm(entryId: String) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_INTAKE_SAFEGUARD_EXPIRED
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            entryId.hashCode() + 3000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()

        val showIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode() + 3500,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showIntent.cancel()
        Log.d(TAG, "Cancelled intake safeguard alarm for entry: $entryId")
    }

    // Guard: Schedule gentle eligible alert when minimum interval for as-needed (PRN) medicine elapses (#142)
    fun schedulePrnEligibleNotification(
        medicineId: String,
        medicineName: String,
        triggerEpochMillis: Long,
        intervalHours: Int,
        userId: String? = null
    ) {
        // Guard: Ignore retrospective PRN eligible timestamps so logging a past PRN dose never fires an immediate spurious alert
        if (triggerEpochMillis <= System.currentTimeMillis()) return
        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
            putExtra(MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_ID, medicineId)
            putExtra(MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_NAME, medicineName)
            putExtra(MedicineAlarmReceiver.EXTRA_PRN_INTERVAL_HOURS, intervalHours)
            userId?.let { putExtra(MedicineAlarmReceiver.EXTRA_USER_ID, it) }
        }
        val requestCode = (medicineId + "_prn_eligible").hashCode()
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Non-alarming notification: use setAndAllowWhileIdle or setExactAndAllowWhileIdle if exact permission granted
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (canScheduleExact()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pendingIntent)
                }
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerEpochMillis, pendingIntent)
            }
            Log.d(TAG, "Scheduled PRN eligible notification for $medicineName ($medicineId) at $triggerEpochMillis")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule PRN eligible notification", e)
        }
    }

    // Guard: Cancel PRN eligible notification alarm and revoke pending intent (#142)
    fun cancelPrnEligibleNotification(medicineId: String) {
        val intent = Intent(context, MedicineAlarmReceiver::class.java).apply {
            action = MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
            putExtra(MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_ID, medicineId)
        }
        val requestCode = (medicineId + "_prn_eligible").hashCode()
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
        Log.d(TAG, "Cancelled PRN eligible notification for medicineId: $medicineId")
    }
}
