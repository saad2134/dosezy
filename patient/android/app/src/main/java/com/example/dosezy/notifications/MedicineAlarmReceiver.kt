// MedicineAlarmReceiver.kt
package com.example.dosezy.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Snooze
import androidx.core.app.NotificationCompat
import com.example.dosezy.MainActivity
import com.example.dosezy.R
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.data.repository.UserRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

class MedicineAlarmReceiver : BroadcastReceiver() {

    private lateinit var database: DosezyDatabase

    companion object {
        const val TAG = "MedicineAlarmReceiver"
        const val CHANNEL_ID = "dosezy_medicine_reminders_v4"
        const val NOTIFICATION_CHANNEL_ID = "dosezy_medicine_notifications_v1"
        const val REFILL_CHANNEL_ID = "dosezy_refill_alerts"
        const val PRN_ELIGIBLE_CHANNEL_ID = "dosezy_prn_eligible_channel"
        const val ACTION_PRN_ELIGIBLE_ALERT = "com.example.dosezy.PRN_ELIGIBLE_ALERT"
        const val EXTRA_PRN_MEDICINE_ID = "prn_medicine_id"
        const val EXTRA_PRN_MEDICINE_NAME = "prn_medicine_name"
        const val EXTRA_PRN_INTERVAL_HOURS = "prn_interval_hours"
        const val EXTRA_ENTRY_ID = "entry_id"
        const val EXTRA_MEDICINE_NAME = "medicine_name"
        const val EXTRA_SCHEDULED_TIME = "scheduled_time"
        const val EXTRA_ENTRY_IDS = "entry_ids"
        const val EXTRA_MEDICINE_NAMES = "medicine_names"
        const val EXTRA_NAGGING_COUNT = "nagging_count"
        const val EXTRA_IS_INTAKE_SAFEGUARD = "is_intake_safeguard"
        const val ACTION_INTAKE_SAFEGUARD_EXPIRED = "com.example.dosezy.INTAKE_SAFEGUARD_EXPIRED"
        const val ACTION_DISMISS_ALARM = "com.example.dosezy.DISMISS_ALARM"
        const val EXTRA_IS_INTAKE_REALERT = "is_intake_realert"
        const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
        const val EXTRA_IS_SNOOZE_ALARM = "is_snooze_alarm"
        const val EXTRA_USER_ID = "user_id"
        const val EXTRA_TARGET_TIMESTAMP = "extra_safeguard_target_timestamp"

        // Guard: Serialize global multi-profile reschedules so concurrent Application.onCreate and boot receivers cannot interleave slot budgets
        internal val globalRescheduleMutex = Mutex()
        @Volatile
        internal var startupRecoveryJob: kotlinx.coroutines.Job? = null

        // Guard: Shared global 300-slot UID alarm budget allocator used by Application startup, boot recovery, and sub-hour replenishment (#BUG-UID-BUDGET)
        internal suspend fun rescheduleAllUsersDoseSlotsWithBudget(
            context: Context,
            userRepository: UserRepository,
            scheduleRepository: ScheduleRepository
        ) {
            val precheckUsers = userRepository.getAllUsersList()
            if (precheckUsers.isEmpty()) return
            globalRescheduleMutex.withLock {
                val allUsers = userRepository.getAllUsersList()
                if (allUsers.isEmpty()) return@withLock
                var remainingBudget = ScheduleRepository.MAX_SCHEDULED_DOSE_SLOTS_PER_UID
                val minSharePerUser = minOf(20, (ScheduleRepository.MAX_SCHEDULED_DOSE_SLOTS_PER_UID / allUsers.size).coerceAtLeast(1))
                for (index in allUsers.indices) {
                    if (remainingBudget <= 0) break
                    val user = allUsers[index]
                    val remainingUsersAfterThis = allUsers.size - index - 1
                    val reservedForRemaining = (remainingUsersAfterThis * minSharePerUser).coerceAtMost((remainingBudget - 1).coerceAtLeast(0))
                    val budgetForUser = (remainingBudget - reservedForRemaining).coerceAtLeast(1)
                    Log.d(TAG, "Rescheduling alarms for user: ${user.fullName} (${user.userId}), budget=$budgetForUser")
                    val usedSlots = scheduleRepository.rescheduleAllAlarmsCountingSlots(user.userId, context, budgetForUser)
                    remainingBudget = (remainingBudget - usedSlots).coerceAtLeast(0)
                }
            }
        }

        // Guard: Verify at least one user-visible control surface (overlay/API<29 Activity launch OR enabled notification channel) exists before starting infinite alarm audio (#BUG-SILENT-BLOCKED-LOOP)
        internal fun canPresentDismissControlSurface(context: Context): Boolean {
            if (com.example.dosezy.utils.NotificationUtils.canDrawOverlays(context) || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return true
            }
            if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                return false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                val channel = nm?.getNotificationChannel(CHANNEL_ID)
                if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                    return false
                }
            }
            return true
        }

        internal suspend fun rescheduleAllAlarmsGlobal(context: Context) {
            // Guard: Cancel deferred Application startup reschedule so cold boot/update does not double-scan Room + AlarmManager back-to-back
            startupRecoveryJob?.cancel()
            startupRecoveryJob = null
            val database = DosezyDatabase.getInstance(context)
            val userRepository = UserRepository(database)
            val scheduleRepository = ScheduleRepository(database)

            try {
                rescheduleAllUsersDoseSlotsWithBudget(context, userRepository, scheduleRepository)
                // Guard: Re-arm active persisted snooze, nagging, and PRN eligible alarms after reboot, app update, or timezone change (#BUG-BOOT-SNOOZE-NAGGING)
                restorePersistedSnoozeAndNaggingAlarms(context, database)
                restorePersistedPrnEligibleAlarms(context, database)
                Log.d(TAG, "Successfully rescheduled alarms globally after boot/timezone/update/replenish")
                // Guard: Force expired safeguard evaluation on boot/package-replace/time change because AlarmManager alarms may have been wiped
                IntakeSafeguardManager.initialize(context, forceExpiredExecution = true)
                com.example.dosezy.widget.DosezyAppWidgetProvider.updateAppWidgetsImmediate(context)
            } catch (e: Exception) {
                Log.e(TAG, "Error rescheduling alarms after boot/timezone change", e)
            }
        }

        // Guard: Re-arm pending PRN next-eligible alerts across reboot/app update/exact-alarm permission grants so intervals are never lost (#BUG-PRN-REBOOT-RECOVERY)
        internal suspend fun restorePersistedPrnEligibleAlarms(context: Context, database: DosezyDatabase) {
            try {
                val nowMillis = System.currentTimeMillis()
                val today = java.time.LocalDate.now()
                val alarmScheduler = AlarmScheduler(context)
                val allUsers = database.userDao().getAllUsersDirect()

                allUsers.forEach { user ->
                    val activeMeds = database.medicineDao().getActiveMedicinesByUserDirect(user.userId)
                    activeMeds.forEach { med ->
                        // Guard: Only restore PRN eligible alarms for courses still active in an AS_NEEDED window (excludes expired finite courses)
                        val activeFreq = med.effectiveFrequency(today)
                        val intervalHours = activeFreq.asNeededIntervalHours
                        if (med.isAsNeededOnDate(today) &&
                            activeFreq.pattern == com.example.dosezy.data.model.FrequencyPattern.AS_NEEDED &&
                            activeFreq.asNeededNotifyEligible &&
                            intervalHours != null &&
                            intervalHours > 0
                        ) {
                            val prnEntries = database.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
                                .filter { it.entryId.startsWith("PRN_") }
                            val latestPrn = prnEntries.maxByOrNull { it.takenAt ?: it.scheduledDateTime }
                            if (latestPrn != null) {
                                val baseDt = latestPrn.takenAt ?: latestPrn.scheduledDateTime
                                val triggerDt = baseDt.plusHours(intervalHours.toLong())
                                val triggerEpochMillis = triggerDt
                                    .atZone(java.time.ZoneId.systemDefault())
                                    .toInstant()
                                    .toEpochMilli()
                                if (med.isAsNeededOnDate(triggerDt.toLocalDate()) && triggerEpochMillis > nowMillis) {
                                    alarmScheduler.schedulePrnEligibleNotification(
                                        medicineId = med.medicineId,
                                        medicineName = med.medicationName,
                                        triggerEpochMillis = triggerEpochMillis,
                                        intervalHours = intervalHours,
                                        userId = user.userId
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error restoring persisted PRN eligible alarms", e)
            }
        }

        internal const val PREF_NOTIFICATION_ICON_STYLE = "notification_icon_style"

        internal fun resolveNotificationIconStyle(
            context: Context,
            user: com.example.dosezy.data.model.User?
        ): com.example.dosezy.data.model.NotificationIconStyle {
            if (user != null) return user.notificationIconStyle
            val saved = try {
                context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                    .getString(PREF_NOTIFICATION_ICON_STYLE, null)
            } catch (_: Exception) {
                null
            }
            return saved?.let {
                runCatching {
                    com.example.dosezy.data.model.NotificationIconStyle.valueOf(it.trim().uppercase(java.util.Locale.ROOT))
                }.getOrNull()
            } ?: com.example.dosezy.data.model.NotificationIconStyle.DEFAULT
        }

        // Guard: Render adaptive XML launcher mipmaps (API 26+) via Canvas or monochrome squircle icon bitmaps (#184)
        internal fun resolveLauncherLargeIconBitmap(
            context: Context,
            style: com.example.dosezy.data.model.NotificationIconStyle = com.example.dosezy.data.model.NotificationIconStyle.DEFAULT
        ): android.graphics.Bitmap? {
            if (style != com.example.dosezy.data.model.NotificationIconStyle.DEFAULT) {
                return createMonochromeLargeIconBitmap(
                    context = context,
                    isBlackIcon = (style == com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK)
                )
            }
            return runCatching {
                BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher)
                    ?: androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.mipmap.ic_launcher)?.let { drawable ->
                        val size = (drawable.intrinsicWidth.takeIf { it > 0 } ?: 128).coerceIn(64, 256)
                        android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888).also { bmp ->
                            val canvas = android.graphics.Canvas(bmp)
                            drawable.setBounds(0, 0, canvas.width, canvas.height)
                            drawable.draw(canvas)
                        }
                    }
            }.getOrNull()
        }

        private fun createMonochromeLargeIconBitmap(
            context: Context,
            isBlackIcon: Boolean
        ): android.graphics.Bitmap? {
            return runCatching {
                val size = 128
                val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                val rect = android.graphics.RectF(4f, 4f, size - 4f, size - 4f)
                val radius = 32f
                val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.FILL
                    color = if (isBlackIcon) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt()
                }
                canvas.drawRoundRect(rect, radius, radius, bgPaint)

                val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 3f
                    color = if (isBlackIcon) 0xFFCBD5E1.toInt() else 0xFF334155.toInt()
                }
                canvas.drawRoundRect(rect, radius, radius, borderPaint)

                androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_launcher_monochrome)?.let { raw ->
                    val drawable = androidx.core.graphics.drawable.DrawableCompat.wrap(raw.mutate())
                    androidx.core.graphics.drawable.DrawableCompat.setTint(
                        drawable,
                        if (isBlackIcon) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    )
                    drawable.setBounds(0, 0, size, size)
                    drawable.draw(canvas)
                }
                bmp
            }.getOrNull()
        }

        internal fun applyNotificationIcons(
            builder: NotificationCompat.Builder,
            context: Context,
            iconStyle: com.example.dosezy.data.model.NotificationIconStyle
        ): NotificationCompat.Builder {
            builder.setSmallIcon(R.drawable.ic_medicine_notification)
            resolveLauncherLargeIconBitmap(context, iconStyle)?.let { bmp ->
                builder.setLargeIcon(bmp)
            }
            when (iconStyle) {
                com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK -> {
                    builder.setColor(0xFF0F172A.toInt())
                }
                com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE -> {
                    builder.setColor(0xFF334155.toInt())
                }
                com.example.dosezy.data.model.NotificationIconStyle.DEFAULT -> Unit
            }
            return builder
        }

        internal suspend fun restorePersistedSnoozeAndNaggingAlarms(context: Context, database: DosezyDatabase) {
            try {
                val prefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
                val nowMillis = System.currentTimeMillis()
                val nowDt = java.time.LocalDateTime.now()
                val alarmScheduler = AlarmScheduler(context)
                val allKeys = prefs.all.keys.toList()

                // Restore active grouped snooze alarms
                allKeys.filter { it.startsWith("snooze_group_ids_") }.forEach { key ->
                    val primaryId = key.removePrefix("snooze_group_ids_")
                    val idsStr = prefs.getString(key, "") ?: ""
                    val triggerTime = prefs.getLong("snooze_group_trigger_$primaryId", 0L)
                    val savedUserId = prefs.getString("snooze_group_user_$primaryId", null)
                    val rawIds = idsStr.split(",").filter { it.isNotBlank() }

                    // Guard: Evaluate actionable snoozed entries before checking triggerTime so overdue reboot/update snoozes deliver catch-up reminder (#20)
                    val validPairs = if (rawIds.isNotEmpty()) {
                        rawIds.mapNotNull { id ->
                            val entry = database.scheduleDao().getScheduleEntryById(id)
                            // Guard: Preserve persisted snooze groups for overdue MISSED doses as well as PENDING doses (#BUG-SNOOZE-MISSED-DROP)
                            val isActionable = entry != null && !entry.entryId.startsWith("PRN_") &&
                                (entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                                    entry.status == com.example.dosezy.data.model.MedicationStatus.MISSED)
                            if (isActionable) {
                                val med = database.medicineDao().getMedicineByIdDirect(entry!!.medicineId)
                                if (med != null && !med.isArchived) Pair(entry, med) else null
                            } else null
                        }
                    } else emptyList()

                    if (validPairs.isEmpty()) {
                        // Guard: Cancel raw AlarmManager PendingIntents when persisted snooze becomes invalid or resolved
                        alarmScheduler.cancelRawSnoozeAlarm(primaryId)
                        val editor = prefs.edit()
                            .remove("snooze_group_ids_$primaryId")
                            .remove("snooze_group_names_$primaryId")
                            .remove("snooze_group_trigger_$primaryId")
                            .remove("snooze_group_user_$primaryId")
                        rawIds.forEach { editor.remove("snooze_member_$it") }
                        editor.apply()
                    } else {
                        val validIds = validPairs.map { it.first.entryId }
                        val validNames = validPairs.map { it.second.medicationName }
                        val newPrimary = validIds.first()
                        val effectiveUserId = savedUserId ?: validPairs.first().first.userId
                        val user = database.userDao().getUserByIdDirect(effectiveUserId)
                        if (newPrimary != primaryId || validIds.size != rawIds.size) {
                            val editor = prefs.edit()
                            rawIds.forEach { if (it !in validIds) editor.remove("snooze_member_$it") }
                            if (newPrimary != primaryId) {
                                alarmScheduler.cancelRawSnoozeAlarm(primaryId)
                                editor.remove("snooze_group_ids_$primaryId")
                                    .remove("snooze_group_names_$primaryId")
                                    .remove("snooze_group_trigger_$primaryId")
                                    .remove("snooze_group_user_$primaryId")
                            }
                            editor.apply()
                        }
                        if (triggerTime <= nowMillis) {
                            // Guard: Overdue snooze after reboot/app update triggers catch-up reminder instead of dropping silently (#20)
                            alarmScheduler.scheduleGroupedSnooze(
                                entryIds = validIds,
                                minutes = 0,
                                medicineNames = validNames,
                                explicitTriggerTime = nowMillis + 1_000L,
                                timeFormat = user?.timeFormat,
                                userId = effectiveUserId
                            )
                        } else {
                            val remMins = ((triggerTime - nowMillis) / (60 * 1000L)).toInt().coerceAtLeast(1)
                            alarmScheduler.scheduleGroupedSnooze(
                                entryIds = validIds,
                                minutes = remMins,
                                medicineNames = validNames,
                                explicitTriggerTime = triggerTime,
                                timeFormat = user?.timeFormat,
                                userId = effectiveUserId
                            )
                        }
                    }
                }

                // Restore active grouped nagging reminders
                allKeys.filter { it.startsWith("nagging_group_ids_") }.forEach { key ->
                    val primaryId = key.removePrefix("nagging_group_ids_")
                    val idsStr = prefs.getString(key, "") ?: ""
                    val triggerTime = prefs.getLong("nagging_group_trigger_$primaryId", 0L)
                    val count = prefs.getInt("nagging_group_count_$primaryId", 1)
                    val schedTime = prefs.getString("nagging_group_sched_$primaryId", "") ?: ""
                    val savedUserId = prefs.getString("nagging_group_user_$primaryId", null)
                    val rawIds = idsStr.split(",").filter { it.isNotBlank() }

                    val validPairs = if (triggerTime > nowMillis && rawIds.isNotEmpty()) {
                        rawIds.mapNotNull { id ->
                            val entry = database.scheduleDao().getScheduleEntryById(id)
                            // Guard: Restrict persisted nagging restoration strictly to PENDING doses (nagging ignores MISSED on delivery)
                            val isActionable = entry != null && !entry.entryId.startsWith("PRN_") &&
                                entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING
                            if (isActionable) {
                                val med = database.medicineDao().getMedicineByIdDirect(entry!!.medicineId)
                                if (med != null && !med.isArchived) Pair(entry, med) else null
                            } else null
                        }
                    } else emptyList()

                    val effectiveUserId = savedUserId ?: validPairs.firstOrNull()?.first?.userId
                    val user = effectiveUserId?.let { database.userDao().getUserByIdDirect(it) }
                    val isMissed = validPairs.firstOrNull()?.let { (entry, _) ->
                        user != null && com.example.dosezy.utils.TimeCalculationUtils.isMissed(
                            entry.scheduledDateTime,
                            nowDt,
                            user.missedAfterMinutes
                        )
                    } ?: false

                    if (validPairs.isEmpty() || isMissed || user?.naggingRemindersEnabled == false) {
                        // Guard: Cancel raw AlarmManager PendingIntents when nagging becomes invalid, missed, or disabled
                        alarmScheduler.cancelRawNaggingAlarm(primaryId)
                        val editor = prefs.edit()
                            .remove("nagging_group_ids_$primaryId")
                            .remove("nagging_group_names_$primaryId")
                            .remove("nagging_group_trigger_$primaryId")
                            .remove("nagging_group_count_$primaryId")
                            .remove("nagging_group_sched_$primaryId")
                            .remove("nagging_group_user_$primaryId")
                        rawIds.forEach { editor.remove("nagging_member_$it") }
                        editor.apply()
                    } else {
                        val validIds = ArrayList(validPairs.map { it.first.entryId })
                        val validNames = ArrayList(validPairs.map { it.second.medicationName })
                        val newPrimary = validIds.first()
                        if (newPrimary != primaryId || validIds.size != rawIds.size) {
                            val editor = prefs.edit()
                            rawIds.forEach { if (it !in validIds) editor.remove("nagging_member_$it") }
                            if (newPrimary != primaryId) {
                                alarmScheduler.cancelRawNaggingAlarm(primaryId)
                                editor.remove("nagging_group_ids_$primaryId")
                                    .remove("nagging_group_names_$primaryId")
                                    .remove("nagging_group_trigger_$primaryId")
                                    .remove("nagging_group_count_$primaryId")
                                    .remove("nagging_group_sched_$primaryId")
                                    .remove("nagging_group_user_$primaryId")
                            }
                            editor.apply()
                        }
                        val remMins = ((triggerTime - nowMillis) / (60 * 1000L)).toInt().coerceAtLeast(1)
                        alarmScheduler.scheduleNaggingReminder(
                            entryId = newPrimary,
                            minutes = remMins,
                            medicineName = validNames.distinct().joinToString(", "),
                            naggingCount = count,
                            entryIds = validIds,
                            medicineNames = validNames,
                            scheduledTime = schedTime.ifBlank { null },
                            explicitTriggerTime = triggerTime,
                            userId = effectiveUserId
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error restoring persisted snooze and nagging alarms", e)
            }
        }

        fun createNotificationChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager =
                    context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                // Remove legacy channels to avoid system audio caching conflicts and enforce VISIBILITY_NO_OVERRIDE
                try {
                    notificationManager.deleteNotificationChannel("dosezy_medicine_reminders_v3")
                    notificationManager.deleteNotificationChannel("dosezy_medicine_reminders_v2")
                    notificationManager.deleteNotificationChannel("dosezy_medicine_reminders")
                } catch (_: Exception) {}

                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(com.example.dosezy.R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(com.example.dosezy.R.string.notif_channel_desc)
                    enableLights(true)
                    enableVibration(false) // Managed directly by AlarmAudioPlayer
                    setSound(null, null)  // Silent channel: eliminates duplicate system ringtone
                    setBypassDnd(true)
                    setShowBadge(true)
                    // Guard: Default lockscreenVisibility (-1000 / VISIBILITY_NO_OVERRIDE) allows individual notification visibility (PUBLIC vs PRIVATE) to govern lock screen privacy
                }

                notificationManager.createNotificationChannel(channel)

                // Guard: Standard notification channel for non-critical/supplement reminders respecting Do Not Disturb (#111)
                val notifSoundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                val notifAudioAttributes = android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val notifChannel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    context.getString(com.example.dosezy.R.string.notif_channel_notifications_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(com.example.dosezy.R.string.notif_channel_notifications_desc)
                    enableLights(true)
                    enableVibration(true)
                    setSound(notifSoundUri, notifAudioAttributes)
                    setBypassDnd(false) // Guard: Strictly respects Do Not Disturb (#111)
                    setShowBadge(true)
                }
                notificationManager.createNotificationChannel(notifChannel)

                val refillChannel = NotificationChannel(
                    REFILL_CHANNEL_ID,
                    context.getString(com.example.dosezy.R.string.notif_channel_refill_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(com.example.dosezy.R.string.notif_channel_refill_desc)
                    enableLights(true)
                    enableVibration(true)
                    setShowBadge(true)
                }
                notificationManager.createNotificationChannel(refillChannel)

                // Guard: Register PRN next dose eligible notification channel for non-alarming gentle alerts (#142)
                val prnEligibleChannel = NotificationChannel(
                    PRN_ELIGIBLE_CHANNEL_ID,
                    context.getString(com.example.dosezy.R.string.prn_eligible_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = context.getString(com.example.dosezy.R.string.prn_eligible_channel_desc)
                    enableLights(true)
                    enableVibration(true)
                    setShowBadge(true)
                }
                notificationManager.createNotificationChannel(prnEligibleChannel)
            }
        }

        // Guard: Update active slot notification in shade when individual medications in a cohort are marked taken in-app without re-triggering full-screen activity
        fun updateCohortNotification(
            context: Context,
            entryId: String,
            entryIds: ArrayList<String>?,
            medicineName: String,
            medicineNames: ArrayList<String>?,
            medicineDetails: List<Pair<String, String>> = emptyList(),
            scheduledTime: String?,
            snoozeMinutes: Int = 10,
            userId: String? = null,
            userLanguage: com.example.dosezy.data.model.Language? = null,
            isAlarmMode: Boolean = true
        ) {
            val targetUser = userId?.let {
                try {
                    kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                        kotlinx.coroutines.withTimeoutOrNull(500L) {
                            com.example.dosezy.data.DosezyDatabase.getInstance(context).userDao().getUserByIdDirect(it)
                        }
                    }
                } catch (_: Exception) { null }
            }
            // Guard: Derive lockscreen privacy setting from target user profile to prevent PHI exposure when updating notifications (#BUG-LOCKSCREEN-MULTIUSER)
            val allowLockscreen = targetUser?.lockscreenDetailsEnabled
                ?: context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getBoolean("lockscreen_details_enabled", true)
            MedicineAlarmReceiver().showNotification(
                context = context,
                entryId = entryId,
                entryIds = entryIds,
                medicineName = medicineName,
                medicineNames = medicineNames,
                medicineDetails = medicineDetails,
                scheduledTime = scheduledTime,
                isNagging = false,
                naggingCount = 0,
                maxNagging = 3,
                snoozeMinutes = snoozeMinutes,
                isUpdateOnly = true,
                userId = userId,
                userLanguage = userLanguage,
                allowLockscreenDetails = allowLockscreen,
                isAlarmMode = isAlarmMode
            )
        }

        // Guard: Trigger ADHD safeguard re-alert when intake countdown expires without confirmation (#104, #111)
        fun triggerReAlert(
            context: Context,
            entryId: String,
            medicineName: String,
            entryIds: ArrayList<String>?,
            medicineNames: ArrayList<String>?,
            scheduledTime: String?,
            user: com.example.dosezy.data.model.User?,
            isAlarmModeOverride: Boolean? = null
        ) {
            val userReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
            // Guard: Evaluate per-medicine reminderType overrides to prevent silent notifications on critical ALARM medicines or unwanted loud alarms on NOTIFICATION medicines (#111)
            val isAlarmMode = isAlarmModeOverride ?: run {
                try {
                    val db = DosezyDatabase.getInstance(context)
                    val allIds = entryIds ?: arrayListOf(entryId)
                    kotlinx.coroutines.runBlocking {
                        kotlinx.coroutines.withTimeoutOrNull(500L) {
                            allIds.any { id ->
                                val entry = db.scheduleDao().getScheduleEntryById(id)
                                val med = entry?.let { db.medicineDao().getMedicineByIdDirect(it.medicineId) }
                                (med?.reminderType ?: userReminderType) == com.example.dosezy.data.model.ReminderType.ALARM
                            }
                        }
                    } ?: (userReminderType == com.example.dosezy.data.model.ReminderType.ALARM)
                } catch (_: Exception) {
                    userReminderType == com.example.dosezy.data.model.ReminderType.ALARM
                }
            }

            if (isAlarmMode) {
                createNotificationChannels(context)
                val sound = user?.alarmSound ?: com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT
                val customPath = user?.customAlarmSoundPath
                val duration = user?.alarmDurationSeconds ?: 0
                val hasSurface = canPresentDismissControlSurface(context)
                val effectiveDuration = if (hasSurface) duration else -1
                if (!hasSurface) {
                    Log.w(TAG, "Notifications and overlay unavailable on re-alert; capping audio to single-play (-1)")
                }

                // Guard: Register active re-alert cohort IDs before playback so heads-up notification dismissal can silence audio
                AlarmActivity.activeAudioEntryIds = (entryIds ?: arrayListOf(entryId)).toSet()
                AlarmAudioPlayer.play(
                    context = context,
                    sound = sound,
                    customPath = customPath,
                    autoSilenceSeconds = effectiveDuration
                )
            }

            val allowLockscreen = user?.lockscreenDetailsEnabled ?: context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getBoolean("lockscreen_details_enabled", true)
            val receiver = MedicineAlarmReceiver()
            receiver.showNotification(
                context = context,
                entryId = entryId,
                entryIds = entryIds,
                medicineName = medicineName,
                medicineNames = medicineNames,
                scheduledTime = scheduledTime,
                isNagging = false,
                naggingCount = 0,
                maxNagging = user?.naggingMaxRepeats ?: 3,
                snoozeMinutes = user?.snoozeDuration ?: 10,
                isIntakeReAlert = true,
                userId = user?.userId,
                userLanguage = user?.language,
                showCustomSnoozeOptions = user?.customSnoozePopupEnabled ?: false,
                allowLockscreenDetails = allowLockscreen,
                isAlarmMode = isAlarmMode
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        database = DosezyDatabase.getInstance(context)
        val action = intent?.action

        // Guard: Handle ADHD intake countdown safeguard expiration re-alert broadcast (#104, #BUG-SAFEGUARD-USER-ID)
        if (action == ACTION_INTAKE_SAFEGUARD_EXPIRED) {
            val entryId = intent.getStringExtra(EXTRA_ENTRY_ID)
            val medicineName = intent.getStringExtra(EXTRA_MEDICINE_NAME) ?: "Medicine"
            val entryIds = intent.getStringArrayListExtra(EXTRA_ENTRY_IDS)
            val medicineNames = intent.getStringArrayListExtra(EXTRA_MEDICINE_NAMES)
            val scheduledTime = intent.getStringExtra(EXTRA_SCHEDULED_TIME)
            val userId = intent.getStringExtra(EXTRA_USER_ID)
            val targetTimestamp = intent.getLongExtra(EXTRA_TARGET_TIMESTAMP, 0L)
            if (entryId != null) {
                // Guard: Hold goAsync() and WakeLock for intake safeguard expiration to prevent device sleep before re-alert completes
                val pendingResult = try { goAsync() } catch (_: Exception) { null }
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                // Guard: Only PARTIAL_WAKE_LOCK is valid in PowerManager.newWakeLock; combining ACQUIRE_CAUSES_WAKEUP or ON_AFTER_RELEASE crashes on Android API 24-36
                val wakeLock = try {
                    powerManager?.newWakeLock(
                        android.os.PowerManager.PARTIAL_WAKE_LOCK,
                        "Dosezy:IntakeSafeguardWakeLock"
                    )?.apply { acquire(30 * 1000L) }
                } catch (_: Exception) { null }

                Log.d(TAG, "Intake safeguard expired broadcast received for entry: $entryId")
                IntakeSafeguardManager.handleCountdownExpired(
                    context = context,
                    entryId = entryId,
                    medicineName = medicineName,
                    entryIds = entryIds,
                    medicineNames = medicineNames,
                    scheduledTime = scheduledTime,
                    userId = userId,
                    targetTimestamp = targetTimestamp,
                    onComplete = {
                        try {
                            wakeLock?.let { if (it.isHeld) it.release() }
                        } catch (_: Exception) {}
                        pendingResult?.finish()
                    }
                )
            }
            return
        }

        // Guard: Handle PRN next eligible dose alert broadcast when minimum dosing interval elapses (#142)
        if (action == ACTION_PRN_ELIGIBLE_ALERT) {
            val medId = intent.getStringExtra(EXTRA_PRN_MEDICINE_ID)
            val medName = intent.getStringExtra(EXTRA_PRN_MEDICINE_NAME) ?: "Medicine"
            val interval = intent.getIntExtra(EXTRA_PRN_INTERVAL_HOURS, 0)
            val targetUserId = intent.getStringExtra(EXTRA_USER_ID)
            if (medId != null) {
                val pendingResult = try { goAsync() } catch (_: Exception) { null }
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // Guard: Verify medicine and user profile still exist and are unarchived before posting PRN eligible alert (#BUG-PRN-ORPHAN)
                        val med = database.medicineDao().getMedicineByIdDirect(medId)
                        if (med == null || med.isArchived) return@launch
                        val effectiveUserId = targetUserId ?: med.userId
                        val user = database.userDao().getUserByIdDirect(effectiveUserId) ?: return@launch
                        showPrnEligibleNotification(context, medId, med.medicationName.ifBlank { medName }, interval, user.userId)
                    } catch (_: Exception) {
                    } finally {
                        try { pendingResult?.finish() } catch (_: Exception) {}
                    }
                }
            }
            return
        }

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "android.intent.action.LOCKED_BOOT_COMPLETED" ||
            action == Intent.ACTION_REBOOT ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_DATE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED") {

            Log.d(TAG, "Received system broadcast action: $action - rescheduling all alarms")
            // Guard: Hold partial WakeLock and goAsync() across boot/time-change/exact-alarm rescheduling so Doze does not suspend work mid-rebuild
            val pendingResult = try { goAsync() } catch (_: Exception) { null }
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val wakeLock = powerManager?.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK,
                "Dosezy:RescheduleWakeLock"
            )
            try { wakeLock?.acquire(30 * 1000L) } catch (_: Exception) {}
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    rescheduleAllAlarms(context)
                } finally {
                    try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
                    pendingResult?.finish()
                }
            }
            return
        }

        val entryId = intent?.getStringExtra(EXTRA_ENTRY_ID)
        val entryIds = intent?.getStringArrayListExtra(EXTRA_ENTRY_IDS)
        val medicineName = intent?.getStringExtra(EXTRA_MEDICINE_NAME)
        val medicineNames = intent?.getStringArrayListExtra(EXTRA_MEDICINE_NAMES)
        val scheduledTime = intent?.getStringExtra(EXTRA_SCHEDULED_TIME)
        val naggingCount = intent?.getIntExtra(EXTRA_NAGGING_COUNT, 0) ?: 0
        val isSnoozeAlarm = intent?.getBooleanExtra(EXTRA_IS_SNOOZE_ALARM, false) ?: false
        // Guard: Extract EXTRA_USER_ID so background catch fallback can resolve profile rather than default active user
        val intentUserId = intent?.getStringExtra(EXTRA_USER_ID)

        if (entryId != null && medicineName != null) {
            // Guard: goAsync() returns null in unit tests and can throw if receiver lifecycle expired; guard against NPE and IllegalStateException
            val pendingResult = try { goAsync() } catch (_: Exception) { null }
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            // Guard: Only PARTIAL_WAKE_LOCK is valid in PowerManager.newWakeLock; combining ACQUIRE_CAUSES_WAKEUP or ON_AFTER_RELEASE throws IllegalArgumentException on physical devices
            val wakeLock = try {
                powerManager?.newWakeLock(
                    android.os.PowerManager.PARTIAL_WAKE_LOCK,
                    "Dosezy:MedicineAlarmWakeLock"
                )?.apply { acquire(30 * 1000L) }
            } catch (_: Exception) { null }

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val allEntryIds = entryIds ?: listOf(entryId)
                    // Guard: Scrub delivered snooze group coordination metadata so dismissed/ignored snoozes never resurrect at midnight or reboot (#1)
                    if (isSnoozeAlarm) {
                        AlarmScheduler(context).clearDeliveredSnoozeGroup(allEntryIds)
                    }
                    // Guard: Allow overdue MISSED entries to ring when triggered by an explicit snooze alarm (#BUG-SNOOZE-MISSED-DROP)
                    val validPendingEntries = allEntryIds.mapNotNull { id ->
                        database.scheduleDao().getScheduleEntryById(id)
                    }.filter { entry ->
                        entry.status == com.example.dosezy.data.model.MedicationStatus.PENDING ||
                            (isSnoozeAlarm && entry.status == com.example.dosezy.data.model.MedicationStatus.MISSED)
                    }.toMutableList()

                    if (validPendingEntries.isEmpty()) {
                        Log.d(TAG, "Ignoring alarm - no pending schedule entries found for entry IDs: $allEntryIds")
                        return@launch
                    }

                    // Guard: Reconcile all pending sibling schedule entries in the same time slot to ensure 4+ medication cohorts are fully loaded (#115)
                    val primary = validPendingEntries.first()
                    val targetUserId = primary.userId
                    // Guard: Isolate cohort strictly to primary entry profile to prevent cross-profile notification and alarm contamination (#BUG-RECEIVER-MULTIUSER)
                    val userPendingEntriesRaw = validPendingEntries.filter { it.userId == targetUserId }.toMutableList()

                    val slotMillis = primary.scheduledDateTime.withSecond(0).withNano(0)
                        .atZone(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
                    val slotEntries = database.scheduleDao().getScheduleForDateRangeDirect(
                        targetUserId,
                        slotMillis,
                        slotMillis + 59999L
                    ).filter { it.status == com.example.dosezy.data.model.MedicationStatus.PENDING && !it.entryId.startsWith("PRN_") }
                    val existingIds = userPendingEntriesRaw.map { it.entryId }.toSet()
                    for (sibling in slotEntries) {
                        if (sibling.entryId !in existingIds) {
                            userPendingEntriesRaw.add(sibling)
                        }
                    }

                    // Guard: Exclude entries whose medicine was deleted or archived so earlier-today PENDING rows never resurrect (#BUG-ARCHIVED-COHORT)
                    val activeMedsCache = mutableMapOf<String, com.example.dosezy.data.model.Medicine>()
                    val userPendingEntries = userPendingEntriesRaw.filter { e ->
                        val med = activeMedsCache[e.medicineId] ?: database.medicineDao().getMedicineByIdDirect(e.medicineId)?.also {
                            if (!it.isArchived) activeMedsCache[e.medicineId] = it
                        }
                        med != null && !med.isArchived
                    }
                    if (userPendingEntries.isEmpty()) {
                        Log.d(TAG, "Ignoring alarm - all target entries belong to deleted or archived medicines")
                        return@launch
                    }

                    val primaryEntry = userPendingEntries.first()
                    val user = database.userDao().getUserByIdDirect(primaryEntry.userId)
                    val isNagging = naggingCount > 0
                    val isMissedAtReceive = user != null && com.example.dosezy.utils.TimeCalculationUtils.isMissed(
                        primaryEntry.scheduledDateTime,
                        java.time.LocalDateTime.now(),
                        user.missedAfterMinutes
                    )
                    // Guard: Suppress overdue nagging alarms past missedAfterMinutes even if DB status is still PENDING (#17)
                    if (isNagging && isMissedAtReceive) {
                        Log.d(TAG, "Suppressing overdue nagging alarm past missedAfterMinutes for ${primaryEntry.entryId}")
                        val alarmScheduler = AlarmScheduler(context)
                        userPendingEntries.forEach { alarmScheduler.cancelNagging(it.entryId) }
                        return@launch
                    }

                    val targetLanguageForDose = user?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                    val localizedDoseContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, targetLanguageForDose)
                    // Retrieve medicine dosage details for each valid pending entry using profile locale and date-aware dosage rules
                    val medicineDetails = userPendingEntries.mapNotNull { e ->
                        val m = activeMedsCache[e.medicineId] ?: return@mapNotNull null
                        val resolvedDose = e.dosage ?: m.getDosageForDateTime(e.scheduledDateTime)
                        val dose = com.example.dosezy.utils.DosageFormatUtils.formatLocalizedDosageDisplay(
                            localizedDoseContext,
                            resolvedDose,
                            m.dosageUnit
                        )
                        Pair(m.medicationName, dose)
                    }

                    // Guard: Keep 1:1 non-distinct name alignment with activeEntryIds so cancelSnooze/cancelNagging never loses names on duplicates
                    val activeMedicineNames = ArrayList(userPendingEntries.mapNotNull { e ->
                        activeMedsCache[e.medicineId]?.medicationName
                    })
                    val distinctMedicineNames = activeMedicineNames.distinct()
                    val effectiveMedicineName = if (distinctMedicineNames.isNotEmpty()) distinctMedicineNames.joinToString(", ") else medicineName
                    val activeEntryIds = ArrayList(userPendingEntries.map { it.entryId })

                    // Guard: Check if any medication in the cohort requires full alarm behavior (#111)
                    val defaultReminderType = user?.reminderType ?: com.example.dosezy.data.model.ReminderType.ALARM
                    val isAlarmMode = userPendingEntries.any { e ->
                        val m = database.medicineDao().getMedicineByIdDirect(e.medicineId)
                        val effectiveType = m?.reminderType ?: defaultReminderType
                        effectiveType == com.example.dosezy.data.model.ReminderType.ALARM
                    }

                    if (isAlarmMode) {
                        createNotificationChannels(context)
                        // Track active entry IDs before starting audio so unrelated slot actions do not stop this alarm
                        AlarmActivity.activeAudioEntryIds = activeEntryIds.toSet()
                        // Immediately trigger centralized alarm audio & vibration
                        val sound = user?.alarmSound ?: com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT
                        val customPath = user?.customAlarmSoundPath
                        val duration = user?.alarmDurationSeconds ?: 0
                        val hasSurface = canPresentDismissControlSurface(context)
                        val effectiveDuration = if (hasSurface) duration else -1
                        if (!hasSurface) {
                            Log.w(TAG, "Notifications and overlay unavailable; capping alarm playback to single-play (-1)")
                        }

                        AlarmAudioPlayer.play(
                            context = context,
                            sound = sound,
                            customPath = customPath,
                            autoSilenceSeconds = effectiveDuration
                        )
                    }

                    // Guard: Derive locale from user's explicit profile language so scheduled time matches profile preferences (#BUG-NOTIF-LOCALE)
                    val targetLanguage = user?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
                    val currentLocale = com.example.dosezy.utils.LocaleHelper.getLocale(targetLanguage, context)

                    // Guard: Core library desugaring enables java.time on API 24+; format scheduled time with user's preferred 12h/24h mode and locale across all supported OS versions
                    val formattedScheduledTime = if (user != null) {
                        try {
                            com.example.dosezy.utils.TimeFormatUtils.formatTime(primaryEntry.scheduledDateTime, user.timeFormat, currentLocale, context)
                        } catch (_: Exception) {
                            scheduledTime
                        }
                    } else {
                        scheduledTime
                    }

                    showNotification(
                        context = context,
                        entryId = primaryEntry.entryId,
                        entryIds = activeEntryIds,
                        medicineName = effectiveMedicineName,
                        medicineNames = activeMedicineNames,
                        medicineDetails = medicineDetails,
                        scheduledTime = formattedScheduledTime,
                        isNagging = isNagging,
                        naggingCount = naggingCount,
                        maxNagging = user?.naggingMaxRepeats ?: 3,
                        snoozeMinutes = user?.snoozeDuration ?: 10,
                        userId = primaryEntry.userId,
                        userLanguage = user?.language,
                        showCustomSnoozeOptions = user?.customSnoozePopupEnabled ?: false,
                        allowLockscreenDetails = user?.lockscreenDetailsEnabled ?: true,
                        isAlarmMode = isAlarmMode
                    )

                    // Guard: Schedule next follow-up nagging reminder if enabled and below limit (0 = continuous until missed threshold) (#119)
                    val isContinuous = user != null && user.naggingMaxRepeats <= 0
                    val isMissed = user != null && com.example.dosezy.utils.TimeCalculationUtils.isMissed(
                        primaryEntry.scheduledDateTime,
                        java.time.LocalDateTime.now(),
                        user.missedAfterMinutes
                    )
                    if (user != null && user.naggingRemindersEnabled && !isMissed && (isContinuous || naggingCount < user.naggingMaxRepeats)) {
                        val alarmScheduler = AlarmScheduler(context)
                        alarmScheduler.scheduleNaggingReminder(
                            entryId = primaryEntry.entryId,
                            minutes = user.naggingIntervalMinutes,
                            medicineName = effectiveMedicineName,
                            naggingCount = naggingCount + 1,
                            entryIds = activeEntryIds,
                            medicineNames = activeMedicineNames,
                            scheduledTime = formattedScheduledTime,
                            userId = primaryEntry.userId
                        )
                    }

                    // Guard: Replenish rolling alarm horizon when a sub-hour dose fires so slot-capped dense schedules stay continuously armed beyond the initial budget window
                    val hasSubHourRegimen = !isNagging && activeMedsCache.values.any { m ->
                        (m.frequency.pattern == com.example.dosezy.data.model.FrequencyPattern.EVERY_X_HOURS &&
                            m.frequency.effectiveIntervalMinutes() < 60) ||
                            m.phases?.any { p ->
                                p.frequency.pattern == com.example.dosezy.data.model.FrequencyPattern.EVERY_X_HOURS &&
                                    p.frequency.effectiveIntervalMinutes() < 60
                            } == true
                    }
                    if (hasSubHourRegimen) {
                        // Guard: Replenish sub-hour dose slots via shared global UID budget helper so sibling profiles never exceed 300 slots
                        rescheduleAllUsersDoseSlotsWithBudget(
                            context = context,
                            userRepository = UserRepository(database),
                            scheduleRepository = ScheduleRepository(database)
                        )
                    }
                } catch (ex: Exception) {
                    Log.e(TAG, "Error processing alarm in background", ex)
                    try {
                        // Guard: Resolve fallback user via intentUserId before falling back to isCurrentUser to respect target profile settings
                        val fallbackUser = try {
                            if (!intentUserId.isNullOrBlank()) {
                                database.userDao().getUserByIdDirect(intentUserId)
                            } else null
                        } catch (_: Exception) { null } ?: try {
                            database.userDao().getAllUsersDirect().firstOrNull { it.isCurrentUser }
                        } catch (_: Exception) { null }

                        val isAlarm = fallbackUser?.reminderType != com.example.dosezy.data.model.ReminderType.NOTIFICATION
                        if (isAlarm) {
                            createNotificationChannels(context)
                            // Guard: Track fallback alarm cohort entry IDs so heads-up action buttons/swipe can stop playback
                            AlarmActivity.activeAudioEntryIds = (entryIds ?: arrayListOf(entryId)).toSet()
                            val hasSurface = canPresentDismissControlSurface(context)
                            AlarmAudioPlayer.play(
                                context = context,
                                sound = com.example.dosezy.data.model.AlarmSound.SYSTEM_DEFAULT,
                                customPath = null,
                                autoSilenceSeconds = if (hasSurface) 0 else -1
                            )
                        }
                        showNotification(
                            context = context,
                            entryId = entryId,
                            entryIds = entryIds,
                            medicineName = medicineName,
                            medicineNames = medicineNames,
                            medicineDetails = emptyList(),
                            scheduledTime = scheduledTime,
                            isNagging = false,
                            naggingCount = 0,
                            maxNagging = 3,
                            userId = fallbackUser?.userId ?: intentUserId,
                            userLanguage = fallbackUser?.language,
                            allowLockscreenDetails = fallbackUser?.lockscreenDetailsEnabled ?: true,
                            isAlarmMode = isAlarm
                        )
                    } catch (fallbackEx: Exception) {
                        Log.e(TAG, "Error in fallback alarm/notification handling", fallbackEx)
                    }
                } finally {
                    try {
                        if (wakeLock?.isHeld == true) {
                            wakeLock.release()
                        }
                    } catch (_: Exception) {}
                    pendingResult?.finish()
                }
            }
        }
    }

    internal fun showNotification(
        context: Context,
        entryId: String,
        entryIds: ArrayList<String>?,
        medicineName: String,
        medicineNames: ArrayList<String>?,
        medicineDetails: List<Pair<String, String>> = emptyList(),
        scheduledTime: String?,
        isNagging: Boolean = false,
        naggingCount: Int = 0,
        maxNagging: Int = 3,
        snoozeMinutes: Int = 10,
        isUpdateOnly: Boolean = false,
        isIntakeReAlert: Boolean = false,
        userId: String? = null,
        userLanguage: com.example.dosezy.data.model.Language? = null,
        showCustomSnoozeOptions: Boolean = false,
        allowLockscreenDetails: Boolean = true,
        isAlarmMode: Boolean = true
    ) {
        // Guard: Resolve notification strings and actions using user profile language or fallback to globally saved app language (#BUG-NOTIF-LOCALE)
        val targetLanguage = userLanguage ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, targetLanguage)

        createNotificationChannels(localizedContext)

        val targetUser = userId?.let {
            try {
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(500L) {
                        com.example.dosezy.data.DosezyDatabase.getInstance(context).userDao().getUserByIdDirect(it)
                    }
                }
            } catch (_: Exception) { null }
        }
        val patientName = targetUser?.fullName?.takeIf { it.isNotBlank() }

        // Guard: Check scheduledTime.isNotBlank() to prevent rendering empty 'Scheduled: ' label on safeguard re-alerts
        val scheduledTimeStr = scheduledTime?.takeIf { it.isNotBlank() }?.let {
            localizedContext.getString(R.string.notif_content_scheduled_format, it)
        } ?: localizedContext.getString(R.string.notif_content_generic_reminder)

        val effectiveDetails = if (medicineDetails.isNotEmpty()) {
            medicineDetails
        } else if (medicineNames != null && medicineNames.isNotEmpty()) {
            medicineNames.map { Pair(it, "") }
        } else {
            listOf(Pair(medicineName, ""))
        }

        val primaryMedLabel = if (effectiveDetails.isNotEmpty()) {
            val first = effectiveDetails.first()
            if (first.second.isNotEmpty()) "${first.first} (${first.second})" else first.first
        } else {
            medicineName
        }

        // Guard: Use SINGLE_TOP/CLEAR_TOP with profile switch and route so clicking notification defaults to Home screen checklist (#137)
        // Guard: Pass target_entry_id and target_time so HomeScreen automatically scrolls to alert slot (#137)
        // Guard: Pass from_alarm flag so tapping notification stops continuous alarm audio and vibration in MainActivity (#BUG-ALARM-TAP-STOP)
        val mainIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("fragment", "home")
            putExtra("from_alarm", true)
            putExtra("target_entry_id", entryId)
            putExtra("target_time", scheduledTime ?: "")
            userId?.let { putExtra("switch_to_user_id", it) }
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            entryId.hashCode(),
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Create action intents
        val takenIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = "TAKEN_ACTION"
            putExtra(EXTRA_ENTRY_ID, entryId)
            if (entryIds != null) {
                putStringArrayListExtra(EXTRA_ENTRY_IDS, entryIds)
            }
            // Guard: Pass isIntakeReAlert and scheduledTime to prevent re-entering safeguard countdown buffer (#104)
            putExtra(EXTRA_IS_INTAKE_REALERT, isIntakeReAlert)
            putExtra(EXTRA_SCHEDULED_TIME, scheduledTime ?: "")
        }

        val snoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = "SNOOZE_ACTION"
            putExtra(EXTRA_ENTRY_ID, entryId)
            if (entryIds != null) {
                putStringArrayListExtra(EXTRA_ENTRY_IDS, entryIds)
            }
            putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (medicineNames != null) {
                putStringArrayListExtra(EXTRA_MEDICINE_NAMES, medicineNames)
            }
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
        }

        // Guard: Provide dynamic quick extended snooze option directly in notification shade (#103)
        val alternateSnoozeMinutes = if (snoozeMinutes == 30) 10 else if (snoozeMinutes > 30) 15 else 30
        val alternateSnoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = "SNOOZE_ACTION"
            putExtra(EXTRA_ENTRY_ID, entryId)
            if (entryIds != null) {
                putStringArrayListExtra(EXTRA_ENTRY_IDS, entryIds)
            }
            putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (medicineNames != null) {
                putStringArrayListExtra(EXTRA_MEDICINE_NAMES, medicineNames)
            }
            putExtra(EXTRA_SNOOZE_MINUTES, alternateSnoozeMinutes)
        }

        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_DISMISS_ALARM
            putExtra(EXTRA_ENTRY_ID, entryId)
            if (entryIds != null) {
                putStringArrayListExtra(EXTRA_ENTRY_IDS, entryIds)
            }
        }
        // Guard: Use suffixed string hashes instead of linear +1..+4 offsets so 1-minute-apart schedules (where hashCode differs by 1) never overwrite each other's action PendingIntents
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            "${entryId}_action_dismiss".hashCode(),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val takenPendingIntent = PendingIntent.getBroadcast(
            context,
            "${entryId}_action_taken".hashCode(),
            takenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            "${entryId}_action_snooze".hashCode(),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alternateSnoozePendingIntent = PendingIntent.getBroadcast(
            context,
            "${entryId}_action_alt_snooze".hashCode(),
            alternateSnoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        // Guard: Honor profile lockscreen details setting; fallback to global preference only if profile is absent (#BUG-LOCKSCREEN-MULTIUSER)
        val effectiveAllowLockscreen = if (targetUser != null) {
            targetUser.lockscreenDetailsEnabled
        } else {
            allowLockscreenDetails && prefs.getBoolean("lockscreen_details_enabled", true)
        }

        // Full screen alarm intent
        val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            putExtra(EXTRA_ENTRY_ID, entryId)
            if (entryIds != null) {
                putStringArrayListExtra(EXTRA_ENTRY_IDS, entryIds)
            }
            putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (medicineNames != null) {
                putStringArrayListExtra(EXTRA_MEDICINE_NAMES, medicineNames)
            }
            putExtra(EXTRA_SCHEDULED_TIME, scheduledTime ?: "")
            putExtra(EXTRA_IS_INTAKE_REALERT, isIntakeReAlert)
            putExtra("allow_lockscreen_details", effectiveAllowLockscreen)
            // Guard: Pass user's configured snooze duration to AlarmActivity so UI defaults correctly on first composition frame (#113)
            putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            // Guard: Pass user ID to AlarmActivity to ensure multi-profile alarms isolate cohorts without cross-patient data leakage (#BUG-MULTIUSER-ALARM-MERGE)
            userId?.let { putExtra(EXTRA_USER_ID, it) }
        }

        // Android 14+ background activity start options for PendingIntent creation and dispatch
        // Guard: Use MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS on API 36+ (targetSdk 36) and _ALLOWED on API 34-35 so fullScreenIntent can launch AlarmActivity from background
        val creatorOptionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val startMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            android.app.ActivityOptions.makeBasic().apply {
                setPendingIntentCreatorBackgroundActivityStartMode(startMode)
            }.toBundle()
        } else {
            null
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            "${entryId}_fullscreen".hashCode(),
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            creatorOptionsBundle
        )

        // Guard: Interrupt unlocked screens (e.g. home screen) via full-screen AlarmActivity whenever Display Over Other Apps permission is granted; fall back to heads-up notification when permission is absent (#BUG-HOMESCREEN-FULLSCREEN-ALARM)
        if (!isUpdateOnly && isAlarmMode) {
            val canOverlay = com.example.dosezy.utils.NotificationUtils.canDrawOverlays(context)
            if (canOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    val senderMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    } else {
                        @Suppress("DEPRECATION")
                        android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
                    val senderOptions = android.app.ActivityOptions.makeBasic().apply {
                        setPendingIntentBackgroundActivityStartMode(senderMode)
                    }.toBundle()
                    // Guard: On Android 14-16 bare startActivity() is silently dropped by BAL without throwing; explicitly opt in via fullScreenPendingIntent.send() when overlay permission is granted
                    fullScreenPendingIntent.send(context, 0, null, null, null, null, senderOptions)
                } catch (sendEx: Exception) {
                    Log.w(TAG, "fullScreenPendingIntent.send failed; falling back to startActivity", sendEx)
                    try {
                        context.startActivity(alarmIntent)
                    } catch (e: Exception) {
                        Log.w(TAG, "Direct startActivity blocked or failed", e)
                    }
                }
            } else if (canOverlay || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                try {
                    context.startActivity(alarmIntent)
                } catch (e: Exception) {
                    Log.w(TAG, "Direct startActivity blocked or failed; attempting PendingIntent fallback", e)
                    if (canOverlay) {
                        try {
                            fullScreenPendingIntent.send()
                        } catch (sendEx: Exception) {
                            Log.e(TAG, "Could not start AlarmActivity via fullScreenPendingIntent fallback", sendEx)
                        }
                    }
                }
            }
        }

        val baseTitle = if (isIntakeReAlert) {
            localizedContext.getString(R.string.notif_intake_realert_title)
        } else if (isNagging) {
            localizedContext.getString(R.string.notif_nagging_title, primaryMedLabel)
        } else if (effectiveDetails.size > 1) {
            localizedContext.getString(R.string.alarm_medication_reminder_multi, effectiveDetails.size)
        } else {
            localizedContext.getString(R.string.alarm_medication_reminder)
        }
        // Guard: Include patient name in notification shade title for reminders so multi-profile users immediately recognize who the alarm is for (#BUG-MULTIUSER-NOTIF-TITLE)
        val notificationTitle = if (patientName != null && !isIntakeReAlert) "$baseTitle \u2022 $patientName" else baseTitle

        val notificationText = if (isIntakeReAlert) {
            localizedContext.getString(R.string.notif_intake_realert_desc, primaryMedLabel)
        } else if (isNagging) {
            // Guard: If maxNagging <= 0 (continuous), format without upper bound; otherwise show current/max (#119)
            if (maxNagging <= 0) {
                localizedContext.getString(R.string.notif_nagging_text_continuous, naggingCount, scheduledTime ?: "")
            } else {
                localizedContext.getString(R.string.notif_nagging_text, naggingCount, maxNagging, scheduledTime ?: "")
            }
        } else if (effectiveDetails.size == 1) {
            "$primaryMedLabel • $scheduledTimeStr"
        } else {
            val summary = effectiveDetails.joinToString(", ") { (name, dose) ->
                if (dose.isNotEmpty()) "$name ($dose)" else name
            }
            "$summary • $scheduledTimeStr"
        }

        val bigText = if (isIntakeReAlert) {
            buildString {
                append(notificationText)
                append("\n\n")
                effectiveDetails.forEach { (name, dose) ->
                    append("• ").append(name)
                    if (dose.isNotEmpty()) {
                        append(" (").append(dose).append(")")
                    }
                    append("\n")
                }
                append(scheduledTimeStr)
            }.trimEnd()
        } else if (isNagging) {
            notificationText
        } else {
            buildString {
                effectiveDetails.forEach { (name, dose) ->
                    append("• ").append(name)
                    if (dose.isNotEmpty()) {
                        append(" (").append(dose).append(")")
                    }
                    append("\n")
                }
                append(scheduledTimeStr)
            }.trimEnd()
        }

        // Guard: Use monochrome vector small icon and user-selected shade large icon across Android API 24-36 (#184)
        val iconStyle = resolveNotificationIconStyle(context, targetUser)

        val targetChannelId = if (isAlarmMode) CHANNEL_ID else NOTIFICATION_CHANNEL_ID
        val targetPriority = if (isAlarmMode) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH
        val targetCategory = if (isAlarmMode) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER

        // Guard: Silence update-only notifications unconditionally so Notification-style reminders do not re-chime/vibrate on in-app updates
        val notificationBuilder = NotificationCompat.Builder(localizedContext, targetChannelId)
            .apply {
                applyNotificationIcons(this, context, iconStyle)
            }
            .setContentTitle(notificationTitle)
            .setContentText(notificationText)
            .setPriority(targetPriority)
            .setCategory(targetCategory)
            .setAutoCancel(true)
            .apply {
                // Guard: Attach deleteIntent only for alarm-mode notifications so swiping notification-mode reminders does not kill an active AlarmActivity
                if (isAlarmMode) {
                    setDeleteIntent(dismissPendingIntent)
                }
            }
            .setOnlyAlertOnce(isUpdateOnly)
            // Guard: Never call setSilent(true) on active alarms; NotificationCompatBuilder maps mSilent=true to GROUP_ALERT_SUMMARY, which suppresses Heads-Up and fullScreenIntent on Android 12-16
            .setSilent(isUpdateOnly)
            .apply {
                if (isAlarmMode && !isUpdateOnly) {
                    setSound(null)
                    setVibrate(null)
                }
                // Guard: Android 7.0/7.1 (API 24-25) lacks NotificationChannel; set DEFAULT_ALL for notification-mode reminders so sound and vibration fire
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && !isAlarmMode && !isUpdateOnly) {
                    setDefaults(NotificationCompat.DEFAULT_ALL)
                }
            }

        // Guard: Mask sensitive medication names/dosages on lock screen by default to prevent PHI leakage (#HIPAA, #GDPR)
        if (effectiveAllowLockscreen) {
            notificationBuilder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            val publicNotification = NotificationCompat.Builder(localizedContext, targetChannelId)
                .apply {
                    applyNotificationIcons(this, context, iconStyle)
                }
                .setContentTitle(localizedContext.getString(R.string.app_name))
                .setContentText(localizedContext.getString(R.string.notif_generic_lockscreen_reminder))
                .setContentIntent(pendingIntent)
                .setPriority(targetPriority)
                .setCategory(targetCategory)
                .setAutoCancel(true)
                .addAction(
                    getNotificationIcon(Icons.Filled.Snooze),
                    localizedContext.getString(R.string.notif_action_snooze_format, snoozeMinutes),
                    snoozePendingIntent
                )
                .build()
            notificationBuilder.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)
        }

        // Guard: Attach actions and content intent directly to notificationBuilder rather than chaining on if-else expression to avoid syntactic ambiguity
        notificationBuilder
            .setContentIntent(pendingIntent)
            .addAction(
                getNotificationIcon(Icons.Filled.Check),
                localizedContext.getString(R.string.home_action_taken),
                takenPendingIntent
            )
            .addAction(
                getNotificationIcon(Icons.Filled.Snooze),
                localizedContext.getString(R.string.notif_action_snooze_format, snoozeMinutes),
                snoozePendingIntent
            )
            .apply {
                // Guard: Only show alternate snooze duration in notification popup if custom snooze option is enabled
                if (showCustomSnoozeOptions) {
                    addAction(
                        getNotificationIcon(Icons.Filled.Snooze),
                        localizedContext.getString(R.string.notif_action_snooze_format, alternateSnoozeMinutes),
                        alternateSnoozePendingIntent
                    )
                }
            }
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))

        if (!isUpdateOnly && isAlarmMode) {
            notificationBuilder.setFullScreenIntent(fullScreenPendingIntent, true)
        }

        val notification = notificationBuilder.build()

        try {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(entryId.hashCode(), notification)
            Log.d(TAG, "Showing reminder notification (isAlarm=$isAlarmMode) for: $medicineName")
        } catch (e: Exception) {
            Log.e(TAG, "Could not post alarm notification", e)
        }
    }

    // Guard: Post gentle notification when minimum dosing interval for PRN medicine has passed (#142)
    fun showPrnEligibleNotification(
        context: Context,
        medicineId: String,
        medicineName: String,
        intervalHours: Int,
        userId: String?
    ) {
        val targetUser = userId?.let {
            try {
                kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                    kotlinx.coroutines.withTimeoutOrNull(500L) {
                        DosezyDatabase.getInstance(context).userDao().getUserByIdDirect(it)
                    }
                }
            } catch (_: Exception) { null }
        }
        val userLang = targetUser?.language ?: com.example.dosezy.utils.LocaleHelper.getSavedLanguage(context)
        val localizedContext = com.example.dosezy.utils.LocaleHelper.updateContextLocale(context, userLang)
        createNotificationChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            userId?.let { putExtra("switch_to_user_id", it) }
            putExtra("fragment", "home")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            (medicineId + "_prn_click").hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val iconStyle = resolveNotificationIconStyle(context, targetUser)

        val title = localizedContext.getString(R.string.prn_eligible_notification_title)
        val body = if (intervalHours > 0) {
            localizedContext.getString(R.string.prn_eligible_notification_body, intervalHours, medicineName)
        } else {
            localizedContext.getString(R.string.prn_eligible_notification_body_generic, medicineName)
        }

        val allowLockscreen = targetUser?.lockscreenDetailsEnabled
            ?: context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .getBoolean("lockscreen_details_enabled", true)

        val notificationBuilder = NotificationCompat.Builder(localizedContext, PRN_ELIGIBLE_CHANNEL_ID)
            .apply {
                applyNotificationIcons(this, context, iconStyle)
            }
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .apply {
                // Guard: Android 7.0/7.1 (API 24-25) lacks NotificationChannel; enable default sound and vibration for PRN alerts
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    setDefaults(NotificationCompat.DEFAULT_ALL)
                }
            }

        // Guard: Respect lockscreenDetailsEnabled so PRN medicine names are hidden when lockscreen privacy is active
        if (allowLockscreen) {
            notificationBuilder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        } else {
            val publicNotification = NotificationCompat.Builder(localizedContext, PRN_ELIGIBLE_CHANNEL_ID)
                .apply {
                    applyNotificationIcons(this, context, iconStyle)
                }
                .setContentTitle(localizedContext.getString(R.string.app_name))
                .setContentText(localizedContext.getString(R.string.notif_generic_lockscreen_reminder))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()
            notificationBuilder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicNotification)
        }
        val notification = notificationBuilder.build()

        try {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify((medicineId + "_prn_eligible").hashCode(), notification)
            Log.d(TAG, "Showing PRN eligible notification for: $medicineName")
        } catch (e: Exception) {
            Log.e(TAG, "Could not post PRN eligible notification", e)
        }
    }



    private suspend fun rescheduleAllAlarms(context: Context) {
        rescheduleAllAlarmsGlobal(context)
    }

    // Helper function to convert Compose icons to NotificationCompat.Action
    private fun getNotificationIcon(icon: androidx.compose.ui.graphics.vector.ImageVector): Int {
        // Using different built-in system icons for the actions
        return when (icon) {
            Icons.Filled.Check -> android.R.drawable.checkbox_on_background
            Icons.Filled.Snooze -> android.R.drawable.ic_lock_idle_alarm
            else -> android.R.drawable.ic_dialog_info
        }
    }
}