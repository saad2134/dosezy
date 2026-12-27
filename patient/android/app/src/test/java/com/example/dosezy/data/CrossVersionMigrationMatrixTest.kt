/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.dosezy.data.converters.Converters
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.WeekendDays
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Automated cross-version Room upgrade tests covering every exported historical database schema
 * (v4 through v22 -> v23, plus intermediate release-to-release hops) against the exact exported
 * Room schemas so upgrades never drop patient data, corrupt foreign keys, or crash on startup.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrossVersionMigrationMatrixTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val converters = Converters()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        DosezyDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    companion object {
        // Every historical schema version exported from git release history
        val ALL_HISTORICAL_VERSIONS = listOf(
            4, 5, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28
        )

        // Release-to-release upgrade hops: (oldDbVersion, targetDbVersion, releaseLabel)
        val RELEASE_HOPS = listOf(
            Triple(16, 20, "v2.5.7 -> v2.5.12"),
            Triple(16, 22, "v2.5.7 -> v2.5.13"),
            Triple(16, 23, "v2.5.7 -> v2.5.14"),
            Triple(16, 25, "v2.5.7 -> v2.5.15-dev"),
            Triple(16, 29, "v2.5.7 -> v2.5.15"),
            Triple(17, 23, "v2.5.10 -> v2.5.14"),
            Triple(19, 22, "v2.5.11 -> v2.5.13"),
            Triple(19, 23, "v2.5.11 -> v2.5.14"),
            Triple(20, 23, "v2.5.12 -> v2.5.14"),
            Triple(22, 23, "v2.5.13 -> v2.5.14"),
            Triple(23, 29, "v2.5.14 -> v2.5.15"),
            Triple(24, 29, "v2.5.14+ -> v2.5.15"),
            Triple(25, 29, "v2.5.15-alpha -> v2.5.15"),
            Triple(26, 29, "v2.5.15-beta -> v2.5.15"),
            Triple(27, 29, "v2.5.15-rc -> v2.5.15"),
            Triple(28, 29, "v2.5.15-v28 -> v2.5.15")
        )
    }

    @Test
    fun upgradeAllHistoricalVersionsToV29_preservesAllDataAndForeignKeys() = runBlocking {
        for (startVersion in ALL_HISTORICAL_VERSIONS) {
            verifyUpgradePath(startVersion = startVersion, targetVersion = 29)
        }
    }

    @Test
    fun upgradeReleaseToReleaseHops_validateSchemaAndDataIntegrity() = runBlocking {
        for ((startVersion, endVersion, label) in RELEASE_HOPS) {
            try {
                verifyUpgradePath(startVersion = startVersion, targetVersion = endVersion)
            } catch (t: Throwable) {
                throw AssertionError("Release upgrade path failed for $label (DB $startVersion -> $endVersion): ${t.message}", t)
            }
        }
    }

    private suspend fun verifyUpgradePath(startVersion: Int, targetVersion: Int) {
        val dbName = "cross_version_${startVersion}_to_${targetVersion}.db"
        instrumentation.targetContext.deleteDatabase(dbName)

        try {
            // Step 1: Create authentic historical DB using exported Room schema and seed realistic multi-profile data
            helper.createDatabase(dbName, startVersion).apply {
                execSQL("PRAGMA foreign_keys = ON;")
                seedHistoricalPatientData(this, startVersion)
                close()
            }

            // Step 2: Run full chained Room migrations and verify identity hash + columns + indices + foreign keys
            val migratedDb = helper.runMigrationsAndValidate(
                dbName,
                targetVersion,
                true,
                *DosezyDatabase.ALL_MIGRATIONS
            )

            migratedDb.use { db ->
                assertNoForeignKeyViolations(db, startVersion, targetVersion)
                assertEquals("Primary and secondary users must survive v$startVersion -> v$targetVersion", 2, countRows(db, "users"))
                assertEquals("Active and archived medicines must survive v$startVersion -> v$targetVersion", 2, countRows(db, "medicines"))
                assertEquals("Taken and pending schedule entries must survive v$startVersion -> v$targetVersion", 2, countRows(db, "schedule_entries"))
            }

            // Step 3: When target is current schema (v29), open via real Room + DAOs + TypeConverters
            if (targetVersion == 29) {
                val roomDb = Room.databaseBuilder(
                    instrumentation.targetContext,
                    DosezyDatabase::class.java,
                    dbName
                )
                    .allowMainThreadQueries()
                    .addMigrations(*DosezyDatabase.ALL_MIGRATIONS)
                    .build()

                try {
                    val primaryUser = roomDb.userDao().getUserByIdDirect("u_primary")
                    assertNotNull("Primary user missing after v$startVersion -> v23", primaryUser)
                    assertEquals("Amina Patient", primaryUser!!.fullName)
                    assertFalse("slotRollupEnabled must default false for safety", primaryUser.slotRollupEnabled)
                    assertFalse("allowDoseAdjustment must default false for clinical safety", primaryUser.allowDoseAdjustment)
                    assertEquals(WeekendDays.SYSTEM, primaryUser.weekendDays)
                    assertEquals(ReminderType.ALARM, primaryUser.reminderType)

                    if (startVersion <= 20) {
                        // Guard: MIGRATION_20_21 converts legacy hours (< 15) to minutes while keeping >= 15 unchanged
                        assertEquals(120, primaryUser.considerLateAfter)
                        assertEquals(240, primaryUser.considerMissedAfter)
                    }

                    val secondaryUser = roomDb.userDao().getUserByIdDirect("u_secondary")
                    assertNotNull("Secondary user missing after v$startVersion -> v23", secondaryUser)
                    assertEquals(30, secondaryUser!!.considerLateAfter)

                    val activeMed = roomDb.medicineDao().getMedicineByIdDirect("med_active")
                    assertNotNull("Active medicine missing after v$startVersion -> v23", activeMed)
                    assertEquals("Metformin", activeMed!!.medicationName)
                    assertEquals(500.0, activeMed.dosage, 0.001)
                    assertEquals(DosageUnit.MG, activeMed.dosageUnit)
                    assertEquals(2, activeMed.scheduledTimes.size)
                    assertFalse(activeMed.isArchived)
                    if (startVersion >= 5) {
                        assertEquals(24.0, activeMed.currentStock!!, 0.001)
                        assertEquals(5.0, activeMed.refillThreshold!!, 0.001)
                    }

                    val archivedMed = roomDb.medicineDao().getMedicineByIdDirect("med_archived")
                    assertNotNull("Archived medicine missing after v$startVersion -> v23", archivedMed)
                    assertEquals(startVersion >= 8, archivedMed!!.isArchived)

                    val pendingEntry = roomDb.scheduleDao().getScheduleEntryById("entry_pending")
                    assertNotNull("Pending entry missing after v$startVersion -> v23", pendingEntry)
                    assertEquals(MedicationStatus.PENDING, pendingEntry!!.status)

                    val takenEntry = roomDb.scheduleDao().getScheduleEntryById("entry_taken")
                    assertNotNull("Taken history entry missing after v$startVersion -> v29", takenEntry)
                    assertEquals(MedicationStatus.TAKEN_ON_TIME, takenEntry!!.status)
                    assertNotNull(takenEntry.takenAt)

                    val sharedPool = com.example.dosezy.data.model.SharedStock(
                        sharedStockId = "mig_shared_${startVersion}",
                        name = "Shared Stock",
                        medicationName = activeMed.medicationName,
                        createdByUserId = primaryUser.userId,
                        createdByName = primaryUser.fullName,
                        currentStock = 24.0,
                        refillThreshold = 5.0
                    )
                    roomDb.sharedStockDao().insertSharedStock(sharedPool)
                    roomDb.medicineDao().updateMedicine(activeMed.copy(sharedStockId = sharedPool.sharedStockId))
                    assertEquals(sharedPool.sharedStockId, roomDb.medicineDao().getMedicineByIdDirect("med_active")!!.sharedStockId)
                } finally {
                    roomDb.close()
                }
            }
        } finally {
            instrumentation.targetContext.deleteDatabase(dbName)
        }
    }

    private fun seedHistoricalPatientData(db: SupportSQLiteDatabase, version: Int) {
        val lateHoursOrMinutesPrimary = if (version <= 20) 2 else 120
        val missedHoursOrMinutesPrimary = if (version <= 20) 4 else 240

        insertFiltered(
            db,
            "users",
            ContentValues().apply {
                put("userId", "u_primary")
                put("fullName", "Amina Patient")
                put("age", 62)
                put("gender", "FEMALE")
                put("contactNumber", "+15550101")
                put("isCurrentUser", 1)
                put("theme", "SYSTEM")
                put("timeFormat", "HOUR_12")
                put("language", "ENGLISH")
                put("considerLateAfter", lateHoursOrMinutesPrimary)
                put("considerMissedAfter", missedHoursOrMinutesPrimary)
                put("snoozeDuration", 10)
                put("allergies", "Penicillin")
                put("medicalConditions", "Type 2 Diabetes")
                put("naggingRemindersEnabled", 1)
                put("naggingIntervalMinutes", 5)
                put("naggingMaxRepeats", 3)
                put("alarmSound", "SYSTEM_DEFAULT")
                put("alarmDurationSeconds", 30)
                put("allowDoseSkipping", 1)
                put("allowCustomDoseTime", 1)
                put("allowDoseAdjustment", 0)
                put("hideAddMedicineNavButton", 0)
                put("allowDoseUndo", 1)
                put("allowDoseNotes", 1)
                put("promptDoseNotes", 0)
                put("slideActionsEnabled", 1)
                put("timelineModeEnabled", 1)
                put("thickerCalendarDayHighlight", 0)
                put("intakeSafeguardEnabled", 1)
                put("intakeCountdownSeconds", 120)
                put("lockscreenDetailsEnabled", 1)
                put("customSnoozePopupEnabled", 1)
                put("reminderType", "ALARM")
                put("slotRollupEnabled", 0)
                put("notificationIconStyle", "DEFAULT")
                put("weekendDays", "SYSTEM")
            }
        )

        insertFiltered(
            db,
            "users",
            ContentValues().apply {
                put("userId", "u_secondary")
                put("fullName", "Omar Care")
                put("age", 34)
                put("gender", "MALE")
                put("contactNumber", "+15550102")
                put("isCurrentUser", 0)
                put("theme", "LIGHT")
                put("timeFormat", "HOUR_24")
                put("language", "ENGLISH")
                put("considerLateAfter", 30)
                put("considerMissedAfter", 90)
                put("snoozeDuration", 15)
                put("naggingRemindersEnabled", 0)
                put("naggingIntervalMinutes", 5)
                put("naggingMaxRepeats", 3)
                put("alarmSound", "SYSTEM_DEFAULT")
                put("alarmDurationSeconds", 0)
                put("allowDoseSkipping", 0)
                put("allowCustomDoseTime", 0)
                put("allowDoseAdjustment", 0)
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
                put("notificationIconStyle", "DEFAULT")
                put("weekendDays", "SYSTEM")
            }
        )

        val dailyFreqJson = converters.fromFrequency(Frequency(FrequencyPattern.DAILY))
        val timesJson = converters.fromLocalTimeList(listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)))
        val startDateMillis = converters.fromLocalDate(LocalDate.now().minusDays(10))

        insertFiltered(
            db,
            "medicines",
            ContentValues().apply {
                put("medicineId", "med_active")
                put("userId", "u_primary")
                put("medicationName", "Metformin")
                put("dosage", 500.0)
                put("dosageUnit", "MG")
                put("timesPerDay", 2)
                put("frequency", dailyFreqJson)
                put("scheduledTimes", timesJson)
                put("currentStock", 24)
                put("refillThreshold", 5)
                put("autoDeductOnTake", 1)
                put("notes", "With breakfast and dinner")
                put("pillShape", "OVAL")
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
                put("medicineId", "med_archived")
                put("userId", "u_secondary")
                put("medicationName", "Ibuprofen")
                put("dosage", 200.0)
                put("dosageUnit", "MG")
                put("timesPerDay", 1)
                put("frequency", dailyFreqJson)
                put("scheduledTimes", converters.fromLocalTimeList(listOf(LocalTime.of(9, 0))))
                put("currentStock", 10)
                put("refillThreshold", 2)
                put("autoDeductOnTake", 1)
                put("pillShape", "ROUND")
                put("pillColor", "#E11D48")
                put("isArchived", 1)
                put("reminderType", "NOTIFICATION")
            }
        )

        val now = LocalDateTime.now().withSecond(0).withNano(0)
        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_pending")
                put("userId", "u_primary")
                put("medicineId", "med_active")
                put("scheduledDateTime", converters.fromLocalDateTime(now.plusHours(3)))
                put("status", "PENDING")
                put("dosage", 500.0)
            }
        )

        insertFiltered(
            db,
            "schedule_entries",
            ContentValues().apply {
                put("entryId", "entry_taken")
                put("userId", "u_primary")
                put("medicineId", "med_active")
                put("scheduledDateTime", converters.fromLocalDateTime(now.minusHours(4)))
                put("status", "TAKEN_ON_TIME")
                put("takenAt", converters.fromLocalDateTime(now.minusHours(4)))
                put("doseNotes", "Took after meal")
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

    private fun countRows(db: SupportSQLiteDatabase, table: String): Int {
        return db.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
    }

    private fun assertNoForeignKeyViolations(db: SupportSQLiteDatabase, startVersion: Int, targetVersion: Int) {
        db.query("PRAGMA foreign_key_check").use { cursor ->
            assertFalse(
                "Foreign key violations detected after migrating v$startVersion -> v$targetVersion",
                cursor.moveToFirst()
            )
        }
    }
}
