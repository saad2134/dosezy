package com.example.dosezy.data

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.export.ConflictStrategy
import com.example.dosezy.data.export.ImportableProfileSummary
import com.example.dosezy.data.export.ProfileImportDecision
import com.example.dosezy.data.model.AlarmSound
import com.example.dosezy.data.model.DosageUnit
import com.example.dosezy.data.model.Frequency
import com.example.dosezy.data.model.FrequencyPattern
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.Medicine
import com.example.dosezy.data.model.PillShape
import com.example.dosezy.data.model.ScheduleEntry
import com.example.dosezy.data.model.SharedStock
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.MedicineRepository
import com.example.dosezy.data.repository.ScheduleRepository
import com.google.gson.GsonBuilder
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializer
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileInputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseRestoreTransactionAndMigrationTest {

    private lateinit var context: Context
    private lateinit var db: DosezyDatabase
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var backupManager: BackupRestoreManager

    private val testGson = GsonBuilder()
        .registerTypeAdapter(LocalDate::class.java, JsonSerializer<LocalDate> { src, _, _ -> JsonPrimitive(src.toString()) })
        .registerTypeAdapter(LocalTime::class.java, JsonSerializer<LocalTime> { src, _, _ -> JsonPrimitive(src.toString()) })
        .registerTypeAdapter(LocalDateTime::class.java, JsonSerializer<LocalDateTime> { src, _, _ -> JsonPrimitive(src.toString()) })
        .create()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    db.execSQL("PRAGMA foreign_keys = ON;")
                }
            })
            .build()
        scheduleRepository = ScheduleRepository(db)
        backupManager = BackupRestoreManager(context, db, scheduleRepository)
    }

    @After
    fun tearDown() {
        db.close()
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 3: Null-safe & Resilient Backup JSON Parsers
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue3_parseMedicinesFromJson_missingFrequencyAndPrimitives_parsesWithSafeDefaultsWithoutNPE() {
        // Corrupted/legacy medicine JSON missing "frequency" object and primitive fields
        val json = """
            [
              {
                "medicineId": "med_1",
                "userId": "user_1",
                "medicationName": "Metformin"
              }
            ]
        """.trimIndent()

        val parsed = backupManager.parseMedicinesFromJson(json)
        assertEquals(1, parsed.size)
        val med = parsed.first()
        assertEquals("med_1", med.medicineId)
        assertEquals("Metformin", med.medicationName)
        assertEquals(1.0, med.dosage, 0.001) // Defaulted safely
        assertEquals(1, med.timesPerDay) // Defaulted safely
        assertEquals(DosageUnit.TABLET, med.dosageUnit)
        assertEquals(FrequencyPattern.DAILY, med.frequency.pattern) // Defaulted safely
        assertEquals(PillShape.ROUND, med.pillShape)
    }

    @Test
    fun issue3_parseMedicinesFromJson_nullFieldsInFrequency_parsesGracefully() {
        val json = """
            [
              {
                "medicineId": "med_2",
                "userId": "user_1",
                "medicationName": "Atorvastatin",
                "dosage": 20.0,
                "timesPerDay": 1,
                "frequency": {
                  "pattern": "CUSTOM",
                  "selectedDaysOfWeek": [1, 3, null, 5],
                  "daysPerWeek": null
                }
              }
            ]
        """.trimIndent()

        val parsed = backupManager.parseMedicinesFromJson(json)
        assertEquals(1, parsed.size)
        val med = parsed.first()
        assertEquals(FrequencyPattern.CUSTOM, med.frequency.pattern)
        assertEquals(listOf(1, 3, 5), med.frequency.selectedDaysOfWeek)
    }

    @Test
    fun issue3_parseSchedulesFromJson_missingScheduledDateTime_skipsEntryGracefullyWithoutNPE() {
        val json = """
            [
              {
                "entryId": "entry_missing_date",
                "userId": "user_1",
                "medicineId": "med_1",
                "status": "PENDING"
              },
              {
                "entryId": "entry_valid",
                "userId": "user_1",
                "medicineId": "med_1",
                "scheduledDateTime": "2026-10-06T09:00:00",
                "status": "PENDING"
              }
            ]
        """.trimIndent()

        val parsed = backupManager.parseSchedulesFromJson(json)
        // First entry had no scheduledDateTime; should be skipped rather than crashing the loop
        assertEquals(1, parsed.size)
        assertEquals("entry_valid", parsed.first().entryId)
    }

    @Test
    fun issue3_parseUserFromJson_missingEnumsAndFields_parsesWithSafeDefaults() {
        val json = """
            {
              "userId": "user_123",
              "fullName": "Test Subject"
            }
        """.trimIndent()

        val user = backupManager.parseUserFromJson(json)
        assertEquals("user_123", user.userId)
        assertEquals("Test Subject", user.fullName)
        assertEquals(30, user.age)
        assertEquals(Gender.DO_NOT_SPECIFY, user.gender)
        assertEquals(Theme.SYSTEM, user.theme)
        assertEquals(TimeFormat.SYSTEM, user.timeFormat)
        assertEquals(Language.SYSTEM, user.language)
        assertEquals(AlarmSound.SYSTEM_DEFAULT, user.alarmSound)
        assertEquals(true, user.slideActionsEnabled)
        assertEquals(false, user.timelineModeEnabled)
        assertEquals(false, user.thickerCalendarDayHighlight)
        assertEquals(false, user.slotRollupEnabled)
    }

    @Test
    fun issue3_parseUserFromJson_withNewAppearanceAndSlidePreferences() {
        val json = """
            {
              "userId": "user_456",
              "fullName": "Preferences User",
              "slideActionsEnabled": false,
              "timelineModeEnabled": true,
              "thickerCalendarDayHighlight": true,
              "slotRollupEnabled": true
            }
        """.trimIndent()

        val user = backupManager.parseUserFromJson(json)
        assertEquals("user_456", user.userId)
        assertEquals(false, user.slideActionsEnabled)
        assertEquals(true, user.timelineModeEnabled)
        assertEquals(true, user.thickerCalendarDayHighlight)
        assertEquals(true, user.slotRollupEnabled)
    }

    @Test
    fun migration16_17_addsSlideTimelineAndHighlightColumnsWithCorrectDefaults() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_16_17.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN slideActionsEnabled INTEGER NOT NULL DEFAULT 1")
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN timelineModeEnabled INTEGER NOT NULL DEFAULT 0")
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN thickerCalendarDayHighlight INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Test
    fun migration18_19_addsLockscreenAndCustomSnoozeColumnsWithCorrectDefaults() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_18_19.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN lockscreenDetailsEnabled INTEGER NOT NULL DEFAULT 1")
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN customSnoozePopupEnabled INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Test
    fun migration20_21_convertsLateAndMissedHoursToMinutes() {
        // Guard: Migration 20->21 must scale legacy hour values (< 15) to minutes (#119)
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_20_21.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("UPDATE users SET considerLateAfter = considerLateAfter * 60 WHERE considerLateAfter > 0 AND considerLateAfter < 15")
            sqliteDb.execSQL("UPDATE users SET considerMissedAfter = considerMissedAfter * 60 WHERE considerMissedAfter > 0 AND considerMissedAfter < 15")
        }
    }

    @Test
    fun migration21_22_recreatesMedicinesTableWithRealStockColumnsAndPreservesIndex() {
        // Guard: Migration 21->22 recreates medicines table with currentStock and refillThreshold as REAL (#123)
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_21_22.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("PRAGMA foreign_keys = OFF")
            sqliteDb.execSQL("CREATE TABLE IF NOT EXISTS `medicines_new` (`medicineId` TEXT NOT NULL, `userId` TEXT NOT NULL, `medicationName` TEXT NOT NULL, `dosage` REAL NOT NULL, `dosageUnit` TEXT NOT NULL, `timesPerDay` INTEGER NOT NULL, `frequency` TEXT NOT NULL, `scheduledTimes` TEXT NOT NULL, `imageUri` TEXT, `currentStock` REAL, `refillThreshold` REAL, `autoDeductOnTake` INTEGER NOT NULL, `notes` TEXT, `pillShape` TEXT NOT NULL, `pillColor` TEXT NOT NULL, `startDate` INTEGER, `endDate` INTEGER, `durationDays` INTEGER, `isArchived` INTEGER NOT NULL, `customDosages` TEXT, `reminderType` TEXT, PRIMARY KEY(`medicineId`), FOREIGN KEY(`userId`) REFERENCES `users`(`userId`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            sqliteDb.execSQL("INSERT INTO `medicines_new` (`medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, `frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, `notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, `isArchived`, `customDosages`, `reminderType`) SELECT `medicineId`, `userId`, `medicationName`, `dosage`, `dosageUnit`, `timesPerDay`, `frequency`, `scheduledTimes`, `imageUri`, `currentStock`, `refillThreshold`, `autoDeductOnTake`, `notes`, `pillShape`, `pillColor`, `startDate`, `endDate`, `durationDays`, `isArchived`, `customDosages`, `reminderType` FROM `medicines`")
            sqliteDb.execSQL("DROP TABLE `medicines`")
            sqliteDb.execSQL("ALTER TABLE `medicines_new` RENAME TO `medicines`")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_medicines_userId` ON `medicines` (`userId`)")
            sqliteDb.execSQL("PRAGMA foreign_keys = ON")
        }
    }

    @Test
    fun migration21_22_withRealSqliteAndChildForeignKeys_preservesScheduleEntriesWithoutCascadeWipe() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(21) {
                    override fun onCreate(sdb: SupportSQLiteDatabase) {
                        sdb.execSQL("PRAGMA foreign_keys = ON")
                        sdb.execSQL("CREATE TABLE users (userId TEXT NOT NULL PRIMARY KEY, fullName TEXT NOT NULL, age INTEGER NOT NULL, gender TEXT NOT NULL, isCurrentUser INTEGER NOT NULL)")
                        sdb.execSQL("CREATE TABLE medicines (medicineId TEXT NOT NULL, userId TEXT NOT NULL, medicationName TEXT NOT NULL, dosage REAL NOT NULL, dosageUnit TEXT NOT NULL, timesPerDay INTEGER NOT NULL, frequency TEXT NOT NULL, scheduledTimes TEXT NOT NULL, imageUri TEXT, currentStock INTEGER, refillThreshold INTEGER, autoDeductOnTake INTEGER NOT NULL, notes TEXT, pillShape TEXT NOT NULL, pillColor TEXT NOT NULL, startDate INTEGER, endDate INTEGER, durationDays INTEGER, isArchived INTEGER NOT NULL, customDosages TEXT, reminderType TEXT, PRIMARY KEY(medicineId), FOREIGN KEY(userId) REFERENCES users(userId) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        sdb.execSQL("CREATE TABLE schedule_entries (entryId TEXT NOT NULL, userId TEXT NOT NULL, medicineId TEXT NOT NULL, scheduledDateTime INTEGER NOT NULL, status TEXT NOT NULL, takenAt INTEGER, skipReason TEXT, dosage REAL, doseNotes TEXT, PRIMARY KEY(entryId), FOREIGN KEY(userId) REFERENCES users(userId) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(medicineId) REFERENCES medicines(medicineId) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        sdb.execSQL("INSERT INTO users VALUES ('u1', 'Test Patient', 30, 'MALE', 1)")
                        sdb.execSQL("INSERT INTO medicines VALUES ('m1', 'u1', 'Aspirin', 100.0, 'MG', 1, 'DAILY', '08:00', NULL, 30, 5, 1, NULL, 'ROUND', '#1193D4', NULL, NULL, NULL, 0, NULL, 'ALARM')")
                        sdb.execSQL("INSERT INTO schedule_entries VALUES ('s1', 'u1', 'm1', 1700000000000, 'PENDING', NULL, NULL, NULL, NULL)")
                    }
                    override fun onUpgrade(sdb: SupportSQLiteDatabase, oldV: Int, newV: Int) {}
                })
                .build()
        )
        val sdb = helper.writableDatabase
        sdb.execSQL("PRAGMA foreign_keys = ON")

        var cursor = sdb.query("SELECT COUNT(*) FROM schedule_entries")
        cursor.moveToFirst()
        assertEquals(1, cursor.getInt(0))
        cursor.close()

        // Execute migration 21 -> 22
        DosezyDatabase.MIGRATION_21_22.migrate(sdb)

        // Verify that schedule entry was NOT wiped out by cascade delete
        cursor = sdb.query("SELECT COUNT(*) FROM schedule_entries")
        cursor.moveToFirst()
        assertEquals("Schedule entries must survive medicines table recreation without cascade deletion", 1, cursor.getInt(0))
        cursor.close()

        // Verify that stock columns are now REAL and values preserved
        cursor = sdb.query("SELECT currentStock, refillThreshold FROM medicines WHERE medicineId = 'm1'")
        cursor.moveToFirst()
        assertEquals(30.0, cursor.getDouble(0), 0.001)
        assertEquals(5.0, cursor.getDouble(1), 0.001)
        cursor.close()

        sdb.close()
    }

    @Test
    fun migration22_23_addsSlotRollupEnabledColumnToUsersTable() {
        // Guard: Migration 22->23 must alter users table to add slotRollupEnabled with default 0 (#138)
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_22_23.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN slotRollupEnabled INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Test
    fun migration22_23_withRealSqlite_addsColumnAndDefaultsToFalse() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(22) {
                    override fun onCreate(sdb: SupportSQLiteDatabase) {
                        sdb.execSQL("CREATE TABLE users (userId TEXT NOT NULL PRIMARY KEY, fullName TEXT NOT NULL, age INTEGER NOT NULL, gender TEXT NOT NULL, isCurrentUser INTEGER NOT NULL)")
                        sdb.execSQL("INSERT INTO users VALUES ('u1', 'Test Patient', 30, 'MALE', 1)")
                    }
                    override fun onUpgrade(sdb: SupportSQLiteDatabase, oldV: Int, newV: Int) {}
                })
                .build()
        )
        val sdb = helper.writableDatabase
        DosezyDatabase.MIGRATION_22_23.migrate(sdb)

        val cursor = sdb.query("SELECT slotRollupEnabled FROM users WHERE userId = 'u1'")
        cursor.moveToFirst()
        assertEquals("slotRollupEnabled must default to 0 (false) for clinical safety", 0, cursor.getInt(0))
        cursor.close()
        sdb.close()
    }

    @Test
    fun migration23_24_addsPhasesColumnToMedicinesTable() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_23_24.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE medicines ADD COLUMN phases TEXT DEFAULT NULL")
        }
    }

    @Test
    fun migration23_24_withRealSqlite_addsNullablePhasesColumnAndRoundTripsJson() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(23) {
                    override fun onCreate(sdb: SupportSQLiteDatabase) {
                        sdb.execSQL("CREATE TABLE medicines (medicineId TEXT NOT NULL PRIMARY KEY, medicationName TEXT NOT NULL)")
                        sdb.execSQL("INSERT INTO medicines VALUES ('m1', 'Prednisone')")
                    }
                    override fun onUpgrade(sdb: SupportSQLiteDatabase, oldV: Int, newV: Int) {}
                })
                .build()
        )
        val sdb = helper.writableDatabase
        DosezyDatabase.MIGRATION_23_24.migrate(sdb)

        val cursor = sdb.query("SELECT phases FROM medicines WHERE medicineId = 'm1'")
        cursor.moveToFirst()
        assertTrue("phases must default NULL for existing single-phase medicines", cursor.isNull(0))
        cursor.close()
        sdb.close()

        val converters = com.example.dosezy.data.converters.Converters()
        val phases = listOf(
            com.example.dosezy.data.model.MedicationPhase(
                phaseId = "p1",
                phaseNumber = 1,
                startDate = LocalDate.of(2026, 12, 15),
                endDate = LocalDate.of(2026, 12, 19),
                durationDays = 5,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
                dosage = 2.0
            ),
            com.example.dosezy.data.model.MedicationPhase(
                phaseId = "p2",
                phaseNumber = 2,
                startDate = LocalDate.of(2026, 12, 20),
                endDate = LocalDate.of(2026, 12, 24),
                durationDays = 5,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(8, 0)),
                dosage = 1.0,
                customDosages = mapOf("DOW_7" to 0.5)
            )
        )
        val encoded = converters.fromMedicationPhaseList(phases)
        val decoded = converters.toMedicationPhaseList(encoded)
        assertEquals(phases, decoded)
    }

    @Test
    fun migration24_25_addsAllowDoseAdjustmentColumnToUsersTableDefaultFalse() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_24_25.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN allowDoseAdjustment INTEGER NOT NULL DEFAULT 0")
        }
    }

    @Test
    fun migration24_25_withRealSqlite_addsColumnAndDefaultsToFalse() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(24) {
                    override fun onCreate(sdb: SupportSQLiteDatabase) {
                        sdb.execSQL("CREATE TABLE users (userId TEXT NOT NULL PRIMARY KEY, fullName TEXT NOT NULL, age INTEGER NOT NULL, gender TEXT NOT NULL, isCurrentUser INTEGER NOT NULL)")
                        sdb.execSQL("INSERT INTO users VALUES ('u1', 'Test Patient', 30, 'MALE', 1)")
                    }
                    override fun onUpgrade(sdb: SupportSQLiteDatabase, oldV: Int, newV: Int) {}
                })
                .build()
        )
        val sdb = helper.writableDatabase
        DosezyDatabase.MIGRATION_24_25.migrate(sdb)

        val cursor = sdb.query("SELECT allowDoseAdjustment FROM users WHERE userId = 'u1'")
        cursor.moveToFirst()
        assertEquals("allowDoseAdjustment must default to 0 (false) for clinical safety", 0, cursor.getInt(0))
        cursor.close()
        sdb.close()
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 2: OVERWRITE Foreign-Key Filtering & ID Regeneration
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue2_overwriteRestore_filtersOrphanedSchedules_andRemapsMedicineIdsCleanly() = runBlocking {
        // 1. Create an existing profile in the database
        val existingUser = User(
            userId = "local_user_1",
            fullName = "John Local",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "+1234567890",
            isCurrentUser = true
        )
        db.userDao().insertUser(existingUser)

        val localMed = Medicine(
            medicineId = "local_med_1",
            userId = existingUser.userId,
            medicationName = "Old Aspirin",
            dosage = 81.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(localMed)

        val localSchedule = ScheduleEntry(
            entryId = "local_sch_1",
            userId = existingUser.userId,
            medicineId = localMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 6, 8, 0),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(localSchedule)

        // 2. Prepare mock backup folder with 1 valid medicine and 2 schedules:
        // Schedule 1 references the valid medicine, Schedule 2 is an ORPHAN referencing a nonexistent medicine
        val tempDir = File(context.cacheDir, "test_backup_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_user_1")
        profileFolder.mkdirs()

        val backupUser = existingUser.copy(fullName = "John Restored")
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupUser))

        val backupMed = Medicine(
            medicineId = "backup_med_99",
            userId = "backup_user_1",
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(backupMed)))

        val validSchedule = ScheduleEntry(
            entryId = "backup_sch_valid",
            userId = "backup_user_1",
            medicineId = "backup_med_99",
            scheduledDateTime = LocalDateTime.of(2026, 10, 6, 9, 0),
            status = MedicationStatus.PENDING
        )
        val orphanSchedule = ScheduleEntry(
            entryId = "backup_sch_orphan",
            userId = "backup_user_1",
            medicineId = "non_existent_medicine_id",
            scheduledDateTime = LocalDateTime.of(2026, 10, 6, 10, 0),
            status = MedicationStatus.PENDING
        )
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(validSchedule, orphanSchedule)))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_user_1",
                name = backupUser.fullName,
                age = backupUser.age,
                gender = backupUser.gender.name,
                medicineCount = 1,
                scheduleCount = 2,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = existingUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        // 3. Execute selective restore with OVERWRITE
        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("Restore should succeed even with orphaned schedules present", result.success)

        // 4. Assert that the database state is cleanly updated
        val restoredMeds = db.medicineDao().getMedicinesByUserDirect(existingUser.userId)
        assertEquals(1, restoredMeds.size)
        assertEquals("Lisinopril", restoredMeds.first().medicationName)

        val restoredSchedules = db.scheduleDao().getAllScheduleEntries(existingUser.userId)
        // Orphan schedule was filtered out; all schedule entries belong to the valid restored medicine (including auto-extended entries)
        assertTrue(restoredSchedules.isNotEmpty())
        assertTrue(restoredSchedules.all { it.medicineId == restoredMeds.first().medicineId })
        assertFalse(restoredSchedules.any { it.medicineId == "non_existent_medicine_id" })
        assertFalse("Entry ID should be freshly regenerated", restoredSchedules.any { it.entryId == "backup_sch_valid" })
    }

    // ───────────────────────────────────────────────────────────────
    // Issue 1: Database Transaction Rollback on Overwrite Error
    // ───────────────────────────────────────────────────────────────

    @Test
    fun issue1_overwriteRestore_databaseTransactionRollsBackOnFailure_preventingDataLoss() = runBlocking {
        // 1. Seed existing user with valuable data
        val existingUser = User(
            userId = "alice_local",
            fullName = "Alice",
            age = 32,
            gender = Gender.FEMALE,
            contactNumber = "+1987654321",
            isCurrentUser = true
        )
        db.userDao().insertUser(existingUser)

        val existingMed = Medicine(
            medicineId = "alice_med_1",
            userId = existingUser.userId,
            medicationName = "Original Prescribed Med",
            dosage = 50.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(existingMed)

        val existingSchedule = ScheduleEntry(
            entryId = "alice_sch_1",
            userId = existingUser.userId,
            medicineId = existingMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 10, 6, 8, 0),
            status = MedicationStatus.TAKEN_ON_TIME
        )
        db.scheduleDao().insertScheduleEntry(existingSchedule)

        // 2. Prepare a backup profile directory
        val tempDir = File(context.cacheDir, "test_rollback_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/alice_backup")
        profileFolder.mkdirs()

        val backupUser = existingUser.copy(fullName = "Alice Restored")
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupUser))

        val backupMed = Medicine(
            medicineId = "alice_med_backup",
            userId = "alice_backup",
            medicationName = "Restored Med",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0))
        )
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(backupMed)))

        // Corrupted schedules file
        File(profileFolder, "schedules.json").writeText("CORRUPTED_NOT_A_JSON")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "alice_backup",
                name = backupUser.fullName,
                age = backupUser.age,
                gender = backupUser.gender.name,
                medicineCount = 1,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = existingUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        // 3. Execute selective restore
        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        // Because schedules.json returned emptyList() due to parse resilience, restore succeeds cleanly
        assertTrue(result.success)

        // Now test intentional failure inside withTransaction:
        // We verify that Room withTransaction maintains rollback guarantees
        val runResult = runCatching {
            db.withTransaction {
                db.scheduleDao().deleteScheduleByUser(existingUser.userId)
                db.medicineDao().deleteMedicinesByUser(existingUser.userId)
                // Intentionally throw mid-transaction
                throw IllegalStateException("Simulated disk error midway through overwrite")
            }
        }
        assertTrue(runResult.isFailure)
        assertTrue(runResult.exceptionOrNull() is IllegalStateException)
        // Verify that existingUser's medicines and schedules were NOT deleted due to transaction rollback!
        val remainingMeds = db.medicineDao().getMedicinesByUserDirect(existingUser.userId)
        val remainingSchedules = db.scheduleDao().getAllScheduleEntries(existingUser.userId)
        assertTrue("Original medicines must be preserved by transaction rollback", remainingMeds.isNotEmpty())
        assertTrue("Original schedules must be preserved by transaction rollback", remainingSchedules.isNotEmpty())
        assertEquals("Restored Med", remainingMeds.first().medicationName)
    }

    @Test
    fun testExecuteSelectiveRestore_overwriteDeletesOrphanedMedicineImageFilesAndCancelsSafeguard() = runBlocking {
        // 1. Setup local user with medicine holding a file in context.filesDir
        val localUser = User(
            userId = "usr_img_clean",
            fullName = "Old Image User",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "5551234567"
        )
        db.userDao().insertUser(localUser)

        val medFolder = File(context.filesDir, "medicines/old_med_uuid")
        medFolder.mkdirs()
        val oldMedImage = File(medFolder, "image.jpg")
        oldMedImage.writeText("fake image bytes")
        assertTrue("Old medicine image must exist on disk before restore", oldMedImage.exists())

        val localMed = Medicine(
            medicineId = "old_med_uuid",
            userId = localUser.userId,
            medicationName = "Old Med With Photo",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            imageUri = "file://${oldMedImage.absolutePath}"
        )
        db.medicineDao().insertMedicine(localMed)

        val localSchedule = ScheduleEntry(
            entryId = "sch_img_safeguard",
            userId = localUser.userId,
            medicineId = localMed.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(2),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(localSchedule)

        // Start active intake safeguard for this entry
        com.example.dosezy.notifications.IntakeSafeguardManager.startCountdown(
            context = context,
            entryId = localSchedule.entryId,
            entryIds = listOf(localSchedule.entryId),
            medicineName = localMed.medicationName,
            medicineNames = listOf(localMed.medicationName),
            scheduledTime = "08:00 AM",
            durationSeconds = 120
        )
        assertNotNull(com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)

        // 2. Prepare backup folder for overwrite with a different medicine (without reusing the old image)
        val tempDir = File(context.cacheDir, "test_backup_img_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_user_img")
        profileFolder.mkdirs()

        val backupUser = localUser.copy(fullName = "New Name User")
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupUser))

        val newBackupMed = Medicine(
            medicineId = "new_incoming_med",
            userId = "backup_user_img",
            medicationName = "New Fresh Med",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(10, 0))
        )
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(newBackupMed)))
        File(profileFolder, "schedules.json").writeText(testGson.toJson(emptyList<ScheduleEntry>()))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_user_img",
                name = backupUser.fullName,
                age = backupUser.age,
                gender = backupUser.gender.name,
                medicineCount = 1,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        // 3. Execute OVERWRITE restore
        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)

        // 4. Assert that old image file was deleted from disk and safeguard countdown was cancelled
        assertFalse("Old medicine image file must be deleted on overwrite restore", oldMedImage.exists())
        assertNull("Active safeguard countdown must be cancelled on overwrite restore", com.example.dosezy.notifications.IntakeSafeguardManager.activeCountdown.value)
    }

    @Test
    fun testBackupRestoreManager_packagesAndRestoresCustomAlarmAudio_createNew() = runBlocking {
        // 1. Create a user with custom alarm audio
        val soundsDir = File(context.filesDir, "custom_sounds").apply { mkdirs() }
        val sourceAudio = File(soundsDir, "custom_alarm_source.mp3").apply { writeText("custom ringtone mp3 audio") }

        val user = User(
            userId = "user_custom_sound",
            fullName = "Custom Sound User",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "+1234567890",
            theme = Theme.SYSTEM,
            timeFormat = TimeFormat.HOUR_12,
            language = Language.ENGLISH,
            alarmSound = AlarmSound.CUSTOM,
            customAlarmSoundPath = sourceAudio.absolutePath,
            customAlarmSoundTitle = "My Custom Song",
            isCurrentUser = true
        )
        db.userDao().insertUser(user)

        // 2. Create full backup zip
        val backupZip = backupManager.createFullBackupZip()
        assertTrue("Backup zip must be created", backupZip.exists())

        // 3. Inspect zip entries to verify custom_alarm.mp3 is packaged under user's profile
        var foundCustomAlarmEntry = false
        ZipInputStream(FileInputStream(backupZip)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "profiles/${user.userId}/custom_alarm.mp3") {
                    foundCustomAlarmEntry = true
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertTrue("Backup zip must contain custom_alarm.mp3 entry", foundCustomAlarmEntry)

        // 4. Test restore via CREATE_NEW
        val tempDir = File(context.cacheDir, "test_restore_sound_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/${user.userId}").apply { mkdirs() }
        File(profileFolder, "profile.json").writeText(testGson.toJson(user))
        File(profileFolder, "custom_alarm.mp3").writeText("custom ringtone mp3 audio")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = user.userId,
                name = user.fullName,
                age = user.age,
                gender = user.gender.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = false,
                existingLocalUserId = null,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.CREATE_NEW
        )

        val restoreResult = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(restoreResult.success)

        // 5. Verify the newly created profile points to an unpacked local sound file that exists on disk
        val restoredUsers = db.userDao().getAllUsersDirect().filter { it.userId != user.userId }
        assertEquals(1, restoredUsers.size)
        val restoredUser = restoredUsers.first()
        assertNotNull("Restored user must have customAlarmSoundPath populated", restoredUser.customAlarmSoundPath)
        assertTrue("Unpacked custom alarm audio file must exist on disk", File(restoredUser.customAlarmSoundPath!!).exists())
        assertEquals(AlarmSound.CUSTOM, restoredUser.alarmSound)
    }

    @Test
    fun testBackupRestoreManager_overwriteDeletesOldCustomAudioOnDisk() = runBlocking {
        // 1. Existing local user with sound file A
        val soundsDir = File(context.filesDir, "custom_sounds").apply { mkdirs() }
        val oldAudio = File(soundsDir, "custom_alarm_old.mp3").apply { writeText("old audio") }

        val localUser = User(
            userId = "user_overwrite_sound",
            fullName = "Existing User",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "+1987654321",
            theme = Theme.LIGHT,
            timeFormat = TimeFormat.HOUR_24,
            language = Language.ENGLISH,
            alarmSound = AlarmSound.CUSTOM,
            customAlarmSoundPath = oldAudio.absolutePath,
            isCurrentUser = true
        )
        db.userDao().insertUser(localUser)
        assertTrue("Old audio must initially exist", oldAudio.exists())

        // 2. Prepare backup profile folder with sound file B
        val tempDir = File(context.cacheDir, "test_overwrite_sound_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_user").apply { mkdirs() }
        val incomingUser = localUser.copy(fullName = "Updated User")
        File(profileFolder, "profile.json").writeText(testGson.toJson(incomingUser))
        File(profileFolder, "custom_alarm.mp3").writeText("new audio contents")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_user",
                name = incomingUser.fullName,
                age = incomingUser.age,
                gender = incomingUser.gender.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val restoreResult = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(restoreResult.success)

        // 3. Verify old audio file A was deleted from disk and replaced by new audio file
        assertFalse("Old audio file must be deleted upon overwrite restore", oldAudio.exists())
        val updatedLocalUser = db.userDao().getUserByIdDirect(localUser.userId)
        assertNotNull(updatedLocalUser)
        assertNotNull(updatedLocalUser!!.customAlarmSoundPath)
        assertTrue("New audio file must exist on disk", File(updatedLocalUser.customAlarmSoundPath!!).exists())
    }

    @Test
    fun testBackupRestoreManager_emergencyCountryExportAndRestoreAndOverwriteScrubbing() = runBlocking {
        // 1. Export verification: Configure user and per-profile emergency country code
        val exportUser = User(
            userId = "user_em_export",
            fullName = "Emergency Export User",
            age = 30,
            gender = Gender.MALE,
            contactNumber = "+1112223333",
            isCurrentUser = true
        )
        db.userDao().insertUser(exportUser)
        val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
        val contactsPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)

        emergencyPrefs.edit().putString("selected_country_code_${exportUser.userId}", "GB").commit()

        val zipFile = backupManager.createFullBackupZip()
        assertTrue("Backup zip file must exist", zipFile.exists())

        var foundEmergencyCountryEntry = false
        var extractedCountryCode = ""
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "profiles/${exportUser.userId}/emergency_country.txt") {
                    foundEmergencyCountryEntry = true
                    extractedCountryCode = zis.bufferedReader().readText()
                    break
                }
                entry = zis.nextEntry
            }
        }
        assertTrue("Backup zip must contain profiles/${exportUser.userId}/emergency_country.txt", foundEmergencyCountryEntry)
        assertEquals("GB", extractedCountryCode)

        // 2. Overwrite restore verification: Set stale local contacts and country
        contactsPrefs.edit().putString("contacts_json_${exportUser.userId}", "[{\"name\":\"Stale Contact\"}]").commit()
        emergencyPrefs.edit().putString("selected_country_code_${exportUser.userId}", "US").commit()

        // Incoming backup folder has CA for country, but no emergency contacts file
        val tempDir = File(context.cacheDir, "test_overwrite_em_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_em_user").apply { mkdirs() }
        File(profileFolder, "profile.json").writeText(testGson.toJson(exportUser))
        File(profileFolder, "emergency_country.txt").writeText("CA")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_em_user",
                name = exportUser.fullName,
                age = exportUser.age,
                gender = exportUser.gender.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = exportUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val restoreResult = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(restoreResult.success)

        // Verify emergency country updated to CA and stale emergency contacts scrubbed
        assertEquals("CA", emergencyPrefs.getString("selected_country_code_${exportUser.userId}", null))
        assertNull(contactsPrefs.getString("contacts_json_${exportUser.userId}", null))

        // 3. Overwrite with missing country file scrubs existing country code
        val tempDir2 = File(context.cacheDir, "test_overwrite_em_empty_${System.currentTimeMillis()}")
        val profileFolder2 = File(tempDir2, "profiles/backup_em_user_2").apply { mkdirs() }
        File(profileFolder2, "profile.json").writeText(testGson.toJson(exportUser))
        // No emergency_country.txt in profileFolder2

        val decision2 = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_em_user_2",
                name = exportUser.fullName,
                age = exportUser.age,
                gender = exportUser.gender.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = exportUser.userId,
                profileFolder = profileFolder2
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val restoreResult2 = backupManager.executeSelectiveRestore(tempDir2, listOf(decision2))
        assertTrue(restoreResult2.success)
        assertNull(emergencyPrefs.getString("selected_country_code_${exportUser.userId}", null))
    }

    @Test
    fun testBackup_exportsDefaultEmergencyContacts_andMigratesToNamespacedKey() = runBlocking {
        val testUser = User(
            userId = "backup_default_contacts_user",
            fullName = "Default Contacts User",
            age = 45,
            gender = Gender.FEMALE,
            contactNumber = "5551234",
            isCurrentUser = true
        )
        db.userDao().insertUser(testUser)

        val contactsPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
        contactsPrefs.edit().clear().commit()

        val defaultJson = """[{"name":"Caregiver","phone":"555-9988"}]"""
        contactsPrefs.edit().putString("contacts_json_default", defaultJson).commit()

        val zipFile = backupManager.createFullBackupZip()
        assertTrue(zipFile.exists())

        // Verify: The backup contains emergency_contacts.json with the contacts from contacts_json_default
        var extractedEmergencyJson: String? = null
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "profiles/${testUser.userId}/emergency_contacts.json") {
                    extractedEmergencyJson = zis.bufferedReader(Charsets.UTF_8).readText()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertNotNull("Emergency contacts must be exported when stored in contacts_json_default", extractedEmergencyJson)
        assertEquals(defaultJson, extractedEmergencyJson)

        // Verify: Namespaced key was also migrated
        assertEquals(defaultJson, contactsPrefs.getString("contacts_json_${testUser.userId}", null))
    }

    @Test
    fun testMergeStrategy_insertsParentUserWhenLocalUserMissing_andSatisfiesForeignKeyConstraint() = runBlocking {
        val tempDir = File(context.cacheDir, "test_merge_missing_user_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/missing_user_1").apply { mkdirs() }

        val backupUser = User(
            userId = "missing_user_1",
            fullName = "Merged Missing User",
            age = 35,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "555-4321",
            theme = Theme.DARK,
            timeFormat = TimeFormat.HOUR_12,
            language = Language.ENGLISH,
            isCurrentUser = true
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupUser))

        val backupMed = Medicine(
            medicineId = "backup_med_merge_1",
            userId = "missing_user_1",
            medicationName = "Lisinopril",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(backupMed)))

        val backupSchedule = ScheduleEntry(
            entryId = "sch_merge_1",
            userId = "missing_user_1",
            medicineId = "backup_med_merge_1",
            scheduledDateTime = LocalDateTime.of(2026, 10, 17, 8, 0),
            status = MedicationStatus.PENDING
        )
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(backupSchedule)))

        // Local users table is empty; existingLocalUserId is null
        assertNull(db.userDao().getUserByIdDirect("missing_user_1"))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "missing_user_1",
                name = backupUser.fullName,
                age = backupUser.age,
                gender = backupUser.gender.name,
                medicineCount = 1,
                scheduleCount = 1,
                avatarTempPath = null,
                isConflict = false,
                existingLocalUserId = null,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.MERGE
        )

        val restoreResult = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("Selective restore with MERGE strategy must succeed", restoreResult.success)

        // Verify parent user was inserted, satisfying foreign key constraints for medicines and schedules
        val restoredUser = db.userDao().getUserByIdDirect("missing_user_1")
        assertNotNull("Parent User must be inserted by MERGE when local user is missing", restoredUser)
        assertEquals("Merged Missing User", restoredUser?.fullName)

        val restoredMeds = db.medicineDao().getMedicinesByUserDirect("missing_user_1")
        assertEquals(1, restoredMeds.size)
        assertEquals("Lisinopril", restoredMeds.first().medicationName)

        val restoredSchedules = db.scheduleDao().getAllScheduleEntries("missing_user_1")
        assertTrue("Restored schedules must be populated and reconciled", restoredSchedules.isNotEmpty())
    }

    @Test
    fun testRestore_overwriteStrategy_dismissesExistingNotificationsAndRefillAlerts() = runBlocking {
        val tempDir = File(context.cacheDir, "test_overwrite_notif_${System.currentTimeMillis()}")
        val existingUser = User(
            userId = "user_overwrite_notif",
            fullName = "Overwrite User",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "1234567890",
            isCurrentUser = true
        )
        db.userDao().insertUser(existingUser)
        val existingMed = Medicine(
            medicineId = "med_overwrite_notif",
            userId = existingUser.userId,
            medicationName = "Aspirin",
            dosage = 100.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now()
        )
        db.medicineDao().insertMedicine(existingMed)
        val existingEntry = ScheduleEntry(
            entryId = "entry_overwrite_notif",
            userId = existingUser.userId,
            medicineId = existingMed.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(2),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(existingEntry)

        val nManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nManager.notify(existingEntry.entryId.hashCode(), androidx.core.app.NotificationCompat.Builder(context, "test").setContentTitle("Reminder").setSmallIcon(android.R.drawable.ic_dialog_info).build())
        nManager.notify((existingMed.medicineId + "_refill").hashCode(), androidx.core.app.NotificationCompat.Builder(context, "test").setContentTitle("Refill").setSmallIcon(android.R.drawable.ic_dialog_info).build())

        assertTrue(nManager.activeNotifications.any { it.id == existingEntry.entryId.hashCode() })
        assertTrue(nManager.activeNotifications.any { it.id == (existingMed.medicineId + "_refill").hashCode() })

        // Prepare backup profile folder
        val profileFolder = File(tempDir, "profiles/${existingUser.userId}").apply { mkdirs() }
        File(profileFolder, "profile.json").writeText(testGson.toJson(existingUser.copy(fullName = "Restored Overwrite User")))
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(existingMed)))
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(existingEntry)))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = existingUser.userId,
                name = existingUser.fullName,
                age = existingUser.age,
                gender = existingUser.gender.name,
                medicineCount = 1,
                scheduleCount = 1,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = existingUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val restoreResult = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(restoreResult.success)

        // Verify notifications dismissed from shade
        assertFalse("Entry reminder must be dismissed from shade on overwrite", nManager.activeNotifications.any { it.id == existingEntry.entryId.hashCode() })
        assertFalse("Refill alert must be dismissed from shade on overwrite", nManager.activeNotifications.any { it.id == (existingMed.medicineId + "_refill").hashCode() })
    }

    @Test
    fun backupRestoreManager_deserializesLowercasedAndTrimmedEnumsResiliently() {
        val userJson = """
            {
              "userId": "usr_lower_01",
              "fullName": "Lower Case User",
              "gender": "female",
              "theme": "dark",
              "timeFormat": "hour_24",
              "language": "spanish",
              "alarmSound": "gentle_chime"
            }
        """.trimIndent()

        // Guard: Verify lowercased user profile enums correctly deserialize without falling back to defaults
        val parsedUser = backupManager.parseUserFromJson(userJson)
        assertEquals(Gender.FEMALE, parsedUser.gender)
        assertEquals(Theme.DARK, parsedUser.theme)
        assertEquals(TimeFormat.HOUR_24, parsedUser.timeFormat)
        assertEquals(Language.SPANISH, parsedUser.language)
        assertEquals(AlarmSound.GENTLE_CHIME, parsedUser.alarmSound)

        val medJson = """
            [
              {
                "medicineId": "med_lower_01",
                "userId": "usr_lower_01",
                "medicationName": "Metformin",
                "dosage": 500.0,
                "dosageUnit": "tablet",
                "frequency": {
                  "pattern": "every_x_days",
                  "intervalDays": 2
                },
                "pillShape": "capsule"
              }
            ]
        """.trimIndent()

        // Guard: Verify lowercased medicine frequency pattern and pill shape correctly deserialize without falling back to defaults
        val parsedMeds = backupManager.parseMedicinesFromJson(medJson)
        assertEquals(1, parsedMeds.size)
        assertEquals(DosageUnit.TABLET, parsedMeds[0].dosageUnit)
        assertEquals(FrequencyPattern.EVERY_X_DAYS, parsedMeds[0].frequency.pattern)
        assertEquals(PillShape.CAPSULE, parsedMeds[0].pillShape)

        val schedJson = """
            [
              {
                "entryId": "entry_lower_01",
                "userId": "usr_lower_01",
                "medicineId": "med_lower_01",
                "scheduledDateTime": "2026-10-18T08:00:00",
                "status": "taken_on_time"
              },
              {
                "entryId": "entry_lower_02",
                "userId": "usr_lower_01",
                "medicineId": "med_lower_01",
                "scheduledDateTime": "2026-10-18T20:00:00",
                "status": "skipped"
              }
            ]
        """.trimIndent()

        // Guard: Verify lowercased schedule entry status correctly deserializes without resetting to PENDING
        val parsedSchedules = backupManager.parseSchedulesFromJson(schedJson)
        assertEquals(2, parsedSchedules.size)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, parsedSchedules[0].status)
        assertEquals(MedicationStatus.SKIPPED, parsedSchedules[1].status)
    }

    @Test
    fun testBackupRestoreManager_createNewPromotesActiveUserWhenExistingUsersAreInactive() = runBlocking {
        // Guard: Verify that CREATE_NEW promotes the first restored profile when local database contains profiles but none are active
        val inactiveLocalUser = User(
            userId = "local_inactive_usr",
            fullName = "Inactive Local User",
            age = 50,
            gender = Gender.MALE,
            contactNumber = "+1000000000",
            isCurrentUser = false
        )
        db.userDao().insertUser(inactiveLocalUser)

        val tempDir = File(context.cacheDir, "test_create_new_inactive_${System.currentTimeMillis()}").apply { mkdirs() }
        val profileFolder = File(tempDir, "profiles/backup_new_profile").apply { mkdirs() }
        val backupUser = User(
            userId = "backup_new_profile",
            fullName = "Restored Patient",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "+1999999999",
            isCurrentUser = false
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupUser))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_new_profile",
                name = backupUser.fullName,
                age = backupUser.age,
                gender = backupUser.gender.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = false,
                existingLocalUserId = null,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.CREATE_NEW
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)

        val allUsers = db.userDao().getAllUsersDirect()
        assertEquals(2, allUsers.size)
        val restoredUser = allUsers.first { u -> u.fullName == backupUser.fullName }
        assertTrue("Newly restored profile must be promoted to active current user when local profiles are all inactive", restoredUser.isCurrentUser)
        assertEquals("Exactly one user must be marked active", 1, allUsers.count { u -> u.isCurrentUser })
    }

    @Test
    fun userAndMedicine_reminderType_persistsInDatabaseAndSurvivesQuery() = runBlocking {
        // Guard: Verify User and Medicine reminderType column persistence in Room database (#111)
        val testUser = User(
            userId = "usr_reminder_type_test",
            fullName = "Reminder Type User",
            age = 42,
            gender = Gender.MALE,
            contactNumber = "+1122334455",
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION,
            isCurrentUser = true
        )
        db.userDao().insertUser(testUser)

        val retrievedUser = db.userDao().getUserByIdDirect(testUser.userId)
        assertNotNull(retrievedUser)
        assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, retrievedUser?.reminderType)

        val med1 = Medicine(
            medicineId = "med_reminder_type_1",
            userId = testUser.userId,
            medicationName = "Critical Heart Med",
            dosage = 50.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = com.example.dosezy.data.model.ReminderType.ALARM
        )
        val med2 = Medicine(
            medicineId = "med_reminder_type_2",
            userId = testUser.userId,
            medicationName = "Vitamin C Supplement",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = com.example.dosezy.data.model.ReminderType.NOTIFICATION
        )
        val med3 = Medicine(
            medicineId = "med_reminder_type_3",
            userId = testUser.userId,
            medicationName = "Default Inherited Med",
            dosage = 10.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            reminderType = null
        )

        db.medicineDao().insertMedicine(med1)
        db.medicineDao().insertMedicine(med2)
        db.medicineDao().insertMedicine(med3)

        val q1 = db.medicineDao().getMedicineByIdDirect(med1.medicineId)
        val q2 = db.medicineDao().getMedicineByIdDirect(med2.medicineId)
        val q3 = db.medicineDao().getMedicineByIdDirect(med3.medicineId)

        assertEquals(com.example.dosezy.data.model.ReminderType.ALARM, q1?.reminderType)
        assertEquals(com.example.dosezy.data.model.ReminderType.NOTIFICATION, q2?.reminderType)
        assertNull(q3?.reminderType)
    }

    @Test
    fun testSelectiveRestore_overwrite_doesNotDeleteUnrelatedLocalUserMatchingBackupUserId(): Unit = runBlocking {
        // Guard: Verify OVERWRITE on name conflict does not purge unrelated local user whose ID matches backup profile ID (#BUG-RESTORE-ID-COLLISION)
        val localAlice = User(
            userId = "local_alice_id",
            fullName = "Alice",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "+1111111111"
        )
        val localBob = User(
            userId = "backup_shared_uuid",
            fullName = "Bob",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "+2222222222"
        )
        db.userDao().insertUser(localAlice)
        db.userDao().insertUser(localBob)

        val bobMed = Medicine(
            medicineId = "med_bob_1",
            userId = localBob.userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(bobMed)

        val tempDir = File(context.cacheDir, "test_restore_overwrite_collision_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        val profileFolder = File(tempDir, "profiles/backup_shared_uuid")
        profileFolder.mkdirs()

        val backupAlice = User(
            userId = "backup_shared_uuid",
            fullName = "Alice",
            age = 31,
            gender = Gender.FEMALE,
            contactNumber = "+1111111111"
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupAlice))
        File(profileFolder, "medicines.json").writeText(testGson.toJson(emptyList<Medicine>()))
        File(profileFolder, "schedules.json").writeText(testGson.toJson(emptyList<ScheduleEntry>()))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_shared_uuid",
                name = "Alice",
                age = 31,
                gender = "FEMALE",
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localAlice.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("Restore must succeed", result.success)

        // Verify Bob still exists and was not deleted
        val bobAfter = db.userDao().getUserByIdDirect(localBob.userId)
        assertNotNull("Unrelated local user Bob must not be deleted by Alice's overwrite", bobAfter)
        assertEquals("Bob", bobAfter?.fullName)

        val bobMedsAfter = db.medicineDao().getMedicinesByUserDirect(localBob.userId)
        assertEquals("Bob's medicines must not be purged", 1, bobMedsAfter.size)
        assertEquals("Metformin", bobMedsAfter.first().medicationName)

        // Verify Alice was updated/overwritten
        val aliceAfter = db.userDao().getUserByIdDirect(localAlice.userId)
        assertNotNull("Local user Alice must exist with overwritten data", aliceAfter)
        assertEquals(31, aliceAfter?.age)

        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun testRestore_mergeStrategy_deduplicatesSchedulesWithSubSecondOrMinuteDifferences() = runBlocking {
        // Setup existing user and medicine in local database
        val localUser = User(
            userId = "user_merge_subsecond",
            fullName = "Merge Dedupe User",
            age = 45,
            gender = Gender.MALE,
            contactNumber = "+1234567890"
        )
        db.userDao().insertUser(localUser)

        val localMed = Medicine(
            medicineId = "med_merge_subsecond",
            userId = localUser.userId,
            medicationName = "Atorvastatin",
            dosage = 20.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        db.medicineDao().insertMedicine(localMed)

        // Existing schedule has exact minute precision: 08:00:00.000
        val existingSchedule = ScheduleEntry(
            entryId = "sch_local_exact",
            userId = localUser.userId,
            medicineId = localMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 11, 10, 8, 0, 0, 0),
            status = MedicationStatus.PENDING
        )
        db.scheduleDao().insertScheduleEntry(existingSchedule)

        // Setup backup directory with matching user, medicine, and schedule with sub-second / seconds difference (e.g. 08:00:25.500)
        val tempDir = File(context.cacheDir, "test_restore_merge_subsecond_${System.currentTimeMillis()}")
        tempDir.mkdirs()
        val profileFolder = File(tempDir, "profiles/user_merge_subsecond")
        profileFolder.mkdirs()

        File(profileFolder, "profile.json").writeText(testGson.toJson(localUser))
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(localMed)))

        // Backup schedule has non-zero second and nanosecond precision
        val backupSchedule = ScheduleEntry(
            entryId = "sch_backup_subsecond",
            userId = localUser.userId,
            medicineId = localMed.medicineId,
            scheduledDateTime = LocalDateTime.of(2026, 11, 10, 8, 0, 25, 500_000_000),
            status = MedicationStatus.PENDING
        )
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(backupSchedule)))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = localUser.userId,
                name = localUser.fullName,
                age = localUser.age,
                gender = localUser.gender.name,
                medicineCount = 1,
                scheduleCount = 1,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.MERGE
        )

        // Guard: Verify MERGE strategy deduplicates schedules within the same minute despite sub-second or seconds variance (#BUG-RESTORE-MERGE-DUP)
        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("Merge restore must succeed", result.success)
        assertEquals("Duplicate schedule must not be counted as restored", 0, result.schedulesRestored)

        val allSchedules = db.scheduleDao().getAllScheduleEntries(localUser.userId)
        val schedulesAtSlot = allSchedules.filter { 
            it.scheduledDateTime.toLocalDate() == java.time.LocalDate.of(2026, 11, 10) && 
            it.scheduledDateTime.hour == 8 && 
            it.scheduledDateTime.minute == 0 
        }
        assertEquals(
            "Schedule with sub-second variance must be deduplicated; exactly 1 entry must exist for the 08:00 AM slot",
            1,
            schedulesAtSlot.size
        )

        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun testRollingIntervalReanchoring_andUndo_executeAtomicallyWithinTransactions() = runBlocking {
        // Guard: Verify rolling interval re-anchoring on recordDoseTaken and undoDoseTaken update schedules atomically in Room transactions
        val user = User(
            userId = "user_rolling_tx",
            fullName = "Rolling Tx User",
            age = 45,
            gender = Gender.FEMALE,
            contactNumber = "",
            isCurrentUser = true
        )
        db.userDao().insertUser(user)

        val rollingMed = Medicine(
            medicineId = "med_rolling_tx",
            userId = user.userId,
            medicationName = "Rolling Painkiller",
            dosage = 50.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 3,
            frequency = Frequency(
                pattern = FrequencyPattern.EVERY_X_HOURS,
                intervalHours = 8,
                isRollingInterval = true
            ),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            startDate = LocalDate.now()
        )
        db.medicineDao().insertMedicine(rollingMed)

        val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepository, context)
        medRepo.insertMedicine(rollingMed)

        val initialSchedules = db.scheduleDao().getAllScheduleEntries(user.userId)
        assertTrue("Initial schedules must be populated", initialSchedules.isNotEmpty())
        val firstEntry = initialSchedules.sortedBy { it.scheduledDateTime }.first()

        // Record dose taken: verifies transaction executes and re-anchors future doses
        val takenTime = LocalDateTime.now()
        scheduleRepository.recordDoseTaken(firstEntry.entryId, "TAKEN_ON_TIME", takenTime, context)

        val updatedEntry = db.scheduleDao().getScheduleEntryById(firstEntry.entryId)
        assertNotNull(updatedEntry)
        assertEquals(MedicationStatus.TAKEN_ON_TIME, updatedEntry?.status)

        // Undo dose taken: verifies transaction executes and restores rolling interval entries
        scheduleRepository.undoDoseTaken(firstEntry.entryId, context)

        val restoredEntry = db.scheduleDao().getScheduleEntryById(firstEntry.entryId)
        assertNotNull(restoredEntry)
        assertEquals(MedicationStatus.PENDING, restoredEntry?.status)

        // Verify untaken schedules remain intact after undo
        val pendingCount = db.scheduleDao().getAllScheduleEntries(user.userId).count { it.status == MedicationStatus.PENDING }
        assertTrue("Pending schedules must exist after undo transaction", pendingCount > 0)
    }

    @Test
    fun testMedicineRepository_archiveUnarchiveAndDelete_executeWithinRoomTransactions() = runBlocking {
        val user = User(
            userId = "user_tx_lifecycle",
            fullName = "Tx Lifecycle User",
            age = 35,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "",
            isCurrentUser = true
        )
        db.userDao().insertUser(user)

        val med = Medicine(
            medicineId = "med_tx_lifecycle",
            userId = user.userId,
            medicationName = "Antibiotic Course",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 2,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0), LocalTime.of(20, 0)),
            startDate = LocalDate.now(),
            currentStock = 2.0,
            refillThreshold = 5.0
        )
        val medRepo = com.example.dosezy.data.repository.MedicineRepository(db, scheduleRepository, context)
        medRepo.insertMedicine(med)

        val initialSchedules = db.scheduleDao().getScheduleEntriesByMedicine(med.medicineId)
        assertTrue("Initial schedules must be generated", initialSchedules.isNotEmpty())

        // 1. Archive medicine atomically
        medRepo.archiveMedicine(med)
        val archivedMed = db.medicineDao().getMedicineByIdDirect(med.medicineId)
        assertNotNull(archivedMed)
        assertTrue("Medicine must be marked as archived", archivedMed?.isArchived == true)

        // 2. Unarchive medicine atomically
        medRepo.unarchiveMedicine(archivedMed!!)
        val unarchivedMed = db.medicineDao().getMedicineByIdDirect(med.medicineId)
        assertNotNull(unarchivedMed)
        assertFalse("Medicine must not be archived after unarchive", unarchivedMed?.isArchived == true)

        // 3. Delete medicine permanently atomically
        medRepo.deleteMedicinePermanently(unarchivedMed!!)
        assertNull("Medicine must be deleted from Room", db.medicineDao().getMedicineByIdDirect(med.medicineId))
        assertTrue("Schedules must be cleared from Room", db.scheduleDao().getScheduleEntriesByMedicine(med.medicineId).isEmpty())
    }

    @Test
    fun testSoundUtils_saveCustomAudio_sanitizesMalformedExtension() {
        val tempFile = File.createTempFile("test_alarm", ".wav-special-123", context.cacheDir)
        tempFile.writeText("sample audio data")

        try {
            val uri = android.net.Uri.fromFile(tempFile)
            val result = com.example.dosezy.utils.SoundUtils.saveCustomAudio(context, uri)
            assertNotNull("File must be saved successfully", result.first)
            assertTrue("Target file must exist", result.first?.exists() == true)

            val extension = result.first?.extension
            assertNotNull(extension)
            assertTrue(
                "Sanitized extension must contain alphanumeric characters only",
                extension?.all { it.isLetterOrDigit() } == true
            )
            assertTrue("Extension length must be <= 5 chars", (extension?.length ?: 0) <= 5)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun bug6_parseUserFromJson_preservesContinuousNaggingAndSinglePlayAlarmSentinels() {
        val json = """
            {
                "userId": "usr_sentinel",
                "fullName": "Sentinel User",
                "age": 40,
                "gender": "FEMALE",
                "contactNumber": "555-0000",
                "naggingMaxRepeats": 0,
                "alarmDurationSeconds": -1
            }
        """.trimIndent()

        val parsed = backupManager.parseUserFromJson(json)
        assertEquals("Continuous nagging sentinel (0) must be preserved", 0, parsed.naggingMaxRepeats)
        assertEquals("Single-play alarm duration sentinel (-1) must be preserved", -1, parsed.alarmDurationSeconds)
    }

    @Test
    fun bug40_mergeRestore_preservesDistinctPrnEntriesSharingSameMinute(): Unit = runBlocking {
        val user = User(
            userId = "user_prn_merge",
            fullName = "PRN Merge User",
            age = 30,
            gender = Gender.MALE,
            contactNumber = "+111111",
            isCurrentUser = true
        )
        db.userDao().insertUser(user)

        val med = Medicine(
            medicineId = "med_prn_merge",
            userId = user.userId,
            medicationName = "Albuterol",
            dosage = 2.0,
            dosageUnit = DosageUnit.PUFF,
            timesPerDay = 0,
            frequency = Frequency(FrequencyPattern.AS_NEEDED),
            scheduledTimes = emptyList()
        )
        db.medicineDao().insertMedicine(med)

        val sameMinute = LocalDateTime.of(2026, 10, 6, 14, 15, 0)
        val existingPrn = ScheduleEntry(
            entryId = "PRN_existing_1",
            userId = user.userId,
            medicineId = med.medicineId,
            scheduledDateTime = sameMinute,
            status = MedicationStatus.TAKEN_ON_TIME,
            takenAt = sameMinute
        )
        db.scheduleDao().insertScheduleEntry(existingPrn)

        val tempDir = File(context.cacheDir, "test_prn_merge_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_prn_user")
        profileFolder.mkdirs()

        File(profileFolder, "profile.json").writeText(testGson.toJson(user.copy(userId = "backup_prn_user")))
        val backupMed = med.copy(userId = "backup_prn_user")
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(backupMed)))
        val backupPrn = ScheduleEntry(
            entryId = "PRN_backup_2",
            userId = "backup_prn_user",
            medicineId = med.medicineId,
            scheduledDateTime = sameMinute,
            status = MedicationStatus.TAKEN_ON_TIME,
            takenAt = sameMinute.plusSeconds(20)
        )
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(backupPrn)))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_prn_user",
                name = user.fullName,
                age = user.age,
                gender = user.gender.name,
                medicineCount = 1,
                scheduleCount = 1,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = user.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.MERGE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("MERGE restore must succeed", result.success)

        val prnEntries = db.scheduleDao().getAllScheduleEntries(user.userId).filter { it.entryId.startsWith("PRN_") }
        assertEquals("MERGE must preserve distinct PRN entries sharing the same minute", 2, prnEntries.size)
        tempDir.deleteRecursively()
    }

    @Test
    fun bug27_overwriteRestore_preservesLocalAvatarWhenTxRollsBack(): Unit = runBlocking {
        val oldAvatar = File(context.filesDir, "avatar_old_tx.jpg").apply { writeText("old_avatar_bytes") }
        val existingUser = User(
            userId = "user_rollback_media",
            fullName = "Rollback Patient",
            age = 42,
            gender = Gender.FEMALE,
            contactNumber = "+222222",
            profilePicPath = oldAvatar.absolutePath,
            isCurrentUser = true
        )
        db.userDao().insertUser(existingUser)

        val tempDir = File(context.cacheDir, "test_tx_rollback_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/backup_rb")
        profileFolder.mkdirs()

        val newAvatarTemp = File(profileFolder, "avatar.jpg").apply { writeText("new_avatar_bytes") }
        // Inject invalid blank profile JSON name or corrupt schedule JSON so restore aborts/rolls back
        File(profileFolder, "profile.json").writeText("{")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "backup_rb",
                name = "Corrupt Backup",
                age = 42,
                gender = Gender.FEMALE.name,
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = newAvatarTemp.absolutePath,
                isConflict = true,
                existingLocalUserId = existingUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue("Corrupt OVERWRITE restore must fail safely", result.success.not())
        assertTrue("Pre-existing local avatar must remain intact when OVERWRITE fails before commit", oldAvatar.exists())
        assertEquals("old_avatar_bytes", oldAvatar.readText())
        oldAvatar.delete()
        tempDir.deleteRecursively()
    }

    @Test
    fun soundUtils_saveCustomAudio_nullInputStreamReturnsNullFile() {
        val mockResolver = io.mockk.mockk<android.content.ContentResolver>(relaxed = true)
        io.mockk.every { mockResolver.openInputStream(any()) } returns null
        val wrapped = object : android.content.ContextWrapper(context) {
            override fun getContentResolver(): android.content.ContentResolver = mockResolver
        }
        val (savedFile, _) = com.example.dosezy.utils.SoundUtils.saveCustomAudio(
            wrapped,
            android.net.Uri.parse("content://com.example.missing/audio.mp3")
        )
        assertNull("Unreadable audio URI must return null File instead of a non-existent path", savedFile)
    }

    @Test
    fun parseMedicinesFromJson_explicitNullDayArrays_parsesGracefullyWithoutClassCast() {
        val json = """
            [
              {
                "medicineId": "m_null_1",
                "userId": "u1",
                "medicationName": "Aspirin",
                "dosage": 100.0,
                "dosageUnit": "MG",
                "timesPerDay": 1,
                "frequency": {
                  "pattern": "WEEKLY",
                  "daysPerWeek": null,
                  "selectedDaysOfWeek": null,
                  "selectedDaysOfMonth": null
                },
                "scheduledTimes": ["08:00"]
              },
              {
                "medicineId": "m_null_2",
                "userId": "u1",
                "medicationName": "Vitamin D",
                "dosage": 1000.0,
                "dosageUnit": "IU",
                "timesPerDay": 1,
                "pattern": "MONTHLY",
                "selectedDaysOfWeek": null,
                "selectedDaysOfMonth": null,
                "scheduledTimes": ["09:00"]
              }
            ]
        """.trimIndent()

        val parsed = backupManager.parseMedicinesFromJson(json)
        assertEquals(2, parsed.size)
        assertNull(parsed[0].frequency.selectedDaysOfWeek)
        assertNull(parsed[0].frequency.selectedDaysOfMonth)
        assertNull(parsed[1].frequency.selectedDaysOfWeek)
        assertNull(parsed[1].frequency.selectedDaysOfMonth)
    }

    @Test
    fun selectiveRestore_overwrite_preservesUnrelatedLocalUserSharedPrefsOnIdCollision() = runBlocking {
        val alice = User(
            userId = "local_alice_uid",
            fullName = "Alice",
            age = 30,
            gender = Gender.FEMALE,
            contactNumber = "+1000",
            isCurrentUser = true
        )
        val collidingBob = User(
            userId = "shared_collision_uid",
            fullName = "Bob",
            age = 40,
            gender = Gender.MALE,
            contactNumber = "+2000",
            isCurrentUser = false
        )
        db.userDao().insertUser(alice)
        db.userDao().insertUser(collidingBob)

        val emPrefs = context.getSharedPreferences("emergency_contacts", Context.MODE_PRIVATE)
        val emergencyPrefs = context.getSharedPreferences("emergency_prefs", Context.MODE_PRIVATE)
        emPrefs.edit().putString("contacts_json_${collidingBob.userId}", """[{"name":"ICE"}]""").commit()
        emergencyPrefs.edit().putString("selected_country_code_${collidingBob.userId}", "US").commit()
        com.example.dosezy.data.repository.MedicineOrderPreferences.setSortMode(
            context,
            collidingBob.userId,
            com.example.dosezy.data.model.MedicineSortMode.NAME_ASC
        )

        val tempDir = File(context.cacheDir, "test_overwrite_prefs_preserve_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/${collidingBob.userId}").apply { mkdirs() }
        val backupAlice = User(
            userId = collidingBob.userId,
            fullName = "Alice",
            age = 31,
            gender = Gender.FEMALE,
            contactNumber = "+1000"
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(backupAlice))
        File(profileFolder, "medicines.json").writeText("[]")
        File(profileFolder, "schedules.json").writeText("[]")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = collidingBob.userId,
                name = "Alice",
                age = 31,
                gender = "FEMALE",
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = alice.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)
        assertNotNull(
            "Bob's emergency contacts must remain intact on ID collision",
            emPrefs.getString("contacts_json_${collidingBob.userId}", null)
        )
        assertEquals("US", emergencyPrefs.getString("selected_country_code_${collidingBob.userId}", null))
        assertEquals(
            com.example.dosezy.data.model.MedicineSortMode.NAME_ASC,
            com.example.dosezy.data.repository.MedicineOrderPreferences.getSortMode(context, collidingBob.userId)
        )
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun selectiveRestore_overwrite_cancelsPrnNextDoseEligibleNotificationAndAlarm() = runBlocking {
        val localUser = User(
            userId = "user_prn_wipe",
            fullName = "PRN Wipe User",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "+3000",
            isCurrentUser = true
        )
        val prnMedId = "med_local_prn_to_wipe"
        val prnMed = Medicine(
            medicineId = prnMedId,
            userId = localUser.userId,
            medicationName = "LocalPrnMed",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 0,
            frequency = Frequency(FrequencyPattern.AS_NEEDED, asNeededIntervalHours = 4, asNeededNotifyEligible = true),
            scheduledTimes = emptyList()
        )
        db.userDao().insertUser(localUser)
        db.medicineDao().insertMedicine(prnMed)

        val scheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        scheduler.schedulePrnEligibleNotification(
            medicineId = prnMedId,
            medicineName = prnMed.medicationName,
            triggerEpochMillis = System.currentTimeMillis() + 3_600_000L,
            intervalHours = 4,
            userId = localUser.userId
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val dummyNotif = androidx.core.app.NotificationCompat.Builder(context, "med_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("PRN Eligible")
            .build()
        nm.notify((prnMedId + "_prn_eligible").hashCode(), dummyNotif)

        val tempDir = File(context.cacheDir, "test_overwrite_prn_cancel_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/${localUser.userId}").apply { mkdirs() }
        File(profileFolder, "profile.json").writeText(testGson.toJson(localUser))
        File(profileFolder, "medicines.json").writeText("[]")
        File(profileFolder, "schedules.json").writeText("[]")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = localUser.userId,
                name = localUser.fullName,
                age = localUser.age,
                gender = "FEMALE",
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)

        val shadowNm = org.robolectric.Shadows.shadowOf(nm)
        assertNull(
            "OVERWRITE restore must cancel stale _prn_eligible notification for wiped local medicine",
            shadowNm.getNotification((prnMedId + "_prn_eligible").hashCode())
        )
        val prnPendingIntent = android.app.PendingIntent.getBroadcast(
            context,
            (prnMedId + "_prn_eligible").hashCode(),
            android.content.Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java).apply {
                action = com.example.dosezy.notifications.MedicineAlarmReceiver.ACTION_PRN_ELIGIBLE_ALERT
                putExtra(com.example.dosezy.notifications.MedicineAlarmReceiver.EXTRA_PRN_MEDICINE_ID, prnMedId)
            },
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNull("OVERWRITE restore must cancel PRN eligible alarm PendingIntent", prnPendingIntent)
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun createFullBackupZip_writesToInternalCacheBackupsDirAndPrunesStaleZips() = runBlocking {
        val user = User(
            userId = "u_cache_zip",
            fullName = "Private Backup",
            age = 30,
            gender = Gender.MALE,
            contactNumber = ""
        )
        db.userDao().insertUser(user)

        val internalBackupsDir = File(context.cacheDir, "backups").apply { mkdirs() }
        val staleZip = File(internalBackupsDir, "dosezy_backup_old_stale.zip").apply { writeText("stale") }

        val zipFile = backupManager.createFullBackupZip()
        assertTrue(zipFile.exists())
        assertEquals(internalBackupsDir.canonicalPath, zipFile.parentFile?.canonicalPath)
        assertFalse("Previous stale backup ZIP must be pruned", staleZip.exists())
        zipFile.delete()
        Unit
    }

    @Test
    fun selectiveRestore_overwriteFailure_preservesExistingAlarmsWithoutPreWiping() = runBlocking {
        val localUser = User(
            userId = "user_tx_fail",
            fullName = "Fail Safe",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "+444",
            isCurrentUser = true
        )
        val med = Medicine(
            medicineId = "med_tx_fail",
            userId = localUser.userId,
            medicationName = "HeartPill",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0))
        )
        val futureTime = LocalDateTime.now().plusHours(4).withSecond(0).withNano(0)
        val scheduleEntry = ScheduleEntry(
            entryId = "entry_tx_fail",
            userId = localUser.userId,
            medicineId = med.medicineId,
            scheduledDateTime = futureTime,
            status = MedicationStatus.PENDING
        )
        db.userDao().insertUser(localUser)
        db.medicineDao().insertMedicine(med)
        db.scheduleDao().insertScheduleEntry(scheduleEntry)

        val scheduler = com.example.dosezy.notifications.AlarmScheduler(context)
        scheduler.scheduleGroupedMedicineAlarm(futureTime, listOf(scheduleEntry), listOf(med.medicationName))

        val slotKey = "${localUser.userId}_${futureTime.withSecond(0).withNano(0)}"
        val slotIntentBefore = android.app.PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            android.content.Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java),
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull(slotIntentBefore)

        // Force failure inside Room write transaction during OVERWRITE
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_med_insert BEFORE INSERT ON medicines BEGIN SELECT RAISE(ABORT, 'Simulated DB fail'); END;"
        )

        val tempDir = File(context.cacheDir, "test_overwrite_tx_fail_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/${localUser.userId}").apply { mkdirs() }
        val backupMed = med.copy(medicineId = "backup_med_1", medicationName = "BackupMed")
        File(profileFolder, "profile.json").writeText(testGson.toJson(localUser))
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(backupMed)))
        File(profileFolder, "schedules.json").writeText("[]")

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = localUser.userId,
                name = localUser.fullName,
                age = localUser.age,
                gender = "FEMALE",
                medicineCount = 1,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.OVERWRITE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertFalse("OVERWRITE restore must fail when transaction aborts", result.success)

        // Room rolled back local medicine + schedule, AND alarm must STILL be scheduled
        assertEquals(1, db.medicineDao().getMedicinesByUserDirect(localUser.userId).size)
        val slotIntentAfter = android.app.PendingIntent.getBroadcast(
            context,
            slotKey.hashCode(),
            android.content.Intent(context, com.example.dosezy.notifications.MedicineAlarmReceiver::class.java),
            android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        assertNotNull("Pre-existing slot alarm must remain armed when OVERWRITE transaction rolls back", slotIntentAfter)
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun selectiveRestore_merge_doesNotAttachActiveBackupMedToLocalArchivedMed() = runBlocking {
        val localUser = User(
            userId = "user_merge_arch",
            fullName = "Merge Arch",
            age = 42,
            gender = Gender.MALE,
            contactNumber = "+555",
            isCurrentUser = true
        )
        val archivedLocal = Medicine(
            medicineId = "med_local_archived",
            userId = localUser.userId,
            medicationName = "Ibuprofen",
            dosage = 200.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            isArchived = true
        )
        db.userDao().insertUser(localUser)
        db.medicineDao().insertMedicine(archivedLocal)

        val tempDir = File(context.cacheDir, "test_merge_arch_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/${localUser.userId}").apply { mkdirs() }
        val activeBackupMed = archivedLocal.copy(medicineId = "med_backup_active", isArchived = false)
        val activeSchedule = ScheduleEntry(
            entryId = "sch_backup_active",
            userId = localUser.userId,
            medicineId = activeBackupMed.medicineId,
            scheduledDateTime = LocalDateTime.now().plusHours(2).withSecond(0).withNano(0),
            status = MedicationStatus.PENDING
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(localUser))
        File(profileFolder, "medicines.json").writeText(testGson.toJson(listOf(activeBackupMed)))
        File(profileFolder, "schedules.json").writeText(testGson.toJson(listOf(activeSchedule)))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = localUser.userId,
                name = localUser.fullName,
                age = localUser.age,
                gender = "MALE",
                medicineCount = 1,
                scheduleCount = 1,
                avatarTempPath = null,
                isConflict = true,
                existingLocalUserId = localUser.userId,
                profileFolder = profileFolder
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.MERGE
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)

        val allMeds = db.medicineDao().getMedicinesByUserDirect(localUser.userId)
        val restoredActive = allMeds.filter { !it.isArchived && it.medicationName == "Ibuprofen" }
        assertEquals("Active incoming medicine must be inserted separately rather than binding to archived local record", 1, restoredActive.size)
        val restoredSchedules = db.scheduleDao().getAllScheduleEntries(localUser.userId)
        assertEquals(restoredActive.first().medicineId, restoredSchedules.first().medicineId)
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun selectiveRestore_multiProfileTxFailure_cleansStagedMediaAndRollsBackAllProfiles() = runBlocking {
        val tempDir = File(context.cacheDir, "test_multi_tx_fail_${System.currentTimeMillis()}")
        val p1Folder = File(tempDir, "profiles/p1").apply { mkdirs() }
        val p2Folder = File(tempDir, "profiles/p2").apply { mkdirs() }

        val user1 = User(userId = "p1", fullName = "Profile One", age = 30, gender = Gender.FEMALE, contactNumber = "111", isCurrentUser = true)
        val user2 = User(userId = "p2", fullName = "Profile Two", age = 40, gender = Gender.MALE, contactNumber = "222", isCurrentUser = false)
        val med1 = Medicine("m1", "p1", "MedOne", 1.0, DosageUnit.TABLET, 1, Frequency(FrequencyPattern.DAILY), listOf(LocalTime.of(8, 0)))
        val med2 = Medicine("m2", "p2", "MedTwo", 1.0, DosageUnit.TABLET, 1, Frequency(FrequencyPattern.DAILY), listOf(LocalTime.of(9, 0)))
        val sch2 = ScheduleEntry("s2", "p2", "m2", LocalDateTime.now().plusHours(1), MedicationStatus.PENDING)

        File(p1Folder, "profile.json").writeText(testGson.toJson(user1))
        File(p1Folder, "medicines.json").writeText(testGson.toJson(listOf(med1)))
        File(p1Folder, "avatar.jpg").writeText("fake-avatar-bytes")
        File(p2Folder, "profile.json").writeText(testGson.toJson(user2))
        File(p2Folder, "medicines.json").writeText(testGson.toJson(listOf(med2)))
        File(p2Folder, "schedules.json").writeText(testGson.toJson(listOf(sch2)))

        // Force failure on profile 2's schedule insertion inside the shared outer transaction
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_sch_insert BEFORE INSERT ON schedule_entries BEGIN SELECT RAISE(ABORT, 'Simulated DB fail on p2'); END;"
        )

        val d1 = ProfileImportDecision(
            summary = ImportableProfileSummary("p1", "Profile One", 30, "FEMALE", 1, 0, null, false, null, p1Folder),
            isSelected = true,
            conflictStrategy = ConflictStrategy.CREATE_NEW
        )
        val d2 = ProfileImportDecision(
            summary = ImportableProfileSummary("p2", "Profile Two", 40, "MALE", 1, 1, null, false, null, p2Folder),
            isSelected = true,
            conflictStrategy = ConflictStrategy.CREATE_NEW
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(d1, d2))
        assertFalse("Batch restore must fail when profile 2 aborts transaction", result.success)
        assertTrue("Outer Room transaction must roll back profile 1 as well", db.userDao().getAllUsersDirect().isEmpty())
        val profilesDir = File(context.filesDir, "profiles")
        val remainingAvatars = profilesDir.walkTopDown().filter { it.isFile && it.name.startsWith("avatar") }.toList()
        assertTrue("Staged CREATE_NEW avatar must be deleted when transaction rolls back", remainingAvatars.isEmpty())
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun migration25_26_addsAvatarAndNotificationIconColumnsWithSafeDefaults() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_25_26.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN avatarIcon TEXT DEFAULT NULL")
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN avatarColor TEXT DEFAULT NULL")
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN notificationIconStyle TEXT NOT NULL DEFAULT 'DEFAULT'")
        }
    }

    @Test
    fun parseUserFromJson_parsesAvatarAndNotificationIconStyle_withLegacyFallback() {
        val legacyJson = """
            {
              "userId": "u_legacy",
              "fullName": "Legacy User"
            }
        """.trimIndent()
        val legacyUser = backupManager.parseUserFromJson(legacyJson)
        assertNull(legacyUser.avatarIcon)
        assertNull(legacyUser.avatarColor)
        assertEquals(com.example.dosezy.data.model.NotificationIconStyle.DEFAULT, legacyUser.notificationIconStyle)

        val modernJson = """
            {
              "userId": "u_modern",
              "fullName": "Modern User",
              "avatarIcon": "😺",
              "avatarColor": "#0ea5e9",
              "notificationIconStyle": "monochrome_white"
            }
        """.trimIndent()
        val modernUser = backupManager.parseUserFromJson(modernJson)
        assertEquals("😺", modernUser.avatarIcon)
        assertEquals("#0EA5E9", modernUser.avatarColor)
        assertEquals(com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE, modernUser.notificationIconStyle)
    }

    @Test
    fun selectiveRestore_preservesProfileAvatarWithoutPhotoFile() = runBlocking {
        val tempDir = File(context.cacheDir, "test_avatar_only_${System.currentTimeMillis()}")
        val pFolder = File(tempDir, "profiles/p_avatar").apply { mkdirs() }
        val user = User(
            userId = "p_avatar",
            fullName = "Max Pup",
            age = 7,
            gender = Gender.DO_NOT_SPECIFY,
            contactNumber = "",
            avatarIcon = "🐶",
            avatarColor = "#F59E0B",
            notificationIconStyle = com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK,
            isCurrentUser = true
        )
        File(pFolder, "profile.json").writeText(testGson.toJson(user))

        val decision = ProfileImportDecision(
            summary = ImportableProfileSummary(
                originalUserId = "p_avatar",
                name = "Max Pup",
                age = 7,
                gender = "DO_NOT_SPECIFY",
                medicineCount = 0,
                scheduleCount = 0,
                avatarTempPath = null,
                isConflict = false,
                existingLocalUserId = null,
                profileFolder = pFolder,
                avatarIcon = "🐶",
                avatarColor = "#F59E0B"
            ),
            isSelected = true,
            conflictStrategy = ConflictStrategy.CREATE_NEW
        )

        val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
        assertTrue(result.success)
        val restored = db.userDao().getAllUsersDirect().single()
        assertNull(restored.profilePicPath)
        assertEquals("🐶", restored.avatarIcon)
        assertEquals("#F59E0B", restored.avatarColor)
        assertEquals(com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_BLACK, restored.notificationIconStyle)
        tempDir.deleteRecursively()
        Unit
    }

    @Test
    fun migration26_27_addsMedicationFormColumnWithNullDefault() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_26_27.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE medicines ADD COLUMN medicationForm TEXT DEFAULT NULL")
        }
    }

    @Test
    fun convertersAndBackupRoundTrip_preserveIntervalMinutesMedicationFormAndBlankDosage() {
        val converters = com.example.dosezy.data.converters.Converters()
        val freq = Frequency(pattern = FrequencyPattern.EVERY_X_HOURS, intervalMinutes = 210, isRollingInterval = true)
        val restoredFreq = converters.toFrequency(converters.fromFrequency(freq))
        assertEquals(210, restoredFreq?.intervalMinutes)
        assertEquals(true, restoredFreq?.isRollingInterval)

        assertEquals("GELCAP", converters.fromMedicationForm(com.example.dosezy.data.model.MedicationForm.GELCAP))
        assertEquals(com.example.dosezy.data.model.MedicationForm.GELCAP, converters.toMedicationForm("gelcap"))
        assertNull(converters.toMedicationForm(null))

        val medJson = """
            [
              {
                "medicineId": "med_supp",
                "userId": "u1",
                "medicationName": "Vitamin D",
                "dosage": 0.0,
                "dosageUnit": "NONE",
                "medicationForm": "GELCAP",
                "timesPerDay": 1,
                "frequency": {
                  "pattern": "EVERY_X_HOURS",
                  "intervalMinutes": 30
                },
                "scheduledTimes": ["08:00"]
              }
            ]
        """.trimIndent()
        val parsed = backupManager.parseMedicinesFromJson(medJson).single()
        assertEquals(0.0, parsed.dosage, 0.001)
        assertEquals(DosageUnit.NONE, parsed.dosageUnit)
        assertEquals(com.example.dosezy.data.model.MedicationForm.GELCAP, parsed.medicationForm)
        assertEquals(30, parsed.frequency.intervalMinutes)
    }

    @Test
    fun migration27_28_addsWeekendDaysAndWeekendScheduledTimesColumns() {
        val sqliteDb = mockk<SupportSQLiteDatabase>(relaxed = true)
        DosezyDatabase.MIGRATION_27_28.migrate(sqliteDb)

        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE users ADD COLUMN weekendDays TEXT NOT NULL DEFAULT 'SYSTEM'")
        }
        verify(exactly = 1) {
            sqliteDb.execSQL("ALTER TABLE medicines ADD COLUMN weekendScheduledTimes TEXT DEFAULT NULL")
        }
    }

    @Test
    fun convertersAndBackupRoundTrip_preserveWeekendDaysAndWeekendScheduledTimes() {
        val converters = com.example.dosezy.data.converters.Converters()
        assertEquals("FRI_SAT", converters.fromWeekendDays(com.example.dosezy.data.model.WeekendDays.FRI_SAT))
        assertEquals(
            com.example.dosezy.data.model.WeekendDays.FRI_SAT,
            converters.toWeekendDays("FRI_SAT")
        )
        assertEquals(
            com.example.dosezy.data.model.WeekendDays.SYSTEM,
            converters.toWeekendDays(null)
        )

        val phasesJson = converters.fromMedicationPhaseList(
            listOf(
                com.example.dosezy.data.model.MedicationPhase(
                    phaseId = "p1",
                    phaseNumber = 1,
                    startDate = java.time.LocalDate.of(2026, 10, 1),
                    endDate = null,
                    durationDays = null,
                    frequency = Frequency(FrequencyPattern.DAILY),
                    scheduledTimes = listOf(java.time.LocalTime.of(8, 0)),
                    weekendScheduledTimes = listOf(java.time.LocalTime.of(10, 30)),
                    timesPerDay = 1,
                    dosage = 1.0
                )
            )
        )
        val restoredPhase = converters.toMedicationPhaseList(phasesJson)?.single()
        assertEquals(
            listOf(java.time.LocalTime.of(10, 30)),
            restoredPhase?.weekendScheduledTimes
        )

        val userJson = """
            {
              "userId": "u_wknd",
              "fullName": "Tariq",
              "age": 35,
              "gender": "MALE",
              "contactNumber": "",
              "weekendDays": "FRI_SAT"
            }
        """.trimIndent()
        val parsedUser = backupManager.parseUserFromJson(userJson)
        assertEquals(com.example.dosezy.data.model.WeekendDays.FRI_SAT, parsedUser.weekendDays)

        val medJson = """
            [
              {
                "medicineId": "med_wknd",
                "userId": "u_wknd",
                "medicationName": "Vitamin C",
                "dosage": 500.0,
                "dosageUnit": "MG",
                "timesPerDay": 2,
                "frequency": { "pattern": "DAILY" },
                "scheduledTimes": ["08:00", "20:00"],
                "weekendScheduledTimes": ["10:00", "22:00"]
              }
            ]
        """.trimIndent()
        val parsedMed = backupManager.parseMedicinesFromJson(medJson).single()
        assertEquals(
            listOf(java.time.LocalTime.of(10, 0), java.time.LocalTime.of(22, 0)),
            parsedMed.weekendScheduledTimes
        )
    }

    @Test
    fun executeSelectiveRestore_syncsWidgetThemeAndAppPrefsForActiveProfile() = runBlocking {
        val restoredUserId = "u_restore_prefs_${UUID.randomUUID()}"
        val incomingUser = User(
            userId = restoredUserId,
            fullName = "Restored Prefs User",
            age = 31,
            gender = Gender.FEMALE,
            contactNumber = "",
            isCurrentUser = true,
            theme = Theme.DARK,
            language = Language.FRENCH,
            lockscreenDetailsEnabled = false,
            notificationIconStyle = com.example.dosezy.data.model.NotificationIconStyle.MONOCHROME_WHITE
        )
        val tempDir = File(context.cacheDir, "restore_prefs_sync_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val profileDir = File(tempDir, "profiles/$restoredUserId").apply { mkdirs() }
            File(profileDir, "profile.json").writeText(testGson.toJson(incomingUser), Charsets.UTF_8)
            File(profileDir, "medicines.json").writeText("[]", Charsets.UTF_8)
            File(profileDir, "schedules.json").writeText("[]", Charsets.UTF_8)

            val decision = ProfileImportDecision(
                summary = ImportableProfileSummary(
                    originalUserId = restoredUserId,
                    name = incomingUser.fullName,
                    age = incomingUser.age,
                    gender = incomingUser.gender.name,
                    medicineCount = 0,
                    scheduleCount = 0,
                    avatarTempPath = null,
                    isConflict = false,
                    existingLocalUserId = null,
                    profileFolder = profileDir
                ),
                isSelected = true,
                conflictStrategy = ConflictStrategy.CREATE_NEW
            )
            val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
            assertTrue("Selective restore must succeed: ${result.message}", result.success)
            val finalId = result.primaryRestoredUserId!!

            assertEquals("dark", com.example.dosezy.widget.DosezyWidgetPrefs.getWidgetProfileTheme(context, finalId))
            assertEquals("dark", com.example.dosezy.widget.DosezyWidgetPrefs.getWidgetProfileTheme(context, com.example.dosezy.widget.DosezyWidgetPrefs.ACTIVE_PROFILE_ID))
            val appPrefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            assertEquals("dark", appPrefs.getString("theme", null))
            assertFalse(appPrefs.getBoolean("lockscreen_details_enabled", true))
            assertEquals("MONOCHROME_WHITE", appPrefs.getString(com.example.dosezy.notifications.MedicineAlarmReceiver.PREF_NOTIFICATION_ICON_STYLE, null))
            assertEquals("FRENCH", appPrefs.getString("selected_language", null))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun undoDoseTaken_nullDosageDowEntry_restoresExactDateTimeStock() = runBlocking {
        val userId = "u_undo_dow"
        val medId = "med_undo_dow"
        val nextSunday = LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.SUNDAY))
        val entryDt = nextSunday.atTime(9, 0)
        db.userDao().insertUser(User(userId = userId, fullName = "DowUndo", age = 30, gender = Gender.MALE, contactNumber = ""))
        db.medicineDao().insertMedicine(
            Medicine(
                medicineId = medId,
                userId = userId,
                medicationName = "SundayDouble",
                dosage = 1.0,
                dosageUnit = DosageUnit.TABLET,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(9, 0)),
                currentStock = 10.0,
                autoDeductOnTake = true,
                customDosages = mapOf(Medicine.dayOfWeekKey(java.time.DayOfWeek.SUNDAY.value) to 2.0)
            )
        )
        val entryId = "${medId}_sun"
        db.scheduleDao().insertScheduleEntry(
            ScheduleEntry(
                entryId = entryId,
                userId = userId,
                medicineId = medId,
                scheduledDateTime = entryDt,
                status = MedicationStatus.PENDING,
                dosage = null
            )
        )

        scheduleRepository.recordDoseTaken(entryId, MedicationStatus.TAKEN_ON_TIME.name, entryDt.toString(), context)
        assertEquals(8.0, db.medicineDao().getMedicineByIdDirect(medId)!!.currentStock!!, 0.001)

        scheduleRepository.undoDoseTaken(entryId, context)
        assertEquals(10.0, db.medicineDao().getMedicineByIdDirect(medId)!!.currentStock!!, 0.001)
    }

    @Test
    fun overwriteRestore_clearsStaleLocalAvatarAndCustomSoundWhenBackupSwitchedToPreset() = runBlocking {
        val picDir = File(context.filesDir, "profiles/u_ovw_clean").apply { mkdirs() }
        val oldAvatar = File(picDir, "avatar_old.jpg").apply { writeText("old-jpg") }
        val soundsDir = File(context.filesDir, "custom_sounds").apply { mkdirs() }
        val oldSound = File(soundsDir, "custom_alarm_ovw.mp3").apply { writeText("old-mp3") }

        val localUser = User(
            userId = "u_ovw_clean",
            fullName = "Old Media User",
            age = 35,
            gender = Gender.FEMALE,
            contactNumber = "+1000000000",
            profilePicPath = oldAvatar.absolutePath,
            alarmSound = AlarmSound.CUSTOM,
            customAlarmSoundPath = oldSound.absolutePath,
            isCurrentUser = true
        )
        db.userDao().insertUser(localUser)

        val tempDir = File(context.cacheDir, "test_ovw_clean_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/u_backup_clean").apply { mkdirs() }
        // Incoming backup explicitly cleared photo (null) and switched back to SYSTEM_DEFAULT
        val incomingUser = localUser.copy(
            userId = "u_backup_clean",
            profilePicPath = null,
            avatarIcon = "🐱",
            alarmSound = AlarmSound.SYSTEM_DEFAULT,
            customAlarmSoundPath = null
        )
        File(profileFolder, "profile.json").writeText(testGson.toJson(incomingUser))

        try {
            val decision = ProfileImportDecision(
                summary = ImportableProfileSummary(
                    originalUserId = "u_backup_clean",
                    name = incomingUser.fullName,
                    age = incomingUser.age,
                    gender = incomingUser.gender.name,
                    medicineCount = 0,
                    scheduleCount = 0,
                    avatarTempPath = null,
                    isConflict = true,
                    existingLocalUserId = localUser.userId,
                    profileFolder = profileFolder
                ),
                isSelected = true,
                conflictStrategy = ConflictStrategy.OVERWRITE
            )

            val result = backupManager.executeSelectiveRestore(tempDir, listOf(decision))
            assertTrue(result.success)

            val updated = db.userDao().getUserByIdDirect(localUser.userId)!!
            assertNull("Cleared avatar photo must not be overwritten with stale local file path", updated.profilePicPath)
            assertNull("Cleared custom sound must not stay attached after switching to SYSTEM_DEFAULT", updated.customAlarmSoundPath)
            assertEquals("🐱", updated.avatarIcon)
            assertEquals(AlarmSound.SYSTEM_DEFAULT, updated.alarmSound)
            assertFalse("Superseded local avatar file must be cleaned up on disk", oldAvatar.exists())
            assertFalse("Superseded local custom sound file must be cleaned up on disk", oldSound.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun sharedStock_crossProfileTakeUndoAndRefill_syncsAllLinkedProfiles() = runBlocking {
        val medRepo = MedicineRepository(db, scheduleRepository, context)
        val userA = User(
            userId = "u_share_a",
            fullName = "Alice Household",
            age = 34,
            gender = Gender.FEMALE,
            contactNumber = "+1000000001",
            isCurrentUser = true
        )
        val userB = User(
            userId = "u_share_b",
            fullName = "Bob Household",
            age = 36,
            gender = Gender.MALE,
            contactNumber = "+1000000002",
            isCurrentUser = false
        )
        db.userDao().insertUser(userA)
        db.userDao().insertUser(userB)

        val shared = medRepo.createSharedStock(
            name = "Shared Stock",
            medicationName = "Vitamin D3",
            createdByUserId = userA.userId,
            createdByName = userA.fullName,
            currentStock = 20.0,
            refillThreshold = 5.0
        )

        val medA = Medicine(
            medicineId = "med_share_a",
            userId = userA.userId,
            medicationName = "Vitamin D3",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(9, 0)),
            currentStock = 999.0, // Should be hydrated from SharedStock
            refillThreshold = 99.0,
            sharedStockId = shared.sharedStockId,
            autoDeductOnTake = true
        )
        val medB = medA.copy(
            medicineId = "med_share_b",
            userId = userB.userId,
            dosage = 2.0
        )

        medRepo.insertMedicine(medA)
        medRepo.insertMedicine(medB)

        assertEquals(20.0, db.medicineDao().getMedicineByIdDirect("med_share_a")!!.currentStock!!, 0.001)
        assertEquals(20.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        val doseDt = LocalDateTime.of(LocalDate.now(), LocalTime.of(9, 0))
        val entryA = "entry_share_a"
        val entryB = "entry_share_b"
        db.scheduleDao().insertScheduleEntry(
            ScheduleEntry(entryId = entryA, userId = userA.userId, medicineId = medA.medicineId, scheduledDateTime = doseDt, status = MedicationStatus.PENDING)
        )
        db.scheduleDao().insertScheduleEntry(
            ScheduleEntry(entryId = entryB, userId = userB.userId, medicineId = medB.medicineId, scheduledDateTime = doseDt, status = MedicationStatus.PENDING)
        )

        // Alice takes 1 tablet -> both Alice and Bob see 19.0 remaining
        scheduleRepository.recordDoseTaken(entryA, MedicationStatus.TAKEN_ON_TIME.name, doseDt.toString(), context)
        assertEquals(19.0, db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId)!!.currentStock!!, 0.001)
        assertEquals(19.0, db.medicineDao().getMedicineByIdDirect("med_share_a")!!.currentStock!!, 0.001)
        assertEquals(19.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        // Bob takes 2 tablets -> both see 17.0 remaining
        scheduleRepository.recordDoseTaken(entryB, MedicationStatus.TAKEN_ON_TIME.name, doseDt.toString(), context)
        assertEquals(17.0, db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId)!!.currentStock!!, 0.001)
        assertEquals(17.0, db.medicineDao().getMedicineByIdDirect("med_share_a")!!.currentStock!!, 0.001)
        assertEquals(17.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        // Bob undoes -> both return to 19.0
        scheduleRepository.undoDoseTaken(entryB, context)
        assertEquals(19.0, db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId)!!.currentStock!!, 0.001)
        assertEquals(19.0, db.medicineDao().getMedicineByIdDirect("med_share_a")!!.currentStock!!, 0.001)
        assertEquals(19.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        // Alice logs PRN 1 tablet -> both drop to 18.0
        scheduleRepository.logAsNeededDose(db.medicineDao().getMedicineByIdDirect("med_share_a")!!, userA.userId, doseDt.plusHours(1), context)
        assertEquals(18.0, db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId)!!.currentStock!!, 0.001)
        assertEquals(18.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        // Refill from Bob's medicine +10 -> both update to 28.0
        val refilled = medRepo.refillMedicineStock("med_share_b", 10.0)
        assertEquals(28.0, refilled!!, 0.001)
        assertEquals(28.0, db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId)!!.currentStock!!, 0.001)
        assertEquals(28.0, db.medicineDao().getMedicineByIdDirect("med_share_a")!!.currentStock!!, 0.001)
        assertEquals(28.0, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.currentStock!!, 0.001)

        // Deleting Alice's medicine leaves SharedStock and Bob's linked medicine intact
        medRepo.deleteMedicinePermanently(db.medicineDao().getMedicineByIdDirect("med_share_a")!!)
        assertNotNull(db.sharedStockDao().getSharedStockByIdDirect(shared.sharedStockId))
        assertEquals(shared.sharedStockId, db.medicineDao().getMedicineByIdDirect("med_share_b")!!.sharedStockId)
    }

    @Test
    fun sharedStock_backupAndRestoreRoundtrip_preservesHouseholdLinks() = runBlocking {
        val userA = User(userId = "u_bkp_a", fullName = "Parent One", age = 40, gender = Gender.FEMALE, contactNumber = "+1", isCurrentUser = true)
        val userB = User(userId = "u_bkp_b", fullName = "Parent Two", age = 42, gender = Gender.MALE, contactNumber = "+2", isCurrentUser = false)
        db.userDao().insertUser(userA)
        db.userDao().insertUser(userB)

        val shared = SharedStock(
            sharedStockId = "shared_pool_home",
            name = "Home Bottle",
            medicationName = "Ibuprofen",
            createdByUserId = userA.userId,
            createdByName = userA.fullName,
            currentStock = 45.0,
            refillThreshold = 10.0
        )
        db.sharedStockDao().insertSharedStock(shared)
        val baseMed = Medicine(
            medicineId = "m_bkp_a",
            userId = userA.userId,
            medicationName = "Ibuprofen",
            dosage = 200.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 45.0,
            refillThreshold = 10.0,
            sharedStockId = shared.sharedStockId
        )
        db.medicineDao().insertMedicine(baseMed)
        db.medicineDao().insertMedicine(baseMed.copy(medicineId = "m_bkp_b", userId = userB.userId))

        val backupZip = backupManager.createFullBackupZip()
        try {
            // Wipe local DB cleanly
            db.medicineDao().deleteMedicinesByUser(userA.userId)
            db.medicineDao().deleteMedicinesByUser(userB.userId)
            db.userDao().deleteUserById(userA.userId)
            db.userDao().deleteUserById(userB.userId)
            db.sharedStockDao().deleteAllSharedStocks()

            val inspect = backupManager.inspectBackupZip(android.net.Uri.fromFile(backupZip))
            assertTrue(inspect.success)
            assertEquals(2, inspect.profiles.size)

            val decisions = inspect.profiles.map {
                ProfileImportDecision(summary = it, isSelected = true, conflictStrategy = ConflictStrategy.CREATE_NEW)
            }
            val res = backupManager.executeSelectiveRestore(inspect.tempDir!!, decisions)
            assertTrue(res.success)

            val restoredShared = db.sharedStockDao().getSharedStockByIdDirect("shared_pool_home")
            assertNotNull("SharedStock must be restored before medicines", restoredShared)
            assertEquals("Home Bottle", restoredShared!!.name)
            assertEquals("Parent One", restoredShared.createdByName)
            assertEquals(45.0, restoredShared.currentStock!!, 0.001)

            val restoredUsers = db.userDao().getAllUsersDirect()
            val allRestoredMeds = restoredUsers.flatMap { db.medicineDao().getMedicinesByUserDirect(it.userId) }
            assertEquals(2, allRestoredMeds.size)
            assertTrue(allRestoredMeds.all { it.sharedStockId == "shared_pool_home" })
            assertTrue(allRestoredMeds.all { it.currentStock == 45.0 && it.refillThreshold == 10.0 })
        } finally {
            backupZip.delete()
        }
    }

    @Test
    fun sharedStock_mergeCreateNewConflictAndDeleteLast_preservesLivePoolsAndCleansOrphans() = runBlocking {
        val medRepo = MedicineRepository(db, scheduleRepository, context)
        val userLive = User(userId = "u_live", fullName = "Alice Household", age = 32, gender = Gender.FEMALE, contactNumber = "+1", isCurrentUser = true)
        db.userDao().insertUser(userLive)

        val liveShared = medRepo.createSharedStock(
            name = "Live Home Pool",
            medicationName = "Metformin",
            createdByUserId = userLive.userId,
            createdByName = userLive.fullName,
            currentStock = 8.0,
            refillThreshold = 3.0
        )
        val liveMed = Medicine(
            medicineId = "med_live",
            userId = userLive.userId,
            medicationName = "Metformin",
            dosage = 500.0,
            dosageUnit = DosageUnit.MG,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 8.0,
            refillThreshold = 3.0,
            sharedStockId = liveShared.sharedStockId
        )
        medRepo.insertMedicine(liveMed)

        val tempDir = File(context.cacheDir, "test_ss_conflict_${System.currentTimeMillis()}")
        val profileFolder = File(tempDir, "profiles/u_bkp").apply { mkdirs() }
        File(profileFolder, "profile.json").writeText(testGson.toJson(userLive))
        // Backup has stale stock = 30.0 for the same sharedStockId plus an extra matched-med sharedStockId
        val staleShared = liveShared.copy(currentStock = 30.0)
        val unusedMergeShared = SharedStock(
            sharedStockId = "unused_merge_ss",
            name = "Unused Backup Pool",
            medicationName = "Metformin",
            createdByUserId = userLive.userId,
            createdByName = userLive.fullName,
            currentStock = 60.0,
            refillThreshold = 10.0
        )
        File(tempDir, "shared_stocks.json").writeText(testGson.toJson(listOf(staleShared, unusedMergeShared)))
        File(profileFolder, "medicines.json").writeText(
            testGson.toJson(listOf(liveMed.copy(sharedStockId = unusedMergeShared.sharedStockId, currentStock = 60.0)))
        )

        try {
            // 1. MERGE onto existing matched medicine must NOT insert unused_merge_ss as an orphan
            val mergeDecision = ProfileImportDecision(
                summary = ImportableProfileSummary(
                    originalUserId = userLive.userId,
                    name = userLive.fullName,
                    age = userLive.age,
                    gender = userLive.gender.name,
                    medicineCount = 1,
                    scheduleCount = 0,
                    avatarTempPath = null,
                    isConflict = true,
                    existingLocalUserId = userLive.userId,
                    profileFolder = profileFolder
                ),
                isSelected = true,
                conflictStrategy = ConflictStrategy.MERGE
            )
            assertTrue(backupManager.executeSelectiveRestore(tempDir, listOf(mergeDecision)).success)
            assertNull(
                "Matched MERGE medicine must not leave unreferenced SharedStock row",
                db.sharedStockDao().getSharedStockByIdDirect("unused_merge_ss")
            )
            assertEquals(8.0, db.sharedStockDao().getSharedStockByIdDirect(liveShared.sharedStockId)!!.currentStock!!, 0.001)
        } finally {
            tempDir.deleteRecursively()
        }

        // 2. Conflicting CREATE_NEW must remap colliding sharedStockId so live local pool stays isolated
        val tempDir2 = File(context.cacheDir, "test_ss_conflict2_${System.currentTimeMillis()}")
        val profileFolder2 = File(tempDir2, "profiles/u_bkp").apply { mkdirs() }
        File(profileFolder2, "profile.json").writeText(testGson.toJson(userLive))
        File(tempDir2, "shared_stocks.json").writeText(testGson.toJson(listOf(staleShared)))
        File(profileFolder2, "medicines.json").writeText(
            testGson.toJson(listOf(liveMed.copy(medicineId = "m_bkp_dup", sharedStockId = liveShared.sharedStockId, currentStock = 30.0)))
        )
        try {
            val createNewDecision = ProfileImportDecision(
                summary = ImportableProfileSummary(
                    originalUserId = userLive.userId,
                    name = userLive.fullName,
                    age = userLive.age,
                    gender = userLive.gender.name,
                    medicineCount = 1,
                    scheduleCount = 0,
                    avatarTempPath = null,
                    isConflict = true,
                    existingLocalUserId = userLive.userId,
                    profileFolder = profileFolder2
                ),
                isSelected = true,
                conflictStrategy = ConflictStrategy.CREATE_NEW
            )
            assertTrue(backupManager.executeSelectiveRestore(tempDir2, listOf(createNewDecision)).success)
            assertEquals(
                "Live local pool count must remain untouched by conflicting CREATE_NEW import",
                8.0,
                db.sharedStockDao().getSharedStockByIdDirect(liveShared.sharedStockId)!!.currentStock!!,
                0.001
            )
            val dupUser = db.userDao().getAllUsersDirect().first { it.userId != userLive.userId }
            val dupMed = db.medicineDao().getMedicinesByUserDirect(dupUser.userId).single()
            assertTrue(
                "Conflicting CREATE_NEW duplicate must isolate its SharedStock ID from existing local pool",
                dupMed.sharedStockId != null && dupMed.sharedStockId != liveShared.sharedStockId
            )

            // 3. Deleting the last medicine referencing liveShared deletes the SharedStock row cleanly
            medRepo.deleteMedicinePermanently(liveMed)
            assertNull(
                "SharedStock row must be cleaned up when final linked medicine is permanently deleted",
                db.sharedStockDao().getSharedStockByIdDirect(liveShared.sharedStockId)
            )
        } finally {
            tempDir2.deleteRecursively()
        }
    }

    @Test
    fun sharedStock_mixedCreateNewRestore_isolatesAndKeepsConflictingAndNonConflictingSiblingsUnified() = runBlocking {
        val medRepo = MedicineRepository(db, scheduleRepository, context)
        val userLocal = User(
            userId = "u_hh_owner",
            fullName = "Local Owner",
            age = 40,
            gender = Gender.FEMALE,
            contactNumber = "+1",
            isCurrentUser = true
        )
        db.userDao().insertUser(userLocal)

        val existingPool = medRepo.createSharedStock(
            name = "Existing Local Bottle",
            medicationName = "Ibuprofen",
            createdByUserId = userLocal.userId,
            createdByName = userLocal.fullName,
            currentStock = 8.0,
            refillThreshold = 2.0
        )
        medRepo.insertMedicine(
            Medicine(
                medicineId = "m_local_ibu",
                userId = userLocal.userId,
                medicationName = "Ibuprofen",
                dosage = 200.0,
                dosageUnit = DosageUnit.MG,
                timesPerDay = 1,
                frequency = Frequency(FrequencyPattern.DAILY),
                scheduledTimes = listOf(LocalTime.of(9, 0)),
                currentStock = 8.0,
                refillThreshold = 2.0,
                sharedStockId = existingPool.sharedStockId
            )
        )

        val importedPool = SharedStock(
            sharedStockId = existingPool.sharedStockId,
            name = "Imported Bottle",
            medicationName = "Ibuprofen",
            createdByUserId = userLocal.userId,
            createdByName = "Backup Owner",
            currentStock = 24.0,
            refillThreshold = 4.0
        )
        val conflictUser = userLocal.copy(fullName = "Backup Owner")
        val siblingUser = User(
            userId = "u_hh_sibling_new",
            fullName = "Backup Sibling",
            age = 38,
            gender = Gender.MALE,
            contactNumber = "+2",
            isCurrentUser = false
        )
        val tempDir = File(context.cacheDir, "test_ss_mixed_${System.currentTimeMillis()}")
        val dirA = File(tempDir, "profiles/a").apply { mkdirs() }
        val dirB = File(tempDir, "profiles/b").apply { mkdirs() }
        File(tempDir, "shared_stocks.json").writeText(testGson.toJson(listOf(importedPool)))
        File(dirA, "profile.json").writeText(testGson.toJson(conflictUser))
        File(dirA, "medicines.json").writeText(
            testGson.toJson(
                listOf(
                    Medicine(
                        medicineId = "m_bkp_a",
                        userId = conflictUser.userId,
                        medicationName = "Ibuprofen",
                        dosage = 200.0,
                        dosageUnit = DosageUnit.MG,
                        timesPerDay = 1,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(LocalTime.of(9, 0)),
                        currentStock = 24.0,
                        refillThreshold = 4.0,
                        sharedStockId = existingPool.sharedStockId
                    )
                )
            )
        )
        File(dirB, "profile.json").writeText(testGson.toJson(siblingUser))
        File(dirB, "medicines.json").writeText(
            testGson.toJson(
                listOf(
                    Medicine(
                        medicineId = "m_bkp_b",
                        userId = siblingUser.userId,
                        medicationName = "Ibuprofen",
                        dosage = 200.0,
                        dosageUnit = DosageUnit.MG,
                        timesPerDay = 1,
                        frequency = Frequency(FrequencyPattern.DAILY),
                        scheduledTimes = listOf(LocalTime.of(20, 0)),
                        currentStock = 24.0,
                        refillThreshold = 4.0,
                        sharedStockId = existingPool.sharedStockId
                    )
                )
            )
        )

        try {
            val decisions = listOf(
                ProfileImportDecision(
                    summary = ImportableProfileSummary(
                        originalUserId = conflictUser.userId,
                        name = conflictUser.fullName,
                        age = conflictUser.age,
                        gender = conflictUser.gender.name,
                        medicineCount = 1,
                        scheduleCount = 0,
                        avatarTempPath = null,
                        isConflict = true,
                        existingLocalUserId = userLocal.userId,
                        profileFolder = dirA
                    ),
                    isSelected = true,
                    conflictStrategy = ConflictStrategy.CREATE_NEW
                ),
                ProfileImportDecision(
                    summary = ImportableProfileSummary(
                        originalUserId = siblingUser.userId,
                        name = siblingUser.fullName,
                        age = siblingUser.age,
                        gender = siblingUser.gender.name,
                        medicineCount = 1,
                        scheduleCount = 0,
                        avatarTempPath = null,
                        isConflict = false,
                        existingLocalUserId = null,
                        profileFolder = dirB
                    ),
                    isSelected = true,
                    conflictStrategy = ConflictStrategy.CREATE_NEW
                )
            )

            assertTrue(backupManager.executeSelectiveRestore(tempDir, decisions).success)
            assertEquals(
                "Local household SharedStock count must remain unchanged at 8.0",
                8.0,
                db.sharedStockDao().getSharedStockByIdDirect(existingPool.sharedStockId)!!.currentStock!!,
                0.001
            )

            val allUsersAfter = db.userDao().getAllUsersDirect()
            val restoredSiblingUser = allUsersAfter.first { it.fullName == "Backup Sibling" }
            val clonedUserA = allUsersAfter.first { it.userId != userLocal.userId && it.userId != restoredSiblingUser.userId }
            val restoredSiblingMed = db.medicineDao().getMedicinesByUserDirect(restoredSiblingUser.userId).single()
            val restoredMedA = db.medicineDao().getMedicinesByUserDirect(clonedUserA.userId).single()

            assertNotNull(restoredMedA.sharedStockId)
            assertNotNull(restoredSiblingMed.sharedStockId)
            assertTrue(
                "Non-conflicting sibling must NOT bind to existing local household SharedStock",
                restoredSiblingMed.sharedStockId != existingPool.sharedStockId
            )
            assertEquals(
                "Conflicting and non-conflicting CREATE_NEW siblings must remain linked to the same cloned SharedStock pool",
                restoredMedA.sharedStockId,
                restoredSiblingMed.sharedStockId
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun updateMedicine_unlinkingLastSharedStock_deletesOrphanSharedStockRow() = runBlocking {
        val medRepo = MedicineRepository(db, scheduleRepository, context)
        val user = User(userId = "u_unlink", fullName = "Unlink User", age = 30, gender = Gender.FEMALE, contactNumber = "+1", isCurrentUser = true)
        db.userDao().insertUser(user)

        val pool = medRepo.createSharedStock(
            name = "Temp Shared Bottle",
            medicationName = "Vitamin D",
            createdByUserId = user.userId,
            createdByName = user.fullName,
            currentStock = 15.0,
            refillThreshold = 3.0
        )
        val med = Medicine(
            medicineId = "m_unlink",
            userId = user.userId,
            medicationName = "Vitamin D",
            dosage = 1.0,
            dosageUnit = DosageUnit.CAPSULE,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 15.0,
            refillThreshold = 3.0,
            sharedStockId = pool.sharedStockId
        )
        medRepo.insertMedicine(med)

        medRepo.updateMedicine(med.copy(sharedStockId = null, currentStock = 12.0))
        assertNull(
            "Unlinking the final linked medicine in updateMedicine must delete the orphaned SharedStock row",
            db.sharedStockDao().getSharedStockByIdDirect(pool.sharedStockId)
        )
    }

    @Test
    fun executeSelectiveRestore_mixedOverwriteAndCreateNewSharedStock_andOrphanCleanup() = runBlocking {
        // Test 1: OVERWRITE cleans orphaned SharedStock when previous linked medicines are wiped
        val user1 = User(userId = "u_over_1", fullName = "Alice", age = 30, gender = Gender.FEMALE, contactNumber = "+1", isCurrentUser = true)
        val user2 = User(userId = "u_over_2", fullName = "Bob", age = 32, gender = Gender.MALE, contactNumber = "+2", isCurrentUser = false)
        db.userDao().insertUser(user1)
        db.userDao().insertUser(user2)
        val sharedPool = SharedStock(
            sharedStockId = "pool_mixed_1",
            name = "Backup Bottle",
            medicationName = "Vitamin C",
            createdByUserId = user1.userId,
            createdByName = user1.fullName,
            currentStock = 60.0,
            refillThreshold = 10.0
        )
        db.sharedStockDao().insertSharedStock(sharedPool)
        val baseMed = Medicine(
            medicineId = "m_u1_vc",
            userId = user1.userId,
            medicationName = "Vitamin C",
            dosage = 1.0,
            dosageUnit = DosageUnit.TABLET,
            timesPerDay = 1,
            frequency = Frequency(FrequencyPattern.DAILY),
            scheduledTimes = listOf(LocalTime.of(8, 0)),
            currentStock = 60.0,
            refillThreshold = 10.0,
            sharedStockId = sharedPool.sharedStockId
        )
        db.medicineDao().insertMedicine(baseMed)
        db.medicineDao().insertMedicine(baseMed.copy(medicineId = "m_u2_vc", userId = user2.userId))

        val backupZip = backupManager.createFullBackupZip()
        try {
            // Mutate live DB: Alice has stale stock 12.0 on pool_mixed_1 AND an extra live orphan pool referenced only by Alice's overwritten profile
            val staleOrphanPool = SharedStock(
                sharedStockId = "pool_orphan_live",
                name = "Old Orphan Pool",
                medicationName = "Zinc",
                createdByUserId = user1.userId,
                createdByName = user1.fullName,
                currentStock = 5.0,
                refillThreshold = 2.0
            )
            db.sharedStockDao().insertSharedStock(staleOrphanPool)
            db.medicineDao().insertMedicine(
                baseMed.copy(
                    medicineId = "m_u1_zinc",
                    medicationName = "Zinc",
                    currentStock = 5.0,
                    sharedStockId = staleOrphanPool.sharedStockId
                )
            )
            db.sharedStockDao().insertSharedStock(sharedPool.copy(currentStock = 12.0))
            db.medicineDao().deleteMedicinesByUser(user2.userId)
            db.userDao().deleteUserById(user2.userId)

            val inspect = backupManager.inspectBackupZip(android.net.Uri.fromFile(backupZip))
            assertTrue(inspect.success)
            val decisions = inspect.profiles.map { summary ->
                val strategy = if (summary.originalUserId == user1.userId) {
                    ConflictStrategy.OVERWRITE
                } else {
                    ConflictStrategy.CREATE_NEW
                }
                ProfileImportDecision(summary = summary, isSelected = true, conflictStrategy = strategy)
            }
            val result = backupManager.executeSelectiveRestore(inspect.tempDir!!, decisions)
            assertTrue(result.success)

            assertNull(
                "Orphaned SharedStock from overwritten profile must be deleted at transaction end",
                db.sharedStockDao().getSharedStockByIdDirect("pool_orphan_live")
            )
            val syncedPool = db.sharedStockDao().getSharedStockByIdDirect("pool_mixed_1")
            assertNotNull(syncedPool)
            assertEquals(60.0, syncedPool!!.currentStock!!, 0.001)
            val allMeds = db.userDao().getAllUsersDirect().flatMap { db.medicineDao().getMedicinesByUserDirect(it.userId) }
            assertEquals(2, allMeds.size)
            assertTrue("Both OVERWRITE and CREATE_NEW medicines must link to overwritten pool_mixed_1", allMeds.all { it.sharedStockId == "pool_mixed_1" })
        } finally {
            backupZip.delete()
        }
    }
}

