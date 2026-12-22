/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.converters.Converters
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Cross-version upgrade alarm continuity tests verifying that upgrading from any historical release
 * DB (v2.5.7 DB 16 through v2.5.13 DB 22 -> v2.5.14 DB 23) + MY_PACKAGE_REPLACED reschedules all
 * active multi-profile alarms, preserves snooze and safeguard alarms, and excludes archived meds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrossVersionAlarmUpgradeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val converters = Converters()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        DosezyDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    companion object {
        // Key release schema versions: v2.5.7(16), v2.5.10(17), v2.5.11(19), v2.5.12(20), v2.5.13(22)
        val RELEASE_DB_VERSIONS = listOf(16, 17, 19, 20, 22)
    }

    @Test
    fun upgradeFromAllRecentReleases_reschedulesActiveAlarmsSnoozesAndSafeguardsWithoutDropping() = runBlocking {
        for (startVersion in RELEASE_DB_VERSIONS) {
            verifyAlarmContinuityOnUpgrade(startVersion)
        }
    }

    private suspend fun verifyAlarmContinuityOnUpgrade(startVersion: Int) {
        val dbName = "alarm_upgrade_v${startVersion}_to_23.db"
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        val coordPrefs = context.getSharedPreferences(AlarmScheduler.PREFS_COORDINATION, Context.MODE_PRIVATE)
        val safeguardPrefs = context.getSharedPreferences("dosezy_intake_safeguard", Context.MODE_PRIVATE)

        context.deleteDatabase(dbName)
        coordPrefs.edit().clear().commit()
        safeguardPrefs.edit().clear().commit()
        DosezyDatabase.setInstance(null)

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        val futureSlotPrimary = now.plusHours(2)
        val futureSlotSecondary = now.plusHours(4)
        val snoozedPastSlot = now.minusMinutes(25)
        val archivedFutureSlot = now.plusHours(5)

        try {
            // 1. Seed legacy DB using the historical version's exact schema
            helper.createDatabase(dbName, startVersion).apply {
                execSQL("PRAGMA foreign_keys = ON;")
                seedAlarmUpgradeScenario(
                    db = this,
                    version = startVersion,
                    futureSlotPrimary = futureSlotPrimary,
                    futureSlotSecondary = futureSlotSecondary,
                    snoozedPastSlot = snoozedPastSlot,
                    archivedFutureSlot = archivedFutureSlot
                )
                close()
            }

            // 2. Seed persisted snooze group + active Intake Safeguard countdown created pre-upgrade
            val snoozeTriggerMillis = System.currentTimeMillis() + 600_000L
            coordPrefs.edit()
                .putString("snooze_group_ids_entry_snoozed", "entry_snoozed")
                .putString("snooze_group_names_entry_snoozed", "Atorvastatin")
                .putLong("snooze_group_trigger_entry_snoozed", snoozeTriggerMillis)
                .putString("snooze_group_user_entry_snoozed", "u_primary")
                .putString("snooze_member_entry_snoozed", "entry_snoozed")
                .commit()

            val safeguardTargetMillis = System.currentTimeMillis() + 180_000L
            safeguardPrefs.edit()
                .putString("entry_id", "entry_safeguard")
                .putString("entry_ids", "entry_safeguard")
                .putString("med_name", "Insulin")
                .putString("med_names", "Insulin")
                .putString("scheduled_time", "08:00 AM")
                .putLong("start_time", System.currentTimeMillis() - 10_000L)
                .putLong("target_time", safeguardTargetMillis)
                .putInt("duration_sec", 190)
                .putString("user_id", "u_primary")
                .commit()

            // 3. Migrate DB to current v23 schema and inject into DosezyDatabase singleton
            helper.runMigrationsAndValidate(dbName, 23, true, *DosezyDatabase.ALL_MIGRATIONS).close()

            val upgradedDb = Room.databaseBuilder(context, DosezyDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .addMigrations(*DosezyDatabase.ALL_MIGRATIONS)
                .build()
            DosezyDatabase.setInstance(upgradedDb)

            try {
                // Simulate OS clearing AlarmManager alarms across package replacement before rescheduling
                shadowAlarmManager.scheduledAlarms.toList().forEach { scheduled ->
                    scheduled.operation?.let { alarmManager.cancel(it) }
                }

                // 4. Verify MY_PACKAGE_REPLACED allowlist and invoke full post-upgrade alarm recovery path
                assertTrue(
                    "SystemBootAlarmReceiver must handle ACTION_MY_PACKAGE_REPLACED",
                    Intent.ACTION_MY_PACKAGE_REPLACED in SystemBootAlarmReceiver.ALLOWED_SYSTEM_ACTIONS
                )
                MedicineAlarmReceiver.rescheduleAllAlarmsGlobal(context)

                // 5. Assert every non-archived future cohort alarm across ALL profiles is re-armed
                val primaryKey = "u_primary_${futureSlotPrimary}"
                val primaryPi = PendingIntent.getBroadcast(
                    context,
                    primaryKey.hashCode(),
                    Intent(context, MedicineAlarmReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                assertNotNull("Primary user alarm dropped after v$startVersion -> v23 upgrade", primaryPi)

                val secondaryKey = "u_secondary_${futureSlotSecondary}"
                val secondaryPi = PendingIntent.getBroadcast(
                    context,
                    secondaryKey.hashCode(),
                    Intent(context, MedicineAlarmReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                assertNotNull("Secondary user alarm dropped after v$startVersion -> v23 upgrade", secondaryPi)

                // 6. Archived medication must NOT get a scheduled alarm after upgrade
                val archivedKey = "u_primary_${archivedFutureSlot}"
                val archivedPi = PendingIntent.getBroadcast(
                    context,
                    archivedKey.hashCode(),
                    Intent(context, MedicineAlarmReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                assertNull("Archived medicine alarm should never be armed after v$startVersion -> v23 upgrade", archivedPi)

                // 7. Persisted snooze alarm and Intake Safeguard alarm must both be re-armed in AlarmManager
                val snoozePi = PendingIntent.getBroadcast(
                    context,
                    "entry_snoozed".hashCode() + 1000,
                    Intent(context, MedicineAlarmReceiver::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                assertNotNull("Persisted snooze alarm dropped after v$startVersion -> v23 upgrade", snoozePi)

                val scheduledTriggerTimes = shadowAlarmManager.scheduledAlarms.map { it.triggerAtTime }
                val expectedPrimaryTrigger = futureSlotPrimary.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                assertTrue(
                    "AlarmManager must contain primary slot trigger after v$startVersion -> v23 upgrade",
                    scheduledTriggerTimes.any { kotlin.math.abs(it - expectedPrimaryTrigger) < 2_000L }
                )
                assertTrue(
                    "AlarmManager must contain safeguard realert trigger after v$startVersion -> v23 upgrade",
                    scheduledTriggerTimes.any { kotlin.math.abs(it - safeguardTargetMillis) < 2_000L }
                )
                assertFalse(
                    "IntakeSafeguardManager active state must remain active before target expiry",
                    IntakeSafeguardManager.activeCountdown.value == null
                )
            } finally {
                IntakeSafeguardManager.cancelCountdown(context, restoreReminderIfPending = false)
                DosezyDatabase.setInstance(null)
                upgradedDb.close()
            }
        } finally {
            coordPrefs.edit().clear().commit()
            safeguardPrefs.edit().clear().commit()
            context.deleteDatabase(dbName)
        }
    }

    private fun seedAlarmUpgradeScenario(
        db: SupportSQLiteDatabase,
        version: Int,
        futureSlotPrimary: LocalDateTime,
        futureSlotSecondary: LocalDateTime,
        snoozedPastSlot: LocalDateTime,
        archivedFutureSlot: LocalDateTime
    ) {
        insertFiltered(
            db,
            "users",
            ContentValues().apply {
                put("userId", "u_primary")
                put("fullName", "Primary User")
                put("age", 55)
                put("gender", "FEMALE")
                put("contactNumber", "+15550201")
                put("isCurrentUser", 1)
                put("theme", "SYSTEM")
                put("timeFormat", "HOUR_12")
                put("language", "ENGLISH")
                put("considerLateAfter", if (version <= 20) 1 else 60)
                put("considerMissedAfter", if (version <= 20) 4 else 240)
                put("snoozeDuration", 10)
                put("naggingRemindersEnabled", 1)
                put("naggingIntervalMinutes", 5)
                put("naggingMaxRepeats", 3)
                put("alarmSound", "SYSTEM_DEFAULT")
                put("alarmDurationSeconds", 30)
                put("allowDoseSkipping", 1)
                put("allowCustomDoseTime", 1)
                put("hideAddMedicineNavButton", 0)
                put("allowDoseUndo", 1)
                put("allowDoseNotes", 1)
                put("promptDoseNotes", 0)
                put("slideActionsEnabled", 1)
                put("timelineModeEnabled", 0)
                put("thickerCalendarDayHighlight", 0)
                put("intakeSafeguardEnabled", 1)
                put("intakeCountdownSeconds", 180)
                put("lockscreenDetailsEnabled", 1)
                put("customSnoozePopupEnabled", 0)
                put("reminderType", "ALARM")
                put("slotRollupEnabled", 0)
            }
        )

        insertFiltered(
            db,
            "users",
            ContentValues().apply {
                put("userId", "u_secondary")
                put("fullName", "Secondary User")
                put("age", 30)
                put("gender", "MALE")
                put("contactNumber", "+15550202")
                put("isCurrentUser", 0)
                put("theme", "SYSTEM")
                put("timeFormat", "HOUR_24")
                put("language", "ENGLISH")
                put("considerLateAfter", 30)
                put("considerMissedAfter", 120)
                put("snoozeDuration", 10)
                put("naggingRemindersEnabled", 0)
                put("naggingIntervalMinutes", 5)
                put("naggingMaxRepeats", 3)
                put("alarmSound", "SYSTEM_DEFAULT")
                put("alarmDurationSeconds", 0)
                put("allowDoseSkipping", 0)
                put("allowCustomDoseTime", 0)
                put("hideAddMedicineNavButton", 0)
                put("allowDoseUndo", 0)
                put("allowDoseNotes", 0)
                put("promptDoseNotes", 0)
                put("slideActionsEnabled", 1)
                put("timelineModeEnabled", 0)
                put("thickerCalendarDayHighlight", 0)
                put("intakeSafeguardEnabled", 0)
                put("intakeCountdownSeconds", 120)
                put("lockscreenDetailsEnabled", 1)
                put("customSnoozePopupEnabled", 0)
                put("reminderType", "ALARM")
                put("slotRollupEnabled", 0)
            }
        )

        val freqJson = converters.fromFrequency(Frequency(FrequencyPattern.DAILY))
        val startDateMillis = converters.fromLocalDate(LocalDate.now().minusDays(2))

        insertFiltered(
            db,
            "medicines",
            ContentValues().apply {
                put("medicineId", "med_primary")
                put("userId", "u_primary")
                put("medicationName", "Atorvastatin")
                put("dosage", 20.0)
                put("dosageUnit", "MG")
                put("timesPerDay", 1)
                put("frequency", freqJson)
                put("scheduledTimes", converters.fromLocalTimeList(listOf(futureSlotPrimary.toLocalTime())))
                put("autoDeductOnTake", 1)
                put("pillShape", "ROUND")
                put("pillColor", "#1193D4")
                put("startDate", startDateMillis)
                put("isArchived", 0)
                put("reminderType", "ALARM")
            }
        )

        insertFiltered(
            db,
            "medicines",
            ContentValues().apply {
                put("medicineId", "med_secondary")
                put("userId", "u_secondary")
                put("medicationName", "Vitamin D")
                put("dosage", 1.0)
                put("dosageUnit", "CAPSULE")
                put("timesPerDay", 1)
                put("frequency", freqJson)
                put("scheduledTimes", converters.fromLocalTimeList(listOf(futureSlotSecondary.toLocalTime())))
                put("autoDeductOnTake", 1)
                put("pillShape", "CAPSULE")
                put("pillColor", "#F59E0B")
                put("startDate", startDateMillis)
                put("isArchived", 0)
                put("reminderType", "NOTIFICATION")
            }
        )

        insertFiltered(
            db,
            "medicines",
            ContentValues().apply {
                put("medicineId", "med_archived")
                put("userId", "u_primary")
                put("medicationName", "ArchivedMed")
                put("dosage", 10.0)
                put("dosageUnit", "MG")
                put("timesPerDay", 1)
                put("frequency", freqJson)
                put("scheduledTimes", converters.fromLocalTimeList(listOf(archivedFutureSlot.toLocalTime())))
                put("autoDeductOnTake", 1)
                put("pillShape", "ROUND")
                put("pillColor", "#64748B")
                put("startDate", startDateMillis)
                put("isArchived", 1)
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_primary_future")
                put("userId", "u_primary")
                put("medicineId", "med_primary")
                put("scheduledDateTime", converters.fromLocalDateTime(futureSlotPrimary))
                put("status", "PENDING")
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_secondary_future")
                put("userId", "u_secondary")
                put("medicineId", "med_secondary")
                put("scheduledDateTime", converters.fromLocalDateTime(futureSlotSecondary))
                put("status", "PENDING")
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_snoozed")
                put("userId", "u_primary")
                put("medicineId", "med_primary")
                put("scheduledDateTime", converters.fromLocalDateTime(snoozedPastSlot))
                put("status", "PENDING")
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_safeguard")
                put("userId", "u_primary")
                put("medicineId", "med_primary")
                put("scheduledDateTime", converters.fromLocalDateTime(snoozedPastSlot.plusMinutes(20)))
                put("status", "PENDING")
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_archived_future")
                put("userId", "u_primary")
                put("medicineId", "med_archived")
                put("scheduledDateTime", converters.fromLocalDateTime(archivedFutureSlot))
                put("status", "PENDING")
            }
        )
    }

    private fun insertFiltered(db: SupportSQLiteDatabase, table: String, values: ContentValues) {
        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                columns.add(cursor.getString(nameIdx))
            }
        }
        val filtered = ContentValues()
        for (key in values.keySet()) {
            if (key in columns) {
                when (val v = values.get(key)) {
                    is String -> filtered.put(key, v)
                    is Int -> filtered.put(key, v)
                    is Long -> filtered.put(key, v)
                    is Double -> filtered.put(key, v)
                    is Float -> filtered.put(key, v)
                    is Boolean -> filtered.put(key, if (v) 1 else 0)
                    null -> filtered.putNull(key)
                }
            }
        }
        db.insert(table, SQLiteDatabase.CONFLICT_ABORT, filtered)
    }

    @Test
    fun rescheduleAllAlarmsGlobal_restoresPendingPrnEligibleNotification() = kotlinx.coroutines.runBlocking {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        DosezyDatabase.setInstance(db)
        val shadowAlarmManager = org.robolectric.Shadows.shadowOf(
            context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        )

        try {
            val user = com.example.dosezy.data.model.User(
                userId = "u_prn_boot",
                fullName = "PRN User",
                age = 40,
                gender = com.example.dosezy.data.model.Gender.MALE,
                contactNumber = "",
                isCurrentUser = true
            )
            db.userDao().insertUser(user)
            val prnMed = com.example.dosezy.data.model.Medicine(
                medicineId = "med_prn_restore",
                userId = user.userId,
                medicationName = "Ibuprofen",
                dosage = 1.0,
                dosageUnit = com.example.dosezy.data.model.DosageUnit.TABLET,
                timesPerDay = 0,
                frequency = com.example.dosezy.data.model.Frequency(
                    pattern = com.example.dosezy.data.model.FrequencyPattern.AS_NEEDED,
                    asNeededIntervalHours = 6,
                    asNeededNotifyEligible = true
                ),
                scheduledTimes = emptyList()
            )
            db.medicineDao().insertMedicine(prnMed)
            val takenTime = LocalDateTime.now().minusHours(1)
            db.scheduleDao().insertScheduleEntry(
                com.example.dosezy.data.model.ScheduleEntry(
                    entryId = "PRN_boot_1",
                    userId = user.userId,
                    medicineId = prnMed.medicineId,
                    scheduledDateTime = takenTime,
                    status = com.example.dosezy.data.model.MedicationStatus.TAKEN_ON_TIME,
                    takenAt = takenTime
                )
            )

            MedicineAlarmReceiver.rescheduleAllAlarmsGlobal(context)

            val prnAlarm = shadowAlarmManager.scheduledAlarms.firstOrNull { scheduled ->
                val intent = org.robolectric.Shadows.shadowOf(scheduled.operation).savedIntent
                intent.action == MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT &&
                    intent.getStringExtra(MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_ID) == prnMed.medicineId
            }
            assertNotNull("Pending PRN eligible notification must be restored across boot/package replace", prnAlarm)
        } finally {
            DosezyDatabase.setInstance(null)
            db.close()
        }
    }
}
