/*
 * Copyright (c) 2026 Saad <reach.saad@outlook.com> (@saad2134)
 * Licensed under the MIT License. See LICENSE in the project root for license information.
 */

package com.example.dosezy.export

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.dosezy.data.DosezyDatabase
import com.example.dosezy.data.export.BackupRestoreManager
import com.example.dosezy.data.export.ConflictStrategy
import com.example.dosezy.data.export.ProfileImportDecision
import com.example.dosezy.data.model.Gender
import com.example.dosezy.data.model.Language
import com.example.dosezy.data.model.MedicationStatus
import com.example.dosezy.data.model.ReminderType
import com.example.dosezy.data.model.Theme
import com.example.dosezy.data.model.TimeFormat
import com.example.dosezy.data.model.User
import com.example.dosezy.data.repository.ScheduleRepository
import com.example.dosezy.notifications.MedicineAlarmReceiver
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Legacy `.dosezy` backup compatibility tests ensuring archives exported from past app releases
 * (v2.5.7, v2.5.10, v2.5.11, v2.5.12, v2.5.13) inspect, restore (CREATE_NEW and OVERWRITE), preserve
 * medication/dose data without corruption, and re-arm active alarms on current v2.5.14 code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyBackupCompatibilityTest {

    private lateinit var context: Context
    private lateinit var db: DosezyDatabase
    private lateinit var scheduleRepository: ScheduleRepository
    private lateinit var backupManager: BackupRestoreManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, DosezyDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(sdb: SupportSQLiteDatabase) {
                    super.onOpen(sdb)
                    sdb.execSQL("PRAGMA foreign_keys = ON;")
                }
            })
            .build()
        DosezyDatabase.setInstance(db)
        scheduleRepository = ScheduleRepository(db)
        backupManager = BackupRestoreManager(context, db, scheduleRepository)
    }

    @After
    fun tearDown() {
        DosezyDatabase.setInstance(null)
        db.close()
    }

    @Test
    fun restoreLegacyDosezyBackupsFromV257ThroughV2513_createNewAndOverwrite_preservesDataAndArmsAlarms() = runBlocking {
        val versions = listOf("2.5.7", "2.5.10", "2.5.11", "2.5.12", "2.5.13")
        for (versionTag in versions) {
            verifyLegacyArchiveRestore(versionTag, ConflictStrategy.CREATE_NEW)
            verifyLegacyArchiveRestore(versionTag, ConflictStrategy.OVERWRITE)
        }
    }

    private suspend fun verifyLegacyArchiveRestore(versionTag: String, strategy: ConflictStrategy) {
        db.scheduleDao().deleteScheduleByUser("local_existing")
        for (u in db.userDao().getAllUsersDirect()) {
            db.userDao().deleteUser(u)
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        shadowAlarmManager.scheduledAlarms.toList().forEach { scheduled ->
            @Suppress("DEPRECATION")
            scheduled.operation?.let { alarmManager.cancel(it) }
        }

        if (strategy == ConflictStrategy.OVERWRITE) {
            db.userDao().insertUser(
                User(
                    userId = "local_existing",
                    fullName = "Legacy Patient ($versionTag)",
                    age = 50,
                    gender = Gender.FEMALE,
                    contactNumber = "+15550000",
                    isCurrentUser = true
                )
            )
        }

        val futureDoseTime = LocalDateTime.now().withSecond(0).withNano(0).plusHours(3)
        val archivedDoseTime = LocalDateTime.now().withSecond(0).withNano(0).plusHours(5)
        val tempZip = createHistoricalBackupZip(
            versionTag = versionTag,
            futureDoseTime = futureDoseTime,
            archivedDoseTime = archivedDoseTime
        )

        var extractedTempDir: File? = null
        try {
            val inspection = backupManager.inspectBackupZip(Uri.fromFile(tempZip))
            assertTrue("inspectBackupZip failed for v$versionTag: ${inspection.message}", inspection.success)
            assertEquals("Expected 1 profile inside v$versionTag archive", 1, inspection.profiles.size)
            extractedTempDir = inspection.tempDir

            val summary = inspection.profiles.first()
            assertEquals(2, summary.medicineCount)
            assertEquals(2, summary.scheduleCount)

            val decision = ProfileImportDecision(
                summary = summary,
                isSelected = true,
                conflictStrategy = strategy
            )
            val result = backupManager.executeSelectiveRestore(extractedTempDir!!, listOf(decision))
            assertTrue("Restore failed for v$versionTag ($strategy): ${result.message}", result.success)
            assertEquals(1, result.profilesRestored)
            assertEquals(2, result.medicinesRestored)
            assertEquals(2, result.schedulesRestored)

            val restoredUserId = result.primaryRestoredUserId!!
            val restoredUser = db.userDao().getUserByIdDirect(restoredUserId)
            assertNotNull("Restored user missing for v$versionTag", restoredUser)
            assertFalse("slotRollupEnabled must default false for legacy archive v$versionTag", restoredUser!!.slotRollupEnabled)
            assertEquals(ReminderType.ALARM, restoredUser.reminderType)

            val restoredMeds = db.medicineDao().getMedicinesByUserDirect(restoredUserId)
            assertEquals(2, restoredMeds.size)
            val activeMed = restoredMeds.first { !it.isArchived }
            assertEquals("Lisinopril", activeMed.medicationName)
            assertEquals("Take with water", activeMed.notes)
            if (versionTag == "2.5.13") {
                assertEquals(12.5, activeMed.currentStock!!, 0.001)
                assertEquals(2.5, activeMed.refillThreshold!!, 0.001)
            } else {
                assertEquals(20.0, activeMed.currentStock!!, 0.001)
            }

            val restoredEntries = db.scheduleDao().getAllScheduleEntries(restoredUserId)
            assertTrue("Pending entry missing for v$versionTag", restoredEntries.any { it.status == MedicationStatus.PENDING })
            assertTrue("Taken history entry missing for v$versionTag", restoredEntries.any { it.status == MedicationStatus.TAKEN_ON_TIME })

            // Verify AlarmManager armed the restored active dose cohort and did NOT arm archived med
            val activeSlotKey = "${restoredUserId}_${futureDoseTime}"
            val activePi = PendingIntent.getBroadcast(
                context,
                activeSlotKey.hashCode(),
                Intent(context, MedicineAlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            assertNotNull("Restored active dose alarm must be armed for v$versionTag ($strategy)", activePi)

            val archivedSlotKey = "${restoredUserId}_${archivedDoseTime}"
            val archivedPi = PendingIntent.getBroadcast(
                context,
                archivedSlotKey.hashCode(),
                Intent(context, MedicineAlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            assertNull("Archived medicine from v$versionTag must never arm an alarm", archivedPi)
        } finally {
            extractedTempDir?.deleteRecursively()
            tempZip.delete()
        }
    }

    private fun createHistoricalBackupZip(
        versionTag: String,
        futureDoseTime: LocalDateTime,
        archivedDoseTime: LocalDateTime
    ): File {
        val oldUserId = "legacy_user_${versionTag.replace('.', '_')}"
        val activeMedId = "legacy_med_active"
        val archivedMedId = "legacy_med_archived"
        val startDate = LocalDate.now().minusDays(7)
        val pastTaken = LocalDateTime.now().withSecond(0).withNano(0).minusHours(6)

        val extraUserFields = when (versionTag) {
            "2.5.7" -> ""
            "2.5.10" -> """
                ,"slideActionsEnabled": true
                ,"timelineModeEnabled": false
                ,"thickerCalendarDayHighlight": false
            """.trimIndent()
            "2.5.11" -> """
                ,"slideActionsEnabled": true
                ,"timelineModeEnabled": true
                ,"intakeSafeguardEnabled": true
                ,"intakeCountdownSeconds": 120
                ,"lockscreenDetailsEnabled": true
                ,"customSnoozePopupEnabled": true
            """.trimIndent()
            "2.5.12" -> """
                ,"slideActionsEnabled": true
                ,"timelineModeEnabled": false
                ,"intakeSafeguardEnabled": false
                ,"lockscreenDetailsEnabled": true
                ,"reminderType": "ALARM"
            """.trimIndent()
            else -> """
                ,"slideActionsEnabled": true
                ,"timelineModeEnabled": true
                ,"intakeSafeguardEnabled": true
                ,"intakeCountdownSeconds": 90
                ,"lockscreenDetailsEnabled": true
                ,"customSnoozePopupEnabled": false
                ,"reminderType": "ALARM"
            """.trimIndent()
        }

        val profileJson = """
            {
              "userId": "$oldUserId",
              "fullName": "Legacy Patient ($versionTag)",
              "age": 50,
              "gender": "FEMALE",
              "contactNumber": "+15550000",
              "isCurrentUser": true,
              "theme": "${Theme.SYSTEM.name}",
              "timeFormat": "${TimeFormat.HOUR_12.name}",
              "language": "${Language.ENGLISH.name}",
              "considerLateAfter": ${if (versionTag in listOf("2.5.7", "2.5.10", "2.5.11")) 2 else 60},
              "considerMissedAfter": ${if (versionTag in listOf("2.5.7", "2.5.10", "2.5.11")) 4 else 240},
              "snoozeDuration": 10
              $extraUserFields
            }
        """.trimIndent()

        val stockVal = if (versionTag == "2.5.13") "12.5" else "20"
        val thresholdVal = if (versionTag == "2.5.13") "2.5" else "5"
        val tFuture = futureDoseTime.toLocalTime().toString()
        val tArch = archivedDoseTime.toLocalTime().toString()

        val medicinesJson = """
            [
              {
                "medicineId": "$activeMedId",
                "userId": "$oldUserId",
                "medicationName": "Lisinopril",
                "dosage": 10.0,
                "dosageUnit": "MG",
                "timesPerDay": 1,
                "frequency": { "pattern": "DAILY" },
                "scheduledTimes": ["$tFuture"],
                "currentStock": $stockVal,
                "refillThreshold": $thresholdVal,
                "autoDeductOnTake": true,
                "notes": "Take with water",
                "pillShape": "ROUND",
                "pillColor": "#1193D4",
                "startDate": "$startDate",
                "isArchived": false
              },
              {
                "medicineId": "$archivedMedId",
                "userId": "$oldUserId",
                "medicationName": "OldAntibiotic",
                "dosage": 250.0,
                "dosageUnit": "MG",
                "timesPerDay": 1,
                "frequency": { "pattern": "DAILY" },
                "scheduledTimes": ["$tArch"],
                "currentStock": 0,
                "autoDeductOnTake": true,
                "pillShape": "CAPSULE",
                "pillColor": "#64748B",
                "startDate": "$startDate",
                "isArchived": true
              }
            ]
        """.trimIndent()

        val schedulesJson = """
            [
              {
                "entryId": "sched_pending_legacy",
                "userId": "$oldUserId",
                "medicineId": "$activeMedId",
                "scheduledDateTime": "$futureDoseTime",
                "status": "PENDING"
              },
              {
                "entryId": "sched_taken_legacy",
                "userId": "$oldUserId",
                "medicineId": "$activeMedId",
                "scheduledDateTime": "$pastTaken",
                "status": "TAKEN_ON_TIME",
                "takenAt": "$pastTaken"
              }
            ]
        """.trimIndent()

        val manifestJson = """
            {
              "manifestVersion": 1,
              "appVersion": "$versionTag",
              "exportedAt": "2026-10-01T10:00:00Z"
            }
        """.trimIndent()

        val zipFile = File.createTempFile("legacy_dosezy_$versionTag", ".dosezy", context.cacheDir)
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            fun writeEntry(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            writeEntry("manifest.json", manifestJson)
            writeEntry("profiles/$oldUserId/profile.json", profileJson)
            writeEntry("profiles/$oldUserId/medicines.json", medicinesJson)
            writeEntry("profiles/$oldUserId/schedules.json", schedulesJson)
        }
        return zipFile
    }
}
